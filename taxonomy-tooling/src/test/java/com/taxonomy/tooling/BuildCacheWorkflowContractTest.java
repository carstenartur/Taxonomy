package com.taxonomy.tooling;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.util.concurrent.TimeUnit;
import java.nio.file.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

class BuildCacheWorkflowContractTest {
    private static final List<String> STANDALONE_PLUGINS = List.of("leanix", "alfabet", "sparx");

    @Test void exportedDockerDependenciesPrecedeAllSourcesAndCommitArguments() throws Exception {
        String docker = Files.readString(root().resolve("Dockerfile"));
        int seed = docker.indexOf("org.apache.maven.plugins:maven-dependency-plugin:3.11.0:go-offline");
        assertThat(seed).as("external dependencies live in an exportable image layer").isPositive();
        assertThat(seed).isLessThan(docker.indexOf("COPY taxonomy-tooling/src"));
        assertThat(seed).isLessThan(docker.indexOf("ARG VCS_REF"));
        assertThat(docker).contains("-DexcludeReactor=true", "-DexcludeGroupIds=com.taxonomy");
        assertThat(docker).doesNotContain("--mount=type=cache,target=/root/.m2/repository");
        assertThat(docker).contains("./mvnw -q -DskipTests package");
    }
    @Test void dockerWrapperBootstrapPrecedesDescriptorsAndPropagatesFailure(@TempDir Path fixture) throws Exception {
        String docker = Files.readString(root().resolve("Dockerfile"));
        int start = docker.indexOf("RUN MVNW_VERBOSE=true ./mvnw -B -ntp --version");
        assertThat(start).as("the pinned wrapper has a required bootstrap layer").isPositive();
        assertThat(start).isGreaterThan(docker.indexOf("RUN chmod +x mvnw"));
        assertThat(start).isLessThan(docker.indexOf("COPY pom.xml"));
        String command = docker.substring(start + "RUN ".length(), docker.indexOf("\n\n", start));
        Path wrapper = Files.writeString(fixture.resolve("mvnw"), """
                #!/bin/sh
                printf '%s\\n' "$*" >> calls
                printf '%s\\n' "$MVNW_VERBOSE" >> verbosity
                exit "$WRAPPER_BOOTSTRAP_EXIT"
                """);
        assertThat(wrapper.toFile().setExecutable(true)).isTrue();

        for (int code : List.of(0, 23)) {
            Files.deleteIfExists(fixture.resolve("calls"));
            Files.deleteIfExists(fixture.resolve("verbosity"));
            ProcessBuilder process = new ProcessBuilder("sh", "-c", command).directory(fixture.toFile());
            process.environment().put("WRAPPER_BOOTSTRAP_EXIT", Integer.toString(code));
            process.redirectErrorStream(true).redirectOutput(fixture.resolve("log").toFile());
            Process bootstrap = process.start();
            assertThat(bootstrap.waitFor(10, TimeUnit.SECONDS)).isTrue();
            assertThat(bootstrap.exitValue()).as("wrapper exit %s must propagate", code).isEqualTo(code);
            assertThat(Files.readAllLines(fixture.resolve("calls"))).containsExactly("-B -ntp --version");
            assertThat(Files.readAllLines(fixture.resolve("verbosity"))).containsExactly("true");
        }
    }
    @Test void dockerDependencySeedKeepsArtifactsWithoutCachingFailedLookups(@TempDir Path fixture) throws Exception {
        String docker = Files.readString(root().resolve("Dockerfile"));
        int start = docker.indexOf("RUN ./mvnw -B -ntp org.apache.maven.plugins:maven-dependency-plugin:");
        String command = docker.substring(start + "RUN ".length(), docker.indexOf("\n\n", start));
        Path repository = fixture.resolve(".m2/repository");
        Path parent = repository.resolve("org/springframework/boot/spring-boot-starter-parent/4.1.2");
        Path marker = parent.resolve("spring-boot-starter-parent-4.1.2.pom.lastUpdated");
        Path artifact = repository.resolve("org/example/resolved/1.0/resolved-1.0.jar");
        Files.createDirectories(parent);
        Files.createDirectories(artifact.getParent());
        Files.writeString(marker, "https\\://repo.maven.apache.org/maven2/.error=\n");
        Files.writeString(artifact, "resolved dependency");
        Path wrapper = Files.writeString(fixture.resolve("mvnw"), "#!/bin/sh\nexit 1\n");
        assertThat(wrapper.toFile().setExecutable(true)).isTrue();

        ProcessBuilder process = new ProcessBuilder("sh", "-c", command).directory(fixture.toFile());
        process.environment().put("HOME", fixture.toString());
        process.redirectErrorStream(true).redirectOutput(fixture.resolve("log").toFile());
        Process seeded = process.start();
        assertThat(seeded.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(seeded.exitValue()).isZero();
        assertThat(marker).doesNotExist();
        assertThat(artifact).hasContent("resolved dependency");
    }

    @Test void packageRetriesOnlyCentralDependencyResetsOnce(@TempDir Path fixture) throws Exception {
        String docker = Files.readString(root().resolve("Dockerfile"));
        int nextStage = docker.indexOf("\nFROM otel/");
        String command = docker.substring(docker.lastIndexOf("\nRUN ", nextStage) + 5, nextStage);
        Path wrapper = fixture.resolve("mvnw");
        Files.writeString(wrapper, """
                #!/bin/sh
                echo "$*" >> calls
                if [ "$(wc -l < calls)" -eq 1 ]; then
                    cat error >&2
                    exit "$FIRST_EXIT"
                fi
                exit "$SECOND_EXIT"
                """);
        assertThat(wrapper.toFile().setExecutable(true)).isTrue();
        String resolution = "[ERROR] Failed to execute goal on project taxonomy-app: Could not resolve dependencies for project com.taxonomy:taxonomy-app:jar:1.0\n";
        String reset = "Could not transfer artifact example:input:jar:1.0 from/to central (https://repo.maven.apache.org/maven2): Connection reset";
        String cached = "[ERROR]     example:input:jar:1.0 failed to transfer during a previous attempt. Original error: " + reset;
        assertPackageAttempts(fixture, command, "", 0, 99, 0, 1);
        assertPackageAttempts(fixture, command, resolution + cached, 1, 0, 0, 2);
        assertPackageAttempts(fixture, command, resolution + "[ERROR]     " + reset, 1, 23, 23, 2);
        assertPackageAttempts(fixture, command, resolution + "[ERROR]     Could not find artifact example:input:jar:1.0", 17, 0, 17, 1);
        assertPackageAttempts(fixture, command, resolution + cached.replace("from/to central", "from/to private"), 17, 0, 17, 1);
        assertPackageAttempts(fixture, command, "[ERROR] Compilation failure\n" + cached, 17, 0, 17, 1);
    }

    private void assertPackageAttempts(Path fixture, String command, String error, int firstExit,
                                       int secondExit, int expectedExit, int attempts) throws Exception {
        Files.deleteIfExists(fixture.resolve("calls"));
        Files.writeString(fixture.resolve("error"), error + "\n");
        ProcessBuilder process = new ProcessBuilder("bash", "-c", command).directory(fixture.toFile());
        process.environment().put("FIRST_EXIT", Integer.toString(firstExit));
        process.environment().put("SECOND_EXIT", Integer.toString(secondExit));
        process.redirectErrorStream(true).redirectOutput(fixture.resolve("log").toFile());
        Process build = process.start();
        assertThat(build.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(build.exitValue()).as(error).isEqualTo(expectedExit);
        assertThat(Files.readAllLines(fixture.resolve("calls"))).containsExactlyElementsOf(
                Collections.nCopies(attempts, "-q -DskipTests package"));
    }

    @Test void everyDependencyCacheKeysStandalonePomAndWrapperInputs() throws Exception {
        try (var files = Files.list(root().resolve(".github/workflows"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".yml")).toList()) {
                String workflow = Files.readString(file);
                for (String step : workflow.split("(?m)^      - ")) {
                    if (step.contains("actions/setup-java@") && step.matches("(?s).*cache: ['\"]?maven.*")) {
                        assertThat(step).as("dependency inputs in %s", file.getFileName()).contains(
                                "cache-dependency-path:", ".github/ui-verification-pom.xml", "**/*-pom.xml",
                                "**/pom.xml", "**/.mvn/wrapper/maven-wrapper.properties", "**/.mvn/extensions.xml");
                    }
                }
            }
        }
    }
    @Test void cacheSeedResolvesSurefirePluginsAndDynamicProvidersForEveryBuild() throws Exception {
        String ci = Files.readString(root().resolve(".github/workflows/ci-cd.yml"));
        String seed = ci.substring(ci.indexOf("id: maven-seed"), ci.indexOf("Save warmed Maven dependency cache"));
        assertThat(seed).contains("for pom in pom.xml .github/ui-verification-pom.xml plugins/*/pom.xml; do",
                "-N -f \"$pom\"", "maven-dependency-plugin:3.11.0:get",
                "'-Dartifact=org.apache.maven.plugins:maven-surefire-plugin:${maven-surefire-plugin.version}'",
                "org.apache.maven.surefire:surefire-junit-platform:${maven-surefire-plugin.version}");
        assertThat(seed.indexOf("org.apache.maven.plugins:maven-surefire-plugin:"))
                .isLessThan(seed.indexOf("surefire-junit-platform"));
        assertThat(seed.indexOf("surefire-junit-platform")).isLessThan(seed.indexOf("echo \"repository="));
        try (var modules = Files.newDirectoryStream(root().resolve("plugins"))) {
            for (Path module : modules) {
                Path pom = module.resolve("pom.xml");
                if (Files.isRegularFile(pom)) {
                    assertThat(Files.readString(pom)).as(pom.toString()).contains(
                            "<artifactId>maven-surefire-plugin</artifactId><version>${maven-surefire-plugin.version}</version>");
                }
            }
        }
        String ui = Files.readString(root().resolve(".github/ui-verification-pom.xml"));
        for (String plugin : List.of("maven-surefire-plugin", "maven-failsafe-plugin")) {
            assertThat(ui).contains("<artifactId>" + plugin + "</artifactId><version>${maven-surefire-plugin.version}</version>");
        }
    }

    @Test void releaseTransitionPluginIsDeclaredForTheSeedAndInvokedWithoutPrefixLookup() throws Exception {
        var tooling = XmlSupport.parse(root().resolve("taxonomy-tooling/pom.xml")).getDocumentElement();
        var plugins = XmlSupport.children(XmlSupport.child(XmlSupport.child(tooling, "build"), "plugins"), "plugin").stream()
                .filter(plugin -> "org.codehaus.mojo".equals(XmlSupport.childText(plugin, "groupId"))
                        && "versions-maven-plugin".equals(XmlSupport.childText(plugin, "artifactId"))).toList();
        assertThat(plugins).as("the normal seed must see the fixture's Versions Plugin in build/plugins").hasSize(1);
        var plugin = plugins.getFirst();
        String version = XmlSupport.childText(plugin, "version");
        assertThat(version).isEqualTo("2.21.0");
        assertThat(XmlSupport.child(plugin, "executions"))
                .as("declaring a release-tool dependency must not change versions during the build").isNull();
        String goal = "org.codehaus.mojo:versions-maven-plugin:" + version + ":set";
        String script = Files.readString(root().resolve(".github/scripts/set-maven-versions.sh"));
        assertThat(script.lines().filter(line -> line.contains(goal)).count())
                .as("the reactor and standalone plugins use the same fully qualified goal").isEqualTo(2);
        assertThat(script).doesNotContain(" versions:set");
    }

    @Test void standaloneShadePluginIsSeededOnlyByTheExplicitDependencyProfile() throws Exception {
        String profileId = "ci-dependency-seed";
        var tooling = XmlSupport.parse(root().resolve("taxonomy-tooling/pom.xml")).getDocumentElement();
        var profiles = XmlSupport.children(XmlSupport.child(tooling, "profiles"), "profile").stream()
                .filter(profile -> profileId.equals(XmlSupport.childText(profile, "id"))).toList();
        assertThat(profiles).as("the standalone packaging plugin needs an explicit seed-only profile").hasSize(1);
        var profile = profiles.getFirst();
        assertThat(XmlSupport.child(profile, "activation")).as("normal builds must not activate the seed profile").isNull();
        var ordinaryPlugins = XmlSupport.children(XmlSupport.child(XmlSupport.child(tooling, "build"), "plugins"), "plugin");
        assertThat(ordinaryPlugins).noneMatch(plugin -> "maven-shade-plugin".equals(XmlSupport.childText(plugin, "artifactId")));
        var seedPlugins = XmlSupport.children(XmlSupport.child(XmlSupport.child(profile, "build"), "plugins"), "plugin");
        assertThat(seedPlugins).hasSize(1);
        var shade = seedPlugins.getFirst();
        assertThat(XmlSupport.childText(shade, "groupId")).isEqualTo("org.apache.maven.plugins");
        assertThat(XmlSupport.childText(shade, "artifactId")).isEqualTo("maven-shade-plugin");
        String version = XmlSupport.childText(shade, "version");
        assertThat(version).isEqualTo("3.6.1");
        assertThat(XmlSupport.child(shade, "executions")).isNull();
        for (String name : STANDALONE_PLUGINS) {
            Path pom = root().resolve("plugins/taxonomy-" + name + "-plugin/pom.xml");
            var project = XmlSupport.parse(pom).getDocumentElement();
            var plugins = XmlSupport.children(XmlSupport.child(XmlSupport.child(project, "build"), "plugins"), "plugin").stream()
                    .filter(plugin -> "org.apache.maven.plugins".equals(XmlSupport.childText(plugin, "groupId"))
                            && "maven-shade-plugin".equals(XmlSupport.childText(plugin, "artifactId"))).toList();
            assertThat(plugins).as("the actual standalone plugin in %s", pom).hasSize(1);
            assertThat(XmlSupport.childText(plugins.getFirst(), "version")).as(pom.toString()).isEqualTo(version);
        }
        String ci = Files.readString(root().resolve(".github/workflows/ci-cd.yml"));
        String seed = workflowStep(ci, "Preload Maven dependencies for full verification");
        String command = seed.substring(seed.indexOf("timeout --foreground"), seed.indexOf("; then"));
        assertThat(command).contains("-Pci," + profileId,
                        "org.apache.maven.plugins:maven-dependency-plugin:3.11.0:go-offline",
                        "org.apache.maven.plugins:maven-dependency-plugin:3.11.0:resolve-plugins")
                .doesNotContain(" package", " verify", " install", " deploy");
        try (var workflows = Files.newDirectoryStream(root().resolve(".github/workflows"), "*.yml")) {
            for (Path workflow : workflows) {
                assertThat(Files.readString(workflow).split(profileId, -1).length - 1)
                        .as("only the dependency producer activates the profile: %s", workflow.getFileName())
                        .isEqualTo(workflow.getFileName().toString().equals("ci-cd.yml") ? 1 : 0);
            }
        }
    }

    @Test void dependencySeedIncludesTheStandalonePluginLibrariesAtTheirActualVersions() throws Exception {
        var tooling = XmlSupport.parse(root().resolve("taxonomy-tooling/pom.xml")).getDocumentElement();
        var profile = XmlSupport.children(XmlSupport.child(tooling, "profiles"), "profile").stream()
                .filter(p -> "ci-dependency-seed".equals(XmlSupport.childText(p, "id"))).findFirst().orElseThrow();
        var seeded = new TreeSet<String>();
        for (var dependency : XmlSupport.children(XmlSupport.child(profile, "dependencies"), "dependency")) {
            assertThat(XmlSupport.childText(dependency, "scope")).isEqualTo("test");
            seeded.add(coordinate(profile, dependency));
        }
        var required = new TreeSet<String>();
        for (String name : STANDALONE_PLUGINS) {
            var plugin = XmlSupport.parse(root().resolve("plugins/taxonomy-" + name + "-plugin/pom.xml")).getDocumentElement();
            for (var dependency : XmlSupport.children(XmlSupport.child(plugin, "dependencies"), "dependency")) {
                if ("com.taxonomy".equals(XmlSupport.childText(dependency, "groupId"))) continue;
                var coordinate = coordinate(plugin, dependency);
                // The reactor already supplies the common test framework and logging API.
                if (!coordinate.startsWith("org.junit.jupiter:junit-jupiter:")
                        && !coordinate.startsWith("org.slf4j:slf4j-api:")) required.add(coordinate);
            }
        }
        assertThat(seeded).containsExactlyElementsOf(required);
    }

    private static String coordinate(org.w3c.dom.Element project, org.w3c.dom.Element dependency) {
        String version = XmlSupport.childText(dependency, "version");
        if (version.startsWith("${") && version.endsWith("}")) {
            version = XmlSupport.childText(XmlSupport.child(project, "properties"), version.substring(2, version.length() - 1));
        }
        assertThat(version).isNotBlank();
        return XmlSupport.childText(dependency, "groupId") + ":" + XmlSupport.childText(dependency, "artifactId") + ":" + version;
    }

    @Test void dependencyCacheHasOneWriterOnlyAfterSuccessfulFullSeed() throws Exception {
        Path root = root();
        assertThat(root.resolve(".mvn/dependency-cache-epoch")).exists();
        int setups = 0;
        try (var files = Files.list(root.resolve(".github/workflows"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".yml")).toList()) {
                for (String step : Files.readString(file).split("(?m)^      - ")) {
                    if (!step.contains("actions/setup-java@") || !step.matches("(?s).*cache: ['\"]?maven.*")) continue;
                    setups++;
                    assertThat(step).as("cache epoch in %s", file.getFileName()).contains(".mvn/dependency-cache-epoch");
                    assertThat(step).as("restore-only setup in %s", file.getFileName()).contains("cache-read-only: true");
                }
            }
        }
        assertThat(setups).as("Maven dependency cache consumers").isGreaterThan(1);
        String ci = Files.readString(root.resolve(".github/workflows/ci-cd.yml"));
        String scope = ci.substring(ci.indexOf("\n  change-scope:"), ci.indexOf("\n  application:"));
        assertThat(scope).contains("id: maven-seed", "continue-on-error: true", "timeout --foreground 12m", "steps.scope.outputs.scope == 'full'",
                "org.apache.maven.plugins:maven-dependency-plugin:3.11.0:go-offline",
                "org.apache.maven.plugins:maven-dependency-plugin:3.11.0:resolve-plugins",
                "steps.maven-seed.outcome == 'success'", "actions/cache/save@",
                "path: ${{ steps.maven-seed.outputs.repository }}", "key: ${{ steps.java-cache.outputs.cache-primary-key }}");
        assertThat(scope.indexOf("Classify the complete source change")).isLessThan(scope.indexOf("id: maven-seed"));
        assertThat(scope.indexOf("id: maven-seed")).isLessThan(scope.indexOf("Save warmed Maven dependency cache"));
        assertThat(scope).contains("id: maven-wrapper-env", "id: maven-wrapper-cache", "lookup-only: true",
                "setup-java-${{ runner.os }}-${{ steps.maven-wrapper-env.outputs.arch }}-maven-wrapper-${{ hashFiles('**/.mvn/wrapper/maven-wrapper.properties') }}",
                "steps.maven-wrapper-cache.outputs.cache-hit != 'true'",
                "path: ${{ steps.maven-wrapper-env.outputs.path }}", "key: ${{ steps.maven-wrapper-cache.outputs.cache-primary-key }}");
        assertThat(scope.indexOf("Compile Maven-owned scope planner")).isLessThan(scope.indexOf("Save Maven wrapper distribution"));
    }
    @Test void constrainedSmokeRestoresTheSameMavenCachesAsTheScopePlanner() throws Exception {
        String planner = workflowStep(Files.readString(root().resolve(".github/workflows/ci-cd.yml")), "Set up Java 25");
        String smoke = workflowStep(Files.readString(root().resolve(".github/workflows/kubernetes-constrained-smoke.yml")),
                "Set up Java 25 for Maven metadata and fixture trust stores");
        String cacheInputs = planner.substring(planner.indexOf("          cache: maven")).stripTrailing();
        assertThat(smoke).as("the host Maven Wrapper and dependencies must reuse the shared read-only cache")
                .contains(cacheInputs);
    }
    @Test void scenarioFallbackUsesOnlyTheCurrentEpochsTrustedMavenSeed() throws Exception {
        String key = "taxonomy-scenario-maven-seed-v1-${{ runner.os }}-${{ runner.arch }}-"
                + "${{ hashFiles('.mvn/dependency-cache-epoch') }}";
        String scenario = Files.readString(root().resolve(".github/workflows/scenario-acceptance.yml"));
        String restore = Arrays.stream(scenario.split("(?m)^      - "))
                .filter(step -> step.contains("Restore Maven dependency seed for this epoch"))
                .findFirst().orElseThrow(() -> new AssertionError("Missing epoch-specific dependency restore"));
        assertThat(restore).contains("actions/cache/restore@", "key: " + key, "path: ~/.m2/repository",
                "steps.java-cache.outputs.cache-hit != 'true'", "hashFiles('.mvn/dependency-cache-epoch') != ''")
                .doesNotContain("restore-keys:");

        String ci = Files.readString(root().resolve(".github/workflows/ci-cd.yml"));
        String lookup = Arrays.stream(ci.split("(?m)^      - "))
                .filter(step -> step.contains("Check Maven dependency seed for this epoch")).findFirst().orElseThrow();
        assertThat(lookup).contains("actions/cache/restore@", "key: " + key, "path: ~/.m2/repository",
                "lookup-only: true", "github.event_name == 'push'", "github.ref == 'refs/heads/main'",
                "hashFiles('.mvn/dependency-cache-epoch') != ''",
                "steps.java-cache.outputs.cache-hit == 'true' || steps.maven-seed.outcome == 'success'")
                .doesNotContain("restore-keys:");
        String save = Arrays.stream(ci.split("(?m)^      - "))
                .filter(step -> step.contains("Save Maven dependency seed for this epoch")).findFirst().orElseThrow();
        assertThat(save).contains("actions/cache/save@", "path: ~/.m2/repository",
                "key: ${{ steps.scenario-maven-seed.outputs.cache-primary-key }}",
                "steps.scenario-maven-seed.outputs.cache-hit != 'true'",
                "steps.scenario-maven-seed.outputs.cache-primary-key != ''");
    }

    @Test void independentJobsRestoreTheSameTrustedSeedOnlyAfterAnExactCacheMiss() throws Exception {
        String key = "taxonomy-scenario-maven-seed-v1-${{ runner.os }}-${{ runner.arch }}-"
                + "${{ hashFiles('.mvn/dependency-cache-epoch') }}";
        int consumers = 0;
        for (String file : List.of("codeql.yml", "document-template-report-e2e.yml", "documentation-screenshots.yml",
                "catalogue-overlay-proposal.yml")) {
            String workflow = Files.readString(root().resolve(".github/workflows/" + file));
            for (String job : workflow.split("(?m)^  [a-z][a-z-]*:\\n")) {
                if (!job.contains("actions/setup-java@")) continue;
                consumers++;
                assertThat(workflowStep(job, "Set up Java 25")).as(file)
                        .contains("id: java-cache", "cache-read-only: true");
                String restore = workflowStep(job, "Restore Maven dependency seed for this epoch");
                assertThat(restore).as(file).contains("actions/cache/restore@", "path: ~/.m2/repository", "key: " + key,
                                "steps.java-cache.outputs.cache-hit != 'true'",
                                "steps.java-cache.outputs.cache-primary-key != ''",
                                "hashFiles('.mvn/dependency-cache-epoch') != ''")
                        .doesNotContain("restore-keys:");
                String cleanup = workflowStep(job, "Discard failed Maven lookups from restored dependencies");
                assertThat(cleanup).as(file).contains("steps.java-cache.outputs.cache-hit == 'true' ||",
                        "steps.scenario-maven-seed.outputs.cache-hit == 'true'",
                        "find \"$HOME/.m2/repository\" -type f -name '*.lastUpdated' -delete");
                assertThat(job.indexOf("Restore Maven dependency seed for this epoch"))
                        .isLessThan(job.indexOf("Discard failed Maven lookups from restored dependencies"));
                assertThat(job.indexOf("Discard failed Maven lookups from restored dependencies"))
                        .isLessThan(job.indexOf("./mvnw"));
                assertThat(job).as("independent consumers must not become cache writers: %s", file)
                        .doesNotContain("actions/cache/save@");
            }
        }
        assertThat(consumers).isEqualTo(5);
    }

    @Test void restoredMavenDependenciesDiscardOnlyNegativeLookups(@TempDir Path fixture) throws Exception {
        String workflow = Files.readString(root().resolve(".github/workflows/codeql.yml"));
        String cleanup = workflowStep(workflow, "Discard failed Maven lookups from restored dependencies");
        String command = cleanup.substring(cleanup.indexOf("run:") + "run:".length()).strip()
                .replace("\"$HOME/.m2/repository\"", "\"$TAXONOMY_MAVEN_REPOSITORY\"");
        Path repository = fixture.resolve("repository");
        Path extension = repository.resolve("org/apache/maven/extensions/maven-build-cache-extension/1.3.0");
        Files.createDirectories(extension);
        Path marker = Files.writeString(extension.resolve("maven-build-cache-extension-1.3.0.pom.lastUpdated"), "cached 429");
        List<Path> retained = new ArrayList<>();
        for (String file : List.of("maven-build-cache-extension-1.3.0.jar", "maven-build-cache-extension-1.3.0.pom",
                "_remote.repositories", "resolver-status.properties")) {
            retained.add(Files.writeString(extension.resolve(file), "resolved dependency"));
        }
        ProcessBuilder process = new ProcessBuilder("bash", "-eu", "-c", command);
        process.environment().put("TAXONOMY_MAVEN_REPOSITORY", repository.toString());
        process.redirectErrorStream(true).redirectOutput(fixture.resolve("log").toFile());
        Process cleaned = process.start();
        assertThat(cleaned.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(cleaned.exitValue()).as(Files.readString(fixture.resolve("log"))).isZero();
        assertThat(marker).doesNotExist();
        for (Path artifact : retained) assertThat(artifact).hasContent("resolved dependency");
    }

    @Test void wrapperCacheProducerAndConsumerUseTheSameRawPathAndKey(@TempDir Path fixture) throws Exception {
        String producer = Files.readString(root().resolve(".github/workflows/ci-cd.yml"));
        String consumer = Files.readString(root().resolve(".github/workflows/dependency-submission.yml"));
        Map<String, String> producerEnvironment = wrapperCacheEnvironment(producer, fixture.resolve("producer"));
        Map<String, String> consumerEnvironment = wrapperCacheEnvironment(consumer, fixture.resolve("consumer"));
        String lookup = workflowStep(producer, "Check Maven wrapper cache");
        String save = workflowStep(producer, "Save Maven wrapper distribution");
        String restore = workflowStep(consumer, "Restore Maven wrapper distribution");
        String producerPath = wrapperCacheInput(lookup, "path", producerEnvironment);

        // actions/cache hashes the raw path input before expanding filesystem patterns.
        assertThat(wrapperCacheInput(restore, "path", consumerEnvironment))
                .as("the consumer must address the producer's cache version, including its raw path")
                .isEqualTo(producerPath);
        assertThat(wrapperCacheInput(save, "path", producerEnvironment)).isEqualTo(producerPath);
        assertThat(Path.of(producerPath).isAbsolute()).as("wrapper cache path is expanded before hashing").isTrue();
        assertThat(wrapperCacheInput(restore, "key", consumerEnvironment))
                .isEqualTo(wrapperCacheInput(lookup, "key", producerEnvironment));
    }

    private Map<String, String> wrapperCacheEnvironment(String workflow, Path output) throws Exception {
        String step = workflowStep(workflow, "Identify Maven wrapper cache");
        String command = step.substring(step.indexOf("run:") + "run:".length()).strip();
        if (command.startsWith("|")) command = command.substring(1).stripIndent();
        Path log = output.resolveSibling(output.getFileName() + ".log");
        ProcessBuilder process = new ProcessBuilder("bash", "-eu", "-c", command)
                .directory(root().toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        process.environment().put("GITHUB_OUTPUT", output.toString());
        Path node = Path.of(JavascriptJUnitBridge.nodeExecutable()).toAbsolutePath();
        process.environment().put("PATH", node.getParent() + ":" + process.environment().getOrDefault("PATH", ""));
        Process identification = process.start();
        assertThat(identification.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(identification.exitValue()).as(Files.readString(log)).isZero();
        Map<String, String> environment = new HashMap<>();
        for (String line : Files.readAllLines(output)) {
            String[] entry = line.split("=", 2);
            environment.put(entry[0], entry[1]);
        }
        assertThat(environment.get("arch")).as("Node architecture was emitted").isNotBlank();
        return environment;
    }

    private String workflowStep(String workflow, String name) {
        return Arrays.stream(workflow.split("(?m)^      - "))
                .filter(step -> step.startsWith("name: " + name + "\n")).findFirst().orElseThrow();
    }

    private String wrapperCacheInput(String step, String name, Map<String, String> environment) {
        String input = step.lines().map(String::strip).filter(line -> line.startsWith(name + ": "))
                .findFirst().orElseThrow().substring(name.length() + 2);
        for (var entry : environment.entrySet()) {
            input = input.replace("${{ steps.maven-wrapper-env.outputs." + entry.getKey() + " }}", entry.getValue());
        }
        return input;
    }

    @Test void browserFreeContractsDoNotRestoreBrowserBinariesAndAppWritesAreDailyMainOnly() throws Exception {
        String ci = Files.readString(root().resolve(".github/workflows/ci-cd.yml"));
        String contracts = ci.substring(ci.indexOf("\n  ui-contracts:"), ci.indexOf("\n  ui-shards:"));
        assertThat(contracts).doesNotContain("~/.cache/ms-playwright");
        String application = ci.substring(ci.indexOf("\n  application:"), ci.indexOf("\n  production-image:"));
        assertThat(application).contains("actions/cache/restore@", "actions/cache/save@", "date -u +%F",
                "github.ref == 'refs/heads/main'", "github.event_name == 'push'", "Cache entries found:", "Rejected artifact restorations:");
        assertThat(application).doesNotContain("maven-build-cache-app-v2-", "maven-build-cache-app-v3-${{ github.sha }}");
    }
    @Test void applicationCacheSummaryCountsOnlyMavenCacheEvents(@TempDir Path fixture) throws Exception {
        String workflow = Files.readString(root().resolve(".github/workflows/ci-cd.yml"));
        int step = workflow.indexOf("      - name: Record Maven cache effectiveness\n");
        int command = workflow.indexOf("        run: |\n", step) + "        run: |\n".length();
        int nextStep = workflow.indexOf("\n      - name:", command);
        Path summary = fixture.resolve("summary");
        Files.writeString(fixture.resolve("application-package.log"), """
                [INFO] Attempting to restore project com.taxonomy:taxonomy-dsl from build cache
                [INFO] Found cached build, restoring com.taxonomy:taxonomy-dsl from cache by checksum 05d9810e3901efd4
                [INFO] Skipping plugin execution (cached): compiler:compile
                [INFO] Attempting to restore project com.taxonomy:taxonomy-templates from build cache
                [INFO] Local build was not found by checksum 27b0522037ffe475 for com.taxonomy:taxonomy-templates
                [INFO] Cache is explicitly disabled on project level for com.taxonomy:taxonomy-app
                [INFO] --- dependency:3.11.0:tree (write-packaged-dependency-policy-tree) @ taxonomy-app ---
                [INFO] Skipping plugin execution
                """);
        ProcessBuilder process = new ProcessBuilder("bash", "-e", "-c", workflow.substring(command, nextStep))
                .directory(fixture.toFile()).redirectErrorStream(true).redirectOutput(fixture.resolve("log").toFile());
        process.environment().put("RUNNER_TEMP", fixture.toString());
        process.environment().put("GITHUB_STEP_SUMMARY", summary.toString());
        process.environment().put("CACHE_EXACT_HIT", "true");
        process.environment().put("CACHE_MATCHED_KEY", "fixture-cache-archive");
        Process build = process.start();
        assertThat(build.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(build.exitValue()).isZero();
        assertThat(Files.readAllLines(summary)).contains(
                "Exact archive hit: true; restored key: fixture-cache-archive",
                "Cache lookup attempts: 2", "Cache entries found: 1", "Cache checksum misses: 1",
                "Project cache disable events: 1", "Rejected artifact restorations: 0", "Cached plugin executions: 1");

        Files.delete(fixture.resolve("application-package.log"));
        Files.delete(summary);
        Process unavailable = process.start();
        assertThat(unavailable.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(unavailable.exitValue()).isZero();
        assertThat(Files.readString(summary)).contains("Maven packaging log unavailable.").doesNotContain("Cache lookup attempts:");
    }
    @Test void deliveryAndReleaseExportBothGraphsWithoutNewPrivileges() throws Exception {
        for (String name : List.of("delivery", "deploy-release")) {
            String workflow = Files.readString(root().resolve(".github/workflows/" + name + ".yml"));
            assertThat(workflow).contains("docker/setup-buildx-action@f87e5991a6d7451dcb8d9637bfbc97413f497069",
                    "driver: docker-container");
            for (String variant : List.of("standard", "onnx")) {
                assertThat(workflow).contains("cache-from: type=gha,scope=taxonomy-production-" + variant + "-v1,version=2",
                        "cache-to: type=gha,scope=taxonomy-production-" + variant + "-v1,version=2,mode=max,ignore-error=true");
            }
        }
    }
    @Test void everyCatalogueShardMustDisableRootAndApplicationResultCaching(@TempDir Path fixture) throws Exception {
        for (String path : List.of(".github/scripts/check-maven-build-cache.mjs", ".mvn/extensions.xml",
                ".mvn/maven-build-cache-config.xml", ".mvn/verification-suites.json", "taxonomy-coverage/pom.xml",
                "taxonomy-build/pom.xml", ".github/ui-verification-pom.xml", "taxonomy-app/pom.xml", "pom.xml",
                ".github/workflows/ci-cd.yml")) {
            Path destination = fixture.resolve(path); Files.createDirectories(destination.getParent());
            Files.copy(root().resolve(path), destination);
        }
        Files.writeString(fixture.resolve(".mvn/verification-suites.json"), """
                {"applicationTestShards":{"groups":{
                  "cache-fixture-a":{"profile":"ci-app-test-shard-cache-fixture-a"},
                  "cache-fixture-b":{"profile":"ci-app-test-shard-cache-fixture-b"}
                }}}
                """);
        assertThat(runCacheContract(fixture)).as("new shard must be rejected without cache guards").isNotZero();
        addFixtureProfiles(fixture.resolve("pom.xml"));
        assertThat(runCacheContract(fixture)).as("application guard is independently required").isNotZero();
        addFixtureProfiles(fixture.resolve("taxonomy-app/pom.xml"));
        assertThat(runCacheContract(fixture)).as("both guards permit the fresh test profiles").isZero();
    }
    private void addFixtureProfiles(Path pom) throws Exception {
        String profiles = """
                <profile><id>ci-app-test-shard-cache-fixture-a</id><properties><maven.build.cache.enabled>false</maven.build.cache.enabled></properties></profile>
                <profile><id>ci-app-test-shard-cache-fixture-b</id><properties><maven.build.cache.enabled>false</maven.build.cache.enabled></properties></profile>
                """;
        Files.writeString(pom, Files.readString(pom).replace("</profiles>", profiles + "</profiles>"));
    }
    private int runCacheContract(Path fixture) throws Exception {
        Path log = fixture.resolve("output");
        Process process = new ProcessBuilder(JavascriptJUnitBridge.nodeExecutable(),
                fixture.resolve(".github/scripts/check-maven-build-cache.mjs").toString())
                .directory(fixture.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        assertThat(process.waitFor(15, TimeUnit.SECONDS)).isTrue();
        return process.exitValue();
    }
    private Path root() { return ReleaseOrchestrationChecks.repositoryRoot(); }
}
