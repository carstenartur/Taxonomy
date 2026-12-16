package com.taxonomy.dto;

import java.util.List;

import static com.taxonomy.dto.RelationSearchModel.*;

/**
 * Display-only subset of the candidate review. Field paths mirror the completed report so that
 * the same presentation can replace a provisional assessment without changing its meaning.
 * No prompts, catalogue descriptions, planning data or unverified proposals are included.
 */
public record RelationReviewPreview(String policy, List<Source> sources, Findings result, boolean truncated) {
    public RelationReviewPreview {
        if (!CandidateCohort.isReviewPolicy(policy)) throw new IllegalArgumentException("Expected a candidate review");
        sources = List.copyOf(sources);
    }

    public record Endpoint(String id) { }
    public record Part(Endpoint source, String text, String quote, String condition) { }
    public record Source(Endpoint node, List<Part> contributions, String rationale, String question) {
        public Source { contributions = List.copyOf(contributions); }
    }

    public record Findings(List<Relationship> edges) {
        public Findings { edges = List.copyOf(edges); }
    }
    public record Relationship(Part contribution, Endpoint target, String type, Direction direction, Evidence evidence) { }
    public record Evidence(String targetId, Outcome outcome, String contribution, String quote,
                           Necessity necessity, String condition, String alternativeGroup, String rationale) { }
}
