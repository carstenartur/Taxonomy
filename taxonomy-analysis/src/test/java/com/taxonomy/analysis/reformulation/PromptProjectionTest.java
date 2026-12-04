package com.taxonomy.analysis.reformulation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.reformulation.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.*;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class PromptProjectionTest {
    private record HistoricalView(String encoding, BoundedReconciliation.Scope scope, ReconciliationInput input) {}

    @Test void completeWireBytesMatchTheOriginalTreeProjection() {
        var mappers = List.of(new ObjectMapper(), JsonMapper.builder()
                        .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build(),
                JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                        .changeDefaultPropertyInclusion(v -> v.withValueInclusion(JsonInclude.Include.NON_NULL)).build());
        var document = BoundedReconciliationTest.phaseA();
        var original = BoundedReconciliationTest.baseline(document);
        for (var mapper : mappers) {
            var oldNode = new ReformulationPromptBuilder(mapper) {
                @Override ObjectNode project(NodeSynthesisInput input) {
                    return legacy(mapper, input, "reformulationPromptVersion", "reformulationSchemaVersion");
                }
            };
            var oldRound = new ReconcilePromptBuilder(mapper) {
                @Override ObjectNode project(ReconciliationInput input) {
                    return legacy(mapper, input, "reconcilePromptVersion", "reconcileSchemaVersion");
                }
            };
            for (String version : List.of(ReconcilePromptBuilder.LEGACY_PROMPT_VERSION, ReconcilePromptBuilder.PROMPT_VERSION)) {
                var ctx = new LinkedHashMap<>(original.frozenContext());
                ctx.put("reconcilePromptVersion", version);
                ctx.put("unrelatedFutureField", "archive only");
                ctx.put("project", "scope");
                ctx.put("sourceVersion", "1");
                ctx.put("reformulationPromptVersion", version.equals(ReconcilePromptBuilder.LEGACY_PROMPT_VERSION)
                        ? ReformulationPromptBuilder.PROMPT_VERSION : ReformulationPromptBuilder.INTERACTIVE_PROMPT_VERSION);
                var b = new ReformulationBaseline(original.scope(), original.sourceVersionId(), original.originalText(),
                        original.originalTextHash(), original.snapshotId(), original.snapshotPayload(), ctx, original.language(),
                        original.algorithmVersion());
                var round = new ReconciliationInput(b, 1, document.sections(), document.statements(), document.questions(),
                        List.of(), Map.of(), Map.of(), List.of());
                var node = new NodeSynthesisInput(b, "BP", null, "Frozen node", List.of(), document.statements(),
                        List.of(), Map.of(), List.of(), document.questions(), "Preserve the complete source");
                var newRound = new ReconcilePromptBuilder(mapper, b);
                for (String repair : Arrays.asList(null, "\u0000".repeat(256))) {
                    equalBytes(oldNode.build(node, repair), new ReformulationPromptBuilder(mapper).build(node, repair));
                    equalBytes(oldRound.build(round, repair), newRound.build(round, repair));
                    for (var scope : BoundedReconciliation.Scope.values()) {
                        var view = new BoundedReconciliation.View(scope, round);
                        equalBytes(oldRound.build(view, repair), newRound.build(view, repair));
                        assertArrayEquals(mapper.writeValueAsBytes(new HistoricalView(view.encoding(), scope, round)),
                                mapper.writeValueAsBytes(view), "Historical checkpoint input changed");
                    }
                }
            }
        }
    }

    @Test void nonEmptyMapperPreservesTheEmptyObjectLeftByFilteringArchiveOnlyContext() {
        var mapper = JsonMapper.builder()
                .changeDefaultPropertyInclusion(v -> v.withValueInclusion(JsonInclude.Include.NON_EMPTY)).build();
        var original = BoundedReconciliationTest.baseline(BoundedReconciliationTest.phaseA());
        var baseline = new ReformulationBaseline(original.scope(), original.sourceVersionId(), original.originalText(),
                original.originalTextHash(), original.snapshotId(), "{}", Map.of("reformulationPrompt", "Frozen node contract",
                "reconcilePrompt", "Frozen review contract"), original.language(), original.algorithmVersion());
        var node = new NodeSynthesisInput(baseline, "BP", null, "Frozen node", List.of(), List.of(), List.of(),
                Map.of(), List.of(), List.of(), "Preserve the complete source");
        var round = new ReconciliationInput(baseline,1,List.of(),List.of(),List.of(),List.of(),Map.of(),Map.of(),List.of());
        assertArrayEquals(mapper.writeValueAsBytes(legacy(mapper,node,"reformulationPromptVersion","reformulationSchemaVersion")),
                mapper.writeValueAsBytes(new ReformulationPromptBuilder(mapper).project(node)));
        assertArrayEquals(mapper.writeValueAsBytes(legacy(mapper,round,"reconcilePromptVersion","reconcileSchemaVersion")),
                mapper.writeValueAsBytes(new ReconcilePromptBuilder(mapper).project(round)));
    }

    static ObjectNode legacy(ObjectMapper json, Object input, String version, String schema) {
        ObjectNode tree = json.valueToTree(input);
        var baseline = (ObjectNode) tree.path("baseline");
        baseline.remove("snapshotPayload");
        ((ObjectNode)baseline.path("frozenContext")).retain("project", "sourceVersion", version, schema);
        return tree;
    }

    private static void equalBytes(String a, String b) {
        assertArrayEquals(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
