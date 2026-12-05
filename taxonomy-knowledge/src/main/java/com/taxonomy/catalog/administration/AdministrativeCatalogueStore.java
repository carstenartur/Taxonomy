package com.taxonomy.catalog.administration;

import com.taxonomy.catalog.provenance.CatalogueSourceBytes;
import com.taxonomy.dto.AdministrativeEditionArchive;
import com.taxonomy.dto.AdministrativeEditionArchive.Snapshot;
import com.taxonomy.dto.AdministrativeSourceLookup.Scope;
import com.taxonomy.dto.AdministrativeSourceMatch.Source;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;
import org.eclipse.jgit.lib.ObjectId;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/** Validates FIM source versions and merges imported evidence before the workspace atomically advances the edition. */
@Component
public class AdministrativeCatalogueStore {
    private final AdministrativeEditionArchive archive;
    private final ObjectMapper mapper;

    public AdministrativeCatalogueStore(AdministrativeEditionArchive archive, ObjectMapper mapper) {
        this.archive = archive;
        this.mapper = mapper;
    }

    public String head(Scope scope) throws IOException {
        return archive.head(scope);
    }

    public List<String> recent(Scope scope) throws IOException {
        return archive.recent(scope);
    }

    public Snapshot read(String revision, Scope scope) throws IOException {
        return archive.read(revision, scope).snapshot();
    }

    public String importFim(String expectedHead, byte[] raw, Scope context) throws IOException {
        if (expectedHead == null || !ObjectId.isId(expectedHead)) throw new IllegalArgumentException("Exact expected catalogue head required");
        if (raw.length > FimServiceImporter.MAX_BYTES) throw new IllegalArgumentException("FIM file too large");
        String digest = CatalogueSourceBytes.read(new ByteArrayInputStream(raw)).sha256();
        var incoming = FimServiceImporter.parse(mapper, raw, digest);
        var head = archive.head(context);
        var entries = new TreeMap<String, Source>();
        if (!head.equals(ObjectId.zeroId().name())) {
            var prior = archive.read(head, context);
            var previous = prior.snapshot();
            if (previous.uploadSha256().equals(digest)) {
                if (head.equals(expectedHead) || prior.previousRevision().equals(expectedHead)) return head;
                throw conflict();
            }
            previous.sources().forEach(source -> entries.put(source.scheme() + "/" + source.externalId(), source));
        }
        if (!head.equals(expectedHead)) throw conflict();
        for (var source : incoming) {
            var prior = entries.put(source.scheme() + "/" + source.externalId(), source);
            if (prior != null && prior.version() != null && (source.version() == null ||
                    older(source,prior)))
                throw new IllegalArgumentException("The import contains an older FIM record for " + source.externalId());
        }
        if (entries.size() > 1000) throw new IllegalArgumentException("The FIM catalogue is limited to 1000 services");
        return archive.append(head, raw, new Snapshot(digest, List.copyOf(entries.values())), context);
    }

    private static boolean older(Source source,Source previous) {
        if (source.kind() == com.taxonomy.dto.AdministrativeSourceMatch.Kind.SERVICE)
            return java.time.OffsetDateTime.parse(source.version()).isBefore(java.time.OffsetDateTime.parse(previous.version()));
        return Arrays.compare(versionNumbers(source.version()),versionNumbers(previous.version())) < 0;
    }

    private static int[] versionNumbers(String version) {
        return Arrays.stream(version.split("\\.")).mapToInt(Integer::parseInt).toArray();
    }

    private static ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "The FIM catalogue head changed");
    }
}
