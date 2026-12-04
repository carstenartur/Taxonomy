package com.taxonomy.composition.plugins;

import com.taxonomy.extension.api.plugin.PluginIdentity;
import com.taxonomy.shared.features.FeatureAssembly;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.HashSet;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarInputStream;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import com.taxonomy.portfolio.service.PortfolioApplicationArtifact;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.assertj.core.api.Assertions.assertThat;

class PortfolioApplicationArtifactTest {
    @TempDir Path directory;

    @Test void onlyAnActualPackagedApplicationSuppliesItsExactBytes() throws Exception {
        Path jar = directory.resolve("app.jar");
        var feature = new PluginIdentity("taxonomy.feature.portfolio", "1", "a".repeat(64));
        var assembly = new FeatureAssembly.FeatureSet(Set.of("portfolio"), Map.of("portfolio", feature));
        assertThat(PackagedPortfolioApplicationArtifact.fingerprint(directory, assembly, List.of(feature.artifactSha256()))).isNull();
        Files.writeString(jar, "placeholder");
        assertThat(PackagedPortfolioApplicationArtifact.fingerprint(jar, assembly, List.of(feature.artifactSha256()))).isNull();
        writeApplication(jar, 1);
        String original = PackagedPortfolioApplicationArtifact.fingerprint(jar, assembly, List.of(feature.artifactSha256()));
        assertThat(original).matches("[a-f0-9]{64}");
        assertThat(PackagedPortfolioApplicationArtifact.fingerprint(jar, assembly, List.of(feature.artifactSha256()))).isEqualTo(original);
        var changed = new PluginIdentity(feature.id(), feature.version(), "b".repeat(64));
        assertThat(PackagedPortfolioApplicationArtifact.fingerprint(jar,
                new FeatureAssembly.FeatureSet(Set.of("portfolio"), Map.of("portfolio", changed)), List.of(changed.artifactSha256()))).isNotEqualTo(original);
        assertThat(PackagedPortfolioApplicationArtifact.fingerprint(jar,
                new FeatureAssembly.FeatureSet(Set.of("portfolio")), List.of())).isNull();
        writeApplication(jar, 2);
        assertThat(PackagedPortfolioApplicationArtifact.fingerprint(jar, assembly, List.of(feature.artifactSha256()))).isNotEqualTo(original);
    }

    /** Run against an actual distribution, including an independently located, mutable feature JAR. */
    @Test
    @EnabledIfSystemProperty(named = "taxonomy.version-reuse.distribution", matches = ".+")
    void propertiesLauncherBindsAllInstalledFeatureBytesAlongsideTheSameHost() throws Exception {
        Path dist = Path.of(System.getProperty("taxonomy.version-reuse.distribution")).toAbsolutePath();
        Path host = dist.resolve("taxonomy-app.jar");
        Path features = Files.createDirectory(directory.resolve("features"));
        Path interop;
        try (var jars = Files.list(dist.resolve("features"))) {
            var installed = jars.filter(path -> path.getFileName().toString().endsWith(".jar")).toList();
            assertThat(installed).isNotEmpty();
            interop = installed.stream().filter(path -> path.getFileName().toString().startsWith("taxonomy-interop-"))
                    .findFirst().orElseThrow();
            for (var input : installed) {
                var out = features.resolve(input.getFileName());
                if (input.getFileName().toString().startsWith("taxonomy-portfolio-"))
                    copyFeature(input, out, true, false);
                else Files.copy(input, out);
            }
        }
        String baseline = run(host, features);
        assertThat(baseline).matches("PACKAGED_IDENTITY [a-f0-9]{64}");
        assertThat(run(host, features)).isEqualTo(baseline);
        copyFeature(interop, features.resolve(interop.getFileName()), false, false);
        assertThat(run(host, features)).matches("PACKAGED_IDENTITY [a-f0-9]{64}").isNotEqualTo(baseline);
        Files.writeString(features.resolve("loose-application.properties"), "extra classpath input");
        assertThat(run(host, features)).isEqualTo("PACKAGED_IDENTITY unavailable");
        Files.delete(features.resolve("loose-application.properties"));
        copyFeature(interop, features.resolve(interop.getFileName()), false, true);
        assertThat(run(host, features)).isEqualTo("PACKAGED_IDENTITY unavailable");
    }

    private String run(Path host, Path features) throws Exception {
        Path log = Files.createTempFile(directory, "launcher-output-", ".txt");
        var child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx96m", "-XX:ActiveProcessorCount=2", "-Dloader.path=" + features,
                "-Dloader.main=" + PortfolioApplicationArtifactProbe.class.getName(), "-jar", host.toString())
                .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertThat(child.waitFor(45, TimeUnit.SECONDS)).isTrue();
            String output = Files.readString(log);
            assertThat(child.exitValue()).as(output).isZero();
            return output.lines().filter(line -> line.matches("PACKAGED_IDENTITY ([a-f0-9]{64}|unavailable)"))
                    .findFirst().orElseThrow();
        } finally {
            if (child.isAlive()) child.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        }
    }

    private static void copyFeature(Path original, Path target, boolean addProbe, boolean extraClasspath) throws Exception {
        var classes = List.of(PortfolioApplicationArtifact.class, PortfolioApplicationArtifactProbe.class,
                PackagedPortfolioApplicationArtifact.class);
        var added = new HashSet<String>();
        if (addProbe) classes.forEach(type -> added.add(type.getName().replace('.', '/') + ".class"));
        Manifest manifest;
        try (var jar = new java.util.jar.JarFile(original.toFile())) { manifest = jar.getManifest(); }
        if (extraClasspath) manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, "unverified-dependency.jar");
        try (var source = new JarInputStream(Files.newInputStream(original));
             var out = new JarOutputStream(Files.newOutputStream(target), manifest)) {
            for (var entry = source.getNextJarEntry(); entry != null; entry = source.getNextJarEntry()) {
                if (added.contains(entry.getName())) continue;
                out.putNextEntry(new JarEntry(entry.getName()));
                source.transferTo(out);
                out.closeEntry();
            }
            if (addProbe) {
                for (String name : added) {
                    out.putNextEntry(new JarEntry(name));
                    try (var input = PortfolioApplicationArtifactTest.class.getClassLoader().getResourceAsStream(name)) {
                        java.util.Objects.requireNonNull(input).transferTo(out);
                    }
                    out.closeEntry();
                }
            } else {
                out.putNextEntry(new JarEntry("META-INF/distribution-identity-test"));
                out.write("changed external feature".getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
    }

    private static void writeApplication(Path jar, int content) throws Exception {
        var manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("Start-Class", "com.taxonomy.TaxonomyApplication");
        try (var stream = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            for (String name : java.util.List.of("BOOT-INF/classes/", "BOOT-INF/lib/", "BOOT-INF/classes/com/taxonomy/TaxonomyApplication.class")) {
                stream.putNextEntry(new JarEntry(name));
                if (!name.endsWith("/")) stream.write(content);
                stream.closeEntry();
            }
        }
    }
}
