package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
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
                           Necessity necessity, String condition, String alternativeGroup, String rationale,
                           @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Guard> preparedEvidence) {
        public Evidence {
            preparedEvidence = preparedEvidence == null ? List.of() : List.copyOf(preparedEvidence);
        }
    }

    /** Preserve condition indices and their language variants without copying the entire preparation. */
    public record Guard(Origin hypothesis, List<ConditionAssessment> applicability) {
        public Guard { applicability = List.copyOf(applicability); }
        public static Guard from(PreparedEvidence evidence) {
            var h = evidence.hypothesis();
            return new Guard(new Origin(h.id(), h.preparationId(), h.conditions(), h.rationale(), h.english()),
                    evidence.applicability());
        }
    }
    public record Origin(String id, String preparationId, List<String> conditions, String rationale,
                         @JsonInclude(JsonInclude.Include.NON_NULL) PreparedRelationGraph.English english) {
        public Origin { conditions = List.copyOf(conditions); }
    }
}
