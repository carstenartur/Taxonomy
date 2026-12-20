package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.service.AnalysisLanguageContext;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.QuestionOwner;
import com.taxonomy.dto.RelationSearchModel.Contribution;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.dto.RelationSearchModel.SourceAssessment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** The wire limits the choice of evidence. A literal choice alone cannot justify a catalogue mapping. */
final class SourceQuoteReview {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String FOCUSED_TASK = """
            Extract ONLY each source element's contribution. Return selections with nodeId, outcome, contributions, rationale and question.
            EXPLICIT: 1–4 distinct contributions with text, requirementQuote and condition. Choose a verbatim inspectWording excerpt only if supported by INPUT.original.
            Preserve roles, guards, alternatives and read/write distinctions. REJECT or UNRESOLVED: no contributions. Only UNRESOLVED needs a question.
            Reassess validationErrors.
            """;
    private static final String REVIEW_TASK = """
            Return a JSON object with a selections array. For each node give nodeId, outcome, rationale, question and contributions.
            Use EXPLICIT when the original requires this function. Give 1–4 contributions with requirementQuote, text and condition.
            Quote this node's inspectWording if offered, otherwise original verbatim. Give condition verbatim from that quote or "".
            REJECT unrelated functions. For missing facts use UNRESOLVED with a question. Both require empty contributions.
            Reassess validationErrors.
            """;

    private SourceQuoteReview() {}

    static boolean enabled(CandidateRetrievalPlan plan, RelationSearchProtocol.Templates templates) {
        if (plan == null || !plan.usesSourceQuoteChoices()) return false;
        var current = RelationSearchProtocol.Templates.current(Map.of());
        return templates.equals(RelationSearchProtocol.Templates.DEFAULT) || templates.equals(current)
                || !plan.reviewsSourceQuotes() && templates.equals(current.withoutIndexedSourceCorrection());
    }

    record Packet(String prompt, boolean focused) {}

    /** Keep the v3 singleton contract. For v4 remove the example even if the expanded schema cannot fit. */
    static Packet pack(String prompt, String task, String original, List<Node> nodes, boolean reviewed, int budget) {
        if (!reviewed && nodes.size() != 1) return new Packet(prompt, false);
        int marker = prompt.lastIndexOf("INPUT\n");
        var input = JSON.readTree(prompt.substring(marker + 6)).asObject();
        var prefix = prompt.substring(0, marker).replace(task, reviewed ? REVIEW_TASK : FOCUSED_TASK);
        if (nodes.stream().anyMatch(node -> !excerpts(input, original, node.id()).isEmpty())) {
            if (reviewed) {
                for (Node node : nodes) {
                    var detail = input.path("reviewFocus").path(node.id());
                    if (!detail.has("inspectWording")) continue;
                    // Place the candidate function next to its excerpts after the unverified search context.
                    var wording = detail.asObject().remove("inspectWording");
                    detail.asObject().put("functionToCheck", node.name());
                    detail.asObject().set("inspectWording", wording);
                }
            }
            input.put("useInspectWording", true);
            String focused = prefix + "INPUT\n" + JSON.writeValueAsString(input);
            if (RelationSearchProtocol.requestCharacters(focused) <= budget) return new Packet(focused, true);
        }
        return new Packet(reviewed ? prefix + prompt.substring(marker) : prompt, false);
    }

    record Choices(Map<String, List<String>> byNode, boolean reviewed) {
        static final Choices NONE = new Choices(Map.of(), false);
    }

    /** Both the schema and every parser path use only the excerpts actually sent for this node. */
    static Choices choices(JsonNode input, String original) {
        if (!input.path("useInspectWording").asBoolean(false)) return Choices.NONE;
        var result = new LinkedHashMap<String, List<String>>();
        for (var node : input.path("nodes")) {
            var id = node.path("id").asString();
            var wording = excerpts(input, original, id);
            if (!wording.isEmpty()) result.put(id, wording);
        }
        boolean reviewed = result.keySet().stream().anyMatch(id -> input.path("reviewFocus").path(id).has("functionToCheck"));
        return new Choices(Map.copyOf(result), reviewed);
    }

    private static List<String> excerpts(JsonNode input, String original, String id) {
        var wording = input.path("reviewFocus").path(id).path("inspectWording");
        if (!wording.isArray() || wording.size() > 2) return List.of();
        var excerpts = new LinkedHashSet<String>();
        for (var entry : wording) {
            if (!entry.isString() || entry.asString().isBlank() || !original.contains(entry.asString())) return List.of();
            excerpts.add(entry.asString());
        }
        return List.copyOf(excerpts);
    }

    /** In a simple excerpt a weak decoder can borrow a restriction from a different duty.
     * Keep the full wording available. For guarded actions allow a more precise literal condition. */
    static Map<String, Object> conditionSchema(List<String> excerpts, Map<String, Object> ordinary) {
        if (excerpts.isEmpty()) return ordinary;
        for (String excerpt : excerpts) {
            var hints = com.taxonomy.dto.RequirementDutyHints.analyze(excerpt);
            if (!hints.isComplete() || hints.fragments().stream().anyMatch(f -> !f.conditionCues().isEmpty()))
                return ordinary;
        }
        var conditions = new java.util.ArrayList<String>();
        conditions.add("");
        conditions.addAll(excerpts);
        return Map.of("type", "string", "enum", conditions);
    }

    /** A fragment must bind this candidate to this positive role at this source position. */
    static boolean corroborated(CandidateRetrievalPlan plan, String id, CandidateRetrievalPlan.Query query) {
        if (query.corroboratedCodes().contains(id)) return true;
        for (var fragment : plan.architectureFragments()) {
            if (fragment.status() != ArchitectureFragmentMatch.Status.SUGGESTED) continue;
            for (var role : fragment.roles()) {
                var evidence = role.evidence();
                if (role.finding() != ArchitectureFragmentMatch.Finding.PRESENT || evidence == null
                        || evidence.start() < query.span().start() || evidence.end() > query.span().end()) continue;
                if (fragment.candidates().stream().anyMatch(b -> b.code().equals(id)
                        && (b.role().equals(role.id()) || b.role().equals(role.reviewRole())))) return true;
            }
        }
        return false;
    }

    /** Keep supported siblings. An uncorroborated explicit answer needs review, never a new technical edge. */
    static SourceAssessment check(CandidateRetrievalPlan plan, String original, SourceAssessment answer) {
        if (answer.contributions().isEmpty()) return answer;
        var node = answer.node();
        if (CandidateDutyReview.leads(original, node, plan).isEmpty()) return answer;
        // A tight packet may lose its enum. Keep literal subquotes possible across the frozen queries,
        // but never let a budget fallback confer support on an unrelated candidate.
        var passages = plan.queries().stream().filter(q -> q.codes().contains(node.id())
                        && q.span().matches(original) && corroborated(plan, node.id(), q))
                .map(q -> q.span().exactText()).toList();
        List<Contribution> retained = answer.contributions().stream()
                .filter(part -> part.quote().contains(part.condition()))
                .filter(part -> passages.stream().anyMatch(text -> text.contains(part.quote()))).toList();
        if (retained.size() == answer.contributions().size()) return answer;
        boolean de = AnalysisLanguageContext.current() == AnalysisLanguage.GERMAN;
        if (retained.isEmpty()) {
            return new SourceAssessment(node, List.of(),
                    de ? "Das Zitat belegt die Zuordnung zur Katalogfunktion nicht hinreichend."
                            : "The quoted passage does not sufficiently support this catalogue mapping.",
                    de ? "Welche geforderte Funktion erfüllt „" + node.name() + "“?"
                            : "Which required function does “" + node.name() + "” provide?",
                    QuestionOwner.ARCHITECTURE, answer.flowPeersOffered());
        }
        var example = retained.getFirst().quote();
        String reason = de ? "Die Zuordnung zu „" + node.name() + "“ stützt sich auf „" + example
                + "“. Weitere Beiträge ohne Funktionsbezug wurden verworfen."
                : "The mapping to “" + node.name() + "” is supported by “" + example
                + "”. Contributions without matching functional evidence were discarded.";
        return new SourceAssessment(node, retained, reason, "", null, answer.flowPeersOffered());
    }
}
