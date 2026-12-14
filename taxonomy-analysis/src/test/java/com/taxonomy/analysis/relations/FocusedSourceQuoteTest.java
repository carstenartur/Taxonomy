package com.taxonomy.analysis.relations;

import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.QuestionOwner;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.identity.StableIdentityHash;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FocusedSourceQuoteTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Node REVIEW = new Node("review", "BP", "Review", "Inspect published notices", false);
    private static final Node MAIL = new Node("mail", "BP", "Mail", "Send letters", false);
    private static final Node OTHER = new Node("other", "BP", "Other", "Catalogue wording only", false);
    private static final String ORIGINAL = "Die Prüferin liest die vollständige Änderungsübersicht für die Veröffentlichung der nächsten Ausgabe im Frühjahr. "
            + "Die Geschäftsstelle versendet Briefe. "
            + "Die Prüferin darf ohne schriftliche Freigabe der zuständigen Fachabteilung keine Änderungen an der veröffentlichten Ausgabe vornehmen.";
    private static final RelationSearchProtocol.Templates DEFAULTS = RelationSearchProtocol.Templates.current(Map.of());

    private static CandidateRetrievalPlan plan() {
        var policy = CandidateRetrievalPlan.ADJACENT_TARGET_POLICY;
        var spans = CandidateRetrievalPlan.sourceSpans(ORIGINAL, policy);
        var plan = new CandidateRetrievalPlan(policy, StableIdentityHash.sha256(ORIGINAL), spans.size(), List.of(),
                spans.stream().map(span -> new CandidateRetrievalPlan.Query(span, "CATALOGUE_LEXICAL",
                        List.of(span.exactText().contains("Briefe") ? MAIL.id() : REVIEW.id()))).toList(),
                Map.of(REVIEW.id(), "A catalogue hint", OTHER.id(), "A scope note alone is insufficient"));
        plan.requireSource(ORIGINAL);
        return plan;
    }

    private static String wire(CandidateRetrievalPlan plan, List<Node> nodes, int budget, RelationSearchProtocol.Templates templates) {
        var sent = new ArrayList<String>();
        var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
            sent.add(prompt);
            return JSON.writeValueAsString(Map.of("selections", ids.stream().map(id -> Map.of("nodeId", id,
                    "outcome", "REJECT", "contributions", List.of(), "rationale", "Unsupported", "question", "")).toList()));
        }, "test", (step, ids) -> {}, budget, templates);
        protocol.useDutyReview(plan);
        assertThat(protocol.contributions(ORIGINAL, nodes)).allSatisfy(a -> assertThat(a.contributions()).isEmpty());
        assertThat(sent).hasSize(1);
        return sent.getFirst();
    }

    private static JsonNode quoteSchema(String wire) {
        var options = RelationSearchProtocol.completionOptions(wire, 1024);
        assertThat(options.schemaName()).isEqualTo("relation_sources_v2");
        return JSON.valueToTree(options.schema()).at("/properties/selections/items/anyOf/0/properties/contributions/items/properties/requirementQuote");
    }

    @Test
    void onlyAdmittedNodeWordingCanBeSelectedByTheStructuredTransport() {
        var frozen = plan().withSourceQuoteChoices();
        var restored = JSON.readValue(JSON.writeValueAsString(frozen), CandidateRetrievalPlan.class);
        assertThat(restored).isEqualTo(frozen);
        assertThat(restored.boundedTargetPackets()).isTrue();
        assertThat(restored.completesPreparedRoutes()).isTrue();
        var prompt = wire(restored, List.of(REVIEW), 16_000, DEFAULTS);
        assertThat(prompt).contains("Extract ONLY each source element's contribution", "inspectWording", "UNRESOLVED", "REJECT")
                .doesNotContain("original substring", "\"text\":\"function\"");
        var expected = List.of(restored.queries().getFirst().span().exactText(), restored.queries().getLast().span().exactText());
        assertThat(quoteSchema(prompt).path("enum")).isEqualTo(JSON.valueToTree(expected));
        var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
        assertThat(input.path("original").asString()).isEqualTo(ORIGINAL);
        assertThat(input.at("/reviewFocus/review/inspectWording")).isEqualTo(quoteSchema(prompt).path("enum"));
    }

    @Test
    void selectedExcerptSurvivesTransportAndParsingWithoutNormalization() {
        var frozen = plan().withSourceQuoteChoices();
        var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
            String selected = quoteSchema(prompt).path("enum").get(1).asString();
            var part = Map.of("text", "Preserve the restriction", "requirementQuote", selected, "condition", "");
            return JSON.writeValueAsString(Map.of("selections", List.of(Map.of("nodeId", REVIEW.id(),
                    "outcome", "EXPLICIT", "contributions", List.of(part), "rationale", "Explicit restriction", "question", ""))));
        }, "test", (step, ids) -> {}, 16_000, DEFAULTS);
        protocol.useDutyReview(frozen);
        var assessment = protocol.contributions(ORIGINAL, List.of(REVIEW)).getFirst();
        assertThat(assessment.contributions()).singleElement().satisfies(part ->
                assertThat(part.quote()).isEqualTo(frozen.queries().getLast().span().exactText()));
    }

    @Test
    void preserveHistoricalRequestsOverridesBatchesAndMissingFocus() {
        var old = plan().withBoundedTargetPackets();
        var next = plan().withSourceQuoteChoices();
        var legacy = wire(old, List.of(REVIEW), 16_000, DEFAULTS);
        assertThat(legacy).contains("original substring").doesNotContain("useInspectWording");
        assertThat(quoteSchema(legacy).path("maxLength").asInt()).isEqualTo(ORIGINAL.length());
        for (var nodes : List.of(List.of(REVIEW, MAIL), List.of(OTHER))) {
            assertThat(wire(next, nodes, 16_000, DEFAULTS)).isEqualTo(wire(old, nodes, 16_000, DEFAULTS));
        }
        var custom = RelationSearchProtocol.Templates.current(Map.of("relation-sources", "Calibrated source task."));
        assertThat(wire(next, List.of(REVIEW), 16_000, custom))
                .isEqualTo(wire(old, List.of(REVIEW), 16_000, custom)).contains("Calibrated source task.");
    }

    @Test
    void useExactUtf8SchemaBudgetOrRestoreTheWholePriorPacket() {
        var nodes = List.of(REVIEW);
        var old = wire(plan().withBoundedTargetPackets(), nodes, 16_000, DEFAULTS);
        var next = plan().withSourceQuoteChoices();
        var focused = wire(next, nodes, 16_000, DEFAULTS);
        int size = RelationSearchProtocol.requestCharacters(focused);
        assertThat(size).isGreaterThan(RelationSearchProtocol.requestCharacters(old));
        assertThat(wire(next, nodes, size, DEFAULTS)).isEqualTo(focused);
        assertThat(wire(next, nodes, size - 1, DEFAULTS)).isEqualTo(old);
    }

    @Test
    void invalidLiteralCannotBecomeEvidenceAndTheCorrectionMayStayUnresolved() {
        var sent = new ArrayList<String>();
        var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
            sent.add(prompt);
            return sent.size() == 1 ? """
                    {"selections":[{"nodeId":"review","outcome":"EXPLICIT","rationale":"Read","question":"","questionOwner":null,
                     "contributions":[{"text":"Read","requirementQuote":"original substring","condition":""}]}]}
                    """ : """
                    {"selections":[{"nodeId":"review","outcome":"UNRESOLVED","rationale":"Authority unclear",
                     "question":"Who grants permission?","questionOwner":"REQUIREMENT_AUTHOR","contributions":[]}]}
                    """;
        }, "test", (step, ids) -> {}, 16_000, DEFAULTS);
        protocol.useDutyReview(plan().withSourceQuoteChoices());
        var result = protocol.contributionsRecovering(ORIGINAL, List.of(REVIEW));
        assertThat(sent).hasSize(2);
        assertThat(sent.getLast()).contains("Contribution quote is not present in the original");
        assertThat(quoteSchema(sent.getLast()).path("enum")).isEqualTo(quoteSchema(sent.getFirst()).path("enum"));
        assertThat(result.accepted()).singleElement().satisfies(assessment -> {
            assertThat(assessment.contributions()).isEmpty();
            assertThat(assessment.questionOwner()).isEqualTo(QuestionOwner.REQUIREMENT_AUTHOR);
        });
    }
}
