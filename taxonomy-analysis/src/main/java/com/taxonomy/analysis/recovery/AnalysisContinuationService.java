package com.taxonomy.analysis.recovery;

import com.taxonomy.analysis.relations.RelationRecoveryPolicy;
import com.taxonomy.analysis.relations.RelationSearchProtocol;
import com.taxonomy.analysis.relations.RequirementRelationSearch;
import com.taxonomy.analysis.service.*;
import com.taxonomy.analysis.usecase.AdmittedCatalogue;
import com.taxonomy.analysis.usecase.CandidateAnalysisAdmission;
import com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort;
import com.taxonomy.analysis.usecase.AnalysisRequestModelAdmission;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.*;
import com.taxonomy.extension.api.plugin.PluginInvocation;
import com.taxonomy.workspace.service.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import java.util.Objects;

@Service
public class AnalysisContinuationService {
    private com.taxonomy.workspace.service.WorkspaceActorAccess workspaceActors =
            com.taxonomy.workspace.service.WorkspaceActorAccess.unavailable();

    @org.springframework.beans.factory.annotation.Autowired
    void configureWorkspaceActors(com.taxonomy.workspace.service.WorkspaceActorAccess actors) {
        this.workspaceActors = java.util.Objects.requireNonNull(actors);
    }

    private final AnalysisContinuationStore store;
    private final AnalysisContinuationHeartbeat heartbeat;
    private final TaxonomyService catalogue;
    private final LlmService llm;
    private final WorkspaceManager workspaces;
    private final ObjectMapper mapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AnalysisAdmissionModelPort admissionModels;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CatalogueSnapshotService catalogueSnapshots;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CandidateAnalysisAdmission candidateAdmission;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.taxonomy.analysis.relations.RequirementRelationSearchService relations;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LlmProviderConfig providers;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.taxonomy.analysis.cluster.ClusterAnalysisStore clusterStore;
    /** Standalone construction has no application-owned scheduler and uses the static claim path. */
    public AnalysisContinuationService(AnalysisContinuationStore store, TaxonomyService catalogue,
            LlmService llm, WorkspaceManager workspaces, ObjectMapper mapper) {
        this(store, catalogue, llm, workspaces, mapper, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    AnalysisContinuationService(AnalysisContinuationStore store, TaxonomyService catalogue,
            LlmService llm, WorkspaceManager workspaces, ObjectMapper mapper, AnalysisContinuationHeartbeat heartbeat) {
        this.store = store; this.catalogue = catalogue; this.llm = llm; this.workspaces = workspaces; this.mapper = mapper;
        this.heartbeat = heartbeat;
    }
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private WorkspaceViewContextReadPort views;
    /** Authority admitted with a specific portfolio item, including an intentionally absent plugin. */
    public record PortfolioAdmission(CandidateCohort cohort, String provider,
            PluginInvocation binding, String decisionBasis) {
        public PortfolioAdmission(CandidateCohort cohort, String provider, PluginInvocation binding) {
            this(cohort, provider, binding, null);
        }
        private boolean hasProvider() { return provider != null && !provider.isBlank(); }
    }

    private record Authority(String provider, PluginInvocation binding,
            String scoringPolicy, String relationPolicy, String catalogueHash,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
            ReuseBasis reuse) {
        Authority withReuse(ReuseBasis basis) {
            return new Authority(provider, binding, scoringPolicy, relationPolicy, catalogueHash, basis);
        }
    }
    private record ReuseBasis(String decisionBasis, String modelIdentity, String executionBudget) { }

    private ReuseBasis reuseBasis(PortfolioAdmission admission) {
        if (admission == null || admission.decisionBasis() == null || providers == null || relations == null) return null;
        String identity = observedInferenceIdentity(admission.provider());
        return identity == null ? null : new ReuseBasis(admission.decisionBasis(), identity,
                AnalysisEvidenceFingerprint.digestJson(mapper, relations.executionBudget()));
    }
    private String observedInferenceIdentity(String provider) {
        try {
            return providers.verifiedInferenceIdentity(provider);
        } catch (RuntimeException unavailable) {
            // Supplementary reuse evidence must not prevent ordinary analysis from completing.
            return null;
        }
    }

    private record RelationPromptPolicy(RelationSearchProtocol.Templates templates, String fingerprint) { }

    /** Adds selected node work to one immutable, owned source revision. Browser scores are never input. */
    public AnalysisRequest resolveTaxonomiesRequest(AnalysisRequest decision, String username, WorkspaceContext scope) {
        authorize(username, scope);
        if (!decision.isResumable())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Taxonomy extension requires a durable source revision");
        if (decision.getTaxonomySourceVersion() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Taxonomy extension requires a durable source revision");
        if (decision.getRelationSourceContinuationId() != null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Taxonomy and relations sources are mutually exclusive");
        if (decision.getRelationSourceVersion() != null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Taxonomy and relations sources are mutually exclusive");
        var input = store.taxonomyInput(decision, scope);
        var saved = input.request();
        requireCandidateSource(decision, saved);
        AnalysisRequestModelAdmission.requireCatalogue(saved.getModelBinding(), decision.getExpectedCatalogueRevision());
        AnalysisRequestModelAdmission.requireExpected(saved.getModelBinding(), decision.getExpectedCommit(), decision.getExpectedSemanticRevision());
        requireTaxonomyExpectations(decision, saved);
        var frozen = mapper.readValue(mapper.writeValueAsString(saved), AnalysisRequest.class);
        boolean replay = Objects.equals(input.recovery().id(), decision.getContinuationId());
        if (!replay) {
            var requested = decision.getTaxonomyRequestedScope() == null ? decision.getAnalysisScope() : decision.getTaxonomyRequestedScope();
            var tree = treeFor(saved, scope);
            AnalysisScope extendedScope;
            try {
                extendedScope = TaxonomyExtensionEvidence.extensionScope(saved, requested, tree);
            } catch (IllegalArgumentException invalid) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage(), invalid);
            }
            String provider = saved.getProvider();
            if (provider == null || provider.isBlank() || saved.getContinuationAuthority() == null)
                throw TaxonomyExtensionEvidence.conflict("The original taxonomy provider authority is unavailable; start a new analysis");
            if (providers != null && (decision.getProvider() == null || decision.getProvider().isBlank())) {
                // Resolve Server Default before entering the source's frozen provider
                // scope. Existing target receipts deliberately bypass this live check.
                String currentDefault = providers.isMockMode() ? "MOCK" : providers.getActiveProviderId().value();
                if (!provider.equalsIgnoreCase(currentDefault))
                    throw TaxonomyExtensionEvidence.conflict("The server default provider changed; select the retained provider or start a new analysis");
            }
            Authority authority = mapper.readValue(saved.getContinuationAuthority(), Authority.class);
            var binding = providers == null ? null : providers.captureProviderBinding(provider);
            try (var ignored = providers == null ? null : providers.withRequestProvider(provider, binding);
                 var reasons = AnalysisReasonContext.open(saved.getAnalysisReasonLength());
                 var language = AnalysisLanguageContext.open(saved.getAnalysisLanguage())) {
                requireProvider(authority, provider, binding);
                validateAuthority(authority, tree);
                store.verifySourceSignature(decision.getTaxonomySourceContinuationId(), scope, signature(saved, tree));
            }
            if (saved.getModelBinding() == null) requireCurrentSource(input.result(), scope);
            else {
                AdmittedCatalogue.requireWorkspace(saved.getModelBinding(), scope);
                if (admissionModels != null) {
                    var current = AnalysisRequestModelAdmission.capture(admissionModels, scope,
                            decision.getExpectedCommit(), decision.getExpectedSemanticRevision(), saved.getModelBinding().scope());
                    if (!Objects.equals(current, saved.getModelBinding()))
                        throw TaxonomyExtensionEvidence.conflict("The architecture or catalogue basis changed; start a new analysis");
                }
            }
            frozen.setAnalysisScope(extendedScope);
            frozen.setTaxonomyRequestedScope(requested);
            frozen.setTaxonomySourceContinuationId(decision.getTaxonomySourceContinuationId());
            frozen.setTaxonomySourceVersion(decision.getTaxonomySourceVersion());
            frozen.setRelationSourceContinuationId(null); frozen.setRelationSourceVersion(null); frozen.setRelationSourcePartial(false);
            frozen.setModelBinding(saved.getModelBinding() == null ? null : saved.getModelBinding().withScope(extendedScope));
            frozen.setIncludeArchitectureView(decision.isIncludeArchitectureView());
            if (decision.getMaxArchitectureNodes() != null) frozen.setMaxArchitectureNodes(decision.getMaxArchitectureNodes());
        } else if (decision.isIncludeArchitectureView() != saved.isIncludeArchitectureView()
                || decision.getMaxArchitectureNodes() != null && !Objects.equals(decision.getMaxArchitectureNodes(), saved.getMaxArchitectureNodes())) {
            throw TaxonomyExtensionEvidence.conflict("The target analysis options differ from its admitted request");
        }
        frozen.setResumable(true); frozen.setContinuationId(decision.getContinuationId());
        frozen.setContinuationAction(decision.getContinuationAction()); frozen.setContinuationVersion(decision.getContinuationVersion());
        frozen.setContinuationQuestion(decision.getContinuationQuestion()); frozen.setContinuationQuestions(decision.getContinuationQuestions());
        return frozen;
    }

    private static void requireCandidateSource(AnalysisRequest decision, AnalysisRequest saved) {
        if (!java.util.Objects.equals(decision.getAnalysisScope().publicAdministrationRevision(), saved.getAnalysisScope().publicAdministrationRevision()))
            throw TaxonomyExtensionEvidence.conflict("Start a new analysis to change the administrative catalogue");
        if (!decision.getAnalysisScope().architectureFragments().equals(saved.getAnalysisScope().architectureFragments()))
            throw TaxonomyExtensionEvidence.conflict("Start a new analysis to change the architecture fragment selection");
        if (decision.isCandidateReview() && saved.getCandidateCohort() == null) {
            throw TaxonomyExtensionEvidence.conflict("Start a new candidate review to change the analysis strategy");
        }
    }

    private static void requireTaxonomyExpectations(AnalysisRequest requested, AnalysisRequest saved) {
        if (requested.getBusinessText() != null && !Objects.equals(requested.getBusinessText(), saved.getBusinessText()))
            throw TaxonomyExtensionEvidence.conflict("Requirement text differs from the retained taxonomy source; start a new analysis");
        if (requested.getProvider() != null && !requested.getProvider().isBlank()
                && !requested.getProvider().equalsIgnoreCase(saved.getProvider()))
            throw TaxonomyExtensionEvidence.conflict("The selected provider differs from the retained taxonomy source; start a new analysis");
        if (requested.getAnalysisLanguage() != null && requested.getAnalysisLanguage() != saved.getAnalysisLanguage())
            throw TaxonomyExtensionEvidence.conflict("The selected language differs from the retained taxonomy source; start a new analysis");
        if (requested.getAnalysisReasonLength() != null && requested.getAnalysisReasonLength() != AnalysisReasonContext.effective(saved.getAnalysisReasonLength()))
            throw TaxonomyExtensionEvidence.conflict("The selected reason length differs from the retained taxonomy source; start a new analysis");
    }

    /** The only HTTP input for an extension is an owned source revision and a new target identity. */
    public AnalysisRequest resolveRelationsRequest(AnalysisRequest decision, String username, WorkspaceContext scope) {
        authorize(username, scope);
        if (!decision.isResumable())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Relations extension requires a durable source revision");
        if (decision.getRelationSourceVersion() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Relations extension requires a durable source revision");
        var input = store.relationInput(decision, scope);
        var saved = input.request();
        requireCandidateSource(decision, saved);
        AnalysisRequestModelAdmission.requireCatalogue(saved.getModelBinding(), decision.getExpectedCatalogueRevision());
        AnalysisRequestModelAdmission.requireExpected(saved.getModelBinding(),
                decision.getExpectedCommit(), decision.getExpectedSemanticRevision());
        boolean replay = saved.getRelationSourceContinuationId() != null;
        if (decision.getBusinessText() != null && !Objects.equals(decision.getBusinessText(), saved.getBusinessText()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Requirement text differs from the retained source");
        var frozen = mapper.readValue(mapper.writeValueAsString(saved), AnalysisRequest.class);
        if (!replay) {
            var result = input.result();
            String provider = result.getAnalysisProviderId();
            if (provider == null || provider.isBlank()) provider = saved.getProvider();
            if (provider == null || provider.isBlank()) throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The original provider authority is unavailable; imported legacy evidence cannot authorize relation calls");
            var binding = providers == null ? null : providers.captureProviderBinding(provider);
            if (input.clusterOperationId() != null && clusterStore != null) {
                var original = clusterStore.command(clusterStore.authorize(input.clusterOperationId(), username, scope));
                if (!Objects.equals(provider, original.provider())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Saved provider authority differs");
                binding = original.providerBinding();
            } else if (saved.getContinuationAuthority() == null && binding != null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The original plugin provider binding is unavailable");
            }
            try (var ignored = providers == null ? null : providers.withRequestProvider(provider, binding);
                 var reasons = AnalysisReasonContext.open(saved.getAnalysisReasonLength());
                 var language = AnalysisLanguageContext.open(saved.getAnalysisLanguage())) {
                var tree = treeFor(saved, scope);
                store.verifySourceSignature(decision.getRelationSourceContinuationId(), scope, signature(saved, tree));
                Authority authority = saved.getContinuationAuthority() == null
                        ? authority(provider, binding, tree) : mapper.readValue(saved.getContinuationAuthority(), Authority.class);
                requireProvider(authority, provider, binding);
                validateAuthority(authority, tree);
                if (saved.getModelBinding() == null) requireCurrentSource(result, scope);
                else AdmittedCatalogue.requireWorkspace(saved.getModelBinding(), scope);
                frozen.setProvider(authority.provider());
                frozen.setContinuationAuthority(saved.getContinuationAuthority() == null
                        ? mapper.writeValueAsString(authority) : saved.getContinuationAuthority());
            }
            frozen.setAnalysisScope(saved.getAnalysisScope().withSelection(saved.getAnalysisScope().taxonomyRoots(), AnalysisMode.FULL));
            frozen.setCandidateCohort(AnalysisContinuationStore.relationCandidateCohort(saved, result));
            frozen.setTaxonomySourceContinuationId(null); frozen.setTaxonomySourceVersion(null); frozen.setTaxonomyRequestedScope(null);
            frozen.setIncludeArchitectureView(true);
            frozen.setRelationSourceContinuationId(decision.getRelationSourceContinuationId());
            frozen.setRelationSourceVersion(decision.getRelationSourceVersion());
            frozen.setRelationSourcePartial(!"SUCCESS".equals(result.getStatus()) || result.getAnalysisCoverage().hasOpenEvaluations());
        }
        frozen.setResumable(true); frozen.setContinuationId(decision.getContinuationId());
        frozen.setContinuationAction(decision.getContinuationAction()); frozen.setContinuationVersion(decision.getContinuationVersion());
        frozen.setContinuationQuestion(decision.getContinuationQuestion()); frozen.setContinuationQuestions(decision.getContinuationQuestions());
        return frozen;
    }
    private void requireCurrentSource(AnalysisResult result, WorkspaceContext scope) {
        var original = result.getViewContext();
        if (views == null || original == null || original.basedOnCommit() == null || original.basedOnBranch() == null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The exact original source authority is unavailable");
        var current = views.getViewContext(scope.username(), scope.currentBranch(), scope);
        if (current == null || !Objects.equals(original.basedOnCommit(), current.basedOnCommit())
                || !Objects.equals(original.basedOnBranch(), current.basedOnBranch()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The requirement source changed; the saved analysis cannot be extended");
    }
    private Authority authority(String provider, PluginInvocation binding,
            java.util.List<TaxonomyNodeDto> tree) {
        return authority(provider, binding, tree, currentRelationFingerprint());
    }
    private Authority authority(String provider, PluginInvocation binding,
            java.util.List<TaxonomyNodeDto> tree, String relationFingerprint) {
        return new Authority(provider, binding, llm.recoveryPolicyFingerprint(provider),
                AnalysisCheckpointSession.digest(relationFingerprint),
                AnalysisEvidenceFingerprint.digestJson(mapper, tree), null);
    }
    private void validateAuthority(Authority saved, java.util.List<TaxonomyNodeDto> tree) {
        validateAuthority(saved, tree, captureRelationPolicy(saved).fingerprint());
    }
    private RelationRecoveryPolicy.Compatible validateAuthority(Authority saved, java.util.List<TaxonomyNodeDto> tree,
            String relationFingerprint) {
        return validateAuthority(saved, tree, relationFingerprint, null);
    }
    private RelationRecoveryPolicy.Compatible validateAuthority(Authority saved, java.util.List<TaxonomyNodeDto> tree,
            String relationFingerprint, PortfolioAdmission portfolio) {
        var binding = portfolio != null && portfolio.hasProvider() ? portfolio.binding()
                : providers == null ? null : providers.captureProviderBinding(saved.provider());
        var current = authority(saved.provider(), binding, tree, relationFingerprint);
        if (!Objects.equals(saved.provider(), current.provider()) || !Objects.equals(saved.binding(), current.binding())
                || !Objects.equals(saved.scoringPolicy(), current.scoringPolicy())
                || !Objects.equals(saved.catalogueHash(), current.catalogueHash())) throw changedAuthority();
        return relationPolicy(saved, relationFingerprint);
    }
    private static void requireProvider(Authority saved, String provider,
            PluginInvocation binding) {
        if (!Objects.equals(saved.provider(), provider) || !Objects.equals(saved.binding(), binding)) throw changedAuthority();
    }
    private static ResponseStatusException changedAuthority() {
        return new ResponseStatusException(HttpStatus.CONFLICT,
                "Saved provider, catalogue or analysis policy changed; refresh the source context before extending relations");
    }
    private String currentRelationFingerprint() {
        return relations == null ? "" : relations.recoveryPolicyFingerprint();
    }
    private RelationPromptPolicy captureRelationPolicy(Authority saved) {
        if (relations == null) return new RelationPromptPolicy(null, "");
        var templates = saved == null ? relations.captureRelationTemplates()
                : relations.captureRelationTemplates(saved.relationPolicy());
        return new RelationPromptPolicy(templates, relations.recoveryPolicyFingerprint(templates));
    }
    private RelationRecoveryPolicy.Compatible relationPolicy(Authority saved, String current) {
        if (saved == null || Objects.equals(saved.relationPolicy(), AnalysisCheckpointSession.digest(current)))
            return new RelationRecoveryPolicy.Compatible(current, 0);
        var compatible = relations == null ? null : relations.compatibleRecoveryPolicy(saved.relationPolicy(), current);
        if (compatible == null) throw changedAuthority();
        return compatible;
    }
    private AnalysisRequest frozenRequest(AnalysisRequest request, String username, WorkspaceContext scope, int maxNodes,
            AnalysisAdmissionModelPort initialModel, PortfolioAdmission portfolio) {
        if (request.getTaxonomySourceContinuationId() != null) return resolveTaxonomiesRequest(request, username, scope);
        if (request.getRelationSourceContinuationId() != null) return resolveRelationsRequest(request, username, scope);
        var frozen = mapper.readValue(mapper.writeValueAsString(request), AnalysisRequest.class);
        frozen.setMaxArchitectureNodes(maxNodes);
        var original = freezeGenerationContract(frozen, scope);
        var model = original == null
                ? AnalysisRequestModelAdmission.capture(initialModel, scope, request.getExpectedCommit(),
                        request.getExpectedSemanticRevision(), request.getAnalysisScope())
                : AnalysisRequestModelAdmission.requireExpected(original.getModelBinding(),
                        request.getExpectedCommit(), request.getExpectedSemanticRevision());
        AnalysisRequestModelAdmission.requireCatalogue(model, request.getExpectedCatalogueRevision());
        frozen.setModelBinding(model);
        if (portfolio != null) {
            if (original != null && !Objects.equals(original.getCandidateCohort(), portfolio.cohort())) throw changedAuthority();
            var cohort = original == null ? portfolio.cohort() : original.getCandidateCohort();
            if (cohort != null) AnalysisRequestModelAdmission.requireCatalogue(model, cohort.catalogueRevision());
            frozen.setCandidateCohort(cohort);
            frozen.setCandidateReview(cohort != null);
        } else if (original != null) {
            frozen.setCandidateCohort(original.getCandidateCohort());
            frozen.setCandidateReview(original.getCandidateCohort() != null);
        } else if (request.isCandidateReview() || com.taxonomy.analysis.usecase.CandidateAnalysisAdmission.usesFragments(request.getAnalysisScope(), model)) {
            if (request.isCandidateReview() && request.getExpectedCatalogueRevision() == null)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Candidate review requires the preview catalogue revision");
            if (candidateAdmission == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Catalogue candidate review is unavailable");
            frozen.setCandidateCohort(candidateAdmission.capture(frozen.getBusinessText(), model, scope, frozen.getAnalysisScope()));
        } else frozen.setCandidateCohort(null);
        String originalAuthority = original == null ? null : original.getContinuationAuthority();
        Authority savedAuthority = originalAuthority == null ? null : mapper.readValue(originalAuthority, Authority.class);
        frozen.setRelationSourcePartial(false);
        boolean recorded = portfolio != null && portfolio.hasProvider();
        if (recorded) {
            frozen.setProvider(portfolio.provider());
            if (original != null && !Objects.equals(original.getProvider(), portfolio.provider())) throw changedAuthority();
            if (providers == null && portfolio.binding() != null) throw changedAuthority();
        }
        if (providers != null) {
            String requested = request.getProvider();
            if (recorded && original != null && savedAuthority == null) throw changedAuthority();
            String provider = recorded ? portfolio.provider() : resolveProvider(requested);
            frozen.setProvider(provider);
            var binding = recorded ? portfolio.binding() : providers.captureProviderBinding(provider);
            try (var ignored = providers.withRequestProvider(provider, binding);
                 var reasons = AnalysisReasonContext.open(frozen.getAnalysisReasonLength());
                 var language = AnalysisLanguageContext.open(frozen.getAnalysisLanguage())) {
                var tree = treeFor(frozen, scope);
                if (savedAuthority == null) frozen.setContinuationAuthority(mapper.writeValueAsString(
                        authority(provider, binding, tree).withReuse(reuseBasis(portfolio))));
                else {
                    requireProvider(savedAuthority, provider, binding);
                    validateAuthority(savedAuthority, tree, captureRelationPolicy(savedAuthority).fingerprint(), portfolio);
                    frozen.setContinuationAuthority(originalAuthority);
                }
            }
        } else if (savedAuthority != null) {
            requireProvider(savedAuthority, frozen.getProvider(), null);
            try (var reasons = AnalysisReasonContext.open(frozen.getAnalysisReasonLength());
                 var language = AnalysisLanguageContext.open(frozen.getAnalysisLanguage())) {
                validateAuthority(savedAuthority, treeFor(frozen, scope));
                frozen.setContinuationAuthority(originalAuthority);
            }
        } else frozen.setContinuationAuthority(null);
        return frozen;
    }
    private String resolveProvider(String requested) {
        if ("MOCK".equalsIgnoreCase(requested) || providers.isMockMode() && !providers.isScenarioReplay(requested)) return "MOCK";
        return requested == null || requested.isBlank() ? providers.getActiveProviderId().value() : requested.toUpperCase(java.util.Locale.ROOT);
    }

    private Execution extensionReplay(AnalysisRequest request, WorkspaceContext scope) {
        if (request.getTaxonomySourceContinuationId() != null
                && "START".equals(Objects.toString(request.getContinuationAction(), "START"))) {
            var input = store.taxonomyInput(request, scope);
            if (Objects.equals(input.recovery().id(), request.getContinuationId()) && !"RUNNING".equals(input.recovery().state())) {
                // A lost response asks for the already accepted receipt, not new provider authority.
                var frozen = resolveTaxonomiesRequest(request, scope.username(), scope);
                var result = input.result(); result.setRecovery(input.recovery());
                return new Execution(new AnalysisContinuationStore.Claim(request.getContinuationId(), null, result), null, frozen, null, scope);
            }
            return null;
        }
        if (request.getRelationSourceContinuationId() == null
                || !"START".equals(Objects.toString(request.getContinuationAction(), "START"))) return null;
        var input = store.relationInput(request, scope);
        AnalysisRequestModelAdmission.requireCatalogue(input.request().getModelBinding(), request.getExpectedCatalogueRevision());
        AnalysisRequestModelAdmission.requireExpected(input.request().getModelBinding(),
                request.getExpectedCommit(), request.getExpectedSemanticRevision());
        return input.request().getRelationSourceContinuationId() != null && !"RUNNING".equals(input.recovery().state())
                ? new Execution(new AnalysisContinuationStore.Claim(request.getContinuationId(), null, input.result()), null, input.request(), null, scope) : null;
    }
    public Execution begin(AnalysisRequest request, String username, WorkspaceContext scope, int maxNodes) {
        return begin(request, username, scope, maxNodes, null);
    }

    public Execution begin(AnalysisRequest request, String username, WorkspaceContext scope, int maxNodes, String interactiveOperationId) {
        authorize(username, scope);
        var replay = extensionReplay(request, scope); if (replay != null) return replay;
        return beginFrozen(frozenRequest(request, username, scope, maxNodes, admissionModels, null), scope, null, interactiveOperationId);
    }

    /** A claimed portfolio item uses the model stored with its authorized job, including on a background thread. */
    public Execution beginPortfolio(AnalysisRequest request, String username, WorkspaceContext scope, int maxNodes,
            AnalysisModelBinding model) {
        return beginPortfolio(request, username, scope, maxNodes, model, workspaceActors::owns);
    }

    public Execution beginPortfolio(AnalysisRequest request, String username, WorkspaceContext scope, int maxNodes,
            AnalysisModelBinding model, WorkspaceActorAccess.AnalysisOwner owner) {
        return beginPortfolio(request, username, scope, maxNodes, model, owner, new PortfolioAdmission(null, null, null));
    }

    public Execution beginPortfolio(AnalysisRequest request, String username, WorkspaceContext scope, int maxNodes,
            AnalysisModelBinding model, WorkspaceActorAccess.AnalysisOwner owner, PortfolioAdmission admission) {
        Objects.requireNonNull(admission);
        authorize(username, scope, owner);
        if (model != null) {
            AdmittedCatalogue.requireWorkspace(model, scope);
            if (!Objects.equals(model.scope(), request.getAnalysisScope())) throw changedAuthority();
        }
        var frozen = frozenRequest(request, username, scope, maxNodes, (workspace, commit, revision, roots) -> model, admission);
        if (!Objects.equals(frozen.getModelBinding(), model)) throw changedAuthority();
        return beginFrozen(frozen, scope, admission, null);
    }

    private Execution beginFrozen(AnalysisRequest frozen, WorkspaceContext scope, PortfolioAdmission portfolio, String interactiveOperationId) {
        var tree = treeFor(frozen, scope);
        try {
            frozen.getAnalysisScope().validateRoots(tree.stream().map(TaxonomyNodeDto::getCode)
                    .collect(java.util.stream.Collectors.toSet()));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage(), invalid);
        }
        Authority authority = frozen.getContinuationAuthority() == null ? null : mapper.readValue(frozen.getContinuationAuthority(), Authority.class);
        var binding = authority == null ? null : authority.binding();
        try (var ignored = providers == null ? null : providers.withRequestProvider(frozen.getProvider(), binding);
             var reasons = AnalysisReasonContext.open(frozen.getAnalysisReasonLength());
                 var language = AnalysisLanguageContext.open(frozen.getAnalysisLanguage())) {
            // A claim may authorize execution only after its server-captured authority matches.
            // Standalone local callers without a provider envelope bind their policy in this scope.
            var relation = captureRelationPolicy(authority);
            var compatible = validateAuthority(authority == null
                    ? authority(frozen.getProvider(), binding, tree, relation.fingerprint()) : authority, tree, relation.fingerprint(), portfolio);
            String signature = signature(frozen, tree, compatible);
            var claim = claim(frozen, scope, signature, tree, heartbeat != null, interactiveOperationId);
            return new Execution(claim, null, frozen, binding, scope, captureBudgetPolicy(claim, compatible), relation.templates());
        }
    }
    private AnalysisContinuationStore.Claim claim(AnalysisRequest frozen, WorkspaceContext scope, String signature,
            java.util.List<TaxonomyNodeDto> tree, boolean local, String interactiveOperationId) {
        if (interactiveOperationId != null)
            return store.beginInteractive(frozen, scope, signature, tree, local, interactiveOperationId);
        return local ? store.beginLocal(frozen, scope, signature, tree) : store.begin(frozen, scope, signature, tree);
    }

    public Execution beginDistributed(AnalysisRequest request, String username, WorkspaceContext scope, int maxNodes) {
        return beginDistributed(request, username, scope, maxNodes, null);
    }

    public Execution beginDistributed(AnalysisRequest request, String username, WorkspaceContext scope, int maxNodes, String interactiveOperationId) {
        authorize(username, scope);
        var replay = extensionReplay(request, scope); if (replay != null) return replay;
        if (providers == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Frozen provider authority is unavailable");
        var frozen = frozenRequest(request, username, scope, maxNodes, admissionModels, null);
        String provider = frozen.getProvider();
        var tree = treeFor(frozen, scope);
        try { frozen.getAnalysisScope().validateRoots(tree.stream().map(TaxonomyNodeDto::getCode).collect(java.util.stream.Collectors.toSet())); }
        catch (IllegalArgumentException invalid) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage(), invalid); }
        Authority authority = frozen.getContinuationAuthority() == null ? null : mapper.readValue(frozen.getContinuationAuthority(), Authority.class);
        var pluginBinding = authority == null ? providers.captureProviderBinding(provider) : authority.binding();
        try (var ignored = providers.withRequestProvider(provider, pluginBinding);
             var reasons = AnalysisReasonContext.open(frozen.getAnalysisReasonLength());
                 var language = AnalysisLanguageContext.open(frozen.getAnalysisLanguage())) {
            var relation = captureRelationPolicy(authority);
            var compatible = validateAuthority(authority == null
                    ? authority(provider, pluginBinding, tree, relation.fingerprint()) : authority, tree, relation.fingerprint());
            String signature = signature(frozen, tree, compatible);
            var claim = claim(frozen, scope, signature, tree, false, interactiveOperationId);
            var budget = captureBudgetPolicy(claim, compatible);
            var binding = claim.completedResult() == null ? new AnalysisContinuationBinding(claim.id(), claim.token(), signature,
                    llm.recoveryPolicyFingerprint(provider), AnalysisCheckpointSession.digest(relation.fingerprint()),
                    budget == null ? 0 : budget.sourceCohortSize(), budget) : null;
            return new Execution(claim, binding, frozen, pluginBinding, scope, budget, null);
        }
    }
    private AnalysisRequest freezeGenerationContract(AnalysisRequest request, WorkspaceContext scope) {
        var original = store.originalRequest(request.getContinuationId(), scope);
        if (original.isPresent()) {
            var saved = original.get().getAnalysisReasonLength();
            if (request.getAnalysisReasonLength() != null
                    && request.getAnalysisReasonLength() != AnalysisReasonContext.effective(saved))
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "The analysis reason length belongs to the saved run; start a new analysis to change it");
            request.setAnalysisReasonLength(saved);
            var savedLanguage = original.get().getAnalysisLanguage();
            if (request.getAnalysisLanguage() != null && request.getAnalysisLanguage() != savedLanguage)
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "The analysis language belongs to the saved run; start a new analysis to change it");
            request.setAnalysisLanguage(savedLanguage);
        } else {
            request.setAnalysisReasonLength(request.getAnalysisReasonLength() != null
                    ? request.getAnalysisReasonLength() : AnalysisReasonContext.effective(llm.resolveAnalysisReasonLength(null)));
            request.setAnalysisLanguage(AnalysisLanguageContext.resolveCurrentRequest(request.getAnalysisLanguage()));
        }
        return original.orElse(null);
    }
    /** Check funding for a project continuation without claiming work or initializing the call ledger. */
    public String portfolioRelationFundingProblem(String id, String username, WorkspaceContext scope,
            WorkspaceActorAccess.AnalysisOwner owner, RelationSearchBudget recordedBudget) {
        authorize(username, scope, owner);
        var configured = relations == null ? null : relations.executionBudget();
        if (configured == null && recordedBudget == null) return null;
        int spent = store.observedRelationCallsSpent(id, scope);
        int slice = configured == null ? recordedBudget.callsPerSlice() : configured.maxCalls();
        int total = configured == null ? recordedBudget.maxTotalCalls() : configured.maxTotalCalls();
        return relationFundingProblem(spent, slice, total);
    }

    public static String relationFundingProblem(int spent, int callsPerSlice, int total) {
        boolean german = "de".equals(org.springframework.context.i18n.LocaleContextHolder.getLocale().getLanguage());
        if (spent >= total) {
            String usage = spent + "/" + total;
            return german
                    ? "TOTAL_CALL_BUDGET: " + usage + " Relationsprüfungen verbraucht. Für die Fortsetzung muss das Gesamtbudget in den Servereinstellungen erhöht werden."
                    : "TOTAL_CALL_BUDGET: " + usage + " relation evaluations spent. Increase the total budget in Server settings to continue.";
        }
        if (callsPerSlice == 0) {
            return german
                    ? "CALL_BUDGET: Das Startbudget erlaubt 0 Relationsprüfungen. Erhöhen Sie das Startbudget in den Servereinstellungen, um fortzusetzen."
                    : "CALL_BUDGET: The initial budget allows 0 relation evaluations. Increase the initial budget in Server settings to continue.";
        }
        return null;
    }

    private RequirementRelationSearch.BudgetPolicy captureBudgetPolicy(AnalysisContinuationStore.Claim claim,
            RelationRecoveryPolicy.Compatible compatible) {
        if (claim.completedResult() != null || relations == null) return null;
        var budget = relations.executionBudget();
        var previous = claim.previousRelations();
        int cohort = previous != null && previous.budget() != null ? previous.budget().sourceCohortSize()
                : compatible == null ? 0 : compatible.sourceCohortSize();
        if (cohort == 0) cohort = budget.maxSources();
        cohort = store.freezeRelationSourceCohort(claim, cohort);
        return new RequirementRelationSearch.BudgetPolicy(budget.maxCalls(), budget.maxTotalCalls(), store.relationCallsSpent(claim),
                budget.autoContinue(), budget.maxSources(), budget.maxWorkItems(), cohort,
                compatible == null ? RequirementRelationSearch.BatchSchedule.FAIR_COHORTS_ORDERED_DESCENT : compatible.batchSchedule());
    }
    /** Exact equality for snapshot reuse. A compatible legacy continuation policy cannot satisfy this check. */
    public String portfolioReuseProblem(AnalysisResult snapshot, AnalysisRequest target,
            PortfolioAdmission admission, String username, WorkspaceContext scope) {
        authorize(username, scope);
        var expected = snapshot.getRecovery();
        var retained = store.findEvidence(expected.id(), scope).orElse(null);
        if (retained == null) return "CONTEXT_UNRECORDED";
        if (!expected.equals(retained.recovery()) || !"COMPLETED".equals(expected.state())
                || retained.clusterOperationId() != null || !expected.openQuestions().isEmpty())
            return "SOURCE_INCOMPLETE";
        if (retained.result() == null || !AnalysisEvidenceFingerprint.digestJson(mapper, snapshot)
                .equals(AnalysisEvidenceFingerprint.digestJson(mapper, retained.result())))
            return "SOURCE_EVIDENCE_CHANGED";
        var saved = retained.request();
        if (saved == null || saved.getContinuationAuthority() == null) return "CONTEXT_UNRECORDED";
        if (!Objects.equals(saved.getBusinessText(), target.getBusinessText())) return "WHOLE_SOURCE_CHANGED";
        if (!Objects.equals(saved.getModelBinding(), target.getModelBinding())) return "PROJECT_MODEL_CHANGED";
        if (!Objects.equals(saved.getAnalysisScope(), target.getAnalysisScope())
                || !Objects.equals(saved.getMaxArchitectureNodes(), target.getMaxArchitectureNodes())
                || saved.isIncludeArchitectureView() != target.isIncludeArchitectureView()
                || saved.getAnalysisReasonLength() != target.getAnalysisReasonLength()
                || saved.getAnalysisLanguage() != target.getAnalysisLanguage()) return "ANALYSIS_OPTIONS_CHANGED";
        if (!Objects.equals(saved.getCandidateCohort(), admission.cohort())) return "CANDIDATES_CHANGED";
        var original = mapper.readValue(saved.getContinuationAuthority(), Authority.class);
        if (!Objects.equals(original.provider(), admission.provider())
                || !Objects.equals(original.binding(), admission.binding())) return "PROVIDER_CHANGED";
        if (providers == null || relations == null) return "CONTEXT_UNRECORDED";
        try (var ignored = providers.withRequestProvider(admission.provider(), admission.binding());
             var reasons = AnalysisReasonContext.open(target.getAnalysisReasonLength());
             var language = AnalysisLanguageContext.open(target.getAnalysisLanguage())) {
            if (observedInferenceIdentity(admission.provider()) == null) return "MODEL_REVISION_UNAVAILABLE";
            var basis = reuseBasis(admission);
            if (original.reuse() == null || basis == null || !Objects.equals(snapshot.getPortfolioReuseWitness(),
                    AnalysisEvidenceFingerprint.digestJson(mapper, original.reuse()))) return "CONTEXT_UNRECORDED";
            if (!Objects.equals(original.reuse().decisionBasis(), basis.decisionBasis())) return "DECISION_BASIS_CHANGED";
            if (!Objects.equals(original.reuse().modelIdentity(), basis.modelIdentity())) return "PROVIDER_CHANGED";
            if (!Objects.equals(original.reuse().executionBudget(), basis.executionBudget())) return "ANALYSIS_OPTIONS_CHANGED";
            var tree = treeFor(target, scope);
            String policy = currentRelationFingerprint();
            var current = authority(admission.provider(), admission.binding(), tree, policy);
            if (!Objects.equals(original.catalogueHash(), current.catalogueHash())) return "CATALOGUE_CHANGED";
            if (!Objects.equals(original.scoringPolicy(), current.scoringPolicy())
                    || !Objects.equals(original.relationPolicy(), current.relationPolicy())) return "PROMPT_POLICY_CHANGED";
            // The execution signature binds the complete serialized cohort and its review policy.
            String signature = signature(target, tree, new RelationRecoveryPolicy.Compatible(policy, 0));
            return store.matchesSourceSignature(expected.id(), scope, signature) ? null : "PROCEDURE_CHANGED";
        }
    }

    /** Authorized read-only evidence lookup; ordinary recovery reads retain their existing expiry lifecycle. */
    public AnalysisContinuationStore.Snapshot readEvidence(String id, String username, WorkspaceContext scope) {
        authorize(username, scope); return store.readEvidence(id, scope);
    }
    public java.util.Optional<AnalysisContinuationStore.Snapshot> latestInteractive(String username, WorkspaceContext scope, Long startedAfter) {
        authorize(username, scope);
        return store.latestInteractive(scope, startedAfter);
    }

    public AnalysisContinuationStore.Snapshot read(String id, String username, WorkspaceContext scope) {
        return read(id, username, scope, false);
    }

    public AnalysisContinuationStore.Snapshot read(String id, String username, WorkspaceContext scope, boolean omitRunningResult) {
        authorize(username, scope);
        return omitRunningResult ? store.observe(id, scope) : store.read(id, scope);
    }
    public boolean hasBlockingBudgetQuestions(String id, String username, WorkspaceContext scope) {
        return hasBlockingBudgetQuestions(id, username, scope, workspaceActors::owns);
    }
    public boolean hasBlockingBudgetQuestions(String id, String username, WorkspaceContext scope,
            WorkspaceActorAccess.AnalysisOwner owner) {
        authorize(username, scope, owner);
        return store.hasBlockingBudgetQuestions(id, scope);
    }
    public boolean hasBlockingBudgetQuestions(String id, String username, WorkspaceContext scope,
            WorkspaceActorAccess.AnalysisOwner owner, String functionalSource,
            java.util.List<com.taxonomy.dto.FunctionalDesign.Clarification> clarifications) {
        authorize(username, scope, owner);
        return store.hasBlockingBudgetQuestions(id, scope, functionalSource, clarifications);
    }
    public AnalysisContinuationStore.Snapshot cancel(String id, String username, WorkspaceContext scope) {
        authorize(username, scope);
        var snapshot = store.read(id, scope);
        if (snapshot.result() == null || snapshot.result().getTree() == null) {
            var tree = treeFor(snapshot.request(), scope);
            snapshot = store.cancel(id, scope, tree, signature(snapshot.request(), tree));
        } else snapshot = store.cancel(id, scope);
        var cancelled = snapshot;
        String operation = store.boundOperation(id);
        if (operation != null && clusterStore != null) {
            clusterStore.cancel(clusterStore.authorize(operation, username, scope));
            return store.read(id, scope); // Include relation work committed before cluster cancellation.
        }
        return cancelled;
    }
    public LlmCallDetail detail(String id, String key, String username, WorkspaceContext scope) {
        authorize(username, scope); return store.detail(id, key, scope);
    }
    private java.util.List<TaxonomyNodeDto> treeFor(AnalysisRequest request, WorkspaceContext workspace) {
        try (var ignored = request != null && request.getCandidateCohort() != null
                ? AdmittedCatalogue.openForCandidates(catalogueSnapshots, request.getModelBinding(), workspace)
                : AdmittedCatalogue.open(catalogueSnapshots, request == null ? null : request.getModelBinding(), workspace)) {
            return catalogue.getFullTree();
        }
    }

    private String signature(AnalysisRequest request, java.util.List<TaxonomyNodeDto> tree) {
        return signature(request, tree, null);
    }
    private String signature(AnalysisRequest request, java.util.List<TaxonomyNodeDto> tree,
            RelationRecoveryPolicy.Compatible compatible) {
        try (var reasons = AnalysisReasonContext.open(request.getAnalysisReasonLength());
                 var language = AnalysisLanguageContext.open(request.getAnalysisLanguage())) {
        var saved = request.getContinuationAuthority() == null ? null
                : mapper.readValue(request.getContinuationAuthority(), Authority.class);
        var relationPolicy = compatible == null ? relationPolicy(saved, captureRelationPolicy(saved).fingerprint()) : compatible;
        String legacy = AnalysisEvidenceFingerprint.digestJson(mapper, new String[]{"resumable-scoring-v1", request.getBusinessText(),
                Boolean.toString(request.isIncludeArchitectureView()), String.valueOf(request.getMaxArchitectureNodes()),
                llm.recoveryPolicyFingerprint(request.getProvider())}, tree,
                relationPolicy.fingerprint());
        // Preserve existing durable identities while freezing additional semantic inputs.
        if (!request.getAnalysisScope().legacyFull() || request.getAnalysisScope().architectureFragments()
                || request.getAnalysisScope().publicAdministrationRevision() != null) legacy = AnalysisCheckpointSession.digest(legacy, "analysis-scope-v1",
                mapper.writeValueAsString(request.getAnalysisScope()));
        String reasoned = request.getAnalysisReasonLength() == null ? legacy : AnalysisCheckpointSession.digest(legacy,
                AnalysisReasonContext.POLICY, request.getAnalysisReasonLength().value());
        if (request.getAnalysisLanguage() != null) reasoned = AnalysisCheckpointSession.digest(reasoned,
                AnalysisLanguageContext.POLICY, request.getAnalysisLanguage().value());
        if (request.getModelBinding() != null) reasoned = AnalysisCheckpointSession.digest(reasoned,
                "architecture-model-v1", mapper.writeValueAsString(request.getModelBinding()));
        if (request.getCandidateCohort() != null) reasoned = AnalysisCheckpointSession.digest(reasoned,
                request.getCandidateCohort().reviewPolicy(), mapper.writeValueAsString(request.getCandidateCohort()));
        if (request.getTaxonomySourceContinuationId() != null) reasoned = AnalysisCheckpointSession.digest(reasoned,
                "retained-taxonomies-v1", request.getTaxonomySourceContinuationId(), String.valueOf(request.getTaxonomySourceVersion()),
                mapper.writeValueAsString(request.getTaxonomyRequestedScope()));
        return request.getRelationSourceContinuationId() == null ? reasoned
                : AnalysisCheckpointSession.digest(reasoned, "retained-relations-v1", request.getRelationSourceContinuationId(),
                        String.valueOf(request.getRelationSourceVersion()));
        }
    }
    private void authorize(String username, WorkspaceContext scope) {
        authorize(username, scope, workspaceActors::owns);
    }
    private void authorize(String username, WorkspaceContext scope, WorkspaceActorAccess.AnalysisOwner owner) {
        if (scope == null || !Objects.equals(username, scope.username()) || scope.workspaceId() == null)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An owned workspace is required");
        var workspace = workspaces.getWorkspaceById(scope.workspaceId());
        if (workspace == null || workspace.isArchived() || workspace.isShared()
                || !owner.owns(username, workspace))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Analysis workspace not found");
    }
    public final class Execution implements AutoCloseable {
        private final AnalysisContinuationStore.Claim claim;
        private final AnalysisCheckpointSession session;
        private final com.taxonomy.analysis.service.LlmTransportMeter.Scope inferenceBudget;
        private boolean completed;
        private boolean closed;
        private boolean interruptionAuthorized;
        private final AnalysisContinuationBinding distributedBinding;
        private final AnalysisRequest frozenRequest;
        private final WorkspaceContext workspace;
        private final PluginInvocation providerBinding;
        private final RequirementRelationSearch.BudgetPolicy relationBudget;
        Execution(AnalysisContinuationStore.Claim claim) { this(claim, null, null, null, null); }
        Execution(AnalysisContinuationStore.Claim claim, AnalysisContinuationBinding binding, AnalysisRequest request,
                PluginInvocation pluginBinding, WorkspaceContext workspace) {
            this(claim, binding, request, pluginBinding, workspace,
                    binding == null ? captureBudgetPolicy(claim, null) : binding.relationBudget(), null);
        }
        private Execution(AnalysisContinuationStore.Claim claim, AnalysisContinuationBinding binding, AnalysisRequest request,
                PluginInvocation pluginBinding, WorkspaceContext workspace,
                RequirementRelationSearch.BudgetPolicy budget, RelationSearchProtocol.Templates templates) {
            this.workspace = workspace;
            this.claim = claim; distributedBinding = binding; frozenRequest = request; providerBinding = pluginBinding;
            relationBudget = budget;
            java.util.function.Predicate<AnalysisCheckpointSession.Question> work = request == null || request.getTaxonomyRequestedScope() == null
                    || claim.completedResult() != null || binding != null ? null : store.taxonomyWork(claim);
            session = claim.completedResult() != null || binding != null ? null : new AnalysisCheckpointSession(new AnalysisCheckpointSession.Store() {
                public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question q) {
                    return work == null ? store.prepare(claim, q) : store.prepare(claim, q, work.test(q));
                }
                public RelationSearchReport previousRelations() {
                    return claim.previousRelations();
                }
                public com.taxonomy.dto.FunctionalDesign previousFunctionalDesign() {
                    return claim.previousFunctionalDesign();
                }
                public java.util.List<java.util.List<com.taxonomy.reformulation.Statement.SourceSpan>> pendingFunctionalPackets() {
                    return store.pendingFunctionalPackets(claim);
                }
                public java.util.List<AnalysisCheckpointSession.FunctionalAnswer> functionalAnswers() {
                    return store.functionalAnswers(claim);
                }
                public int sourceCohortSize() { return relationBudget == null ? 0 : relationBudget.sourceCohortSize(); }
                public RequirementRelationSearch.BudgetPolicy relationBudget() { return relationBudget; }
                public int relationCallsSpent() { return store.relationCallsSpent(claim); }
                public void beforeRelationCall(int maximum) { store.beforeRelationCall(claim, maximum); }
                public boolean supportsDerivedRelationEvidence() { return true; }
                public boolean hasRelationEvidence(AnalysisCheckpointSession.Question question) {
                    return store.hasRelationEvidence(claim, question, null);
                }
                public boolean adoptRelationEvidence(AnalysisCheckpointSession.Question parent, AnalysisCheckpointSession.Question child,
                        String parentDigest, LlmCallDetail detail) {
                    return store.adoptRelationEvidence(claim, parent, child, parentDigest, detail, null);
                }
                public void supersedeEvidence(String kind, String provider, java.util.function.Predicate<AnalysisCheckpointSession.Question> covered) {
                    store.supersedeEvidence(claim, kind, provider, covered, null);
                }
                public void supersedeEvidence(String kind, String provider, java.util.Set<String> singletonCodes,
                        java.util.function.Predicate<AnalysisCheckpointSession.Question> covered) {
                    store.supersedeEvidence(claim, kind, provider, singletonCodes, covered, null);
                }
                public void finish(AnalysisCheckpointSession.Question q, String state, LlmCallDetail detail) {
                    var completion = store.finish(claim, q, state, detail);
                    if ("SUCCESS".equals(state) && completion == AnalysisContinuationStore.CheckpointCompletion.STORAGE_LIMIT)
                        throw new AnalysisStoppedException(AnalysisStoppedException.Reason.AWAITING_DECISION);
                }
                public void releaseUnsent(AnalysisCheckpointSession.Question q, LlmCallDetail detail, boolean debited) {
                    store.releaseUnsent(claim, q, detail, debited, null);
                }
                public void checkActive() {
                    String state = store.state(claim);
                    if ("CANCELLED".equals(state)) throw new AnalysisStoppedException(AnalysisStoppedException.Reason.CANCELLED);
                    if ("PAUSED".equals(state)) throw new AnalysisStoppedException(AnalysisStoppedException.Reason.AWAITING_DECISION);
                }
            }, templates);
            // Project budget continuation is admitted only on the local path. The shared physical
            // allowance covers functional preparation and relations without charging F work to the R ledger.
            inferenceBudget = session == null || budget == null || claim.firstClaim() && claim.retainedAnalysis() == null
                    || claim.previousRelations() == null && claim.retainedAnalysis() == null
                    ? null : com.taxonomy.analysis.service.LlmTransportMeter.limitInferenceCalls(budget.automatic()
                            ? Math.max(0, budget.maxTotalCalls() - budget.callsBeforeExecution()) : budget.callsPerSlice());
            watchAfterCommit();
        }

        private void watchAfterCommit() {
            if (!claim.renewable()) return;
            if (!TransactionSynchronizationManager.isSynchronizationActive()) {
                heartbeat.watch(claim);
                return;
            }
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() {
                    if (!closed && !completed) heartbeat.watch(claim);
                }
            });
        }

        public AnalysisContinuationBinding binding() { return distributedBinding; }
        public AnalysisLanguage analysisLanguage() {
            return frozenRequest == null ? null : frozenRequest.getAnalysisLanguage();
        }
        public AnalysisReasonLength analysisReasonLength() {
            return AnalysisReasonContext.effective(frozenRequest == null ? null : frozenRequest.getAnalysisReasonLength());
        }
        public com.taxonomy.analysis.usecase.AnalyzeRequirementCommand bind(com.taxonomy.analysis.usecase.AnalyzeRequirementCommand command) {
            if (frozenRequest == null) return command.withContinuationBinding(distributedBinding);
            return new com.taxonomy.analysis.usecase.AnalyzeRequirementCommand(frozenRequest.getBusinessText(), frozenRequest.isIncludeArchitectureView(),
                    frozenRequest.getMaxArchitectureNodes(), frozenRequest.getProvider(), command.username(), command.workspaceContext(), command.provenance(),
                    frozenRequest.getAnalysisScope(), providerBinding, distributedBinding, analysisReasonLength(), claim.retainedAnalysis(), analysisLanguage(), frozenRequest.getModelBinding(),
                    frozenRequest.getCandidateCohort());
        }
        public AnalysisResult replay() { return claim.completedResult(); }
        public AnalysisResult complete(AnalysisResult result) {
            if (result != null) {
                result.setPortfolioReuseWitness(null);
                if (claim.firstClaim() && distributedBinding == null && frozenRequest != null
                        && frozenRequest.getContinuationAuthority() != null) {
                    var authority = mapper.readValue(frozenRequest.getContinuationAuthority(), Authority.class);
                    var basis = authority.reuse();
                    if (basis != null && providers != null
                            && Objects.equals(basis.modelIdentity(), observedInferenceIdentity(authority.provider())))
                        result.setPortfolioReuseWitness(AnalysisEvidenceFingerprint.digestJson(mapper, basis));
                }
            }
            AnalysisResult completedResult = store.completeWithFallback(claim, result, () -> treeFor(frozenRequest, workspace));
            completed = true;
            if (claim.renewable()) heartbeat.unwatch(claim);
            return completedResult;
        }

        /** Only an authorized settlement may turn the exact running portfolio item into a failure. */
        public boolean canSettlePortfolioFailure() {
            return !claim.renewable() || completed || interruptionAuthorized;
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            if (claim.renewable()) heartbeat.unwatch(claim);
            if (session != null) session.close();
            if (inferenceBudget != null) inferenceBudget.close();
            if (!completed && claim.completedResult() == null) {
                if (claim.renewable()) interruptionAuthorized = store.interruptLocal(claim);
                else {
                    String operation = distributedBinding == null ? null : store.boundOperation(claim.id());
                    if (operation == null || !store.owns(claim, operation)) store.interrupted(claim);
                }
            }
        }
    }
}
