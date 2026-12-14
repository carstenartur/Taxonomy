package com.taxonomy.architecture.service;

import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.*;
import com.taxonomy.export.DiagramProjectionService;
import com.taxonomy.export.DiagramViewMetadata;
import com.taxonomy.export.MermaidExportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import com.taxonomy.dto.ArchitectureRecommendation;
import com.taxonomy.dto.ArchitectureReport;
import com.taxonomy.dto.DetectedPattern;
import com.taxonomy.dto.GapAnalysisView;
import com.taxonomy.dto.PatternDetectionView;
import com.taxonomy.dto.RecommendedElement;
import com.taxonomy.dto.RelationProposalDto;
import com.taxonomy.dto.RequirementAnchor;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.SuggestedRelation;
import com.taxonomy.relations.service.RelationProposalService;

/**
 * Aggregates data from existing services and produces an {@link ArchitectureReport},
 * which can then be rendered as Markdown, HTML, or DOCX.
 */
@Service
public class ArchitectureReportService {

    private static final Logger log = LoggerFactory.getLogger(ArchitectureReportService.class);
    private static final int DEFAULT_MIN_SCORE = 20;

    private final RequirementArchitectureViewService architectureViewService;
    private final ArchitectureGapService gapService;
    private final ArchitectureRecommendationService recommendationService;
    private final DiagramProjectionService diagramProjectionService;
    private final MermaidExportService mermaidExportService;
    private final RelationProposalService proposalService;
    private final ArchitectureReportMetadataPort metadataPort;

    public ArchitectureReportService(RequirementArchitectureViewService architectureViewService,
                                      ArchitectureGapService gapService,
                                      ArchitectureRecommendationService recommendationService,
                                      DiagramProjectionService diagramProjectionService,
                                      MermaidExportService mermaidExportService,
                                      RelationProposalService proposalService,
                                      ArchitectureReportMetadataPort metadataPort) {
        this.architectureViewService = architectureViewService;
        this.gapService = gapService;
        this.recommendationService = recommendationService;
        this.diagramProjectionService = diagramProjectionService;
        this.mermaidExportService = mermaidExportService;
        this.proposalService = proposalService;
        this.metadataPort = metadataPort;
    }

    /**
     * Generates a full architecture report by calling all existing analysis services.
     *
     * @param scores       nodeCode → score map (0–100)
     * @param businessText the business requirement text
     * @param minScore     minimum score threshold (0 → default 20)
     * @return populated {@link ArchitectureReport}
     */
    @Transactional(readOnly = true)
    public ArchitectureReport generateReport(Map<String, Double> scores,
                                              String businessText, int minScore) {
        ArchitectureReport report = new ArchitectureReport();
        report.setBusinessText(businessText);
        report.setScores(scores != null ? scores : Map.of());
        report.setGeneratedAt(Instant.now());
        if (report.getScores().isEmpty()) return report;

        int threshold = minScore > 0 ? minScore : DEFAULT_MIN_SCORE;
        Map<String, Double> safeScores = scores != null ? scores : Map.of();

        // 1. Architecture View
        RequirementArchitectureView archView = architectureViewService.build(
                safeScores, businessText, 20);
        DiagramViewMetadata meta = metadataPort.resolve();
        archView.setViewTitle(meta.viewTitle());
        archView.setViewDescription(meta.viewDescription());
        archView.setContainmentEnabled(meta.containmentEnabled());
        archView.setActiveRules(meta.activeRules());
        report.setArchitectureView(archView);

        // 2. Gap Analysis
        GapAnalysisView gaps = ArchitectureGapService.compatibilityAssessment(businessText);
        report.setGapAnalysis(gaps);

        // 3. Pattern Detection
        PatternDetectionView patterns = new PatternDetectionView();
        patterns.getNotes().add("Pattern detection was not assessed: this report has no explicitly selected canonical model revision. Retained reports use only their frozen pattern evidence.");
        report.setPatternDetection(patterns);

        // 4. Recommendation
        ArchitectureRecommendation recommendation = recommendationService.rankMatches(
                safeScores, businessText, threshold);
        report.setRecommendation(recommendation);

        // 5. Pending Proposals
        List<RelationProposalDto> pending = proposalService.getPendingProposals();
        report.setPendingProposals(pending);

        // 6. Mermaid Diagram
        String title = businessText != null && businessText.length() > 60
                ? businessText.substring(0, 57) + "..."
                : (businessText != null ? businessText : "Report");
        DiagramModel diagram = diagramProjectionService.project(archView, title);
        String mermaid = mermaidExportService.export(diagram);
        report.setMermaidDiagram(mermaid);

        log.info("Report generated: {} anchors, {} gaps, {} patterns, {} recommendations",
                archView.getTotalAnchors(),
                gaps.getTotalGaps(),
                patterns.getMatchedPatterns().size(),
                recommendation.getMatchedElements().size());

        return report;
    }

    /** Render owned retained evidence without re-reading catalogues, proposals or providers. */
    public ArchitectureReport generateRetainedReport(AnalysisResult result, String businessText) {
        var copilot = result.getCopilot();
        if (copilot == null && result.getNodeAssessments().isEmpty() && result.getScores().isEmpty() && result.getRequirementEvidence() == null && result.getFunctionalDesign() == null)
            throw new IllegalArgumentException("Retained Copilot report, scores or requirement assessments are required");
        ArchitectureReport report = new ArchitectureReport();
        report.setBusinessText(businessText);
        report.setRequirementEvidence(result.getRequirementEvidence());
        var design = result.getFunctionalDesign();
        if (design != null && design.matches(businessText)) report.setFunctionalDesign(design);
        report.setNodeAssessments(result.getNodeAssessments());
        report.setSiblingAssessmentReviews(result.activeSiblingAssessmentReviews());
        report.setAnalysisCoverage(result.getAnalysisCoverage());
        report.setScores(result.getEffectiveScores() != null ? result.getEffectiveScores() : result.getScores());
        report.setViewContext(result.getViewContext());
        report.setModelBinding(result.getModelBinding());
        if (result.getModelBinding() != null) report.setAnalysisScope(result.getAnalysisScope());
        var view = result.getArchitectureView();
        // Historical payloads can lack the element list entirely. Such a view cannot be drawn.
        report.setArchitectureView(view != null && view.getIncludedElements() != null ? view : null);
        report.setCandidateReview(result.hasCandidateReview());
        report.setCopilot(copilot);
        if (copilot != null) {
            report.setGapAnalysis(copilot.gaps());
            report.setPatternDetection(copilot.patterns());
            report.setRecommendation(copilot.recommendation());
        }
        if (report.getArchitectureView() != null && !view.getIncludedElements().isEmpty()) {
            String title = businessText == null ? "Report" : businessText.length() > 60
                    ? businessText.substring(0, 57) + "..." : businessText;
            report.setMermaidDiagram(mermaidExportService.export(
                    diagramProjectionService.projectRaw(view, title)));
        }
        return report;
    }

}
