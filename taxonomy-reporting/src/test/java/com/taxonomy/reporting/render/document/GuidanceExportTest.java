package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.ArchitectureGuidance;
import com.taxonomy.dto.ArchitectureReport;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.export.ArchitecturePdfRenderer;
import com.taxonomy.export.FunctionalDesignSections;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.reporting.api.document.ArchitectureInventory;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GuidanceExportTest {
    private static ArchitectureGuidance saved(String input) {
        return new ArchitectureGuidance("naf41", "2026.03", "a".repeat(64), "b".repeat(64), input, "v1",
                List.of(new ArchitectureGuidance.Publication("naf41", "NATO Architecture Framework", "2026.03",
                        "https://example.org/naf41.pdf", null)),
                List.of(new ArchitectureGuidance.Finding("L4", "Logical activities", "26", 133, "ANALYSIS", "INCONCLUSIVE",
                        List.of("control"), List.of("holder"), List.of("recordedWitness"))),
                List.of(new ArchitectureGuidance.Trace("BR-1", "ASSIGNED_TO", "BP-1", "TAXONOMY_SEED",
                        "PROPOSED", "recordedBasis")), List.of("handoff"));
    }

    @Test void wordKeepsAllFindingsAndTheirEvidenceWithOneParagraphPerView() {
        var guidance = saved("f".repeat(64));
        var print = com.taxonomy.export.GuidanceSections.forWord(guidance, false, false);
        var findings = print.stream().filter(section -> section.title().equals("Findings by viewpoint"))
                .findFirst().orElseThrow().lines();
        assertThat(findings).hasSize(1);
        assertThat(findings.getFirst()).contains("L4", "Logical activities", "26", "133",
                "control", "holder", "recordedWitness");
        var lines = print.stream().flatMap(section -> section.lines().stream()).toList();
        assertThat(String.join("\n", lines)).contains("Inconclusive", "BR-1 → BP-1",
                "recordedBasis", "TAXONOMY_SEED", "ASSIGNED_TO", "PROPOSED");
    }

    @Test void markdownAndHtmlRequireTheOriginalInput() {
        var report = new ArchitectureReport();
        report.setBusinessText("Inspect the request.");
        var view = new RequirementArchitectureView();
        view.setOriginalRequirementText(report.getBusinessText());
        report.setArchitectureView(view);
        var renderer = new ArchitectureReportTextRenderer();
        assertThat(renderer.renderMarkdown(report, "en")).doesNotContain("viewpoint assessment");
        view.setGuidance(saved(ArchitectureGuidance.fingerprint(view, null)));
        assertThat(renderer.renderMarkdown(report, "en")).contains("recordedBasis", "recordedWitness", "Inconclusive");
        assertThat(renderer.renderHtml(report, "de")).contains("recordedBasis", "Nicht entscheidbar", "Prüfsumme offen");
        report.setBusinessText("A different revision.");
        assertThat(renderer.renderMarkdown(report, "en")).doesNotContain("recordedBasis");
    }

    @Test void fullReportsAndTablesKeepProfileIdentityAndSeparateProposedTraces() throws Exception {
        var base = FunctionalArchitectureExportTest.example();
        var g = saved("c".repeat(64));
        var e = base.evidence();
        var recorded = new ArchitectureReportDocument.SnapshotEvidence(e.projectId(), e.requirementId(),
                e.requirementVersionId(), e.requirementVersionNumber(), e.snapshotId(), e.repositoryId(),
                e.workspaceId(), e.branch(), e.commit(), e.provider(), e.model(), e.taxonomyFingerprint(), e.graphSha256(), g);
        var report = ArchitectureReportDocuments.from(base.title(), "de", base.requirement(), base.scope(),
                "", List.of(), base.diagram(), base.scene(), null, recorded, base.functionalDesign());
        var src = new ArchitecturePdfRenderer.DocumentSource("Projekt", report.title(), 1, "author", null, null,
                "reviewer", "reader", false, "de", Map.of(), null, report.functionalDesign(),
                FunctionalDesignSections.Profile.FULL, recorded.graphSha256(), recorded.guidance());
        var meta = new ArchitecturePdfRenderer.SnapshotMetadata("P", "R", e.snapshotId(), "provider",
                "main", "commit", List.of(), "PARTIAL", report.requirement(), "model", src);
        var bytes = new ArchitecturePdfRenderer().render(report.scene(), meta, Map.of(), Map.of(), Locale.GERMAN);
        try (var word = new XWPFDocument(new ByteArrayInputStream(new ArchitectureReportDocxRenderer().render(report)));
             var extractor = new XWPFWordExtractor(word); var pdf = Loader.loadPDF(bytes)) {
            for (String text : List.of(extractor.getText(), new PDFTextStripper().getText(pdf))) {
                assertThat(text.replaceAll("\\s+", "")).contains("recordedBasis", "recordedWitness", "PROPOSED",
                        g.profileSha256(), g.catalogueFingerprint(), g.inputSha256(), "2026.03");
            }
        }
        var context = ReportRenderContext.ofPayload(new ArchitectureInventory(report.diagram(), Map.of(), Map.of(),
                Map.of("snapshot_id", e.snapshotId()), true, null, report.requirement(), null, recorded.guidance()));
        var csv = new String(new ArchitectureInventoryTable(false).render(context).bytes(), StandardCharsets.UTF_8);
        assertThat(csv).contains("guidance_view", "guidance_trace", "PROPOSED", "guidance_reference", g.profileSha256(),
                "recordedWitness", "recordedBasis", e.snapshotId()).doesNotContain("architecture_relation");
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(new ArchitectureInventoryTable(true).render(context).bytes()))) {
            assertThat(workbook.getSheet("Sichtenprüfung").getLastRowNum()).isEqualTo(5);
        }
    }
}
