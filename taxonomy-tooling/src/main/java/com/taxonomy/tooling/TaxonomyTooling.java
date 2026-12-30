package com.taxonomy.tooling;

import org.w3c.dom.Element;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Entry point for dependency-free release and repository tooling. */
public final class TaxonomyTooling {

    private TaxonomyTooling() {
    }

    public static void main(String[] arguments) {
        int exitCode = run(
                arguments,
                System.getenv(),
                Path.of("."),
                System.out,
                System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(
            String[] arguments,
            Path workingDirectory,
            PrintStream output,
            PrintStream error) {
        return run(arguments, Map.of(), workingDirectory, output, error);
    }

    public static int run(
            String[] arguments,
            Map<String, String> environment,
            Path workingDirectory,
            PrintStream output,
            PrintStream error) {
        if (arguments.length == 0) {
            error.println("Usage: taxonomy-tooling <command> [options]");
            return 2;
        }
        String command = arguments[0];
        String[] commandArguments = java.util.Arrays.copyOfRange(
                arguments, 1, arguments.length);
        return switch (command) {
            case "check-evidence-manifest", "write-quality-manifest" -> EvidenceManifest.run(
                    command, commandArguments, workingDirectory, output, error);
            case "verify-deployment" -> DeploymentVerifier.run(
                    commandArguments, environment, workingDirectory, output, error);
            case "render-delivery-state", "render-deploy-url", "render-service-id" ->
                    DeploymentVerifier.renderCommand(
                            command, commandArguments, environment, workingDirectory, output, error);
            case "write-release-image-evidence", "read-evidence-digest", "check-trivy-sarif", "check-trivy-coverage",
                    "storage-contract-selectors" -> ReleaseEvidence.run(
                            command, commandArguments, environment, workingDirectory, output, error);
            case "check-release-delivery-contract", "check-delivery-hardening" -> DeliveryGuards.run(
                    command, workingDirectory, output, error);
            case "generate-quality-site", "verify-quality-publication" -> QualitySite.run(
                    command, commandArguments, workingDirectory, output, error);
            case "resolve-product-artifact" -> PinnedArtifactResolver.run(
                    commandArguments, workingDirectory, output, error);
            case "release-resources" -> ReleaseResourceSampler.run(
                    commandArguments, environment, workingDirectory, output, error);
            case "native-installation" -> NativeInstallationSnapshot.run(
                    commandArguments, workingDirectory, output, error);
            case "resolve-release-parameters" -> resolveReleaseParameters(
                    commandArguments, environment, workingDirectory, error);
            case "sync-dependency-pins" -> DependencyPins.run(
                    commandArguments, workingDirectory, output, error);
            case "check-version-state" -> checkVersionState(
                    commandArguments, workingDirectory, output, error);
            case "check-release-plan" -> checkReleasePlan(
                    commandArguments, workingDirectory, output, error);
            case "check-release-history" -> checkReleaseHistory(
                    commandArguments, workingDirectory, output, error);
            case "check-admbw-source", "compare-archimate-consumer" ->
                    ArchitectureExchangeChecks.run(command, commandArguments, workingDirectory, output, error);
            case "inventory-catalogue-sources" -> CatalogueSourceInventory.run(commandArguments, workingDirectory, output, error);
            case "prepare-catalogue-context" -> CatalogueContextPreparation.run(
                    commandArguments, environment, workingDirectory, output, error);
            case "prepare-fitsm-processes" -> FitSmProcessInventory.run(commandArguments, workingDirectory, output, error);
            case "prepare-catalogue-release" -> CatalogueReleasePreparation.run(commandArguments, workingDirectory, output, error);
            case "compare-catalogue-leaves" -> CatalogueLeafComparison.run(commandArguments, workingDirectory, output, error);
            case "compare-versions" -> compareVersions(commandArguments, error);
            case "read-pom-version" -> readPomVersion(
                    commandArguments, workingDirectory, output, error);
            case "update-release-metadata" -> updateReleaseMetadata(
                    commandArguments, workingDirectory, output, error);
            case "generate-sbom-companion" -> generateSbomCompanion(
                    commandArguments, workingDirectory, output, error);
            case "check-codeql-sarif" -> CodeQlSarifGate.run(
                    commandArguments, workingDirectory, output, error);
            case "check-app-test-shards" -> AppTestShardVerifier.run(
                    commandArguments, environment, workingDirectory, output, error);
            case "plan-ci-verification" -> CiVerificationScope.run(
                    commandArguments, environment, workingDirectory, output, error, false);
            case "check-ci-verification-gate" -> CiVerificationScope.run(
                    commandArguments, environment, workingDirectory, output, error, true);
            case "check-ci-documentation" -> CiDocumentationVerifier.run(
                    commandArguments, environment, workingDirectory, output, error);
            case "check-junit-outcomes" -> JunitOutcomeVerifier.run(
                    commandArguments, workingDirectory, output, error);
            case "check-junit-reports" -> JunitReportVerifier.run(
                    commandArguments, workingDirectory, output, error);
            case "check-scenario-documents" -> ScenarioDocumentQa.run(
                    commandArguments, workingDirectory, output, error);
            default -> {
                error.println("Unknown taxonomy-tooling command: " + command);
                yield 2;
            }
        };
    }

    private static int resolveReleaseParameters(
            String[] rawArguments,
            Map<String, String> environment,
            Path workingDirectory,
            PrintStream error) {
        try {
            Arguments arguments = Arguments.parse(rawArguments);
            Path root = arguments.path("root", workingDirectory)
                    .toAbsolutePath().normalize();
            ReleaseParametersResolver.resolveFromEnvironment(root, environment);
            return 0;
        } catch (IOException | IllegalArgumentException failure) {
            error.println("::error::" + failure.getMessage());
            return 1;
        }
    }

    private static int checkVersionState(
            String[] rawArguments,
            Path workingDirectory,
            PrintStream output,
            PrintStream error) {
        try {
            Arguments arguments = Arguments.parse(rawArguments);
            Path root = arguments.path("root", workingDirectory)
                    .toAbsolutePath().normalize();
            VersionStateVerifier.Verification verification =
                    VersionStateVerifier.verify(
                            root,
                            arguments.required("mode"),
                            arguments.optional("expected-version"),
                            arguments.optional("tag"));
            if (!verification.successful()) {
                error.println("Inconsistent repository version state:");
                for (String failure : verification.failures()) {
                    error.println("- " + failure);
                }
                return 1;
            }
            output.println("Repository version state is consistent: "
                    + verification.version() + " (" + verification.mode() + ").");
            return 0;
        } catch (IOException | IllegalArgumentException failure) {
            error.println("Version-state check failed: " + failure.getMessage());
            return 1;
        }
    }

    private static int checkReleasePlan(
            String[] rawArguments,
            Path workingDirectory,
            PrintStream output,
            PrintStream error) {
        try {
            Arguments arguments = Arguments.parse(rawArguments);
            Path root = arguments.path("root", workingDirectory)
                    .toAbsolutePath().normalize();
            ReleasePlanValidator.Result result = ReleasePlanValidator.validate(
                    root,
                    arguments.required("current-version"),
                    arguments.required("release-version"),
                    arguments.required("next-development-version"),
                    arguments.optionalOrDefault("state", "development"),
                    arguments.booleanValue("require-clean", true));
            output.println("Maven release check passed: "
                    + result.currentVersion() + " -> " + result.releaseVersion()
                    + " -> " + result.nextDevelopmentVersion() + " ("
                    + result.state() + ", " + result.pomCount()
                    + " reactor POMs).");
            return 0;
        } catch (IOException | IllegalArgumentException failure) {
            error.println("Release check failed: " + failure.getMessage());
            return 1;
        }
    }

    private static int checkReleaseHistory(
            String[] rawArguments, Path workingDirectory, PrintStream output, PrintStream error) {
        try {
            Arguments arguments = Arguments.parse(rawArguments);
            Path root = arguments.path("root", workingDirectory).toAbsolutePath().normalize();
            String release = arguments.required("release-commit");
            String main = arguments.required("main-commit");
            boolean handoff = arguments.optional("expected-next-commit") != null
                    || arguments.optional("expected-base-commit") != null;
            String mapped = handoff
                    ? ReleaseHistoryVerifier.verifyHandoff(root, release,
                            arguments.required("expected-next-commit"),
                            arguments.required("expected-base-commit"), main)
                    : ReleaseHistoryVerifier.verifyRelease(root, release, main);
            output.println("Release history verified: " + release + " maps to " + mapped + " in " + main);
            return 0;
        } catch (IllegalArgumentException failure) {
            error.println("Release history check failed: " + failure.getMessage());
            return 1;
        }
    }

    private static int compareVersions(
            String[] rawArguments,
            PrintStream error) {
        try {
            Arguments arguments = Arguments.parse(rawArguments);
            String release = VersionNumbers.normalizeRelease(
                    arguments.required("release-version"), "release_version");
            String next = VersionNumbers.normalizeDevelopment(
                    arguments.required("next-development-version"),
                    "next_development_version",
                    false);
            VersionNumbers.requireNewer(release, next);
            return 0;
        } catch (IllegalArgumentException failure) {
            error.println("::error::" + failure.getMessage());
            return 1;
        }
    }

    private static int readPomVersion(
            String[] rawArguments,
            Path workingDirectory,
            PrintStream output,
            PrintStream error) {
        try {
            Arguments arguments = Arguments.parse(rawArguments);
            String version;
            if (arguments.flag("stdin")) {
                Element project = XmlSupport.parse(System.in).getDocumentElement();
                version = XmlSupport.childText(project, "version");
                if (version.isBlank()) {
                    throw new IllegalArgumentException(
                            "pom.xml has no project version");
                }
            } else {
                version = XmlSupport.rootProjectVersion(
                        arguments.path(
                                "file",
                                workingDirectory.resolve("pom.xml")));
            }
            output.println(version);
            return 0;
        } catch (IOException | IllegalArgumentException failure) {
            error.println("::error::" + failure.getMessage());
            return 1;
        }
    }

    private static int updateReleaseMetadata(
            String[] rawArguments,
            Path workingDirectory,
            PrintStream output,
            PrintStream error) {
        try {
            Arguments arguments = Arguments.parse(rawArguments);
            boolean release = arguments.flag("release");
            String dateText = arguments.optional("date");
            if (!release && dateText != null) {
                throw new IllegalArgumentException(
                        "--date is valid only together with --release");
            }
            LocalDate releaseDate = release
                    ? dateText == null
                            ? LocalDate.now(ZoneOffset.UTC)
                            : LocalDate.parse(dateText)
                    : null;
            ReleaseMetadataUpdater.Result result = ReleaseMetadataUpdater.update(
                    arguments.path("root", workingDirectory),
                    arguments.required("version"),
                    release,
                    releaseDate);
            output.println("Release metadata updated: "
                    + result.version() + " ("
                    + (result.release() ? "release " + result.releaseDate()
                            : "development")
                    + ", " + result.updatedFiles().size() + " files).");
            return 0;
        } catch (IOException | IllegalArgumentException | DateTimeException failure) {
            error.println("::error::" + failure.getMessage());
            return 1;
        }
    }

    private static int generateSbomCompanion(
            String[] rawArguments,
            Path workingDirectory,
            PrintStream output,
            PrintStream error) {
        try {
            Arguments arguments = Arguments.parse(rawArguments);
            Path sbom = arguments.path(
                    "sbom", workingDirectory.resolve("target/taxonomy-sbom.json"));
            Path destination = arguments.path(
                    "output", workingDirectory.resolve("target/taxonomy-vex.json"));
            String timestampText = arguments.optional("timestamp");
            String serialText = arguments.optional("serial-number");
            if ((timestampText == null) != (serialText == null)) {
                throw new IllegalArgumentException(
                        "--timestamp and --serial-number must be supplied together");
            }

            SbomCompanionGenerator.Result result;
            if (timestampText == null) {
                result = SbomCompanionGenerator.generate(sbom, destination);
            } else {
                result = SbomCompanionGenerator.generate(
                        sbom,
                        destination,
                        Instant.parse(timestampText),
                        UUID.fromString(serialText));
            }
            output.println("SBOM companion document generated: " + result.output());
            output.println("  Vulnerability assessment: not-assessed");
            output.println("  SBOM serial: " + result.sourceSerialNumber());
            output.println("  SBOM SHA-256: " + result.sourceSha256());
            output.println("  Components in SBOM: " + result.componentCount());
            return 0;
        } catch (IOException | IllegalArgumentException | DateTimeException failure) {
            error.println("::error::" + failure.getMessage());
            return 1;
        }
    }

    static final class Arguments {
        private static final Set<String> FLAGS = Set.of("stdin", "release", "visio-only", "reformulation-only");

        private final Map<String, String> values;
        private final Map<String, Boolean> flags;

        private Arguments(
                Map<String, String> values,
                Map<String, Boolean> flags) {
            this.values = values;
            this.flags = flags;
        }

        static Arguments parse(String[] raw) {
            LinkedHashMap<String, String> values = new LinkedHashMap<>();
            LinkedHashMap<String, Boolean> flags = new LinkedHashMap<>();
            for (int index = 0; index < raw.length; index++) {
                String token = raw[index];
                if (!token.startsWith("--") || token.length() == 2) {
                    throw new IllegalArgumentException(
                            "Expected --option, got " + token);
                }
                String name = token.substring(2);
                if (FLAGS.contains(name)) {
                    if (flags.putIfAbsent(name, Boolean.TRUE) != null) {
                        throw new IllegalArgumentException(
                                "Duplicate flag --" + name);
                    }
                    continue;
                }
                if (index + 1 >= raw.length || raw[index + 1].startsWith("--")) {
                    throw new IllegalArgumentException(
                            "Missing value for --" + name);
                }
                if (values.putIfAbsent(name, raw[++index]) != null) {
                    throw new IllegalArgumentException(
                            "Duplicate option --" + name);
                }
            }
            return new Arguments(values, flags);
        }

        String required(String name) {
            String value = values.get(name);
            if (value == null) {
                throw new IllegalArgumentException(
                        "--" + name + " is required");
            }
            return value;
        }

        String optional(String name) {
            return values.get(name);
        }

        String optionalOrDefault(String name, String fallback) {
            String value = values.get(name);
            return value == null ? fallback : value;
        }

        Path path(String name, Path fallback) {
            String value = values.get(name);
            return value == null ? fallback : Path.of(value);
        }

        boolean booleanValue(String name, boolean fallback) {
            String value = values.get(name);
            if (value == null) {
                return fallback;
            }
            if ("true".equalsIgnoreCase(value)) {
                return true;
            }
            if ("false".equalsIgnoreCase(value)) {
                return false;
            }
            throw new IllegalArgumentException(
                    "--" + name + " must be true or false");
        }

        boolean flag(String name) {
            return flags.getOrDefault(name, Boolean.FALSE);
        }
    }
}
