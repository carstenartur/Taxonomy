package com.taxonomy.reporting.api.document;

import com.taxonomy.dto.SiblingAssessmentReview;

import java.util.ArrayList;
import java.util.List;

/** Reader-facing excerpt of the recorded groups, shared by mail and report evidence sections. */
public final class SiblingAssessmentReviewSummary {
    private static final int MAX_GROUPS = 3;
    private static final int MAX_CODES = 8;

    private SiblingAssessmentReviewSummary() {}

    public static List<String> lines(List<SiblingAssessmentReview> reviews, boolean german) {
        if (reviews == null || reviews.isEmpty()) return List.of();

        var lines = new ArrayList<String>();
        lines.add(german
                ? "Fachliche Abgrenzung offen. Innerhalb jeder aufgeführten Gruppe hat das Modell trotz unterschiedlicher "
                        + "Katalogdefinitionen dieselbe Begründung und dieselben Einzelbelege angegeben. Auch der Status „Belegt“ "
                        + "unterscheidet diese Kandidaten nicht. Vergleichen Sie für jedes Element die Katalogdefinition mit der "
                        + "Originalpassage und prüfen Sie seinen konkreten Beitrag."
                : "The candidates still need to be distinguished. Within each listed group, the model recorded identical reasons "
                        + "and passage evidence for elements with different catalogue definitions. Even a “Supported” claim does "
                        + "not distinguish these candidates. Compare each element’s catalogue definition with the original passage "
                        + "and verify its specific contribution.");
        for (var group : reviews.stream().limit(MAX_GROUPS).toList()) {
            var codes = group.nodeCodes();
            int shown = Math.min(MAX_CODES, codes.size());
            String members = String.join(", ", codes.subList(0, shown));
            if (shown < codes.size()) {
                int remaining = codes.size() - shown;
                members += german ? " (weitere Elemente: " + remaining + ")" : " (additional elements: " + remaining + ")";
            }
            lines.add((german ? "Unter " : "Under ") + group.parentCode() + " · " + members);
        }
        if (reviews.size() > MAX_GROUPS) {
            int remaining = reviews.size() - MAX_GROUPS;
            lines.add(german ? "Weitere Gruppen mit Prüfbedarf: " + remaining
                    : "Additional groups requiring review: " + remaining);
        }
        return List.copyOf(lines);
    }
}
