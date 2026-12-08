package com.taxonomy.reporting.api.decision;

import com.taxonomy.reporting.api.document.ArchitectureReportDocument;

import com.taxonomy.dto.AnalysisScoreDetail;
import com.taxonomy.dto.ProductCoverageGap;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.SiblingAssessmentReview;
import com.taxonomy.dto.TaxonomyDiscrepancy;
import com.taxonomy.dto.ViewContext;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable, format-neutral model for a hierarchical decision rationale report.
 *
 * <p>The model intentionally distinguishes a missing score (not evaluated) from an
 * explicit score of {@code 0} (evaluated and rejected). Renderers must preserve that
 * distinction and must never infer or change scores, hierarchy links, or provenance.</p>
 */
public record DecisionRationaleReport(
        String title,
        String languageTag,
        String requirement,
        ReportStatus status,
        ReportMetadata metadata,
        ExecutiveSummary executiveSummary,
        List<DecisionChapter> chapters,
        List<LeafCandidate> leadingLeaves,
        List<String> warnings,
        List<ProductCoverageGap> productCoverageGaps,
        List<TaxonomyDiscrepancy> discrepancies,
        ViewContext viewContext,
        Map<String, AnalysisScoreDetail> scoreDetails,
        com.taxonomy.reporting.api.document.ArchitectureReportDocument architecture,
        DecisionReportScope scope,
        Map<String, List<RequirementNodeAssessment>> nodeAssessments,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
        List<SiblingAssessmentReview> siblingAssessmentReviews,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        com.taxonomy.dto.RequirementEvidenceRegister requirementEvidence,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        AdministrativeReferenceAppendix administrativeReferences) {
    public DecisionRationaleReport(
            String title,
            String languageTag,
            String requirement,
            ReportStatus status,
            ReportMetadata metadata,
            ExecutiveSummary executiveSummary,
            List<DecisionChapter> chapters,
            List<LeafCandidate> leadingLeaves,
            List<String> warnings,
            List<ProductCoverageGap> productCoverageGaps,
            List<TaxonomyDiscrepancy> discrepancies,
            ViewContext viewContext,
            Map<String, AnalysisScoreDetail> scoreDetails,
            com.taxonomy.reporting.api.document.ArchitectureReportDocument architecture,
            DecisionReportScope scope,
            Map<String, List<RequirementNodeAssessment>> nodeAssessments,
            List<SiblingAssessmentReview> siblingAssessmentReviews,
            com.taxonomy.dto.RequirementEvidenceRegister requirementEvidence) {
        this(title, languageTag, requirement, status, metadata, executiveSummary, chapters, leadingLeaves, warnings,
                productCoverageGaps, discrepancies, viewContext, scoreDetails, architecture, scope, nodeAssessments,
                siblingAssessmentReviews, requirementEvidence, null);
    }

    public DecisionRationaleReport withAdministrativeReferences(AdministrativeReferenceAppendix references) {
        return new DecisionRationaleReport(title, languageTag, requirement, status, metadata, executiveSummary, chapters, leadingLeaves,
                warnings, productCoverageGaps, discrepancies, viewContext, scoreDetails, architecture, scope, nodeAssessments,
                siblingAssessmentReviews, requirementEvidence, references);
    }

    public DecisionRationaleReport(
            String title,
            String languageTag,
            String requirement,
            ReportStatus status,
            ReportMetadata metadata,
            ExecutiveSummary executiveSummary,
            List<DecisionChapter> chapters,
            List<LeafCandidate> leadingLeaves,
            List<String> warnings,
            List<ProductCoverageGap> productCoverageGaps,
            List<TaxonomyDiscrepancy> discrepancies,
            ViewContext viewContext,
            Map<String, AnalysisScoreDetail> scoreDetails,
            com.taxonomy.reporting.api.document.ArchitectureReportDocument architecture,
            DecisionReportScope scope,
            Map<String, List<RequirementNodeAssessment>> nodeAssessments,
            List<SiblingAssessmentReview> siblingAssessmentReviews) {
        this(title, languageTag, requirement, status, metadata, executiveSummary, chapters, leadingLeaves, warnings,
                productCoverageGaps, discrepancies, viewContext, scoreDetails, architecture, scope, nodeAssessments,
                siblingAssessmentReviews, null);
    }

    public DecisionRationaleReport withRequirementEvidence(com.taxonomy.dto.RequirementEvidenceRegister value) {
        return new DecisionRationaleReport(title, languageTag, requirement, status, metadata, executiveSummary, chapters, leadingLeaves, warnings,
                productCoverageGaps, discrepancies, viewContext, scoreDetails, architecture, scope, nodeAssessments,
                siblingAssessmentReviews, value, administrativeReferences);
    }


    public DecisionRationaleReport {
        languageTag = normalized(languageTag, "en");
        requirement = requirement == null ? "" : requirement;
        nodeAssessments = RequirementNodeAssessment.immutableMap(nodeAssessments);
        // A scoped report only displays sibling comparisons within its selected requirement assessments.
        var selectedReviews = new java.util.ArrayList<SiblingAssessmentReview>();
        if (siblingAssessmentReviews != null) {
            for (var group : siblingAssessmentReviews) {
                var visible = group.nodeCodes().stream().filter(nodeAssessments::containsKey).toList();
                if (visible.size() >= 2) selectedReviews.add(new SiblingAssessmentReview(group.parentCode(), visible));
            }
        }
        siblingAssessmentReviews = selectedReviews.stream().distinct().toList();
        status = status == null ? ReportStatus.DRAFT_INCOMPLETE : status;
        chapters = immutable(chapters);
        leadingLeaves = immutable(leadingLeaves);
        warnings = immutable(warnings);
        productCoverageGaps = immutable(productCoverageGaps);
        discrepancies = immutable(discrepancies);
        scope = scope == null ? DecisionReportScope.legacy(chapters) : scope;
        scoreDetails = scoreDetails == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(scoreDetails));
    }

    public DecisionRationaleReport(String title, String languageTag, String requirement, ReportStatus status,
            ReportMetadata metadata, ExecutiveSummary executiveSummary, List<DecisionChapter> chapters,
            List<LeafCandidate> leadingLeaves, List<String> warnings, List<ProductCoverageGap> productCoverageGaps,
            List<TaxonomyDiscrepancy> discrepancies, ViewContext viewContext, Map<String,AnalysisScoreDetail> scoreDetails,
            com.taxonomy.reporting.api.document.ArchitectureReportDocument architecture) {
        this(title, languageTag, requirement, status, metadata, executiveSummary, chapters, leadingLeaves,
                warnings, productCoverageGaps, discrepancies, viewContext, scoreDetails, architecture, null);
    }

    public DecisionRationaleReport(String title, String languageTag, String requirement, ReportStatus status,
            ReportMetadata metadata, ExecutiveSummary executiveSummary, List<DecisionChapter> chapters,
            List<LeafCandidate> leadingLeaves, List<String> warnings, List<ProductCoverageGap> productCoverageGaps,
            List<TaxonomyDiscrepancy> discrepancies, ViewContext viewContext, Map<String, AnalysisScoreDetail> scoreDetails,
            ArchitectureReportDocument architecture, DecisionReportScope scope) {
        this(title, languageTag, requirement, status, metadata, executiveSummary, chapters, leadingLeaves,
                warnings, productCoverageGaps, discrepancies, viewContext, scoreDetails, architecture, scope, Map.of());
    }

    public DecisionRationaleReport(String title, String languageTag, String requirement, ReportStatus status,
            ReportMetadata metadata, ExecutiveSummary executiveSummary, List<DecisionChapter> chapters,
            List<LeafCandidate> leadingLeaves, List<String> warnings, List<ProductCoverageGap> productCoverageGaps,
            List<TaxonomyDiscrepancy> discrepancies, ViewContext viewContext, Map<String, AnalysisScoreDetail> scoreDetails,
            ArchitectureReportDocument architecture, DecisionReportScope scope,
            Map<String, List<RequirementNodeAssessment>> nodeAssessments) {
        this(title, languageTag, requirement, status, metadata, executiveSummary, chapters, leadingLeaves, warnings,
                productCoverageGaps, discrepancies, viewContext, scoreDetails, architecture, scope, nodeAssessments, List.of());
    }

    public DecisionRationaleReport withSiblingAssessmentReviews(List<SiblingAssessmentReview> reviews) {
        return new DecisionRationaleReport(title, languageTag, requirement, status, metadata, executiveSummary,
                chapters, leadingLeaves, warnings, productCoverageGaps, discrepancies, viewContext,
                scoreDetails, architecture, scope, nodeAssessments, reviews, requirementEvidence, administrativeReferences);
    }

    public DecisionRationaleReport withNodeAssessments(Map<String, List<RequirementNodeAssessment>> assessments) {
        return new DecisionRationaleReport(title, languageTag, requirement, status, metadata, executiveSummary,
                chapters, leadingLeaves, warnings, productCoverageGaps, discrepancies, viewContext,
                scoreDetails, architecture, scope, assessments, siblingAssessmentReviews, requirementEvidence, administrativeReferences);
    }

    public DecisionRationaleReport withTitle(String displayTitle) {
        return new DecisionRationaleReport(displayTitle, languageTag, requirement, status, metadata, executiveSummary,
                chapters, leadingLeaves, warnings, productCoverageGaps, discrepancies, viewContext,
                scoreDetails, architecture, scope, nodeAssessments, siblingAssessmentReviews, requirementEvidence, administrativeReferences);
    }

    public DecisionRationaleReport withScope(DecisionReportScope selection) {
        return new DecisionRationaleReport(title, languageTag, requirement, status, metadata, executiveSummary,
                chapters, leadingLeaves, warnings, productCoverageGaps, discrepancies, viewContext,
                scoreDetails, architecture, selection, nodeAssessments, siblingAssessmentReviews, requirementEvidence, administrativeReferences);
    }

    public DecisionRationaleReport(String title, String languageTag, String requirement, ReportStatus status,
            ReportMetadata metadata, ExecutiveSummary executiveSummary, List<DecisionChapter> chapters,
            List<LeafCandidate> leadingLeaves, List<String> warnings, List<ProductCoverageGap> productCoverageGaps,
            List<TaxonomyDiscrepancy> discrepancies, ViewContext viewContext, Map<String,AnalysisScoreDetail> scoreDetails) {
        this(title,languageTag,requirement,status,metadata,executiveSummary,chapters,leadingLeaves,warnings,
                productCoverageGaps,discrepancies,viewContext,scoreDetails,null);
    }
    public DecisionRationaleReport withArchitecture(com.taxonomy.reporting.api.document.ArchitectureReportDocument document) {
        return new DecisionRationaleReport(title,languageTag,requirement,status,metadata,executiveSummary,chapters,
                leadingLeaves,warnings,productCoverageGaps,discrepancies,viewContext,scoreDetails,document,scope,nodeAssessments,siblingAssessmentReviews, requirementEvidence, administrativeReferences);
    }

    private static final java.util.regex.Pattern FAILED_QUESTION = java.util.regex.Pattern.compile("FAILED:[a-fA-F0-9]{64}");
    private static final java.util.regex.Pattern OPEN_QUESTION = java.util.regex.Pattern.compile("LEFT_OPEN:[a-fA-F0-9]{64}");

    private static String coverageWarning(String reason, boolean german) {
        if (FAILED_QUESTION.matcher(reason).matches()) {
            return german ? "Die Bewertung ist fehlgeschlagen." : "The assessment failed.";
        }
        if (OPEN_QUESTION.matcher(reason).matches()) {
            return german ? "Die Bewertung wurde offengelassen." : "The assessment was left open.";
        }
        return reason;
    }

    /** Coverage changes the qualification of conclusions, never the original requirement or scores. */
    public DecisionRationaleReport withAnalysisCoverage(com.taxonomy.dto.AnalysisCoverage coverage) {
        if (coverage == null) return this;
        if (scope.decisionTree().candidateReview() != null || !coverage.hasOpenEvaluations()) return withScope(scope.withCoverage(coverage));
        var notes = new java.util.ArrayList<>(warnings);
        boolean de = languageTag.startsWith("de");
        String summaryText = (de
                ? "Teilergebnis. Die Analyse umfasst %d Katalogelemente. "
                        + "Eine Einzelbewertung liegt bei %d vor und fehlt bei %d. Bei %d davon ist die Bewertung fehlgeschlagen, offen oder blockiert."
                : "Partial result. Of %d catalogue elements, %d received an individual assessment. "
                        + "The number without an individual assessment is %d. For %d of these, the assessment failed, remains open or is blocked.")
                .formatted(coverage.nodes().size(), coverage.assessedNodes(), coverage.unknownNodes(), coverage.failedOrBlockedNodes());
        long pruned = coverage.nodes().values().stream()
                .filter(node -> node.state() == com.taxonomy.dto.AnalysisCoverage.State.UNKNOWN
                        && "NOT_VISITED_PARENT_EXCLUDED".equals(node.reason())).count();
        if (pruned > 0) {
            summaryText += (de ? " Bei %d weiteren wurde der übergeordnete Zweig ausgeschlossen."
                    : " For a further %d, the parent branch was excluded.").formatted(pruned);
        }
        notes.add(summaryText + (de ? " Fehlende Bewertungen sind keine negativen Befunde."
                : " Missing assessments are not negative findings."));
        coverage.nodes().entrySet().stream()
                .filter(e -> e.getValue().reason() != null && (e.getValue().reason().startsWith("FAILED:")
                        || e.getValue().reason().startsWith("LEFT_OPEN:")))
                .sorted(java.util.Map.Entry.comparingByKey()).limit(50)
                .forEach(e -> notes.add(e.getKey() + ": " + coverageWarning(e.getValue().reason(), de)));
        if (coverage.nodes().values().stream().filter(n -> n.reason() != null
                && (n.reason().startsWith("FAILED:") || n.reason().startsWith("LEFT_OPEN:"))).count() > 50)
            notes.add(de ? "Weitere offene Bewertungen sind im vollständigen JSON-Export aufgeführt."
                    : "Additional open assessments are listed in the complete JSON export.");
        var summary = executiveSummary == null ? null : new ExecutiveSummary(
                executiveSummary.leadingLeaf(), executiveSummary.path(),
                (de ? "Vorläufig unter den bisher bewerteten Kandidaten: " : "Provisional among assessed candidates: ")
                        + executiveSummary.conciseConclusion(), executiveSummary.methodologyNote());
        return new DecisionRationaleReport(title, languageTag, requirement, ReportStatus.DRAFT_INCOMPLETE,
                metadata, summary, chapters, leadingLeaves, notes, productCoverageGaps,
                discrepancies, viewContext, scoreDetails, architecture, scope.withCoverage(coverage), nodeAssessments, siblingAssessmentReviews, requirementEvidence, administrativeReferences);
    }

    /** Backward-compatible constructor used by the hierarchy builder before score adaptation. */
    public DecisionRationaleReport(
            String title,
            String languageTag,
            String requirement,
            ReportStatus status,
            ReportMetadata metadata,
            ExecutiveSummary executiveSummary,
            List<DecisionChapter> chapters,
            List<LeafCandidate> leadingLeaves,
            List<String> warnings,
            List<ProductCoverageGap> productCoverageGaps,
            List<TaxonomyDiscrepancy> discrepancies,
            ViewContext viewContext) {
        this(title, languageTag, requirement, status, metadata, executiveSummary,
                chapters, leadingLeaves, warnings, productCoverageGaps, discrepancies,
                viewContext, Map.of());
    }

    public enum ReportStatus {
        FINAL,
        FINAL_WITH_WARNINGS,
        DRAFT_INCOMPLETE,
        NO_RESULT
    }

    public record ReportMetadata(
            Instant generatedAt,
            String generatedBy,
            String taxonomyApplicationVersion,
            String taxonomyBuildCommit,
            String taxonomyCatalogueFile,
            String taxonomyDataVersion,
            String taxonomyCatalogueResourceSha256,
            String taxonomyDataFingerprintSha256,
            String analysisSnapshotFingerprintSha256,
            String taxonomyDataSource,
            int taxonomyNodeCount,
            int taxonomyRootCount,
            String repositoryId,
            String workspaceId,
            String branch,
            String basedOnCommit,
            Instant basedOnCommitTimestamp,
            boolean projectionStale,
            boolean indexStale,
            String analysisProvider,
            String analysisStatus,
            String analysisModel,
            String analysisSnapshotId,
            Long projectId,
            Long requirementId,
            Long requirementVersionId,
            Integer requirementVersionNumber,
            Instant analysisCreatedAt,
            String analysisCreatedBy,
            String recordedTaxonomyFingerprintSha256,
            String promptFingerprintSha256,
            boolean hierarchyFromImmutableSnapshot,
            String reportTimeZone,
            int suppliedReasonCount,
            int evaluatedNodeCount,
            int positiveNodeCount,
            double completenessPercent,
            Long analysisDurationMillis) {
        public ReportMetadata(
            Instant generatedAt,
            String generatedBy,
            String taxonomyApplicationVersion,
            String taxonomyBuildCommit,
            String taxonomyCatalogueFile,
            String taxonomyDataVersion,
            String taxonomyCatalogueResourceSha256,
            String taxonomyDataFingerprintSha256,
            String analysisSnapshotFingerprintSha256,
            String taxonomyDataSource,
            int taxonomyNodeCount,
            int taxonomyRootCount,
            String repositoryId,
            String workspaceId,
            String branch,
            String basedOnCommit,
            Instant basedOnCommitTimestamp,
            boolean projectionStale,
            boolean indexStale,
            String analysisProvider,
            String analysisStatus,
            String analysisModel,
            String analysisSnapshotId,
            Long projectId,
            Long requirementId,
            Long requirementVersionId,
            Integer requirementVersionNumber,
            Instant analysisCreatedAt,
            String analysisCreatedBy,
            String recordedTaxonomyFingerprintSha256,
            String promptFingerprintSha256,
            boolean hierarchyFromImmutableSnapshot,
            String reportTimeZone,
            int suppliedReasonCount,
            int evaluatedNodeCount,
            int positiveNodeCount,
            double completenessPercent) {
            this(generatedAt, generatedBy, taxonomyApplicationVersion, taxonomyBuildCommit, taxonomyCatalogueFile, taxonomyDataVersion, taxonomyCatalogueResourceSha256, taxonomyDataFingerprintSha256, analysisSnapshotFingerprintSha256, taxonomyDataSource, taxonomyNodeCount, taxonomyRootCount, repositoryId, workspaceId, branch, basedOnCommit, basedOnCommitTimestamp, projectionStale, indexStale, analysisProvider, analysisStatus, analysisModel, analysisSnapshotId, projectId, requirementId, requirementVersionId, requirementVersionNumber, analysisCreatedAt, analysisCreatedBy, recordedTaxonomyFingerprintSha256, promptFingerprintSha256, hierarchyFromImmutableSnapshot, reportTimeZone, suppliedReasonCount, evaluatedNodeCount, positiveNodeCount, completenessPercent, null);
        }

        public ReportMetadata {
            if (analysisDurationMillis != null && analysisDurationMillis < 0)
                throw new IllegalArgumentException("Analysis duration must not be negative");
        }


        public ReportMetadata withAnalysisSnapshotFingerprintSha256(String fingerprint) {
            return new ReportMetadata(
                    generatedAt,
                    generatedBy,
                    taxonomyApplicationVersion,
                    taxonomyBuildCommit,
                    taxonomyCatalogueFile,
                    taxonomyDataVersion,
                    taxonomyCatalogueResourceSha256,
                    taxonomyDataFingerprintSha256,
                    fingerprint,
                    taxonomyDataSource,
                    taxonomyNodeCount,
                    taxonomyRootCount,
                    repositoryId,
                    workspaceId,
                    branch,
                    basedOnCommit,
                    basedOnCommitTimestamp,
                    projectionStale,
                    indexStale,
                    analysisProvider,
                    analysisStatus,
                    analysisModel,
                    analysisSnapshotId,
                    projectId,
                    requirementId,
                    requirementVersionId,
                    requirementVersionNumber,
                    analysisCreatedAt,
                    analysisCreatedBy,
                    recordedTaxonomyFingerprintSha256,
                    promptFingerprintSha256,
                    hierarchyFromImmutableSnapshot,
                    reportTimeZone,
                    suppliedReasonCount,
                    evaluatedNodeCount,
                    positiveNodeCount,
                    completenessPercent, analysisDurationMillis);
        }
    }

    public record ExecutiveSummary(
            LeafCandidate leadingLeaf,
            List<PathStep> path,
            String conciseConclusion,
            String methodologyNote) {

        public ExecutiveSummary {
            path = immutable(path);
        }
    }

    public record LeafCandidate(
            String code,
            String title,
            double score,
            String taxonomyRoot,
            int depth,
            String hierarchyPath,
            String reason,
            ReasonSource reasonSource) {
    }

    public record PathStep(
            int position,
            String code,
            String title,
            Double absoluteScore,
            Double localSharePercent,
            String reason,
            ReasonSource reasonSource) {
    }

    public record DecisionChapter(
            int number,
            String parentCode,
            String parentTitle,
            String parentDescription,
            Double parentScore,
            int hierarchyLevel,
            boolean complete,
            String decisionSummary,
            String comparativeRationale,
            List<ChildDecision> children,
            List<String> missingChildCodes) {

        public DecisionChapter {
            children = immutable(children);
            missingChildCodes = immutable(missingChildCodes);
        }
    }

    public enum Disposition {
        CONTINUED,
        SELECTED_PARENT,
        CANDIDATE_REVIEW,
        NAVIGATION,
        CHILDREN_OPEN,
        LEAF_CANDIDATE,
        REJECTED,
        NOT_EVALUATED
    }

    public enum ReasonSource {
        AI_SCORING,
        REQUIREMENT_ASSESSMENT,
        CANDIDATE_REVIEW,
        DETERMINISTIC_TRACE,
        MISSING
    }

    public record ChildDecision(
            String code,
            String title,
            String description,
            Double absoluteScore,
            Double localSharePercent,
            Integer rank,
            boolean leadingSibling,
            Disposition disposition,
            String reason,
            ReasonSource reasonSource,
            boolean leaf) {
    }

    private static String normalized(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.strip();
    }

    private static <T> List<T> immutable(List<T> value) {
        return value == null ? List.of() : List.copyOf(value);
    }
}
