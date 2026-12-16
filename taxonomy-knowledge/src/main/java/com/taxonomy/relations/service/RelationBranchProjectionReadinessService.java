package com.taxonomy.relations.service;

import com.taxonomy.dsl.model.RelationRationales;
import com.taxonomy.dsl.parser.TaxDslParser;
import com.taxonomy.relations.model.RelationDecisionProjection;
import com.taxonomy.relations.model.RelationDecisionProjectionCheckpoint;
import com.taxonomy.relations.repository.RelationDecisionProjectionCheckpointRepository;
import com.taxonomy.relations.repository.RelationDecisionProjectionRepository;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceDslReadPort;
import com.taxonomy.workspace.service.WorkspaceDslReadPort.RepositoryRead;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Proves whether one branch projection is complete for the current Git head.
 *
 * <p>Missing, stale, partial, tombstone-contaminated or concurrently advanced
 * projections are never returned as ready.</p>
 */
@Service
public class RelationBranchProjectionReadinessService {

    private final WorkspaceDslReadPort reads;
    private final RelationDecisionProjectionRepository projectionRepository;
    private final RelationDecisionProjectionCheckpointRepository checkpointRepository;

    public RelationBranchProjectionReadinessService(
            WorkspaceDslReadPort reads,
            RelationDecisionProjectionRepository projectionRepository,
            RelationDecisionProjectionCheckpointRepository checkpointRepository) {
        this.reads = Objects.requireNonNull(reads, "reads");
        this.projectionRepository = Objects.requireNonNull(
                projectionRepository, "projectionRepository");
        this.checkpointRepository = Objects.requireNonNull(
                checkpointRepository, "checkpointRepository");
    }

    /**
     * Returns the current Git head commit for the given branch without loading
     * or validating projection rows. Use this when only the head SHA is needed.
     */
    public String readCurrentHead(RepositoryContext context) {
        Objects.requireNonNull(context, "context");
        RepositoryRead repository = reads.openRead(context);
        return readHead(repository);
    }

    @Transactional(readOnly = true)
    public Readiness inspect(RepositoryContext context) {
        return inspect(context, Set.of(), Pageable.unpaged());
    }

    /** Same branch and checkpoint proof as a full read, with a bounded set of incident edges. */
    @Transactional(readOnly = true)
    public Readiness inspectNeighbors(RepositoryContext context, Set<String> codes, int limit) {
        if (codes.isEmpty()) throw new IllegalArgumentException("Expected at least one node code");
        return inspect(context, Set.copyOf(codes), PageRequest.ofSize(limit));
    }

    private Readiness inspect(RepositoryContext context, Set<String> codes, Pageable page) {
        Objects.requireNonNull(context, "context");
        RepositoryRead repository = reads.openRead(context);
        String headBefore = readHead(repository);
        if (headBefore == null) {
            return Readiness.notReady(
                    ReadinessState.BRANCH_MISSING,
                    null,
                    null,
                    List.of());
        }

        String workspaceScopeKey = RelationDecisionProjection.scopeKeyFor(
                context.workspaceId());
        RelationDecisionProjectionCheckpoint checkpoint = checkpointRepository
                .findByRepositoryIdAndWorkspaceScopeKeyAndBranch(
                        context.repositoryId(),
                        workspaceScopeKey,
                        context.branch())
                .orElse(null);
        if (checkpoint == null) {
            return Readiness.notReady(
                    ReadinessState.NOT_BUILT,
                    headBefore,
                    null,
                    List.of());
        }
        if (!headBefore.equals(checkpoint.getAuthoritativeCommitId())) {
            return Readiness.notReady(
                    ReadinessState.STALE,
                    headBefore,
                    checkpoint.getAuthoritativeCommitId(),
                    List.of());
        }

        List<RelationDecisionProjection> rows;
        long expectedRows = checkpoint.getRelationCount();
        if (page.isPaged()) {
            var counts = projectionRepository.countNeighborhood(
                    context.repositoryId(), workspaceScopeKey, context.branch(),
                    context.workspaceId() == null, context.workspaceId(), headBefore, codes);
            if (counts.getTotalCount() != expectedRows || counts.getValidCount() != expectedRows) {
                return Readiness.notReady(ReadinessState.CORRUPT, headBefore,
                        checkpoint.getAuthoritativeCommitId(), List.of());
            }
            expectedRows = Math.min(counts.getAdjacentCount(), page.getPageSize());
            rows = expectedRows == 0 ? List.of() : projectionRepository.findAdjacent(
                    context.repositoryId(), workspaceScopeKey, context.branch(), codes, page);
        } else {
            rows = projectionRepository
                    .findByRepositoryIdAndWorkspaceScopeKeyAndBranchOrderBySourceCodeAscRelationTypeAscTargetCodeAsc(
                            context.repositoryId(), workspaceScopeKey, context.branch());
        }
        boolean inconsistent = rows.size() != expectedRows
                || rows.stream().anyMatch(row -> !row.isRelationPresent()
                        || !headBefore.equals(row.getAuthoritativeCommitId())
                        || page.isPaged() && !codes.contains(row.getSourceCode()) && !codes.contains(row.getTargetCode()));
        if (inconsistent) {
            return Readiness.notReady(
                    ReadinessState.CORRUPT,
                    headBefore,
                    checkpoint.getAuthoritativeCommitId(),
                    List.of());
        }

        String headAfter = readHead(repository);
        if (!Objects.equals(headBefore, headAfter)) {
            return Readiness.notReady(
                    ReadinessState.STALE,
                    headAfter,
                    checkpoint.getAuthoritativeCommitId(),
                    List.of());
        }
        return new Readiness(
                ReadinessState.READY,
                headBefore,
                checkpoint.getAuthoritativeCommitId(),
                List.copyOf(rows));
    }

    /** Join reasons only after the selected projection has been verified, never against a newer branch head. */
    Map<RelationRationales.Edge, String> rationalesAt(RepositoryContext context, String commitId) {
        var repository = reads.openRead(context);
        try {
            var source = repository.dslAtCommit(commitId)
                    .orElseThrow(() -> new IllegalStateException("Missing selected relation source"));
            var document = new TaxDslParser().parse(source, "architecture.taxdsl");
            repository.verifyExpectedHead(commitId);
            return RelationRationales.from(document);
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot verify selected relation source", failure);
        }
    }

    public List<RelationDecisionProjection> requireReady(RepositoryContext context) {
        Readiness readiness = inspect(context);
        if (readiness.state() != ReadinessState.READY) {
            String workspaceScopeKey = RelationDecisionProjection.scopeKeyFor(
                    context.workspaceId());
            throw new RelationProjectionNotReadyException(
                    "Relation projection is not ready for repository "
                            + context.repositoryId()
                            + ", workspace scope " + workspaceScopeKey
                            + ", branch " + context.branch()
                            + ": " + readiness.state());
        }
        return readiness.rows();
    }

    private static String readHead(
            RepositoryRead repository) {
        try {
            return repository.currentHead();
        } catch (IOException error) {
            throw new RelationProjectionNotReadyException(
                    "Unable to read selected relation projection branch head",
                    error);
        }
    }

    public enum ReadinessState {
        READY,
        NOT_BUILT,
        STALE,
        CORRUPT,
        BRANCH_MISSING
    }

    public record Readiness(
            ReadinessState state,
            String currentHeadCommit,
            String projectedCommit,
            List<RelationDecisionProjection> rows) {
        public Readiness {
            state = Objects.requireNonNull(state, "state");
            rows = List.copyOf(Objects.requireNonNull(rows, "rows"));
            if (state != ReadinessState.READY && !rows.isEmpty()) {
                throw new IllegalArgumentException(
                        "Non-ready projection must not expose relation rows");
            }
        }

        private static Readiness notReady(
                ReadinessState state,
                String currentHeadCommit,
                String projectedCommit,
                List<RelationDecisionProjection> rows) {
            return new Readiness(
                    state, currentHeadCommit, projectedCommit, rows);
        }
    }

    public static final class RelationProjectionNotReadyException
            extends IllegalStateException {
        public RelationProjectionNotReadyException(String message) {
            super(message);
        }

        public RelationProjectionNotReadyException(
                String message,
                Throwable cause) {
            super(message, cause);
        }
    }
}
