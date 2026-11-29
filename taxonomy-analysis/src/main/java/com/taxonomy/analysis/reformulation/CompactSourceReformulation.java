package com.taxonomy.analysis.reformulation;

import com.taxonomy.analysis.service.LlmCompletionOptions;
import com.taxonomy.reformulation.NodeSynthesisInput;
import com.taxonomy.reformulation.Statement;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.Set;

import static com.taxonomy.analysis.reformulation.ReformulationCompletion.object;

/** Bounded first-pass suggestions for a short, single authoritative contribution with no existing decisions. */
final class CompactSourceReformulation {
    static final String INSTRUCTION = "\nCOMPACT RESPONSE FORMAT: The application already retains the full original statement and its source. "
            + "Write the summary in the baseline language. Supply at most two distinct, concrete additions a human could consider "
            + "and at most two genuinely unanswered questions about actors, inputs, timing, outputs or responsibilities relevant to this requirement. "
            + "For each addition give a short declarative suggestion, never an asserted fact, copied original or question. "
            + "For each question explain which decision its answer would change. Use empty lists where the source leaves no such issue. "
            + "Return only summary, suggestions and questions as specified by the response format. Do not copy IDs, quotes or offsets.";
    private static final int MAX_SOURCE = 320;
    private static final int MAX_SUGGESTIONS = 2;
    private static final int MAX_TEXT = 240;

    private CompactSourceReformulation() { }

    static boolean applies(NodeSynthesisInput input) {
        var baseline = input.baseline();
        if (!ReformulationCompletion.VERSION.equals(baseline.frozenContext().get("reformulationCompletionVersion"))
                || baseline.originalText().length() > MAX_SOURCE || input.directContributions().size() != 1
                || !input.children().isEmpty() || !input.boundaryEdges().isEmpty()
                || !input.openDecisions().isEmpty() || !input.answers().isEmpty()
                || baseline.frozenContext().containsKey("inheritedDecisionContext")
                || baseline.frozenContext().containsKey("adoptedLineage")) return false;
        var source = input.directContributions().getFirst();
        if (source.provenance() != Statement.Provenance.ORIGINAL || source.editingOrigin() != Statement.EditingOrigin.SOURCE
                || !baseline.originalText().equals(source.wording()) || source.sourceSpans().size() != 1
                || !source.architectureLinks().isEmpty() || !source.questionDependencies().isEmpty()
                || source.conditionalValidity() != null || !"UNREVIEWED".equals(source.reviewState())) return false;
        var span = source.sourceSpans().getFirst();
        return span.start() == 0 && span.end() == baseline.originalText().length() && span.matches(baseline.originalText())
                && input.sourceAnchors().equals(source.sourceSpans());
    }

    static LlmCompletionOptions options(int configuredTokens) {
        var text = Map.of("type", "string", "minLength", 1, "maxLength", MAX_TEXT);
        var question = object(p -> {
            p.put("subject", text);
            p.put("wording", text);
            p.put("decisionImpact", text);
        });
        var schema = object(p -> {
            p.put("summary", text);
            p.put("suggestions", Map.of("type", "array", "maxItems", MAX_SUGGESTIONS, "items", text));
            p.put("questions", Map.of("type", "array", "maxItems", MAX_SUGGESTIONS, "items", question));
        });
        return new LlmCompletionOptions("reformulation_short_source_v1", schema, Math.min(configuredTokens, 1000));
    }

    static ObjectNode expand(JsonNode compact, NodeSynthesisInput input, ObjectMapper json) {
        if (!applies(input)) throw new IllegalArgumentException("No single frozen source contribution");
        keys(compact, Set.of("summary", "suggestions", "questions"));
        var full = json.createObjectNode();
        full.put("summary", text(compact.path("summary")));
        var sourceId = input.directContributions().getFirst().id();
        full.putArray("preservedStatementIds").add(sourceId);
        full.putArray("preservedQuestionIds");
        full.putArray("uncoveredSourceRefs");
        full.putArray("conflictCandidates");
        var statements = full.putArray("statementProposals");
        var seen = new java.util.HashSet<String>();
        for (var suggestion : list(compact, "suggestions")) {
            String wording = text(suggestion);
            if (!seen.add(wording.strip()) || wording.strip().equals(input.baseline().originalText().strip()))
                throw new IllegalArgumentException("New suggestions must be distinct additions to the original");
            var statement = statements.addObject();
            statement.put("wording", wording);
            statement.put("provenance", "MODEL_ADDITION");
            statement.putArray("sourceSpans");
            statement.putArray("architectureLinks");
            statement.putArray("questionDependencies");
            statement.putNull("conditionalValidity");
        }
        var questions = full.putArray("questionProposals");
        for (var proposal : list(compact, "questions")) {
            keys(proposal, Set.of("subject", "wording", "decisionImpact"));
            String wording = text(proposal.path("wording"));
            if (!seen.add(wording.strip())) throw new IllegalArgumentException("Questions and suggestions must be distinct");
            var question = questions.addObject();
            question.put("subject", text(proposal.path("subject")));
            question.put("dimension", "clarification");
            question.put("scope", input.nodeId());
            question.put("wording", wording);
            String impact = text(proposal.path("decisionImpact"));
            question.put("rationale", impact);
            question.put("consequences", impact);
            question.putArray("affectedStatementIds").add(sourceId);
            question.putArray("sourceSpans");
            question.putArray("nodeIds");
            question.putArray("edgeIds");
            question.putArray("prerequisites");
            var answer = question.putObject("answerSchema");
            answer.put("kind", "TEXT");
            answer.putArray("options");
            answer.putNull("unit");
            answer.putNull("minimum");
            answer.putNull("maximum");
        }
        return full;
    }

    private static void keys(JsonNode node, Set<String> expected) {
        if (!node.isObject() || node.size() != expected.size() || !expected.stream().allMatch(node::has))
            throw new IllegalArgumentException("Unexpected compact response fields");
    }
    private static JsonNode list(JsonNode document, String field) {
        var result = document.path(field);
        if (!result.isArray() || result.size() > MAX_SUGGESTIONS) throw new IllegalArgumentException("At most two entries in " + field);
        return result;
    }
    private static String text(JsonNode value) {
        if (!value.isString() || value.asString().isBlank() || value.asString().codePointCount(0, value.asString().length()) > MAX_TEXT)
            throw new IllegalArgumentException("Expected nonblank text of at most 240 characters");
        return value.asString();
    }
}
