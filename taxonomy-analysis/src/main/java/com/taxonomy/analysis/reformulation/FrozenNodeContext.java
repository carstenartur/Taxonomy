package com.taxonomy.analysis.reformulation;

import com.taxonomy.reformulation.ReformulationBaseline;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

/** Private to one frozen round. Selection preserves catalogue property order and original mapping order. */
final class FrozenNodeContext {
    private final ReformulationBaseline baseline;
    private final ObjectMapper json;
    private final Map<String,JsonNode> nodes = new HashMap<>();
    private final Map<String,String> descriptions = new HashMap<>();
    private final JsonNode mappings;
    private final JsonNode snapshot;
    private final JsonNode scores;

    FrozenNodeContext(ReformulationBaseline baseline, ObjectMapper json) {
        this.baseline = baseline;
        this.json = json;
        index(json.readTree(baseline.frozenContext().getOrDefault("catalogue", "[]")));
        mappings = json.readTree(baseline.frozenContext().getOrDefault("elementMappings", "[]"));
        snapshot = json.readTree(baseline.snapshotPayload());
        scores = snapshot.has("rawScores") ? snapshot.path("rawScores") : snapshot.path("scores");
    }

    private void index(JsonNode tree) {
        for (var node : tree) {
            nodes.put(node.path("code").asText(), node);
            if (node.path("children").isArray()) index(node.path("children"));
        }
    }

    private String record(String code) {
        var node = nodes.get(code);
        if (node == null) return null;
        var copy = json.createObjectNode();
        node.properties().forEach(e -> { if (!"children".equals(e.getKey())) copy.set(e.getKey(), e.getValue()); });
        if (ReconcilePromptBuilder.compactsNodeContext(baseline)) ReconcilePromptBuilder.compact(copy);
        return copy.toString();
    }

    Map<String,Object> select(Set<String> selected) {
        var records = new TreeMap<String,String>();
        var rawScores = new TreeMap<String,JsonNode>();
        for (var code : selected) {
            var description = descriptions.computeIfAbsent(code, this::record);
            if (description != null) records.put(code, description);
            if (scores.has(code)) rawScores.put(code, scores.get(code));
        }
        var relevantMappings = new ArrayList<JsonNode>();
        for (var mapping : mappings)
            if (selected.contains(mapping.path("nodeCode").asText())) relevantMappings.add(mapping);
        var result = new LinkedHashMap<String,Object>();
        result.put("descriptions", records);
        result.put("mappings", List.copyOf(relevantMappings));
        result.put("rawScores", rawScores);
        var assessments = RecordedRequirementAssessments.select(baseline, selected, json, snapshot);
        if (!assessments.isEmpty()) result.put("nodeAssessments", assessments);
        return Collections.unmodifiableMap(result);
    }
}
