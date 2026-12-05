package com.taxonomy.tooling;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Map;
import java.util.zip.*;

import static org.assertj.core.api.Assertions.assertThat;

class ArchitectureExchangeChecksTest {
    @TempDir Path root;
    private static final String MDG = "NAFv4-ADMBw-MDG-2026.05.xml";
    private record Result(int status, String json) { }

    private Result run(String... args) {
        var output = new ByteArrayOutputStream();
        int status = TaxonomyTooling.run(args, root, new PrintStream(output), new PrintStream(OutputStream.nullOutputStream()));
        return new Result(status, output.toString(StandardCharsets.UTF_8));
    }

    @Test void mdgComparesBothZipTransportsAndKeepsAllOtherContentSignificant() throws Exception {
        String source = "<MDG.Technology><Documentation id='ADMBw' version='2026.05' supportURI='vendor'/><Profile>Fähigkeit</Profile></MDG.Technology>";
        var data = source.getBytes(StandardCharsets.UTF_8);
        var fixture = root.resolve("taxonomy-sparx-mapping/src/test/resources/admbw/" + MDG + ".gz");
        Files.createDirectories(fixture.getParent());
        gzip(fixture, source.replace("id='ADMBw' version='2026.05' supportURI='vendor'", "supportURI='local' version='2026.05' id='ADMBw'").getBytes(StandardCharsets.UTF_8));
        try (var zip = new ZipOutputStream(Files.newOutputStream(root.resolve("official.zip")))) {
            zip.putNextEntry(new ZipEntry(MDG)); zip.write(data); zip.closeEntry();
        }
        var plain = run("check-admbw-source","official.zip");
        assertThat(plain.status()).isZero();
        assertThat(FlatJson.parseObject(plain.json())).containsEntry("edition","2026.05").containsEntry("equal",true);
        gzip(root.resolve("official.gz"), Files.readAllBytes(root.resolve("official.zip")));
        assertThat(run("check-admbw-source","official.gz")).isEqualTo(plain);
        gzip(fixture, source.replace("Fähigkeit","Aktivität").getBytes(StandardCharsets.UTF_8));
        var changed = run("check-admbw-source","official.zip");
        assertThat(changed.status()).isEqualTo(1);
        assertThat(FlatJson.parseObject(changed.json())).containsEntry("equal",false);
    }

    @Test void consumerCountsOccurrencesSeparatelyFromWhitespaceAndIgnoresForeignElements() throws Exception {
        String model = """
                <model xmlns="http://www.opengroup.org/xsd/archimate/3.0/" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
                <propertyDefinition identifier="d"><name>evidence</name></propertyDefinition>
                <element identifier="e" xsi:type="BusinessProcess"><properties><property propertyDefinitionRef="d"><value>A B</value></property></properties></element>
                <view identifier="v"><node identifier="n" elementRef="e"/><connection identifier="c" relationshipRef="r" source="n" target="n"/></view>
                <relationship identifier="r" xsi:type="Flow" source="e" target="e"/><x:node xmlns:x="urn:foreign"/></model>""";
        var path = root.resolve("before.xml");
        Files.writeString(path, model);
        Files.writeString(root.resolve("after.xml"), model.replace("A B", "A\u00a0B")
                .replace("<node identifier=\"n\" elementRef=\"e\"/>", "")
                .replace("</properties>", "<property propertyDefinitionRef=\"d\"><value>A B</value></property></properties>"));
        assertThat(run("compare-archimate-consumer","before.xml","before.xml","--require-lossless").status()).isZero();
        var result = run("compare-archimate-consumer","before.xml","after.xml");
        assertThat(result.status()).isZero();
        assertThat(run("compare-archimate-consumer","--require-lossless","before.xml","after.xml").status()).isEqualTo(1);
        var comparison = (Map<?,?>) FlatJson.parseObject(result.json()).get("comparison");
        assertThat(count(comparison, "node", "input")).isEqualTo(1);
        assertThat(count(comparison, "node", "missing")).isEqualTo(1);
        assertThat(count(comparison, "propertyValue", "added")).isEqualTo(1);
        assertThat(count(comparison, "propertyValueIgnoringWhitespace", "added")).isEqualTo(1);
        assertThat(count(comparison, "propertyValueIgnoringWhitespace", "missing")).isZero();
        Files.writeString(root.resolve("space.xml"), model.replace("A B", "A\u00a0B"));
        var whitespace = run("compare-archimate-consumer", "before.xml", "space.xml", "--require-lossless");
        assertThat(whitespace.status()).isEqualTo(1);
        var counts = (Map<?,?>) FlatJson.parseObject(whitespace.json()).get("comparison");
        assertThat(count(counts, "propertyValue", "missing")).isEqualTo(1);
        assertThat(count(counts, "propertyValueIgnoringWhitespace", "missing")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"model", "element", "relationship", "view", "node", "connection"})
    void changedNamesAndMissingOrAddedDocumentationFailLosslessComparison(String owner) throws IOException {
        String kind = switch (owner) {
            case "node", "connection" -> "label";
            default -> "name";
        };
        String translation = "<documentation xml:lang='en'>Evidence</documentation>";
        String content = "<" + kind + ">Quelle</" + kind + "><documentation>Beleg</documentation>" + translation;
        String body = owner.equals("model") ? content : "<" + owner + " identifier='x'>" + content + "</" + owner + ">";
        String model = "<model xmlns='http://www.opengroup.org/xsd/archimate/3.0/' identifier='m' xml:lang='de'>"
                + body + "</model>";
        Files.writeString(root.resolve("before.xml"), model);

        var renamed = strictDifference(model.replace(">Quelle<", ">Umbenannt<"));
        assertThat(count(renamed, kind, "missing")).isEqualTo(1);
        assertThat(count(renamed, kind, "added")).isEqualTo(1);
        var dropped = strictDifference(model.replace(translation, ""));
        assertThat(count(dropped, "documentation", "missing")).isEqualTo(1);
        var duplicated = strictDifference(model.replace(translation, translation + translation));
        assertThat(count(duplicated, "documentation", "added")).isEqualTo(1);
        var untagged = strictDifference(model.replace("xml:lang='en'", "xml:lang=''"));
        assertThat(count(untagged, "documentation", "missing")).isEqualTo(1);
        assertThat(count(untagged, "documentation", "added")).isEqualTo(1);
        assertThat(count(untagged, "documentationIgnoringLanguage", "missing")).isZero();
    }

    @Test void localizedStringsKeepTheirOwnersAndLanguagesIndependentlyOfXmlOrder() throws IOException {
        String model = """
                <model xmlns="http://www.opengroup.org/xsd/archimate/3.0/" identifier="m" xml:lang="de">
                  <elements>
                    <element identifier="a"><name>Quelle A</name><name xml:lang="en">Source</name></element>
                    <element identifier="b"><name>Quelle B</name></element>
                  </elements>
                </model>""";
        Files.writeString(root.resolve("before.xml"), model);
        String reordered = model.replace("<name>Quelle A</name><name xml:lang=\"en\">Source</name>",
                "<name xml:lang=\"EN\">Source</name><name xml:lang=\"de\">Quelle A</name>");
        Files.writeString(root.resolve("after.xml"), reordered);
        assertThat(run("compare-archimate-consumer", "before.xml", "after.xml", "--require-lossless").status()).isZero();
        var moved = strictDifference(model.replace("Quelle A", "temporary").replace("Quelle B", "Quelle A")
                .replace("temporary", "Quelle B"));
        assertThat(count(moved, "name", "missing")).isEqualTo(2);
        assertThat(count(moved, "name", "added")).isEqualTo(2);
    }

    private Map<?,?> strictDifference(String output) throws IOException {
        Files.writeString(root.resolve("after.xml"), output);
        var compared = run("compare-archimate-consumer", "before.xml", "after.xml", "--require-lossless");
        assertThat(compared.status()).isEqualTo(1);
        return (Map<?,?>) FlatJson.parseObject(compared.json()).get("comparison");
    }

    private static int count(Map<?,?> comparison, String group, String key) {
        return ((Number) ((Map<?,?>) comparison.get(group)).get(key)).intValue();
    }

    private static void gzip(Path path, byte[] data) throws IOException {
        try (var out = new GZIPOutputStream(Files.newOutputStream(path))) { out.write(data); }
    }
}
