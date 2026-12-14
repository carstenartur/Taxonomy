package com.taxonomy.dto;

import java.util.List;
import java.util.Map;

/**
 * DTO representing a saved (exported/imported) taxonomy analysis result.
 *
 * <p>Semantic distinction:
 * <ul>
 *   <li>A node code <b>present with value {@code 0}</b> → the node was <b>evaluated and scored 0%</b> (not relevant)</li>
 *   <li>A node code <b>absent / {@code null}</b> → the node was <b>not yet evaluated</b></li>
 * </ul>
 *
 * <p>Version history:
 * <ul>
 *   <li><b>Version 1</b>: Original format with requirement, scores, reasons</li>
 *   <li><b>Version 2</b>: Adds optional provenance data (sources, sourceVersions, sourceFragments, requirementSourceLinks)</li>
 *   <li><b>Version 5</b>: Qualitative candidate review, optionally alongside recorded scores.</li>
 *   <li><b>Version 4</b>: Decimal percentages; raw scores remain distinct from effective relevance. Automatic coverage, when supplied, is validated as in version 3.</li>
 *   <li><b>Version 3</b>: Requires raw scores, own assessment/subtree coverage and analysis status; older readers reject it rather than silently losing unknowns.</li>
 * </ul>
 */
public class SavedAnalysis {

    public static final int CANDIDATE_VERSION = 5;
    private Integer candidateCohortSize;
    private RelationSearchReport relationSearchReport;

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public Integer getCandidateCohortSize() { return candidateCohortSize; }

    /** Accept a JSON integer, including zero, without coercing numeric strings or decimals. */
    public void setCandidateCohortSize(Object size) {
        if (size == null) { candidateCohortSize = null; return; }
        if (!(size instanceof Integer || size instanceof Long) || ((Number) size).longValue() < 0
                || ((Number) size).longValue() > CandidateCohort.MAX_CANDIDATES)
            throw new IllegalArgumentException("Invalid candidate cohort size");
        candidateCohortSize = ((Number) size).intValue();
    }

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public RelationSearchReport getRelationSearchReport() { return relationSearchReport; }
    public void setRelationSearchReport(RelationSearchReport value) { relationSearchReport = value; }

    public boolean hasCandidateReview() { return candidateCohortSize != null || relationSearchReport != null; }

    /** Frozen passage inventory. Historical score files may omit it. */
    private FunctionalDesign functionalDesign;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public FunctionalDesign getFunctionalDesign() { return functionalDesign; }
    public void setFunctionalDesign(FunctionalDesign value) { functionalDesign = value; }

    private RequirementEvidenceRegister requirementEvidence;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public RequirementEvidenceRegister getRequirementEvidence() { return requirementEvidence; }
    public void setRequirementEvidence(RequirementEvidenceRegister value) { requirementEvidence = value; }

    /** Informational model evidence from the score file. It grants no authority over a server operation. */
    private AnalysisModelBinding modelBinding;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public AnalysisModelBinding getModelBinding() { return modelBinding; }
    public void setModelBinding(AnalysisModelBinding value) { modelBinding = value; }

    /** Portable evidence for display/export, never proof of an owned server operation. */
    private AnalysisCopilotResult copilot;
    public AnalysisCopilotResult getCopilot() { return copilot; }
    public void setCopilot(AnalysisCopilotResult value) { copilot = value; }

    /** Recorded node interpretations carried by portable saved analyses. */
    private Map<String, List<RequirementNodeAssessment>> nodeAssessments = Map.of();

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public Map<String, List<RequirementNodeAssessment>> getNodeAssessments() { return nodeAssessments; }

    public void setNodeAssessments(Map<String, List<RequirementNodeAssessment>> values) {
        if (values != null && values.size() > 25_000)
            throw new IllegalArgumentException("Too many node assessments");
        nodeAssessments = RequirementNodeAssessment.immutableMap(values);
    }

    private List<SiblingAssessmentReview> siblingAssessmentReviews = List.of();

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public List<SiblingAssessmentReview> getSiblingAssessmentReviews() { return siblingAssessmentReviews; }

    public void setSiblingAssessmentReviews(List<SiblingAssessmentReview> reviews) {
        if (reviews == null) {
            siblingAssessmentReviews = List.of();
            return;
        }
        for (var review : reviews) {
            if (review == null || !validReviewCode(review.parentCode())
                    || review.nodeCodes().stream().anyMatch(code -> !validReviewCode(code)))
                throw new IllegalArgumentException("Invalid sibling assessment identity");
        }
        // Keep the recorded finding even if a later manual edit distinguishes the nodes.
        // Reports evaluate it against the current reasons and passage evidence.
        siblingAssessmentReviews = reviews.stream().distinct().toList();
    }

    private static boolean validReviewCode(String code) {
        return code.length() <= 256 && code.equals(code.strip());
    }

    public void validateNodeAssessments() {
        if (functionalDesign != null && !functionalDesign.matches(requirement))
            throw new IllegalArgumentException("Functional design belongs to a different requirement");
        if (requirementEvidence != null) requirementEvidence.requireSource(requirement);
        nodeAssessments.forEach((code, assessments) -> {
            if (code.length() > 256 || !code.equals(code.strip()))
                throw new IllegalArgumentException("Invalid node assessment identity");
            assessments.forEach(assessment -> assessment.requireOriginalSource(requirement));
        });
    }

    /** Recorded content language; absent historical values stay unknown. */
    private AnalysisLanguage analysisLanguage;
    public AnalysisLanguage getAnalysisLanguage() { return analysisLanguage; }
    public void setAnalysisLanguage(AnalysisLanguage value) { analysisLanguage = value; }

    /** Frozen generation preference; absent for manual and legacy evidence. */
    private AnalysisReasonLength analysisReasonLength;
    public AnalysisReasonLength getAnalysisReasonLength() { return analysisReasonLength; }
    public void setAnalysisReasonLength(AnalysisReasonLength value) { analysisReasonLength = value; }

    /** Optional follow-up locator; authority is revalidated by the operation owner on every use. */
    private String analysisOperationId;
    private String analysisProviderId;
    public String getAnalysisOperationId() { return analysisOperationId; }
    public void setAnalysisOperationId(String value) { analysisOperationId = value; }
    public String getAnalysisProviderId() { return analysisProviderId; }
    public void setAnalysisProviderId(String value) { analysisProviderId = value; }

    /** Optional frozen automatic-run provenance; manual and legacy evidence may have none. */
    private AnalysisScope analysisScope;
    public AnalysisScope getAnalysisScope() { return analysisScope; }
    public void setAnalysisScope(AnalysisScope value) { analysisScope = value; }

    /** Format version — {@code 1} for legacy, {@code 2} for provenance support. */
    private int version = 2;

    /** The business requirement text that was analyzed. */
    private String requirement;

    /** ISO 8601 timestamp of when the analysis was performed or exported. */
    private String timestamp;

    /** Name of the LLM provider that generated these scores (informational). */
    private String provider;

    /**
     * Node code → score (0–100).
     * {@code 0} means the node was evaluated but scored zero (not relevant).
     * An absent key means the node was not evaluated at all.
     */
    private Map<String, Double> scores;

    /**
     * Node code → reason text (optional, may be sparse).
     */
    private Map<String, String> reasons;

    /** Source artifacts referenced by this analysis (optional, may be null). */
    private List<SourceArtifactDto> sources;

    /** Source versions (optional, may be null). */
    private List<SourceVersionDto> sourceVersions;

    /** Source fragments (optional, may be null). */
    private List<SourceFragmentDto> sourceFragments;

    /** Requirement-to-source links (optional, may be null). */
    private List<RequirementSourceLinkDto> requirementSourceLinks;

    private AnalysisCoverage analysisCoverage;
    private String analysisStatus;
    private Map<String, Double> rawScores;
    public AnalysisCoverage getAnalysisCoverage() { return analysisCoverage; }
    public void setAnalysisCoverage(AnalysisCoverage value) { analysisCoverage = value; }
    public String getAnalysisStatus() { return analysisStatus; }
    public void setAnalysisStatus(String value) { analysisStatus = value; }
    public Map<String, Double> getRawScores() { return rawScores; }
    public void setRawScores(Map<String, ? extends Number> value) { rawScores = value == null ? null : new java.util.LinkedHashMap<>(AnalysisScoreSemantics.normalizeScores(value)); }

    /** Validate recorded coverage in versions 3 and 4 before publishing or consuming a score file. */
    public void validateCoverageEvidence() {
        // Version 4 also supports manual scores without fabricated automatic coverage.
        // Version 3 retains its original mandatory coverage contract.
        if (this.getVersion() == 3 || this.getVersion() >= 4 && this.getAnalysisCoverage() != null) {
            var coverage = this.getAnalysisCoverage(); var raw = this.getRawScores();
            if (coverage == null || raw == null || this.getScores() == null || this.getAnalysisStatus() == null
                    || this.getAnalysisStatus().isBlank() || raw.size() > 25000
                    || !raw.keySet().containsAll(this.getScores().keySet()))
                throw new IllegalArgumentException("Recorded coverage requires complete raw evidence, status and coverage metadata");
            for (var entry : raw.entrySet()) {
                var assessment = coverage.nodes().get(entry.getKey());
                if (assessment == null || assessment.state() == com.taxonomy.dto.AnalysisCoverage.State.UNKNOWN
                        || !java.util.Objects.equals(entry.getValue(), assessment.score()))
                    throw new IllegalArgumentException("Raw evidence disagrees with assessment coverage");
            }
            for (var entry : coverage.nodes().entrySet()) if (entry.getValue().state() != com.taxonomy.dto.AnalysisCoverage.State.UNKNOWN
                    && !raw.containsKey(entry.getKey()))
                throw new IllegalArgumentException("Coverage contains a completed assessment without its raw evidence");
            for (var entry : this.getScores().entrySet()) {
                var assessment = coverage.nodes().get(entry.getKey());
                if (assessment == null || !java.util.Objects.equals(entry.getValue(), assessment.effectiveRelevance()))
                    throw new IllegalArgumentException("Effective evidence disagrees with assessment coverage");
            }
            if (coverage.hasOpenEvaluations()) this.setAnalysisStatus("PARTIAL");
        }

    }

    public SavedAnalysis() {}

    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }

    public String getRequirement() { return requirement; }
    public void setRequirement(String requirement) { this.requirement = requirement; }

    public String getTimestamp() { return timestamp; }
    public void setTimestamp(String timestamp) { this.timestamp = timestamp; }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }

    public Map<String, Double> getScores() { return scores; }
    public void setScores(Map<String, ? extends Number> scores) { this.scores = scores == null ? null : new java.util.LinkedHashMap<>(AnalysisScoreSemantics.normalizeScores(scores)); }

    public Map<String, String> getReasons() { return reasons; }
    public void setReasons(Map<String, String> reasons) { this.reasons = reasons; }

    public List<SourceArtifactDto> getSources() { return sources; }
    public void setSources(List<SourceArtifactDto> sources) { this.sources = sources; }

    public List<SourceVersionDto> getSourceVersions() { return sourceVersions; }
    public void setSourceVersions(List<SourceVersionDto> sourceVersions) { this.sourceVersions = sourceVersions; }

    public List<SourceFragmentDto> getSourceFragments() { return sourceFragments; }
    public void setSourceFragments(List<SourceFragmentDto> sourceFragments) { this.sourceFragments = sourceFragments; }

    public List<RequirementSourceLinkDto> getRequirementSourceLinks() { return requirementSourceLinks; }
    public void setRequirementSourceLinks(List<RequirementSourceLinkDto> requirementSourceLinks) { this.requirementSourceLinks = requirementSourceLinks; }
}
