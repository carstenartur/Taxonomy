package com.taxonomy.analysis.relations;

import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.analysis.service.*;
import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.PreparedRelationGraph.Focus;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.util.*;
import static com.taxonomy.dto.RelationSearchModel.*;

/** Spring adapter; scalar catalogue reads end before any remote model evaluation. */
@Service
public class RequirementRelationSearchService {
    private final TaxonomyService catalogue;
    private final RelationCompatibilityMatrix rules;
    private final LlmService llm;
    private final AiPromptBudgetPolicy promptBudget;

    @Autowired(required = false)
    private RelationSearchBudgetSettings budgetSettings;
    @Autowired(required = false)
    private PromptTemplateService promptTemplates;

    @Value("${taxonomy.analysis.relations.hierarchical.enabled:true}")
    private boolean enabled = true;
    @Value("${taxonomy.analysis.relations.hierarchical.max-calls:256}")
    private int maxCalls = 256;
    @Value("${taxonomy.analysis.relations.hierarchical.max-total-calls:4096}")
    private int maxTotalCalls = 4096;
    @Value("${taxonomy.analysis.relations.hierarchical.auto-continue:true}")
    private boolean autoContinue = true;
    @Value("${taxonomy.analysis.relations.hierarchical.max-depth:8}")
    private int maxDepth = 8;
    @Value("${taxonomy.analysis.relations.hierarchical.batch-size:${TAXONOMY_RELATION_BATCH_SIZE:#{null}}}")
    private Integer batchSize;
    @Value("${taxonomy.analysis.relations.hierarchical.max-prompt-characters:${TAXONOMY_RELATION_MAX_PROMPT_CHARACTERS:#{null}}}")
    private Integer maxPromptCharacters;
    @Value("${custom.llm.max-output-tokens:4096}")
    private int maxOutputTokens = 4096;
    @Value("${taxonomy.analysis.relations.hierarchical.max-work-items:4096}")
    private int maxWorkItems = 4096;
    @Value("${taxonomy.analysis.relations.hierarchical.max-sources:128}")
    private int maxSources = 128;

    public RequirementRelationSearchService(TaxonomyService catalogue, RelationCompatibilityMatrix rules,
                                            LlmService llm, AiPromptBudgetPolicy promptBudget) {
        this.catalogue = catalogue; this.rules = rules; this.llm = llm; this.promptBudget = promptBudget;
    }
    public boolean isEnabled() { return enabled; }

    /** Capture once at admission; a later preference commit only affects the next execution. */
    public RelationSearchBudgetSettings.Snapshot executionBudget() {
        return budgetSettings == null
                ? new RelationSearchBudgetSettings.Snapshot(maxCalls, maxTotalCalls, autoContinue, maxSources, maxWorkItems)
                : budgetSettings.snapshot();
    }

    @PostConstruct
    void validate() { options(false, executionBudget()); }
    private RequirementRelationSearch.Options options(boolean custom, RelationSearchBudgetSettings.Snapshot budget) {
        int batch = batchSize == null ? custom ? 3 : 10 : batchSize;
        int prompt = maxPromptCharacters == null ? custom ? 16_000 : 120_000 : maxPromptCharacters;
        return new RequirementRelationSearch.Options(new Limits(budget.maxCalls(), maxDepth, batch, budget.maxWorkItems()),
                budget.maxSources(), prompt);
    }

    private RequirementRelationSearch.Options runtimeOptions() {
        return runtimeOptions(executionBudget());
    }

    private RequirementRelationSearch.Options runtimeOptions(RelationSearchBudgetSettings.Snapshot budget) {
        String provider = budgetProvider();
        var configured = options("CUSTOM_OPENAI".equals(provider), budget);
        var target = promptBudget.requireWithinBudget("", provider);
        int cap = target == null ? configured.maxPromptCharacters()
                : Math.min(configured.maxPromptCharacters(), Math.min(target.promptBudget().maxInputCharacters(), target.promptBudget().maxInputBytes()));
        if (cap < 1) throw new IllegalArgumentException("Configured model context leaves no input budget after reserving the answer");
        return new RequirementRelationSearch.Options(configured.limits(), configured.maxSources(), cap);
    }

    private RequirementRelationSearch.Options executionOptions(RelationSearchBudgetSettings.Snapshot configuredBudget,
            RelationSearchProtocol.Templates templates) {
        var policy = AnalysisCheckpointSession.relationBudget();
        if (policy == null) {
            int spent = AnalysisCheckpointSession.relationCallsSpent();
            var previous = AnalysisCheckpointSession.previousRelations();
            int cohort = previous != null && previous.budget() != null ? previous.budget().sourceCohortSize()
                    : AnalysisCheckpointSession.sourceCohortSize();
            if (cohort == 0) cohort = configuredBudget.maxSources();
            policy = new RequirementRelationSearch.BudgetPolicy(configuredBudget.maxCalls(), configuredBudget.maxTotalCalls(),
                    spent, configuredBudget.autoContinue(), configuredBudget.maxSources(), configuredBudget.maxWorkItems(), cohort,
                    previous != null && !previous.policy().contains("/fair-intents-v1/")
                            ? RequirementRelationSearch.BatchSchedule.FAIR_COHORTS_ORDERED_DESCENT
                            : RequirementRelationSearch.BatchSchedule.FAIR_INTENTS_ORDERED_DESCENT_V1);
        }
        var frozen = new RelationSearchBudgetSettings.Snapshot(policy.callsPerSlice(), policy.maxTotalCalls(),
                policy.automatic(), policy.sourcesPerSlice(), policy.workItemsPerSlice());
        var configured = runtimeOptions(frozen);
        int remaining = Math.max(0, policy.maxTotalCalls() - policy.callsBeforeExecution());
        int calls = policy.callsPerSlice() == 0 ? 0 : policy.automatic() ? remaining : Math.min(policy.callsPerSlice(), remaining);
        // Automatic sections remain inside one operation, so their shared envelope
        // must allow all funded work while the original per-section limits stay visible.
        int work = policy.automatic() ? Math.max(policy.workItemsPerSlice(), calls) : policy.workItemsPerSlice();
        var limits = configured.limits();
        return new RequirementRelationSearch.Options(new Limits(calls, limits.maxDepth(), limits.batchSize(), work),
                policy.sourcesPerSlice(), configured.maxPromptCharacters(), policy, null,
                RelationSearchProtocol.Templates.DEFAULT.equals(templates) ? null : templates);
    }

    public RelationSearchReport search(String original, Map<String,Double> scores) {
        var budget = executionBudget();
        if (!llm.supportsGenerativeCompletion()) {
            return RequirementRelationSearch.unassessed(original, budget.maxCalls(),
                    "GENERATION_UNSUPPORTED: " + llm.getActiveProviderId().value()
                            + " provides embeddings, not requirement-scoped relation assessments; "
                            + "all relationships remain unassessed.");
        }
        var templates = AnalysisCheckpointSession.relationTemplates();
        var options = executionOptions(budget, templates == null ? captureRelationTemplates() : templates);
        var engine = engine(catalogueAdapter());
        return options.budget().automatic() ? engine.searchWithSourceContinuation(original, scores, options)
                : engine.search(original, scores, options);
    }

    public RelationSearchReport searchCandidates(String original, List<String> codes, Set<String> selectedRoots,
            boolean searchTargets, Set<String> retainedSourceCodes) {
        return searchCandidates(original, codes, selectedRoots, searchTargets, retainedSourceCodes, null, Set.of(), null);
    }

    public RelationSearchReport searchCandidates(String original, CandidateCohort cohort, Set<String> roots, boolean searchTargets) {
        cohort.requireSource(original);
        return searchCandidates(original, cohort.codes(), roots, searchTargets, cohort.retainedSourceCodes(),
                cohort.preparedFocus(), cohort.rejectedRelations(), cohort.retrievalPlan());
    }

    private RelationSearchReport searchCandidates(String original, List<String> codes, Set<String> selectedRoots,
            boolean searchTargets, Set<String> retainedSourceCodes, Focus focus, Set<CandidateCohort.RejectedRelation> rejected,
            CandidateRetrievalPlan retrieval) {
        var templates = AnalysisCheckpointSession.relationTemplates();
        var options = executionOptions(executionBudget(), templates == null ? captureRelationTemplates() : templates);
        var candidates = candidateOptions(options).withCandidateRelations(focus, rejected);
        candidates = candidates.withSourceRetrieval(retrieval);
        return engine(catalogueAdapter()).searchCandidates(original, codes, selectedRoots, candidates, searchTargets, retainedSourceCodes);
    }

    public RelationSearchDistribution.Plan prepareCandidates(String preparationId, String original, List<String> codes,
            Set<String> selectedRoots, List<String> sourceResultIds, RequirementRelationSearch.InputCatalogue frozenCatalogue,
            boolean searchTargets, Set<String> retainedSourceCodes, RelationSearchProtocol.Templates templates) {
        return prepareCandidates(preparationId, original, codes, selectedRoots, sourceResultIds, frozenCatalogue,
                searchTargets, retainedSourceCodes, templates, null, Set.of(), null);
    }

    public RelationSearchDistribution.Plan prepareCandidates(String preparationId, String original, CandidateCohort cohort,
            Set<String> roots, List<String> sourceResultIds, RequirementRelationSearch.InputCatalogue catalogue,
            boolean searchTargets, RelationSearchProtocol.Templates templates) {
        cohort.requireSource(original);
        return prepareCandidates(preparationId, original, cohort.codes(), roots, sourceResultIds, catalogue, searchTargets,
                cohort.retainedSourceCodes(), templates, cohort.preparedFocus(), cohort.rejectedRelations(), cohort.retrievalPlan());
    }

    private RelationSearchDistribution.Plan prepareCandidates(String preparationId, String original, List<String> codes,
            Set<String> selectedRoots, List<String> sourceResultIds, RequirementRelationSearch.InputCatalogue frozenCatalogue,
            boolean searchTargets, Set<String> retainedSourceCodes, RelationSearchProtocol.Templates templates,
            Focus focus, Set<CandidateCohort.RejectedRelation> rejected, CandidateRetrievalPlan retrieval) {
        var options = executionOptions(executionBudget(), templates);
        var candidates = candidateOptions(options).withCandidateRelations(focus, rejected);
        candidates = candidates.withSourceRetrieval(retrieval);
        return engine(frozenCatalogue).prepareCandidates(preparationId, original, codes, selectedRoots,
                sourceResultIds, candidates, searchTargets, retainedSourceCodes);
    }

    private RequirementRelationSearch.Options candidateOptions(RequirementRelationSearch.Options options) {
        if (llm.supportsGenerativeCompletion()) return options;
        var limits = options.limits();
        return new RequirementRelationSearch.Options(new Limits(0, limits.maxDepth(), limits.batchSize(),
                limits.maxWorkItems()), options.maxSources(), options.maxPromptCharacters(), options.budget(),
                options.standaloneBatchSchedule(), options.templates());
    }

    private RequirementRelationSearch engine(RequirementRelationSearch.InputCatalogue input) {
        return new RequirementRelationSearch(input, rules, this::complete, AnalysisRunControl::checkpoint, llm.getActiveProviderName(), true);
    }

    private RequirementRelationSearch.InputCatalogue catalogueAdapter() {
        return new RequirementRelationSearch.InputCatalogue() {
            private final Map<String, List<Node>> children = new HashMap<>();
            private final Map<String, Node> sources = new HashMap<>();
            private final Set<String> parents = new HashSet<>();
            private List<Node> roots;
            public Node find(String id) {
                // Include absent IDs: a later cohort cannot change this request's input.
                if (!sources.containsKey(id)) sources.put(id, catalogueNode(catalogue, id, parents));
                return sources.get(id);
            }
            public Set<String> knownParents() { return Set.copyOf(parents); }
            public List<Node> roots() {
                if (roots == null) roots = scalars(catalogue.getRootNodes());
                return roots;
            }
            public List<Node> children(Node node) {
                // Retain only successfully materialized immutable scalars, including
                // empty lists. This adapter and its cache belong to one search.
                return children.computeIfAbsent(node.id(), id -> scalars(catalogue.getChildrenOf(id)));
            }
        };
    }

    /** Source preparation must receive the admission snapshot; there is no live-catalogue fallback. */
    public RelationSearchDistribution.Plan prepare(String preparationId, String original, Map<String, Double> scores,
            List<String> sourceResultIds, RequirementRelationSearch.InputCatalogue frozenCatalogue,
            boolean includeRelations) {
        return prepare(preparationId, original, scores, sourceResultIds, frozenCatalogue, includeRelations,
                captureRelationTemplates());
    }

    public RelationSearchDistribution.Plan prepare(String preparationId, String original, Map<String, Double> scores,
            List<String> sourceResultIds, RequirementRelationSearch.InputCatalogue frozenCatalogue,
            boolean includeRelations, RelationSearchProtocol.Templates templates) {
        var distributed = executionOptions(executionBudget(), templates);
        var engine = engine(frozenCatalogue);
        if (includeRelations && !llm.supportsGenerativeCompletion()) {
            var disabled = engine.prepare(preparationId, original, scores, sourceResultIds, distributed, false);
            String reason = "GENERATION_UNSUPPORTED: " + llm.getActiveProviderId().value()
                    + " provides embeddings, not requirement-scoped relation assessments; "
                    + "all relationships remain unassessed.";
            return new RelationSearchDistribution.Plan(disabled.schemaVersion(), disabled.preparationId(),
                    disabled.originalSha256(), disabled.sourceResultIds(), disabled.options(), List.of(), List.of(),
                    List.of(), List.of(), 0, disabled.durationMillis(), List.of(reason), reason, true, null, disabled.catalogueDefinition());
        }
        return engine.prepare(preparationId, original, scores, sourceResultIds, distributed, includeRelations);
    }

    /** Target workers load only the exact frozen target shard and the persisted preparation. */
    public RelationSearchDistribution.WorkResult evaluate(String original, RelationSearchDistribution.Plan plan,
            RelationSearchDistribution.Work work, RequirementRelationSearch.InputCatalogue frozenTargetCatalogue) {
        if (!llm.supportsGenerativeCompletion()) throw new IllegalStateException("GENERATION_UNSUPPORTED");
        return engine(frozenTargetCatalogue).evaluate(original, plan, work);
    }

    public String recoveryPolicyFingerprint() {
        return recoveryPolicyFingerprint(captureRelationTemplates());
    }

    /** Capture all relation instructions from one revision for policy checks and execution. */
    public RelationSearchProtocol.Templates captureRelationTemplates() {
        if (!enabled || promptTemplates == null) return RelationSearchProtocol.Templates.DEFAULT;
        return RelationSearchProtocol.Templates.current(promptTemplates.effectiveTemplates());
    }

    /** Reconstruct only previously shipped protocol variants that match the entire saved relation policy. */
    public RelationSearchProtocol.Templates captureRelationTemplates(String savedHash) {
        var current = captureRelationTemplates();
        if (savedHash == null || current == null) return current;
        var previous = current.withFunctionalHandoffs(false);
        var candidates = new LinkedHashSet<>(List.of(current, current.withoutClosedCandidateReview(), current.withoutIndexedSourceCorrection(),
                current.withoutExternalHandoffReview(), current.withoutGroundedBranchBudget(),
                current.withoutResultSideSearch(), current.withoutBranchReview(), previous, previous.withoutCompactNavigationDefault()));
        // Keep both bodies: a historical authored override may equal the new
        // default while still belonging to a full-instruction protocol variant.
        for (var navigation : List.copyOf(candidates)) {
            var beforeCompaction = navigation.withoutCompactInstructions();
            var beforePairing = beforeCompaction.withoutConditionalRootNavigation();
            candidates.add(beforeCompaction);
            candidates.add(beforePairing);
            candidates.add(beforePairing.withoutQuestionOwnership());
        }
        for (var candidate : candidates) {
            if (compatibleRecoveryPolicy(savedHash, recoveryPolicyFingerprint(candidate)) != null) return candidate;
        }
        // The caller retains the normal exact authority check if no shipped variant matches.
        return current;
    }

    public String recoveryPolicyFingerprint(RelationSearchProtocol.Templates templates) {
        // Request/provider scope owns model identity separately. Keep the policy identity
        // stable when a background worker restores that scope after admission.
        // The half reservation is the initial allocation. A fully rejected candidate cohort may
        // use otherwise idle target turns. This changes capacity, not persisted source order,
        // prompt identities or accepted evidence, so historical grants retain their fingerprint.
        // Execution resources can be raised without discarding validated answers.
        // Depth and packing still shape questions and retain semantic authority.
        String fingerprint = "relation-downwalk-v10/hierarchy-specificity-v1/source-call-reservation=half/relation-semantics-v2/relation-source-context-v1/provider-profiles/taxonomy-cohorts/custom-defaults=3,16000/" + enabled
                + "/max-depth=" + maxDepth + "/standard-batch=" + (batchSize == null ? 10 : batchSize)
                + "/standard-prompt=" + (maxPromptCharacters == null ? 120_000 : maxPromptCharacters)
                + "/batch-override=" + batchSize + "/prompt-override=" + maxPromptCharacters
                + "/" + RelationSearchProtocol.promptPolicyFingerprint(templates);
        if (templates != null && !RelationSearchProtocol.Templates.DEFAULT.equals(templates)) {
            fingerprint += "/relation-templates-v1=" + AnalysisCheckpointSession.digest(
                    templates.sources(), templates.navigate(), templates.verify());
        }
        var language = com.taxonomy.analysis.service.AnalysisLanguageContext.current();
        if (language != null) fingerprint += "/"
                + com.taxonomy.analysis.service.AnalysisLanguageContext.POLICY + "/" + language.value();
        return fingerprint + RelationRecoveryPolicy.FAIR_INTENT_SCHEDULE_SUFFIX;
    }

    public String scoringPolicyFingerprint(String provider) { return llm.recoveryPolicyFingerprint(provider); }

    /** Retain an exact saved identity only when its non-resource policy still matches. */
    public RelationRecoveryPolicy.Compatible compatibleRecoveryPolicy(String savedHash) {
        return compatibleRecoveryPolicy(savedHash, recoveryPolicyFingerprint());
    }

    public RelationRecoveryPolicy.Compatible compatibleRecoveryPolicy(String savedHash, String currentFingerprint) {
        return RelationRecoveryPolicy.compatible(savedHash, currentFingerprint, enabled, maxDepth,
                batchSize, maxPromptCharacters, maxCalls, maxWorkItems, maxSources);
    }

    private String complete(String prompt) {
        String provider = llm.getActiveProviderName();
        // Presentation labels (notably Custom OpenAI-compatible and Local ONNX)
        // are not stable provider keys. Preserve them in logs, not in budget lookup.
        String budgetProvider = budgetProvider();
        promptBudget.requireWithinBudget(prompt, budgetProvider);
        return AnalysisRunControl.relationCall(provider, prompt, () -> {
            LlmCallDetail detail = new LlmCallDetail();
            detail.setPrompt(prompt); detail.setProvider(provider);
            int outputLimit = "CUSTOM_OPENAI".equals(budgetProvider) ? maxOutputTokens : 4096;
            String raw = llm.callLlmRaw(prompt, RelationSearchProtocol.completionOptions(prompt, outputLimit));
            detail.setRawResponse(raw);
            if (raw == null || raw.isBlank()) detail.setError("Missing relation-search response");
            return detail;
        }).getRawResponse();
    }

    private String budgetProvider() {
        return llm.isMockMode() ? "MOCK" : llm.getActiveProviderId().value();
    }

    private List<Node> scalars(List<TaxonomyNode> nodes) {
        return catalogueNodes(catalogue, nodes);
    }

    /** Live and frozen workers use the same captured hierarchy and descriptions. */
    public static List<Node> catalogueNodes(TaxonomyService catalogue, List<TaxonomyNode> nodes) {
        var descriptions = catalogue.getRelationAssessmentDescriptions(nodes);
        return nodes.stream().map(node -> scalar(node,
                Objects.requireNonNull(descriptions.get(node.getCode()), "Captured relation catalogue context"))).toList();
    }

    /** Resolve a single scoped source or target and collect its declared parent during that same lookup. */
    public static Node catalogueNode(TaxonomyService catalogue, String id, Set<String> knownParents) {
        var node = catalogue.getNodeByCode(id);
        if (node == null) return null;
        if (node.getParentCode() != null) knownParents.add(node.getParentCode());
        return catalogueNodes(catalogue, List.of(node)).getFirst();
    }

    private static Node scalar(TaxonomyNode node, TaxonomyService.RelationAssessmentDescriptions descriptions) {
        return new Node(node.getCode(), node.getTaxonomyRoot(), node.getNameEn(), descriptions.full(),
                descriptions.navigationOnly() || node.getParentCode() == null || node.getParentCode().isBlank(),
                descriptions.assessedSource());
    }
}
