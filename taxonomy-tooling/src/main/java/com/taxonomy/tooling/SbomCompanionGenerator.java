package com.taxonomy.tooling;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Generates a CycloneDX SBOM companion without vulnerability or exploitability
 * assertions. An empty vulnerabilities array explicitly means not assessed.
 */
public final class SbomCompanionGenerator {

    static final String GENERATOR_NAME = "taxonomy-sbom-companion-generator";
    static final String GENERATOR_VERSION = "2.0.0";
    static final String ASSESSMENT_POLICY =
            "No vulnerability scan or exploitability assessment is represented "
                    + "by this document. An empty vulnerabilities array is not "
                    + "evidence that the release has no known or exploitable "
                    + "vulnerabilities.";

    private SbomCompanionGenerator() {
    }

    /**
     * Generates a reproducible companion whose identity is derived from the
     * exact source SBOM. A source marked as reproducible may omit its timestamp;
     * the companion then also omits that optional field.
     */
    public static Result generate(
            Path sbomPath,
            Path outputPath) throws IOException {
        return generateInternal(
                sbomPath,
                outputPath,
                null,
                null,
                true,
                SbomCompanionGenerator::writeAtomically);
    }

    /** Generates a companion with an explicit identity for deterministic tests. */
    public static Result generate(
            Path sbomPath,
            Path outputPath,
            Instant timestamp,
            UUID serialNumber) throws IOException {
        return generateInternal(
                sbomPath,
                outputPath,
                timestamp,
                serialNumber,
                false,
                SbomCompanionGenerator::writeAtomically);
    }

    static Result generate(
            Path sbomPath,
            Path outputPath,
            Instant timestamp,
            UUID serialNumber,
            CompanionWriter writer) throws IOException {
        return generateInternal(
                sbomPath,
                outputPath,
                timestamp,
                serialNumber,
                false,
                writer);
    }

    private static Result generateInternal(
            Path sbomPath,
            Path outputPath,
            Instant timestamp,
            UUID serialNumber,
            boolean deriveIdentity,
            CompanionWriter writer) throws IOException {
        Path sbom = sbomPath.toAbsolutePath().normalize();
        Path output = outputPath.toAbsolutePath().normalize();
        if (sbom.equals(output)) {
            throw new IllegalArgumentException(
                    "SBOM companion output must differ from the source SBOM");
        }

        try {
            CompanionWriter effectiveWriter = Objects.requireNonNull(
                    writer, "writer");
            SourceData source = readSource(sbom);
            Instant generatedAt = deriveIdentity
                    ? validatedSourceTimestamp(source)
                    : Objects.requireNonNull(timestamp, "timestamp")
                            .truncatedTo(ChronoUnit.SECONDS);
            UUID companionId = deriveIdentity
                    ? deterministicSerial(source)
                    : Objects.requireNonNull(serialNumber, "serialNumber");

            LinkedHashMap<String, Object> companion = new LinkedHashMap<>();
            companion.put("bomFormat", "CycloneDX");
            companion.put("specVersion", "1.6");
            companion.put("version", 1L);
            companion.put("serialNumber", "urn:uuid:" + companionId);
            companion.put("metadata", metadata(
                    generatedAt,
                    source.serialNumber(),
                    source.version(),
                    source.sha256()));
            companion.put("vulnerabilities", List.of());

            effectiveWriter.write(
                    output, FlatJson.pretty(companion) + "\n");
            return new Result(
                    output,
                    generatedAt,
                    companionId,
                    source.serialNumber(),
                    source.version(),
                    source.sha256(),
                    source.componentCount());
        } catch (IOException | RuntimeException failure) {
            deleteStaleOutput(output, failure);
            throw failure;
        }
    }

    /** Reuses the generator's exact source identity to verify an archived companion. */
    static void verifyBinding(Path sbom, Path vex) throws IOException {
        if (!"CycloneDX".equals(
                FlatJson.parseObject(Files.readString(sbom)).get("bomFormat"))) {
            throw new IllegalArgumentException("SBOM format differs");
        }
        SourceData source = readSource(sbom);
        Map<String, Object> companion = FlatJson.parseObject(Files.readString(vex));
        if (!"CycloneDX".equals(companion.get("bomFormat"))) {
            throw new IllegalArgumentException("VEX format differs");
        }
        var properties = QualitySite.list(
                QualitySite.object(companion.get("metadata")).get("properties"));
        Map<String, Object> observed = new LinkedHashMap<>();
        for (Object raw : properties) {
            var property = QualitySite.object(raw);
            String name = Objects.toString(property.get("name"), "");
            if (observed.putIfAbsent(name, property.get("value")) != null) {
                throw new IllegalArgumentException("Repeated VEX property");
            }
        }
        if (!source.sha256().equals(observed.get("taxonomy:sbom-sha256"))
                || !source.serialNumber().equals(observed.get("taxonomy:sbom-ref"))
                || !source.version().equals(observed.get("taxonomy:sbom-version"))) {
            throw new IllegalArgumentException("VEX does not bind the exact archived SBOM");
        }
    }

    private static SourceData readSource(Path sbom) throws IOException {
        if (!Files.isRegularFile(sbom)) {
            throw new IllegalArgumentException(
                    "CycloneDX SBOM file is missing: " + sbom);
        }
        byte[] bytes = Files.readAllBytes(sbom);
        Map<String, Object> source = FlatJson.parseObject(
                new String(bytes, StandardCharsets.UTF_8));
        String sourceSerial = scalarText(
                source.get("serialNumber"), "unknown", "serialNumber");
        String sourceVersion = scalarText(
                source.get("version"), "1", "version");
        int componentCount = componentCount(source.get("components"));
        Instant sourceTimestamp = optionalSourceTimestamp(source);
        return new SourceData(
                sourceSerial,
                sourceVersion,
                sha256(bytes),
                componentCount,
                sourceTimestamp,
                isMarkedReproducible(source));
    }

    private static Instant optionalSourceTimestamp(Map<String, Object> source) {
        Object metadataValue = source.get("metadata");
        if (metadataValue == null) {
            return null;
        }
        if (!(metadataValue instanceof Map<?, ?> metadata)) {
            throw new IllegalArgumentException(
                    "CycloneDX SBOM metadata must be an object");
        }
        if (!metadata.containsKey("timestamp")) {
            return null;
        }
        Object timestampValue = metadata.get("timestamp");
        if (!(timestampValue instanceof String timestamp)) {
            throw new IllegalArgumentException(
                    "CycloneDX SBOM metadata.timestamp must be a string");
        }
        try {
            return Instant.parse(timestamp).truncatedTo(ChronoUnit.SECONDS);
        } catch (DateTimeException failure) {
            throw new IllegalArgumentException(
                    "CycloneDX SBOM metadata.timestamp is not an ISO instant: "
                            + timestamp,
                    failure);
        }
    }

    private static boolean isMarkedReproducible(Map<String, Object> source) {
        if (!(source.get("metadata") instanceof Map<?, ?> metadata)
                || !(metadata.get("properties") instanceof List<?> properties)) {
            return false;
        }
        int declarations = 0;
        boolean enabled = false;
        for (Object value : properties) {
            if (value instanceof Map<?, ?> property
                    && "cdx:reproducible".equals(property.get("name"))) {
                declarations++;
                enabled = "enabled".equals(property.get("value"));
            }
        }
        return declarations == 1 && enabled;
    }

    private static Instant validatedSourceTimestamp(SourceData source) {
        if (source.timestamp() == null && !source.reproducible()) {
            throw new IllegalArgumentException(
                    "Reproducible SBOM companion generation requires "
                            + "metadata.timestamp in the source SBOM");
        }
        if ("unknown".equals(source.serialNumber())) {
            throw new IllegalArgumentException(
                    "Reproducible SBOM companion generation requires "
                            + "serialNumber in the source SBOM");
        }
        return source.timestamp();
    }

    private static UUID deterministicSerial(SourceData source) {
        String name = GENERATOR_NAME + "|" + GENERATOR_VERSION + "|"
                + source.serialNumber() + "|" + source.sha256();
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(
                    "JDK does not provide required SHA-256", impossible);
        }
    }

    private static Map<String, Object> metadata(
            Instant timestamp,
            String sourceSerial,
            String sourceVersion,
            String sourceSha256) {
        LinkedHashMap<String, Object> tools = new LinkedHashMap<>();
        tools.put("components", List.of(toolComponent()));

        LinkedHashMap<String, Object> metadata = new LinkedHashMap<>();
        if (timestamp != null) {
            metadata.put("timestamp", timestamp.toString());
        }
        metadata.put("tools", tools);
        metadata.put("component", applicationComponent());
        metadata.put("properties", List.of(
                property("taxonomy:sbom-ref", sourceSerial),
                property("taxonomy:sbom-version", sourceVersion),
                property("taxonomy:sbom-sha256", sourceSha256),
                property("vex:assessment-status", "not-assessed"),
                property("vex:policy", ASSESSMENT_POLICY)));
        return metadata;
    }

    private static Map<String, Object> toolComponent() {
        LinkedHashMap<String, Object> component = new LinkedHashMap<>();
        component.put("type", "application");
        component.put("name", GENERATOR_NAME);
        component.put("version", GENERATOR_VERSION);
        component.put(
                "description",
                "Links Taxonomy release metadata to its SBOM without making "
                        + "vulnerability or exploitability assertions");
        return component;
    }

    private static Map<String, Object> applicationComponent() {
        LinkedHashMap<String, Object> supplier = new LinkedHashMap<>();
        supplier.put("name", "Carsten Hammer");
        supplier.put("url", List.of("https://github.com/carstenartur"));

        LinkedHashMap<String, Object> component = new LinkedHashMap<>();
        component.put("type", "application");
        component.put("name", "Taxonomy Architecture Analyzer");
        component.put("bom-ref", "taxonomy-app");
        component.put("purl", "pkg:github/carstenartur/Taxonomy");
        component.put("supplier", supplier);
        return component;
    }

    private static Map<String, Object> property(String name, String value) {
        LinkedHashMap<String, Object> property = new LinkedHashMap<>();
        property.put("name", name);
        property.put("value", value);
        return property;
    }

    private static String scalarText(
            Object value,
            String fallback,
            String field) {
        if (value == null) {
            return fallback;
        }
        if (value instanceof String
                || value instanceof Number
                || value instanceof Boolean) {
            return String.valueOf(value);
        }
        throw new IllegalArgumentException(
                "CycloneDX SBOM " + field + " must be a scalar value");
    }

    private static int componentCount(Object value) {
        if (value == null) {
            return 0;
        }
        if (value instanceof List<?> components) {
            return components.size();
        }
        throw new IllegalArgumentException(
                "CycloneDX SBOM components must be an array");
    }

    private static void deleteStaleOutput(Path output, Throwable failure) {
        try {
            Files.deleteIfExists(output);
        } catch (IOException cleanupFailure) {
            failure.addSuppressed(cleanupFailure);
        }
    }

    private static void writeAtomically(Path output, String content)
            throws IOException {
        if (Files.isRegularFile(output)
                && Files.readString(output, StandardCharsets.UTF_8)
                        .equals(content)) {
            return;
        }
        Path parent = output.getParent();
        if (parent == null) {
            throw new IllegalArgumentException(
                    "SBOM companion output has no parent directory: " + output);
        }
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(
                parent, ".taxonomy-sbom-", ".tmp");
        boolean moved = false;
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            try {
                Files.move(
                        temporary,
                        output,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(
                        temporary,
                        output,
                        StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved) {
                Files.deleteIfExists(temporary);
            }
        }
    }

    @FunctionalInterface
    interface CompanionWriter {
        void write(Path output, String content) throws IOException;
    }

    private record SourceData(
            String serialNumber,
            String version,
            String sha256,
            int componentCount,
            Instant timestamp,
            boolean reproducible) {
    }

    /** Timestamp is null only when the reproducible source omits it. */
    public record Result(
            Path output,
            Instant timestamp,
            UUID serialNumber,
            String sourceSerialNumber,
            String sourceVersion,
            String sourceSha256,
            int componentCount) {
    }
}
