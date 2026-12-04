package com.taxonomy.analysis.reformulation;

import com.taxonomy.reformulation.*;
import tools.jackson.databind.*;
import tools.jackson.databind.node.ObjectNode;

import java.lang.management.ManagementFactory;
import java.util.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Opt-in same-JVM comparison against the archived tree/rendering algorithm. No thresholds for time or allocation. */
final class FrozenPromptAllocationProbe {
    static void measure(ObjectMapper json, NodeSynthesisInput node, ReconciliationInput round) {
        var oldNode = new ReformulationPromptBuilder(json) {
            @Override ObjectNode project(NodeSynthesisInput input) {
                return PromptProjectionTest.legacy(json,input,"reformulationPromptVersion","reformulationSchemaVersion");
            }
        };
        var newNode = new ReformulationPromptBuilder(json,node.baseline());
        var oldRound = new ReconcilePromptBuilder(json) {
            @Override ObjectNode project(ReconciliationInput input) {
                return PromptProjectionTest.legacy(json,input,"reconcilePromptVersion","reconcileSchemaVersion");
            }
            @Override Map<String,Object> scopedContext(ReformulationBaseline baseline, Set<String> selected) {
                var descriptions = new TreeMap<String,String>();
                collect(json.readTree(baseline.frozenContext().getOrDefault("catalogue","[]")), selected, descriptions, compactsNodeContext(baseline));
                var mappings = new ArrayList<JsonNode>();
                for (var mapping : json.readTree(baseline.frozenContext().getOrDefault("elementMappings","[]")))
                    if (selected.contains(mapping.path("nodeCode").asText())) mappings.add(mapping);
                var snapshot = json.readTree(baseline.snapshotPayload());
                var allScores = snapshot.has("rawScores") ? snapshot.path("rawScores") : snapshot.path("scores");
                var scores = new TreeMap<String,JsonNode>();
                allScores.properties().forEach(e -> { if (selected.contains(e.getKey())) scores.put(e.getKey(),e.getValue()); });
                var context = new LinkedHashMap<String,Object>();
                context.put("descriptions",descriptions);
                context.put("mappings",List.copyOf(mappings));
                context.put("rawScores",scores);
                var assessments = RecordedRequirementAssessments.select(baseline,selected,json,json.readTree(baseline.snapshotPayload()));
                if (!assessments.isEmpty()) context.put("nodeAssessments",assessments);
                return context;
            }
        };
        var newRound = new ReconcilePromptBuilder(json,round.baseline());
        String repair = "\u0000".repeat(256);
        compare("node-root-projection", 24, () -> oldNode.project(node), () -> newNode.project(node));
        compare("node-render", 3, () -> oldNode.build(node,repair), () -> newNode.build(node,repair));
        compare("round-render", 3, () -> oldRound.build(round,repair), () -> newRound.build(round,repair));
    }

    private static void collect(JsonNode tree, Set<String> selected, Map<String,String> descriptions, boolean compact) {
        for (var node : tree) {
            String id = node.path("code").asText();
            if (selected.contains(id)) {
                var copy = (ObjectNode)node.deepCopy();
                copy.remove("children");
                if (compact) ReconcilePromptBuilder.compact(copy);
                descriptions.put(id,copy.toString());
            }
            if (node.path("children").isArray()) collect(node.path("children"),selected,descriptions,compact);
        }
    }

    private static void compare(String name, int repeats, Supplier<?> old, Supplier<?> current) {
        var reference = old.get();
        assertTrue(reference.equals(current.get()), "Prompt rendering changed");
        // Warm both serializer paths past initial class and method-handle linkage.
        for (int i=0;i<repeats;i++) assertTrue(old.get().equals(current.get()));
        var meter = ManagementFactory.getPlatformMXBean(com.sun.management.ThreadMXBean.class);
        long oldBytes = 0, newBytes = 0;
        for (int i=0;i<repeats;i++) {
            long start = meter.getCurrentThreadAllocatedBytes();
            var legacy = old.get();
            long mid = meter.getCurrentThreadAllocatedBytes();
            var actual = current.get();
            oldBytes += mid - start;
            newBytes += meter.getCurrentThreadAllocatedBytes() - mid;
            assertTrue(reference.equals(legacy) && reference.equals(actual), "Repeat rendering changed");
        }
        System.out.printf("Replay allocation phase=%s iterations=%d legacyBytesPerRender=%d currentBytesPerRender=%d%n",
                name, repeats, oldBytes/repeats, newBytes/repeats);
    }
}
