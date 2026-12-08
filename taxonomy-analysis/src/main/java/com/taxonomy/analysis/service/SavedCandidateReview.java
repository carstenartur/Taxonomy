package com.taxonomy.analysis.service;

import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.RelationSearchModel.Contribution;
import com.taxonomy.dto.RelationSearchModel.Edge;
import com.taxonomy.dto.RelationSearchModel.Outcome;
import com.taxonomy.dto.RelationSearchModel.SourceAssessment;
import com.taxonomy.dto.RelationSearchProgress.Current;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dto.SavedAnalysis;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.model.RelationType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/** Checks portable display evidence on export and import; the file supplies no execution authority. */
final class SavedCandidateReview {
    private final BiConsumer<String, Set<String>> validateMembership;
    private final SavedAnalysis saved;
    private final String original;
    private final RelationSearchReport report;
    private final Set<String> roots;
    private final Set<String> selected;
    private final Map<String, Set<String>> validatedMemberships = new HashMap<>();
    private final Set<String> reviewed = new HashSet<>();
    private final Set<Contribution> contributions = new HashSet<>();

    SavedCandidateReview(Set<String> roots, BiConsumer<String, Set<String>> validateMembership, SavedAnalysis saved) {
        this.validateMembership = validateMembership;
        this.saved = saved;
        original = saved.getRequirement();
        report = saved.getRelationSearchReport();
        this.roots = roots;
        selected = saved.getAnalysisScope() == null ? Set.of() : saved.getAnalysisScope().taxonomyRoots();
    }

    void validate() {
        int limit = saved.getCandidateCohortSize() == null ? CandidateCohort.MAX_CANDIDATES : saved.getCandidateCohortSize();
        if (report.schemaVersion() < 1 || report.schemaVersion() > 2 || !CandidateCohort.isReviewPolicy(report.policy())
                || !StableIdentityHash.sha256(original).equals(report.originalSha256()) || report.sources().size() > limit)
            throw new IllegalArgumentException("Candidate report does not match the original requirement and cohort");
        for (var source : report.sources()) validateSource(source);
        for (var edge : report.result().edges()) validateEdge(edge);
        for (var item : report.result().unfinished()) {
            code(item.sourceId(), null);
            if (item.targetRoot() != null) root(item.targetRoot());
            item.targets().forEach(target -> code(target, item.targetRoot()));
        }
        for (var item : report.result().trace()) {
            code(item.sourceId(), null);
            code(item.targetId(), null);
        }
        for (var task : report.tasks()) {
            code(task.sourceId(), null);
            root(task.targetRoot());
        }
        if (report.progress() != null) {
            report.progress().taxonomies().forEach(row -> root(row.root()));
            report.progress().sourceTaxonomies().forEach(row -> root(row.root()));
            if (report.progress().current() != null) validateCurrent(report.progress().current());
        }
    }

    private void validateSource(SourceAssessment source) {
        if (source.node() == null || !reviewed.add(source.node().id()))
            throw new IllegalArgumentException("Missing or duplicate candidate source");
        code(source.node().id(), source.node().root());
        for (var part : source.contributions()) {
            if (!source.node().equals(part.source()) || !original.contains(part.quote()))
                throw new IllegalArgumentException("Candidate contribution does not match reviewed source or original quote");
            if (part.handoff() != null) {
                if (!part.handoff().groundedIn(original))
                    throw new IllegalArgumentException("Handoff does not match original requirement");
                if (!part.handoff().peerId().isEmpty()) code(part.handoff().peerId(), null);
            }
            contributions.add(part);
        }
        for (var handoff : source.externalHandoffs()) {
            if (!handoff.groundedIn(original)) throw new IllegalArgumentException("Unbound external handoff");
            code(handoff.predecessor().source().id(), handoff.predecessor().source().root());
            code(handoff.predecessor().handoff().peerId(), null);
        }
        if (source.operationalDesign() != null) {
            var design = source.operationalDesign();
            design.context().requireSource(original);
            design.participants().forEach(participant -> code(participant.id(), participant.root()));
        }
    }

    private void validateEdge(Edge edge) {
        var decision = edge.evidence();
        if (edge.target() == null || edge.direction() == null || edge.type() == null
                || !contributions.contains(edge.contribution()) || decision == null || decision.outcome() != Outcome.VERIFIED
                || !edge.target().id().equals(decision.targetId()) || decision.quote() == null || decision.quote().isBlank()
                || !original.contains(decision.quote()) || !decision.preparedConditionsSupportedBy(original))
            throw new IllegalArgumentException("Relationship does not match the original requirement or reviewed contribution");
        RelationType.valueOf(edge.type());
        code(edge.target().id(), edge.target().root());
    }

    private void validateCurrent(Current current) {
        if (current.targetRoot() == null || current.targetRoot().isEmpty()) {
            // A source batch has a joined display label and individual identities in candidates.
            if (!String.join(", ", current.candidates()).equals(current.sourceId()))
                throw new IllegalArgumentException("Invalid current source batch");
            current.candidates().forEach(candidate -> code(candidate, null));
        } else {
            code(current.sourceId(), null);
            root(current.targetRoot());
            current.candidates().forEach(candidate -> code(candidate, current.targetRoot()));
        }
    }

    private void root(String root) {
        if (root == null || !roots.contains(root) || !selected.isEmpty() && !selected.contains(root))
            throw new IllegalArgumentException("Unknown or unselected candidate taxonomy: " + root);
    }

    private void code(String code, String declaredRoot) {
        if (code == null || code.isBlank() || code.length() > 256) throw new IllegalArgumentException("Invalid candidate identity");
        if (declaredRoot != null) root(declaredRoot);
        Set<String> allowed = declaredRoot == null ? (selected.isEmpty() ? roots : selected) : Set.of(declaredRoot);
        Set<String> previous = validatedMemberships.get(code);
        // A previous narrower membership check proves a broader one, but not the reverse.
        if (previous == null || !allowed.containsAll(previous)) {
            validateMembership.accept(code, allowed);
            validatedMemberships.put(code, allowed);
        }
    }
}
