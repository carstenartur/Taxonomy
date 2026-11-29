package com.taxonomy.analysis.service;

import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.SiblingAssessmentReview;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Inspect only the concrete candidates returned together in one accepted completion. */
public final class SiblingAssessmentReviews {
    private SiblingAssessmentReviews() { }

    private record Evidence(String parent, String language, String reason, List<RequirementNodeAssessment> claims) {}
    public record Candidate(String code, String parentCode, String descriptionEn, String descriptionDe) {}
    private record DefinedSibling(String code, String definition) {}

    public static List<SiblingAssessmentReview> fromCompletion(List<Candidate> candidates, Map<String, Double> scores,
            Map<String, String> reasons, Map<String, List<RequirementNodeAssessment>> assessments) {
        if (candidates.size() < 2 || assessments.isEmpty()) return List.of();
        var groups = new LinkedHashMap<Evidence, List<DefinedSibling>>();
        for (var node : candidates) {
            String code = node.code();
            String parent = node.parentCode();
            String reason = reasons.get(code);
            var claims = assessments.getOrDefault(code, List.of());
            if (parent == null || parent.isBlank() || scores.getOrDefault(code, 0d) <= 0 || reason == null
                    || reason.isBlank() || claims.stream().noneMatch(c -> c.evidenceStatus() == RequirementNodeAssessment.EvidenceStatus.SUPPORTED))
                continue;
            boolean english = node.descriptionEn() != null && !node.descriptionEn().isBlank();
            String definition = english ? node.descriptionEn() : node.descriptionDe();
            if (definition == null || definition.isBlank()) continue;
            var key = new Evidence(parent, english ? "en" : "de", reason, claims);
            groups.computeIfAbsent(key, unused -> new ArrayList<>()).add(
                    new DefinedSibling(code, definition.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT)));
        }
        var reviews = new ArrayList<SiblingAssessmentReview>();
        groups.forEach((key, siblings) -> {
            if (siblings.size() > 1 && siblings.stream().map(DefinedSibling::definition).distinct().count() == siblings.size())
                reviews.add(new SiblingAssessmentReview(key.parent(), siblings.stream().map(DefinedSibling::code).sorted().toList()));
        });
        return List.copyOf(reviews);
    }
}
