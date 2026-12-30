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
        var transfer = new FunctionalDesign.Transfer("S1", "S2", "Beleg", "zugestellt", new SourceSpan(0, ORIGINAL.length(), ORIGINAL));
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
            assertThat(pdf.getNumberOfPages()).isLessThanOrEqualTo(2);
        }
    }

    @Test
    void designWithoutCatalogueElementsRemainsReadableInBothProfiles() throws Exception {
        var base = example();
        var graph = new DiagramModel("Belegprüfung", List.of(), List.of(), new DiagramLayout("LR", false));
        var evidence = new ArchitectureReportDocument.SnapshotEvidence(1L, 2L, 3L, 1, SNAPSHOT, "repository",
                "workspace", "main", "commit", "provider", "model", "catalogue", ArchitectureReportDocument.graphSha256(graph));
        var report = ArchitectureReportDocuments.from(base.title(), "de", ORIGINAL, "", "", List.of(), graph,
                new LayeredDiagramLayoutService().layout(graph), null, evidence, base.functionalDesign());
        for (var profile : FunctionalDesignSections.Profile.values()) {
            try (var docx = new XWPFDocument(new ByteArrayInputStream(new ArchitectureReportDocxRenderer().render(report, profile)));
                 var word = new XWPFWordExtractor(docx); var pdf = Loader.loadPDF(pdf(report, profile))) {
                assertThat(word.getText()).contains("S1 → S2", SNAPSHOT);
                assertThat(new PDFTextStripper().getText(pdf)).contains("S1 → S2", SNAPSHOT);
                assertThat(docx.getAllPictures()).isEmpty();
            }
        }
    }

    @Test
    void openSourceQuestionsKeepTheirIdentifierAndAuthoredText() {
        var notes = List.of("SOURCE_UNRESOLVED ID-3: Wer bestätigt den Eingang?",
                "Hinweis aus der Kandidatenprüfung: SOURCE_UNRESOLVED ID-3: Wer bestätigt den Eingang?",
                "Candidate review warning: SOURCE_UNRESOLVED ID-3: Wer bestätigt den Eingang?");
        assertThat(FunctionalDesignSections.reviewNotes(notes, true).lines())
                .containsExactly("Offene Frage zu ID-3: Wer bestätigt den Eingang?");
        assertThat(FunctionalDesignSections.reviewNotes(notes, false).lines())
                .containsExactly("Open question on ID-3: Wer bestätigt den Eingang?");
    }

    @Test
    void bothProfilesLinkPatternQuestionsToTheirOriginalPassageAndOmitStaleOnes() {
        var span = SourceSpan.passages(ORIGINAL).getLast();
        var steps = java.util.stream.IntStream.rangeClosed(1, 8).mapToObj(i ->
                new FunctionalDesign.Step("S" + i, "", "Prüfstelle", "Prüfschritt " + i, "Beleg",
                        "", "", "", RequirementDuty.Kind.FUNCTION, span,
                        new FunctionalDesign.Derivation(FunctionalDesign.Origin.PATTERN))).toList();
        String question = "Wer darf den Beleg prüfen?";
        var design = new FunctionalDesign(StableIdentityHash.sha256(ORIGINAL), FunctionalDesign.Status.PARTIAL,
                steps, List.of(), List.of(), List.of(span), List.of(),
                List.of(new FunctionalDesign.Clarification(span, question)));
        for (var profile : FunctionalDesignSections.Profile.values()) {
            var sections = FunctionalDesignSections.from(design, ORIGINAL, null, true, profile);
            assertThat(sections.toString()).contains("Prüffrage zum Ablaufmuster", question,
                    "Q1 [" + span.start() + ", " + span.end() + ")");
            assertThat(FunctionalDesignSections.from(design, ORIGINAL + " Neu.", null, true, profile).toString())
                    .doesNotContain(question);
        }
    }

    @Test
    void largerBriefPrioritisesSavedHandoffsAndReviewsAndIndexesEveryStep() {
        var base = example().functionalDesign();
        var steps = new java.util.ArrayList<>(base.steps());
        var first = steps.getFirst();
        for (int i = 3; i <= 8; i++) steps.add(new FunctionalDesign.Step("S" + i, "Annahme", "", "Nachdruck sperren",
                "Beleg", "", "", "", RequirementDuty.Kind.PROHIBITION, first.source()));
        var design = new FunctionalDesign(base.sourceSha256(), base.status(), steps, base.transfers(), base.gaps(), List.of());
        var brief = FunctionalDesignSections.from(design, ORIGINAL, null, true, FunctionalDesignSections.Profile.BRIEF);
        assertThat(brief).extracting(FunctionalDesignSections.Section::title).containsExactly("Fachlicher Ablauf",
                "Offene Entscheidungen und Belegstand", "Fachliche Übergaben", "Verbote und Gegenfälle", "Verzeichnis aller Schritte");
        assertThat(brief.getFirst().lines().getFirst()).contains("1 gerichtete fachliche Übergabe.").doesNotContain("1 gerichtete fachliche Übergaben");
        assertThat(brief.get(2).lines().getFirst()).contains("S1", "Absender", "→ S2", "Empfänger", "Beleg", "zugestellt", "Q3 [");
        assertThat(brief.get(1).lines()).contains("Die Zustellbestätigung ist offen.");
        assertThat(brief.getLast().lines().toString()).contains("S1 ", "S2 ", "S3 ", "S4 ", "S5 ", "S6 ", "S7 ", "S8 ");
        var full = FunctionalDesignSections.from(design, ORIGINAL, null, true, FunctionalDesignSections.Profile.FULL);
        assertThat(full).extracting(FunctionalDesignSections.Section::title).contains("S8 · Verbot · Nachdruck sperren", "Belegstellen im Anforderungstext");
        assertThat(full.getLast().lines().toString()).contains(first.source().exactText());
    }

    @Test
    void firstPdfPageKeepsAllFiveDecisionsBeforeLengthyHandoffs() throws Exception {
        var report = example();
        var base = report.functionalDesign();
        var steps = new java.util.ArrayList<FunctionalDesign.Step>();
        var transfers = new java.util.ArrayList<FunctionalDesign.Transfer>();
        String state = "Die Annahme hat den Beleg zugestellt und die Freigabe mit dem aktuellen Bearbeitungsstand dokumentiert. "
                + "Die Registratur hat den Eingang bestätigt und kann die übergebene Fassung jetzt prüfen.";
        for (int i = 1; i <= 5; i++) {
            var from = "S" + (2 * i - 1);
            var to = "S" + (2 * i);
            steps.add(new FunctionalDesign.Step(from, "Annahme", "Absender", "Beleg übergeben", "Beleg",
                    "eingegangen", state, "",
                    RequirementDuty.Kind.FUNCTION, base.steps().getFirst().source()));
            steps.add(new FunctionalDesign.Step(to, "Registratur", "Empfänger", "Beleg prüfen", "Beleg",
                    state, "geprüft", "",
                    RequirementDuty.Kind.FUNCTION, base.steps().getLast().source()));
            transfers.add(new FunctionalDesign.Transfer(from, to, "Beleg", state, base.transfers().getFirst().source()));
        }
        var questions = List.of("Wer entscheidet über die Freigabe?", "Wer dokumentiert die Übergabe?",
                "Welcher Stand ist freigegeben?", "Welche Frist gilt?", "Wer bestätigt den Empfang?");
        var design = new FunctionalDesign(base.sourceSha256(), base.status(), steps, transfers, questions, List.of());
        try (var document = Loader.loadPDF(pdf(report.withFunctionalDesign(design), FunctionalDesignSections.Profile.BRIEF))) {
            var reader = new PDFTextStripper();
            reader.setEndPage(1);
            assertThat(reader.getText(document)).containsSubsequence(questions.toArray(String[]::new))
                    .contains("S1", "→ S2");
            assertThat(new PDFTextStripper().getText(document)).contains("S9", "→ S10", "zugestellt");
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
