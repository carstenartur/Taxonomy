package com.taxonomy.analysis.service;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

/**
 * Unit tests for {@link LlmRecordReplayService}.
 * Uses a temporary directory for all recordings — no real filesystem side-effects.
 */
class LlmRecordReplayServiceTest {

    @TempDir
    Path tempDir;

    // ── Helper ────────────────────────────────────────────────────────────────

    private LlmRecordReplayService service(boolean replay, boolean record,
                                            String fallback, boolean prune, boolean pruneDelete) {
        return new LlmRecordReplayService(
                tempDir.toString(), replay, record, fallback, prune, pruneDelete);
    }

    private LlmRecordReplayService replayOnly() {
        return service(true, false, "error", false, false);
    }

    private LlmRecordReplayService recordOnly() {
        return service(false, true, "error", false, false);
    }

    private LlmRecordReplayService recordAndReplay() {
        return service(true, true, "live", false, false);
    }

    /** A realistic Gemini HTTP response body containing scores for two nodes. */
    private static final String GEMINI_RESPONSE_BODY = """
            {"candidates":[{"content":{"parts":[{"text":"{\\"CP-1023\\": 55, \\"CR-1047\\": 45}"}]},"finishReason":"STOP","index":0}],"usageMetadata":{"promptTokenCount":42,"candidatesTokenCount":15,"totalTokenCount":57}}""";

    /** A realistic OpenAI-compatible HTTP response body containing scores for two nodes. */
    private static final String OPENAI_RESPONSE_BODY = """
            {"id":"chatcmpl-abc123","object":"chat.completion","choices":[{"index":0,"message":{"role":"assistant","content":"{\\"CP-1023\\": 55, \\"CR-1047\\": 45}"},"finish_reason":"stop"}],"usage":{"prompt_tokens":42,"completion_tokens":15,"total_tokens":57}}""";

    private static final String SAMPLE_PROMPT =
            "Rate the following taxonomy nodes for the requirement: "
            + "Provide an integrated communication platform for hospital staff. "
            + "Nodes: CP-1023 (Communication Protocols), CR-1047 (Communication Resources). "
            + "Parent score: 100. Return JSON with scores.";

    // ── Hash computation ──────────────────────────────────────────────────────

    @Nested
    class HashPrompt {

        @Test
        void samePromptProducesSameHash() {
            var svc = replayOnly();
            String h1 = svc.hashPrompt("Rate the following nodes");
            String h2 = svc.hashPrompt("Rate the following nodes");
            assertEquals(h1, h2);
        }

        @Test
        void hashStartsWithSha256Prefix() {
            var svc = replayOnly();
            assertTrue(svc.hashPrompt("hello").startsWith("sha256-"));
        }

        @Test
        void whitespaceNormalisationProducesSameHash() {
            var svc = replayOnly();
            String h1 = svc.hashPrompt("Rate  the\n  following   nodes");
            String h2 = svc.hashPrompt("Rate the following nodes");
            assertEquals(h1, h2, "Whitespace normalisation should produce identical hashes");
        }

        @Test
        void differentPromptsProduceDifferentHashes() {
            var svc = replayOnly();
            String h1 = svc.hashPrompt("prompt A");
            String h2 = svc.hashPrompt("prompt B");
            assertNotEquals(h1, h2);
        }
    }

    // ── Record & Replay ───────────────────────────────────────────────────────

    @Nested
    class RecordAndReplay {

        @Test
        void recordCreatesFileAndReplayReturnsIt() {
            var recorder = recordOnly();
            recorder.record("my prompt", "{\"body\":true}", "GEMINI", "MyTest#test1");

            // Verify file was created
            String hash = recorder.hashPrompt("my prompt");
            assertTrue(Files.exists(tempDir.resolve(hash + ".json")));

            // Replay should find it
            var replayer = replayOnly();
            Optional<String> result = replayer.replay("my prompt");
            assertTrue(result.isPresent());
            assertEquals("{\"body\":true}", result.get());
        }

        @Test
        void replayReturnsEmptyWhenNoRecording() {
            var svc = replayOnly();
            Optional<String> result = svc.replay("unknown prompt");
            assertTrue(result.isEmpty());
        }

        @Test
        void recordOverwritesExistingRecording() {
            var recorder = recordOnly();
            recorder.record("prompt", "response-v1", "GEMINI", null);
            recorder.record("prompt", "response-v2", "GEMINI", null);

            var replayer = replayOnly();
            Optional<String> result = replayer.replay("prompt");
            assertTrue(result.isPresent());
            assertEquals("response-v2", result.get());
        }
    }

    // ── Realistic Gemini / OpenAI round-trip ──────────────────────────────────

    @Nested
    class RealisticRoundTrip {

        @Test
        void geminiResponseRoundTrip() {
            var recorder = recordOnly();
            recorder.record(SAMPLE_PROMPT, GEMINI_RESPONSE_BODY, "GEMINI",
                    "LlmRecordReplayServiceTest#geminiResponseRoundTrip");

            var replayer = replayOnly();
            Optional<String> replayed = replayer.replay(SAMPLE_PROMPT);
            assertTrue(replayed.isPresent(), "Should find the recorded Gemini response");
            assertEquals(GEMINI_RESPONSE_BODY, replayed.get());

            // Verify the replayed body can be parsed by LlmResponseParser
            ObjectMapper mapper = JsonMapper.builder().build();
            LlmResponseParser parser = new LlmResponseParser(mapper);
            String text = parser.extractGeminiText(replayed.get());
            assertNotNull(text, "extractGeminiText should return non-null");
            assertTrue(text.contains("CP-1023"), "Parsed text should contain node code");
        }

        @Test
        void openAiResponseRoundTrip() {
            var recorder = recordOnly();
            recorder.record(SAMPLE_PROMPT, OPENAI_RESPONSE_BODY, "OPENAI",
                    "LlmRecordReplayServiceTest#openAiResponseRoundTrip");

            var replayer = replayOnly();
            Optional<String> replayed = replayer.replay(SAMPLE_PROMPT);
            assertTrue(replayed.isPresent(), "Should find the recorded OpenAI response");
            assertEquals(OPENAI_RESPONSE_BODY, replayed.get());

            // Verify the replayed body can be parsed by LlmResponseParser
            ObjectMapper mapper = JsonMapper.builder().build();
            LlmResponseParser parser = new LlmResponseParser(mapper);
            String text = parser.extractOpenAiText(replayed.get());
            assertNotNull(text, "extractOpenAiText should return non-null");
            assertTrue(text.contains("CR-1047"), "Parsed text should contain node code");
        }

        @Test
        void replaySkipsRateLimiting() {
            // Record a response, then measure replay time.
            // Replay must be near-instant (< 500ms) because it bypasses the API throttle.
            var recorder = recordOnly();
            recorder.record(SAMPLE_PROMPT, GEMINI_RESPONSE_BODY, "GEMINI", null);

            var replayer = replayOnly();
            long start = System.nanoTime();
            for (int i = 0; i < 100; i++) {
                Optional<String> result = replayer.replay(SAMPLE_PROMPT);
                assertTrue(result.isPresent());
            }
            long elapsed = (System.nanoTime() - start) / 1_000_000; // ms
            assertTrue(elapsed < 5000,
                    "100 replays should complete in < 5s (was " + elapsed + "ms) — "
                    + "replay must not be throttled by rate limiting");
        }
    }

    // ── Classpath recording ───────────────────────────────────────────────────

    @Nested
    class ClasspathRecording {

        @Test
        void replayFromClasspathRecordingsDir() throws Exception {
            String fileName = "sha256-c292fe61849d1dc5e334b26da23e4c25e326386cc2f767100acbb80ea9a3a575.json";
            try (var recording = getClass().getResourceAsStream("/llm-recordings/" + fileName)) {
                assertNotNull(recording, "The committed replay fixture must be packaged as a test resource");
                Files.copy(recording, tempDir.resolve(fileName));
            }

            var replayer = new LlmRecordReplayService(
                    tempDir.toAbsolutePath().toString(),
                    true, false, "error", false, false);

            Optional<String> result = replayer.replay(SAMPLE_PROMPT);
            assertTrue(result.isPresent(),
                    "Should replay the pre-committed recording from src/test/resources/llm-recordings");
            assertTrue(result.get().contains("candidates"),
                    "Replayed Gemini response should contain 'candidates'");
        }
    }

    // ── Manifest ──────────────────────────────────────────────────────────────

    @Nested
    class Manifest {

        @Test
        void recordCreatesManifest() {
            var recorder = recordOnly();
            recorder.record("prompt", "response", "GEMINI", null);

            Path manifest = tempDir.resolve("manifest.json");
            assertTrue(Files.exists(manifest));
        }

        @Test
        void manifestContainsRecordedHash() throws IOException {
            var recorder = recordOnly();
            recorder.record("prompt", "response", "GEMINI", null);

            String hash = recorder.hashPrompt("prompt");
            String content = Files.readString(tempDir.resolve("manifest.json"));
            assertTrue(content.contains(hash));
        }
    }

    // ── Concurrent recording and publication ──────────────────────────────────

    @Nested
    class ConcurrentStorage {

        @Test
        void concurrentInstancesRetainEveryRecordingInTheManifest() throws Exception {
            int workers = 3;
            int rounds = 16;
            var startEachRound = new CyclicBarrier(workers);
            List<Future<?>> futures = new ArrayList<>();
            try (var executor = Executors.newFixedThreadPool(workers)) {
                for (int worker = 0; worker < workers; worker++) {
                    int id = worker;
                    // Separate instances must not lose updates to a shared configured directory.
                    var recorder = recordOnly();
                    futures.add(executor.submit(() -> {
                        for (int round = 0; round < rounds; round++) {
                            startEachRound.await(5, TimeUnit.SECONDS);
                            String prompt = "writer-" + id + "-prompt-" + round;
                            recorder.record(prompt, "response for " + prompt, "CUSTOM_OPENAI", null);
                        }
                        return null;
                    }));
                }
                for (Future<?> future : futures) future.get(15, TimeUnit.SECONDS);
            }

            var manifest = readManifest();
            assertEquals(1, manifest.version);
            assertEquals(workers * rounds, manifest.recordings.size());
            var reader = replayOnly();
            for (int worker = 0; worker < workers; worker++) {
                for (int round = 0; round < rounds; round++) {
                    String prompt = "writer-" + worker + "-prompt-" + round;
                    String hash = reader.hashPrompt(prompt);
                    var entry = manifest.recordings.get(hash);
                    assertNotNull(entry, prompt);
                    assertEquals(hash + ".json", entry.file);
                    assertFalse(entry.stale);
                    assertNotNull(entry.lastUsed);
                    assertEquals(Optional.of("response for " + prompt), reader.replay(prompt));
                }
            }
            assertNoTemporaryFiles();
        }

        @Test
        void recordReplayAndPruneDoNotOverwriteEachOthersManifestUpdates() throws Exception {
            var readerAndPruner = service(true, true, "live", true, false);
            readerAndPruner.record("retained", "retained response", "CUSTOM_OPENAI", null);
            assertTrue(readerAndPruner.replay("retained").isPresent());
            var recorder = recordOnly();
            int rounds = 16;
            var startEachRound = new CyclicBarrier(3);
            try (var executor = Executors.newFixedThreadPool(3)) {
                Future<?> writes = executor.submit(() -> {
                    for (int round = 0; round < rounds; round++) {
                        startEachRound.await(5, TimeUnit.SECONDS);
                        recorder.record("new-" + round, "response-" + round, "CUSTOM_OPENAI", null);
                    }
                    return null;
                });
                Future<?> reads = executor.submit(() -> {
                    for (int round = 0; round < rounds; round++) {
                        startEachRound.await(5, TimeUnit.SECONDS);
                        assertEquals(Optional.of("retained response"), readerAndPruner.replay("retained"));
                    }
                    return null;
                });
                Future<?> pruning = executor.submit(() -> {
                    for (int round = 0; round < rounds; round++) {
                        startEachRound.await(5, TimeUnit.SECONDS);
                        readerAndPruner.pruneUnused();
                    }
                    return null;
                });
                for (Future<?> future : List.of(writes, reads, pruning)) future.get(15, TimeUnit.SECONDS);
            }

            var manifest = readManifest();
            assertEquals(rounds + 1, manifest.recordings.size());
            assertFalse(manifest.recordings.get(readerAndPruner.hashPrompt("retained")).stale);
            for (int round = 0; round < rounds; round++) {
                String hash = recorder.hashPrompt("new-" + round);
                assertEquals(hash + ".json", manifest.recordings.get(hash).file);
                assertTrue(Files.isRegularFile(tempDir.resolve(hash + ".json")));
            }
            assertNoTemporaryFiles();
        }

        @Test
        void manifestReadersSeeThePreviousCompleteFileDuringSerialization() throws Exception {
            var recorder = recordOnly();
            recorder.record("first", "first response", "CUSTOM_OPENAI", null);
            var writing = new CountDownLatch(1);
            var finishWrite = new CountDownLatch(1);
            pauseSerialization(recorder, LlmRecordReplayService.ManifestData.class, writing, finishWrite);

            try (var executor = Executors.newSingleThreadExecutor()) {
                Future<?> write = executor.submit(() -> recorder.record("second", "second response", "CUSTOM_OPENAI", null));
                try {
                    assertTrue(writing.await(5, TimeUnit.SECONDS));
                    // Bypass the service lock: even an independent file reader must not see half JSON.
                    var visible = readManifest();
                    assertEquals(1, visible.recordings.size());
                    assertTrue(visible.recordings.containsKey(recorder.hashPrompt("first")));
                } finally {
                    finishWrite.countDown();
                }
                write.get(5, TimeUnit.SECONDS);
            }
            assertEquals(2, readManifest().recordings.size());
            assertNoTemporaryFiles();
        }

        @Test
        void samePromptReplacementPublishesWholeBytesBeforeConcurrentReplay() throws Exception {
            var recorder = recordOnly();
            recorder.record("same prompt", "old complete response", "CUSTOM_OPENAI", null);
            var writing = new CountDownLatch(1);
            var finishWrite = new CountDownLatch(1);
            pauseSerialization(recorder, LlmRecordingEntry.class, writing, finishWrite);
            Path recording = tempDir.resolve(recorder.hashPrompt("same prompt") + ".json");
            var reader = replayOnly();

            try (var executor = Executors.newFixedThreadPool(2)) {
                Future<?> write = executor.submit(() -> recorder.record("same prompt", "new complete response", "CUSTOM_OPENAI", null));
                Future<Optional<String>> replay;
                try {
                    assertTrue(writing.await(5, TimeUnit.SECONDS));
                    var visible = JsonMapper.builder().build().readValue(recording.toFile(), LlmRecordingEntry.class);
                    assertEquals("old complete response", visible.responseBody());
                    var replayStarted = new CountDownLatch(1);
                    replay = executor.submit(() -> {
                        replayStarted.countDown();
                        return reader.replay("same prompt");
                    });
                    assertTrue(replayStarted.await(5, TimeUnit.SECONDS));
                } finally {
                    finishWrite.countDown();
                }
                write.get(5, TimeUnit.SECONDS);
                assertEquals(Optional.of("new complete response"), replay.get(5, TimeUnit.SECONDS));
            }
            assertEquals(1, readManifest().recordings.size());
            assertNoTemporaryFiles();
        }

        @Test
        void failedReplacementPreservesThePublishedRecordingAndCleansTemporaryFile() throws Exception {
            var recorder = recordOnly();
            recorder.record("same prompt", "old complete response", "CUSTOM_OPENAI", null);
            byte[] manifestBefore = Files.readAllBytes(tempDir.resolve("manifest.json"));
            var writer = spy(JsonMapper.builder().build());
            doAnswer(call -> {
                Files.writeString(((File) call.getArgument(0)).toPath(), "{\"partial\":");
                throw new IOException("simulated write failure");
            }).when(writer).writeValue(any(File.class), any(LlmRecordingEntry.class));
            ReflectionTestUtils.setField(recorder, "mapper", writer);

            recorder.record("same prompt", "new response that failed to write", "CUSTOM_OPENAI", null);

            Path recording = tempDir.resolve(recorder.hashPrompt("same prompt") + ".json");
            var visible = JsonMapper.builder().build().readValue(recording.toFile(), LlmRecordingEntry.class);
            assertEquals("old complete response", visible.responseBody());
            assertArrayEquals(manifestBefore, Files.readAllBytes(tempDir.resolve("manifest.json")));
            assertNoTemporaryFiles();
        }

        private void pauseSerialization(LlmRecordReplayService service, Class<?> valueType,
                                        CountDownLatch writing, CountDownLatch finishWrite) throws IOException {
            var writer = spy(JsonMapper.builder().build());
            doAnswer(call -> {
                if (valueType.isInstance(call.getArgument(1))) {
                    // Pause after a deliberately incomplete write, without timing-dependent polling.
                    Files.writeString(((File) call.getArgument(0)).toPath(), "{\"partial\":");
                    writing.countDown();
                    if (!finishWrite.await(5, TimeUnit.SECONDS)) throw new IOException("test writer was not released");
                }
                return call.callRealMethod();
            }).when(writer).writeValue(any(File.class), any());
            ReflectionTestUtils.setField(service, "mapper", writer);
        }

        private LlmRecordReplayService.ManifestData readManifest() throws IOException {
            return JsonMapper.builder().build().readValue(
                    Files.readString(tempDir.resolve("manifest.json")), LlmRecordReplayService.ManifestData.class);
        }

        private void assertNoTemporaryFiles() throws IOException {
            try (var files = Files.list(tempDir)) {
                assertTrue(files.noneMatch(file -> file.getFileName().toString().endsWith(".tmp")));
            }
        }
    }

    // ── Pruning ───────────────────────────────────────────────────────────────

    @Nested
    class Pruning {

        @Test
        void pruneMarksUnusedAsStale() throws IOException {
            // Record two prompts
            var recorder = recordOnly();
            recorder.record("prompt-a", "response-a", "GEMINI", null);
            recorder.record("prompt-b", "response-b", "GEMINI", null);

            // Replay only prompt-a, then prune
            var pruner = service(true, false, "error", true, false);
            pruner.replay("prompt-a");
            pruner.pruneUnused();

            String manifest = Files.readString(tempDir.resolve("manifest.json"));
            // prompt-b's entry should be marked stale
            assertTrue(manifest.contains("\"stale\" : true") || manifest.contains("\"stale\":true"),
                    "Unused recording should be marked stale in manifest");
        }

        @Test
        void pruneDeleteRemovesStaleFiles() {
            // Record two prompts
            var recorder = recordOnly();
            recorder.record("prompt-a", "response-a", "GEMINI", null);
            recorder.record("prompt-b", "response-b", "GEMINI", null);

            String hashB = recorder.hashPrompt("prompt-b");

            // Replay only prompt-a, then prune with delete
            var pruner = service(true, false, "error", true, true);
            pruner.replay("prompt-a");
            pruner.pruneUnused();

            // prompt-b's file should be deleted
            assertFalse(Files.exists(tempDir.resolve(hashB + ".json")),
                    "Stale recording file should be deleted");
        }
    }

    // ── Mode flags ────────────────────────────────────────────────────────────

    @Nested
    class ModeFlags {

        @Test
        void replayModeFlag() {
            var svc = replayOnly();
            assertTrue(svc.isReplayMode());
            assertFalse(svc.isRecordMode());
        }

        @Test
        void recordModeFlag() {
            var svc = recordOnly();
            assertFalse(svc.isReplayMode());
            assertTrue(svc.isRecordMode());
        }

        @Test
        void fallbackLive() {
            var svc = service(true, true, "live", false, false);
            assertTrue(svc.isFallbackLive());
        }

        @Test
        void fallbackError() {
            var svc = service(true, false, "error", false, false);
            assertFalse(svc.isFallbackLive());
        }

        @Test
        void defaultDisabled() {
            var svc = service(false, false, "error", false, false);
            assertFalse(svc.isReplayMode());
            assertFalse(svc.isRecordMode());
        }
    }
}
