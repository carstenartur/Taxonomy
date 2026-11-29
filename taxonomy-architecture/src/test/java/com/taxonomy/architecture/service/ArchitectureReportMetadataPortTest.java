package com.taxonomy.architecture.service;

import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.*;
import com.taxonomy.export.*;
import com.taxonomy.relations.service.RelationProposalService;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import static com.taxonomy.dto.RequirementNodeAssessment.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ArchitectureReportMetadataPortTest {
    @Test
    void retainedReportKeepsRecordedCoverageSeparateFromTheOptionalDiagram() {
        var service = new ArchitectureReportService(null, null, null, null, null, null, null);
        var result = new com.taxonomy.dto.AnalysisResult(java.util.Map.of("IP", 75), java.util.List.of());
        var view = new com.taxonomy.dto.RequirementArchitectureView();
        view.setIncludedElements(java.util.List.of());
        result.setArchitectureView(view);
        assertThat(service.generateRetainedReport(result, "Original").getAnalysisCoverage()).isNull();
        var root = new com.taxonomy.dto.TaxonomyNodeDto();
        root.setCode("IP"); root.setTaxonomyRoot("IP");
        var coverage = com.taxonomy.dto.AnalysisCoverage.derive(java.util.List.of(root), result.getRawScores(),
                result.getScores(), java.util.Map.of(), null);
        result.setAnalysisCoverage(coverage);
        var report = service.generateRetainedReport(result, "Original");
        assertThat(report.getAnalysisCoverage()).isEqualTo(coverage);
        assertThat(view.getAnalysisCoverage()).isNull();
        result.setArchitectureView(null);
        assertThat(service.generateRetainedReport(result, "Original").getAnalysisCoverage()).isEqualTo(coverage);
    }

    @Test
    void retainedReportUsesOnlyRecordedSiblingGroupsThatStillMatchTheEvidence() {
        var service = new ArchitectureReportService(null, null, null, null, null, null, null);
        var result = new AnalysisResult(Map.of("A", 70, "B", 70), List.of());
        var review = new SiblingAssessmentReview("IP", List.of("A", "B"));
        var claims = List.of(new RequirementNodeAssessment("Original", List.of(SubjectKind.INFORMATION),
                List.of(RequirementKind.FUNCTIONAL), ContributionType.SUPPORTS, EvidenceStatus.SUPPORTED,
                EvidenceBasis.EXPLICIT, Necessity.REQUIRED, Scope.DELIVERY, "", "Saved claim", ""));
        result.setReasons(Map.of("A", "Same reason", "B", "Same reason"));
        result.setNodeAssessments(Map.of("A", claims, "B", claims));
        assertThat(service.generateRetainedReport(result, "Original").getSiblingAssessmentReviews()).isEmpty();
        result.setSiblingAssessmentReviews(List.of(review));
        var report = service.generateRetainedReport(result, "Original");
        assertThat(report.getArchitectureView()).isNull();
        assertThat(report.getSiblingAssessmentReviews()).containsExactly(review);
        result.setReasons(Map.of("A", "Updated reason", "B", "Same reason"));
        assertThat(service.generateRetainedReport(result, "Original").getSiblingAssessmentReviews()).isEmpty();
    }

    @Test
    void reportUsesAllMetadataFieldsAndResolvesThemForEveryReport() {
        var views = mock(RequirementArchitectureViewService.class);
        var view = mock(RequirementArchitectureView.class);
        when(views.build(anyMap(), anyString(), anyInt())).thenReturn(view);
        var gaps = mock(ArchitectureGapService.class);
        var recommendations = mock(ArchitectureRecommendationService.class);
        var recommendation = mock(ArchitectureRecommendation.class);
        when(recommendation.getMatchedElements()).thenReturn(List.of());
        when(recommendations.rankMatches(anyMap(), anyString(), anyInt())).thenReturn(recommendation);
        var projection = mock(DiagramProjectionService.class);
        var diagram = mock(DiagramModel.class);
        when(projection.project(any(RequirementArchitectureView.class), anyString())).thenReturn(diagram);
        var mermaid = mock(MermaidExportService.class);
        when(mermaid.export(diagram)).thenReturn("graph TD");
        var proposals = mock(RelationProposalService.class);
        when(proposals.getPendingProposals()).thenReturn(List.of());
        var initial = DiagramViewMetadata.fromConfig(DiagramSelectionConfig.leafOnly(), "leafOnly");
        var updated = DiagramViewMetadata.fromConfig(DiagramSelectionConfig.trace(), "trace");
        var selected = new AtomicReference<>(initial);
        var service = new ArchitectureReportService(views, gaps, recommendations,
                projection, mermaid, proposals, selected::get);

        assertThat(service.generateReport(Map.of("A", 50d), "business", 20).getArchitectureView()).isSameAs(view);
        verify(view).setViewTitle(initial.viewTitle());
        verify(view).setViewDescription(initial.viewDescription());
        verify(view).setContainmentEnabled(initial.containmentEnabled());
        verify(view).setActiveRules(initial.activeRules());
        var unassessed = service.generateReport(Map.of("A", 50d), "business", 20).getPatternDetection();
        assertThat(unassessed.getPatternCoverage()).isNull();
        assertThat(unassessed.getNotes()).anyMatch(note -> note.contains("not assessed"));
        clearInvocations(view);
        selected.set(updated);
        service.generateReport(Map.of("A", 50d), "business", 20);
        verify(view).setViewTitle(updated.viewTitle());
        verify(view).setViewDescription(updated.viewDescription());
        verify(view).setContainmentEnabled(updated.containmentEnabled());
        verify(view).setActiveRules(updated.activeRules());
    }
}
