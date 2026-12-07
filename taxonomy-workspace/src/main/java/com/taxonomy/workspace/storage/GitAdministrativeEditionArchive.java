package com.taxonomy.workspace.storage;

import com.taxonomy.dto.AdministrativeEditionArchive;
import com.taxonomy.dto.AdministrativeSourceLookup.Scope;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.workspace.service.WorkspaceContext;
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
public class GitAdministrativeEditionArchive implements AdministrativeEditionArchive {
    private final DslGitRepositoryFactory repositories;
    private final ObjectMapper mapper;
    // Cache only immutable parsed content. Every read still checks current repository/ref reachability.
    private final Map<String,Edition> snapshots = Collections.synchronizedMap(new LinkedHashMap<>(16,0.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String,Edition> oldest) { return size() > 8; }
    });
    private static final String INDEX = "catalogue.json";
    private static final int MAX_INDEX_BYTES = 4 * 1024 * 1024;
    public GitAdministrativeEditionArchive(DslGitRepositoryFactory repositories, ObjectMapper mapper) {
        this.repositories = repositories;
        this.mapper = mapper;
    }

    private DslGitRepository repository(Scope scope) {
        return repositories.resolveRepository(new WorkspaceContext(scope.username(), scope.workspaceId(),
                scope.currentBranch(), scope.repositoryId()));
    }

    private String ref(Scope context) {
        return "refs/administration/fim/" + StableIdentityHash.sha256(mapper.writeValueAsString(
                Arrays.asList(context.repositoryId(), context.workspaceId(), context.currentBranch())));
    }

    private ObjectId current(DslGitRepository storage, Scope context) throws IOException {
        var ref = storage.readFreshRef(ref(context));
        return ref == null ? ObjectId.zeroId() : ref.getObjectId();
    }

    public String head(Scope context) throws IOException {
        return current(repository(context), context).name();
    }

    /** Recent source editions for interactive selection, newest first. Exact older pins remain readable. */
    public List<String> recent(Scope context) throws IOException {
        var storage = repository(context);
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

    public Edition read(String revision, Scope context) throws IOException {
        if (revision == null || !ObjectId.isId(revision)) throw unavailable();
        var storage = repository(context);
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
                String previous = commit.getParentCount() == 0 ? ObjectId.zeroId().name() : commit.getParent(0).name();
                var edition = new Edition(previous, snapshot);
                snapshots.put(revision, edition);
                return edition;
            }
        } catch (org.eclipse.jgit.errors.MissingObjectException | org.eclipse.jgit.errors.IncorrectObjectTypeException absent) {
            throw unavailable();
        }
    }

    @Override
    public String append(String expectedHead, byte[] raw, Snapshot snapshot, Scope context) throws IOException {
        var storage = repository(context);
        var repo = storage.getGitRepository();
        var head = ObjectId.fromString(expectedHead);
        var index = mapper.writeValueAsBytes(snapshot);
        if (index.length > MAX_INDEX_BYTES) throw new IllegalArgumentException("Administrative catalogue too large");
        try (var objects = repo.newObjectInserter()) {
            var tree = new TreeFormatter();
            tree.append(INDEX, FileMode.REGULAR_FILE, objects.insert(Constants.OBJ_BLOB, index));
            var eira = snapshot.uploadFormat() == AdministrativeEditionArchive.UploadFormat.EIRA_XML;
            tree.append(eira ? "eira.xml" : "fim.json", FileMode.REGULAR_FILE, objects.insert(Constants.OBJ_BLOB, raw));
            var commit = new CommitBuilder();
            commit.setTreeId(objects.insert(tree));
            if (!head.equals(ObjectId.zeroId())) commit.setParentId(head);
            var author = new PersonIdent(context.username(), "catalogue-import@localhost");
            commit.setAuthor(author);
            commit.setCommitter(author);
            commit.setMessage("Import " + snapshot.uploadFormat() + " reference metadata " + snapshot.uploadSha256());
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

    private static ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "The administrative catalogue head changed");
    }
    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown administrative revision in the selected source");
    }
}
