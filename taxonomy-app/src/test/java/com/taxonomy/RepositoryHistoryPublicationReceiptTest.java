package com.taxonomy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Actual HTTP proves that pending history publications retain their original scope and intent. */
@Timeout(10)
class RepositoryHistoryPublicationReceiptTest {
    private static final String OPERATION = "a".repeat(64);
    private static final String SOURCE = "1".repeat(40);
    private static final String LOCAL = "2".repeat(40);
    private static final String ACTOR = "11111111-1111-4111-8111-111111111111";
    private static final String SOURCE_BRANCH = "upstream/review";
    private static final RepositoryHistoryHttpContract.Copy COPY =
            new RepositoryHistoryHttpContract.Copy("repository-one", "working-copy-one", "local/draft");

    @Test
    void followsTheAdmittedPublicationWithoutResubmittingIt() throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract()) {
            server.receipts.addAll(List.of(receipt("RETRYABLE"), receipt("RUNNING"), receipt("COMPLETED")));

            var completed = contract.publishWithEvidence(COPY, LOCAL);

            assertThat(completed.operationId()).isEqualTo(OPERATION);
            assertThat(completed.commit()).isEqualTo(LOCAL);
            server.assertRequests(1, 3);
            assertThat(server.requests.subList(0, 3)).containsExactly(
                    "GET /api/git/state", "GET /api/workspace/upstream", "POST /api/workspace/publish");
        }
    }

    @Test
    void immediateSuccessStillRequiresTheMatchingCompletedReceipt() throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract()) {
            server.initialStatus = 200;
            server.receipts.add(receipt("COMPLETED"));

            var completed = contract.publishWithEvidence(COPY, LOCAL);

            assertThat(completed.operationId()).isEqualTo(OPERATION);
            assertThat(completed.commit()).isEqualTo(LOCAL);
            server.assertRequests(1, 1);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 202})
    void retainsTheLegitimateSemanticMergeSeparatelyFromItsInputCommits(int status) throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract()) {
            String merged = "4".repeat(40);
            server.initialStatus = status;
            server.reportedCommit = merged;
            var completed = receipt("COMPLETED");
            completed.put("preparedCommit", merged); completed.put("resultCommit", merged);
            server.receipts.add(completed);

            assertThat(contract.publishWithEvidence(COPY, LOCAL).commit()).isEqualTo(merged);
            server.assertRequests(1, 1);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 202})
    void rejectsAReceiptThatChangesTheInitiallyReportedMerge(int status) throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract()) {
            server.initialStatus = status;
            server.reportedCommit = "4".repeat(40);
            server.receipts.add(receipt("COMPLETED"));

            assertThatThrownBy(() -> contract.publishWithEvidence(COPY, LOCAL))
                    .isInstanceOf(AssertionError.class).hasMessageContaining("mergeCommit");
            server.assertRequests(1, 1);
        }
    }

    @Test
    void admissionKeepsItsOwnBudgetWhileReceiptReadsRemainBounded() throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract(Duration.ofSeconds(3), Duration.ofMillis(200));
             var caller = Executors.newVirtualThreadPerTaskExecutor()) {
            server.initialStatus = 200;
            server.holdAdmission = true;
            server.receipts.add(receipt("COMPLETED"));
            var publication = caller.submit(() -> contract.publishWithEvidence(COPY, LOCAL));
            try {
                assertThat(server.admissionEntered.await(2, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> publication.get(500, TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
            } finally { server.releaseAdmission.countDown(); }
            assertThat(publication.get(2, TimeUnit.SECONDS).commit()).isEqualTo(LOCAL);
            server.assertRequests(1, 1);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMITTED", "RUNNING", "RETRYABLE"})
    void followsOnlyRecognizedPendingStates(String status) throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract()) {
            server.initialState = status;
            var pending = receipt(status);
            if (!status.equals("RETRYABLE")) {
                pending.put("preparedCommit", null);
                pending.put("resultCommit", null);
            }
            server.receipts.addAll(List.of(pending, receipt("COMPLETED")));

            assertThat(contract.publishWithEvidence(COPY, LOCAL).commit()).isEqualTo(LOCAL);
            server.assertRequests(1, 2);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "different"})
    void rejectsMissingOrDifferentOperationHeaders(String header) throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract()) {
            server.operationHeader = header.equals("missing") ? null : "b".repeat(64);
            server.receipts.add(receipt("COMPLETED"));

            assertThatThrownBy(() -> contract.publishWithEvidence(COPY, LOCAL))
                    .isInstanceOf(AssertionError.class).hasMessageContaining("operationId");
            server.assertRequests(1, 0);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"operationId", "repositoryId", "workspaceId", "branch", "sourceBranch",
            "originalActor", "workspaceOwner", "causationId", "expectedSourceCommit", "expectedLocalCommit",
            "preparedCommit", "resultCommit", "pull"})
    void rejectsChangedReceiptIdentityOrPins(String field) throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract()) {
            var changed = receipt("COMPLETED");
            changed.put(field, field.equals("pull") ? true : field.endsWith("Commit") ? "3".repeat(40) : "changed-value");
            server.receipts.addAll(List.of(receipt("RETRYABLE"), changed));

            assertThatThrownBy(() -> contract.publishWithEvidence(COPY, LOCAL))
                    .isInstanceOf(AssertionError.class).hasMessageContaining(field);
            server.assertRequests(1, 2);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"repositoryId", "workspaceId", "branch", "sourceBranch", "expectedSourceCommit", "expectedLocalCommit"})
    void validatesTheFirstReceiptAgainstTheObservedIntent(String field) throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract()) {
            var wrong = receipt("COMPLETED");
            wrong.put(field, field.endsWith("Commit") ? "3".repeat(40) : "another-scope");
            server.receipts.add(wrong);

            assertThatThrownBy(() -> contract.publishWithEvidence(COPY, LOCAL))
                    .isInstanceOf(AssertionError.class).hasMessageContaining(field);
            server.assertRequests(1, 1);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"DENIED", "MANUAL_REVIEW", "AWAITING_AUTHORIZATION", "SUPERSEDED", "ARCHIVED", "UNKNOWN"})
    void doesNotAcceptOtherTerminalOrBlockedDecisions(String status) throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract()) {
            server.receipts.add(receipt(status));

            assertThatThrownBy(() -> contract.publishWithEvidence(COPY, LOCAL))
                    .isInstanceOf(AssertionError.class).hasMessageContaining(status);
            server.assertRequests(1, 1);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"nextPhase", "decisionCode", "completedAt", "resultCommit", "archivedAt"})
    void aCompletedLabelAloneIsNotProofOfSuccess(String field) throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract()) {
            var incomplete = receipt("COMPLETED");
            incomplete.put(field, switch (field) {
                case "nextPhase" -> "PROGRESS";
                case "decisionCode" -> "PUBLICATION_INTERRUPTED";
                case "archivedAt" -> 5L;
                default -> null;
            });
            server.receipts.add(incomplete);

            assertThatThrownBy(() -> contract.publishWithEvidence(COPY, LOCAL))
                    .isInstanceOf(AssertionError.class).hasMessageContaining(field);
            server.assertRequests(1, 1);
        }
    }

    @Test
    void neverSubmitsIfTheSelectedLocalHeadChangedBeforePublication() throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract()) {
            server.localHead = "3".repeat(40);

            assertThatThrownBy(() -> contract.publishWithEvidence(COPY, LOCAL))
                    .isInstanceOf(AssertionError.class).hasMessageContaining("headCommit");
            server.assertRequests(0, 0);
        }
    }

    @Test
    void aPendingOperationHasAFiniteDeadlineWithoutAnotherPost() throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract(Duration.ofMillis(600), Duration.ofMillis(300))) {
            server.receipts.add(receipt("RETRYABLE"));
            long start = System.nanoTime();

            assertThatThrownBy(() -> contract.publishWithEvidence(COPY, LOCAL))
                    .isInstanceOf(AssertionError.class).hasMessageContaining("deadline").hasMessageContaining(OPERATION);
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
            server.assertRequests(1, server.receiptReads.get());
            assertThat(server.receiptReads.get()).isPositive();
        }
    }

    @Test
    void aReceiptRequestPreservesThePublicationDeadline() throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract(Duration.ofMillis(600), Duration.ofSeconds(3))) {
            server.holdReceipt = true;
            server.receipts.add(receipt("RETRYABLE"));
            try {
                assertThatThrownBy(() -> contract.publishWithEvidence(COPY, LOCAL))
                        .isInstanceOf(AssertionError.class).hasMessageContaining("deadline").hasMessageContaining(OPERATION);
                server.assertRequests(1, 1);
            } finally { server.releaseReceipt.countDown(); }
        }
    }

    @Test
    void anAdmissionRequestPreservesThePublicationDeadline() throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract(Duration.ofMillis(600), Duration.ofSeconds(3))) {
            server.holdAdmission = true;
            try {
                assertThatThrownBy(() -> contract.publishWithEvidence(COPY, LOCAL))
                        .isInstanceOf(AssertionError.class).hasMessageContaining("deadline").hasMessageContaining("not yet admitted");
                server.assertRequests(1, 0);
            } finally { server.releaseAdmission.countDown(); }
        }
    }

    @Test
    void boundsEachReceiptRequestWithoutResubmission() throws Exception {
        try (var server = new PublicationServer(); var contract = server.contract(Duration.ofSeconds(3), Duration.ofMillis(300))) {
            server.holdReceipt = true;
            server.receipts.add(receipt("COMPLETED"));
            try {
                assertThatThrownBy(() -> contract.publishWithEvidence(COPY, LOCAL))
                        .isInstanceOf(java.net.http.HttpTimeoutException.class);
                server.assertRequests(1, 1);
            } finally { server.releaseReceipt.countDown(); }
        }
    }

    private static Map<String, Object> receipt(String status) {
        var row = new LinkedHashMap<String, Object>();
        row.put("operationId", OPERATION); row.put("causationId", OPERATION);
        row.put("status", status); row.put("nextPhase", status.equals("COMPLETED") ? "COMPLETE"
                : status.equals("ADMITTED") ? "PREPARE" : "WORKSPACE_REF");
        row.put("originalActor", ACTOR); row.put("workspaceOwner", "operator");
        row.put("repositoryId", COPY.repository()); row.put("workspaceId", COPY.workspace());
        row.put("branch", COPY.branch()); row.put("sourceBranch", SOURCE_BRANCH);
        row.put("expectedSourceCommit", SOURCE); row.put("expectedLocalCommit", LOCAL);
        row.put("preparedCommit", LOCAL); row.put("resultCommit", LOCAL);
        row.put("decisionCode", status.equals("COMPLETED") ? "COMPLETED" : "PUBLICATION_INTERRUPTED");
        row.put("completedAt", status.equals("COMPLETED") ? 4L : null);
        row.put("archivedAt", null); row.put("pull", false);
        return row;
    }

    private static final class PublicationServer implements AutoCloseable {
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final java.util.concurrent.ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        final List<String> requests = new CopyOnWriteArrayList<>();
        final AtomicInteger posts = new AtomicInteger();
        final AtomicInteger receiptReads = new AtomicInteger();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final CountDownLatch releaseReceipt = new CountDownLatch(1);
        final CountDownLatch admissionEntered = new CountDownLatch(1);
        final CountDownLatch releaseAdmission = new CountDownLatch(1);
        final List<Map<String, Object>> receipts = new CopyOnWriteArrayList<>();
        String operationHeader = OPERATION;
        String localHead = LOCAL;
        String reportedCommit;
        String initialState = "RETRYABLE";
        int initialStatus = 202;
        boolean holdReceipt;
        boolean holdAdmission;

        PublicationServer() throws Exception {
            server.createContext("/", this::respond);
            server.setExecutor(executor);
            server.start();
        }

        RepositoryHistoryHttpContract contract() {
            return contract(Duration.ofSeconds(3), Duration.ofSeconds(1));
        }

        RepositoryHistoryHttpContract contract(Duration deadline, Duration requestTimeout) {
            return new RepositoryHistoryHttpContract(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "Basic fixture-only", workspace -> "", deadline, requestTimeout, Duration.ofMillis(10));
        }

        private void respond(HttpExchange exchange) {
            try (exchange) {
                String method = exchange.getRequestMethod();
                String route = exchange.getRequestURI().getPath();
                requests.add(method + " " + route);
                assertThat(exchange.getRequestURI().getRawQuery()).isEqualTo("repositoryId=" + COPY.repository()
                        + "&workspaceId=" + COPY.workspace() + "&workspaceScopeKey=" + COPY.workspace() + "&branch=" + COPY.branch());
                assertThat(exchange.getRequestHeaders().getFirst("X-Taxonomy-Workspace-Id")).isEqualTo(COPY.workspace());
                assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Basic fixture-only");
                Object response;
                int status = 200;
                if (method.equals("GET") && route.equals("/api/git/state")) response = Map.of("headCommit", localHead);
                else if (method.equals("GET") && route.equals("/api/workspace/upstream"))
                    response = Map.of("sourceRepositoryId", COPY.repository(), "sourceBranch", SOURCE_BRANCH, "sourceCommit", SOURCE);
                else if (method.equals("POST") && route.equals("/api/workspace/publish")) {
                    posts.incrementAndGet();
                    assertThat(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("{}");
                    admissionEntered.countDown();
                    if (holdAdmission) assertThat(releaseAdmission.await(5, TimeUnit.SECONDS)).isTrue();
                    var body = new LinkedHashMap<String, Object>();
                    body.put("operationId", OPERATION); body.put("branch", COPY.branch());
                    body.put("status", initialStatus == 200 ? "COMPLETED" : initialState);
                    body.put("phase", initialStatus == 200 ? "COMPLETE"
                            : initialState.equals("ADMITTED") ? "PREPARE" : "WORKSPACE_REF");
                    if (initialStatus == 200) { body.put("success", true); body.put("mergeCommit", reportedCommit == null ? LOCAL : reportedCommit); }
                    else if (reportedCommit != null) body.put("mergeCommit", reportedCommit);
                    response = body; status = initialStatus;
                    if (operationHeader != null) exchange.getResponseHeaders().set("X-Operation-Id", operationHeader);
                } else if (method.equals("GET") && route.equals("/api/workspace/publications/" + OPERATION)) {
                    int read = receiptReads.getAndIncrement();
                    if (holdReceipt) assertThat(releaseReceipt.await(5, TimeUnit.SECONDS)).isTrue();
                    response = receipts.get(Math.min(read, receipts.size() - 1));
                } else throw new AssertionError("Unexpected request: " + method + " " + route);
                byte[] body = JsonMapper.builder().build().writeValueAsBytes(response);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            } catch (Throwable problem) {
                // Client cancellation after the deliberate slow response is expected.
                if (!((holdReceipt || holdAdmission) && problem instanceof java.io.IOException)) failure.compareAndSet(null, problem);
            }
        }

        void assertRequests(int expectedPosts, int expectedReads) {
            assertThat(failure.get()).isNull();
            assertThat(posts.get()).isEqualTo(expectedPosts);
            assertThat(receiptReads.get()).isEqualTo(expectedReads);
            assertThat(requests.stream().filter(request -> request.startsWith("POST ")).toList())
                    .containsExactlyElementsOf(java.util.Collections.nCopies(expectedPosts, "POST /api/workspace/publish"));
        }

        @Override public void close() {
            releaseReceipt.countDown();
            releaseAdmission.countDown();
            server.stop(0);
            executor.shutdownNow();
        }
    }
}
