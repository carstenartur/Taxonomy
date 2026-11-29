package com.taxonomy.analysis.service;

import com.taxonomy.catalog.model.TaxonomyNode;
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
    private record Candidate(String code, String definition) {}

    public static List<SiblingAssessmentReview> fromCompletion(List<TaxonomyNode> candidates, Map<String, Double> scores,
            Map<String, String> reasons, Map<String, List<RequirementNodeAssessment>> assessments) {
        if (candidates.size() < 2 || assessments.isEmpty()) return List.of();
        var groups = new LinkedHashMap<Evidence, List<Candidate>>();
        for (var node : candidates) {
            String code = node.getCode();
            String parent = node.getParentCode();
            String reason = reasons.get(code);
            var claims = assessments.getOrDefault(code, List.of());
            if (parent == null || parent.isBlank() || scores.getOrDefault(code, 0d) <= 0 || reason == null
                    || reason.isBlank() || claims.stream().noneMatch(c -> c.evidenceStatus() == RequirementNodeAssessment.EvidenceStatus.SUPPORTED))
                continue;
            boolean english = node.getDescriptionEn() != null && !node.getDescriptionEn().isBlank();
            String definition = english ? node.getDescriptionEn() : node.getDescriptionDe();
            if (definition == null || definition.isBlank()) continue;
            var key = new Evidence(parent, english ? "en" : "de", reason, claims);
            groups.computeIfAbsent(key, unused -> new ArrayList<>()).add(
                    new Candidate(code, definition.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT)));
        }
        var reviews = new ArrayList<SiblingAssessmentReview>();
        groups.forEach((key, siblings) -> {
            if (siblings.size() > 1 && siblings.stream().map(Candidate::definition).distinct().count() == siblings.size())
                reviews.add(new SiblingAssessmentReview(key.parent(), siblings.stream().map(Candidate::code).sorted().toList()));
        });
        return List.copyOf(reviews);
    }
}
