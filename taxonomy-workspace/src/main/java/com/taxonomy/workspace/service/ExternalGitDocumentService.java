package com.taxonomy.workspace.service;

import com.taxonomy.backup.PortableGitPaths;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.workspace.model.SystemRepository;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.Repository;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * Read one explicitly selected GitHub blob without importing Git history, changing
 * topology, publishing refs, or writing to either the remote or the local workspace.
 */
@Service
public class ExternalGitDocumentService {
    public static final int MAX_DOCUMENT_BYTES = 4 * 1024 * 1024;
    private static final int MAX_METADATA_BYTES = 1024 * 1024;
    private static final Duration OPERATION_TIMEOUT = Duration.ofSeconds(45);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private final SystemRepositoryService repositories;
    private final RepositoryMembershipService memberships;
    private final ExternalGitCredentials credentials;
    private final GitHubDocumentHttpClient http;
    private final ObjectMapper json;

    public ExternalGitDocumentService(SystemRepositoryService repositories,
                                      RepositoryMembershipService memberships,
                                      ExternalGitCredentials credentials,
                                      GitHubDocumentHttpClient http,
                                      ObjectMapper json) {
        this.repositories = repositories;
        this.memberships = memberships;
        this.credentials = credentials;
        this.http = http;
        this.json = json;
    }

    public Preview preview(Selection selection, String actor) {
        if (selection == null || selection.repositoryId() == null || selection.repositoryId().isBlank())
            throw invalid("Select a local architecture repository before opening a GitHub document.");
        SystemRepository local = selectedRepository(selection.repositoryId(), actor);
        GitHubRepository remote = GitHubRepository.parse(selection.remoteUrl());
        String ref = requireRef(selection.ref());
        String path = requirePath(selection.path());
        boolean authenticated = credentials.isConfigured(local.getRepositoryId(), local.isPrimaryRepo());
        if (authenticated) requireCredentialBinding(local, remote);
        var read = new Read(local, remote, System.nanoTime() + OPERATION_TIMEOUT.toNanos());
        String commit = resolveCommit(read, ref);
        JsonNode commitMetadata = read.json("/git/commits/" + commit, false);
        if (!commit.equals(sha(commitMetadata.path("sha")))) throw invalidResponse();
        String tree = sha(commitMetadata.path("tree").path("sha"));
        String[] segments = path.split("/");
        JsonNode entry = null;
        for (int index = 0; index < segments.length; index++) {
            JsonNode metadata = read.json("/git/trees/" + tree, false);
            if (!tree.equals(sha(metadata.path("sha"))) || metadata.path("truncated").asBoolean()
                    || !metadata.path("tree").isArray()) throw invalidResponse();
            entry = null;
            for (JsonNode candidate : metadata.path("tree")) {
                if (segments[index].equals(candidate.path("path").asText())) {
                    if (entry != null) throw invalidResponse();
                    entry = candidate;
                }
            }
            if (entry == null) throw notFound();
            boolean directory = index < segments.length - 1;
            String mode = entry.path("mode").asText();
            String type = entry.path("type").asText();
            if (directory) {
                if (!"040000".equals(mode) || !"tree".equals(type)) throw unsupported();
                tree = sha(entry.path("sha"));
            } else if (!("100644".equals(mode) || "100755".equals(mode)) || !"blob".equals(type)) {
                throw unsupported();
            }
        }
        if (entry == null || !entry.path("size").isIntegralNumber() || !entry.path("size").canConvertToLong()
                || entry.path("size").asLong() < 0)
            throw invalidResponse();
        long length = entry.path("size").asLong();
        if (length > MAX_DOCUMENT_BYTES) throw tooLarge();
        String blobId = sha(entry.path("sha"));
        byte[] blob = read.body("/git/blobs/" + blobId, "application/vnd.github.raw+json",
                MAX_DOCUMENT_BYTES, false);
        if (blob.length != length || !blobId.equals(new ObjectInserter.Formatter().idFor(Constants.OBJ_BLOB, blob).name()))
            throw invalidResponse();
        String dsl = utf8(blob);
        selectedRepository(selection.repositoryId(), actor);
        // The exact source is returned for the existing editor/validation flow. Parsing is
        // deliberately not a claim that this external document is an accepted architecture.
        return new Preview(dsl, remote.url(), ref, path, commit, StableIdentityHash.sha256(dsl),
                authenticated, blob.length);
    }

    private SystemRepository selectedRepository(String repositoryId, String actor) {
        SystemRepository local;
        try { local = repositories.getRepository(repositoryId); }
        catch (IllegalArgumentException absent) { throw localNotFound(); }
        // Reading with a repository's deployment secret is a maintenance capability, even
        // if its architecture catalogue is public. There is no implicit primary fallback.
        if (local == null || !memberships.canMaintain(local, actor)) throw localNotFound();
        return local;
    }

    private void requireCredentialBinding(SystemRepository local, GitHubRepository requested) {
        String binding = credentials.documentRemoteUrl(local.getRepositoryId());
        if (binding == null || binding.isBlank()) binding = local.getExternalUrl();
        if (binding == null || binding.isBlank()) throw new ExternalDocumentProblem(400, "CREDENTIAL_BINDING_REQUIRED",
                "Bind this repository's GitHub credential to its document repository URL in deployment configuration.");
        GitHubRepository allowed;
        try { allowed = GitHubRepository.parse(binding); }
        catch (ExternalDocumentProblem invalid) {
            throw new ExternalDocumentProblem(400, "CREDENTIAL_BINDING_REQUIRED",
                    "The deployment credential needs a valid GitHub document repository URL binding.");
        }
        if (!allowed.equals(requested)) throw new ExternalDocumentProblem(403, "CREDENTIAL_SCOPE_MISMATCH",
                "This repository's credential is not authorized for the requested GitHub repository.");
    }

    private String resolveCommit(Read read, String ref) {
        if (ObjectId.isId(ref)) return ref.toLowerCase(Locale.ROOT);
        JsonNode selected;
        if (ref.startsWith("refs/")) {
            selected = read.json("/git/ref/" + encode(ref.substring("refs/".length())), false);
        } else {
            JsonNode branch = read.json("/git/ref/heads/" + encode(ref), true);
            JsonNode tag = read.json("/git/ref/tags/" + encode(ref), true);
            if (branch != null && tag != null) throw new ExternalDocumentProblem(409, "AMBIGUOUS_REF",
                    "Both a branch and tag have that name. Select refs/heads/... or refs/tags/... explicitly.");
            selected = branch == null ? tag : branch;
            if (selected == null) throw notFound();
        }
        JsonNode target = selected.path("object");
        for (int depth = 0; depth < 8; depth++) {
            String object = sha(target.path("sha"));
            String type = target.path("type").asText();
            if ("commit".equals(type)) return object;
            if (!"tag".equals(type)) throw unsupported();
            target = read.json("/git/tags/" + object, false).path("object");
        }
        throw unsupported();
    }

    static String requireRef(String ref) {
        if (ref == null || ref.isBlank() || ref.length() > 255) throw invalid("Select a Git branch, tag, or full commit SHA.");
        if (ObjectId.isId(ref)) return ref;
        boolean qualified = ref.startsWith("refs/heads/") || ref.startsWith("refs/tags/");
        if (ref.startsWith("refs/") && !qualified || !Repository.isValidRefName(qualified ? ref : "refs/heads/" + ref))
            throw invalid("Select a valid branch, tag, or full commit SHA; revision expressions are not supported.");
        return ref;
    }

    static String requirePath(String path) {
        try {
            if (path == null || path.length() > 1024 || path.split("/", -1).length > 16
                    || !path.endsWith(".taxdsl")) throw new IllegalArgumentException();
            return PortableGitPaths.requireFile(path);
        } catch (IllegalArgumentException invalid) {
            throw invalid("Select a relative .taxdsl file path without traversal, reserved names, or empty segments.");
        }
    }

    private static String utf8(byte[] bytes) {
        try {
            String content = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            if (content.isBlank() || content.indexOf('\0') >= 0) throw unsupported();
            return content;
        } catch (CharacterCodingException invalid) { throw unsupported(); }
    }

    private final class Read {
        private final SystemRepository local;
        private final GitHubRepository remote;
        private final long deadline;

        private Read(SystemRepository local, GitHubRepository remote, long deadline) {
            this.local = local; this.remote = remote; this.deadline = deadline;
        }

        private JsonNode json(String suffix, boolean optional) {
            byte[] body = body(suffix, "application/vnd.github+json", MAX_METADATA_BYTES, optional);
            if (body == null) return null;
            try {
                JsonNode result = json.readTree(body);
                if (result == null || !result.isObject()) throw invalidResponse();
                return result;
            } catch (ExternalDocumentProblem safe) { throw safe; }
            catch (RuntimeException invalid) { throw invalidResponse(); }
        }

        private byte[] body(String suffix, String accept, int limit, boolean optional) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw new ExternalDocumentProblem(504, "REMOTE_TIMEOUT", "The GitHub document request timed out.");
            var request = HttpRequest.newBuilder(URI.create("https://api.github.com/repos/" + remote.owner() + "/" + remote.name() + suffix))
                    .timeout(Duration.ofNanos(Math.min(remaining, REQUEST_TIMEOUT.toNanos())))
                    .header("Accept", accept).header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Taxonomy-Architecture-Document-Preview").GET();
            try { credentials.configureGitHub(request, local.getRepositoryId(), local.isPrimaryRepo()); }
            catch (IllegalArgumentException invalid) {
                throw new ExternalDocumentProblem(400, "CREDENTIAL_BINDING_REQUIRED", "The GitHub deployment credential is invalid.");
            }
            var response = http.get(request.build(), limit);
            if (response.status() == 404 && optional) return null;
            if (response.status() == 404) throw notFound();
            if (response.status() == 429 || response.status() == 403
                    && (response.headers().firstValue("Retry-After").isPresent()
                    || response.headers().firstValue("X-RateLimit-Remaining").filter("0"::equals).isPresent()))
                throw new ExternalDocumentProblem(429, "REMOTE_RATE_LIMITED", "GitHub's request limit was reached. Try again later.");
            if (response.status() == 401 || response.status() == 403)
                throw new ExternalDocumentProblem(403, "REMOTE_ACCESS_DENIED", "GitHub denied access. Check the repository-scoped read credential.");
            if (response.status() != 200)
                throw new ExternalDocumentProblem(502, "REMOTE_UNAVAILABLE", "GitHub did not return the selected document. Redirects are not followed.");
            if (response.body().length > limit) throw tooLarge();
            return response.body();
        }
    }

    static record GitHubRepository(String owner, String name) {
        static GitHubRepository parse(String value) {
            try {
                URI uri = URI.create(value == null ? "" : value.strip());
                if (!"https".equalsIgnoreCase(uri.getScheme()) || !"github.com".equalsIgnoreCase(uri.getHost())
                        || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                        || uri.getPort() != -1 && uri.getPort() != 443) throw new IllegalArgumentException();
                String[] parts = uri.getRawPath().split("/", -1);
                if (parts.length == 4 && parts[3].isEmpty()) parts = java.util.Arrays.copyOf(parts, 3);
                if (parts.length != 3 || !parts[1].matches("[A-Za-z0-9][A-Za-z0-9-]{0,38}")
                        || !parts[2].matches("[A-Za-z0-9_.-]{1,100}")) throw new IllegalArgumentException();
                String name = parts[2].replaceFirst("(?i)\\.git$", "");
                if (name.isEmpty() || name.equals(".") || name.equals("..")) throw new IllegalArgumentException();
                return new GitHubRepository(parts[1].toLowerCase(Locale.ROOT), name.toLowerCase(Locale.ROOT));
            } catch (IllegalArgumentException invalid) {
                throw invalid("Use a credential-free HTTPS GitHub repository URL with owner and repository name.");
            }
        }
        String url() { return "https://github.com/" + owner + "/" + name; }
    }

    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"); }
    private static String sha(JsonNode value) {
        if (!value.isTextual() || !ObjectId.isId(value.asText())) throw invalidResponse();
        return value.asText().toLowerCase(Locale.ROOT);
    }
    private static ExternalDocumentProblem invalid(String message) { return new ExternalDocumentProblem(400, "INVALID_SELECTION", message); }
    private static ExternalDocumentProblem localNotFound() { return new ExternalDocumentProblem(404, "REPOSITORY_NOT_FOUND", "The selected local repository is unavailable or requires OWNER or MAINTAINER access."); }
    private static ExternalDocumentProblem notFound() { return new ExternalDocumentProblem(404, "REMOTE_NOT_FOUND", "The GitHub repository, ref, or file is unavailable. Private repositories require a scoped read credential."); }
    private static ExternalDocumentProblem unsupported() { return new ExternalDocumentProblem(422, "UNSUPPORTED_DOCUMENT", "Select a regular, nonempty UTF-8 architecture DSL file; symlinks and submodules are not supported."); }
    private static ExternalDocumentProblem invalidResponse() { return new ExternalDocumentProblem(502, "REMOTE_RESPONSE_INVALID", "GitHub returned incomplete or invalid document metadata."); }
    private static ExternalDocumentProblem tooLarge() { return new ExternalDocumentProblem(413, "DOCUMENT_TOO_LARGE", "The architecture DSL exceeds the 4 MiB preview limit."); }

    public record Selection(String repositoryId, String remoteUrl, String ref, String path) { }
    public record Preview(String dsl, String remoteUrl, String ref, String path, String resolvedCommit,
                          String sha256, boolean credentialConfigured, int bytes) { }
}
