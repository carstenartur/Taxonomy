package com.taxonomy.workspace.service;

import com.taxonomy.workspace.model.WorkspaceProvisioningStatus;
import com.taxonomy.workspace.repository.UserWorkspaceRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Holds the catalogue, membership and workspace fences until the evidence ref has been published. */
@Service
public class WorkspaceVerificationAccess {
    private final SystemRepositoryService repositories;
    private final RepositoryMembershipService memberships;
    private final UserWorkspaceRepository workspaces;
    private final WorkspaceVerificationLedger.Actor actors;

    public WorkspaceVerificationAccess(SystemRepositoryService repositories, RepositoryMembershipService memberships,
            UserWorkspaceRepository workspaces, WorkspaceVerificationLedger.Actor actors) {
        this.repositories = repositories;
        this.memberships = memberships;
        this.workspaces = workspaces;
        this.actors = actors;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Runnable lockForAppend(RepositoryContext context) {
        String user = context.username();
        String actor = actors.requireVerificationActor(user);
        var source = repositories.lockCurrentPublicationSource(context.repositoryId());
        memberships.lockForRefMutation(context.repositoryId());
        var workspace = workspaces.findByWorkspaceIdForUpdate(context.workspaceId()).orElseThrow(WorkspaceVerificationAccess::denied);
        if (workspace.getProvisioningStatus() != WorkspaceProvisioningStatus.READY
                || !context.branch().equals(workspace.getCurrentBranch())
                || !memberships.canUseWorkspace(source, workspace, user, actor)) throw denied();
        return () -> {
            if (!actor.equals(actors.requireVerificationActor(user))) throw denied();
        };
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Current permission for the selected workspace is required to record verification");
    }
}
