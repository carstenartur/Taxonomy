package com.taxonomy.analysis.reformulation;

import com.taxonomy.analysis.dto.AiTargetDtos.*;
import com.taxonomy.analysis.service.*;
import com.taxonomy.reformulation.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.zip.GZIPInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Actual WQW round evidence and dependency-preserving section scope at the real prompt gate. */
class CrossTaxonomyRewordScopeTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SOURCE = "Web access and background processing must scale independently. Keep the complete original.";
    private static final String VERSION = "REWORD_SECTION_SCOPE_V2:";
    private static final ReconciliationResult EMPTY_REVIEW = new ReconciliationResult(List.of(), Map.of(), List.of());

    @Test
    void actualWqwCorrectionFitsTheSameGateAndRetainsEveryExcludedQuestionInTheDocument() throws IOException {
        JsonNode fixture;
        try (var raw = getClass().getResourceAsStream("/reformulation/wqw-reword-scope.json.gz")) {
            assertThat(raw).isNotNull();
            try (var input = new GZIPInputStream(raw)) { fixture = JSON.readTree(input); }
        }
        var baseline = JSON.treeToValue(fixture.path("baseline"), ReformulationBaseline.class);
        var before = JSON.treeToValue(fixture.path("phaseA"), ReformulationDocument.class);
        var review = JSON.treeToValue(fixture.path("roundOneReview"), ReconciliationResult.class);
        assertThat(before.sections()).hasSize(28);
        assertThat(before.questions()).hasSize(8);
        assertThat(before.sections().stream().filter(s -> s.id().equals("CR-1111")).findFirst().orElseThrow().questionIds()).isEmpty();
        String frozen = JSON.writeValueAsString(before);

        var target = new AiTargetDescriptor("fixture", "fixture", "CUSTOM_OPENAI", "fixture", AiTargetMode.REMOTE,
                AiTargetHealth.READY, true, false, false, new PromptBudget(120_000, 229_376, 30_000), "fixture", null);
        var policy = new AiPromptBudgetPolicy(null);
        var actualPrompts = new ArrayList<String>();
        var config = mock(LlmProviderConfig.class);
        var registry = mock(LlmGatewayRegistry.class);
        when(config.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
        when(config.isProviderConfigured(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(true);
        when(config.isCustomLlmStructuredOutputEnabled()).thenReturn(true);
        when(config.getMaxOutputTokens(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(8192);
        when(registry.getGatewayById(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(new LlmGateway() {
            @Override public String providerName() { return "fixture"; }
            @Override public String extractResponseText(String raw) { return raw; }
            @Override public void validatePromptBudget(String prompt) { policy.requireWithinBudget(prompt, target); }
            @Override public String sendHttpRequest(String prompt, String key) { throw new AssertionError("Structured contract required"); }
            @Override public String sendHttpRequest(String prompt, String key, LlmCompletionOptions options) {
                String budget = options.budgetText(prompt);
                validatePromptBudget(budget);
                actualPrompts.add(budget);
                var input = JSON.readTree(prompt.substring(prompt.indexOf("INPUT_DATA_JSON\n") + "INPUT_DATA_JSON\n".length()));
                var statementIds = new TreeSet<String>();
                var questionIds = new TreeSet<String>();
                input.path("directContributions").forEach(s -> statementIds.add(s.path("id").asText()));
                input.path("openDecisions").forEach(q -> questionIds.add(q.path("id").asText()));
                input.path("children").forEach(child -> {
                    child.path("statementProposals").forEach(s -> statementIds.add(s.path("id").asText()));
                    child.path("preservedStatementIds").forEach(s -> statementIds.add(s.asText()));
                    child.path("questionProposals").forEach(q -> questionIds.add(q.path("id").asText()));
                    child.path("preservedQuestionIds").forEach(q -> questionIds.add(q.asText()));
                });
                // Authored test reply; the regression does not create new model evidence.
                return JSON.writeValueAsString(Map.of("summary", "Scoped correction for " + input.path("nodeId").asText(),
                        "statementProposals", List.of(), "preservedStatementIds", statementIds,
                        "questionProposals", List.of(), "preservedQuestionIds", questionIds,
                        "uncoveredSourceRefs", List.of(), "conflictCandidates", List.of()));
            }
        });
        var nodes = spy(new NodeReformulationService(registry, config, JSON));
        doReturn(review, EMPTY_REVIEW).when(nodes).reconcile(any(ReconciliationInput.class));
        var inputs = new ArrayList<NodeSynthesisInput>();
        var steps = ReformulationStepExecutor.of((kind, input, type, work) -> {
            if (kind.equals("REWORD")) inputs.add((NodeSynthesisInput) input);
            return work.get();
        });

        var after = new CrossTaxonomyReconciler(nodes, JSON).reconcile(baseline, before, List.of(), List.of(), steps);

        assertThat(inputs).extracting(NodeSynthesisInput::nodeId).containsExactly("CR-1111", "CR-1000", "CR");
        assertThat(actualPrompts).hasSize(3);
        assertThat(inputs).allSatisfy(input -> {
            assertThat(input.openDecisions()).isEmpty();
            assertThat(input.baseline().originalText()).isEqualTo(baseline.originalText());
            assertThat(input.directContributions()).containsAll(before.statements());
            assertThat(input.preservationContract()).startsWith(VERSION);
        });
        assertThat(inputs.getFirst().boundaryEdges()).isNotEmpty().allSatisfy((id, value) -> {
            var edge = JSON.readTree(value);
            assertThat(edge.path("sourceCode").asText()).isNotBlank();
            assertThat(edge.path("targetCode").asText()).isNotBlank();
            assertThat(baseline.frozenContext().get("relationMappings")).contains(value);
        });
        assertThat(after.questions()).containsExactlyInAnyOrderElementsOf(before.questions());
        assertThat(after.statements()).containsAll(before.statements());
        assertThat(JSON.writeValueAsString(before)).isEqualTo(frozen);
        for (String budget : actualPrompts) {
            policy.requireWithinBudget(budget, target);
            System.out.println("WQW_REWORD_BUDGET characters=" + budget.codePointCount(0, budget.length())
                    + " bytes=" + budget.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        }
    }

    @ParameterizedTest
    @EnumSource(value = Statement.Provenance.class, names = {"ORIGINAL", "ADOPTED_SOURCE"})
    void sharedWholeOriginalDoesNotMakeAnIndependentQuestionLocal(Statement.Provenance provenance) {
        var source = source(provenance);
        var other = question("q-other", "UNRELATED", List.of(source.id()), List.of(), List.of(), List.of(), "UNRELATED");
        var target = section("TARGET", List.of(source.id()), List.of());
        var peer = section("UNRELATED", List.of(source.id()), List.of(other.id()));
        var before = document(List.of(target, peer), List.of(source), List.of(other));
        var inputs = new ArrayList<NodeSynthesisInput>();
        var after = new CrossTaxonomyReconciler(capturingNodes(inputs, "TARGET"), JSON)
                .reconcile(baseline(), before, List.of(), List.of());

        assertThat(inputs).singleElement().satisfies(input -> {
            assertThat(input.openDecisions()).isEmpty();
            assertThat(input.directContributions()).containsExactly(source);
            assertThat(input.nodeDescription()).doesNotContain("UNRELATED");
            assertThat(input.boundaryEdges()).containsKey("edge-1").doesNotContainKey("edge-2");
            assertThat(input.preservationContract()).startsWith(VERSION);
        });
        assertThat(after.questions()).containsExactly(other);
        assertThat(after.sections()).contains(peer);
    }

    @Test
    void explicitSectionScopeRetainsAQuestionWithoutASectionQuestionListEntry() {
        var source = source(Statement.Provenance.ORIGINAL);
        var local = question("q-local-scope", "TARGET", List.of(source.id()), List.of(), List.of(), List.of(), "TARGET");
        var before = document(List.of(section("TARGET", List.of(source.id()), List.of())), List.of(source), List.of(local));
        var inputs = new ArrayList<NodeSynthesisInput>();
        var after = new CrossTaxonomyReconciler(capturingNodes(inputs, "TARGET"), JSON)
                .reconcile(baseline(), before, List.of(), List.of());

        assertThat(inputs).singleElement().satisfies(input -> assertThat(input.openDecisions()).containsExactly(local));
        assertThat(after.questions()).containsExactly(local);
    }

    @Test
    void localAliasesStatementDependenciesGlobalQuestionsAndTransitiveConditionsRetainTheirEvidence() {
        var source = source(Statement.Provenance.ORIGINAL);
        var local = new Statement("local", "Human section wording", List.of(), Statement.Provenance.MODEL_ADDITION,
                List.of("TARGET"), List.of("q-dependency-alias"), "Only with the selected method", Statement.EditingOrigin.HUMAN, "UNREVIEWED");
        var peerDetail = new Statement("peer-detail", "Exact referenced peer detail", List.of(), Statement.Provenance.MODEL_ADDITION,
                List.of("PEER"), List.of("q-deep"), null, Statement.EditingOrigin.MODEL, "UNREVIEWED");
        var explicit = question("q-explicit", "TARGET", List.of(local.id()), List.of("q-prerequisite-alias"),
                List.of("q-explicit-alias"), List.of(new DecisionQuestion.AnswerSchema.AnswerCondition("q-condition", List.of("Yes"))), "TARGET");
        var dependency = question("q-dependency", "DEPENDENCY", List.of(peerDetail.id()), List.of(), List.of("q-dependency-alias"), List.of(), "DEPENDENCY");
        var prerequisite = question("q-prerequisite", "PEER", List.of(), List.of(), List.of("q-prerequisite-alias"), List.of(), "PEER");
        var condition = question("q-condition", "CONDITION", List.of(), List.of(), List.of(), List.of(), "CONDITION");
        var deep = question("q-deep", "DEEP", List.of(), List.of(), List.of(), List.of(), "DEEP");
        var global = question("q-global", "GLOBAL", List.of(source.id()), List.of(), List.of(), List.of(), "global");
        var other = question("q-other", "UNRELATED", List.of(source.id()), List.of(), List.of(), List.of(), "UNRELATED");
        var questions = List.of(explicit, dependency, prerequisite, condition, deep, global, other);
        var before = document(List.of(section("TARGET", List.of(source.id(), local.id()), List.of("q-explicit-alias")),
                section("PEER", List.of(source.id(), peerDetail.id()), List.of()),
                section("UNRELATED", List.of(source.id()), List.of(other.id()))), List.of(source, local, peerDetail), questions);
        var oldAnswer = new DecisionAnswer("old", "q-explicit-alias", "proposal", 1, List.of("No"), DecisionQuestion.State.ANSWERED,
                "human", Instant.EPOCH, "Earlier decision");
        var newAnswer = new DecisionAnswer("new", "q-explicit", "proposal", 2, List.of("Yes"), DecisionQuestion.State.ANSWERED,
                "human", Instant.EPOCH.plusSeconds(1), "Corrected decision", null, "ANSWER", List.of("old"));
        var inputs = new ArrayList<NodeSynthesisInput>();
        String frozen = JSON.writeValueAsString(before);
        var after = new CrossTaxonomyReconciler(capturingNodes(inputs, "TARGET"), JSON)
                .reconcile(baseline(), before, List.of(oldAnswer, newAnswer), List.of());

        assertThat(inputs).singleElement().satisfies(input -> {
            assertThat(input.openDecisions()).extracting(DecisionQuestion::id)
                    .containsExactlyInAnyOrder("q-explicit", "q-dependency", "q-prerequisite", "q-condition", "q-deep", "q-global");
            assertThat(input.openDecisions()).anySatisfy(q -> {
                assertThat(q.id()).isEqualTo(explicit.id());
                assertThat(q.discoveries()).isEqualTo(explicit.discoveries());
                assertThat(q.aliases()).containsExactlyElementsOf(explicit.aliases());
                assertThat(q.answerSchema()).isEqualTo(explicit.answerSchema());
            });
            assertThat(input.directContributions()).containsExactlyInAnyOrder(source, local, peerDetail);
            assertThat(input.answers()).containsExactly(oldAnswer, newAnswer);
            assertThat(input.nodeDescription()).contains("Context TARGET", "Context PEER", "Context DEPENDENCY")
                    .doesNotContain("Context UNRELATED");
            assertThat(input.boundaryEdges()).containsKeys("edge-1", "edge-3").doesNotContainKey("edge-2");
            assertThat(JSON.readTree(input.boundaryEdges().get("edge-1")).path("sourceCode").asText()).isEqualTo("TARGET");
            assertThat(JSON.readTree(input.boundaryEdges().get("edge-1")).path("targetCode").asText()).isEqualTo("PEER");
        });
        assertThat(after.questions()).extracting(DecisionQuestion::id).containsExactlyInAnyOrderElementsOf(questions.stream().map(DecisionQuestion::id).toList());
        assertThat(after.questions()).contains(other, dependency, prerequisite, condition, deep, global);
        assertThat(JSON.writeValueAsString(before)).isEqualTo(frozen);
    }

    private static NodeReformulationService capturingNodes(List<NodeSynthesisInput> inputs, String target) {
        var nodes = mock(NodeReformulationService.class);
        when(nodes.reconcile(any(ReconciliationInput.class))).thenReturn(new ReconciliationResult(List.of(target), Map.of(),
                List.of(new ValidationReport.Finding(ValidationReport.Kind.SEMANTIC_REVIEW, "REWORD", "Review this section", List.of(), List.of()))), EMPTY_REVIEW);
        when(nodes.synthesize(any(NodeSynthesisInput.class), any(ReformulationStepExecutor.class))).thenAnswer(call -> {
            NodeSynthesisInput input = call.getArgument(0);
            inputs.add(input);
            return new NodeSynthesisResult(input.nodeId(), "Reviewed section", List.of(),
                    input.directContributions().stream().map(Statement::id).toList(), List.of(),
                    input.openDecisions().stream().map(DecisionQuestion::id).toList(), List.of(), List.of());
        });
        return nodes;
    }

    private static Statement source(Statement.Provenance provenance) {
        return new Statement("source", SOURCE, List.of(new Statement.SourceSpan(0, SOURCE.length(), SOURCE)), provenance,
                List.of(), List.of(), null, Statement.EditingOrigin.SOURCE, "UNREVIEWED");
    }

    private static DecisionQuestion question(String id, String node, List<String> affected, List<String> prerequisites,
            List<String> aliases, List<DecisionQuestion.AnswerSchema.AnswerCondition> conditions, String scope) {
        return new DecisionQuestion(id, new DecisionQuestion.Key(id, "choice", scope), "Which option for " + id + "?",
                List.of(new DecisionQuestion.Discovery(node, "Exact discovery " + node, "Retained rationale", List.of(), List.of(node),
                        node.equals("DEPENDENCY") ? List.of("edge-3") : List.of())), affected,
                new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.SINGLE_CHOICE, List.of("Yes", "No"), null, null, null,
                        Map.of(), List.of(), conditions), prerequisites, List.of(), "Retained consequences", DecisionQuestion.State.OPEN,
                aliases, List.of(), List.of());
    }

    private static Section section(String id, List<String> statements, List<String> questions) {
        return new Section(id, id, id, "Summary " + id, List.of(), statements, questions);
    }

    private static ReformulationDocument document(List<Section> sections, List<Statement> statements, List<DecisionQuestion> questions) {
        return new ReformulationDocument(SOURCE, sections, statements, questions, new ValidationReport(List.of()), List.of());
    }

    private static ReformulationBaseline baseline() {
        var scope = new ReformulationBaseline.Scope("repo", "workspace", "draft", 1, 1);
        var frozen = new HashMap<>(ReformulationPromptBuilder.freezeInteractive(Map.of()));
        frozen.put("catalogue", JSON.writeValueAsString(List.of("TARGET", "PEER", "DEPENDENCY", "CONDITION", "DEEP", "GLOBAL", "UNRELATED", "OUTSIDE")
                .stream().map(id -> Map.of("code", id, "description", "Context " + id)).toList()));
        frozen.put("relationMappings", JSON.writeValueAsString(List.of(
                Map.of("id", 1, "sourceCode", "TARGET", "targetCode", "PEER", "relationType", "SUPPLIES", "reviewStatus", "PROPOSED"),
                Map.of("id", 2, "sourceCode", "UNRELATED", "targetCode", "OUTSIDE", "relationType", "SUPPORTS", "reviewStatus", "PROPOSED"),
                Map.of("id", 3, "sourceCode", "PEER", "targetCode", "DEPENDENCY", "relationType", "USES", "reviewStatus", "PROPOSED"))));
        return ReformulationBaseline.freeze(new ReformulationBaseline.Source(scope, 1, SOURCE),
                new ReformulationBaseline.Snapshot(scope, "snapshot", 1, "{\"rawScores\":{}}"), frozen, "en", "v1");
    }
}
