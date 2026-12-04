package com.taxonomy.analysis.reformulation;

import com.taxonomy.analysis.dto.AiTargetDtos.*;
import com.taxonomy.analysis.service.*;
import com.taxonomy.reformulation.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScopedCatalogueReconciliationTest {
    private final ObjectMapper json = new ObjectMapper();
    private final BoundedReconciliation planner = new BoundedReconciliation(json);
    private final ReformulationDocument doc = BoundedReconciliationTest.phaseA();
    private final ReformulationBaseline baseline = BoundedReconciliationTest.baseline(doc);

    @Test void globalAliasKeepsItsSectionsConditionsAndAnswerWhileEveryAttachmentIsReviewed() {
        var old = doc.questions().getFirst();
        var schema = new DecisionQuestion.AnswerSchema(old.answerSchema().kind(), old.answerSchema().options(), null, null, null,
                Map.of(), List.of(), List.of(new DecisionQuestion.AnswerSchema.AnswerCondition("prerequisite", List.of("true"))));
        var alias = new DecisionQuestion("previous-id", old.key(), "Previously recorded wording", old.discoveries(),
                old.affectedStatementIds(), schema, List.of("prerequisite"), List.of(), old.consequences(), DecisionQuestion.State.OPEN);
        var question = new DecisionQuestion(old.id(), old.key(), old.wording(), old.discoveries(), old.affectedStatementIds(),
                schema, List.of("prerequisite"), List.of(), old.consequences(), old.state(), List.of(alias.id()),
                List.of(alias.origin()), List.of());
        var prerequisite = new DecisionQuestion("prerequisite", new DecisionQuestion.Key("capture", "applicable", "global"),
                "Is this case applicable?", List.of(), List.of(), new DecisionQuestion.AnswerSchema(
                DecisionQuestion.AnswerSchema.Kind.BOOLEAN, List.of(), null, null, null), List.of(), List.of(question.id()),
                "Determines applicability", DecisionQuestion.State.OPEN);
        var answer = new DecisionAnswer("answer", alias.id(), "proposal", 1, List.of("terminal"), DecisionQuestion.State.ANSWERED,
                "reviewer", Instant.EPOCH, "Conditional decision");
        var sections = doc.sections().stream().map(s -> new Section(s.id(),s.taxonomyCode(),s.title(),s.summary(),
                s.children(),s.statementIds(),List.of(alias.id()))).toList();
        var round = new ReconciliationInput(baseline, 1, sections, doc.statements(), List.of(question,prerequisite), List.of(answer),
                Map.of("edge", "{\"sourceCode\":\"CI\",\"targetCode\":\"CO\",\"reviewStatus\":\"PROPOSED\"}"),
                Map.of("joint",List.of("s-CI","s-CO")), List.of("s-BP"));
        var builder = new ReconcilePromptBuilder(json, baseline);
        var budget = new AiPromptBudgetPolicy(null);
        var target = target(55_000,55_000,13_750);
        var plan = planner.plan(round, v -> budget.requireWithinBudget(builder.build(v, "\u0000".repeat(256)),target));
        var details = plan.views().stream().filter(v -> v.scope() == BoundedReconciliation.Scope.DETAIL).toList();
        assertTrue(details.stream().allMatch(v -> v.attachmentIds() != null));
        var ids = new HashSet<String>();
        for (var v : details) {
            var prompt = builder.build(v, null);
            var data = json.readTree(prompt.substring(prompt.indexOf("\nRECONCILIATION_DATA_JSON\n") + "\nRECONCILIATION_DATA_JSON\n".length()));
            assertEquals(baseline.originalText(), data.at("/baseline/originalText").asText());
            ids.addAll(data.at("/frozenNodeContext/descriptions").propertyNames());
            if (v.input().questions().contains(question)) {
                assertEquals(sections, v.input().sections());
                assertTrue(v.input().answers().contains(answer));
                assertTrue(v.input().statements().contains(doc.statements().getFirst()));
                assertTrue(v.attachmentIds().size() < sections.size());
                assertEquals("previous-id", data.at("/questions/0/origins/0/id").asText());
                assertEquals("prerequisite", data.at("/questions/0/answerSchema/applicability/0/questionId").asText());
            }
            if (!v.input().questions().contains(question)) {
                var response = """
                        {"affectedSectionIds":[],"sourceResolutions":[{"questionId":"previous-id","values":["terminal"],
                        "rationale":"Source quote","sourceSpans":[{"start":0,"end":3,"exactText":"The"}]}],"findings":[]}
                        """;
                assertEquals("Unknown question", assertThrows(IllegalArgumentException.class,
                        () -> new ReconcileResponseParser(json).parse(response, v.input())).getMessage());
            }
        }
        assertEquals(new HashSet<>(sections.stream().map(Section::id).toList()),ids);
        assertTrue(details.stream().anyMatch(v -> v.input().questions().contains(question)));
        assertTrue(details.stream().anyMatch(v -> v.input().boundaryEdges().equals(round.boundaryEdges())));
        assertTrue(plan.views().size() <= 17);
    }

    @Test void budgetUsesInclusiveCodePointAndByteLimitsAndPersistsOnlyCounts() {
        String emoji = "😀";
        assertEquals(4, emoji.getBytes(StandardCharsets.UTF_8).length);
        var round = empty(baseline);
        var policy = new AiPromptBudgetPolicy(null);
        planner.plan(round, v -> policy.requireWithinBudget(emoji,target(1,4,1)));
        var failure = assertThrows(ReconciliationBudgetException.class, () -> planner.plan(round,
                v -> policy.requireWithinBudget(emoji,target(1,3,1)))).detail();
        assertEquals(ReconciliationBudgetFailure.Reason.MINIMUM_ENVELOPE,failure.reason());
        assertEquals(new ReconciliationBudgetFailure.Envelope(1,1,4,3,1,1),failure.envelope());
        assertFalse(json.writeValueAsString(failure).contains(emoji));
    }

    @Test void originalThatCannotFitFailsBeforeAnyReviewTransport() {
        var registry = mock(LlmGatewayRegistry.class);
        var config = mock(LlmProviderConfig.class);
        var gateway = mock(LlmGateway.class);
        when(config.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
        when(registry.getGatewayById(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(gateway);
        var policy = new AiPromptBudgetPolicy(null);
        doAnswer(call -> { policy.requireWithinBudget(call.getArgument(0,String.class), target(10,10,3)); return null; })
                .when(gateway).validatePromptBudget(anyString());
        var service = new NodeReformulationService(registry,config,json);
        var failure = assertThrows(ReconciliationBudgetException.class,
                () -> service.reconcileBounded(empty(baseline),ReformulationStepExecutor.direct()));
        assertEquals(ReconciliationBudgetFailure.Reason.MINIMUM_ENVELOPE,failure.detail().reason());
        verify(gateway,never()).sendHttpRequest(anyString(),any());
        verify(gateway,never()).sendHttpRequest(anyString(),any(),any());
    }

    @Test void singleDependencyAndViewLimitHaveDifferentReasons() {
        var round = new ReconciliationInput(baseline,1,doc.sections(),doc.statements(),doc.questions(),List.of(),
                Map.of(),Map.of(),List.of());
        var failure = assertThrows(ReconciliationBudgetException.class, () -> planner.plan(round,
                BoundedReconciliationTest.budget(v -> v.input().sections().isEmpty()))).detail();
        assertEquals(ReconciliationBudgetFailure.Reason.DEPENDENCY_CLOSURE,failure.reason());
        assertEquals(ReconciliationBudgetFailure.ItemKind.SECTION,failure.itemKind());
        assertEquals(1,failure.itemOrdinal());

        var entries = json.createArrayNode();
        var entry = json.readTree(baseline.frozenContext().get("inheritedDecisionContext")).get(0);
        for (int i=0;i<17;i++) entries.add(entry);
        var context = new HashMap<>(baseline.frozenContext());
        context.put("inheritedDecisionContext",entries.toString());
        var archived = new ReformulationBaseline(baseline.scope(),baseline.sourceVersionId(),baseline.originalText(),
                baseline.originalTextHash(),baseline.snapshotId(),baseline.snapshotPayload(),context,baseline.language(),baseline.algorithmVersion());
        var limit = assertThrows(ReconciliationBudgetException.class, () -> planner.plan(empty(archived), BoundedReconciliationTest.budget(
                v -> v.scope() != BoundedReconciliation.Scope.ARCHIVE
                        || json.readTree(v.input().baseline().frozenContext().get("inheritedDecisionContext")).size() == 1))).detail();
        assertEquals(ReconciliationBudgetFailure.Reason.VIEW_LIMIT,limit.reason());
        assertEquals(17,limit.admittedViews());
        assertEquals(16,limit.maxViews());
        assertNull(limit.envelope());
        var single = assertThrows(ReconciliationBudgetException.class, () -> planner.plan(empty(archived),
                BoundedReconciliationTest.budget(v -> v.scope() != BoundedReconciliation.Scope.ARCHIVE))).detail();
        assertEquals(ReconciliationBudgetFailure.Reason.ARCHIVE_ENTRY,single.reason());
        assertEquals(1,single.itemOrdinal());
    }

    private static ReconciliationInput empty(ReformulationBaseline baseline) {
        return new ReconciliationInput(baseline,1,List.of(),List.of(),List.of(),List.of(),Map.of(),Map.of(),List.of());
    }

    private static AiTargetDescriptor target(int points,int bytes,int tokens) {
        return new AiTargetDescriptor("test", "test", "CUSTOM_OPENAI","test",AiTargetMode.REMOTE,AiTargetHealth.READY,
                true,false,false,new PromptBudget(points,bytes,tokens), "test",null);
    }
}
