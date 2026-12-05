package com.taxonomy.dto;

import java.util.List;

/** Read-only administrative evidence for the authorized workspace selected at analysis admission. */
public interface AdministrativeSourceLookup {
    interface Scope {
        String username();
        String workspaceId();
        String currentBranch();
        String repositoryId();
    }

    List<AdministrativeSourceMatch> search(String revision, String requirement, Scope scope);
}
