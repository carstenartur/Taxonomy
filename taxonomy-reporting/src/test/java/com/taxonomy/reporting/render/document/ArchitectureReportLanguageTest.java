package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.*;
import com.taxonomy.extension.api.report.ReportRenderContext;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ArchitectureReportLanguageTest {
    @Test void frozenCatalogueTitlesFollowTheDocumentLanguageAndPreserveRenamedElements() throws Exception {
        var report = new ArchitectureReport();
        report.setBusinessText("Catalogue request");
        var view = new RequirementArchitectureView();
        var accounting = new RequirementElementView();
        accounting.setNodeCode("BP-1016");
        accounting.setTitle("Accounting");
        accounting.retainCatalogueTitles("Accounting", "Rechnungswesen");
        var renamed = new RequirementElementView();
        renamed.setNodeCode("BP-1017");
        renamed.setTitle("Custom title");
        renamed.retainCatalogueTitles("Acquire Data", "Daten beschaffen");
        view.setIncludedElements(List.of(accounting, renamed));
        report.setArchitectureView(view);
        var text = new ArchitectureReportTextRenderer();
        try (var word = new XWPFDocument(new ByteArrayInputStream(new ArchitectureReportDocxRenderer().render(report, "de")));
             var extractor = new XWPFWordExtractor(word)) {
            for (String rendered : List.of(text.renderMarkdown(report, "de"), text.renderHtml(report, "de"), extractor.getText())) {
                assertThat(rendered).contains("Rechnungswesen", "Custom title").doesNotContain("Daten beschaffen");
            }
        }
        assertThat(text.renderMarkdown(report, "en")).contains("Accounting", "Custom title").doesNotContain("Rechnungswesen");
        assertThat(accounting.getTitle()).isEqualTo("Accounting");
    }

    @Test void isolatedLocalProposalRemainsIdentifiableInWordAndTextWithoutAnyScore() throws Exception {
        var report = new ArchitectureReport();
        report.setBusinessText("Emergency workplace");
        var view = new RequirementArchitectureView();
        var proposal = new RequirementElementView();
        proposal.setNodeCode("CR-1002");
        proposal.setTitle("Storage");
        proposal.retainCatalogueTitles("Storage", "Speicher");
        proposal.setOrigin(NodeOrigin.FRAGMENT_PROPOSAL);
        proposal.setIncludedBecause("Local match");
        view.setIncludedElements(List.of(proposal));
        report.setArchitectureView(view);
        var graph = new com.taxonomy.export.DiagramProjectionService().projectRaw(view, "Review");
        var scene = new com.taxonomy.export.LayeredDiagramLayoutService().layout(graph);
        com.taxonomy.reporting.api.document.ArchitectureEvidence.validateEvidence(graph, scene);
        var analysis = new AnalysisResult();
        analysis.setArchitectureView(view);
        assertThat(com.taxonomy.export.AnalysisDiagramSource.from(analysis).germanTitles())
                .containsEntry("CR-1002", "Bausteinvorschlag · Speicher");
        var text = new ArchitectureReportTextRenderer();
        try (var word = new XWPFDocument(new ByteArrayInputStream(new ArchitectureReportDocxRenderer().render(report, "de")));
             var extractor = new XWPFWordExtractor(word)) {
            for (var output : List.of(text.renderMarkdown(report, "de"), extractor.getText())) {
                assertThat(output).contains("Bausteinvorschlag · Speicher", "Nicht bewertet", "Local match")
                        .doesNotContain("KI-Vorschlag", "Konfidenz: 0");
            }
        }
        assertThat(text.renderMarkdown(report, "en")).contains("Fragment proposal · Storage", "Not evaluated");
        assertThat(proposal.getTitle()).isEqualTo("Storage");
    }

    @Test void retainedModelAndCatalogueAreReadableInEveryDeliveredDocument() throws Exception {
        var report = new ArchitectureReport();
        report.setBusinessText("Museum catalogue");
        report.setModelBinding(new AnalysisModelBinding(AnalysisModelBinding.State.CATALOGUE_UNRESOLVED,
                "museum-repo", "museum-workspace", "past", null, 17L, "SEMANTIC", "a".repeat(64),
                null, "definition-4", java.util.Set.of("BP"), AnalysisScope.full(), "brief-9", Map.of(),
                List.of(new AnalysisModelBinding.Reference("standard", "standard-source", "edition-3",
                        "section-5", Map.of())), java.util.Set.of(), null, "executed-7"));
        var renderer = new ArchitectureReportTextRenderer();
        try (var doc = new XWPFDocument(new ByteArrayInputStream(new ArchitectureReportDocxRenderer().render(report, "de")));
             var extractor = new XWPFWordExtractor(doc)) {
            for (String visible : List.of(renderer.renderMarkdown(report, "de"), renderer.renderHtml(report, "de"),
                    extractor.getText())) {
                assertThat(visible).contains("Katalogzuordnung im Projekt", "Ausgeführte Kataloggeneration",
                        "executed-7", "definition-4", "edition-3", "section-5", "brief-9", "a".repeat(64));
            }
        }
    }

    @Test void markdownLinksKeepInheritedForegroundAndUnderlineOnDarkPaperAndLightPanels() {
        var report = new ArchitectureReport();
        report.setBusinessText("""
                [Original requirement link](https://example.invalid/requirement)

                | Name | Evidence |
                |---|---|
                | First | Original evidence |
                | Second | [Original panel link](https://example.invalid/evidence) |
                """);
        var theme = com.taxonomy.export.ExportTheme.fromStylesheet("""
                :root{--taxonomy-surface-background:#102030;--taxonomy-panel-background:#fff}
                """);
        String html = new ArchitectureReportTextRenderer(() -> theme).renderHtml(report);
        assertThat(html).contains("html,body{background:#102030;color:#FFFFFF}",
                "{background:#FFFFFF;color:#17212B}",
                "<a href=\"https://example.invalid/requirement\">Original requirement link</a>",
                "<td><a href=\"https://example.invalid/evidence\">Original panel link</a></td>",
                "a:link,a:visited{color:inherit;text-decoration:underline}");
    }

    @Test void boldTableEvidenceInheritsItsPanelForegroundWhenCustomerPaperIsDark() {
        var report = new ArchitectureReport();
        report.setBusinessText("""
                Original requirement.

                | Name | Evidence |
                |---|---|
                | First | Original evidence |
                | Second | **BOLD-CONTEXT-END** |
                """);
        var theme = com.taxonomy.export.ExportTheme.fromStylesheet("""
                :root{--taxonomy-surface-background:#102030;--taxonomy-panel-background:#fff}
                """);
        String html = new ArchitectureReportTextRenderer(() -> theme).renderHtml(report);
        assertThat(html).contains("html,body{background:#102030;color:#FFFFFF}",
                "<td><strong>BOLD-CONTEXT-END</strong></td>", "td strong{color:inherit}");
    }

    @Test void defaultExportsUseRecordedLanguageAndReasonsAndRespectExplicitOverrides() throws Exception {
        var report = new ArchitectureReport();
        report.setBusinessText("Example requirement");
        report.setLanguageTag("de");
        report.setNodeReasons(Map.of("BP", "Original reason for retaining this process."));
        var text = new ArchitectureReportTextRenderer();
        var word = new ArchitectureReportDocxRenderer();
        var direct = List.of(text.renderMarkdown(report), text.renderHtml(report), wordText(word.render(report)));
        var recorded = ReportRenderContext.of(report);
        var overrides = new ReportRenderContext(report, Map.of("language", "en", "nodeReasons", Map.of()));
        var extensions = List.of(new MarkdownReportRendererExtension(text), new HtmlReportRendererExtension(text),
                new DocxReportRendererExtension(word));
        for (String visible : direct)
            assertThat(visible).contains("Architekturbericht", "Original reason for retaining this process.");
        for (var extension : extensions) {
            byte[] saved = extension.render(recorded).bytes();
            byte[] overridden = extension.render(overrides).bytes();
            boolean docx = extension instanceof DocxReportRendererExtension;
            assertThat(docx ? wordText(saved) : new String(saved, StandardCharsets.UTF_8))
                    .contains("Architekturbericht", "Original reason for retaining this process.");
            assertThat(docx ? wordText(overridden) : new String(overridden, StandardCharsets.UTF_8))
                    .doesNotContain("Architekturbericht", "Original reason for retaining this process.")
                    .contains("Architecture");
        }
    }

    private static String wordText(byte[] bytes) throws Exception {
        try (var document = new XWPFDocument(new ByteArrayInputStream(bytes));
             var extractor = new XWPFWordExtractor(document)) {
            return extractor.getText();
        }
    }

    @Test void liveWordAndTextUseGermanLabelsWithoutTranslatingRecordedReasons() throws Exception {
        var report = new ArchitectureReport();
        report.setBusinessText("A recorded requirement in its original language.");
        report.setScores(Map.of("CP", 100d));
        var recommendation = new ArchitectureRecommendation();
        recommendation.setReasoning(List.of("An unchanged original explanation. ORIGINAL-ENGLISH-END-7319"));
        report.setRecommendation(recommendation);
        String nodeReason = "The recorded reason remains in its original language. ".repeat(80) + "LIVE-NODE-REASON-END-721";
        var context = new ReportRenderContext(report, Map.of("language", "de", "nodeReasons", Map.of("CP", nodeReason)));
        String markdown = new String(new MarkdownReportRendererExtension(new ArchitectureReportTextRenderer())
                .render(context).bytes(), StandardCharsets.UTF_8);
        String html = new String(new HtmlReportRendererExtension(new ArchitectureReportTextRenderer())
                .render(context).bytes(), StandardCharsets.UTF_8);
        byte[] bytes = new DocxReportRendererExtension(new ArchitectureReportDocxRenderer()).render(context).bytes();
        try (var document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            String word = new XWPFWordExtractor(document).getText();
            for (String visible : List.of(markdown, html, word)) {
                assertThat(visible).contains("Architekturbericht", "Zugrunde liegende Anforderung",
                        "Empfehlung aus gespeicherter Evidenz", "ORIGINAL-ENGLISH-END-7319", nodeReason)
                        .doesNotContain("Ad-hoc report", "Detected patterns", "Generated by Taxonomy");
            }
        }
        assertThat(html).contains("<html lang=\"de\">");
    }
}
