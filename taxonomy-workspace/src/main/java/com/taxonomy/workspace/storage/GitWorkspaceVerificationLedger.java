package com.taxonomy.workspace.storage;

import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.RepositoryScope;
import com.taxonomy.workspace.service.WorkspaceDslReadPort;
import com.taxonomy.workspace.service.WorkspaceVerificationLedger;
import com.taxonomy.workspace.service.WorkspaceVerificationAccess;
import org.eclipse.jgit.errors.IncorrectObjectTypeException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.TagBuilder;
import org.eclipse.jgit.revwalk.RevWalk;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/** Private immutable Git refs pin the tested commit independently of model branch history. */
@Component
public class GitWorkspaceVerificationLedger implements WorkspaceVerificationLedger {
    private static final String NAMESPACE = "refs/taxonomy/verification/";
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");
    private static final int MAX_ENTRIES_PER_SUBJECT = 1024;
    // JSON string escaping can expand each byte to six, with space for the tag and envelope.
    private static final long MAX_TAG_BYTES = 6L * MAX_PAYLOAD_BYTES + 4096;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final DslGitRepositoryFactory repositories;

    private final WorkspaceVerificationAccess access;
    private final int entryLimit;

    @org.springframework.beans.factory.annotation.Autowired
    public GitWorkspaceVerificationLedger(DslGitRepositoryFactory repositories, WorkspaceVerificationAccess access) {
        this(repositories, access, MAX_ENTRIES_PER_SUBJECT);
    }

    GitWorkspaceVerificationLedger(DslGitRepositoryFactory repositories, WorkspaceVerificationAccess access, int entryLimit) {
        this.entryLimit = entryLimit;
        this.access = Objects.requireNonNull(access);
        this.repositories = Objects.requireNonNull(repositories);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = IOException.class)
    public Entry append(RepositoryContext context, String subject, String checkpoint, String payload) throws IOException {
        Objects.requireNonNull(context, "context");
        if (context.scope() != RepositoryScope.WORKSPACE) {
            throw new IllegalStateException("A writable workspace is required to record verification evidence");
        }
        String branchKey = StableIdentityHash.sha256(context.branch());
        String prefix = prefix(branchKey, subject);
        String commit = WorkspaceDslReadPort.normalizeCommitId(checkpoint);
        String actor = context.username();
        requireActor(actor);
        requirePayload(payload);
        String id = identity(branchKey, subject, commit, actor, payload);
        // A fresh transaction acquires the same database fences on every application instance.
        // Hold them across the refreshed quota check and the expected-absent Git ref update.
        Runnable requireCurrentActor = access.lockForAppend(context);
        var storage = repositories.resolveRepository(context);
        var repository = storage.getGitRepository();
        synchronized (repository) {
            requireReachable(storage, context.branch(), commit);
            String refName = prefix + id;
            Ref existing = storage.readFreshRef(refName);
            if (existing != null) {
                requireCurrentActor.run();
                return read(repository, existing, branchKey, subject);
            }
            if (refs(repository, prefix).size() >= entryLimit) {
                throw new IOException("Verification evidence ledger is full for this subject");
            }
            var entry = new Entry(id, commit, actor, Instant.now(), payload);
            ObjectId tagId = insertTag(repository, entry);
            // Repeat the branch proof after writing the unattached object, before publishing its ref.
            requireReachable(storage, context.branch(), commit);
            var update = repository.updateRef(refName, true);
            update.setExpectedOldObjectId(ObjectId.zeroId());
            update.setNewObjectId(tagId);
            requireCurrentActor.run();
            if (update.update() == RefUpdate.Result.NEW) return entry;

            // An independent writer can win the expected-absent update for the same receipt.
            Ref winner = storage.readFreshRef(refName);
            if (winner == null) throw new IOException("Could not retain verification evidence");
            return read(repository, winner, branchKey, subject);
        }
    }

    @Override
    public List<Entry> list(RepositoryContext context, String subject) throws IOException {
        Objects.requireNonNull(context, "context");
        requireSubject(subject);
        if (context.scope() != RepositoryScope.WORKSPACE) return List.of();
        String branchKey = StableIdentityHash.sha256(context.branch());
        var repository = repositories.resolveRepository(context).getGitRepository();
        var evidence = new ArrayList<Entry>();
        for (Ref ref : refs(repository, prefix(branchKey, subject))) {
            evidence.add(read(repository, ref, branchKey, subject));
        }
        evidence.sort(Comparator.comparing(Entry::recordedAt).thenComparing(Entry::id));
        return List.copyOf(evidence);
    }

    private static String prefix(String branchKey, String subject) {
        requireSubject(subject);
        // Physical repository selection provides the workspace boundary. A restored copy can have new application IDs.
        return NAMESPACE + branchKey + "/" + subject + "/";
    }

    private static void requireSubject(String subject) {
        if (subject == null || !DIGEST.matcher(subject).matches()) {
            throw new IllegalArgumentException("Verification subject must be a SHA-256 digest");
        }
    }

    private static void requireActor(String actor) {
        if (actor == null || actor.isBlank() || actor.length() > 255 || actor.chars().anyMatch(Character::isISOControl)
                || !StandardCharsets.UTF_8.newEncoder().canEncode(actor)) {
            throw new IllegalArgumentException("Verification actor is invalid");
        }
    }

    private static void requirePayload(String payload) {
        if (payload == null || payload.isBlank() || payload.length() > MAX_PAYLOAD_BYTES
                || !StandardCharsets.UTF_8.newEncoder().canEncode(payload)
                || payload.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Verification evidence payload is empty or too large");
        }
    }

    private static String identity(String branchKey, String subject, String commit, String actor, String payload) {
        return StableIdentityHash.sha256(branchKey + "\0" + subject + "\0" + commit + "\0" + actor + "\0" + payload);
    }

    private static List<Ref> refs(Repository repository, String prefix) throws IOException {
        synchronized (repository) {
            repository.scanForRepoChanges();
            return repository.getRefDatabase().getRefsByPrefix(prefix);
        }
    }

    private static void requireReachable(DslGitRepository storage, String branch, String checkpoint) throws IOException {
        String refName = Constants.R_HEADS + branch;
        if (!Repository.isValidRefName(refName)) throw new IllegalArgumentException("Verification branch is invalid");
        Ref head = storage.readFreshRef(refName);
        if (head != null && !head.isSymbolic() && head.getObjectId() != null) {
            try (var walk = new RevWalk(storage.getGitRepository())) {
                var target = walk.parseCommit(ObjectId.fromString(checkpoint));
                var tip = walk.parseCommit(head.getObjectId());
                if (target.name().equals(checkpoint) && tip.equals(head.getObjectId()) && walk.isMergedInto(target, tip)) return;
            } catch (MissingObjectException | IncorrectObjectTypeException unavailable) {
                // Report the same selection failure for missing, non-commit and unrelated IDs.
            }
        }
        throw new IllegalArgumentException("Verification checkpoint is not reachable in the selected branch");
    }

    private static ObjectId insertTag(Repository repository, Entry entry) throws IOException {
        try (var inserter = repository.newObjectInserter()) {
            var tag = new TagBuilder();
            tag.setTag(entry.id());
            tag.setTagger(new PersonIdent("Taxonomy verification", "evidence@taxonomy.local", entry.recordedAt(), ZoneOffset.UTC));
            tag.setObjectId(ObjectId.fromString(entry.checkpoint()), Constants.OBJ_COMMIT);
            tag.setMessage(JSON.writeValueAsString(new Envelope(1, entry.actor(), entry.recordedAt().toString(), entry.payload())));
            ObjectId object = inserter.insert(tag);
            inserter.flush();
            return object;
        }
    }

    private static Entry read(Repository repository, Ref ref, String branchKey, String subject) throws IOException {
        String id = ref.getName().substring(prefix(branchKey, subject).length());
        if (ref.isSymbolic() || ref.getObjectId() == null || !DIGEST.matcher(id).matches()
                || repository.open(ref.getObjectId(), Constants.OBJ_TAG).getSize() > MAX_TAG_BYTES) {
            throw new IOException("Invalid verification evidence ref");
        }
        try (var walk = new RevWalk(repository)) {
            var tag = walk.parseTag(ref.getObjectId());
            if (!id.equals(tag.getTagName()) || tag.getObject().getType() != Constants.OBJ_COMMIT) {
                throw new IOException("Invalid verification evidence binding");
            }
            var target = walk.parseCommit(tag.getObject());
            String checkpoint = target.name();
            var envelope = JSON.readValue(tag.getFullMessage(), Envelope.class);
            requireActor(envelope.actor());
            requirePayload(envelope.payload());
            Instant time = Instant.parse(envelope.recordedAt());
            if (envelope.version() != 1 || !target.equals(tag.getObject()) || tag.getTaggerIdent() == null
                    || time.getEpochSecond() != tag.getTaggerIdent().getWhenAsInstant().getEpochSecond()
                    || !id.equals(identity(branchKey, subject, checkpoint, envelope.actor(), envelope.payload()))) {
                throw new IOException("Invalid verification evidence binding");
            }
            return new Entry(id, checkpoint, envelope.actor(), time, envelope.payload());
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid verification evidence envelope", invalid);
        }
    }

    private record Envelope(int version, String actor, String recordedAt, String payload) {}
}
