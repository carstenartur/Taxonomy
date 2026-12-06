package com.taxonomy.workspace.service;

import com.taxonomy.dto.AdministrativeEditionArchive;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class AdministrativeEditionAccess implements AdministrativeEditionArchive.Access {
    private final WorkspaceResolver workspaces;
    private final WorkspaceAccessService access;
    private final RepositoryStateGuard guard;

    public AdministrativeEditionAccess(WorkspaceResolver workspaces, WorkspaceAccessService access, RepositoryStateGuard guard) {
        this.workspaces = workspaces;
        this.access = access;
        this.guard = guard;
    }

    @Override
    public WorkspaceContext currentReadScope() {
        return workspaces.resolveUnambiguousContextForRead();
    }

    @Override
    public WorkspaceContext acquireImportScope() {
        var selected = workspaces.resolveUnambiguousRepositoryForRead();
        var context = WorkspaceResolver.workspaceContext(selected);
        if (!access.canUsePrivateWorkspace(selected) || !access.lockSelectedBranch(context)
                || !access.canUsePrivateWorkspace(selected)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A writable private workspace is required for administrative catalogue import");
        }
        if (!guard.checkWriteOperation(context, "administrative catalogue import").allowed()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This workspace branch is not currently writable");
        }
        return context;
    }
}
