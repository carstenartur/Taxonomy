package com.taxonomy.workspace.service;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Real loopback HTTP verifies streaming and redirect behavior without external infrastructure. */
class GitHubDocumentHttpClientTest {
    private HttpServer server;
    private java.util.concurrent.ExecutorService executor;
    private URI base;
    private final GitHubDocumentHttpClient http = new GitHubDocumentHttpClient();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        executor = Executors.newCachedThreadPool(Thread.ofPlatform().daemon().factory());
        server.setExecutor(executor);
        server.start();
        base = URI.create("http://localhost:" + server.getAddress().getPort());
    }

    @AfterEach
    void stop() {
        server.stop(0);
        executor.shutdownNow();
    }

    @Test
    void readsAnExactBoundedBodyWithoutFollowingRedirects() {
        AtomicInteger redirected = new AtomicInteger();
        server.createContext("/document", exchange -> {
            byte[] bytes = "fixture content".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var body = exchange.getResponseBody()) { body.write(bytes); }
        });
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().set("Location", base + "/target");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/target", exchange -> {
            redirected.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        assertThat(http.get(request("/document", Duration.ofSeconds(2)), 15).body())
                .isEqualTo("fixture content".getBytes(StandardCharsets.UTF_8));
        assertThat(http.get(request("/redirect", Duration.ofSeconds(2)), 15).status()).isEqualTo(302);
        assertThat(redirected).hasValue(0);
    }

    @Test
    void rejectsDeclaredAndChunkedOversizeBodies() {
        server.createContext("/declared", exchange -> {
            exchange.sendResponseHeaders(200, 4096);
            try (var body = exchange.getResponseBody()) { body.write(new byte[4096]); }
        });
        server.createContext("/chunked", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (var body = exchange.getResponseBody()) {
                body.write(new byte[8]); body.flush(); body.write(new byte[8]);
            }
        });
        for (String path : List.of("/declared", "/chunked")) {
            assertThatThrownBy(() -> http.get(request(path, Duration.ofSeconds(2)), 10))
                    .isInstanceOfSatisfying(ExternalDocumentProblem.class,
                            problem -> assertThat(problem.code()).isEqualTo("DOCUMENT_TOO_LARGE"));
        }
    }

    @Test
    void timeoutCoversAStalledResponseBodyAfterHeaders() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        server.createContext("/stalled", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (var body = exchange.getResponseBody()) {
                body.write(32); body.flush(); started.countDown();
                try { release.await(3, TimeUnit.SECONDS); }
                catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
            }
        });
        try {
            assertThatThrownBy(() -> http.get(request("/stalled", Duration.ofSeconds(1)), 1024))
                    .isInstanceOfSatisfying(ExternalDocumentProblem.class,
                            problem -> assertThat(problem.code()).isEqualTo("REMOTE_TIMEOUT"));
            assertThat(started.await(1, TimeUnit.SECONDS)).isTrue();
        } finally { release.countDown(); }
    }

    @Test
    void streamingLimitCancelsBeforeRetainingExcessBytes() {
        Flow.Subscription upstream = mock(Flow.Subscription.class);
        var subscriber = new GitHubDocumentHttpClient.LimitedBody(4, -1);
        subscriber.onSubscribe(upstream);
        subscriber.onNext(List.of(ByteBuffer.wrap(new byte[3])));
        subscriber.onNext(List.of(ByteBuffer.wrap(new byte[2])));
        assertThat(subscriber.getBody().toCompletableFuture()).isCompletedExceptionally();
        verify(upstream).cancel();
        var declared = new GitHubDocumentHttpClient.LimitedBody(4, 5);
        Flow.Subscription oversized = mock(Flow.Subscription.class);
        declared.onSubscribe(oversized);
        verify(oversized).cancel();
        verify(oversized, never()).request(anyLong());
    }

    private HttpRequest request(String path, Duration timeout) {
        return HttpRequest.newBuilder(base.resolve(path)).timeout(timeout).GET().build();
    }
}
