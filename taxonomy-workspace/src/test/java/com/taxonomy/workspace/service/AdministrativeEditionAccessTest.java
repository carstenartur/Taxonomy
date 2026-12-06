package com.taxonomy.workspace.service;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AdministrativeEditionAccessTest {
    private final WorkspaceResolver resolver = mock(WorkspaceResolver.class);
    private final WorkspaceAccessService access = mock(WorkspaceAccessService.class);
    private final RepositoryStateGuard guard = mock(RepositoryStateGuard.class);
    private final AdministrativeEditionAccess admission = new AdministrativeEditionAccess(resolver, access, guard);
    private final RepositoryContext selected = new RepositoryContext("civil-registry", "municipality",
            "review", "architect", RepositoryScope.WORKSPACE);
    private final WorkspaceContext scope = WorkspaceResolver.workspaceContext(selected);

    @Test
    void readingTheSelectedHistoryDoesNotAcquireAWritableBranch() {
        when(resolver.resolveUnambiguousContextForRead()).thenReturn(scope);
        assertThat(admission.currentReadScope()).isSameAs(scope);
        verifyNoInteractions(access, guard);
    }

    @Test
    void deniesAnImportBeforeLockingWhenTheUserCannotAccessThePrivateWorkspace() {
        when(resolver.resolveUnambiguousRepositoryForRead()).thenReturn(selected);
        assertDenied(HttpStatus.FORBIDDEN);
        verify(access, never()).lockSelectedBranch(any());
        verifyNoInteractions(guard);
    }

    @Test
    void deniesAnImportWhenTheSelectedBranchCannotBeLocked() {
        when(resolver.resolveUnambiguousRepositoryForRead()).thenReturn(selected);
        when(access.canUsePrivateWorkspace(selected)).thenReturn(true);
        when(access.lockSelectedBranch(scope)).thenReturn(false);
        assertDenied(HttpStatus.FORBIDDEN);
        verify(access).lockSelectedBranch(scope);
        verifyNoInteractions(guard);
    }

    @Test
    void rechecksPrivateWorkspaceAccessAfterTheBranchLock() {
        when(resolver.resolveUnambiguousRepositoryForRead()).thenReturn(selected);
        when(access.canUsePrivateWorkspace(selected)).thenReturn(true, false);
        when(access.lockSelectedBranch(scope)).thenReturn(true);
        assertDenied(HttpStatus.FORBIDDEN);
        var order = inOrder(access);
        order.verify(access).canUsePrivateWorkspace(selected);
        order.verify(access).lockSelectedBranch(scope);
        order.verify(access).canUsePrivateWorkspace(selected);
        verifyNoInteractions(guard);
    }

    @Test
    void blocksImportsWhenTheLockedBranchIsReadOnly() {
        writablePrivateWorkspace();
        when(guard.checkWriteOperation(scope, "administrative catalogue import")).thenReturn(
                new RepositoryStateGuard.OperationCheck(false, List.of(), List.of("read-only")));
        assertDenied(HttpStatus.CONFLICT);
    }

    @Test
    void admitsOnlyTheExactSelectedRepositoryWorkspaceAndBranch() {
        writablePrivateWorkspace();
        when(guard.checkWriteOperation(scope, "administrative catalogue import")).thenReturn(
                new RepositoryStateGuard.OperationCheck(true, List.of(), List.of()));
        assertThat(admission.acquireImportScope()).isEqualTo(scope);
        var order = inOrder(access, guard);
        order.verify(access).canUsePrivateWorkspace(selected);
        order.verify(access).lockSelectedBranch(scope);
        order.verify(access).canUsePrivateWorkspace(selected);
        order.verify(guard).checkWriteOperation(scope, "administrative catalogue import");
    }

    private void writablePrivateWorkspace() {
        when(resolver.resolveUnambiguousRepositoryForRead()).thenReturn(selected);
        when(access.canUsePrivateWorkspace(selected)).thenReturn(true);
        when(access.lockSelectedBranch(scope)).thenReturn(true);
    }

    private void assertDenied(HttpStatus expected) {
        assertThatThrownBy(admission::acquireImportScope)
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(expected));
    }
}
