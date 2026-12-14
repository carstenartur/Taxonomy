package com.taxonomy.diagram;

import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RelationSearchModel;
import com.taxonomy.model.SeedType;
import java.util.List;

/** Recorded relationship provenance. No field asserts human approval. Null means unrecorded. */
public record DiagramRelationMetadata(Long relationId, RelationOrigin origin, Double confidence,
        String includedBecause, String derivationReason, String presenceReason,
        SeedType seedType, List<RelationSearchModel.Edge> requirementEvidence,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        Boolean relevanceUnrecorded) {
    public DiagramRelationMetadata(Long relationId, RelationOrigin origin, Double confidence, String includedBecause,
            String derivationReason, String presenceReason, SeedType seedType, List<RelationSearchModel.Edge> requirementEvidence) {
        this(relationId, origin, confidence, includedBecause, derivationReason, presenceReason, seedType, requirementEvidence, false);
    }
    public DiagramRelationMetadata {
        relevanceUnrecorded = Boolean.TRUE.equals(relevanceUnrecorded) ? Boolean.TRUE : null;
        requirementEvidence = requirementEvidence == null ? List.of() : List.copyOf(requirementEvidence);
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
