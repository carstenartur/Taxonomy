package com.taxonomy.dto;

import java.io.IOException;
import java.util.List;
import com.taxonomy.dto.AdministrativeSourceLookup.Scope;

/** Workspace-owned history of versioned FIM imports. Lookups must verify reachability in the selected scope. */
public interface AdministrativeEditionArchive {
    enum UploadFormat { FIM_JSON, EIRA_XML }

    record Snapshot(String uploadSha256, List<AdministrativeSourceMatch.Source> sources, String bundledRevision, UploadFormat uploadFormat) {
        public Snapshot {
            sources = List.copyOf(sources);
            if (uploadFormat == null) uploadFormat = UploadFormat.FIM_JSON;
            // Imports written before bundled-2 always complemented the original fifteen records.
            if (bundledRevision == null) bundledRevision = AdministrativeSourceMatch.FIRST_BUNDLED_REVISION;
            if (!AdministrativeSourceMatch.isBundledRevision(bundledRevision))
                throw new IllegalArgumentException("Unrecognized base edition for administrative sources");
        }

        public Snapshot(String uploadSha256, List<AdministrativeSourceMatch.Source> sources) {
            this(uploadSha256, sources, null, UploadFormat.FIM_JSON);
        }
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
