package com.taxonomy.architecture.report;

import com.taxonomy.dto.AnalysisScoreDetail;
import com.taxonomy.dto.RequirementNodeAssessment;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport.*;
import com.taxonomy.reporting.api.document.DecisionTreeOverview;
import com.taxonomy.reporting.api.document.DecisionTreeOverview.*;
import com.taxonomy.dto.TaxonomyNodeDto;
import java.util.*;
import static com.taxonomy.reporting.api.document.DecisionTreeOverview.bookmark;

/** Derives navigation evidence from the captured taxonomy, before any renderer sees it. */
public final class DecisionTreeEvidenceBuilder {
    private DecisionTreeEvidenceBuilder() {}

    /** Include rejected roots and missing alternatives even when they do not create a positive chapter. */
    public static DecisionTreeOverview fromEvidence(List<TaxonomyNodeDto> tree, Map<String, Double> scores,
            List<DecisionChapter> chapters, Set<String> roots, boolean german) {
        return fromEvidence(tree, scores, chapters, roots, german, Map.of(), Map.of(), Map.of(), null);
    }

    public static DecisionTreeOverview fromEvidence(List<TaxonomyNodeDto> tree, Map<String, Double> scores,
            List<DecisionChapter> chapters, Set<String> roots, boolean german, Map<String, AnalysisScoreDetail> scoreDetails,
            Map<String, Finding> findings, Map<String, List<RequirementNodeAssessment>> assessments, ReviewCounts review) {
        var chapterByCode = new HashMap<String, DecisionChapter>();
        chapters.forEach(chapter -> chapterByCode.put(chapter.parentCode(), chapter));
        var values = new HashMap<>(findings);
        scoreDetails.forEach((code, detail) -> {
            if (unresolvedProduct(detail))
                values.put(code, new Finding(State.WEIGHT_UNKNOWN, detail.rawScore(), null, null, List.of(), List.of()));
        });
        assessments.forEach((code, claims) -> values.compute(code, (key, finding) ->
                (finding == null ? new Finding(State.ASSESSED) : finding).withAssessments(claims)));
        var included = new HashSet<String>();
        for (var root : tree) if (roots.contains(root.getCode())) includeEvidence(root, scores, values, included, true);
        var rows = new ArrayList<DecisionTreeRow>();
        for (var root : tree) if (roots.contains(root.getCode()))
            appendEvidence(root, 0, included, scores, chapterByCode, rows, german, scoreDetails, values, review != null);
        return new DecisionTreeOverview(rows, List.of(), review);
    }

    private static boolean includeEvidence(TaxonomyNodeDto node, Map<String, Double> scores,
            Map<String, Finding> findings, Set<String> included, boolean required) {
        boolean keep = required || scores.containsKey(node.getCode()) || findings.containsKey(node.getCode());
        for (var child : node.getChildren() == null ? List.<TaxonomyNodeDto>of() : node.getChildren())
            keep |= includeEvidence(child, scores, findings, included, scores.getOrDefault(node.getCode(), 0d) > 0);
        if (keep) included.add(node.getCode());
        return keep;
    }

    private static void appendEvidence(TaxonomyNodeDto node, int depth, Set<String> included,
            Map<String, Double> scores, Map<String, DecisionChapter> chapters, List<DecisionTreeRow> rows,
            boolean german, Map<String, AnalysisScoreDetail> details, Map<String, Finding> findings, boolean candidateReview) {
        if (!included.contains(node.getCode())) return;
        var children = node.getChildren() == null ? List.<TaxonomyNodeDto>of() : node.getChildren();
        var chapter = chapters.get(node.getCode());
        String title = german ? node.getNameDe() : node.getNameEn();
        if (title == null || title.isBlank()) title = node.getNameEn();
        if (title == null || title.isBlank()) title = node.getCode();
        Double score = scores.get(node.getCode());
        Finding finding = findings.get(node.getCode());
        if (candidateReview && finding == null) finding = new Finding(State.CONTEXT);
        var detail = details.get(node.getCode());
        if (unresolvedProduct(detail)) {
            finding = new Finding(State.WEIGHT_UNKNOWN, detail.rawScore(), null, null, List.of(), List.of());
            score = null;
        } else if (score != null && score > 0 && !children.isEmpty()
                && children.stream().noneMatch(child -> scores.getOrDefault(child.getCode(), 0d) > 0)) {
            boolean evaluated = children.stream().allMatch(child -> scores.containsKey(child.getCode())
                    && !unresolvedProduct(details.get(child.getCode())));
            finding = new Finding(evaluated ? State.STOPPED : State.CHILDREN_OPEN);
        }
        var recorded = findings.get(node.getCode());
        if (finding != null && recorded != null && finding != recorded && !recorded.assessments().isEmpty())
            finding = finding.withAssessments(recorded.assessments());
        Disposition disposition = disposition(score, children.isEmpty());
        if (candidateReview) disposition = finding.state() == State.CONTEXT ? Disposition.NAVIGATION : Disposition.CANDIDATE_REVIEW;
        if (finding != null && finding.state() == State.STOPPED) disposition = Disposition.SELECTED_PARENT;
        if (finding != null && finding.state() == State.CHILDREN_OPEN) disposition = Disposition.CHILDREN_OPEN;
        rows.add(new DecisionTreeRow(depth, node.getCode(), title, score, disposition,
                chapter == null ? null : chapter.number(), chapter == null ? null : bookmark(chapter), null, finding));
        for (var child : children) appendEvidence(child, depth + 1, included, scores, chapters, rows, german,
                details, findings, candidateReview);
    }

    private static boolean unresolvedProduct(AnalysisScoreDetail detail) {
        return detail != null && detail.isProductSuitability() && detail.parentScore() == null;
    }

    private static Disposition disposition(Double score, boolean leaf) {
        return score == null ? Disposition.NOT_EVALUATED : score == 0 ? Disposition.REJECTED
                : leaf ? Disposition.LEAF_CANDIDATE : Disposition.CONTINUED;
    }
}
