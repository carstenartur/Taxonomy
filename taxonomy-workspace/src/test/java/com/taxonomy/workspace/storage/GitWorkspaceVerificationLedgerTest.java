package com.taxonomy.workspace.storage;

import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceVerificationLedger;
import com.taxonomy.workspace.service.WorkspaceVerificationAccess;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.RefUpdate;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GitWorkspaceVerificationLedgerTest {
    private static final String SUBJECT = "a".repeat(64);
    private static final String OTHER_SUBJECT = "b".repeat(64);
    private static final String PAYLOAD = "{\"result\":\"PASSED\",\"name\":\"Größenprüfung\"}";
    private static final RepositoryContext SOURCE = RepositoryContext.workspace("repo-1", "work-1", "draft", "alice");

    @Test
    void attachesImmutableEvidenceToTheExactCheckpointWithoutMovingTheModelBranch() throws IOException {
        try (var factory = new DslGitRepositoryFactory(null)) {
            var repository = factory.resolveRepository(SOURCE);
            String tested = repository.commitDsl("draft", "# tested model", "seed", "Tested checkpoint");
            String later = repository.commitDsl("draft", "# later model", "seed", "Later checkpoint");
            var ledger = ledger(factory);

            var first = ledger.append(SOURCE, SUBJECT, tested.toUpperCase(Locale.ROOT), PAYLOAD);
            var reopened = ledger(factory);
            assertThat(reopened.append(SOURCE, SUBJECT, tested, PAYLOAD)).isEqualTo(first);
            assertThat(reopened.list(SOURCE, SUBJECT)).containsExactly(first);
            assertThat(first.checkpoint()).isEqualTo(tested);
            assertThat(first.actor()).isEqualTo("alice");
            assertThat(first.payload()).isEqualTo(PAYLOAD);
            assertThat(first.recordedAt()).isNotNull();
            assertThat(repository.getHeadCommit("draft")).isEqualTo(later);
            assertThat(repository.getCommitCount("draft")).isEqualTo(2);

            var persistedRef = repository.readFreshRef(prefix() + first.id());
            assertThat(persistedRef).isNotNull();
            assertThatThrownBy(() -> ledger.append(SOURCE, SUBJECT, persistedRef.getObjectId().name(), PAYLOAD))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not reachable");
        }
    }

    @Test
    void isolatesSubjectsPhysicalWorkspacesAndBranchesAndUsesTheAuthenticatedActor() throws IOException {
        try (var factory = new DslGitRepositoryFactory(null)) {
            var repository = factory.resolveRepository(SOURCE);
            var ledger = ledger(factory);
            String tested = repository.commitDsl("draft", "# tested model", "seed", "Tested checkpoint");
            repository.createBranch("variant", "draft");
            String otherCommit = repository.commitDsl("variant", "# variant model", "seed", "Other branch");
            var alice = ledger.append(SOURCE, SUBJECT, tested, PAYLOAD);
            var collaborator = RepositoryContext.collaborativeWorkspace("repo-1", "work-1", "draft", "bob");
            var bob = ledger.append(collaborator, SUBJECT, tested, PAYLOAD);

            assertThat(bob.actor()).isEqualTo("bob");
            assertThat(bob.id()).isNotEqualTo(alice.id());
            assertThat(ledger.list(SOURCE, SUBJECT)).containsExactlyInAnyOrder(alice, bob);
            assertThat(ledger.list(SOURCE, OTHER_SUBJECT)).isEmpty();
            assertThat(ledger.list(RepositoryContext.workspace("repo-1", "work-1", "variant", "alice"), SUBJECT)).isEmpty();
            assertThat(ledger.list(RepositoryContext.workspace("repo-1", "work-2", "draft", "alice"), SUBJECT)).isEmpty();
            assertThatThrownBy(() -> ledger.append(SOURCE, SUBJECT, otherCommit, PAYLOAD))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not reachable");
        }
    }

    @Test
    void reopensTheSameBranchReceiptWhenAFullRestoreRemapsApplicationIdentities() throws IOException {
        try (var factory = new DslGitRepositoryFactory(null)) {
            var repository = factory.resolveRepository(SOURCE);
            String commit = repository.commitDsl("draft", "# tested model", "seed", "Tested checkpoint");
            var recorded = ledger(factory).append(SOURCE, SUBJECT, commit, PAYLOAD);

            var restored = RepositoryContext.workspace("restored-repo", "restored-workspace", "draft", "alice");
            var restoredFactory = mock(DslGitRepositoryFactory.class);
            // A full history restore exposes the same model objects and private refs under remapped application IDs.
            when(restoredFactory.resolveRepository(restored)).thenReturn(repository);
            var restoredLedger = ledger(restoredFactory);

            assertThat(restoredLedger.list(restored, SUBJECT)).containsExactly(recorded);
            assertThat(restoredLedger.append(restored, SUBJECT, commit, PAYLOAD)).isEqualTo(recorded);
        }
    }

    @Test
    void rejectsMalformedInputAndReadOnlyScopesBeforeOpeningStorage() throws IOException {
        var factory = mock(DslGitRepositoryFactory.class);
        var ledger = ledger(factory);
        var readOnly = RepositoryContext.centralRead("repo-1", "draft", "alice");
        String commit = "1".repeat(40);
        assertThat(ledger.list(readOnly, SUBJECT)).isEmpty();
        assertThatThrownBy(() -> ledger.append(readOnly, SUBJECT, commit, PAYLOAD))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("writable workspace");
        assertThatThrownBy(() -> ledger.append(SOURCE, "not-a-sha", commit, PAYLOAD))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Verification subject");
        assertThatThrownBy(() -> ledger.append(SOURCE, SUBJECT, "1234", PAYLOAD))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("full Git object ID");
        assertThatThrownBy(() -> ledger.append(SOURCE, SUBJECT, commit, "ü".repeat(WorkspaceVerificationLedger.MAX_PAYLOAD_BYTES / 2 + 1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("too large");
        verifyNoInteractions(factory);
    }

    @Test
    void doesNotInterpretAnOrdinaryCommitAsAnEvidenceReceipt() throws IOException {
        try (var factory = new DslGitRepositoryFactory(null)) {
            var repository = factory.resolveRepository(SOURCE);
            String tested = repository.commitDsl("draft", "# tested model", "seed", "Tested checkpoint");
            var malformed = repository.getGitRepository().updateRef(prefix() + "c".repeat(64));
            malformed.setNewObjectId(ObjectId.fromString(tested));
            assertThat(malformed.update()).isEqualTo(RefUpdate.Result.NEW);
            var ledger = ledger(factory);

            assertThatThrownBy(() -> ledger.list(SOURCE, SUBJECT)).isInstanceOf(IOException.class);
            assertThat(ledger.list(SOURCE, OTHER_SUBJECT)).isEmpty();
        }
    }

    private static GitWorkspaceVerificationLedger ledger(DslGitRepositoryFactory factory) {
        var access = mock(WorkspaceVerificationAccess.class);
        when(access.lockForAppend(org.mockito.ArgumentMatchers.any())).thenReturn(() -> {});
        return new GitWorkspaceVerificationLedger(factory, access);
    }

    private static String prefix() {
        return "refs/taxonomy/verification/" + StableIdentityHash.sha256(SOURCE.branch()) + "/" + SUBJECT + "/";
    }
}
