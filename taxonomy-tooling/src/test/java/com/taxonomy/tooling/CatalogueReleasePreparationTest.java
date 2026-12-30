package com.taxonomy.tooling;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CatalogueReleasePreparationTest {
    private static final String BP = "00000000-0000-0000-0000-000000000001";
    private static final String IP = "00000000-0000-0000-0000-000000000002";
    @TempDir Path temp;

    @Test void packagedReportTracksItsWorkbookAndCurrentRelationPack() throws Exception {
        Path data = Path.of("..", "taxonomy-knowledge", "src", "main", "resources", "data");
        var report = FlatJson.parseObject(Files.readString(data.resolve("catalogue-release-coverage-v1.json")));
        var pack = data.resolve("prepared-catalogue-relations-v1.json");
        var workbook = data.resolve("C3_Taxonomy_Catalogue_25AUG2025.xlsx");
        assertThat(report).containsEntry("workbookSha256", CatalogueOverlayProposalGenerator.sha256(workbook))
                .containsEntry("relationsPackSha256", CatalogueOverlayProposalGenerator.sha256(pack));
        var entries = (List<?>) FlatJson.parseObject(Files.readString(pack)).get("entries");
        assertThat(report.get("publishedRelations")).isEqualTo((long) entries.size());
        assertThat(report.get("businessProcesses")).isEqualTo((long) map(report.get("processInventory")).size());
        var crosswalk = map(report.get("crosswalk"));
        assertThat(crosswalk.get("exactMatches")).isEqualTo((long) map(crosswalk.get("matches")).size());
    }

    @Test void guidanceUsesTheReleasedWorkbookAndDefinitionAndOnlyReviewedTerms() throws Exception {
        Path data = Path.of("..", "taxonomy-knowledge", "src", "main", "resources", "data");
        var profile = FlatJson.parseObject(Files.readString(data.resolve("architecture-guidance/naf41.json")));
        var catalogue = FlatJson.parseObject(Files.readString(data.resolve("prepared-catalogue-relations-v1.json")));
        var coverage = FlatJson.parseObject(Files.readString(data.resolve("catalogue-release-coverage-v1.json")));
        assertThat(profile.get("definitionFingerprint")).isEqualTo(catalogue.get("definitionFingerprint"));
        assertThat(profile.get("workbookSha256")).isEqualTo(coverage.get("workbookSha256"));
        assertThat(((List<?>) catalogue.get("workbookSha256")).contains(profile.get("workbookSha256"))).isTrue();
        var eligible = new java.util.HashSet<Object>();
        for (var entry : (List<?>) profile.get("processes")) {
            var process = map(entry);
            var code = process.get("code");
            var source = map(map(coverage.get("processInventory")).get(code));
            for (String field : List.of("row", "descriptionSha256", "reference", "source"))
                assertThat(map(process.get("original")).get(field)).isEqualTo(source.get(field));
            if (List.of("supported", "context").contains(process.get("status"))) eligible.add(code);
        }
        assertThat(eligible).hasSize(8);
        var terms = (List<?>) profile.get("search");
        assertThat(terms).hasSize(32);
        for (var term : terms) assertThat(eligible.containsAll((List<?>) map(term).get("codes"))).isTrue();
    }

    @Test void joinsOnlyByUuidAndKeepsInventoryDistinctFromCitedProcesses() throws Exception {
        var fixture = setup();
        assertThat(run(fixture)).isZero();
        String first = Files.readString(temp.resolve("output.json"));
        var result = FlatJson.parseObject(first);
        assertThat(result).containsEntry("catalogueNodes", 3L).containsEntry("businessProcesses", 2L)
                .containsEntry("processesWithSourceReference", 1L).containsEntry("processesWithDescription", 2L)
                .containsEntry("processesWithPublicationEvidence", 1L).containsEntry("relationsWithPublicationEvidence", 1L)
                .containsEntry("publishedRelations", 2L);
        var crosswalk = map(result.get("crosswalk"));
        assertThat(crosswalk.get("exactMatches")).isEqualTo(2L);
        assertThat(crosswalk.get("c3Uuids")).isEqualTo(3L);
        assertThat(crosswalk.get("changedTitles")).isEqualTo(1L);
        assertThat(crosswalk.get("relationsWithOneMatchedEndpoint")).isEqualTo(1L);
        assertThat(crosswalk.get("relationsWithBothMatchedEndpoints")).isEqualTo(1L);
        var processes = map(result.get("processInventory"));
        assertThat(map(processes.get("BP-1")).get("publications")).isEqualTo(List.of("manual"));
        assertThat(map(processes.get("BP-3")).containsKey("publications")).isFalse();
        assertThat(result.get("processesWithoutPublicationEvidenceOrSourceReference")).isEqualTo(List.of("BP-3"));
        assertThat(map(processes.get("BP-3")).get("descriptionSha256")).isEqualTo(
                CatalogueOverlayProposalGenerator.sha256("Third description".getBytes(StandardCharsets.UTF_8)));
        assertThat(run(fixture)).isZero();
        assertThat(Files.readString(temp.resolve("output.json"))).isEqualTo(first);
        assertThat(run(fixture, "--check")).isZero();
        Files.writeString(temp.resolve("output.json"), "outdated");
        assertThat(run(fixture, "--check")).isEqualTo(1);
        assertThat(Files.readString(temp.resolve("output.json"))).isEqualTo("outdated");
    }

    @Test void rejectsChangedSourcesAndAmbiguousIdentityWithoutReplacingOutput() throws Exception {
        var args = setup();
        assertThat(run(args)).isZero();
        Path report = temp.resolve("output.json");
        String initial = Files.readString(report);
        String model = Files.readString(temp.resolve("nisp.xml"));
        Files.writeString(temp.resolve("nisp.xml"), model.replace(IP, BP));
        assertThat(run(args)).isEqualTo(1); // Old expected digest.
        args.set(3, CatalogueOverlayProposalGenerator.sha256(temp.resolve("nisp.xml")));
        assertThat(run(args)).isEqualTo(1); // Same UUID used twice.
        Files.writeString(temp.resolve("nisp.xml"), model);
        args.set(3, CatalogueOverlayProposalGenerator.sha256(temp.resolve("nisp.xml")));
        try (var files = Files.list(temp.resolve("cache"))) {
            Files.writeString(files.findFirst().orElseThrow(), "changed edition");
        }
        assertThat(run(args)).isEqualTo(1);
        assertThat(Files.readString(report)).isEqualTo(initial);
    }

    private List<String> setup() throws Exception {
        Path workbook = temp.resolve("workbook.xlsx");
        String third = "00000000-0000-0000-0000-000000000003";
        CatalogueOverlayProposalGeneratorTest.writeWorkbook(workbook, List.of(
                row("BP-1", BP, "Process", "Process description", "Reference"),
                row("IP-2", IP, "Product", "Product description", ""),
                row("BP-3", third.replace("-", ""), "Third process", "Third description", "")));
        Path cache = Files.createDirectory(temp.resolve("cache"));
        byte[] source = "%PDF-1.4 fixture edition".getBytes(StandardCharsets.UTF_8);
        String hash = CatalogueOverlayProposalGenerator.sha256(source);
        Files.write(cache.resolve(hash + ".pdf"), source);
        var citation = Map.of("publicationId", "manual", "locator", "chapter 2");
        var first = Map.of("sourceCode", "BP-1", "sourceUuid", BP, "targetCode", "IP-2", "targetUuid", IP,
                "relationType", "CONSUMES", "publicationEvidence", List.of(citation));
        var second = Map.of("sourceCode", "BP-3", "sourceUuid", third, "targetCode", "IP-2", "targetUuid", IP,
                "relationType", "PRODUCES");
        Files.writeString(temp.resolve("pack.json"), FlatJson.pretty(Map.of("schemaVersion", 1,
                "workbookSha256", List.of(CatalogueOverlayProposalGenerator.sha256(workbook)),
                "entries", List.of(first, second), "publications", List.of(Map.of("id", "manual", "sha256", hash)))));
        String external = "00000000-0000-0000-0000-000000000004";
        String model = """
                <model xmlns="http://www.opengroup.org/xsd/archimate/3.0/" identifier="m">
                  <name>Fixture</name>
                  <elements>%s%s%s</elements>
                  <relationships>
                    <relationship identifier="r1" source="a" target="b"/>
                    <relationship identifier="r2" source="b" target="c"/>
                  </relationships>
                  <propertyDefinitions><propertyDefinition identifier="p"><name>C3T UUID</name></propertyDefinition></propertyDefinitions>
                </model>
                """.formatted(element("a", "Process", BP), element("b", "Old title", IP),
                        element("c", "Third process", external));
        Path xml = Files.writeString(temp.resolve("nisp.xml"), model);
        return new ArrayList<>(List.of("workbook.xlsx", "pack.json", "nisp.xml",
                CatalogueOverlayProposalGenerator.sha256(xml), "cache", "output.json"));
    }

    private static String element(String id, String name, String uuid) {
        return """
                <element identifier="%s"><name>%s</name><properties><property propertyDefinitionRef="p">
                <value>%s</value></property></properties></element>
                """.formatted(id, name, uuid);
    }

    private static List<String> row(String code, String uuid, String title, String description, String reference) {
        return List.of(code, uuid, title, description, "", "", "", "", reference, "", "approved", "");
    }

    private static Map<?, ?> map(Object value) { return (Map<?, ?>) value; }

    private int run(List<String> arguments, String... extra) {
        var args = new ArrayList<>(arguments);
        args.addAll(List.of(extra));
        try (var output = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)) {
            return CatalogueReleasePreparation.run(args.toArray(String[]::new), temp, output, output);
        }
    }
}
