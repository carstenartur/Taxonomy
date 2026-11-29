package com.taxonomy.dto;

import java.util.List;
import java.util.Objects;
import java.util.Map;

/** A single accepted model response did not distinguish these differently defined siblings. */
public record SiblingAssessmentReview(String parentCode, List<String> nodeCodes) {
    public SiblingAssessmentReview {
        Objects.requireNonNull(parentCode);
        nodeCodes = List.copyOf(nodeCodes);
        if (parentCode.isBlank() || nodeCodes.size() < 2 || nodeCodes.stream().anyMatch(String::isBlank)
                || nodeCodes.stream().distinct().count() != nodeCodes.size())
            throw new IllegalArgumentException("A sibling review requires a parent and distinct siblings");
    }

    /** Independently changed reasons or assessments must never be suppressed by an older finding. */
    public boolean stillApplies(Map<String, String> reasons, Map<String, List<RequirementNodeAssessment>> assessments) {
        if (reasons == null) return false;
        String first = nodeCodes.getFirst();
        var claims = assessments.get(first);
        String reason = reasons.get(first);
        return reason != null && !reason.isBlank() && claims != null && !claims.isEmpty()
                && nodeCodes.stream().allMatch(code -> reason.equals(reasons.get(code)) && claims.equals(assessments.get(code)));
    }

    public String message(boolean german) {
        String ids = String.join(", ", nodeCodes);
        return german
                ? ids + " sind fachlich nicht voneinander abgegrenzt. Das Modell hat trotz unterschiedlicher Katalogdefinitionen dieselbe Begründung und dieselben Einzelbelege angegeben. Prüfen Sie für jedes Element die Definition und seinen Beitrag anhand der Anforderung."
                : ids + " are not distinguished by the assessment. Their catalogue definitions differ, but the model supplied identical reasons and passage evidence. Review each definition and its contribution against the requirement.";
    }
}
