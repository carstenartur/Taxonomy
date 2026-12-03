package com.taxonomy.tooling;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SbomCompanionIdempotencyTest {

    @Test
    void reproducibleSourceWithoutTimestampKeepsStableExactSourceBinding(
            @TempDir Path root) throws Exception {
        Path sbom = root.resolve("taxonomy-sbom.json");
        Path output = root.resolve("taxonomy-vex.json");
        // CycloneDX 2.9.3 omits the timestamp when Maven enables reproducible output.
        String source = """
                {
                  "bomFormat": "CycloneDX",
                  "specVersion": "1.6",
                  "serialNumber": "urn:uuid:88a8108e-3581-3b46-bcb1-0c6b7719ab28",
                  "version": 1,
                  "metadata": {
                    "properties": [{"name": "cdx:reproducible", "value": "enabled"}]
                  },
                  "components": [{"name": "one"}]
                }
                """;
        Files.writeString(sbom, source, StandardCharsets.UTF_8);

        var first = SbomCompanionGenerator.generate(sbom, output);
        byte[] firstBytes = Files.readAllBytes(output);
        var companion = FlatJson.parseObject(Files.readString(output));
        assertThat(((Map<?, ?>) companion.get("metadata")).containsKey("timestamp")).isFalse();
        assertThat(first.timestamp()).isNull();
        assertThat(Files.readString(sbom)).isEqualTo(source);
        SbomCompanionGenerator.verifyBinding(sbom, output);

        FileTime retainedTimestamp = FileTime.from(Instant.parse("2020-01-02T03:04:05Z"));
        Files.setLastModifiedTime(output, retainedTimestamp);
        var repeated = SbomCompanionGenerator.generate(sbom, output);
        assertThat(repeated.serialNumber()).isEqualTo(first.serialNumber());
        assertThat(Files.readAllBytes(output)).isEqualTo(firstBytes);
        assertThat(Files.getLastModifiedTime(output)).isEqualTo(retainedTimestamp);

        Files.writeString(sbom, source.replace("\"one\"", "\"changed\""));
        assertThatThrownBy(() -> SbomCompanionGenerator.verifyBinding(sbom, output))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exact archived SBOM");
        var changed = SbomCompanionGenerator.generate(sbom, output);
        assertThat(changed.sourceSha256()).isNotEqualTo(first.sourceSha256());
        assertThat(changed.serialNumber()).isNotEqualTo(first.serialNumber());
        SbomCompanionGenerator.verifyBinding(sbom, output);
    }

    @Test
    void missingOrMalformedTimestampStillFailsWithoutAnUnambiguousReproducibleSource(
            @TempDir Path root) throws Exception {
        Path sbom = root.resolve("source.json");
        Path output = root.resolve("companion.json");
        String enabled = "{\"name\":\"cdx:reproducible\",\"value\":\"enabled\"}";
        for (String metadata : List.of(
                "{}",
                "{\"properties\":[{\"name\":\"cdx:reproducible\",\"value\":\"disabled\"}]}",
                "{\"properties\":[" + enabled + "," + enabled + "]}",
                "{\"timestamp\":null,\"properties\":[" + enabled + "]}",
                "{\"timestamp\":42,\"properties\":[" + enabled + "]}",
                "{\"timestamp\":\"not-an-instant\",\"properties\":[" + enabled + "]}")) {
            Files.writeString(sbom, "{\"serialNumber\":\"urn:uuid:source\",\"metadata\":"
                    + metadata + ",\"components\":[]}");
            Files.writeString(output, "stale");
            assertThatThrownBy(() -> SbomCompanionGenerator.generate(sbom, output))
                    .as(metadata)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("metadata.timestamp");
            assertThat(output).doesNotExist();
        }
    }

    @Test
    void reproducibleSourceStillRequiresItsSerialNumber(@TempDir Path root) throws Exception {
        Path sbom = root.resolve("source.json");
        Path output = root.resolve("companion.json");
        Files.writeString(sbom, """
                {"metadata":{"properties":[{"name":"cdx:reproducible","value":"enabled"}]},
                 "components":[]}
                """);
        Files.writeString(output, "stale");
        assertThatThrownBy(() -> SbomCompanionGenerator.generate(sbom, output))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("serialNumber");
        assertThat(output).doesNotExist();
    }

    @Test
    void identicalSourceTimestampAndSerialProduceByteIdenticalOutput(
            @TempDir Path root) throws Exception {
        Path sbom = root.resolve("taxonomy-sbom.json");
        Path output = root.resolve("taxonomy-vex.json");
        Instant timestamp = Instant.parse("2031-08-15T10:11:12.999Z");
        UUID serial = UUID.fromString(
                "76543210-4321-6789-abcd-0987654321ab");
        Files.writeString(sbom, """
                {
                  "bomFormat": "CycloneDX",
                  "specVersion": "1.6",
                  "serialNumber": "urn:uuid:source",
                  "version": 3,
                  "components": [
                    {"name": "Größe"}
                  ]
                }
                """, StandardCharsets.UTF_8);

        SbomCompanionGenerator.Result result =
                SbomCompanionGenerator.generate(
                        sbom, output, timestamp, serial);
        byte[] first = Files.readAllBytes(output);
        SbomCompanionGenerator.generate(
                sbom, output, timestamp, serial);

        String rendered = Files.readString(output, StandardCharsets.UTF_8);
        assertThat(Files.readAllBytes(output)).isEqualTo(first);
        assertThat(result.componentCount()).isEqualTo(1);
        assertThat(result.sourceSha256()).matches("[0-9a-f]{64}");
        assertThat(rendered)
                .contains("2031-08-15T10:11:12Z")
                .contains("urn:uuid:" + serial)
                .contains(result.sourceSha256())
                .contains("taxonomy:sbom-sha256")
                .doesNotContain("Größe");
    }

    @Test
    void defaultCliGenerationIsStableAndBoundToTheExactSourceSbom(
            @TempDir Path root) throws Exception {
        Path sbom = root.resolve("taxonomy-sbom.json");
        Path output = root.resolve("taxonomy-vex.json");
        Files.writeString(sbom, """
                {
                  "bomFormat": "CycloneDX",
                  "specVersion": "1.6",
                  "serialNumber": "urn:uuid:stable-source",
                  "version": 4,
                  "metadata": {
                    "timestamp": "2031-08-15T10:11:12.999Z"
                  },
                  "components": [
                    {"name": "one"},
                    {"name": "two"}
                  ]
                }
                """, StandardCharsets.UTF_8);
        String[] arguments = {
                "generate-sbom-companion",
                "--sbom", sbom.toString(),
                "--output", output.toString()};
        ByteArrayOutputStream firstOutput = new ByteArrayOutputStream();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();

        int firstExit = TaxonomyTooling.run(
                arguments,
                root,
                new PrintStream(firstOutput, true, StandardCharsets.UTF_8),
                new PrintStream(errors, true, StandardCharsets.UTF_8));
        byte[] first = Files.readAllBytes(output);
        Map<String, Object> firstCompanion = FlatJson.parseObject(
                Files.readString(output, StandardCharsets.UTF_8));
        String firstSerial = String.valueOf(firstCompanion.get("serialNumber"));
        FileTime retainedTimestamp = FileTime.from(
                Instant.parse("2020-01-02T03:04:05Z"));
        Files.setLastModifiedTime(output, retainedTimestamp);

        int secondExit = TaxonomyTooling.run(
                arguments,
                root,
                new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(errors, true, StandardCharsets.UTF_8));

        assertThat(firstExit).isZero();
        assertThat(secondExit).isZero();
        assertThat(errors.toString(StandardCharsets.UTF_8)).isEmpty();
        assertThat(Files.readAllBytes(output)).isEqualTo(first);
        assertThat(Files.getLastModifiedTime(output))
                .isEqualTo(retainedTimestamp);
        assertThat(firstOutput.toString(StandardCharsets.UTF_8))
                .contains("SBOM SHA-256:");
        assertThat(firstSerial)
                .matches("urn:uuid:[0-9a-f]{8}-[0-9a-f]{4}-3[0-9a-f]{3}-"
                        + "[89ab][0-9a-f]{3}-[0-9a-f]{12}");

        Map<String, Object> companion = FlatJson.parseObject(
                Files.readString(output, StandardCharsets.UTF_8));
        assertThat(companion.get("serialNumber")).isEqualTo(firstSerial);
        @SuppressWarnings("unchecked")
        Map<String, Object> metadata =
                (Map<String, Object>) companion.get("metadata");
        assertThat(metadata.get("timestamp"))
                .isEqualTo("2031-08-15T10:11:12Z");
    }
}
