package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.service.AnalysisLanguageContext;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.QuestionOwner;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.identity.StableIdentityHash;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewedSourceQuoteTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Node CONTROL = new Node("access", "CR", "Access control", "Check user permissions", false);
    private static final Node OTHER = new Node("route", "CR", "Route planning", "Plan routes", false);
    private static final String PERMISSION = "Das Archiv muss die Zugriffsrechte der Sachbearbeiter vor jeder Akteneinsicht prüfen.";
    private static final String DELIVERY = " Die Geschäftsstelle muss zum Monatsende eine Zusammenfassung der Anträge versenden.";
    private static final String ORIGINAL = PERMISSION + DELIVERY;

    private static CandidateRetrievalPlan plan() {
        var policy = CandidateRetrievalPlan.ADJACENT_TARGET_POLICY;
        var spans = CandidateRetrievalPlan.sourceSpans(ORIGINAL, policy);
        assertThat(spans).extracting(s -> s.exactText()).containsExactly(PERMISSION, DELIVERY);
        return new CandidateRetrievalPlan(policy, StableIdentityHash.sha256(ORIGINAL), spans.size(), List.of(),
                List.of(new CandidateRetrievalPlan.Query(spans.getFirst(), "CATALOGUE_HYBRID", List.of(OTHER.id(), CONTROL.id())),
                        new CandidateRetrievalPlan.Query(spans.getLast(), "CATALOGUE_LEXICAL", List.of(CONTROL.id()))));
    }

    private static CandidateRetrievalPlan reviewed() {
        return plan().withReviewedSourceQuotes((text, codes) -> text.equals(PERMISSION) ? List.of(CONTROL.id()) : List.of());
    }

    private static RelationSearchProtocol protocol(int budget, RelationSearchProtocol.Completion complete) {
        var protocol = new RelationSearchProtocol(complete, "test", (step, ids) -> {}, budget,
                RelationSearchProtocol.Templates.current(Map.of()));
        protocol.useDutyReview(reviewed());
        return protocol;
    }

    private static Object selection(Node node, String... quotes) {
        return Map.of("nodeId", node.id(), "outcome", "EXPLICIT", "rationale", "The requirement is literal.",
                "question", "", "contributions", java.util.Arrays.stream(quotes)
                        .map(q -> Map.of("text", "Check access", "requirementQuote", q, "condition", "")).toList());
    }

    private static String reply(Object... selections) {
        return JSON.writeValueAsString(Map.of("selections", List.of(selections)));
    }

    @Test
    void freezeOnlyLocalCorroborationAndRejectForeignBindings() {
        var frozen = reviewed().withAdministrativeSources(null, List.of()).withOrganizationBlocks(List.of());
        frozen.requireSource(ORIGINAL);
        frozen.requireCohort(List.of(OTHER.id(), CONTROL.id()));
        var saved = JSON.readValue(JSON.writeValueAsBytes(frozen), CandidateRetrievalPlan.class);
        assertThat(saved).isEqualTo(frozen);
        assertThat(saved.boundedTargetPackets()).isTrue();
        assertThat(saved.queries().getFirst().corroboratedCodes()).containsExactly(CONTROL.id());
        assertThat(saved.queries().getLast().corroboratedCodes()).isEmpty();
        assertThatThrownBy(() -> plan().withReviewedSourceQuotes((text, codes) -> List.of(OTHER.id())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(JSON.writeValueAsString(plan().withSourceQuoteChoices())).doesNotContain("corroboratedCodes");
    }

    @Test
    void sameVerbatimPassageDoesNotJustifyTwoDifferentFunctions() {
        var protocol = protocol(16_000, (step, ids, prompt) -> {
            assertThat(prompt).doesNotContain("original substring", "\"text\":\"function\"").contains("useInspectWording");
            var schema = JSON.valueToTree(RelationSearchProtocol.completionOptions(prompt, 1024).schema());
            var variants = schema.at("/properties/selections/items/anyOf");
            assertThat(variants.get(0).at("/properties/nodeId/enum/0").asString()).isEqualTo(OTHER.id());
            assertThat(variants.get(0).path("required").get(1).asString()).isEqualTo("rationale");
            assertThat(variants.get(0).path("required").get(2).asString()).isEqualTo("outcome");
            assertThat(variants.get(0).at("/properties/contributions/items/properties/requirementQuote/enum"))
                    .isEqualTo(JSON.valueToTree(List.of(PERMISSION)));
            return reply(selection(OTHER, PERMISSION), selection(CONTROL, PERMISSION, DELIVERY));
        });
        try (var language = AnalysisLanguageContext.open(AnalysisLanguage.GERMAN)) {
            var answers = protocol.contributions(ORIGINAL, List.of(OTHER, CONTROL));
            assertThat(answers.getFirst().contributions()).isEmpty();
            assertThat(answers.getFirst().questionOwner()).isEqualTo(QuestionOwner.ARCHITECTURE);
            assertThat(answers.getFirst().question()).contains(OTHER.name());
            assertThat(answers.getLast().contributions()).singleElement().satisfies(c ->
                    assertThat(c.quote()).isEqualTo(PERMISSION));
        }
    }

    @Test
    void simpleConditionsAreBoundedButARealGuardCanBeQuotedSeparately() {
        var free = Map.<String, Object>of("type", "string", "maxLength", 400);
        assertThat(SourceQuoteReview.conditionSchema(List.of(DELIVERY), free).get("enum"))
                .isEqualTo(List.of("", DELIVERY));
        assertThat(SourceQuoteReview.conditionSchema(List.of(PERMISSION), free)).isEqualTo(free);
        assertThat(SourceQuoteReview.conditionSchema(List.of(), free)).isEqualTo(free);
        var guarded = reply(selection(CONTROL, PERMISSION))
                .replace("\"condition\":\"\"", "\"condition\":\"vor jeder Akteneinsicht\"");
        var assessment = protocol(16_000, (step, ids, prompt) -> guarded)
                .contributions(ORIGINAL, List.of(CONTROL)).getFirst();
        assertThat(assessment.contributions()).singleElement().satisfies(c ->
                assertThat(c.condition()).isEqualTo("vor jeder Akteneinsicht"));
    }

    @Test
    void replayRechecksTheFrozenFunctionAndRejectsAnUnrelatedGuardWithoutAnotherCall() {
        var requests = new ArrayList<String>();
        var nodes = List.of(OTHER, CONTROL);
        String guarded = reply(selection(OTHER, PERMISSION), selection(CONTROL, PERMISSION))
                .replace("\"condition\":\"\"", "\"condition\":\"zum Monatsende\"");
        var protocol = protocol(16_000, (step, ids, prompt) -> {
            requests.add(prompt);
            return guarded;
        });
        var live = protocol.contributions(ORIGINAL, nodes);
        assertThat(live).allSatisfy(a -> {
            assertThat(a.contributions()).isEmpty();
            assertThat(a.questionOwner()).isEqualTo(QuestionOwner.ARCHITECTURE);
        });
        var restored = protocol(16_000, (step, ids, prompt) -> {
            throw new AssertionError("Replayed evidence must not invoke the provider");
        });
        restored.useDutyReview(JSON.readValue(JSON.writeValueAsBytes(reviewed()), CandidateRetrievalPlan.class));
        FocusedSourceQuoteTest.withRetainedReply(true, requests.getFirst(), guarded, () ->
                assertThat(restored.contributions(ORIGINAL, nodes)).isEqualTo(live));
    }

    @Test
    void aBatchCannotBorrowItsNeighboursExcerptEvenAfterPartialRecovery() {
        var sent = new ArrayList<List<String>>();
        var protocol = protocol(16_000, (step, ids, prompt) -> {
            sent.add(ids);
            if (sent.size() == 1) return reply(selection(OTHER, DELIVERY), selection(CONTROL, PERMISSION));
            assertThat(prompt).contains("Contribution quote was not offered").doesNotContain("original substring");
            return reply(selection(OTHER, PERMISSION));
        });
        var result = protocol.contributionsRecovering(ORIGINAL, List.of(OTHER, CONTROL));
        assertThat(sent).containsExactly(List.of(OTHER.id(), CONTROL.id()), List.of(OTHER.id()));
        assertThat(result.failures()).isEmpty();
        assertThat(result.accepted().getFirst().contributions()).isEmpty();
        assertThat(result.accepted().getLast().contributions()).hasSize(1);
    }

    @Test
    void reserveTheEvidenceSchemaBeforeFillingThePeerDirectory() {
        var peers = java.util.stream.IntStream.range(0, 32)
                .mapToObj(i -> new Node("IP-" + i, "IP", "An admitted record " + i, "", false)).toList();
        var nodes = new ArrayList<>(peers);
        nodes.add(CONTROL);
        var roots = List.of(new Node("CR", "CR", "Services", "", true), new Node("IP", "IP", "Records", "", true));
        var routes = new RelationTargetRoutes(nodes, roots, new com.taxonomy.relations.service.RelationCompatibilityMatrix(), false, null);
        var sent = new ArrayList<String>();
        RelationSearchProtocol.Completion complete = (step, ids, prompt) -> {
            sent.add(prompt);
            return reply(selection(CONTROL, PERMISSION));
        };
        var roomy = protocol(32_000, complete);
        roomy.offerFlowPeers(peers, routes, java.util.Set.of());
        roomy.contributions(ORIGINAL, List.of(CONTROL));
        int budget = RelationSearchProtocol.requestCharacters(sent.getFirst()) - 1;
        var tight = protocol(budget, complete);
        tight.offerFlowPeers(peers, routes, java.util.Set.of());
        assertThat(tight.contributions(ORIGINAL, List.of(CONTROL)).getFirst().contributions()).hasSize(1);
        String prompt = sent.getLast();
        var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
        assertThat(input.path("useInspectWording").asBoolean()).isTrue();
        assertThat(input.path("flowPeers").size()).isBetween(1, peers.size() - 1);
        assertThat(RelationSearchProtocol.requestCharacters(prompt)).isLessThanOrEqualTo(budget);
    }

    @Test
    void splitAnOversizedGroupBeforeItWouldLoseTheSupportedChoice() {
        var offered = List.of(OTHER, CONTROL);
        var protocol = protocol(16_000, (step, ids, prompt) -> {
            throw new AssertionError("Packing must not call the model");
        });
        int size = protocol.minimumSourceRequestSize(ORIGINAL, offered);
        java.util.function.ToIntFunction<List<Node>> measure = group -> protocol.minimumSourceRequestSize(ORIGINAL, group);
        assertThat(RelationCandidateBatches.split(offered, 3, size, measure)).containsExactly(offered);
        assertThat(RelationCandidateBatches.split(offered, 3, size - 1, measure))
                .containsExactly(List.of(OTHER), List.of(CONTROL));
        protocol.useDutyReview(plan().withBoundedTargetPackets());
        assertThat(RelationCandidateBatches.split(offered, 3, size - 1, measure)).containsExactly(offered);
    }

    @Test
    void aTightBudgetPreservesFreeQuotationAndDoesNotReintroduceExamples() {
        var requests = new ArrayList<String>();
        var nodes = List.of(OTHER, CONTROL);
        protocol(16_000, (step, ids, prompt) -> {
            requests.add(prompt);
            return reply(selection(OTHER, PERMISSION), selection(CONTROL, PERMISSION));
        }).contributions(ORIGINAL, nodes);
        int budget = RelationSearchProtocol.requestCharacters(requests.getFirst()) - 1;
        var text = "Zugriffsrechte der Sachbearbeiter";
        var fallback = protocol(budget, (step, ids, prompt) -> {
            assertThat(prompt).doesNotContain("original substring", "useInspectWording");
            assertThat(RelationSearchProtocol.requestCharacters(prompt)).isLessThanOrEqualTo(budget);
            return reply(selection(OTHER, PERMISSION), selection(CONTROL, text));
        }).contributions(ORIGINAL, nodes);
        assertThat(fallback.getFirst().contributions()).isEmpty();
        assertThat(fallback.getFirst().questionOwner()).isEqualTo(QuestionOwner.ARCHITECTURE);
        assertThat(fallback.getLast().contributions()).singleElement().satisfies(c ->
                assertThat(c.quote()).isEqualTo(text));
    }
}
