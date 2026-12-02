package com.taxonomy.analysis.reformulation;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;

/** Lossless, request-local encoding. Never changes domain objects or removes unique context. */
final class DiscoveryContextTable {
    private DiscoveryContextTable() {}

    static List<JsonNode> nodeQuestionLists(ObjectNode data) {
        var lists = new ArrayList<JsonNode>();
        lists.add(data.path("openDecisions"));
        data.path("children").forEach(child -> lists.add(child.path("questionProposals")));
        data.path("inheritedDecisionContext").forEach(history -> lists.add(history.path("questions")));
        return lists;
    }

    static List<ObjectNode> discoveries(List<JsonNode> questionLists) {
        var discoveries = new ArrayList<ObjectNode>();
        questionLists.forEach(questions -> questions.forEach(question -> {
            collect(question.path("discoveries"), discoveries);
            question.path("origins").forEach(origin -> collect(origin.path("discoveries"), discoveries));
        }));
        return discoveries;
    }

    static boolean encode(ObjectMapper json, ObjectNode data, List<JsonNode> questionLists) {
        if (data.has("discoveryContextTable")) return false;
        var discoveries = discoveries(questionLists);
        if (discoveries.stream().anyMatch(discovery -> discovery.has("contextRef"))) return false;
        discoveries.removeIf(discovery -> !discovery.path("context").isString());
        var counts = new HashMap<String, Integer>();
        discoveries.forEach(d -> counts.merge(d.path("context").asText(), 1, Integer::sum));
        var table = json.createObjectNode();
        var references = new LinkedHashMap<String, String>();
        for (var discovery : discoveries) {
            String context = discovery.path("context").asText();
            // Short strings cost less inline than a reference plus table entry.
            if (context.length() <= 128 || counts.get(context) < 2) continue;
            String key = references.computeIfAbsent(context, ignored -> "context-" + (references.size() + 1));
            table.put(key, context);
            discovery.remove("context");
            discovery.put("contextRef", key);
        }
        if (table.isEmpty()) return false;
        data.set("discoveryContextTable", table);
        return true;
    }

    /** Select encoding including its instruction overhead under every prompt-budget measure. */
    static boolean improvesBudget(String encoded, String inline, String instruction) {
        String complete = instruction + encoded;
        long encodedCharacters = complete.codePointCount(0, complete.length());
        long inlineCharacters = inline.codePointCount(0, inline.length());
        long encodedBytes = complete.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        long inlineBytes = inline.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        return encodedCharacters <= inlineCharacters && encodedBytes <= inlineBytes
                && (encodedCharacters < inlineCharacters || encodedBytes < inlineBytes);
    }

    private static void collect(JsonNode discoveries, List<ObjectNode> target) {
        discoveries.forEach(discovery -> {
            if (discovery instanceof ObjectNode object) target.add(object);
        });
    }
}
