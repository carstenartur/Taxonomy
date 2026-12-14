package com.taxonomy.dto;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class AnalysisResult {

    /** Frozen generation preference; null for historical or otherwise unrecorded evidence. */
    /** Recorded content language; absent historical values stay unknown. */
    private AnalysisLanguage analysisLanguage;
    public AnalysisLanguage getAnalysisLanguage() { return analysisLanguage; }
    public void setAnalysisLanguage(AnalysisLanguage value) { analysisLanguage = value; }

    private AnalysisReasonLength analysisReasonLength;
    public AnalysisReasonLength getAnalysisReasonLength() { return analysisReasonLength; }
    public void setAnalysisReasonLength(AnalysisReasonLength value) { analysisReasonLength = value; }

    /** Optional execution witness. Only the matching authorized local journal can establish its validity. */
    private String portfolioReuseWitness;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public String getPortfolioReuseWitness() { return portfolioReuseWitness; }
    public void setPortfolioReuseWitness(String value) { portfolioReuseWitness = value; }

    private FunctionalDesign functionalDesign;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public FunctionalDesign getFunctionalDesign() { return functionalDesign; }
    public void setFunctionalDesign(FunctionalDesign value) { functionalDesign = value; }

    private RequirementEvidenceRegister requirementEvidence;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public RequirementEvidenceRegister getRequirementEvidence() { return requirementEvidence; }
    public void setRequirementEvidence(RequirementEvidenceRegister value) { requirementEvidence = value; }

    public void freezeRequirementEvidence(String original) {
        requirementEvidence = RequirementEvidenceRegister.freeze(original, this);
    }

    public void freezeRequirementEvidence(String original, CandidateCohort admitted) {
        requirementEvidence = RequirementEvidenceRegister.freeze(original, this, admitted);
    }

    private AnalysisModelBinding modelBinding;
    public AnalysisModelBinding getModelBinding() { return modelBinding; }
    public void setModelBinding(AnalysisModelBinding value) {
        modelBinding = value;
        attachResponsibilities();
        // Tree and view setters already matched the retained rows. A binding only changes their revision.
        if (tree != null && !tree.isEmpty() && architectureView != null && architectureView.getIncludedElements() != null) {
            String revision = CatalogueElementOrigin.revision(value);
            for (var element : architectureView.getIncludedElements()) {
                var origin = element == null ? null : element.getCatalogueOrigin();
                if (origin != null && !java.util.Objects.equals(revision, origin.edition()))
                    element.setCatalogueOrigin(new CatalogueElementOrigin(origin.source(), origin.reference(), revision));
            }
        }
    }

    /** Affected units are derived only from comparable positive assessments in the admitted scope. */
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public Map<String, TaxonomyResponsibilityLookup.Assignment> getMatchedResponsibilities() {
        if (modelBinding == null || modelBinding.responsibilities().isEmpty()) return Map.of();
        var matched = new LinkedHashMap<String, TaxonomyResponsibilityLookup.Assignment>();
        getScores().forEach((code, score) -> {
            if (score <= 0 || modelBinding.rootCodes().contains(code)) return;
            var assignment = modelBinding.responsibilities().get(code);
            var assessment = analysisCoverage == null ? null : analysisCoverage.nodes().get(code);
            if (assignment != null && (assessment == null || assessment.state() == AnalysisCoverage.State.RELEVANT))
                matched.put(code, assignment);
        });
        return matched;
    }

    private List<AdministrativeSourceMatch> administrativeSources = List.of();
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public List<AdministrativeSourceMatch> getAdministrativeSources() { return administrativeSources; }
    public void setAdministrativeSources(List<AdministrativeSourceMatch> value) {
        administrativeSources = value == null ? List.of() : List.copyOf(value);
    }

    private AnalysisScope analysisScope = AnalysisScope.full();
    public AnalysisScope getAnalysisScope() { return analysisScope; }
    public void setAnalysisScope(AnalysisScope value) { analysisScope = AnalysisScope.orDefault(value); }

    private String analysisOperationId;
    private String analysisProviderId;
    /** Public model alias captured for a persisted analysis in its admitted provider scope. */
    private String analysisModelName;

    public String getAnalysisModelName() { return analysisModelName; }
    public void setAnalysisModelName(String value) { analysisModelName = value; }
    public String getAnalysisOperationId() { return analysisOperationId; }
    public void setAnalysisOperationId(String value) { analysisOperationId = value; }
    public String getAnalysisProviderId() { return analysisProviderId; }
    public void setAnalysisProviderId(String value) { analysisProviderId = value; }
    private AnalysisCoverage analysisCoverage;
    public AnalysisCoverage getAnalysisCoverage() { return analysisCoverage; }
    public void setAnalysisCoverage(AnalysisCoverage value) { analysisCoverage = value; }
    private AnalysisRecoveryView recovery;
    public AnalysisRecoveryView getRecovery() { return recovery; }
    public void setRecovery(AnalysisRecoveryView value) { recovery = value; }

    /** Reports computed before server completion; null for historical results. */
    private AnalysisCopilotResult copilot;
    public AnalysisCopilotResult getCopilot() { return copilot; }
    public void setCopilot(AnalysisCopilotResult value) { copilot = value; }

    /** Server-measured scoring, relation and architecture work; null for older/unmeasured results. */
    private Long analysisDurationMillis;
    public Long getAnalysisDurationMillis() { return analysisDurationMillis; }
    public void setAnalysisDurationMillis(Long value) {
        if (value != null && value < 0) throw new IllegalArgumentException("Analysis duration must not be negative");
        analysisDurationMillis = value;
    }


    /** Null for hierarchical analysis. An empty admitted cohort is a recorded zero. */
    private Integer candidateCohortSize;

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public Integer getCandidateCohortSize() { return candidateCohortSize; }
    public void setCandidateCohortSize(Integer size) { candidateCohortSize = size; }

    public boolean hasCandidateReview() {
        var report = relationSearchReport == null && architectureView != null
                ? architectureView.getRelationSearchReport() : relationSearchReport;
        return candidateCohortSize != null || report != null && CandidateCohort.isReviewPolicy(report.policy());
    }

    /** Immutable, requirement-scoped search evidence; never a global catalogue mutation. */
    private RelationSearchReport relationSearchReport;
    public RelationSearchReport getRelationSearchReport() { return relationSearchReport; }
    public void setRelationSearchReport(RelationSearchReport report) { this.relationSearchReport = report; }


    /**
     * Original node scores returned by analysis. Concrete PRODUCT entries are independent
     * suitability values and are retained separately from comparable relevance.
     */
    private Map<String, Double> rawScores = new LinkedHashMap<>();

    /**
     * True after a constructor or setter supplied non-null {@code rawScores}, even an empty
     * map. It makes JSON deserialization order-independent when both legacy {@code scores} and {@code rawScores}
     * are present.
     */
    private transient boolean explicitRawScores;

    /** Whether the current raw evidence came from the legacy JSON setter. */
    private transient boolean legacyScoresSupplied;

    /** Taxonomy-tree instance used to derive the currently cached score semantics. */
    private transient List<TaxonomyNodeDto> scoreSemanticsTree;

    /** Scalar metadata for a tree-less partial result; retained across serialization and recalculation. */
    private Map<String, AnalysisScoreSemantics.NodeContext> scoreSemanticsContext = Map.of();

    /** Version of the explicit score-semantics envelope. */
    private int scoreSemanticsVersion;

    /** SHA-256 of raw, effective, kind and parent score evidence. */
    private String scoreSemanticsFingerprintSha256;

    /** Node code → typed interpretation of the original score. */
    private Map<String, AnalysisScoreDetail> scoreDetails = new LinkedHashMap<>();

    /** Node code → comparable 0–100 relevance used by generic downstream consumers. */
    private Map<String, Double> effectiveScores = new LinkedHashMap<>();

    /** Concrete product code → original independent 0–100 suitability. */
    private Map<String, Double> productSuitabilityScores = new LinkedHashMap<>();

    /** Bounded compatibility warnings produced while deriving semantics for legacy payloads. */
    private List<String> scoreSemanticsWarnings = new ArrayList<>();

    /** Original node-code → reason text returned by the scoring provider. */
    private Map<String, List<RequirementNodeAssessment>> nodeAssessments = Map.of();
    private Map<String, String> reasons = new LinkedHashMap<>();

    /** Effective provider used for this analysis (informational/provenance). */
    private String provider;

    private List<TaxonomyNodeDto> tree;

    /** "SUCCESS", "PARTIAL", or "ERROR" */
    private String status;

    /** Accumulated warning messages (e.g. which roots were skipped). */
    private List<String> warnings = new ArrayList<>();

    /** Human-readable error/partial message; set when status is PARTIAL or ERROR. */
    private String errorMessage;

    /** Optional architecture view built from relation-aware propagation. */
    private RequirementArchitectureView architectureView;

    /**
     * Scoring discrepancies detected during analysis. Each entry indicates
     * a case where the LLM's raw child scores exceeded the parent's budget,
     * signalling a potential taxonomy inconsistency.
     */
    private List<TaxonomyDiscrepancy> discrepancies = new ArrayList<>();

    /** Relevant product families for which no catalogued product met the suitability threshold. */
    private List<ProductCoverageGap> productCoverageGaps = new ArrayList<>();

    /** Provisional (not-yet-persisted) relation hypotheses generated from scores. */
    private List<RelationHypothesisDto> provisionalRelations = new ArrayList<>();

    /** Git commit provenance and projection/index freshness metadata. */
    private ViewContext viewContext;

    public AnalysisResult() {}

    public AnalysisResult(Map<String, ? extends Number> rawScores, List<TaxonomyNodeDto> tree) {
        setRawScores(rawScores);
        this.tree = tree;
        refreshScoreSemantics();
    }

    /**
     * Returns comparable relevance values. Existing generic consumers therefore cannot silently
     * rank conditional product suitability as though it were absolute hierarchical relevance.
     * Use {@link #getRawScores()} or {@link #getProductSuitabilityScores()} for scoring evidence.
     */
    public Map<String, Double> getScores() {
        ensureScoreSemantics();
        return effectiveScores;
    }

    /**
     * Legacy JSON input. Old payloads contain only {@code scores}; new payloads also contain
     * {@code rawScores}, which takes precedence independently of property order.
     */
    public void setScores(Map<String, ? extends Number> scores) {
        if (!explicitRawScores) {
            this.rawScores = normalizeRawScores(scores);
            this.legacyScoresSupplied = true;
        }
    }

    public Map<String, Double> getRawScores() {
        return rawScores;
    }

    /**
     * Non-null raw evidence always wins over the legacy alias, including an explicit empty map.
     * Null means no new-format evidence: preserve an accepted legacy input, or clear a previous
     * constructor/explicit raw value. This also covers property-based JSON construction.
     */
    public void setRawScores(Map<String, ? extends Number> rawScores) {
        if (rawScores == null && legacyScoresSupplied) {
            return;
        }
        this.rawScores = normalizeRawScores(rawScores);
        this.explicitRawScores = rawScores != null;
        this.legacyScoresSupplied = false;
    }

    public int getScoreSemanticsVersion() {
        ensureScoreSemantics();
        return scoreSemanticsVersion;
    }
    public void setScoreSemanticsVersion(int scoreSemanticsVersion) {
        this.scoreSemanticsVersion = scoreSemanticsVersion;
    }

    public String getScoreSemanticsFingerprintSha256() {
        ensureScoreSemantics();
        return scoreSemanticsFingerprintSha256;
    }
    public void setScoreSemanticsFingerprintSha256(String scoreSemanticsFingerprintSha256) {
        this.scoreSemanticsFingerprintSha256 = scoreSemanticsFingerprintSha256;
    }

    public Map<String, AnalysisScoreDetail> getScoreDetails() {
        ensureScoreSemantics();
        return scoreDetails;
    }
    public void setScoreDetails(Map<String, AnalysisScoreDetail> scoreDetails) {
        this.scoreDetails = scoreDetails != null
                ? new LinkedHashMap<>(scoreDetails) : new LinkedHashMap<>();
    }

    public Map<String, Double> getEffectiveScores() {
        ensureScoreSemantics();
        return effectiveScores;
    }
    public void setEffectiveScores(Map<String, ? extends Number> effectiveScores) {
        this.effectiveScores = effectiveScores != null
                ? new LinkedHashMap<>(AnalysisScoreSemantics.normalizeScores(effectiveScores)) : new LinkedHashMap<>();
    }

    public Map<String, Double> getProductSuitabilityScores() {
        ensureScoreSemantics();
        return productSuitabilityScores;
    }
    public void setProductSuitabilityScores(Map<String, ? extends Number> productSuitabilityScores) {
        this.productSuitabilityScores = productSuitabilityScores != null
                ? new LinkedHashMap<>(AnalysisScoreSemantics.normalizeScores(productSuitabilityScores)) : new LinkedHashMap<>();
    }

    public List<String> getScoreSemanticsWarnings() {
        ensureScoreSemantics();
        return scoreSemanticsWarnings;
    }
    public void setScoreSemanticsWarnings(List<String> scoreSemanticsWarnings) {
        this.scoreSemanticsWarnings = scoreSemanticsWarnings != null
                ? new ArrayList<>(scoreSemanticsWarnings) : new ArrayList<>();
    }

    public Map<String, AnalysisScoreSemantics.NodeContext> getScoreSemanticsContext() {
        return scoreSemanticsContext;
    }

    public void setScoreSemanticsContext(Map<String, AnalysisScoreSemantics.NodeContext> context) {
        scoreSemanticsContext = context == null ? Map.of() : Map.copyOf(context);
        scoreSemanticsVersion = 0;
    }

    /** Rebuilds derived score views from the response tree or its compact partial-result context. */
    public final void refreshScoreSemantics() {
        rawScores = normalizeRawScores(rawScores);
        AnalysisScoreSemantics.Derived derived = (tree == null || tree.isEmpty()) && !scoreSemanticsContext.isEmpty()
                ? AnalysisScoreSemantics.deriveWithContexts(rawScores, scoreSemanticsContext)
                : AnalysisScoreSemantics.derive(rawScores, tree);
        scoreSemanticsVersion = AnalysisScoreSemantics.CURRENT_VERSION;
        scoreDetails = new LinkedHashMap<>(derived.scoreDetails());
        effectiveScores = new LinkedHashMap<>(derived.effectiveScores());
        productSuitabilityScores = new LinkedHashMap<>(derived.productSuitabilityScores());
        scoreSemanticsWarnings = new ArrayList<>(derived.warnings());
        scoreSemanticsFingerprintSha256 =
                AnalysisScoreSemanticsFingerprint.sha256(scoreDetails);
        scoreSemanticsTree = tree;
    }

    private static Map<String, Double> normalizeRawScores(Map<String, ? extends Number> scores) {
        return new LinkedHashMap<>(AnalysisScoreSemantics.normalizeScores(scores));
    }

    private void ensureScoreSemantics() {
        // Empty or absent raw evidence must invalidate stale derived views too.
        if (rawScores == null || !hasCompleteScoreSemantics()) {
            refreshScoreSemantics();
        }
    }

    private boolean hasCompleteScoreSemantics() {
        if (scoreSemanticsTree != tree
                || scoreSemanticsVersion != AnalysisScoreSemantics.CURRENT_VERSION
                || scoreDetails == null || effectiveScores == null
                || productSuitabilityScores == null
                || !scoreDetails.keySet().equals(rawScores.keySet())
                || !effectiveScores.keySet().equals(rawScores.keySet())) {
            return false;
        }
        int productCount = 0;
        for (Map.Entry<String, Double> entry : rawScores.entrySet()) {
            AnalysisScoreDetail detail = scoreDetails.get(entry.getKey());
            Double effective = effectiveScores.get(entry.getKey());
            if (entry.getValue() == null || detail == null || effective == null
                    || !entry.getKey().equals(detail.nodeCode())
                    || detail.rawScore() != Math.max(0, Math.min(100, entry.getValue()))
                    || detail.effectiveRelevance() != effective) {
                return false;
            }
            if (detail.isProductSuitability()) {
                productCount++;
                if (!Objects.equals(productSuitabilityScores.get(entry.getKey()), detail.rawScore())) {
                    return false;
                }
            }
        }
        return productSuitabilityScores.size() == productCount
                && Objects.equals(scoreSemanticsFingerprintSha256,
                        AnalysisScoreSemanticsFingerprint.sha256(scoreDetails));
    }

    private List<SiblingAssessmentReview> siblingAssessmentReviews = List.of();

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public List<SiblingAssessmentReview> getSiblingAssessmentReviews() { return siblingAssessmentReviews; }
    public void setSiblingAssessmentReviews(List<SiblingAssessmentReview> reviews) {
        siblingAssessmentReviews = reviews == null ? List.of() : reviews.stream().distinct().toList();
    }

    /** Recorded groups whose original lack of differentiation still applies to the retained evidence. */
    public List<SiblingAssessmentReview> activeSiblingAssessmentReviews() {
        return siblingAssessmentReviews.stream().filter(review -> review.stillApplies(reasons, nodeAssessments)).toList();
    }

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public Map<String, List<RequirementNodeAssessment>> getNodeAssessments() { return nodeAssessments; }

    public void setNodeAssessments(Map<String, List<RequirementNodeAssessment>> values) {
        nodeAssessments = RequirementNodeAssessment.immutableMap(values);
    }

    public Map<String, String> getReasons() { return reasons; }
    public void setReasons(Map<String, String> reasons) {
        this.reasons = reasons != null ? reasons : new LinkedHashMap<>();
    }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }

    public List<TaxonomyNodeDto> getTree() { return tree; }
    public void setTree(List<TaxonomyNodeDto> tree) {
        this.tree = tree;
        attachCatalogueOrigins();
        this.scoreSemanticsTree = null;
        this.scoreSemanticsVersion = 0;
        this.scoreSemanticsFingerprintSha256 = null;
    }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public List<String> getWarnings() { return warnings; }
    public void setWarnings(List<String> warnings) {
        this.warnings = warnings != null ? warnings : new ArrayList<>();
    }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public RequirementArchitectureView getArchitectureView() { return architectureView; }
    public void setArchitectureView(RequirementArchitectureView architectureView) {
        this.architectureView = architectureView;
        attachResponsibilities();
        attachCatalogueOrigins();
    }

    /** Reopen historical results from their own rows, including when JSON properties arrive in another order. */
    private void attachCatalogueOrigins() {
        if (tree == null || tree.isEmpty() || architectureView == null || architectureView.getIncludedElements() == null
                || architectureView.getIncludedElements().isEmpty()) return;
        var retained = CatalogueSourceUuids.retainedRows(tree);
        String edition = CatalogueElementOrigin.revision(modelBinding);
        for (var element : architectureView.getIncludedElements()) {
            if (element == null) continue;
            var row = retained.row(element.getNodeCode(), element.getTaxonomySheet(), element.claimedCatalogueUuid());
            element.setCatalogueTerm(CatalogueTerm.from(row));
            element.setCatalogueOrigin(row == null ? null : CatalogueElementOrigin.of(row.getSource(), row.getReference(), edition));
        }
    }

    private void attachResponsibilities() {
        if (modelBinding == null || modelBinding.responsibilities().isEmpty() || architectureView == null
                || architectureView.getIncludedElements() == null) return;
        architectureView.getIncludedElements().forEach(element -> {
            if (element != null && element.getNodeCode() != null) {
                element.setResponsibility(modelBinding.responsibilities().get(element.getNodeCode()));
            }
        });
    }

    public List<TaxonomyDiscrepancy> getDiscrepancies() { return discrepancies; }
    public void setDiscrepancies(List<TaxonomyDiscrepancy> discrepancies) {
        this.discrepancies = discrepancies != null ? discrepancies : new ArrayList<>();
    }

    public List<ProductCoverageGap> getProductCoverageGaps() { return productCoverageGaps; }
    public void setProductCoverageGaps(List<ProductCoverageGap> productCoverageGaps) {
        this.productCoverageGaps = productCoverageGaps != null
                ? productCoverageGaps : new ArrayList<>();
    }

    public List<RelationHypothesisDto> getProvisionalRelations() { return provisionalRelations; }
    public void setProvisionalRelations(List<RelationHypothesisDto> provisionalRelations) {
        this.provisionalRelations = provisionalRelations != null
                ? provisionalRelations : new ArrayList<>();
    }

    public ViewContext getViewContext() { return viewContext; }
    public void setViewContext(ViewContext viewContext) { this.viewContext = viewContext; }
}
