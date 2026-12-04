package com.taxonomy.analysis.service;

import com.taxonomy.analysis.relations.RelationSearchProtocol;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Explicit mock-mode demonstration, not an assessment of the supplied requirement.
 * The regular extraction, navigation and verification protocol still executes.
 */
final class MockRelationReplies {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SOURCE = "UA-1574";
    private static final String LABEL = "MOCK demonstration — not a semantic assessment of the supplied requirement";
    private static final Map<String, List<String>> PATHS = Map.of(
            "USES", List.of("CR", "CR-1000", "CR-1011", "CR-1014", "CR-1005"),
            "CONSUMES", List.of("IP", "IP-1000", "IP-1049", "IP-1039", "IP-1136"));

    private MockRelationReplies() { }

    static String reply(String prompt, LlmCompletionOptions options) {
        if (prompt == null) return "[]";
        if (options == null || options.schema() == null) {
            if (!RelationSearchProtocol.hasRelationPromptHeader(prompt)) return "[]";
            options = RelationSearchProtocol.completionOptions(prompt, 4096);
        }
        if (!options.schemaName().startsWith("relation_")) return "[]";
        JsonNode schema = JSON.valueToTree(options.schema());
        int input = prompt.lastIndexOf("INPUT\n");
        if (input < 0) {
            throw new IllegalArgumentException("Missing mock relation input");
        }
        JsonNode query = JSON.readTree(prompt.substring(input + 6));
        String original = query.path("original").asString();
        if (original.isBlank()) {
            throw new IllegalArgumentException("Missing mock original");
        }
        if (query.has("nodes")) {
            JsonNode selectionSchema = schema.path("properties").path("selections").path("items");
            List<Map<String, Object>> selections = new ArrayList<>();
            for (JsonNode node : query.path("nodes")) {
                boolean source = SOURCE.equals(node.path("id").asString());
                var part = new LinkedHashMap<String, Object>(Map.of("text", LABEL + ": communication application",
                        "requirementQuote", original, "condition", ""));
                if (query.has("flowPeers")) part.put("handoff", null);
                var selection = new LinkedHashMap<String, Object>(Map.of("nodeId", node.path("id").asString(),
                        "outcome", source ? "EXPLICIT" : "REJECT",
                        "contributions", source ? List.of(part) : List.of(),
                        "rationale", LABEL + (source ? ": selected fixture source" : ": not a fixture source"),
                        "question", ""));
                if (declaresField(selectionSchema, "questionOwner")) selection.put("questionOwner", null);
                selections.add(selection);
            }
            return JSON.writeValueAsString(Map.of("selections", selections));
        }
        List<Map<String, Object>> decisions = new ArrayList<>();
        boolean paired = query.has("conditionalWrapper");
        var offered = new ArrayList<JsonNode>();
        query.path("candidates").forEach(offered::add);
        if (paired) offered.add(query.get("conditionalWrapper"));
        String source = query.path("contribution").path("source").path("id").asString();
        List<String> path = SOURCE.equals(source) && "OUTGOING".equals(query.path("direction").asString())
                ? PATHS.getOrDefault(query.path("type").asString(), List.of()) : List.of();
        boolean verify = "VERIFY".equals(query.path("phase").asString());
        for (JsonNode node : offered) {
            String id = node.path("id").asString();
            boolean match = !path.isEmpty() && id.equals(path.getLast());
            String contribution = LABEL + ": " + ("CONSUMES".equals(query.path("type").asString())
                    ? "read treatment records" : "use audio communication service");
            if (verify && match) {
                JsonNode proposal = query.path("proposal");
                match = id.equals(proposal.path("targetId").asString())
                        && contribution.equals(proposal.path("contribution").asString())
                        && original.equals(proposal.path("quote").asString())
                        && "REQUIRED".equals(proposal.path("necessity").asString())
                        && proposal.path("condition").asString().isEmpty()
                        && proposal.path("alternativeGroup").asString().isEmpty();
            }
            String outcome = match ? (verify ? "VERIFIED" : "MATCH")
                    : !verify && path.contains(id) ? "DESCEND" : "REJECT";
            JsonNode decisionSchema = paired
                    ? schema.path("properties").path(decisions.isEmpty() ? "rootDecision" : "wrapperDecision")
                    : schema.path("properties").path("decisions").path("items");
            Map<String, Object> decision = new LinkedHashMap<>();
            decision.put("targetId", id);
            decision.put("outcome", outcome);
            // Verification has a compact schema; its claim is recovered from the separately checked proposal.
            if (declaresField(decisionSchema, "contribution")) {
                decision.put("contribution", match ? contribution : "");
                decision.put("requirementQuote", match ? original : "");
                decision.put("necessity", match ? "REQUIRED" : null);
                decision.put("condition", "");
                decision.put("alternativeGroup", "");
            }
            decision.put("rationale", LABEL + ": " + outcome);
            decision.put("question", "");
            if (declaresField(decisionSchema, "questionOwner")) decision.put("questionOwner", null);
            decisions.add(decision);
        }
        if (paired) {
            var root = decisions.getFirst();
            var response = new LinkedHashMap<String, Object>();
            response.put("rootDecision", root);
            response.put("wrapperDecision", List.of("DESCEND", "MATCH").contains(root.get("outcome")) ? decisions.get(1) : null);
            return JSON.writeValueAsString(response);
        }
        return JSON.writeValueAsString(Map.of("decisions", decisions));
    }

    private static boolean declaresField(JsonNode schema, String field) {
        if (schema.path("properties").has(field)) return true;
        for (JsonNode variant : schema.path("anyOf")) {
            if (declaresField(variant, field)) return true;
        }
        return false;
    }
}
