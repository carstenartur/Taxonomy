package com.taxonomy.export;

import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty.Kind;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.geom.Rectangle2D;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SvgWorkflowSheetTest {
    private static final String ORIGINAL = "Team A prüft <A&B>.\r\nTeam B übernimmt <A&B>. Kein Versand. Frist offen.";
    private static final DiagramScene EMPTY = new DiagramScene("Review", 0, 0, "LR", List.of(), List.of());

    @Test void theWorkflowRetainsSourceIdentityWithoutInventingCatalogueElements() throws Exception {
        var scene = WorkingViewPdfRendererTest.scene(2);
        String svg = render(scene, ORIGINAL, Locale.GERMAN);
        assertThat(svg).contains("xlink:href=\"#functional-design\"", "data-source-sha256=\"" + StableIdentityHash.sha256(ORIGINAL),
                "xlink:href=\"#functional-source-Q1\"", "id=\"functional-source-Q1\"", "xlink:href=\"#functional-step-S9\"",
                "data-from-step=\"S3\" data-to-step=\"S9\"", "data-step-id=\"S10\"")
                .doesNotContain("<script>", "<A&B>");
        assertThat(svg.split("class=\"architecture-node\"").length - 1).isEqualTo(scene.nodes().size());
        assertThat(svg.split("class=\"architecture-edge\"").length - 1).isEqualTo(scene.edges().size());
        assertThat(DiagramDisplayRegressionTest.visible(svg)).contains("Fachlicher Ablauf", "S10 · Verbot",
                "S3 → S9", "Zustand: geprüft", "Fachlich noch offen", "Frist offen.", "Offene Punkte im Fachentwurf",
                "Prüffrist klären.", "Belegstellen im Anforderungstext", "Q1 [0, ", "Team A prüft <A&B>.", "ENDE");
        assertThat(parse(svg).getElementsByTagNameNS("urn:taxonomy:diagram", "original").item(0).getTextContent())
                .isEqualTo(ORIGINAL);
    }

    @Test void theWorkflowAloneIsReadableWithLongUnbrokenWordsAndNoCatalogue() throws Exception {
        String svg = render(EMPTY, ORIGINAL, Locale.ENGLISH);
        assertThat(svg).doesNotContain("architecture-node", "architecture-edge", "architecture-graph", "architecture-evidence");
        assertThat(DiagramDisplayRegressionTest.visible(svg)).contains("No catalogue elements", "Functional workflow",
                "Prohibition", "Functional handoffs", "Not yet assessed", "Source requirement", "ENDE")
                .doesNotContain("Scores and complete explanations", "Unnamed architecture element");
        var root = parse(svg);
        var labels = root.getElementsByTagNameNS("http://www.w3.org/2000/svg", "text");
        var bounds = new Rectangle2D.Double(0, 0, number(root, "width"), number(root, "height"));
        var occupied = new ArrayList<Rectangle2D>();
        for (int i = 0; i < labels.getLength(); i++) {
            var label = (Element) labels.item(i);
            double size = number(label, "font-size");
            var rect = new Rectangle2D.Double(number(label, "x"), number(label, "y") - size,
                    number(label, "textLength"), size * 1.2);
            assertThat(bounds.contains(rect)).as(label.getTextContent()).isTrue();
            assertThat(occupied).as(label.getTextContent()).noneMatch(rect::intersects);
            occupied.add(rect);
        }
    }

    @Test void anotherRevisionCannotLeakOrEnableAnOtherwiseEmptyExport() {
        String svg = render(WorkingViewPdfRendererTest.scene(2), "Changed.", Locale.ENGLISH);
        assertThat(svg).contains("different requirement revision", "Changed.")
                .doesNotContain("functional-design", "Prüffrist klären.", "S3 → S9", "ENDE");
        assertThatThrownBy(() -> render(EMPTY, "Changed.", Locale.GERMAN)).isInstanceOf(IllegalArgumentException.class);
    }

    private static Element parse(String svg) throws Exception {
        var factory = DocumentBuilderFactory.newNSInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(svg))).getDocumentElement();
    }

    private static double number(Element element, String attribute) {
        return Double.parseDouble(element.getAttribute(attribute));
    }

    private static String render(DiagramScene scene, String current, Locale locale) {
        var design = new FunctionalDesign(StableIdentityHash.sha256(ORIGINAL), FunctionalDesign.Status.PARTIAL, List.of(
                new FunctionalDesign.Step("S3", "Team A", "", "prüfen", "<A&B>", "", "geprüft", "",
                        Kind.FUNCTION, span("Team A prüft <A&B>.")),
                new FunctionalDesign.Step("S9", "Team B", "", "übernehmen", "<A&B>", "geprüft", "", "",
                        Kind.FUNCTION, span("Team B übernimmt <A&B>.")),
                new FunctionalDesign.Step("S10", "", "", "<script>" + "lang".repeat(90) + "ENDE", "", "", "", "",
                        Kind.PROHIBITION, span("Kein Versand."))),
                List.of(new FunctionalDesign.Transfer("S3", "S9", "<A&B>", "geprüft",
                        span("Team A prüft <A&B>.\r\nTeam B übernimmt <A&B>."))),
                List.of("Prüffrist klären."), List.of(span("Frist offen.")));
        var source = ArchitecturePdfRenderer.DocumentSource.empty().withFunctionalDesign(design);
        var metadata = new ArchitecturePdfRenderer.SnapshotMetadata("P", "R", "snapshot", "provider", "main",
                "commit", List.of("Warning"), "PARTIAL", current, null, source);
        return new SvgDiagramRenderer().render(scene, DiagramExportContext.snapshot(metadata, locale), Map.of(), Map.of(), locale);
    }

    private static SourceSpan span(String value) {
        int start = ORIGINAL.indexOf(value);
        return new SourceSpan(start, start + value.length(), value);
    }
}
