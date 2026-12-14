package com.taxonomy.dto;

import com.taxonomy.model.SeedType;

public class RequirementRelationshipView {

    private FragmentProposal fragmentProposal;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public FragmentProposal getFragmentProposal() { return fragmentProposal; }
    public void setFragmentProposal(FragmentProposal proposal) { fragmentProposal = proposal; }

    /** Scoped evidence remains a proposal, not a confirmed global catalogue relation. */
    private java.util.List<RelationSearchModel.Edge> requirementEvidence = java.util.List.of();
    public java.util.List<RelationSearchModel.Edge> getRequirementEvidence() { return requirementEvidence; }
    public void setRequirementEvidence(java.util.List<RelationSearchModel.Edge> evidence) { this.requirementEvidence = java.util.List.copyOf(evidence); }

    /** Summary retained in the queryable view fields alongside the original structured evidence. */
    public static String projectedEvidenceSummary(RelationSearchModel.Edge edge, boolean additionalScopes) {
        var contribution = edge.contribution();
        var decision = edge.evidence();
        boolean outgoing = edge.direction() == RelationSearchModel.Direction.OUTGOING;
        String sourceContribution = outgoing ? contribution.text() : decision.contribution();
        String targetContribution = outgoing ? decision.contribution() : contribution.text();
        String sourceQuote = outgoing ? contribution.quote() : decision.quote();
        String targetQuote = outgoing ? decision.quote() : contribution.quote();
        String sourceCondition = outgoing ? contribution.condition() : decision.condition();
        String targetCondition = outgoing ? decision.condition() : contribution.condition();
        var catalogue = new StringBuilder();
        for (var origin : decision.preparedEvidence()) {
            catalogue.append(" | Catalogue hypothesis ").append(origin.hypothesis().id())
                    .append(" (preparation ").append(origin.hypothesis().preparationId()).append(")");
            for (var condition : origin.applicability()) {
                catalogue.append(" | ").append(origin.hypothesis().conditions().get(condition.conditionIndex()))
                        .append(" [").append(condition.disposition()).append("]: ").append(condition.requirementQuote())
                        .append(" (").append(condition.rationale()).append(")");
            }
        }
        String text = "Proposed, separately checked against requirement: " + decision.rationale() + catalogue
                + " | Source contribution: " + sourceContribution + " | Target contribution: " + targetContribution
                + " | Evidence: " + sourceQuote + " / " + targetQuote
                + " | Conditions: " + sourceCondition + " / " + targetCondition;
        if (additionalScopes) text += " | Additional requirement scopes and choices retained in structured evidence.";
        if (text.length() <= 1800) return text;
        int end = 1760;
        if (Character.isHighSurrogate(text.charAt(end - 1)) && Character.isLowSurrogate(text.charAt(end))) end--;
        return text.substring(0, end) + " [full evidence in analysis report]";
    }


    /** Relation is included for scoring traceability (typically root-level propagation). */
    public static final String CATEGORY_TRACE = "trace";

    /** Relation represents a concrete cross-category architecture impact (typically leaf-to-leaf). */
    public static final String CATEGORY_IMPACT = "impact";

    /** Relation originates from the seed CSV and provides structural context (root-to-root). */
    public static final String CATEGORY_SEED = "seed";

    private Long relationId;
    private String sourceCode;
    private String targetCode;
    private String relationType;
    private double propagatedRelevance;
    private int hopDistance;
    private String includedBecause;
    private String relationCategory = CATEGORY_TRACE;

    // ── Phase 1.4 fields ────────────────────────────────────────────────────

    /** Structured origin classification for this relation. */
    private RelationOrigin origin;

    /** Confidence score (0.0–1.0) for this relation. */
    private Double confidence;

    /** Human-readable reason why this relation was derived. */
    private String derivationReason;

    /** Seed type if this relation originates from the seed CSV; {@code null} otherwise. */
    private SeedType seedType;

    /**
     * Short human-readable sentence explaining why this relation is present.
     * Combines origin, endpoints, and derivation context.
     */
    private String presenceReason;

    public RequirementRelationshipView() {}

    public Long getRelationId() { return relationId; }
    public void setRelationId(Long relationId) { this.relationId = relationId; }

    public String getSourceCode() { return sourceCode; }
    public void setSourceCode(String sourceCode) { this.sourceCode = sourceCode; }

    public String getTargetCode() { return targetCode; }
    public void setTargetCode(String targetCode) { this.targetCode = targetCode; }

    public String getRelationType() { return relationType; }
    public void setRelationType(String relationType) { this.relationType = relationType; }

    public double getPropagatedRelevance() { return propagatedRelevance; }
    public void setPropagatedRelevance(double propagatedRelevance) { this.propagatedRelevance = propagatedRelevance; }

    public int getHopDistance() { return hopDistance; }
    public void setHopDistance(int hopDistance) { this.hopDistance = hopDistance; }

    public String getIncludedBecause() { return includedBecause; }
    public void setIncludedBecause(String includedBecause) { this.includedBecause = includedBecause; }

    /**
     * Returns the coarse display category.  When a structured
     * {@link #getOrigin() origin} is set, the category is derived from
     * it — the stored string is only used as a fallback for views
     * that were built before origin tracking was introduced.
     */
    public String getRelationCategory() {
        return origin != null ? origin.category() : relationCategory;
    }

    /**
     * @deprecated Use {@link #setOrigin(RelationOrigin)} instead.
     *             Setting the category directly may drift from the
     *             structured origin.
     */
    @Deprecated
    public void setRelationCategory(String relationCategory) { this.relationCategory = relationCategory; }

    // ── Phase 1.4 accessors ─────────────────────────────────────────────────

    public RelationOrigin getOrigin() { return origin; }
    /**
     * Sets the structured origin.  {@link #getRelationCategory()} will
     * automatically derive the coarse category from this value, so
     * callers do not need to set the category separately.
     */
    public void setOrigin(RelationOrigin origin) {
        this.origin = origin;
    }

    /** Legacy arithmetic accessor; zero here does not assert that a confidence was recorded. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public double getConfidence() { return confidence == null ? 0d : confidence; }
    @com.fasterxml.jackson.annotation.JsonIgnore
    public void setConfidence(double confidence) { this.confidence = confidence; }

    /** Optional evidence uses the existing confidence wire name, retaining absence and explicit zero. */
    @com.fasterxml.jackson.annotation.JsonProperty("confidence")
    public Double getRecordedConfidence() { return confidence; }
    @com.fasterxml.jackson.annotation.JsonProperty("confidence")
    public void setRecordedConfidence(Double confidence) { this.confidence = confidence; }

    public String getDerivationReason() { return derivationReason; }
    public void setDerivationReason(String derivationReason) { this.derivationReason = derivationReason; }

    public SeedType getSeedType() { return seedType; }
    public void setSeedType(SeedType seedType) { this.seedType = seedType; }

    public String getPresenceReason() { return presenceReason; }
    public void setPresenceReason(String presenceReason) { this.presenceReason = presenceReason; }
}
