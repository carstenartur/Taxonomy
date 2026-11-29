package com.taxonomy.dto;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Decides which scores may directly anchor an architecture using the retained passage evidence. */
public final class DirectArchitectureAnchors {
    private DirectArchitectureAnchors() { }

    /** Retains the supplied score values and iteration order for every eligible node. */
    public static Map<String, Double> filterScores(Map<String, Double> scores,
            Map<String, List<RequirementNodeAssessment>> assessments, List<SiblingAssessmentReview> activeReviews) {
        var excluded = excludedCodes(assessments, activeReviews);
        if (excluded.isEmpty()) return scores;
        var admitted = new LinkedHashMap<>(scores);
        admitted.keySet().removeAll(excluded);
        return admitted;
    }

    /** A score alone remains eligible when a legacy result carries no passage assessments for its node. */
    public static Set<String> excludedCodes(Map<String, List<RequirementNodeAssessment>> assessments,
            List<SiblingAssessmentReview> activeReviews) {
        var excluded = new HashSet<String>();
        assessments.forEach((code, claims) -> {
            if (claims.stream().noneMatch(DirectArchitectureAnchors::supportsDirectAnchor)) excluded.add(code);
        });
        for (var review : activeReviews) excluded.addAll(review.nodeCodes());
        return excluded;
    }

    private static boolean supportsDirectAnchor(RequirementNodeAssessment claim) {
        return claim.evidenceStatus() == RequirementNodeAssessment.EvidenceStatus.SUPPORTED
                && claim.scope() != RequirementNodeAssessment.Scope.EXCLUDED
                && claim.necessity() == RequirementNodeAssessment.Necessity.REQUIRED
                && claim.condition().isBlank();
    }
}
