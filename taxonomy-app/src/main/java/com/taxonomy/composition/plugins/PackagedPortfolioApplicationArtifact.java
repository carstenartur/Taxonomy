package com.taxonomy.composition.plugins;

import com.taxonomy.portfolio.service.PortfolioApplicationArtifact;
import com.taxonomy.shared.features.ConditionalOnFeature;
import com.taxonomy.shared.features.FeatureAssembly;
import org.springframework.boot.system.ApplicationHome;
import org.springframework.stereotype.Component;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.TreeMap;
import java.util.jar.JarFile;

/** Combines the launched host with the feature byte identities already verified by startup preflight. */
@Component
@ConditionalOnFeature("portfolio")
public final class PackagedPortfolioApplicationArtifact implements PortfolioApplicationArtifact {
    private final FeatureAssembly.FeatureSet features;
    private boolean checked;
    private String identity;

    public PackagedPortfolioApplicationArtifact(FeatureAssembly.FeatureSet features) {
        this.features = features;
    }

    @Override public synchronized String identity() {
        if (!checked) {
            var host = new ApplicationHome(FeatureAssembly.class).getSource();
            if (host != null && features.has("portfolio") && features.installed().equals(features.artifacts().keySet())) {
                var order = launchedFeatureOrder(host.toPath());
                if (order != null) identity = fingerprint(host.toPath(), features, order);
            }
            checked = true;
        }
        return identity;
    }

    /** Additional loader paths can shadow classes or resources even when all known markers match. */
    private java.util.List<String> launchedFeatureOrder(Path host) {
        if (!(FeatureAssembly.class.getClassLoader() instanceof java.net.URLClassLoader loader)
                || loader.getParent() != ClassLoader.getSystemClassLoader()) return null;
        try {
            if (!Files.isSameFile(Path.of(System.getProperty("java.class.path")), host)) return null;
            String nestedHost = "nested:" + host.toRealPath().toUri().getRawPath() + "/!";
            var order = new java.util.ArrayList<String>();
            for (var url : loader.getURLs()) {
                if ("jar".equals(url.getProtocol()) && url.getPath().startsWith(nestedHost)) continue;
                if (!"file".equals(url.getProtocol())) return null;
                var entry = Path.of(url.toURI());
                if (Files.isDirectory(entry)) {
                    // A directory containing loose classes, configuration or resources is not frozen by the JARs.
                    try (var files = Files.list(entry)) {
                        if (files.anyMatch(file -> !Files.isRegularFile(file) || !file.toString().endsWith(".jar")))
                            return null;
                    }
                } else if (Files.isRegularFile(entry) && entry.toString().endsWith(".jar")) {
                    try (var archive = new JarFile(entry.toFile())) {
                        if (extendsClasspath(archive.getManifest())) return null;
                    }
                    order.add(HexFormat.of().formatHex(digestFile(entry)));
                } else return null;
            }
            return order;
        } catch (IOException | java.net.URISyntaxException | IllegalArgumentException unavailable) {
            return null;
        }
    }

    private static boolean extendsClasspath(java.util.jar.Manifest manifest) {
        String extra = manifest == null ? null : manifest.getMainAttributes().getValue(java.util.jar.Attributes.Name.CLASS_PATH);
        return extra != null && !extra.isBlank();
    }

    private static byte[] digestFile(Path path) throws IOException {
        var digest = sha256();
        try (var input = new DigestInputStream(Files.newInputStream(path), digest)) {
            input.transferTo(OutputStream.nullOutputStream());
        }
        return digest.digest();
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static String fingerprint(Path host, FeatureAssembly.FeatureSet features, java.util.List<String> order) {
        if (!features.has("portfolio") || !features.installed().equals(features.artifacts().keySet())
                || !Files.isRegularFile(host)) return null;
        var known = features.artifacts().values().stream().map(feature -> feature.artifactSha256()).sorted().toList();
        if (!known.equals(order.stream().sorted().toList())) return null;
        try (var jar = new JarFile(host.toFile())) {
            var manifest = jar.getManifest();
            if (manifest == null || extendsClasspath(manifest) || !"com.taxonomy.TaxonomyApplication".equals(manifest.getMainAttributes().getValue("Start-Class"))
                    || jar.getEntry("BOOT-INF/classes/com/taxonomy/TaxonomyApplication.class") == null
                    || jar.getEntry("BOOT-INF/lib/") == null) return null;
            var digest = sha256();
            byte[] hostDigest = digestFile(host);
            try (var fields = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), digest))) {
                fields.writeUTF("portfolio-packaged-runtime-v1");
                fields.write(hostDigest);
                for (String externalJar : order) fields.writeUTF(externalJar);
                for (var entry : new TreeMap<>(features.artifacts()).entrySet()) {
                    var feature = entry.getValue();
                    if (!feature.id().equals("taxonomy.feature." + entry.getKey())) return null;
                    fields.writeUTF(feature.id());
                    fields.writeUTF(feature.version());
                    fields.writeUTF(feature.artifactSha256());
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException unavailable) {
            return null;
        }
    }
}
