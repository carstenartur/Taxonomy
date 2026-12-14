package com.taxonomy.export;

import com.taxonomy.archimate.exchange.ArchiMateExchangeReader;
import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.CatalogueTerm;
import com.taxonomy.visio.VisioProperty;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CatalogueGlossaryExportTest {
    private final CatalogueTerm term = new CatalogueTerm("Evaluation report", "Bewertungsbericht",
            "A retained catalogue description.", "Befund der Bewertung.\nZeile mit § und <XML>.",
            List.of(), List.of("Bericht | Prüfung", "Bewertung, \"A\""));
    private final DiagramModel graph = new DiagramModel("Glossary", List.of(
            new DiagramNode("IP-1158", "Bericht", "Information Products", 1, true, 1, 2,
                    false, null, false, null, null, null, null, term),
            new DiagramNode("BP-1101", "Entscheidung", "Business Processes", 1, true, 0)),
            List.of(new DiagramEdge("ref", "BP-1101", "IP-1158", "CONSUMES", 1)), new DiagramLayout("LR", true));

    @Test
    void graphCardsUseTheRequestedCatalogueTitleAndPreserveAnEditedModelLabel() {
        var known = new DiagramNode("IP-1158", term.nameEn(), "Information Products", 1, true, 1, 2,
                false, null, false, null, null, null, null, term);
        var model = new DiagramModel("Test", List.of(known), List.of(), graph.layout());
        var mermaid = new MermaidExportService();
        var layout = new LayeredDiagramLayoutService();
        assertThat(FunctionalDesignSections.catalogue(layout.layout(model), "", null, true).lines())
                .contains("IP-1158 · Bewertungsbericht");
        assertThat(FunctionalDesignSections.catalogue(layout.layout(graph), "", null, true).lines())
                .contains("IP-1158 · Bericht");
        assertThat(mermaid.export(model, MermaidLabels.german()).lines().filter(s -> s.contains("[\"IP-1158 ")))
                .anyMatch(s -> s.contains("IP-1158 Bewertungsbericht"));
        assertThat(mermaid.export(graph, MermaidLabels.german()).lines().filter(s -> s.contains("[\"IP-1158 ")))
                .anyMatch(s -> s.contains("IP-1158 Bericht"));
        assertThat(CatalogueTerm.displayLabel(term.nameDe(), term, false)).isEqualTo(term.nameEn());
    }

    @Test
    void glossaryRoundTripsThroughArchiMateAndStructurizrWithoutNeedingPublicationReferences() throws Exception {
        var archi = new ArchiMateDiagramService().convert(graph);
        var xml = new ArchiMateXmlExporter().export(archi);
        var reader = new ArchiMateExchangeReader();
        var restored = reader.toDiagram(reader.read(xml));
        assertThat(restored.nodes()).filteredOn(n -> n.id().equals("IP-1158"))
                .extracting(DiagramNode::catalogueTerm).containsExactly(term);
        assertThat(restored.nodes()).filteredOn(n -> n.id().equals("BP-1101"))
                .allMatch(n -> n.catalogueTerm() == null);
        var parser = new com.structurizr.dsl.StructurizrDslParser();
        parser.setRestricted(true);
        parser.parse(new StructurizrExportService().export(graph));
        var properties = parser.getWorkspace().getModel().getElements().stream()
                .filter(n -> "IP-1158".equals(n.getProperties().get("taxonomy.id"))).findFirst().orElseThrow().getProperties();
        assertThat(CatalogueGlossaryProperties.read(properties::get)).isEqualTo(term);
    }

    @Test
    void nativeWhitespaceNormalisationIsReversibleAndActualEditorChangesTakePrecedence() {
        var values = new java.util.HashMap<>(CatalogueGlossaryProperties.forArchiMate(term));
        values.put("taxonomy.catalogueDescriptionDe", "Befund der Bewertung. Zeile mit § und <XML>.");
        assertThat(CatalogueGlossaryProperties.readArchiMate(values::get)).isEqualTo(term);
        values.put("taxonomy.catalogueDescriptionDe", "Vom Fachbereich überarbeitet.");
        assertThat(CatalogueGlossaryProperties.readArchiMate(values::get).descriptionDe()).isEqualTo("Vom Fachbereich überarbeitet.");
    }

    @Test
    void standaloneSvgNativeDrawingAndMermaidRetainTheGlossaryOnTheCorrectElement() throws Exception {
        var scene = new LayeredDiagramLayoutService().layout(graph);
        String svg = new SvgDiagramRenderer().render(scene, Map.of(), Map.of(), Locale.GERMAN);
        var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var parsed = factory.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)));
        assertThat(parsed.getDocumentElement().getTextContent()).contains("Katalogbeschreibung: Befund der Bewertung.",
                "Element im Diagramm: IP-1158", "Beziehung ref", "Glossar: IP-1158");
        var xpath = javax.xml.xpath.XPathFactory.newInstance().newXPath();
        var links = parsed.getElementsByTagNameNS("http://www.w3.org/2000/svg", "a");
        for (int i = 0; i < links.getLength(); i++) {
            var link = (org.w3c.dom.Element) links.item(i);
            String id = link.getAttributeNS("http://www.w3.org/1999/xlink", "href").substring(1);
            assertThat(xpath.evaluate("count(//*[@id='" + id + "'])", parsed)).isEqualTo("1");
        }

        var visio = new VisioDiagramService().convert(graph);
        var overview = visio.getPages().getFirst();
        var shape = overview.getShapes().stream().filter(s -> VisioProperty.text("IP-1158").equals(s.getProperties().get("taxonomy.id"))).findFirst().orElseThrow();
        var page = visio.getPages().stream().filter(p -> p.getName().equals("Glossary 1")).findFirst().orElseThrow();
        var entry = page.getShapes().getFirst();
        assertThat(entry.getText()).contains("Evaluation report", "A retained catalogue description.");
        assertThat(entry.getProperties().get("taxonomy.glossaryReturn").value())
                .isEqualTo("TaxonomyPage." + overview.getId() + "/Sheet." + shape.getId());
        assertThat(shape.getProperties().get("taxonomy.glossaryTarget").value())
                .isEqualTo("TaxonomyPage." + page.getId() + "/Sheet." + entry.getId());
        assertThat(new VisioPackageBuilder().build(visio)).isNotEmpty();
        assertThat(new MermaidExportService().export(graph, MermaidLabels.german())).contains("%% glossary ", "IP-1158", "Befund der Bewertung.");
    }
}
