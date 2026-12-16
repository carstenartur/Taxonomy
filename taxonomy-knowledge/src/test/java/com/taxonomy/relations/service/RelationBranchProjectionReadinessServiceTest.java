package com.taxonomy.relations.service;

import com.taxonomy.workspace.storage.DslGitRepository;
import com.taxonomy.workspace.storage.DslGitRepositoryFactory;
import com.taxonomy.workspace.storage.DslWorkspaceReadAdapter;
import com.taxonomy.model.RelationType;
import com.taxonomy.relations.model.RelationDecisionProjection;
import com.taxonomy.relations.model.RelationDecisionProjectionCheckpoint;
import com.taxonomy.relations.repository.RelationDecisionProjectionCheckpointRepository;
import com.taxonomy.relations.repository.RelationDecisionProjectionRepository;
import com.taxonomy.relations.service.RelationBranchProjectionReadinessService.ReadinessState;
import com.taxonomy.relations.service.RelationBranchProjectionReadinessService.RelationProjectionNotReadyException;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceDslReadPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RelationBranchProjectionReadinessServiceTest {

    private DslGitRepositoryFactory repositoryFactory;

    @AfterEach
    void closeRepositories() {
        if (repositoryFactory != null) {
            repositoryFactory.close();
        }
    }

    @Test
    void returnsRowsOnlyWhenCheckpointCountAndLiveGitHeadMatch() throws Exception {
        RepositoryContext context = RepositoryContext.workspace(
                "repo-a", "workspace-a", "review", "alice");
        repositoryFactory = new DslGitRepositoryFactory(null);
        DslGitRepository git = repositoryFactory.resolveRepository(context);
        String head = git.commitDsl(
                "review",
                "relation APP-1 USES SVC-1 {\n  status: accepted;\n}\n",
                "alice",
                "Seed ready projection");
        RelationDecisionProjectionCheckpointRepository checkpoints =
                mock(RelationDecisionProjectionCheckpointRepository.class);
        RelationDecisionProjectionRepository projections =
                mock(RelationDecisionProjectionRepository.class);
        RelationDecisionProjectionCheckpoint checkpoint = checkpoint(
                context, head, 1);
        RelationDecisionProjection row = projection(context, head, true);
        when(checkpoints.findByRepositoryIdAndWorkspaceScopeKeyAndBranch(
                "repo-a", "workspace-a", "review"))
                .thenReturn(Optional.of(checkpoint));
        when(projections
                .findByRepositoryIdAndWorkspaceScopeKeyAndBranchOrderBySourceCodeAscRelationTypeAscTargetCodeAsc(
                        "repo-a", "workspace-a", "review"))
                .thenReturn(List.of(row));

        RelationBranchProjectionReadinessService service =
                new RelationBranchProjectionReadinessService(
                        new DslWorkspaceReadAdapter(repositoryFactory), projections, checkpoints);
        var readiness = service.inspect(context);

        assertThat(readiness.state()).isEqualTo(ReadinessState.READY);
        assertThat(readiness.currentHeadCommit()).isEqualTo(head);
        assertThat(readiness.projectedCommit()).isEqualTo(head);
        assertThat(readiness.rows()).containsExactly(row);
        assertThat(service.requireReady(context)).containsExactly(row);
    }

    @Test
    void neighborPageIsBoundedAndDiscardsAnIncompletePageOrAnAdvancedHead() throws Exception {
        var context = RepositoryContext.workspace("repo-a", "workspace-a", "review", "alice");
        var reads = mock(WorkspaceDslReadPort.class);
        var git = mock(WorkspaceDslReadPort.RepositoryRead.class);
        when(reads.openRead(context)).thenReturn(git);
        String head = "b".repeat(40);
        var projections = mock(RelationDecisionProjectionRepository.class);
        var checkpoints = mock(RelationDecisionProjectionCheckpointRepository.class);
        when(checkpoints.findByRepositoryIdAndWorkspaceScopeKeyAndBranch("repo-a", "workspace-a", "review"))
                .thenReturn(Optional.of(checkpoint(context, head, 50_000)));
        var seeds = Set.of("SVC-1", "APP-1");
        var counts = mock(RelationDecisionProjectionRepository.BranchCounts.class);
        when(projections.countNeighborhood("repo-a", "workspace-a", "review", false, "workspace-a", head, seeds))
                .thenReturn(counts);
        when(counts.getTotalCount()).thenReturn(50_000L);
        when(counts.getValidCount()).thenReturn(50_000L);
        when(counts.getAdjacentCount()).thenReturn(30_000L);
        var first = projection(context, head, true);
        var second = projection(context, head, true);
        second.setSourceCode("APP-2");
        var page = List.of(first, second);
        when(projections.findAdjacent("repo-a", "workspace-a", "review", seeds, PageRequest.ofSize(2)))
                .thenReturn(page).thenReturn(page).thenReturn(List.of(first));
        when(git.currentHead()).thenReturn(head, head, head, "c".repeat(40), head);
        var service = new RelationBranchProjectionReadinessService(reads, projections, checkpoints);

        assertThat(service.inspectNeighbors(context, seeds, 2).rows()).containsExactlyElementsOf(page);
        var stale = service.inspectNeighbors(context, seeds, 2);
        assertThat(stale.state()).isEqualTo(ReadinessState.STALE);
        assertThat(stale.rows()).isEmpty();
        var incomplete = service.inspectNeighbors(context, seeds, 2);
        assertThat(incomplete.state()).isEqualTo(ReadinessState.CORRUPT);
        assertThat(incomplete.rows()).isEmpty();
        verify(projections, never())
                .findByRepositoryIdAndWorkspaceScopeKeyAndBranchOrderBySourceCodeAscRelationTypeAscTargetCodeAsc(
                        "repo-a", "workspace-a", "review");
    }

    @Test
    void staleCheckpointNeverExposesRowsAndNamesItsWorkspaceScope() throws Exception {
        RepositoryContext context = RepositoryContext.workspace(
                "repo-a", "workspace-a", "review", "alice");
        repositoryFactory = new DslGitRepositoryFactory(null);
        DslGitRepository git = repositoryFactory.resolveRepository(context);
        String head = git.commitDsl(
                "review",
                "element APP-1 type Application {\n}\n",
                "alice",
                "Advance branch");
        RelationDecisionProjectionCheckpointRepository checkpoints =
                mock(RelationDecisionProjectionCheckpointRepository.class);
        RelationDecisionProjectionRepository projections =
                mock(RelationDecisionProjectionRepository.class);
        when(checkpoints.findByRepositoryIdAndWorkspaceScopeKeyAndBranch(
                "repo-a", "workspace-a", "review"))
                .thenReturn(Optional.of(checkpoint(
                        context, "a".repeat(40), 1)));

        RelationBranchProjectionReadinessService service =
                new RelationBranchProjectionReadinessService(
                        new DslWorkspaceReadAdapter(repositoryFactory), projections, checkpoints);
        var readiness = service.inspect(context);

        assertThat(readiness.state()).isEqualTo(ReadinessState.STALE);
        assertThat(readiness.currentHeadCommit()).isEqualTo(head);
        assertThat(readiness.rows()).isEmpty();
        verifyNoInteractions(projections);
        assertThatThrownBy(() -> service.requireReady(context))
                .isInstanceOf(RelationProjectionNotReadyException.class)
                .hasMessageContaining("workspace scope workspace-a")
                .hasMessageContaining("branch review")
                .hasMessageContaining("STALE");
    }

    @Test
    void rowCountMismatchOrTombstoneMakesProjectionCorrupt() throws Exception {
        RepositoryContext context = RepositoryContext.centralWrite(
                "repo-a", "accepted", "maintainer");
        repositoryFactory = new DslGitRepositoryFactory(null);
        String head = repositoryFactory.resolveRepository(context).commitDsl(
                "accepted",
                "element APP-1 type Application {\n}\n",
                "maintainer",
                "Seed central branch");
        RelationDecisionProjectionCheckpointRepository checkpoints =
                mock(RelationDecisionProjectionCheckpointRepository.class);
        RelationDecisionProjectionRepository projections =
                mock(RelationDecisionProjectionRepository.class);
        when(checkpoints.findByRepositoryIdAndWorkspaceScopeKeyAndBranch(
                "repo-a",
                RelationDecisionProjection.CENTRAL_SCOPE_KEY,
                "accepted"))
                .thenReturn(Optional.of(checkpoint(context, head, 1)));
        when(projections
                .findByRepositoryIdAndWorkspaceScopeKeyAndBranchOrderBySourceCodeAscRelationTypeAscTargetCodeAsc(
                        "repo-a",
                        RelationDecisionProjection.CENTRAL_SCOPE_KEY,
                        "accepted"))
                .thenReturn(List.of(projection(context, head, false)));

        var readiness = new RelationBranchProjectionReadinessService(
                new DslWorkspaceReadAdapter(repositoryFactory), projections, checkpoints).inspect(context);

        assertThat(readiness.state()).isEqualTo(ReadinessState.CORRUPT);
        assertThat(readiness.rows()).isEmpty();
    }

    @Test
    void missingBranchShortCircuitsBeforeDatabaseAccess() {
        RepositoryContext context = RepositoryContext.workspace(
                "repo-a", "workspace-a", "missing", "alice");
        repositoryFactory = new DslGitRepositoryFactory(null);
        RelationDecisionProjectionCheckpointRepository checkpoints =
                mock(RelationDecisionProjectionCheckpointRepository.class);
        RelationDecisionProjectionRepository projections =
                mock(RelationDecisionProjectionRepository.class);

        var readiness = new RelationBranchProjectionReadinessService(
                new DslWorkspaceReadAdapter(repositoryFactory), projections, checkpoints).inspect(context);

        assertThat(readiness.state()).isEqualTo(ReadinessState.BRANCH_MISSING);
        assertThat(readiness.rows()).isEmpty();
        verifyNoInteractions(checkpoints, projections);
    }

    private static RelationDecisionProjectionCheckpoint checkpoint(
            RepositoryContext context,
            String commit,
            int count) {
        RelationDecisionProjectionCheckpoint checkpoint =
                new RelationDecisionProjectionCheckpoint();
        checkpoint.setRepositoryId(context.repositoryId());
        checkpoint.setWorkspaceId(context.workspaceId());
        checkpoint.setBranch(context.branch());
        checkpoint.setAuthoritativeCommitId(commit);
        checkpoint.setRelationCount(count);
        return checkpoint;
    }

    private static RelationDecisionProjection projection(
            RepositoryContext context,
            String commit,
            boolean present) {
        RelationDecisionProjection projection = new RelationDecisionProjection();
        projection.setRepositoryId(context.repositoryId());
        projection.setWorkspaceId(context.workspaceId());
        projection.setBranch(context.branch());
        projection.setSourceCode("APP-1");
        projection.setRelationType(RelationType.USES);
        projection.setTargetCode("SVC-1");
        projection.setRelationPresent(present);
        projection.setAuthoritativeCommitId(commit);
        projection.setCausationId("rebuild:" + commit);
        return projection;
    }
}
