package com.taxonomy.reporting.render.document;

import com.taxonomy.diagram.*;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.export.*;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class FunctionalArchitectureExportTest {
    private static final String ORIGINAL = "Die Annahme sendet den Beleg. Die Registratur prüft den Beleg.";
    private static final String SNAPSHOT = "frozen-example";

    static ArchitectureReportDocument example() {
        var spans = SourceSpan.passages(ORIGINAL);
        var first = new FunctionalDesign.Step("S1", "Annahme", "Absender", "Beleg übergeben", "Beleg",
                "eingegangen", "zugestellt", "", RequirementDuty.Kind.FUNCTION, spans.getFirst());
        var second = new FunctionalDesign.Step("S2", "Registratur", "Empfänger", "Beleg prüfen", "Beleg",
                "zugestellt", "geprüft", "", RequirementDuty.Kind.FUNCTION, spans.getLast());
        var transfer = new FunctionalDesign.Transfer("S1", "S2", "Beleg", "zugestellt", spans.getFirst());
        var design = new FunctionalDesign(StableIdentityHash.sha256(ORIGINAL), FunctionalDesign.Status.PARTIAL,
                List.of(first, second), List.of(transfer), List.of("Die Zustellbestätigung ist offen."), List.of());
        var graph = new DiagramModel("Belegprüfung", List.of(new DiagramNode("A", "Ablage", "Service", .5, false, 1)),
                List.of(), new DiagramLayout("LR", false));
        var evidence = new ArchitectureReportDocument.SnapshotEvidence(1L, 2L, 3L, 1, SNAPSHOT, "repository",
                "workspace", "main", "commit", "provider", "model", "catalogue", ArchitectureReportDocument.graphSha256(graph));
        return ArchitectureReportDocuments.from("Belegprüfung", "de", ORIGINAL, "PARTIAL", "", List.of(), graph,
                new LayeredDiagramLayoutService().layout(graph), null, evidence).withFunctionalDesign(design);
    }

    static byte[] pdf(ArchitectureReportDocument report, FunctionalDesignSections.Profile profile) {
        var src = new ArchitecturePdfRenderer.DocumentSource("Projekt", report.title(), 1, "author", null, null,
                "reviewer", "reader", true, "de", Map.of(), report.requirementEvidence(), report.functionalDesign(),
                profile, report.evidence().graphSha256());
        var meta = new ArchitecturePdfRenderer.SnapshotMetadata("P", "R", report.evidence().snapshotId(), "provider",
                "main", "commit", List.of(), "PARTIAL", report.requirement(), "model", src);
        return new ArchitecturePdfRenderer().render(report.scene(), meta, report.nodeReasons(), report.relationReasons(), Locale.GERMAN);
    }

    @Test
    void bothFormatsTraceActorHandoffStateAndSourceWithoutAddingACatalogueLink() throws Exception {
        var report = example();
        var profile = FunctionalDesignSections.Profile.BRIEF;
        try (var docx = new XWPFDocument(new ByteArrayInputStream(new ArchitectureReportDocxRenderer().render(report, profile)));
             var extractor = new XWPFWordExtractor(docx); var pdf = Loader.loadPDF(pdf(report, profile))) {
            for (var text : List.of(extractor.getText(), new PDFTextStripper().getText(pdf))) {
                assertThat(text).contains("Absender", "Empfänger", "Beleg übergeben", "Beleg prüfen",
                        "S1 → S2", "zugestellt", "Quelle Q1", "Quelle Q2", "Die Zustellbestätigung ist offen.",
                        SNAPSHOT, "Es ist keine gerichtete Katalogbeziehung gespeichert.");
                assertThat(text.replaceAll("\\s+", "")).contains(report.evidence().graphSha256());
            }
            assertThat(docx.getAllPictures()).hasSize(1);
            assertThat(pdf.getNumberOfPages()).isLessThanOrEqualTo(4);
        }
    }

    @Test
    void historicalOrForeignSourcesCannotBecomeAWorkflow() {
        var design = example().functionalDesign();
        var sections = FunctionalDesignSections.from(design, "Different requirement.", null, false);
        assertThat(sections).hasSize(1);
        assertThat(sections.getFirst().lines()).containsExactly("No source-bound functional workflow was recorded for this requirement revision.");
        assertThat(example().withNodeReasons(Map.of()).functionalDesign()).isEqualTo(design);
    }
}
