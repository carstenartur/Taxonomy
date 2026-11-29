package com.taxonomy.dto;

public class AnalysisRequest {

    private String expectedCommit;
    private Long expectedSemanticRevision;
    private String expectedCatalogueRevision;
    private AnalysisModelBinding modelBinding;
    private CandidateCohort candidateCohort;
    private boolean candidateReview;

    /** Opts into independent candidate review. Catalogue revision pins are also valid for legacy scoring. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_DEFAULT)
    public boolean isCandidateReview() { return candidateReview; }
    public void setCandidateReview(boolean value) { candidateReview = value; }

    /** Server-admitted candidates persisted with a resumable request. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public CandidateCohort getCandidateCohort() { return candidateCohort; }
    public void setCandidateCohort(CandidateCohort value) { candidateCohort = value; }

    public String getExpectedCommit() { return expectedCommit; }
    public void setExpectedCommit(String value) { expectedCommit = value; }
    public Long getExpectedSemanticRevision() { return expectedSemanticRevision; }
    public void setExpectedSemanticRevision(Long value) { expectedSemanticRevision = value; }

    /** Optional precondition when refining an earlier read-only catalogue preview. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public String getExpectedCatalogueRevision() { return expectedCatalogueRevision; }
    public void setExpectedCatalogueRevision(String value) { expectedCatalogueRevision = value; }

    /** Stored with a durable request. The HTTP adapter clears untrusted input before admission. */
    public AnalysisModelBinding getModelBinding() { return modelBinding; }
    public void setModelBinding(AnalysisModelBinding value) { modelBinding = value; }

    /** Recorded content language; absent historical values stay unknown. */
    private AnalysisLanguage analysisLanguage;
    public AnalysisLanguage getAnalysisLanguage() { return analysisLanguage; }
    public void setAnalysisLanguage(AnalysisLanguage value) { analysisLanguage = value; }

    /** Omitted on a new request: capture the runtime preference once at admission. */
    private AnalysisReasonLength analysisReasonLength;
    public AnalysisReasonLength getAnalysisReasonLength() { return analysisReasonLength; }
    public void setAnalysisReasonLength(AnalysisReasonLength value) { analysisReasonLength = value; }

    private AnalysisScope analysisScope = AnalysisScope.full();
    public AnalysisScope getAnalysisScope() { return analysisScope; }
    public void setAnalysisScope(AnalysisScope value) { analysisScope = AnalysisScope.orDefault(value); }

    /** Owned, revision-bound source of accepted node answers for an additive analysis. */
    private String taxonomySourceContinuationId;
    private Long taxonomySourceVersion;
    /** Server-frozen work selection; analysisScope is the accumulated result scope. */
    private AnalysisScope taxonomyRequestedScope;
    public String getTaxonomySourceContinuationId() { return taxonomySourceContinuationId; }
    public void setTaxonomySourceContinuationId(String value) { taxonomySourceContinuationId = value; }
    public Long getTaxonomySourceVersion() { return taxonomySourceVersion; }
    public void setTaxonomySourceVersion(Long value) { taxonomySourceVersion = value; }
    public AnalysisScope getTaxonomyRequestedScope() { return taxonomyRequestedScope; }
    public void setTaxonomyRequestedScope(AnalysisScope value) { taxonomyRequestedScope = value; }

    /** Explicit source of server-retained node evidence for a new relations-only continuation. */
    private String relationSourceContinuationId;
    private Long relationSourceVersion;
    /** Server-derived node completeness, independent of temporary relation-attempt gaps. */
    private boolean relationSourcePartial;
    public boolean isRelationSourcePartial() { return relationSourcePartial; }
    public void setRelationSourcePartial(boolean value) { relationSourcePartial = value; }
    /** Server-captured provider/policy/catalogue authority; never accepted from a new client request. */
    private String continuationAuthority;
    public String getRelationSourceContinuationId() { return relationSourceContinuationId; }
    public void setRelationSourceContinuationId(String value) { relationSourceContinuationId = value; }
    public Long getRelationSourceVersion() { return relationSourceVersion; }
    public void setRelationSourceVersion(Long value) { relationSourceVersion = value; }
    public String getContinuationAuthority() { return continuationAuthority; }
    public void setContinuationAuthority(String value) { continuationAuthority = value; }

    private String businessText;
    private boolean includeArchitectureView;
    // Null means "use the live server-side runtime preference". Keeping this
    // nullable is essential: an explicit API value (including 0) must remain
    // distinguishable from an omitted field.
    private Integer maxArchitectureNodes;
    private String provider;
    private boolean resumable;
    private String continuationId;
    private Long continuationVersion;
    private String continuationAction;
    private String continuationQuestion;
    /** Explicit, revision-bound batch decision; empty retains the legacy single-question field. */
    private java.util.List<String> continuationQuestions = java.util.List.of();
    public java.util.List<String> getContinuationQuestions() { return continuationQuestions; }
    public void setContinuationQuestions(java.util.List<String> value) {
        continuationQuestions = value == null ? java.util.List.of() : java.util.List.copyOf(value);
    }
    public boolean isResumable() { return resumable; }
    public void setResumable(boolean value) { resumable = value; }
    public String getContinuationId() { return continuationId; }
    public void setContinuationId(String value) { continuationId = value; }
    public Long getContinuationVersion() { return continuationVersion; }
    public void setContinuationVersion(Long value) { continuationVersion = value; }
    public String getContinuationAction() { return continuationAction; }
    public void setContinuationAction(String value) { continuationAction = value; }
    public String getContinuationQuestion() { return continuationQuestion; }
    public void setContinuationQuestion(String value) { continuationQuestion = value; }

    public AnalysisRequest() {}

    public AnalysisRequest(String businessText) {
        this.businessText = businessText;
    }

    public String getBusinessText() { return businessText; }
    public void setBusinessText(String businessText) { this.businessText = businessText; }

    public boolean isIncludeArchitectureView() { return includeArchitectureView; }
    public void setIncludeArchitectureView(boolean includeArchitectureView) { this.includeArchitectureView = includeArchitectureView; }

    public Integer getMaxArchitectureNodes() { return maxArchitectureNodes; }
    public void setMaxArchitectureNodes(Integer maxArchitectureNodes) { this.maxArchitectureNodes = maxArchitectureNodes; }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
}
