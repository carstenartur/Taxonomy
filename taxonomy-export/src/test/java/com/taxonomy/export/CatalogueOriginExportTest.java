package com.taxonomy.export;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taxonomy.archimate.exchange.ArchiMateExchangeReader;
import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.CatalogueElementOrigin;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CatalogueOriginExportTest {
    private final CatalogueElementOrigin origin = CatalogueElementOrigin.of("ITIL 4", "ITILv4, 5.2.15.1", "revision:42");

    private static DiagramModel graph(CatalogueElementOrigin origin) {
        return new DiagramModel("Catalogue origins", List.of(
                new DiagramNode("BP-1284", "Change process", "Business Processes", .9, true, 0, 3,
                        false, null, false, null, null, null, origin),
                new DiagramNode("unbound", "Local process", "Business Processes", .5, false, 0)),
                List.of(), new DiagramLayout("LR", true));
    }

    @Test
    void archimateReadBackAndNativeVisioPropertiesReferToTheOriginalElement() throws Exception {
        var model = graph(origin);
        var archi = new ArchiMateDiagramService().convert(model);
        var reader = new ArchiMateExchangeReader();
        var restored = reader.toDiagram(reader.read(new ArchiMateXmlExporter().export(archi)));
        assertThat(restored.nodes()).filteredOn(node -> node.id().equals("BP-1284"))
                .extracting(DiagramNode::catalogueOrigin).containsExactly(origin);
        assertThat(restored.nodes()).filteredOn(node -> node.id().equals("unbound"))
                .allMatch(node -> node.catalogueOrigin() == null);

        var visio = new VisioDiagramService().convert(model);
        var shape = visio.getPages().getFirst().getShapes().stream()
                .filter(s -> s.getProperties().get("taxonomy.id").value().equals("BP-1284")).findFirst().orElseThrow();
        CatalogueExportProperties.from(origin).forEach((key, raw) ->
                assertThat(shape.getProperties().get(key).value()).isEqualTo(raw));
        assertThat(visio.getPages().stream().skip(1).flatMap(p -> p.getShapes().stream())
                .map(s -> s.getText()).toList().toString()).contains("BP-1284", "ITILv4, 5.2.15.1", "revision:42");
        assertThat(new VisioPackageBuilder().build(visio)).isNotEmpty();
    }

    @Test
    void svgPdfAndStructurizrIncludeTheBibliography() throws Exception {
        var graph = graph(origin);
        var scene = new LayeredDiagramLayoutService().layout(graph);
        assertThat(new SvgDiagramRenderer().render(scene)).contains("ITIL 4", "ITILv4, 5.2.15.1", "revision:42");
        try (var document = Loader.loadPDF(new ArchitecturePdfRenderer().renderWorkingView(scene))) {
            assertThat(new PDFTextStripper().getText(document)).contains("BP-1284", "ITIL 4", "ITILv4, 5.2.15.1", "revision:42");
        }
        assertThat(new StructurizrExportService().export(graph))
                .contains("\"taxonomy.catalogueReference\" \"ITILv4, 5.2.15.1\"");
    }

    @Test
    void nativeStructurizrReaderPreservesQuotedMultilineSourcesAndTrailingBackslashes() throws Exception {
        var origin = CatalogueElementOrigin.of("ITIL \"4\"\nX:\\catalogue", "Register\\", null);
        var parser = new com.structurizr.dsl.StructurizrDslParser();
        parser.setRestricted(true);
        parser.parse(new StructurizrExportService().export(graph(origin)));
        var properties = parser.getWorkspace().getModel().getElements().stream()
                .filter(e -> "BP-1284".equals(e.getProperties().get("taxonomy.id"))).findFirst().orElseThrow().getProperties();
        assertThat(properties).containsEntry("taxonomy.catalogueSource", origin.source())
                .containsEntry("taxonomy.catalogueReference", origin.reference());
    }

    @Test
    void mermaidBindsTheFullExactColumnsToTheNodeAndDisplaysASafeReadableCaption() throws Exception {
        String source = "Quelle <register> \"Deutsch\"\n%%{init:opaque}%%";
        String reference = "§ 7 (1) " + "Fassung ".repeat(30);
        var mermaid = new MermaidExportService().export(graph(CatalogueElementOrigin.of(source, reference, null)),
                MermaidLabels.german());
        var rows = mermaid.lines().map(String::trim).filter(line -> line.startsWith("%% catalogue ")).toList();
        assertThat(rows).hasSize(1);
        var row = new ObjectMapper().readTree(rows.getFirst().substring("%% catalogue ".length()));
        assertThat(row.path("element").asText()).isEqualTo("BP-1284");
        assertThat(row.path("origin").path("source").asText()).isEqualTo(source);
        assertThat(row.path("origin").path("reference").asText()).isEqualTo(reference);
        assertThat(row.path("origin").has("edition")).isFalse();
        assertThat(mermaid).contains("Quelle &lt;register&gt;", DiagramPresentation.fill("Business Processes"))
                .doesNotContain("%%{init:");
    }
}
