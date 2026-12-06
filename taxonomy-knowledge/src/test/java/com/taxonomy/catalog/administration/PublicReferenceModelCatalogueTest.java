package com.taxonomy.catalog.administration;

import com.taxonomy.dto.AdministrativeSourceMatch.ModelEdge;
import com.taxonomy.dto.AdministrativeSourceMatch.ModelView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class PublicReferenceModelCatalogueTest {
    @Test void packagedGraphsResolveEndpointsAndKeepSourceMeanings() {
        var views = PublicReferenceModelCatalogue.views();
        assertThat(views).extracting(ModelView::scheme).containsExactly("FITKO", "FITKO", "GEMMA", "GEMMA");
        for (var view : views) {
            assertThat(view.sourceSha256()).matches("[a-f0-9]{64}");
            var ids = view.nodes().stream().map(n -> n.id()).toList();
            assertThat(ids).doesNotHaveDuplicates();
            assertThat(view.edges()).allSatisfy(e -> assertThat(ids).contains(e.source(), e.target()));
        }
        var submitted = views.getFirst();
        assertThat(submitted.edges()).contains(new ModelEdge("id-66577", "Flow", "id-66566", "id-66576"));
        assertThat(views.get(2).edges()).anySatisfy(edge ->
                assertThat(edge.qualifiers()).containsEntry("name", "Verplicht"));
    }

    @Test void sameLengthCounterfeitCannotClaimAnOfficialModel() {
        assertThatIllegalArgumentException().isThrownBy(() -> PublicReferenceModelCatalogue.readEira(new byte[35]));
        assertThatIllegalArgumentException().isThrownBy(() ->
                PublicReferenceModelCatalogue.readEira(new byte[PublicReferenceModelCatalogue.EIRA_BYTES]));
    }

    @Test void verifiesViewMembershipAndReadsModelEndpointsRatherThanDiagramPlacements() throws Exception {
        // Independent authored example. The drawn connection points between occurrence IDs in reverse order.
        byte[] xml = """
                <model xmlns="http://www.opengroup.org/xsd/archimate/3.0/"
                       xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" identifier="example">
                  <elements>
                    <element identifier="worker" xsi:type="ApplicationComponent"><name>Worker</name></element>
                    <element identifier="result" xsi:type="DataObject"><name>Result</name></element>
                  </elements>
                  <relationships>
                    <relationship identifier="writes" xsi:type="Access" source="worker" target="result" accessType="Write"/>
                    <relationship identifier="links" xsi:type="Association" source="worker" target="result" isDirected="false">
                      <name>Audit link</name>
                    </relationship>
                    <relationship identifier="hidden" xsi:type="Flow" source="result" target="worker"/>
                  </relationships>
                  <views><diagrams><view identifier="shown"><name>Work</name>
                    <node identifier="a" elementRef="worker"/><node identifier="b" elementRef="result"/>
                    <connection source="b" target="a" relationshipRef="writes"/>
                    <connection source="a" target="b" relationshipRef="links"/>
                  </view></diagrams></views>
                </model>
                """.getBytes(StandardCharsets.UTF_8);
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(xml));
        var source = sample(sha, xml.length, List.of("writes", "links"));
        assertThat(PublicReferenceModelCatalogue.project(source, xml).getFirst().edges()).containsExactly(
                new ModelEdge("writes", "Access", "worker", "result", Map.of("accessType", "Write")),
                new ModelEdge("links", "Association", "worker", "result", Map.of("name", "Audit link", "isDirected", "false")));
        assertThatIllegalArgumentException().isThrownBy(() ->
                PublicReferenceModelCatalogue.project(sample(sha, xml.length, List.of("hidden")), xml));
    }

    private static PublicReferenceModelCatalogue.Original sample(String sha, int size, List<String> relationships) {
        return new PublicReferenceModelCatalogue.Original("EXAMPLE", "1", "Test", "Test", "urn:test", sha, size,
                "example", List.of(new PublicReferenceModelCatalogue.Selection("shown", List.of("worker"), relationships)));
    }

    /** Additional maintainer verification using locally supplied, original publisher files. */
    @EnabledIfSystemProperty(named = "taxonomy.reference.originals", matches = ".+")
    @Test void rebuildsBundledViewsAndRunsPrivateImportAgainstAllThreeOriginals() throws Exception {
        Path inputs = Path.of(System.getProperty("taxonomy.reference.originals"));
        for (String scheme : List.of("FITKO", "GEMMA")) {
            byte[] bytes = Files.readAllBytes(inputs.resolve(scheme.toLowerCase(java.util.Locale.ROOT) + ".xml"));
            var rebuilt = PublicReferenceModelCatalogue.project(scheme, bytes);
            assertThat(rebuilt).isEqualTo(PublicReferenceModelCatalogue.views().stream()
                    .filter(view -> view.scheme().equals(scheme)).toList());
        }
        var privateViews = PublicReferenceModelCatalogue.readEira(Files.readAllBytes(inputs.resolve("eira.xml")));
        assertThat(privateViews).hasSize(1);
        var excerpt = privateViews.getFirst();
        assertThat(excerpt.edges()).hasSize(5);
        assertThat(excerpt.edges()).anySatisfy(edge ->
                assertThat(edge.qualifiers()).containsEntry("accessType", "Write"));
    }
}
