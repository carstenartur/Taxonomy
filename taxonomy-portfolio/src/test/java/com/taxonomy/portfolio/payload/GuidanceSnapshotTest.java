package com.taxonomy.portfolio.payload;

import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.ArchitectureGuidance;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.export.AnalysisDiagramSource;
import com.taxonomy.export.DiagramProjectionService;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.portfolio.service.PortfolioJsonCodec;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import java.io.StringReader;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GuidanceSnapshotTest {
    @org.junit.jupiter.api.Test
    void sameTopologyWithDifferentEvidenceCannotReuseTheFinding() {
        var view = new RequirementArchitectureView();
        String original = "Record the capability.";
        view.setOriginalRequirementText(original);
        for (String code : List.of("CP-1", "CR-1")) {
            var node = new RequirementElementView();
            node.setNodeCode(code);
            node.setTaxonomySheet(code.substring(0, 2));
            node.setTitle(code);
            node.setTaxonomyDepth(1);
            node.setRelevance(.90);
            view.getIncludedElements().add(node);
        }
        var link = new com.taxonomy.dto.RequirementRelationshipView();
        link.setSourceCode("CR-1");
        link.setTargetCode("CP-1");
        link.setRelationType("FULFILLS");
        link.setOrigin(com.taxonomy.dto.RelationOrigin.TAXONOMY_SEED);
        view.setIncludedRelationships(List.of(link));
        var result = new AnalysisResult(Map.of("CP-1", 90, "CR-1", 90), List.of());
        result.setArchitectureView(view);
        var saved = new ArchitectureGuidance("naf41", "2026.03", "a".repeat(64), null,
                ArchitectureGuidance.fingerprint(view, null), "1", List.of(), List.of(), List.of(), List.of());
        view.setGuidance(saved);
        var source = AnalysisDiagramSource.from(result);
        var projection = new DiagramProjectionService();
        var layout = new LayeredDiagramLayoutService();
        var scene = layout.layout(projection.projectRaw(view, "View"));
        assertThat(scene.edges()).hasSize(1);
        assertThat(source.guidanceFor(original, scene)).isEqualTo(saved);
        link.setOrigin(com.taxonomy.dto.RelationOrigin.SUGGESTED_CANDIDATE);
        var changed = layout.layout(projection.projectRaw(view, "View"));
        assertThat(source.guidanceFor(original, changed)).isNull();
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void reopensOnlyTheRecordedAssessmentForTheOriginalSelection(boolean packed) throws Exception {
        var codec = new PortfolioJsonCodec(new ObjectMapper());
        var result = new AnalysisResult(Map.of("CP-1", 90), List.of());
        var view = new RequirementArchitectureView();
        String original = "Record the capability.";
        view.setOriginalRequirementText(original);
        var node = new RequirementElementView();
        node.setNodeCode("CP-1");
        node.setTaxonomySheet("CP");
        node.setTitle("Capability");
        node.setTaxonomyDepth(1);
        node.setRelevance(.90);
        view.setIncludedElements(List.of(node));
        view.setTotalElements(1);
        result.setArchitectureView(view);
        String legacy = codec.write(result);
        assertThat(legacy).doesNotContain("\"guidance\"");
        assertThat(codec.read(legacy, AnalysisResult.class).getArchitectureView().getGuidance()).isNull();

        var saved = new ArchitectureGuidance("naf41", "2026.03", "a".repeat(64), null,
                ArchitectureGuidance.fingerprint(view, null), "1", List.of(),
                List.of(new ArchitectureGuidance.Finding("C1", "Capability taxonomy", "4", 88, "ANALYSIS",
                        "INCONCLUSIVE", List.of(), List.of("specializes"), List.of())), List.of(), List.of());
        view.setGuidance(saved);
        String payload = PortfolioAnalysisPayloads.store(codec.write(result), packed);
        AnalysisResult reopened = PortfolioAnalysisPayloads.read(new StringReader(payload),
                input -> codec.read(input, AnalysisResult.class));
        var retained = reopened.getArchitectureView();
        assertThat(retained.getGuidance()).isEqualTo(saved);
        var scene = new LayeredDiagramLayoutService().layout(new DiagramProjectionService().projectRaw(retained, "View"));
        var source = AnalysisDiagramSource.from(reopened);
        assertThat(source.guidanceFor(original, scene)).isEqualTo(saved);
        assertThat(source.guidanceFor("Another text", scene)).isNull();
        var subset = new com.taxonomy.diagram.DiagramScene(scene.title(), scene.width(), scene.height(),
                scene.direction(), List.of(), List.of());
        assertThat(source.guidanceFor(original, subset)).isNull();
        retained.setIncludedElements(List.of());
        assertThat(AnalysisDiagramSource.from(reopened).guidanceFor(original, scene)).isNull();
    }
}
