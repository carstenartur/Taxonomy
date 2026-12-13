package com.taxonomy.workspace.service;

import com.taxonomy.workspace.model.RepositoryTopologyMode;
import com.taxonomy.workspace.model.SystemRepository;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectInserter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/** Synthetic public fixtures only; no external network, provider calls, or local Git mutation. */
class ExternalGitDocumentServiceTest {
    private static final String COMMIT = "c".repeat(40);
    private static final String ROOT_TREE = "a".repeat(40);
    private static final String DIRECTORY_TREE = "b".repeat(40);
    private static final String TAG = "d".repeat(40);
    private static final String DSL = "meta {\n  namespace: \"fixture\";\n}\nrequirement REQ-DEMO {\n  text: \"Example requirement\";\n}\n";
    private static final String PREFIX = "/repos/example/architecture-fixture";
    private final ObjectMapper json = new ObjectMapper();
    private SystemRepositoryService repositories;
    private RepositoryMembershipService memberships;
    private GitHubDocumentHttpClient http;
    private SystemRepository local;
    private MockEnvironment environment;
    private ExternalGitDocumentService service;
    private Map<String, GitHubDocumentHttpClient.Response> responses;
    private List<HttpRequest> requests;

    @BeforeEach
    void setUp() {
        repositories = mock(SystemRepositoryService.class);
        memberships = mock(RepositoryMembershipService.class);
        http = mock(GitHubDocumentHttpClient.class);
        local = new SystemRepository();
        local.setRepositoryId("local-fixture");
        local.setTopologyMode(RepositoryTopologyMode.INTERNAL_SHARED);
        when(repositories.getRepository("local-fixture")).thenReturn(local);
        when(memberships.canMaintain(local, "alice")).thenReturn(true);
        environment = new MockEnvironment();
        responses = new HashMap<>();
        requests = new ArrayList<>();
        when(http.get(any(), anyInt())).thenAnswer(call -> {
            HttpRequest request = call.getArgument(0);
            requests.add(request);
            assertThat(request.uri().getHost()).isEqualTo("api.github.com");
            assertThat(request.uri().getScheme()).isEqualTo("https");
            assertThat(request.method()).isEqualTo("GET");
            var response = responses.get(request.uri().getRawPath());
            if (response == null) throw new AssertionError("Unexpected fixture request: " + request.uri().getRawPath());
            return response;
        });
        service = service(new ExternalGitCredentials("oauth2", "", environment));
        fixture(DSL.getBytes(StandardCharsets.UTF_8), "100644");
        respond("/git/ref/heads/main", Map.of("object", Map.of("type", "commit", "sha", COMMIT)));
        responses.put(PREFIX + "/git/ref/tags/main", response(404, "unavailable".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void readsOnlyChosenSubdirectoryAtAnImmutableCommitAndLeavesTopologyAndOtherFilesUntouched() {
        var result = service.preview(selection("main", "architecture/architecture.taxdsl"), "alice");

        assertThat(result.dsl()).isEqualTo(DSL);
        assertThat(result.resolvedCommit()).isEqualTo(COMMIT);
        assertThat(result.path()).isEqualTo("architecture/architecture.taxdsl");
        assertThat(result.bytes()).isEqualTo(DSL.getBytes(StandardCharsets.UTF_8).length);
        assertThat(result.sha256()).isEqualTo(com.taxonomy.identity.StableIdentityHash.sha256(DSL));
        assertThat(result.credentialConfigured()).isFalse();
        assertThat(requests).hasSize(6).allSatisfy(request -> {
            assertThat(request.headers().firstValue("Authorization")).isEmpty();
            assertThat(request.uri().getRawQuery()).isNull();
        });
        assertThat(local.getTopologyMode()).isEqualTo(RepositoryTopologyMode.INTERNAL_SHARED);
        assertThat(local.getExternalUrl()).isNull();
        verify(repositories, times(2)).getRepository("local-fixture");
        verifyNoMoreInteractions(repositories);
    }

    @Test
    void usesFullShaWithoutConsultingMovingBranches() {
        service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice");
        assertThat(requests).hasSize(4).noneMatch(request -> request.uri().getPath().contains("/git/ref/"));
    }

    @Test
    void explicitSlashBranchAndAnnotatedTagAreResolvedWithoutRevisionExpressions() {
        respond("/git/ref/heads%2Ffeature%2Fexample", Map.of("object", Map.of("type", "commit", "sha", COMMIT)));
        assertThat(service.preview(selection("refs/heads/feature/example", "architecture/architecture.taxdsl"), "alice")
                .resolvedCommit()).isEqualTo(COMMIT);
        respond("/git/ref/tags%2Fv1", Map.of("object", Map.of("type", "tag", "sha", TAG)));
        respond("/git/tags/" + TAG, Map.of("object", Map.of("type", "commit", "sha", COMMIT)));
        assertThat(service.preview(selection("refs/tags/v1", "architecture/architecture.taxdsl"), "alice")
                .resolvedCommit()).isEqualTo(COMMIT);
    }

    @Test
    void refusesAmbiguousBareBranchAndTagNames() {
        respond("/git/ref/tags/main", Map.of("object", Map.of("type", "commit", "sha", COMMIT)));
        problem(() -> service.preview(selection("main", "architecture/architecture.taxdsl"), "alice"), "AMBIGUOUS_REF");
        assertThat(requests).hasSize(2);
    }

    @Test
    void repositoryScopedCredentialRequiresMatchingTargetAndNeverAppearsInResult() {
        environment.withProperty("taxonomy.dsl.git.remotes.local-fixture.token", "fixture-read-token")
                .withProperty("taxonomy.dsl.git.remotes.local-fixture.url", "https://GitHub.com/Example/Architecture-Fixture.git");
        var result = service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice");
        assertThat(result.credentialConfigured()).isTrue();
        assertThat(result.toString()).doesNotContain("fixture-read-token");
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.headers().firstValue("Authorization")).contains("Bearer fixture-read-token");
            assertThat(request.uri().toString()).doesNotContain("fixture-read-token");
        });
    }

    @Test
    void unboundOrMismatchedSecretNeverReachesNetwork() {
        environment.withProperty("taxonomy.dsl.git.remotes.local-fixture.token", "fixture-read-token");
        problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), "CREDENTIAL_BINDING_REQUIRED");
        environment.withProperty("taxonomy.dsl.git.remotes.local-fixture.url", "https://github.com/example/other");
        problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), "CREDENTIAL_SCOPE_MISMATCH");
        verifyNoInteractions(http);
    }

    @Test
    void existingRemoteBindingDoesNotEnableWholeRepositorySync() {
        environment.withProperty("taxonomy.dsl.git.remotes.local-fixture.token", "fixture-read-token");
        local.setExternalUrl("https://github.com/example/architecture-fixture.git");
        assertThat(service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice").credentialConfigured()).isTrue();
        assertThat(local.getTopologyMode()).isEqualTo(RepositoryTopologyMode.INTERNAL_SHARED);
        verify(repositories, never()).save(any());
    }

    @Test
    void globalPrimaryCredentialIsNeverReusedForASecondaryRepository() {
        service = service(new ExternalGitCredentials("oauth2", "fixture-global-token", environment));
        assertThat(service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice").credentialConfigured()).isFalse();
        assertThat(requests).allSatisfy(request -> assertThat(request.headers().firstValue("Authorization")).isEmpty());
    }

    @Test
    void missingRepositorySelectionNeverFallsBackToPrimary() {
        problem(() -> service.preview(new ExternalGitDocumentService.Selection(null,
                "https://github.com/example/architecture-fixture", COMMIT, "architecture/architecture.taxdsl"), "alice"), "INVALID_SELECTION");
        problem(() -> service.preview(new ExternalGitDocumentService.Selection("unknown",
                "https://github.com/example/architecture-fixture", COMMIT, "architecture/architecture.taxdsl"), "alice"), "REPOSITORY_NOT_FOUND");
        verify(repositories, never()).getPrimaryRepository();
        verifyNoInteractions(http);
    }

    @Test
    void unknownUnauthorizedOrRevokedRepositoryCannotDiscloseDocument() {
        when(memberships.canMaintain(local, "alice")).thenReturn(false);
        problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), "REPOSITORY_NOT_FOUND");
        verifyNoInteractions(http);
        when(memberships.canMaintain(local, "alice")).thenReturn(true, false);
        problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), "REPOSITORY_NOT_FOUND");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"../architecture.taxdsl", "/architecture.taxdsl", "architecture//architecture.taxdsl", ".git/architecture.taxdsl",
            "architecture/../architecture.taxdsl", "architecture\\architecture.taxdsl", "architecture/%2e%2e/README.md", "README.md", "C:/architecture.taxdsl"})
    void rejectsUnsafeOrNonDslPathsBeforeNetwork(String path) {
        problem(() -> service.preview(selection(COMMIT, path), "alice"), "INVALID_SELECTION");
        verifyNoInteractions(http);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"main~1", "main^", "main..other", "refs/remotes/origin/main", "main\n", ":main", "@{1}"})
    void rejectsRevisionExpressionsAndInvalidRefsBeforeNetwork(String ref) {
        problem(() -> service.preview(selection(ref, "architecture/architecture.taxdsl"), "alice"), "INVALID_SELECTION");
        verifyNoInteractions(http);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://token@github.com/example/repo", "https://user:token@github.com/example/repo", "http://github.com/example/repo",
            "https://github.com.evil.invalid/example/repo", "https://127.0.0.1/example/repo", "https://github.com/example/repo?token=secret",
            "https://github.com/example/repo#token", "file:///example/repo", "https://github.com/example/%2e%2e", "https://github.com/example/repo/tree/main"})
    void acceptsOnlyCredentialFreeGitHubRepositoryUrls(String url) {
        problem(() -> service.preview(new ExternalGitDocumentService.Selection("local-fixture", url, COMMIT,
                "architecture/architecture.taxdsl"), "alice"), "INVALID_SELECTION");
        verifyNoInteractions(http);
    }

    @ParameterizedTest
    @ValueSource(strings = {"120000", "160000", "040000"})
    void refusesSymlinksSubmodulesAndDirectories(String mode) {
        fixture(DSL.getBytes(StandardCharsets.UTF_8), mode);
        problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), "UNSUPPORTED_DOCUMENT");
        assertThat(requests).noneMatch(request -> request.uri().getPath().contains("/git/blobs/"));
    }

    @Test
    void rejectsInvalidUtf8BlankBinaryAndInconsistentBlobBytes() {
        for (byte[] bytes : List.of(new byte[]{(byte) 0xc3, 0x28}, new byte[]{0}, new byte[]{32, 10})) {
            fixture(bytes, "100644");
            problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), "UNSUPPORTED_DOCUMENT");
        }
        fixture(DSL.getBytes(StandardCharsets.UTF_8), "100644");
        responses.put(PREFIX + "/git/blobs/" + blobId(DSL.getBytes(StandardCharsets.UTF_8)), response(200, new byte[DSL.length()]));
        problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), "REMOTE_RESPONSE_INVALID");
    }

    @Test
    void rejectsOversizeBeforeDownloadingAndRefusesIncompleteTrees() {
        respond("/git/trees/" + DIRECTORY_TREE, tree(DIRECTORY_TREE, List.of(Map.of("path", "architecture.taxdsl", "mode", "100644",
                "type", "blob", "size", ExternalGitDocumentService.MAX_DOCUMENT_BYTES + 1L, "sha", TAG))));
        problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), "DOCUMENT_TOO_LARGE");
        assertThat(requests).noneMatch(request -> request.uri().getPath().contains("/git/blobs/"));
        respond("/git/trees/" + ROOT_TREE, Map.of("sha", ROOT_TREE, "tree", List.of(), "truncated", true));
        problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), "REMOTE_RESPONSE_INVALID");
    }

    @Test
    void sanitizesGitHubDenialsRateLimitsRedirectsAndInvalidJson() {
        String path = PREFIX + "/git/commits/" + COMMIT;
        for (var entry : Map.of(401, "REMOTE_ACCESS_DENIED", 404, "REMOTE_NOT_FOUND", 302, "REMOTE_UNAVAILABLE").entrySet()) {
            responses.put(path, response(entry.getKey(), "upstream secret payload".getBytes(StandardCharsets.UTF_8)));
            problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), entry.getValue());
        }
        responses.put(path, new GitHubDocumentHttpClient.Response(403,
                HttpHeaders.of(Map.of("X-RateLimit-Remaining", List.of("0")), (a, b) -> true), new byte[0]));
        problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), "REMOTE_RATE_LIMITED");
        responses.put(path, response(200, "upstream secret payload".getBytes(StandardCharsets.UTF_8)));
        problem(() -> service.preview(selection(COMMIT, "architecture/architecture.taxdsl"), "alice"), "REMOTE_RESPONSE_INVALID");
    }

    private ExternalGitDocumentService service(ExternalGitCredentials credentials) {
        return new ExternalGitDocumentService(repositories, memberships, credentials, http, json);
    }

    private ExternalGitDocumentService.Selection selection(String ref, String path) {
        return new ExternalGitDocumentService.Selection("local-fixture", "https://github.com/example/architecture-fixture", ref, path);
    }

    private void fixture(byte[] blob, String mode) {
        String id = blobId(blob);
        respond("/git/commits/" + COMMIT, Map.of("sha", COMMIT, "tree", Map.of("sha", ROOT_TREE)));
        respond("/git/trees/" + ROOT_TREE, tree(ROOT_TREE, List.of(
                Map.of("path", "architecture", "mode", "040000", "type", "tree", "sha", DIRECTORY_TREE),
                Map.of("path", "README.md", "mode", "100644", "type", "blob", "sha", TAG, "size", 999))));
        respond("/git/trees/" + DIRECTORY_TREE, tree(DIRECTORY_TREE, List.of(Map.of("path", "architecture.taxdsl",
                "mode", mode, "type", "blob", "sha", id, "size", blob.length))));
        responses.put(PREFIX + "/git/blobs/" + id, response(200, blob));
    }

    private static Map<String, Object> tree(String sha, List<?> entries) {
        return Map.of("sha", sha, "tree", entries, "truncated", false);
    }
    private static String blobId(byte[] bytes) { return new ObjectInserter.Formatter().idFor(Constants.OBJ_BLOB, bytes).name(); }
    private void respond(String path, Object body) { responses.put(PREFIX + path, response(200, json.writeValueAsBytes(body))); }
    private static GitHubDocumentHttpClient.Response response(int status, byte[] body) {
        return new GitHubDocumentHttpClient.Response(status, HttpHeaders.of(Map.of(), (a, b) -> true), body);
    }
    private static void problem(Runnable operation, String code) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ExternalDocumentProblem.class,
                failure -> assertThat(failure.code()).isEqualTo(code)).hasMessageNotContaining("upstream secret payload");
    }
}
