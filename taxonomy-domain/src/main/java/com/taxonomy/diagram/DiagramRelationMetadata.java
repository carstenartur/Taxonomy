package com.taxonomy.diagram;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.dto.FragmentProposal;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RelationSearchModel;
import com.taxonomy.model.SeedType;
import java.util.List;

/** Recorded relationship provenance. No field asserts human approval. Null means unrecorded. */
public record DiagramRelationMetadata(Long relationId, RelationOrigin origin, Double confidence,
        String includedBecause, String derivationReason, String presenceReason,
        SeedType seedType, List<RelationSearchModel.Edge> requirementEvidence,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean relevanceUnrecorded,
        @JsonInclude(JsonInclude.Include.NON_NULL) FragmentProposal fragmentProposal) {
    public DiagramRelationMetadata(Long relationId, RelationOrigin origin, Double confidence, String includedBecause,
            String derivationReason, String presenceReason, SeedType seedType, List<RelationSearchModel.Edge> requirementEvidence,
            Boolean relevanceUnrecorded) {
        this(relationId, origin, confidence, includedBecause, derivationReason, presenceReason, seedType,
                requirementEvidence, relevanceUnrecorded, null);
    }

    public DiagramRelationMetadata(Long relationId, RelationOrigin origin, Double confidence, String includedBecause,
            String derivationReason, String presenceReason, SeedType seedType, List<RelationSearchModel.Edge> requirementEvidence) {
        this(relationId, origin, confidence, includedBecause, derivationReason, presenceReason, seedType, requirementEvidence, false);
    }
    public DiagramRelationMetadata {
        relevanceUnrecorded = Boolean.TRUE.equals(relevanceUnrecorded) ? Boolean.TRUE : null;
        requirementEvidence = requirementEvidence == null ? List.of() : List.copyOf(requirementEvidence);
        if (fragmentProposal != null && (fragmentProposal.hypothesis() == null
                || origin != RelationOrigin.FRAGMENT_PROPOSAL || relationId != null || confidence != null
                || seedType != null || !requirementEvidence.isEmpty() || relevanceUnrecorded == null)) {
            throw new IllegalArgumentException("A fragment dependency requires an unscored proposal with its hypothesis");
        }
    }
    public static DiagramRelationMetadata unscored() {
        return new DiagramRelationMetadata(null, null, null, null, null, null, null, List.of(), true);
    }

    public boolean relevanceRecorded() { return relevanceUnrecorded == null; }

    public boolean proposed() {
        return origin == RelationOrigin.FRAGMENT_PROPOSAL || aiProposed();
    }

    /** Local fragment matches also require review, but do not imply an AI assessment. */
    public boolean aiProposed() {
        return origin == RelationOrigin.LLM_SUPPORTED || origin == RelationOrigin.SUGGESTED_CANDIDATE
                || !requirementEvidence.isEmpty()
                || "provisional (AI-suggested, not yet confirmed)".equals(includedBecause);
    }
}
