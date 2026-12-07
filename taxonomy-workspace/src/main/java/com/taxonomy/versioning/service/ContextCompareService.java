package com.taxonomy.versioning.service;

import com.taxonomy.dsl.ast.BlockAst;
import com.taxonomy.dsl.command.ArchitectureCommand.RelationKey;
import com.taxonomy.dsl.command.ArchitectureDslCommands.CommandProblem;
import com.taxonomy.dsl.command.ArchitectureSemanticPatch;
import com.taxonomy.dsl.diff.ModelDiff;
import com.taxonomy.dsl.model.ArchitectureElement;
import com.taxonomy.dsl.model.ArchitectureRelation;
import com.taxonomy.dsl.requirements.RequirementRealization;
import com.taxonomy.workspace.storage.DslGitRepository;
import com.taxonomy.workspace.storage.DslGitRepositoryFactory;
import com.taxonomy.dto.ContextComparison;
import com.taxonomy.dto.ContextComparison.DiffSummary;
import com.taxonomy.dto.ContextComparison.RelationIdentity;
import com.taxonomy.dto.ContextComparison.ReviewedRequirementVersion;
import com.taxonomy.dto.ContextComparison.SemanticFinding;
import com.taxonomy.dto.ContextRef;
import com.taxonomy.dto.SemanticChange;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Compares two architecture contexts and produces a semantic diff.
 *
 * <p>Builds on the existing {@link DslGitRepository#diffBetween(String, String)}
 * infrastructure and enriches the result with human-readable change descriptions.
 */
@Service
public class ContextCompareService {

    private static final Logger log = LoggerFactory.getLogger(ContextCompareService.class);
    private static final String REQUIREMENT_PREFIX = "requirement:";
    private static final String RELATION_PREFIX = "relation:";

    private final DslGitRepositoryFactory repositoryFactory;

    public ContextCompareService(DslGitRepositoryFactory repositoryFactory) {
        this.repositoryFactory = repositoryFactory;
    }

    /**
     * Resolve the Git repository for the given workspace context.
     *
     * @param ctx the workspace context (use {@link WorkspaceContext#SHARED}
     *            for the system repository)
     * @return the resolved DslGitRepository
     */
    private DslGitRepository resolveRepository(WorkspaceContext ctx) {
        return repositoryFactory.resolveRepository(ctx);
    }

    /**
     * Compare two contexts identified by their commit IDs.
     *
     * <p>Uses the system repository (SHARED context). Use
     * {@link #compareContexts(ContextRef, ContextRef, WorkspaceContext)} for workspace-aware resolution.
     *
     * @param left  the left (source/older) context
     * @param right the right (target/newer) context
     * @return the comparison result
     * @throws IOException if Git operations fail
     */
    public ContextComparison compareContexts(ContextRef left, ContextRef right) throws IOException {
        return compareContexts(left, right, WorkspaceContext.SHARED);
    }

    /**
     * Compare two contexts identified by their commit IDs.
     *
     * @param left  the left (source/older) context
     * @param right the right (target/newer) context
     * @param ctx   the workspace context for repository resolution
     * @return the comparison result
     * @throws IOException if Git operations fail
     */
    public ContextComparison compareContexts(ContextRef left, ContextRef right,
                                             WorkspaceContext ctx) throws IOException {
        DslGitRepository repo = resolveRepository(ctx);
        String leftCommit = resolveCommit(repo, left);
        String rightCommit = left.commitId() == null && right.commitId() == null && left.branch().equals(right.branch())
                ? leftCommit : resolveCommit(repo, right);
        ContextRef source = atCommit(left, leftCommit);
        ContextRef target = atCommit(right, rightCommit);

        if (leftCommit == null || rightCommit == null) {
            return new ContextComparison(source, target,
                    new DiffSummary(0, 0, 0, 0, 0, 0),
                    List.of(), null);
        }
        return comparePinned(repo, source, target);
    }

    /**
     * Compare two branches at their HEAD commits.
     *
     * <p>Uses the system repository (SHARED context). Use
     * {@link #compareBranches(ContextRef, ContextRef, WorkspaceContext)} for workspace-aware resolution.
     *
     * @param left  the left context
     * @param right the right context
     * @return the comparison result
     * @throws IOException if Git operations fail
     */
    public ContextComparison compareBranches(ContextRef left, ContextRef right) throws IOException {
        return compareBranches(left, right, WorkspaceContext.SHARED);
    }

    /**
     * Compare two branches at their HEAD commits.
     *
     * @param left  the left context
     * @param right the right context
     * @param ctx   the workspace context for repository resolution
     * @return the comparison result
     * @throws IOException if Git operations fail
     */
    public ContextComparison compareBranches(ContextRef left, ContextRef right,
                                             WorkspaceContext ctx) throws IOException {
        DslGitRepository repo = resolveRepository(ctx);
        String leftCommit = repo.getHeadCommit(left.branch());
        String rightCommit = left.branch().equals(right.branch()) ? leftCommit : repo.getHeadCommit(right.branch());
        return comparePinned(repo, atCommit(left, leftCommit), atCommit(right, rightCommit));
    }

    private ContextComparison comparePinned(DslGitRepository repo, ContextRef left, ContextRef right) throws IOException {
        String leftCommit = left.commitId();
        String rightCommit = right.commitId();
        ModelDiff diff = repo.diffBetween(leftCommit, rightCommit);
        DiffSummary summary = buildDiffSummary(diff);
        List<SemanticChange> changes = buildSemanticChanges(diff);
        List<SemanticFinding> findings = reviewedReversals(repo, leftCommit, rightCommit, diff);

        String rawDiff = null;
        try {
            if (leftCommit != null && rightCommit != null) {
                rawDiff = repo.textDiff(leftCommit, rightCommit);
            }
        } catch (IOException e) {
            log.debug("Could not generate raw text diff: {}", e.getMessage());
        }

        return new ContextComparison(left, right, summary, changes, rawDiff, findings);
    }

    // ── Internal helpers ────────────────────────────────────────────

    private record Reversal(RelationIdentity before, RelationIdentity after,
                            List<ReviewedRequirementVersion> requirements) {}

    private List<SemanticFinding> reviewedReversals(DslGitRepository repo, String sourceCommit, String targetCommit,
                                                    ModelDiff diff) throws IOException {
        if (diff.addedRelations().isEmpty() || diff.removedRelations().isEmpty()) return List.of();
        var added = new HashSet<RelationKey>();
        for (ArchitectureRelation relation : diff.addedRelations()) added.add(relationKey(relation));
        var reversals = new TreeMap<String, Reversal>();
        for (ArchitectureRelation relation : diff.removedRelations()) {
            var before = relationKey(relation);
            var after = new RelationKey(before.targetId(), before.relationType(), before.sourceId());
            if (added.contains(after)) {
                var previous = identity(before);
                reversals.putIfAbsent(previous.id(), new Reversal(previous, identity(after), new ArrayList<>()));
            }
        }
        if (reversals.isEmpty()) return List.of();

        Map<String, BlockAst> source;
        try {
            source = ArchitectureSemanticPatch.index(repo.getDslAtCommit(sourceCommit));
        } catch (CommandProblem invalid) {
            // Legacy sources may still be comparable while their canonical review dependencies are ambiguous.
            return List.of();
        }
        for (String id : source.keySet()) {
            if (!id.startsWith(REQUIREMENT_PREFIX)) continue;
            String requirementId = id.substring(REQUIREMENT_PREFIX.length());
            var assessment = RequirementRealization.evaluate(source, requirementId);
            var review = assessment.reviewed();
            if (review == null || assessment.state() == RequirementRealization.State.REVIEW_REQUIRED) continue;
            var version = new ReviewedRequirementVersion(requirementId, review.requirementVersion(), review.contentHash());
            for (var dependency : review.dependencies()) {
                var reversal = reversals.get(dependency.id());
                if (reversal != null) reversal.requirements().add(version);
            }
        }
        return reversals.values().stream().filter(reversal -> !reversal.requirements().isEmpty())
                .map(reversal -> new SemanticFinding("REVIEWED_RELATION_REVERSED", sourceCommit, targetCommit,
                        reversal.before(), reversal.after(), reversal.requirements().stream()
                                .sorted(Comparator.comparing(ReviewedRequirementVersion::requirementId)).toList()))
                .toList();
    }

    private static RelationKey relationKey(ArchitectureRelation relation) {
        return new RelationKey(relation.getSourceId(), relation.getRelationType(), relation.getTargetId());
    }

    private static RelationIdentity identity(RelationKey key) {
        return new RelationIdentity(RELATION_PREFIX + key.id(), key.sourceId(), key.relationType(), key.targetId());
    }

    private static ContextRef atCommit(ContextRef context, String commit) {
        return new ContextRef(context.contextId(), context.branch(), commit, context.timestamp(), context.mode(),
                context.originContextId(), context.originBranch(), context.originCommitId(), context.openedFromSearch(),
                context.matchedElementId(), context.dirty());
    }

    DiffSummary buildDiffSummary(ModelDiff diff) {
        return new DiffSummary(
                diff.addedElements().size(),
                diff.changedElements().size(),
                diff.removedElements().size(),
                diff.addedRelations().size(),
                diff.changedRelations().size(),
                diff.removedRelations().size()
        );
    }

    List<SemanticChange> buildSemanticChanges(ModelDiff diff) {
        List<SemanticChange> changes = new ArrayList<>();

        for (ArchitectureElement el : diff.addedElements()) {
            changes.add(new SemanticChange(
                    "ADD", "ELEMENT", el.getId(),
                    "Element " + el.getId() + " added (" + el.getType() + ")",
                    null, el.getTitle()));
        }

        for (ArchitectureElement el : diff.removedElements()) {
            changes.add(new SemanticChange(
                    "REMOVE", "ELEMENT", el.getId(),
                    "Element " + el.getId() + " removed (" + el.getType() + ")",
                    el.getTitle(), null));
        }

        for (ModelDiff.ElementChange change : diff.changedElements()) {
            changes.add(new SemanticChange(
                    "MODIFY", "ELEMENT", change.after().getId(),
                    "Element " + change.after().getId() + " modified",
                    change.before().getTitle(),
                    change.after().getTitle()));
        }

        for (ArchitectureRelation rel : diff.addedRelations()) {
            String key = rel.getSourceId() + " " + rel.getRelationType() + " " + rel.getTargetId();
            changes.add(new SemanticChange(
                    "ADD", "RELATION", key,
                    "Relation added: " + key,
                    null, key));
        }

        for (ArchitectureRelation rel : diff.removedRelations()) {
            String key = rel.getSourceId() + " " + rel.getRelationType() + " " + rel.getTargetId();
            changes.add(new SemanticChange(
                    "REMOVE", "RELATION", key,
                    "Relation removed: " + key,
                    key, null));
        }

        for (ModelDiff.RelationChange change : diff.changedRelations()) {
            String key = change.after().getSourceId() + " "
                    + change.after().getRelationType() + " " + change.after().getTargetId();
            changes.add(new SemanticChange(
                    "MODIFY", "RELATION", key,
                    "Relation modified: " + key,
                    change.before().getStatus(),
                    change.after().getStatus()));
        }

        return changes;
    }

    private String resolveCommit(DslGitRepository repo, ContextRef ctx) {
        if (ctx.commitId() != null) {
            return ctx.commitId();
        }
        try {
            return repo.getHeadCommit(ctx.branch());
        } catch (IOException e) {
            log.warn("Could not resolve HEAD for branch '{}': {}", ctx.branch(), e.getMessage());
            return null;
        }
    }
}
