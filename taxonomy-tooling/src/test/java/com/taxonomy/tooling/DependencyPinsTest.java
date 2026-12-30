package com.taxonomy.tooling;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class DependencyPinsTest {
    private static final String UI = ".github/ui-verification-pom.xml";
    private static final String ALFABET = "plugins/taxonomy-alfabet-plugin/pom.xml";
    private static final String LEANIX = "plugins/taxonomy-leanix-plugin/pom.xml";

    @TempDir Path root;
    private final ByteArrayOutputStream log = new ByteArrayOutputStream();

    @BeforeEach void copyPoms() throws Exception {
        for (String file : List.of("pom.xml", "taxonomy-tooling/pom.xml", UI, ALFABET, LEANIX)) {
            Files.createDirectories(root.resolve(file).getParent());
            Files.copy(JavascriptJUnitBridge.root().resolve(file), root.resolve(file));
        }
    }

    private int sync(String... arguments) {
        try (var stream = new PrintStream(log, true, UTF_8)) {
            return TaxonomyTooling.run(arguments, root, stream, stream);
        }
    }

    @Test void checkIsReadOnlyAndRepairPreservesEveryOtherByte() throws Exception {
        var mirrors = List.of(UI, ALFABET, LEANIX);
        for (String file : mirrors) {
            var path = root.resolve(file);
            String altered = Files.readString(path).replaceFirst(file.equals(UI)
                    ? "(<spring-boot\\.version>)[^<]+"
                    : "(<artifactId>httpclient5</artifactId>\\s*<version>)[^<]+", "$1" + "0.0.0-test");
            Files.writeString(path, altered);
        }
        assertEquals(1, sync("sync-dependency-pins"));
        for (String file : mirrors) {
            assertTrue(Files.readString(root.resolve(file)).contains("0.0.0-test"));
            assertTrue(log.toString(UTF_8).contains(file));
        }
        assertEquals(0, sync("sync-dependency-pins", "--write"), log.toString(UTF_8));
        assertEquals(0, sync("sync-dependency-pins"));
        assertEquals(0, sync("sync-dependency-pins", "--write"));
        for (String file : mirrors) {
            assertEquals(-1L, Files.mismatch(JavascriptJUnitBridge.root().resolve(file), root.resolve(file)));
        }
    }

    @Test void invalidPluginStopsRepairBeforeChangingOtherFiles() throws Exception {
        var ui = root.resolve(UI);
        String drift = Files.readString(ui).replaceFirst(
                "<spring-boot\\.version>[^<]+", "<spring-boot.version>0.0.0-test");
        Files.writeString(ui, drift);
        var plugin = root.resolve(LEANIX);
        Files.writeString(plugin, Files.readString(plugin).replace(
                "org.apache.httpcomponents.client5", "other.group"));
        assertEquals(1, sync("sync-dependency-pins", "--write"));
        assertEquals(drift, Files.readString(ui));
        assertEquals(2, sync("sync-dependency-pins", "--write", "unexpected"));
    }
}
