package com.taxonomy.composition.report;

import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.SiblingAssessmentReview;

import java.util.List;
import java.util.Map;

/** Validates optional caller-supplied evidence before generating a live report. */
final class ReportAssessmentInput {
    static boolean valid(com.taxonomy.dto.RequirementEvidenceRegister register, String original) {
        if (register == null) return true;
        try {
            register.requireSource(original);
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private ReportAssessmentInput() {}

    static boolean hasClaims(Map<String, List<RequirementNodeAssessment>> assessments) {
        return assessments != null && assessments.values().stream().anyMatch(claims -> claims != null && !claims.isEmpty());
    }

    static List<SiblingAssessmentReview> activeReviews(List<SiblingAssessmentReview> reviews,
            Map<String, String> reasons, Map<String, List<RequirementNodeAssessment>> assessments) {
        if (reviews == null || reasons == null || assessments == null) return List.of();
        return reviews.stream().filter(java.util.Objects::nonNull)
                .filter(review -> review.stillApplies(reasons, assessments))
                .filter(review -> assessments.get(review.nodeCodes().getFirst()).stream()
                        .anyMatch(claim -> claim.evidenceStatus() == RequirementNodeAssessment.EvidenceStatus.SUPPORTED))
                .distinct().toList();
    }

    static boolean valid(Map<String, List<RequirementNodeAssessment>> assessments, String requirement) {
        if (assessments == null || assessments.isEmpty()) return true;
        if (requirement == null || requirement.isBlank() || assessments.size() > 25_000) return false;
        try {
            RequirementNodeAssessment.immutableMap(assessments).forEach((code, claims) -> {
                if (code.length() > 256 || !code.equals(code.strip()))
                    throw new IllegalArgumentException("Invalid node assessment identity");
                claims.forEach(claim -> claim.requireOriginalSource(requirement));
            });
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
