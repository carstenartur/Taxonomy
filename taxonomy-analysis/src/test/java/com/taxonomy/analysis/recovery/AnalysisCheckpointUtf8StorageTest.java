package com.taxonomy.analysis.recovery;

import com.taxonomy.dto.LlmCallDetail;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Complete CI evidence at the unchanged journal boundary, plus the versioned storage contract. */
class AnalysisCheckpointUtf8StorageTest {
    private static final int FIELD_LIMIT = 2_000_000;
    private static final long RUN_LIMIT = 24_000_000;
    private final JsonMapper json = JsonMapper.builder().build();
    private final AnalysisCheckpointPayloadCodec codec = new AnalysisCheckpointPayloadCodec(json);

    private AnalysisCheckpointPayloadCodec.Layout encoded() {
        return codec.parseLayout(codec.encodeNodes(List.of("BP-1530")));
    }

    @Test void theCompleteRejectedCiExchangeFitsEvenTheMinimumProvedRemainingCapacity() throws Exception {
        JsonNode fixture = fixture();
        String prompt = fixture.path("prompt").asString();
        String original = fixture.path("detail").asString();
        // This must be the actual relation DTO representation, not a shortened test-only reply.
        assertThat(json.writeValueAsString(json.readValue(original, LlmCallDetail.class))).isEqualTo(original);
        assertThat(prompt).hasSize(12_768);
        assertThat(fixture.path("rawResponse").asString()).hasSize(959);
        assertThat(original).hasSize(14_100);
        assertThat(AnalysisCheckpointSession.evidenceQuestion("NAVIGATE", "Custom OpenAI-compatible",
                List.of("BP-1530"), prompt).key()).isEqualTo(fixture.at("/provenance/questionKey").asString());

        // CI admitted the complete V1 prompt and rejected its reply. Thus at least this much
        // capacity existed before prepare(). Do not invent the unexported historical DB counter.
        int minimumRemaining = fixture.path("v1Prompt").asString().length();
        assertThat(minimumRemaining).isEqualTo(8_265);
        long retained = RUN_LIMIT - minimumRemaining;
        assertThat(retained + minimumRemaining + fixture.path("v1Detail").asString().length())
                .as("The unchanged representation reproduces the observed storage refusal")
                .isGreaterThan(RUN_LIMIT);

        String storedPrompt = codec.encodePrompt(prompt);
        String storedDetail = codec.encodeDetail(original, prompt);
        assertThat(retained + storedPrompt.length() + storedDetail.length())
                .as("The full actual request and answer must fit without increasing the 24-million journal limit")
                .isLessThanOrEqualTo(RUN_LIMIT);
        assertThat(codec.decodePrompt(encoded(), storedPrompt)).isEqualTo(prompt);
        assertThat(codec.decodeDetail(encoded(), storedDetail, prompt)).isEqualTo(original);
        LlmCallDetail restored = json.readValue(codec.decodeDetail(encoded(), storedDetail, prompt), LlmCallDetail.class);
        assertThat(restored.getRawResponse()).isEqualTo(fixture.path("rawResponse").asString());
        assertThat(restored.getScores()).isEmpty();
        assertThat(restored.getError()).isNull();
    }

    @Test void historicalRawAndV1EvidenceKeepsItsExactText() throws Exception {
        JsonNode fixture = fixture();
        var raw = codec.parseLayout("[\"BP-1530\"]");
        assertThat(codec.decodePrompt(raw, fixture.path("prompt").asString())).isEqualTo(fixture.path("prompt").asString());
        assertThat(codec.decodeDetail(raw, fixture.path("detail").asString(), "unused"))
                .isEqualTo(fixture.path("detail").asString());
        assertThat(codec.decodePrompt(encoded(), fixture.path("v1Prompt").asString()))
                .isEqualTo(fixture.path("prompt").asString());
        assertThat(codec.decodeDetail(encoded(), fixture.path("v1Detail").asString(), fixture.path("prompt").asString()))
                .isEqualTo(fixture.path("detail").asString());
    }

    @Test void frozenUtf8RowsAndMixedVersionPromptReferencesRetainTheOriginalIdentity() throws Exception {
        JsonNode fixture = fixture();
        for (String promptField : List.of("v1Prompt", "v2Prompt")) {
            String prompt = codec.decodePrompt(encoded(), fixture.path(promptField).asString());
            for (String detailField : List.of("v1Detail", "v2Detail")) {
                assertThat(codec.decodeDetail(encoded(), fixture.path(detailField).asString(), prompt))
                        .isEqualTo(fixture.path("detail").asString());
            }
            assertThat(AnalysisCheckpointSession.evidenceQuestion("NAVIGATE", "Custom OpenAI-compatible",
                    List.of("BP-1530"), prompt).key()).isEqualTo(fixture.at("/provenance/questionKey").asString());
        }
        assertThatThrownBy(() -> codec.decodeDetail(encoded(), fixture.path("v2Detail").asString(),
                fixture.path("prompt").asString() + "changed")).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest @MethodSource("unpairedSurrogates")
    void isolatedSurrogatesRemainLosslessInTheExistingCodeUnitFormat(String source) {
        String stored = codec.encodePrompt(source);
        assertThat(json.readTree(stored).path("format").asString()).isEqualTo("gzip-utf16be-v1");
        assertThat(codec.decodePrompt(encoded(), stored)).isEqualTo(source);
    }

    static Stream<String> unpairedSurrogates() {
        return Stream.of("orphan high \ud800 after ASCII", "orphan low \udfff after ASCII", "\ud800\ud800\udfff");
    }

    @Test void validUnicodeKeepsV1WhenUtf8WouldConsumeMoreStorage() {
        var random = new Random(371);
        var text = new StringBuilder();
        for (int index = 0; index < 8_192; index++) text.append((char) (0x800 + random.nextInt(0xd000)));
        String source = text.toString();
        String stored = codec.encodePrompt(source);
        assertThat(json.readTree(stored).path("format").asString()).isEqualTo("gzip-utf16be-v1");
        assertThat(codec.decodePrompt(encoded(), stored)).isEqualTo(source);
    }

    @Test void utf8PreservesNonBmpAndControlCharactersAndTheExactDecodedLimit() {
        String source = "A\0B\r\n\t\b\f\\\"Grün Ω 🌊".repeat(200);
        String stored = codec.encodePrompt(source);
        assertThat(json.readTree(stored).path("format").asString()).isEqualTo("gzip-utf8-v2");
        assertThat(codec.decodePrompt(encoded(), stored)).isEqualTo(source);
        String maximum = "🌊".repeat(FIELD_LIMIT / 2);
        assertThat(codec.decodePrompt(encoded(), codec.encodePrompt(maximum))).isEqualTo(maximum);
        assertThatThrownBy(() -> codec.encodePrompt(maximum + "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.encodeDetail(maximum + "x", null)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest @MethodSource("malformedUtf8")
    void invalidUtf8IsRejectedEvenWhenReplacementDecodingWouldMatchTheDeclaredHash(byte[] bytes) {
        // A permissive new String(..., UTF_8) would produce exactly the declared text/hash.
        // The storage decoder must reject the malformed representation instead.
        String replacement = new String(bytes, StandardCharsets.UTF_8);
        String poisoned = utf8Payload(replacement, bytes);
        assertThatThrownBy(() -> codec.decodePrompt(encoded(), poisoned)).isInstanceOf(IllegalArgumentException.class);
    }

    static Stream<byte[]> malformedUtf8() {
        return Stream.of("80", "c0af", "e282", "eda080", "f4908080", "f09f8c", "e228a1")
                .map(HexFormat.of()::parseHex);
    }

    @ParameterizedTest @ValueSource(strings = {"truncated", "trailing", "concatenated", "crc", "size", "flags"})
    void utf8RetainsTheStrictSingleGzipMemberAndIntegrityGuards(String mutation) {
        String source = "retained original 🌊";
        String valid = utf8Payload(source, source.getBytes(StandardCharsets.UTF_8));
        byte[] bytes = Base64.getDecoder().decode(json.readTree(valid).path("data").asString());
        byte[] changed = switch (mutation) {
            case "truncated" -> Arrays.copyOf(bytes, bytes.length - 1);
            case "trailing" -> Arrays.copyOf(bytes, bytes.length + 1);
            case "concatenated" -> {
                byte[] two = Arrays.copyOf(bytes, bytes.length * 2);
                System.arraycopy(bytes, 0, two, bytes.length, bytes.length);
                yield two;
            }
            default -> bytes.clone();
        };
        if (mutation.equals("crc")) changed[changed.length - 8] ^= 1;
        if (mutation.equals("size")) changed[changed.length - 4] ^= 1;
        if (mutation.equals("flags")) changed[3] = 8;
        String poisoned = change(valid, value -> value.put("data", Base64.getEncoder().encodeToString(changed)));
        assertThatThrownBy(() -> codec.decodePrompt(encoded(), poisoned)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void utf8CannotBypassDeclaredCodeUnitCountsOrTheBoundedInflationSize() {
        String source = "🌊";
        String valid = utf8Payload(source, source.getBytes(StandardCharsets.UTF_8));
        for (int characters : List.of(0, 1, 3, FIELD_LIMIT + 1)) {
            String poisoned = change(valid, value -> value.put("characters", characters));
            assertThatThrownBy(() -> codec.decodePrompt(encoded(), poisoned)).isInstanceOf(IllegalArgumentException.class);
        }
        String bomb = utf8Payload("x", new byte[FIELD_LIMIT * 3 + 1]);
        assertThatThrownBy(() -> codec.decodePrompt(encoded(), bomb)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest @ValueSource(strings = {"hash", "unknown", "fractional", "negative", "duplicate", "trailing-json"})
    void utf8MetadataRemainsStrict(String mutation) {
        String valid = utf8Payload("original", "original".getBytes(StandardCharsets.UTF_8));
        String poisoned = switch (mutation) {
            case "duplicate" -> valid.substring(0, valid.length() - 1) + ",\"characters\":8}";
            case "trailing-json" -> valid + " {}";
            default -> change(valid, value -> {
                switch (mutation) {
                    case "hash" -> value.put("sha256", "0".repeat(64));
                    case "unknown" -> value.put("ignored", true);
                    case "fractional" -> value.put("characters", 1.5);
                    case "negative" -> value.put("characters", -1);
                }
            });
        };
        assertThatThrownBy(() -> codec.decodePrompt(encoded(), poisoned)).isInstanceOf(IllegalArgumentException.class);
    }

    private JsonNode fixture() throws Exception {
        try (var input = getClass().getResourceAsStream("/recovery/scenario-bp1530-checkpoint.json")) {
            assertThat(input).isNotNull();
            return json.readTree(input);
        }
    }

    private String utf8Payload(String declared, byte[] data) {
        try {
            var output = new ByteArrayOutputStream();
            try (var gzip = new GZIPOutputStream(output)) { gzip.write(data); }
            var node = json.createObjectNode();
            node.put("format", "gzip-utf8-v2").put("characters", declared.length())
                    .put("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(declared.getBytes(StandardCharsets.UTF_16BE))))
                    .put("data", Base64.getEncoder().encodeToString(output.toByteArray()));
            return json.writeValueAsString(node);
        } catch (Exception unexpected) { throw new AssertionError(unexpected); }
    }

    private String change(String original, Consumer<ObjectNode> change) {
        var value = (ObjectNode) json.readTree(original);
        change.accept(value);
        return json.writeValueAsString(value);
    }
}
