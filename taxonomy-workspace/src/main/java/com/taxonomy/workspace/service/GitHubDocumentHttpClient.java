package com.taxonomy.workspace.service;

import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** No redirects/application retries, bounded streaming, and a deadline covering the entire response body. */
@Component
public class GitHubDocumentHttpClient {
    private final HttpClient client;

    public GitHubDocumentHttpClient() {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build());
    }

    GitHubDocumentHttpClient(HttpClient client) { this.client = client; }

    public Response get(HttpRequest request, int maximumBytes) {
        var pending = client.sendAsync(request, info -> new LimitedBody(
                maximumBytes, info.headers().firstValueAsLong("Content-Length").orElse(-1)));
        try {
            var response = pending.get(request.timeout().orElse(Duration.ofSeconds(15)).toMillis(), TimeUnit.MILLISECONDS);
            return new Response(response.statusCode(), response.headers(), response.body());
        } catch (TimeoutException failure) {
            pending.cancel(true);
            throw timeout();
        } catch (InterruptedException failure) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw timeout();
        } catch (ExecutionException failure) {
            pending.cancel(true);
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof ExternalDocumentProblem problem) throw problem;
                if (cause instanceof java.net.http.HttpTimeoutException) throw timeout();
            }
            throw new ExternalDocumentProblem(502, "REMOTE_UNAVAILABLE", "The GitHub document could not be read. Try again later.");
        }
    }

    private static ExternalDocumentProblem timeout() {
        return new ExternalDocumentProblem(504, "REMOTE_TIMEOUT", "The GitHub document request timed out.");
    }

    public record Response(int status, HttpHeaders headers, byte[] body) { }

    /** Cancels the subscription before retaining bytes beyond the configured bound. */
    static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final int maximum;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;

        LimitedBody(int maximum, long contentLength) {
            this.maximum = maximum;
            if (contentLength > maximum) result.completeExceptionally(tooLarge());
        }

        @Override public CompletionStage<byte[]> getBody() { return result; }

        @Override public void onSubscribe(Flow.Subscription value) {
            subscription = value;
            if (result.isDone()) value.cancel();
            else value.request(1);
        }

        @Override public void onNext(List<ByteBuffer> buffers) {
            if (result.isDone()) return;
            long incoming = buffers.stream().mapToLong(ByteBuffer::remaining).sum();
            if (incoming > maximum - bytes.size()) {
                subscription.cancel();
                result.completeExceptionally(tooLarge());
                return;
            }
            for (ByteBuffer buffer : buffers) {
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }

        @Override public void onError(Throwable failure) { result.completeExceptionally(failure); }
        @Override public void onComplete() { result.complete(bytes.toByteArray()); }

        private static ExternalDocumentProblem tooLarge() {
            return new ExternalDocumentProblem(413, "DOCUMENT_TOO_LARGE", "The GitHub document or metadata exceeds the preview size limit.");
        }
    }
}
