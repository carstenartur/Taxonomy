package com.taxonomy.export;

import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.diagram.DiagramSceneEdge;
import com.taxonomy.diagram.DiagramSceneNode;
import com.taxonomy.dto.CatalogueTerm;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PdfGlossaryTest {
    private final ArchitecturePdfRenderer renderer = new ArchitecturePdfRenderer();
    private static final String TERM = "Bewertungsbericht";
    private static final String DESCRIPTION = "Enthält die Ergebnisse der Angebotsbewertung.";
    private static final String QUOTE = "Der Prüfbericht ist an dieser Stelle belegt.";

    @Test void bidirectionalLinksResolveToThePaintedPageAndLocationAfterReflow() throws Exception {
        String source = QUOTE + "\n" + "Planung 🛰\tund Kontrolle.\n".repeat(54) + QUOTE;
        int last = source.lastIndexOf(QUOTE);
        var location = new RequirementEvidenceRegister.Location(RequirementEvidenceRegister.Attribution.EXACT, 1, last, source.length());
        var witness = new RequirementEvidenceRegister.Witness(RequirementEvidenceRegister.Kind.NODE_ASSESSMENT, "IP-1", List.of(),
                null, null, QUOTE, location, RequirementEvidenceRegister.State.SUPPORTED, null, null, null, null, null, null, List.of());
        var register = new RequirementEvidenceRegister(2, StableIdentityHash.sha256(source), List.of(
                new RequirementEvidenceRegister.Passage("a", new SourceSpan(0, last, source.substring(0, last))),
                new RequirementEvidenceRegister.Passage("b", new SourceSpan(last, source.length(), QUOTE))), List.of(witness), "");
        var document = new ArchitecturePdfRenderer.DocumentSource(null, null, null, null, null, null, null,
                null, false, null, Map.of(), register);
        var bytes = renderer.renderWorkingView(scene(), Map.of(), Map.of(), Locale.GERMAN, source, null, document);
        try (var pdf = Loader.loadPDF(bytes)) {
            var links = links(pdf);
            var destinations = links.stream().filter(l -> TERM.equals(l.getContents())).map(PdfGlossaryTest::dest).toList();
            assertThat(destinations).hasSizeGreaterThanOrEqualTo(5);
            assertThat(pdf.getPage(0).getAnnotations()).as("The earlier, ungrounded copy receives no glossary link").isEmpty();
            int glossaryPage = destinations.getFirst().retrievePageNumber();
            int glossaryY = destinations.getFirst().getTop();
            assertThat(destinations).allMatch(d -> d.retrievePageNumber() == glossaryPage && d.getTop() == glossaryY);
            assertThat(text(pdf, glossaryPage)).contains(DESCRIPTION, "Suchbegriffe", "Prüfbericht");
            assertThat(new PDFTextStripper().getText(pdf)).doesNotContain("excluded English definition");
            var backlinks = links.stream().filter(l -> l.getContents() != null && l.getContents().contains(" · S. ")).toList();
            assertThat(backlinks).hasSize(4);
            for (var link : backlinks) {
                var destination = dest(link);
                assertThat(link.getContents()).endsWith(" · S. " + (destination.retrievePageNumber() + 1));
                assertThat(destination.getTop()).isPositive();
            }
            var passage = backlinks.stream().filter(l -> l.getContents().startsWith("Anforderung, Textstelle 2")).findFirst().orElseThrow();
            int passagePage = dest(passage).retrievePageNumber();
            assertThat(passagePage).isGreaterThan(0);
            assertThat(text(pdf, passagePage)).contains(QUOTE);
        }
    }

    @Test void externalSceneInventoryAndDiagramAreNavigableWithoutInventingRequirementText() throws Exception {
        try (var pdf = Loader.loadPDF(renderer.render(scene(), "Saved diagram"))) {
            var links = links(pdf);
            assertThat(links.stream().map(PDAnnotationLink::getContents)).contains("Evaluation report", "Diagram · p. 1")
                    .anyMatch(s -> s.startsWith("Relationship e1"));
            assertThat(new PDFTextStripper().getText(pdf)).contains("Glossary", "excluded English definition")
                    .doesNotContain("Requirement passage");
        }
    }

    private static DiagramScene scene() {
        var term = new CatalogueTerm("Evaluation report", TERM, "excluded English definition", DESCRIPTION,
                List.of(), List.of("Prüfbericht"));
        var node = new DiagramSceneNode("IP-1", TERM, "IP", 1, true, 0, 1, true, null, false,
                25, 25, 200, 80, null, null, null, null, term);
        var peer = new DiagramSceneNode("BP-2", "Auswahl", "BP", 1, false, 1, 1, false, null, false, 300, 25, 200, 80);
        var edge = new DiagramSceneEdge("e1", "BP-2", "IP-1", "PRODUCES", 1, "impact", 300, 65, 225, 65);
        return new DiagramScene("Verfahren", 530, 150, "LR", List.of(node, peer), List.of(edge));
    }

    private static List<PDAnnotationLink> links(PDDocument document) throws IOException {
        var result = new ArrayList<PDAnnotationLink>();
        for (var page : document.getPages()) for (var annotation : page.getAnnotations())
            if (annotation instanceof PDAnnotationLink link) result.add(link);
        return result;
    }

    private static PDPageXYZDestination dest(PDAnnotationLink link) {
        try { return (PDPageXYZDestination)((PDActionGoTo)link.getAction()).getDestination(); }
        catch (IOException error) { throw new AssertionError(error); }
    }

    private static String text(PDDocument doc, int zeroBasedPage) throws IOException {
        var stripper = new PDFTextStripper();
        stripper.setStartPage(zeroBasedPage + 1);
        stripper.setEndPage(zeroBasedPage + 1);
        return stripper.getText(doc);
    }
}
