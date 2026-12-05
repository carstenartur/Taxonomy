package com.taxonomy.dto;

import java.io.IOException;
import java.util.List;
import com.taxonomy.dto.AdministrativeSourceLookup.Scope;

/** Workspace-owned history of versioned FIM imports. Lookups must verify reachability in the selected scope. */
public interface AdministrativeEditionArchive {
    record Snapshot(String uploadSha256, List<AdministrativeSourceMatch.Source> sources) {
        public Snapshot { sources = List.copyOf(sources); }
    }

    record Edition(String previousRevision, Snapshot snapshot) {}

    String head(Scope scope) throws IOException;
    List<String> recent(Scope scope) throws IOException;
    Edition read(String revision, Scope scope) throws IOException;
    String append(String expectedHead, byte[] original, Snapshot snapshot, Scope scope) throws IOException;

    /** The write selection holds the verified private workspace branch for the caller's transaction. */
    interface Access {
        Scope currentReadScope();
        Scope acquireImportScope();
    }
}
