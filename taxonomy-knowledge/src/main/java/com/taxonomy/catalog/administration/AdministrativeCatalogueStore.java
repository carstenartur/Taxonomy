package com.taxonomy.catalog.administration;

import com.taxonomy.catalog.provenance.CatalogueSourceBytes;
import com.taxonomy.dto.AdministrativeSourceMatch.Source;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.storage.DslGitRepository;
import com.taxonomy.workspace.storage.DslGitRepositoryFactory;
import org.eclipse.jgit.lib.*;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import java.io.*;
import java.util.*;

/** Immutable imported records live on a dedicated ref in the selected repository/workspace/branch. */
@Component
public class AdministrativeCatalogueStore {
    private final DslGitRepositoryFactory repositories;
    private final ObjectMapper mapper;
    // Cache only immutable parsed content. Every read still checks current repository/ref reachability.
    private final Map<String,Snapshot> snapshots = Collections.synchronizedMap(new LinkedHashMap<>(16,0.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String,Snapshot> oldest) { return size() > 8; }
    });
    private static final String INDEX = "catalogue.json";
    private static final String RAW = "fim.json";
    private static final int MAX_INDEX_BYTES = 4 * 1024 * 1024;
    public record Snapshot(String uploadSha256, List<Source> sources) {
        public Snapshot { sources = List.copyOf(sources); }
    }

    public AdministrativeCatalogueStore(DslGitRepositoryFactory repositories, ObjectMapper mapper) {
        this.repositories = repositories;
        this.mapper = mapper;
    }

    private String ref(WorkspaceContext context) {
        return "refs/administration/fim/" + StableIdentityHash.sha256(mapper.writeValueAsString(
                Arrays.asList(context.repositoryId(), context.workspaceId(), context.currentBranch())));
    }

    private ObjectId current(DslGitRepository storage, WorkspaceContext context) throws IOException {
        var ref = storage.readFreshRef(ref(context));
        return ref == null ? ObjectId.zeroId() : ref.getObjectId();
    }

    public String head(WorkspaceContext context) throws IOException {
        return current(repositories.resolveRepository(context), context).name();
    }

    /** Recent source editions for interactive selection, newest first. Exact older pins remain readable. */
    public List<String> recent(WorkspaceContext context) throws IOException {
        var storage = repositories.resolveRepository(context);
        var head = current(storage, context);
        if (head.equals(ObjectId.zeroId())) return List.of();
        try (var walk = new RevWalk(storage.getGitRepository())) {
            var revisions = new ArrayList<String>();
            var commit = walk.parseCommit(head);
            while (commit != null && revisions.size() < 50) {
                revisions.add(commit.name());
                commit = commit.getParentCount() == 0 ? null : walk.parseCommit(commit.getParent(0));
            }
            return List.copyOf(revisions);
        }
    }

    public Snapshot read(String revision, WorkspaceContext context) throws IOException {
        if (revision == null || !ObjectId.isId(revision)) throw unavailable();
        var storage = repositories.resolveRepository(context);
        var head = current(storage, context);
        if (head.equals(ObjectId.zeroId())) throw unavailable();
        var selected = ObjectId.fromString(revision);
        try (var walk = new RevWalk(storage.getGitRepository())) {
            if (!head.equals(selected) && !walk.isMergedInto(walk.parseCommit(selected), walk.parseCommit(head)))
                throw unavailable();
            storage.verifySnapshot(revision);
            var cached = snapshots.get(revision);
            if (cached != null) return cached;
            var commit = walk.parseCommit(selected);
            try (var path = TreeWalk.forPath(storage.getGitRepository(), INDEX, commit.getTree())) {
                if (path == null) throw unavailable();
                var snapshot = mapper.readValue(storage.getGitRepository().open(path.getObjectId(0), Constants.OBJ_BLOB)
                        .getBytes(MAX_INDEX_BYTES), Snapshot.class);
                snapshots.put(revision,snapshot);
                return snapshot;
            }
        } catch (org.eclipse.jgit.errors.MissingObjectException | org.eclipse.jgit.errors.IncorrectObjectTypeException absent) {
            throw unavailable();
        }
    }

    public String importFim(String expectedHead, byte[] raw, WorkspaceContext context) throws IOException {
        if (expectedHead == null || !ObjectId.isId(expectedHead)) throw new IllegalArgumentException("Exact expected catalogue head required");
        if (raw.length > FimServiceImporter.MAX_BYTES) throw new IllegalArgumentException("FIM file too large");
        String digest = CatalogueSourceBytes.read(new ByteArrayInputStream(raw)).sha256();
        var incoming = FimServiceImporter.parse(mapper, raw, digest);
        var storage = repositories.resolveRepository(context);
        var repo = storage.getGitRepository();
        var head = current(storage, context);
        var entries = new TreeMap<String, Source>();
        if (!head.equals(ObjectId.zeroId())) {
            var previous = read(head.name(), context);
            if (previous.uploadSha256().equals(digest)) {
                if (head.name().equals(expectedHead)) return head.name();
                // A network retry may repeat exactly the command that installed this head.
                try (var walk = new RevWalk(repo)) {
                    var commit = walk.parseCommit(head);
                    var parent = commit.getParentCount() == 0 ? ObjectId.zeroId() : commit.getParent(0).getId();
                    if (parent.name().equals(expectedHead)) return head.name();
                }
                throw conflict();
            }
            previous.sources().forEach(source -> entries.put(source.scheme() + "/" + source.externalId(), source));
        }
        if (!head.name().equals(expectedHead)) throw conflict();
        for (var source : incoming) {
            var prior = entries.put(source.scheme() + "/" + source.externalId(), source);
            if (prior != null && prior.version() != null && (source.version() == null ||
                    older(source,prior)))
                throw new IllegalArgumentException("The import contains an older FIM record for " + source.externalId());
        }
        if (entries.size() > 1000) throw new IllegalArgumentException("The FIM catalogue is limited to 1000 services");
        var index = mapper.writeValueAsBytes(new Snapshot(digest, List.copyOf(entries.values())));
        if (index.length > MAX_INDEX_BYTES) throw new IllegalArgumentException("FIM catalogue too large");
        try (var objects = repo.newObjectInserter()) {
            var tree = new TreeFormatter();
            tree.append(INDEX, FileMode.REGULAR_FILE, objects.insert(Constants.OBJ_BLOB, index));
            tree.append(RAW, FileMode.REGULAR_FILE, objects.insert(Constants.OBJ_BLOB, raw));
            var commit = new CommitBuilder();
            commit.setTreeId(objects.insert(tree));
            if (!head.equals(ObjectId.zeroId())) commit.setParentId(head);
            var author = new PersonIdent(context.username(), "fim-import@localhost");
            commit.setAuthor(author);
            commit.setCommitter(author);
            commit.setMessage("Import FIM service metadata " + digest);
            String ref = ref(context);
            storage.signCommit(commit, ref);
            var saved = objects.insert(commit);
            objects.flush();
            var update = repo.updateRef(ref);
            update.setExpectedOldObjectId(head);
            update.setNewObjectId(saved);
            var result = update.update();
            if (result != RefUpdate.Result.NEW && result != RefUpdate.Result.FAST_FORWARD) throw conflict();
            return saved.name();
        }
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
    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown FIM revision in the selected source");
    }
}
