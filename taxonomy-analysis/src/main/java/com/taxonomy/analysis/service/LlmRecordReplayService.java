package com.taxonomy.analysis.service;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Records and replays raw LLM HTTP responses so that integration tests can run
 * without a real API key once the recordings exist.
 *
 * <h3>Modes (controlled via system properties / Spring properties)</h3>
 * <ul>
 *   <li>{@code llm.replay=true} — attempt to replay a previously recorded
 *       response for each prompt.  If no recording exists the behaviour depends
 *       on {@code llm.replay.fallback}.</li>
 *   <li>{@code llm.record=true} — after a real API call, persist the
 *       prompt + response so it can be replayed later.</li>
 *   <li>{@code llm.replay.fallback=live} — when replaying and no recording
 *       is found, fall through to the real API call <em>and</em> record the
 *       result.</li>
 *   <li>{@code llm.prune=true} — after the test run, mark recordings that
 *       were never replayed as <em>stale</em>.</li>
 *   <li>{@code llm.prune.delete=true} — delete stale recordings.</li>
 * </ul>
 *
 * <h3>Storage layout</h3>
 * <pre>
 *   src/test/resources/llm-recordings/
 *     sha256-&lt;hex&gt;.json — individual recording files (committed, immutable)
 *
 *   &lt;temp dir&gt;/llm-recordings-manifest&lt;N&gt;/
 *     manifest.json          — runtime index (mutable, NOT committed)
 * </pre>
 *
 * <p>Storage operations are serialized across service instances in this JVM.
 * Each JSON file is published by an atomic replacement in its own directory,
 * so independent readers see a complete old or new file. This requires a file
 * system supporting atomic moves; there is no non-atomic fallback. The gate
 * does not coordinate separate JVMs sharing a configured directory, and a
 * recording plus its manifest entry is not a multi-file crash transaction.</p>
 */
@Service
public class LlmRecordReplayService {

    private static final Logger log = LoggerFactory.getLogger(LlmRecordReplayService.class);

    // One gate covers payloads, manifest read/modify/write and pruning, including
    // separate service instances using the same directory. No network work runs here.
    private static final Object STORAGE_LOCK = new Object();

    private final Path recordingsDir;
    private final Path manifestDir;
    private final ObjectMapper mapper;

    private final boolean replayMode;
    private final boolean recordMode;
    private final String  replayFallback;
    private final boolean pruneMode;
    private final boolean pruneDeleteMode;

    /** Hashes replayed through this service instance — used for pruning. */
    private final Set<String> replayedHashes = ConcurrentHashMap.newKeySet();

    public LlmRecordReplayService(
            @Value("${llm.recordings.dir:#{null}}") String configuredDir,
            @Value("${llm.replay:false}") boolean replayMode,
            @Value("${llm.record:false}") boolean recordMode,
            @Value("${llm.replay.fallback:error}") String replayFallback,
            @Value("${llm.prune:false}") boolean pruneMode,
            @Value("${llm.prune.delete:false}") boolean pruneDeleteMode) {

        this.replayMode = replayMode;
        this.recordMode = recordMode;
        this.replayFallback = replayFallback;
        this.pruneMode = pruneMode;
        this.pruneDeleteMode = pruneDeleteMode;

        // Determine recordings directory
        if (configuredDir != null && !configuredDir.isBlank()) {
            this.recordingsDir = Path.of(configuredDir);
        } else {
            this.recordingsDir = detectRecordingsDir();
        }

        // Manifest is a mutable runtime artifact — keep it out of the source tree.
        // When a specific dir is configured (e.g. in tests), use that dir for the
        // manifest too so tests can locate it via tempDir.resolve("manifest.json").
        // In production (no configuredDir), write to a fresh temp directory so that
        // src/test/resources/ is never modified during a test run.
        if (configuredDir != null && !configuredDir.isBlank()) {
            this.manifestDir = this.recordingsDir;
        } else {
            try {
                this.manifestDir = Files.createTempDirectory("llm-recordings-manifest");
            } catch (IOException e) {
                throw new IllegalStateException("Cannot create temp directory for LLM recording manifest", e);
            }
        }

        this.mapper = JsonMapper.builder().build();

        if (replayMode || recordMode) {
            log.info("LLM Record/Replay — replay={}, record={}, fallback={}, prune={}, prune.delete={}, dir={}",
                    replayMode, recordMode, replayFallback, pruneMode, pruneDeleteMode, recordingsDir);
        }
    }

    // ── Public API ────────────────────────────────────────────────────────────

    public boolean isReplayMode()  { return replayMode; }
    public boolean isRecordMode()  { return recordMode; }

    /**
     * Returns {@code true} when replay mode is active and a missing recording
     * should fall through to a live API call (and be recorded).
     */
    public boolean isFallbackLive() {
        return "live".equalsIgnoreCase(replayFallback);
    }

    /** A legacy recording may predate a separately recorded follow-up assessment. */
    boolean hasRecording(String prompt) {
        synchronized (STORAGE_LOCK) {
            return Files.isRegularFile(recordingsDir.resolve(hashPrompt(prompt) + ".json"));
        }
    }

    /**
     * Attempts to replay a recorded response for the given prompt.
     *
     * @param prompt the LLM prompt text
     * @return the raw HTTP response body if a recording exists, otherwise empty
     */
    public Optional<String> replay(String prompt) {
        String hash = hashPrompt(prompt);
        Path file = recordingsDir.resolve(hash + ".json");

        synchronized (STORAGE_LOCK) {
            if (!Files.exists(file)) {
                return Optional.empty();
            }

            try {
                LlmRecordingEntry entry = mapper.readValue(file.toFile(), LlmRecordingEntry.class);
                replayedHashes.add(hash);

                // Update lastUsed in manifest (best-effort)
                updateManifestLastUsed(hash);

                log.info("LLM REPLAY — returning recorded response for hash {} (recorded at {})",
                        hash, entry.recordedAt());
                return Optional.of(entry.responseBody());
            } catch (Exception e) {
                log.warn("Failed to read LLM recording {}: {}", file, e.getMessage());
                return Optional.empty();
            }
        }
    }

    /**
     * Records a prompt + raw response so it can be replayed later.
     *
     * @param prompt       the LLM prompt text
     * @param rawResponse  the raw HTTP response body
     * @param provider     the provider name (e.g. "GEMINI")
     * @param testOrigin   optional test class#method that triggered the call
     */
    public void record(String prompt, String rawResponse, String provider, String testOrigin) {
        String hash = hashPrompt(prompt);
        String now = Instant.now().toString();

        LlmRecordingEntry entry = new LlmRecordingEntry(
                hash, prompt, rawResponse, provider, now, testOrigin, now);

        synchronized (STORAGE_LOCK) {
            try {
                Files.createDirectories(recordingsDir);
                Path file = recordingsDir.resolve(hash + ".json");
                writeAtomically(file, entry);
                log.info("LLM RECORD — saved recording {} for provider {} ({})",
                        hash, provider, testOrigin);

                updateManifest(hash, now);
            } catch (IOException e) {
                log.error("Failed to write LLM recording for hash {}: {}", hash, e.getMessage(), e);
            }
        }
    }

    /**
     * Marks recordings never replayed through this service instance as stale.
     * If {@code llm.prune.delete=true}, stale recordings are deleted.
     */
    public void pruneUnused() {
        if (!pruneMode && !pruneDeleteMode) return;

        synchronized (STORAGE_LOCK) {
            Path manifestFile = manifestDir.resolve("manifest.json");
            if (!Files.exists(manifestFile)) return;

            try {
                ManifestData manifest = mapper.readValue(manifestFile.toFile(), ManifestData.class);
                int staleCount = 0;
                List<String> toDelete = new ArrayList<>();

                for (Map.Entry<String, ManifestEntry> e : manifest.recordings.entrySet()) {
                    if (!replayedHashes.contains(e.getKey())) {
                        e.getValue().stale = true;
                        staleCount++;
                        if (pruneDeleteMode) {
                            toDelete.add(e.getKey());
                        }
                    }
                }

                // Delete stale files
                for (String hash : toDelete) {
                    Path file = recordingsDir.resolve(hash + ".json");
                    Files.deleteIfExists(file);
                    manifest.recordings.remove(hash);
                    log.info("LLM PRUNE — deleted stale recording {}", hash);
                }

                writeAtomically(manifestFile, manifest);
                log.info("LLM PRUNE — {} stale recordings{}", staleCount,
                        pruneDeleteMode ? " (deleted)" : " (marked)");
            } catch (Exception e) {
                log.error("Failed to prune LLM recordings: {}", e.getMessage(), e);
            }
        }
    }

    // ── Hash computation ──────────────────────────────────────────────────────

    /**
     * Computes a SHA-256 hash of the whitespace-normalised prompt text.
     * Normalisation collapses all whitespace runs to a single space and trims,
     * so minor formatting changes do not invalidate existing recordings.
     */
    String hashPrompt(String prompt) {
        String normalised = prompt.strip().replaceAll("\\s+", " ");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(normalised.getBytes(StandardCharsets.UTF_8));
            return "sha256-" + HexFormat.of().formatHex(hashBytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    // ── Manifest management ───────────────────────────────────────────────────

    /** Caller holds STORAGE_LOCK across the associated recording operation. */
    private void updateManifest(String hash, String now) {
        Path manifestFile = manifestDir.resolve("manifest.json");
        ManifestData manifest;
        try {
            if (Files.exists(manifestFile)) {
                manifest = mapper.readValue(manifestFile.toFile(), ManifestData.class);
            } else {
                manifest = new ManifestData();
            }

            ManifestEntry entry = new ManifestEntry();
            entry.file = hash + ".json";
            entry.lastUsed = now;
            entry.stale = false;
            manifest.recordings.put(hash, entry);

            writeAtomically(manifestFile, manifest);
        } catch (Exception e) {
            log.warn("Failed to update manifest: {}", e.getMessage());
        }
    }

    /** Caller holds STORAGE_LOCK across the recording read and this update. */
    private void updateManifestLastUsed(String hash) {
        Path manifestFile = manifestDir.resolve("manifest.json");
        if (!Files.exists(manifestFile)) return;

        try {
            ManifestData manifest = mapper.readValue(manifestFile.toFile(), ManifestData.class);
            ManifestEntry entry = manifest.recordings.get(hash);
            if (entry != null) {
                entry.lastUsed = Instant.now().toString();
                entry.stale = false;
                writeAtomically(manifestFile, manifest);
            }
        } catch (Exception e) {
            log.warn("Failed to update manifest lastUsed for {}: {}", hash, e.getMessage());
        }
    }

    private void writeAtomically(Path target, Object value) throws IOException {
        Path pending = Files.createTempFile(target.toAbsolutePath().getParent(),
                "." + target.getFileName() + ".", ".tmp");
        try {
            mapper.writeValue(pending.toFile(), value);
            Files.move(pending, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    /**
     * Detects the recordings directory by looking for the standard location
     * relative to the project root.
     */
    private static Path detectRecordingsDir() {
        // Try src/test/resources/llm-recordings relative to CWD first,
        // then walk up to find a Maven module root.
        Path cwd = Path.of("").toAbsolutePath();

        // Walk up looking for a pom.xml with src/test/resources
        Path candidate = cwd;
        for (int i = 0; i < 5; i++) {
            Path testResources = candidate.resolve("src/test/resources/llm-recordings");
            if (Files.exists(candidate.resolve("pom.xml"))
                    && Files.exists(candidate.resolve("src/test/resources"))) {
                return testResources;
            }
            // Check if this is a multi-module project — look for a module with src/test/resources
            try (Stream<Path> children = Files.list(candidate)) {
                Optional<Path> moduleDir = children
                        .filter(Files::isDirectory)
                        .filter(d -> Files.exists(d.resolve("pom.xml")))
                        .filter(d -> Files.exists(d.resolve("src/test/resources")))
                        .findFirst();
                if (moduleDir.isPresent()) {
                    return moduleDir.get().resolve("src/test/resources/llm-recordings");
                }
            } catch (IOException ignored) { }
            candidate = candidate.getParent();
            if (candidate == null) break;
        }
        // Fallback
        return cwd.resolve("src/test/resources/llm-recordings");
    }

    // ── Manifest POJOs ────────────────────────────────────────────────────────

    static class ManifestData {
        public int version = 1;
        public Map<String, ManifestEntry> recordings = new LinkedHashMap<>();
    }

    static class ManifestEntry {
        public String file;
        public String lastUsed;
        public boolean stale;
    }
}
