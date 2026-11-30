package com.taxonomy.reporting;

import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import com.taxonomy.reporting.render.document.ArchitectureReportDocuments;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/** Bounded projections of an actual saved export, never a replacement analysis result. */
public final class WqwInitialReportFixture {
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    private static final JsonNode SOURCE = readSource();

    private WqwInitialReportFixture() { }

    private static JsonNode readSource() {
        try (var input = WqwInitialReportFixture.class.getResourceAsStream(
                "/reporting/wqw-initial/snapshot-slices.json")) {
            if (input == null) throw new IllegalStateException("Missing recorded WQW fixture");
            return MAPPER.readTree(input);
        } catch (java.io.IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
    }

    public static DiagramModel figureGraph(int index) {
        return MAPPER.treeToValue(SOURCE.path("figureSlices").get(index), DiagramModel.class);
    }

    public static DecisionRationaleReport decision(String language) {
        ObjectNode value = (ObjectNode) SOURCE.path("decision").deepCopy();
        value.put("languageTag", language);
        return MAPPER.treeToValue(value, DecisionRationaleReport.class)
                .withArchitecture(architecture(language));
    }

    public static ArchitectureReportDocument architecture(String language) {
        var nodes = List.of(MAPPER.treeToValue(SOURCE.path("architectureNodes"), DiagramNode[].class));
        var graph = new DiagramModel("WQW-001 recorded renderer slice", nodes, List.of(), null);
        var saved = MAPPER.treeToValue(SOURCE.path("architectureEvidence"),
                ArchitectureReportDocument.SnapshotEvidence.class);
        var evidence = new ArchitectureReportDocument.SnapshotEvidence(saved.projectId(), saved.requirementId(),
                saved.requirementVersionId(), saved.requirementVersionNumber(), saved.snapshotId(),
                saved.repositoryId(), saved.workspaceId(), saved.branch(), saved.commit(), saved.provider(),
                saved.model(), saved.taxonomyFingerprint(), ArchitectureReportDocument.graphSha256(graph));
        return ArchitectureReportDocuments.from("WQW-001 recorded renderer slice", language,
                SOURCE.path("decision").path("requirement").asText(),
                SOURCE.path("architectureScope").asText(),
                SOURCE.path("architectureRecommendation").asText(),
                List.of(MAPPER.treeToValue(SOURCE.path("architectureGaps"), String[].class)),
                graph, new LayeredDiagramLayoutService().layout(graph), null, evidence);
    }
}
