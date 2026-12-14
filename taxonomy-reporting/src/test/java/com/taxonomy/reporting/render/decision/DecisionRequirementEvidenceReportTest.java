package com.taxonomy.reporting.render.decision;

import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.reporting.render.document.ArchitectureReportDocuments;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.OrganizationFragmentUse;
import com.taxonomy.dto.OrganizationBlockMatch;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Handoff;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.api.decision.DecisionReportScope;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;

import static com.taxonomy.dto.RequirementNodeAssessment.*;
import static org.assertj.core.api.Assertions.assertThat;

class DecisionRequirementEvidenceReportTest {
    private static final String QUOTE = "  Retain <archive> copies.  ";
    private static final String SOURCE = QUOTE + "\nReview recovery targets.";
    private static final String QUESTION = "What recovery target applies?";

    @Test
    void readerBriefUsesTheSameSourceAndOpenDecisionAcrossRecipientFormats() throws Exception {
        var full = assessedReport();
        var report = full.withScope(full.scope().withOptions(DecisionReportOptions.brief()));
        var diagram = new DecisionChapterDiagramRenderer();
        var html = new DecisionRationaleHtmlRenderer(diagram).render(report);
        assertThat(html).contains("Open questions", QUESTION, "Full export profile", "Retain &lt;archive&gt; copies.",
                "If archive copies are required", "Source text [0,", "Optional");
        assertThat(html).doesNotContain("requirement-evidence\"><h2>", "<section class=\"report-section recorded-reasons");
        try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagram).render(report)));
             var extractor = new XWPFWordExtractor(document)) {
            assertThat(extractor.getText()).contains("Open questions", QUESTION, "Full export profile", "Retain <archive> copies.",
                            "If archive copies are required", "Source text [0,", "Optional")
                    .doesNotContain("Recorded node reasons");
            assertThat(extractor.getText().split(java.util.regex.Pattern.quote(QUESTION), -1)).hasSize(2);
        }
    }

    @Test
    void decisionReportsKeepSourceBoundHandoffsAndOutstandingQuestionsWithinTheSelectedScope() throws Exception {
        var base = ReportPresentationRegressionTest.report("de");
        var source = new SourceSpan(0, base.requirement().length(), base.requirement());
        var first = new FunctionalDesign.Step("S1", "", "Antragsteller", "Entscheidung beantragen", "decision",
                "", "beantragt", "", RequirementDuty.Kind.FUNCTION, source);
        var second = new FunctionalDesign.Step("S2", "", "Prüfstelle", "Antrag prüfen", "decision",
                "beantragt", "", "", RequirementDuty.Kind.FUNCTION, source);
        var transfer = new FunctionalDesign.Transfer("S1", "S2", "decision", "beantragt", source);
        var design = new FunctionalDesign(com.taxonomy.identity.StableIdentityHash.sha256(base.requirement()),
                FunctionalDesign.Status.PARTIAL, List.of(first, second), List.of(transfer), List.of("Wer erteilt die Freigabe?"), List.of());
        var report = base.withArchitecture(base.architecture().withFunctionalDesign(design));
        var diagram = new DecisionChapterDiagramRenderer();
        var summaryOnly = new DecisionReportOptions(DecisionReportOptions.Profile.BRIEF, null, null, null,
                java.util.Set.of(DecisionReportOptions.Section.SUMMARY));
        var withoutCover = new DecisionReportOptions(DecisionReportOptions.Profile.BRIEF, null, null, null,
                java.util.Set.of(DecisionReportOptions.Section.SUMMARY, DecisionReportOptions.Section.ARCHITECTURE));
        for (var options : List.of(DecisionReportOptions.brief(), withoutCover, summaryOnly, base.scope().options())) {
            var selected = report.withScope(report.scope().withOptions(options));
            var html = new DecisionRationaleHtmlRenderer(diagram).render(selected);
            try (var docx = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagram).render(selected)));
                 var word = new XWPFWordExtractor(docx)) {
                for (String text : List.of(html, word.getText())) {
                    if (options == summaryOnly) {
                        assertThat(text).doesNotContain("Wer erteilt die Freigabe?", "S1 → S2");
                    } else {
                        assertThat(text).contains("S1 → S2", "Antragsteller", "Prüfstelle", "Wer erteilt die Freigabe?");
                        if (options.usesBriefLayout()) {
                            assertThat(text).containsSubsequence("Kurzfassung", "S1 → S2", "Wer erteilt die Freigabe?", base.requirement());
                            assertThat(text).containsOnlyOnce(base.requirement());
                        }
                    }
                }
            }
        }
    }

    @Test
    void explicitCatalogueSelectionRetainsTheRequirementWorkflowInBothDecisionTables() throws Exception {
        var base = ReportPresentationRegressionTest.report("de");
        var source = new SourceSpan(0, base.requirement().length(), base.requirement());
        var design = new FunctionalDesign(com.taxonomy.identity.StableIdentityHash.sha256(base.requirement()),
                FunctionalDesign.Status.PROPOSED, List.of(
                        new FunctionalDesign.Step("S1", "", "Antragsteller", "Entscheidung beantragen", "decision",
                                "", "beantragt", "", RequirementDuty.Kind.FUNCTION, source),
                        new FunctionalDesign.Step("S2", "", "Prüfstelle", "Antrag prüfen", "decision",
                                "beantragt", "", "", RequirementDuty.Kind.FUNCTION, source)),
                List.of(new FunctionalDesign.Transfer("S1", "S2", "decision", "beantragt", source)), List.of(), List.of());
        var graph = new DiagramModel("Auswahl", List.of(new DiagramNode("CP-1", "Auswahl", "CP", 1, true, 1)),
                List.of(), new com.taxonomy.diagram.DiagramLayout("LR", false));
        var evidence = new ArchitectureReportDocument.SnapshotEvidence(1L, 2L, 3L, 4, "fixture-snapshot",
                "fixture-repository", "fixture-workspace", "fixture-branch", "a".repeat(40), "MOCK", "fixture-model",
                "fixture-taxonomy", ArchitectureReportDocument.graphSha256(graph));
        var architecture = ArchitectureReportDocuments.from("Auswahl", "de", base.requirement(), "", "", List.of(),
                graph, new LayeredDiagramLayoutService().layout(graph), null, evidence, design);
        var options = new DecisionReportOptions(DecisionReportOptions.Profile.FULL, java.util.Set.of("CP"), null, null, null);
        var report = base.withArchitecture(architecture).withScope(base.scope().withOptions(options));
        var context = ReportRenderContext.ofPayload(report);
        var csv = new String(new DecisionEvidenceTable(false).render(context).bytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csv).contains("functional_transfer", "source_requirement", "CP-1", "Antrag prüfen", design.sourceSha256())
                .doesNotContain("CI-1151");
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                new ByteArrayInputStream(new DecisionEvidenceTable(true).render(context).bytes()))) {
            var review = workbook.getSheetAt(workbook.getActiveSheetIndex());
            assertThat(review.getSheetName()).isEqualTo("Prüfübersicht");
            assertThat(review.getRow(2).getCell(1).toString()).isEqualTo("CP");
            var transfer = review.getRow(3);
            assertThat(transfer.getCell(0).toString()).contains("S1 → S2");
            var link = new org.apache.poi.ss.util.CellReference(transfer.getCell(3).getHyperlink().getAddress());
            assertThat(link.getSheetName()).isEqualTo("Requirement trace");
            var row = workbook.getSheet(link.getSheetName()).getRow(link.getRow());
            assertThat(row.getCell(0).toString()).isEqualTo("functional_transfer");
            assertThat(row.getCell(link.getCol()).toString()).isEqualTo(base.requirement());
        }
        var summary = new DecisionReportOptions(DecisionReportOptions.Profile.BRIEF, java.util.Set.of("CP"), null, null,
                java.util.Set.of(DecisionReportOptions.Section.SUMMARY));
        var restricted = ReportRenderContext.ofPayload(report.withScope(report.scope().withOptions(summary)));
        assertThat(new String(new DecisionEvidenceTable(false).render(restricted).bytes(), java.nio.charset.StandardCharsets.UTF_8))
                .doesNotContain("functional_transfer", "source_requirement", "Antrag prüfen");
    }

    @Test
    void generatedContributionIsLocalizedAndItsIdenticalSecondCopyIsOmitted() {
        String generated = "Requirement-scoped contribution: Inhalt abrufen.";
        var labels = new DecisionReportLabels("de");
        assertThat(DecisionReportPresentation.nodeReason(generated + "\n\nInhalt abrufen.", labels))
                .isEqualTo("Beitrag zur Anforderung: Inhalt abrufen.");
        assertThat(DecisionReportPresentation.nodeReason(generated + "\n\nAnderer Hinweis.", labels))
                .isEqualTo("Beitrag zur Anforderung: Inhalt abrufen.\n\nAnderer Hinweis.");
        String authored = "Quellzitat: " + generated;
        assertThat(DecisionReportPresentation.nodeReason(authored, labels)).isEqualTo(authored);
    }

    @Test
    void briefIdentifiesTheDisplayedGraphInHtmlWordAndDocumentProperties() throws Exception {
        var base = ReportPresentationRegressionTest.report("en");
        var diagram = new DecisionChapterDiagramRenderer();
        var report = base.withScope(base.scope().withOptions(DecisionReportOptions.brief()));
        var saved = report.architecture().evidence();
        assertThat(new DecisionRationaleHtmlRenderer(diagram).render(report)).contains(saved.graphSha256());
        try (var docx = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagram).render(report)));
             var text = new XWPFWordExtractor(docx)) {
            assertThat(text.getText()).contains(saved.graphSha256());
            var properties = docx.getProperties().getCustomProperties();
            assertThat(properties.getProperty("taxonomy.snapshot.id").getLpwstr()).isEqualTo(saved.snapshotId());
            assertThat(properties.getProperty("taxonomy.graph.sha256").getLpwstr()).isEqualTo(saved.graphSha256());
        }
    }

    @Test
    void readerBriefLocalizesAnEmbeddedConditionalProposalAndReferencesTheVerbatimSource() throws Exception {
        var base = ReportPresentationRegressionTest.report("de");
        var element = base.architecture().elements().stream().filter(row -> !row.container()).findFirst().orElseThrow();
        String authored = "Die Fachstelle zitiert den Feldnamen Condition: in ihrer Notiz.";
        String raw = authored + "\n\n" + com.taxonomy.dto.RequirementElementView.CONDITIONAL_HEADING
                + "Condition: Nur im Ausfall | Sitzung eröffnen. | Original: " + base.requirement();
        var report = base.withArchitecture(base.architecture().withNodeReasons(Map.of(element.id(), raw)))
                .withScope(base.scope().withOptions(DecisionReportOptions.brief()));
        var diagram = new DecisionChapterDiagramRenderer();
        var html = new DecisionRationaleHtmlRenderer(diagram).render(report);
        try (var docx = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagram).render(report)));
             var extractor = new XWPFWordExtractor(docx)) {
            for (String output : List.of(html, extractor.getText())) {
                assertThat(output).contains(authored, "Bedingter Beitragsvorschlag", "Bedingung: Nur im Ausfall",
                                "Sitzung eröffnen.", "Quelltext [0, " + base.requirement().length() + ")")
                        .doesNotContain("Conditional contribution proposal.", "Condition: Nur im Ausfall", "Original: " + base.requirement());
            }
        }
    }

    @Test
    void budgetFailuresAppearInReviewNotesAndLeaveTheBusinessQuestionVisible() {
        var base = ReportPresentationRegressionTest.report("de");
        var arch = base.architecture();
        String error = "TECHNICAL_ASSESSMENT_FAILURE: PROMPT_BUDGET: prompt/schema input size 19000 exceeds 16000"
                + " (characters and UTF-8 bytes checked); catalogue evidence was not truncated";
        String question = "Welcher Dienst gibt die Freigabe?";
        var selected = ArchitectureReportDocuments.from(arch.title(), "de", base.requirement(), arch.scope(),
                arch.recommendation(), List.of("CP-1: " + error, question, "SOURCE_UNRESOLVED CP-1: " + question,
                        "Hinweis aus der Kandidatenprüfung: SOURCE_UNRESOLVED CP-1: " + question), arch.diagram(), arch.scene(), null, arch.evidence());
        var report = base.withArchitecture(selected).withScope(base.scope().withOptions(DecisionReportOptions.brief()));
        var groups = DecisionReaderBrief.sections(report, DecisionReportLabels.forReport(report));
        assertThat(groups.stream().filter(group -> group.title().equals("Offene Fragen")).findFirst().orElseThrow().lines())
                .contains(question).noneMatch(line -> line.contains("16000") || line.contains("SOURCE_UNRESOLVED"));
        assertThat(groups.stream().filter(group -> group.title().equals("Prüfhinweise")).findFirst().orElseThrow().lines())
                .anyMatch(line -> line.contains("Eingabegrenze von 16000")).noneMatch(line -> line.contains("PROMPT_BUDGET"));
    }

    @Test
    void readerBriefSuppliesRequestedNavigationAndOmitsItByDefault() throws Exception {
        var full = assessedReport();
        var diagram = new DecisionChapterDiagramRenderer();
        for (var choice : DecisionReportOptions.Contents.values()) {
            var options = new DecisionReportOptions(DecisionReportOptions.Profile.BRIEF, null, choice, null, null);
            var report = full.withScope(full.scope().withOptions(options));
            var html = new DecisionRationaleHtmlRenderer(diagram).render(report);
            assertThat(html.contains("href=\"#brief_section_1\"")).isEqualTo(choice != DecisionReportOptions.Contents.NONE);
            try (var docx = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagram).render(report)))) {
                assertThat(docx.getDocument().xmlText().contains("anchor=\"brief_section_1\""))
                        .isEqualTo(choice != DecisionReportOptions.Contents.NONE);
            }
        }
        assertThat(new DecisionReportOptions(DecisionReportOptions.Profile.BRIEF, null, null, null, null).contents())
                .isEqualTo(DecisionReportOptions.Contents.NONE);
    }

    @Test
    void jsonKeepsTheUneditedSourceAndEveryClaim() {
        var mapper = JsonMapper.builder().build();
        var bytes = new DecisionRationaleJsonRenderer(mapper)
                .render(ReportRenderContext.ofPayload(assessedReport())).bytes();
        var report = mapper.readTree(bytes);
        assertThat(report.path("nodeAssessments").path("BP").size()).isEqualTo(2);
        assertThat(report.path("requirementEvidence").path("overview").path("withEvidence").asInt()).isEqualTo(1);
        assertThat(report.path("requirement").asString()).isEqualTo(SOURCE);
        var claims = report.path("nodeAssessments").path("BP");
        assertThat(claims.get(0).path("requirementQuote").asString()).isEqualTo(QUOTE);
        assertThat(claims.get(0).path("contributionType").asString()).isEqualTo("SUPPORTS");
        assertThat(claims.get(1).path("question").asString()).isEqualTo(QUESTION);
    }

    @Test
    void htmlDisplaysSupportedIndirectAndUnresolvedDirectClaimsWithTheirOwnColors() {
        var html = new DecisionRationaleHtmlRenderer(new DecisionChapterDiagramRenderer())
                .render(assessedReport());
        assertThat(html).contains("Requirement contributions and evidence", "AI interpretations", "  Retain &lt;archive&gt; copies.  ",
                "Supports", "Direct subject", "Existing environment", "If archive copies are required",
                "Archive copies support recovery.", QUESTION, "#166534", "#92400E");
        assertThat(html).contains("1 of 2 passages with evidence in scope", "1 unattributable records",
                "All passages and evidence", "Cross-passage quote", "Passage 1 [0,", "href=\"#source_passage_1\"");
        assertThat(html).doesNotContain("Retain <archive> copies.");
    }

    @Test
    void docxIncludesSeparateStatusLabelsAndOriginalQuote() throws Exception {
        var renderer = new DecisionRationaleDocxRenderer(new DecisionChapterDiagramRenderer());
        try (var document = new XWPFDocument(new ByteArrayInputStream(renderer.render(assessedReport())));
                var extractor = new XWPFWordExtractor(document)) {
            assertThat(extractor.getText()).contains("1 of 2 passages with evidence in scope", "All passages and evidence", "Cross-passage quote",
                    "Requirement contributions and evidence", QUOTE, "Supported", "Clarification needed",
                    "If archive copies are required", QUESTION);
        }
    }

    @Test
    void docxKeepsEachClaimTogetherAcrossPagination() throws Exception {
        var renderer = new DecisionRationaleDocxRenderer(new DecisionChapterDiagramRenderer());
        try (var document = new XWPFDocument(new ByteArrayInputStream(renderer.render(assessedReport())))) {
            var paragraphs = document.getParagraphs();
            var texts = paragraphs.stream().map(XWPFParagraph::getText).toList();
            int firstStart = texts.indexOf("Supported · Supports");
            int firstEnd = texts.indexOf("Interpretation: Archive copies support recovery.");
            int secondStart = texts.indexOf("Clarification needed · Direct subject");
            int secondEnd = texts.indexOf("Open question: " + QUESTION);
            assertThat(paragraphs.subList(firstStart, firstEnd)).allMatch(XWPFParagraph::isKeepNext);
            assertThat(paragraphs.get(firstEnd).isKeepNext()).isFalse();
            assertThat(paragraphs.subList(secondStart, secondEnd)).allMatch(XWPFParagraph::isKeepNext);
            assertThat(paragraphs.get(secondEnd).isKeepNext()).isFalse();
        }
    }

    @Test
    void legacyReportsDisplayNeutralAbsence() {
        var html = new DecisionRationaleHtmlRenderer(new DecisionChapterDiagramRenderer()).render(baseReport());
        assertThat(html).contains("Passage overview was not recorded", "Requirement contributions and evidence", "No requirement evidence was recorded for individual catalogue nodes.");
    }

    @Test
    void unreviewedClausesRemainVisibleWithoutCreatingAnOpenDesignFinding() throws Exception {
        String source = "A repeated release must not increase <stock> twice.";
        var analysis = new com.taxonomy.dto.AnalysisResult();
        analysis.freezeRequirementEvidence(source);
        var fixture = baseReport();
        var report = new DecisionRationaleReport(fixture.title(), fixture.languageTag(), source, fixture.status(),
                fixture.metadata(), fixture.executiveSummary(), fixture.chapters(), fixture.leadingLeaves(),
                fixture.warnings(), fixture.productCoverageGaps(), fixture.discrepancies(), fixture.viewContext())
                .withRequirementEvidence(analysis.getRequirementEvidence());
        var diagrams = new DecisionChapterDiagramRenderer();
        var html = new DecisionRationaleHtmlRenderer(diagrams).render(report);
        assertThat(html).contains("Passages flagged for duty identification: 1", "&lt;stock&gt;", "The inventory may be incomplete.")
                .doesNotContain("Next duty to review", "Open 1");
        try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)));
                var extractor = new XWPFWordExtractor(document)) {
            assertThat(extractor.getText()).contains("Passages flagged for duty identification: 1", source)
                    .doesNotContain("Next duty to review", "Open 1");
        }
    }

    @Test
    void procurementCandidateKeepsItsOriginWhileAnAssessedOpenDutyRemainsActionable() throws Exception {
        String candidate = "Erst die dokumentierte Entscheidung der Leitung erteilt den Zuschlag.";
        String assessed = "Das Gremium muss den Bericht empfangen.";
        String source = candidate + " " + assessed + "\n";
        var assessment = new RequirementNodeAssessment(assessed, List.of(SubjectKind.PROCESS), List.of(RequirementKind.FUNCTIONAL),
                ContributionType.REQUIRES, EvidenceStatus.SUPPORTED, EvidenceBasis.EXPLICIT, Necessity.REQUIRED,
                Scope.DELIVERY, "", "Der Empfang ist erforderlich.", "", null,
                new RequirementDuty.Claim(assessed, RequirementDuty.Kind.FUNCTION, "Gremium", "Bericht", "", "Empfang im Register nachweisen."));
        String stop = "RELATION_SEARCH_PARTIAL: 16/16 evaluation attempts; 140 unfinished search batches. "
                + "20 unassessed sources; 22 pending and 2 unresolved source/target searches.";
        var evidence = RequirementEvidenceRegister.freeze(source, Map.of("BP", List.of(assessment)), null, stop);
        evidence.requireSource(source);
        assertThat(evidence.passages()).hasSize(3);
        assertThat(evidence.passages().getLast().span().exactText()).isEqualTo("\n");
        assertThat(evidence.getOverview().unvisited()).isEqualTo(2);
        assertThat(evidence.getTextPassageCoverage()).isEqualTo(new RequirementEvidenceRegister.TextPassageCoverage(2, 1));
        assertThat(evidence.select(java.util.Set.of()).getTextPassageCoverage().unvisited()).isEqualTo(2);
        assertThat(evidence.duties()).extracting(RequirementDuty::origin)
                .containsExactlyInAnyOrder(RequirementDuty.Origin.MODEL, RequirementDuty.Origin.SOURCE_CANDIDATE);
        var fixture = baseReport();
        var diagrams = new DecisionChapterDiagramRenderer();
        for (String language : List.of("de", "en")) {
            boolean de = "de".equals(language);
            var report = new DecisionRationaleReport(fixture.title(), language, source, fixture.status(), fixture.metadata(),
                    fixture.executiveSummary(), fixture.chapters(), fixture.leadingLeaves(), fixture.warnings(),
                    fixture.productCoverageGaps(), fixture.discrepancies(), fixture.viewContext()).withRequirementEvidence(evidence);
            String next = de ? "Als Nächstes prüfen · " : "Next duty to review · ";
            var html = new DecisionRationaleHtmlRenderer(diagrams).render(report);
            try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)));
                 var word = new XWPFWordExtractor(document)) {
                for (String text : List.of(html, word.getText())) {
                    assertThat(text).contains(next + assessed, de ? "Offen 1" : "Open 1",
                                    de ? "Zur Pflichtenerfassung vorgemerkte Textstellen: 1" : "Passages flagged for duty identification: 1",
                                    de ? "16/16 Bewertungsversuche" : "16/16 evaluation attempts",
                                    de ? "1 von 2 Passagen mit Belegen im betrachteten Umfang · 1 ohne zugeordneten Beleg"
                                            : "1 of 2 passages with evidence in scope · 1 without attributed evidence")
                            .doesNotContain(next + candidate, de ? "Offen 2" : "Open 2");
                    if (de) assertThat(text).doesNotContain("unfinished search batches");
                }
            }
            var context = ReportRenderContext.ofPayload(report);
            var csv = new String(new DecisionEvidenceTable(false).render(context).bytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertThat(csv).contains("duty_origin,csv_escaped_columns");
            assertThat(csv.lines().filter(line -> line.startsWith("\"duty\",")).toList())
                    .anySatisfy(row -> assertThat(row).contains(candidate).endsWith("\"SOURCE_CANDIDATE\","))
                    .anySatisfy(row -> assertThat(row).contains(assessed).endsWith("\"MODEL\","));
            try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                    new ByteArrayInputStream(new DecisionEvidenceTable(true).render(context).bytes()))) {
                var sheet = workbook.getSheetAt(0);
                int origin = java.util.stream.StreamSupport.stream(sheet.getRow(0).spliterator(), false)
                        .filter(cell -> "duty_origin".equals(cell.getStringCellValue()))
                        .findFirst().orElseThrow().getColumnIndex();
                assertThat(sheet).filteredOn(row -> "duty".equals(row.getCell(0).getStringCellValue()))
                        .extracting(row -> row.getCell(origin).getStringCellValue())
                        .containsExactlyInAnyOrder("SOURCE_CANDIDATE", "MODEL");
            }
        }
    }

    @Test
    void countsSeparateReadingsOfTheSameSourceOccurrenceInBothForwardedFormats() throws Exception {
        String quote = "A repeated release must leave the available inventory unchanged.";
        var interpretations = List.of("available inventory", "inventory").stream().map(object ->
                new RequirementNodeAssessment(quote, List.of(SubjectKind.INFORMATION), List.of(RequirementKind.CONSTRAINT),
                        ContributionType.CONSTRAINS, EvidenceStatus.SUPPORTED, EvidenceBasis.EXPLICIT, Necessity.REQUIRED,
                        Scope.DELIVERY, "", "The release is constrained.", "", null,
                        new RequirementDuty.Claim(quote, RequirementDuty.Kind.PROHIBITION, "", object, "repeated release",
                                "Compare the balances before and after the repeated event."))).toList();
        var register = RequirementEvidenceRegister.freeze(quote, Map.of("BP", interpretations), null, null);
        register.requireSource(quote);
        var fixture = baseReport();
        var report = new DecisionRationaleReport(fixture.title(), fixture.languageTag(), quote, fixture.status(),
                fixture.metadata(), fixture.executiveSummary(), fixture.chapters(), fixture.leadingLeaves(),
                fixture.warnings(), fixture.productCoverageGaps(), fixture.discrepancies(), fixture.viewContext())
                .withRequirementEvidence(register);
        var diagrams = new DecisionChapterDiagramRenderer();
        String counts = "Distinct source occurrences 1 · Entries across those occurrences 2";
        assertThat(new DecisionRationaleHtmlRenderer(diagrams).render(report)).contains(counts, "Proposed verification", "Open 2");
        try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)));
                var extractor = new XWPFWordExtractor(document)) {
            assertThat(extractor.getText()).contains(counts, "Proposed verification", "Open 2");
        }
    }

    @Test
    void reportKeepsBranchWitnessesAvailableEvenWhenNoDutyHasACompletePath() throws Exception {
        String source = "The clerk must receive the record on success. It stays pending on failure.";
        var original = RequirementEvidenceRegister.freeze(source, Map.of(), null, null);
        assertThat(original.duties()).isNotEmpty().allMatch(duty -> duty.state() == RequirementDuty.State.OPEN);
        var witnesses = java.util.Arrays.stream(Handoff.Position.values()).map(position -> {
            boolean holds = position != Handoff.Position.END;
            String condition = holds ? "on success" : "on failure";
            String peer = switch (position) {
                case START -> "PRINT";
                case INTERMEDIATE -> "FILE";
                case END -> "WAIT";
            };
            var branch = new Handoff.Branch("success", holds, condition);
            var handoff = new Handoff("receive the record", "clerk", "record", "received", holds ? "processed" : "pending",
                    peer, "PRODUCES", Direction.OUTGOING, holds ? Direction.OUTGOING : Direction.INCOMING, position, branch);
            return new RequirementEvidenceRegister.Witness(RequirementEvidenceRegister.Kind.VERIFIED_RELATION,
                    "WORK", List.of(peer), "PRODUCES", Direction.OUTGOING, condition,
                    new RequirementEvidenceRegister.Location(RequirementEvidenceRegister.Attribution.EXACT, 0,
                            source.indexOf(condition), source.indexOf(condition) + condition.length()),
                    RequirementEvidenceRegister.State.CONDITIONAL, "REQUIRED", null, condition,
                    "The work is attributable.", "", null, List.of(), null, handoff);
        }).toList();
        var register = new RequirementEvidenceRegister(6, original.sourceSha256(), original.passages(), witnesses, "", original.duties());
        var scoped = register.select(java.util.Set.of("WORK", "WAIT"));
        var fixture = baseReport();
        var diagrams = new DecisionChapterDiagramRenderer();
        for (String language : List.of("en", "de")) {
            boolean de = language.equals("de");
            String change = de ? "Zustandswechsel " : "State change ";
            String success = de ? "Trifft zu · success · on success" : "Applies · success · on success";
            String failure = de ? "Trifft nicht zu · success · on failure" : "Does not apply · success · on failure";
            String start = (de ? "Startschritt" : "Start step") + " · WORK → PRINT · " + change + "received → processed";
            String middle = (de ? "Zwischenschritt" : "Intermediate step") + " · WORK → FILE · " + change + "received → processed";
            String end = (de ? "Endschritt" : "End step") + " · WAIT → WORK · " + change + "received → pending";
            var report = new DecisionRationaleReport(fixture.title(), language, source, fixture.status(),
                    fixture.metadata(), fixture.executiveSummary(), fixture.chapters(), fixture.leadingLeaves(),
                    fixture.warnings(), fixture.productCoverageGaps(), fixture.discrepancies(), fixture.viewContext());
            for (var evidence : List.of(register, scoped)) {
                var selected = report.withRequirementEvidence(evidence);
                var html = new DecisionRationaleHtmlRenderer(diagrams).render(selected);
                try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(selected)));
                        var extractor = new XWPFWordExtractor(document)) {
                    for (String text : List.of(html, extractor.getText())) {
                        assertThat(text).contains(failure, de ? "Zur Pflichtenerfassung vorgemerkte Textstellen" : "Passages flagged for duty identification")
                                .doesNotContain(de ? "Als Nächstes prüfen" : "Next duty to review");
                        if (evidence == register) {
                            assertThat(text).contains(success, "#1 · " + start, "#2 · " + middle, "#3 · " + end);
                        } else {
                            assertThat(text).contains("#1 · " + end).doesNotContain(success, start, middle, "#3 · " + end);
                        }
                    }
                }
            }
        }
    }

    @Test
    void externalRecipientDesignRoundTripsThroughScopedEvidenceAndBothDocumentFormats() throws Exception {
        String source = "On withdrawal the first reader receives the <record>.";
        var base = RequirementEvidenceRegister.freeze(source, Map.of(), null, null);
        var branch = new Handoff.Branch("withdrawal", true, "On withdrawal");
        var before = new Handoff(source, "reader", "<record>", "released", "available", "APP", "CONSUMES",
                Direction.INCOMING, Direction.OUTGOING, Handoff.Position.START, branch);
        var witness = new RequirementEvidenceRegister.Witness(RequirementEvidenceRegister.Kind.VERIFIED_RELATION,
                "INFO", List.of("APP"), "CONSUMES", Direction.INCOMING, source,
                new RequirementEvidenceRegister.Location(RequirementEvidenceRegister.Attribution.EXACT, 0, 0, source.length()),
                RequirementEvidenceRegister.State.CONDITIONAL, "REQUIRED", null, "On withdrawal", "Prepares the record.",
                "", null, List.of(), null, before);
        var entry = new com.taxonomy.dto.ExternalHandoffEvidence.View(com.taxonomy.dto.ExternalHandoffEvidence.State.VERIFIED_DESIGN,
                "APP", "APP", "INFO", source, "reader", "<record>", "available", "received", "On withdrawal",
                source, "first reader", "The application passes on the released record.");
        var register = new RequirementEvidenceRegister(6, base.sourceSha256(), base.passages(), List.of(witness), "", List.of(), List.of(entry));
        var mapper = JsonMapper.builder().build();
        register = mapper.readValue(mapper.writeValueAsString(register), RequirementEvidenceRegister.class);
        register.requireSource(source);
        assertThat(register.withStopReason("limit").externalHandoffs()).containsExactly(entry);
        assertThat(register.select(java.util.Set.of("APP")).externalHandoffs()).isEmpty();
        assertThat(register.select(java.util.Set.of("APP", "INFO")).externalHandoffs()).containsExactly(entry);
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException().isThrownBy(() ->
                new RequirementEvidenceRegister(6, base.sourceSha256(), base.passages(), List.of(), "", List.of(), List.of(entry)));
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException().isThrownBy(() ->
                new RequirementEvidenceRegister(5, base.sourceSha256(), base.passages(), List.of(witness), "", List.of(), List.of(entry)));
        var fixture = baseReport();
        var report = new DecisionRationaleReport(fixture.title(), fixture.languageTag(), source, fixture.status(),
                fixture.metadata(), fixture.executiveSummary(), fixture.chapters(), fixture.leadingLeaves(),
                fixture.warnings(), fixture.productCoverageGaps(), fixture.discrepancies(), fixture.viewContext())
                .withRequirementEvidence(register);
        var diagrams = new DecisionChapterDiagramRenderer();
        assertThat(new DecisionRationaleHtmlRenderer(diagrams).render(report)).contains("Handoffs to external recipients",
                "Verified in the design", "Recipient in the requirement · first reader", "&lt;record&gt;");
        try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)));
                var extractor = new XWPFWordExtractor(document)) {
            assertThat(extractor.getText()).contains("Verified in the design", "Recipient in the requirement · first reader", source);
        }
    }

    @Test
    void exportedStepsKeepEachRecipientAndObjectWithTheCorrectBranch() throws Exception {
        String first = "The clerk sends the form to the archivist.";
        String guard = "If the notice mentions <draft>";
        String action = "the archivist sends the file to the reviewer.";
        String conditional = guard + ", " + action;
        String alternative = "Otherwise the archivist returns the notice to the clerk.";
        String unbound = "Otherwise the office forwards the copy to the registrar.";
        String original = String.join(" ", first, conditional, alternative, "The office closes at noon.", unbound);
        var reports = forward(original, RequirementEvidenceRegister.freeze(original, Map.of(), null, ""));
        var conditionOffset = original.indexOf(conditional);

        assertThat(reports.htmlStep(0)).contains("<strong>Handoff</strong>", first,
                "<dt>From</dt><dd>The clerk</dd>", "<dt>To</dt><dd>the archivist</dd>", "<dt>Object</dt><dd>the form</dd>");
        assertThat(reports.htmlStep(conditionOffset)).contains("<strong>Conditional step</strong>",
                "<strong>If the notice mentions &lt;draft&gt;</strong>, " + action,
                "<dt>To</dt><dd>the reviewer</dd>", "<dt>Object</dt><dd>the file</dd>").doesNotContain("<draft>");
        assertThat(reports.htmlStep(original.indexOf(alternative))).contains(
                "href=\"#process-step-" + conditionOffset + "\">Otherwise for step 2</a>", alternative,
                "<dt>To</dt><dd>the clerk</dd>", "<dt>Object</dt><dd>the notice</dd>");
        assertThat(reports.htmlStep(original.indexOf(unbound))).contains("<strong>Alternative &middot; check reference</strong>",
                unbound, "<dt>To</dt><dd>the registrar</dd>", "<dt>Object</dt><dd>the copy</dd>").doesNotContain("href=");

        assertThat(reports.word()).containsSequence(
                "1. Handoff · " + first, "From · The clerk | To · the archivist | Object · the form",
                "2. Conditional step · " + conditional, "Condition · " + guard + " | Action · " + action,
                "From · the archivist | To · the reviewer | Object · the file",
                "3. Otherwise for step 2 · " + alternative, "From · the archivist | To · the clerk | Object · the notice",
                "4. Alternative · check reference · " + unbound, "From · the office | To · the registrar | Object · the copy");
    }

    @Test
    void sourceProcessLimitIsVisibleInBothFormatsWithoutPromotingOmittedSteps() throws Exception {
        String sentence = "The clerk sends the file to the archivist.";
        String last = "The office sends the result to the buyer.";
        String original = (sentence + " ").repeat(128) + last;
        var reports = forward(original, RequirementEvidenceRegister.freeze(original, Map.of(), null, ""));
        String limit = "Additional sentences to review in the original · 1";
        assertThat(reports.html()).contains(limit).doesNotContain("id=\"process-step-" + original.indexOf(last) + "\"");
        assertThat(reports.htmlStep(127 * (sentence.length() + 1))).contains("<strong>Handoff</strong>", sentence);
        assertThat(reports.word()).contains(limit, "128. Handoff · " + sentence).doesNotContain("129. Handoff · " + last);
    }

    @Test
    void deliveredReportExplainsAnEmptyRankingAndKeepsProvenanceReachableAfterTheFindings() throws Exception {
        var fixture = baseReport();
        var report = new DecisionRationaleReport(fixture.title(), "en", SOURCE, fixture.status(),
                fixture.metadata(), fixture.executiveSummary(), fixture.chapters(), List.of(),
                List.of("Check the source revision"), fixture.productCoverageGaps(), fixture.discrepancies(), fixture.viewContext());
        var diagrams = new DecisionChapterDiagramRenderer();
        var labels = DecisionReportLabels.forReport(report);
        String html = new DecisionRationaleHtmlRenderer(diagrams).render(report);
        int passage = html.indexOf("class=\"source-passage-overview\"");
        int provenance = html.indexOf("id=\"decision_source\"");
        assertThat(html).containsOnlyOnce("id=\"decision_source\"").contains("href=\"#decision_source\"",
                labels.emptyLeafRanking(), "Check the source revision");
        assertThat(html.indexOf("No saved architecture for this report selection.")).isBetween(0, passage);
        assertThat(passage).isLessThan(provenance);
        assertThat(html.indexOf("class=\"metadata-grid\"")).isGreaterThan(provenance);
        assertThat(html).doesNotContain("aria-labelledby=\"decision_leaf_ranking\"");
        try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)))) {
            var paragraphs = document.getParagraphs().stream().map(XWPFParagraph::getText).toList();
            assertThat(paragraphs).contains(labels.emptyLeafRanking(), "Check the source revision");
            assertThat(paragraphs.indexOf("No saved architecture for this report selection."))
                    .isBetween(0, paragraphs.indexOf("Evidence by source passage"));
            assertThat(document.getTables()).noneMatch(table -> table.getRow(0).getCell(0).getText().equals(labels.rank()));
        }
    }

    @Test
    void reportScopeCountsConcreteElementsInBothLanguages() {
        var nodes = List.of(new DiagramNode("group", "Navigation", "Group", 0, false, 0, 1, false, null, true),
                new DiagramNode("e", "Element", "Process", 1, true, 1));
        var graph = new DiagramModel("Selection", nodes, List.of(), null);
        var evidence = new ArchitectureReportDocument.SnapshotEvidence(1L, 2L, 3L, 4, "fixture-snapshot",
                "fixture-repository", "fixture-workspace", "fixture-branch", "a".repeat(40), "MOCK", "fixture-model",
                "fixture-taxonomy", ArchitectureReportDocument.graphSha256(graph));
        for (String language : List.of("de", "en")) {
            var report = ReportPresentationRegressionTest.report(language);
            var architecture = ArchitectureReportDocuments.from("Selection", language, report.requirement(),
                    "", "", List.of(), graph, new LayeredDiagramLayoutService().layout(graph), null, evidence);
            var notice = DecisionReportPresentation.scopeNotice(report.withArchitecture(architecture));
            assertThat(notice).contains(language.equals("de")
                    ? "Architektur der Berichtsauswahl · Elemente: 1 · Beziehungen: 0"
                    : "Architecture in this report selection · Elements: 1 · Relationships: 0");
        }
    }

    @Test
    void modelInventoryHonorsTheReportSelectionAndTheAuditRemainsAvailableInCompactExports() throws Exception {
        var report = ReportPresentationRegressionTest.report("en");
        assertThat(DecisionReportPresentation.scopeNotice(report)).contains("Architecture in this report selection · Elements: 2 · Relationships: 1");
        var scope = report.scope();
        var compact = new DecisionReportOptions(DecisionReportOptions.Profile.COMPACT, null, null, null, null);
        var selection = report.withScope(new DecisionReportScope(scope.analysisScope(), scope.analysisCoverage(),
                scope.availableRoots(), scope.reportRoots(), scope.selectedNodeCodes(), scope.decisionTree(), compact,
                scope.analysisComplete(), scope.selectionComplete()));
        var diagrams = new DecisionChapterDiagramRenderer();
        var html = new DecisionRationaleHtmlRenderer(diagrams).render(selection);
        try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(selection)));
                var extractor = new XWPFWordExtractor(document)) {
            for (String output : List.of(html, extractor.getText())) {
                assertThat(output).contains("fixture-snapshot").doesNotContain("Architecture in this report selection", "No saved architecture for this report selection");
            }
            assertThat(html).contains("href=\"#decision_source\"", "id=\"decision_source\"");
        }
    }

    @Test
    void historicalEvidenceOmitsTheProcessSectionInBothDeliverables() throws Exception {
        String original = "The clerk sends the file to the archivist.";
        var current = RequirementEvidenceRegister.freeze(original, Map.of(), null, "");
        var historical = new RequirementEvidenceRegister(6, current.sourceSha256(), current.passages(),
                current.witnesses(), current.stopReason(), current.duties(), current.externalHandoffs());
        var reports = forward(original, historical);
        String heading = "Business process in the original requirement";
        assertThat(reports.html()).contains(original).doesNotContain(heading, "id=\"process-step-", ".source-process");
        assertThat(reports.word()).anyMatch(paragraph -> paragraph.contains(original))
                .doesNotContain(heading, "1. Handoff · " + original);
    }

    private record ForwardedReports(String html, List<String> word) {
        String htmlStep(int offset) {
            String anchor = "<li id=\"process-step-" + offset + "\">";
            assertThat(html).containsOnlyOnce(anchor);
            int start = html.indexOf(anchor);
            return html.substring(start, html.indexOf("</li>", start));
        }
    }

    private ForwardedReports forward(String original, RequirementEvidenceRegister register) throws Exception {
        var fixture = baseReport();
        var report = new DecisionRationaleReport(fixture.title(), "en", original, fixture.status(),
                fixture.metadata(), fixture.executiveSummary(), fixture.chapters(), fixture.leadingLeaves(),
                fixture.warnings(), fixture.productCoverageGaps(), fixture.discrepancies(), fixture.viewContext())
                .withRequirementEvidence(register);
        var diagrams = new DecisionChapterDiagramRenderer();
        var html = new DecisionRationaleHtmlRenderer(diagrams).render(report);
        try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)))) {
            return new ForwardedReports(html, document.getParagraphs().stream().map(XWPFParagraph::getText).toList());
        }
    }

    private DecisionRationaleReport assessedReport() {
        var supported = new RequirementNodeAssessment(QUOTE, List.of(SubjectKind.INFORMATION),
                List.of(RequirementKind.FUNCTIONAL), ContributionType.SUPPORTS, EvidenceStatus.SUPPORTED,
                EvidenceBasis.EXPLICIT, Necessity.OPTIONAL, Scope.EXISTING_ENVIRONMENT,
                "If archive copies are required", "Archive copies support recovery.", "");
        var unresolved = new RequirementNodeAssessment("Review recovery targets.", List.of(SubjectKind.PROCESS),
                List.of(RequirementKind.QUALITY), ContributionType.DIRECT_SUBJECT, EvidenceStatus.UNRESOLVED,
                EvidenceBasis.UNSPECIFIED, Necessity.UNDETERMINED, Scope.UNSPECIFIED, "",
                "The target is unspecified.", QUESTION);
        var analysis = new com.taxonomy.dto.AnalysisResult();
        analysis.setNodeAssessments(Map.of("BP", List.of(supported, unresolved)));
        analysis.freezeRequirementEvidence(SOURCE);
        return baseReport().withNodeAssessments(analysis.getNodeAssessments()).withRequirementEvidence(analysis.getRequirementEvidence());
    }

    @Test void organizationPreferenceHasItsOwnEvidenceRowAndAppearsInRecipientDocuments() throws Exception {
        var baseline = assessedReport().requirementEvidence();
        var use = new OrganizationFragmentUse("unit-a", "Office A", "district", "District",
                "review-portal", "Review portal", "UserApplication", "repo-a", "9".repeat(64));
        var role = new ArchitectureFragmentMatch.Role("report", true, ArchitectureFragmentMatch.Finding.PRESENT,
                new SourceSpan(0, QUOTE.length(), QUOTE));
        var binding = new ArchitectureFragmentMatch.Binding("IP-1158", "62e3f5d6-0d57-4aa8-87fb-148b5b906b01", "report");
        var fragment = new ArchitectureFragmentMatch("PROCUREMENT_AWARD", ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.SUGGESTED, List.of(role), List.of(binding), List.of(),
                List.of(), List.of(), List.of(), use);
        var evidence = new RequirementEvidenceRegister(8, baseline.sourceSha256(), baseline.passages(), baseline.witnesses(),
                baseline.stopReason(), baseline.duties(), baseline.externalHandoffs(), List.of(fragment));
        var report = baseReport().withRequirementEvidence(evidence);
        var diagrams = new DecisionChapterDiagramRenderer();
        assertThat(new DecisionRationaleHtmlRenderer(diagrams).render(report)).contains("Review portal", "review-portal", use.modelSha256());
        try (var doc = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)));
             var reader = new XWPFWordExtractor(doc)) {
            assertThat(reader.getText()).contains("Office A", "District", "review-portal", use.modelSha256());
        }
        var context = ReportRenderContext.ofPayload(report);
        assertThat(new String(new DecisionEvidenceTable(false).render(context).bytes(), java.nio.charset.StandardCharsets.UTF_8))
                .contains("preferred_local_implementation", "review-portal", "rule_org_id", "unit-a", "district", use.modelSha256());
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                new ByteArrayInputStream(new DecisionEvidenceTable(true).render(context).bytes()))) {
            assertThat(workbook.getSheetAt(0)).anyMatch(row -> "preferred_local_implementation".equals(row.getCell(0).getStringCellValue()));
        }
    }

    @Test void publishedSuggestionKeepsItsGraphWithoutBecomingAClaimOrSurvivingAPartialSelection() throws Exception {
        var baseline = assessedReport().requirementEvidence();
        var block = new OrganizationBlockMatch("archive", "2.1", "Archive <copy>", "5".repeat(64),
                "internal-repository", "4".repeat(64), "unit-a", "district", "PREFER", new SourceSpan(0, QUOTE.length(), QUOTE),
                List.of(new OrganizationBlockMatch.Element("UA-1", "UserApplication", "Records portal", false),
                        new OrganizationBlockMatch.Element("CR-2", "CoreService", "Archive store", true)),
                List.of(new OrganizationBlockMatch.Relation("UA-1", "USES", "CR-2")));
        var evidence = new RequirementEvidenceRegister(RequirementEvidenceRegister.CURRENT_VERSION,
                baseline.sourceSha256(), baseline.passages(), baseline.witnesses(), baseline.stopReason(),
                baseline.duties(), baseline.externalHandoffs(), List.of(), null, List.of(block));
        var report = baseReport().withRequirementEvidence(evidence);
        var diagrams = new DecisionChapterDiagramRenderer();
        var html = new DecisionRationaleHtmlRenderer(diagrams).render(report);
        assertThat(html).contains("Published block for review", "Archive &lt;copy&gt;", "Preferred for unit-a",
                "Proposed relationships", "UA-1", "USES", "CR-2", "Interface").doesNotContain("internal-repository");
        try (var doc = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)));
             var reader = new XWPFWordExtractor(doc)) {
            assertThat(reader.getText()).contains("Archive <copy>", "Preferred for unit-a", "UA-1", "USES", "CR-2");
        }
        var context = ReportRenderContext.ofPayload(report);
        assertThat(new String(new DecisionEvidenceTable(false).render(context).bytes(), java.nio.charset.StandardCharsets.UTF_8))
                .contains("organization_block_element", "organization_block_relationship", "district", "PREFER", "SUGGESTED");
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                new ByteArrayInputStream(new DecisionEvidenceTable(true).render(context).bytes()))) {
            assertThat(workbook.getSheetAt(0)).anyMatch(row -> "organization_block_relationship".equals(row.getCell(0).getStringCellValue()));
        }
        var partial = report.withRequirementEvidence(evidence.select(java.util.Set.of("UA-1")));
        assertThat(new DecisionRationaleHtmlRenderer(diagrams).render(partial))
                .doesNotContain("Published block for review", "Records portal", "district", "Archive store");
        assertThat(new String(new DecisionEvidenceTable(false).render(ReportRenderContext.ofPayload(partial)).bytes(),
                java.nio.charset.StandardCharsets.UTF_8)).doesNotContain("organization_block", "block_policy", "district");
    }

    private DecisionRationaleReport baseReport() {
        var fixture = DecisionRationaleTemplateRendererTest.report();
        return new DecisionRationaleReport(fixture.title(), fixture.languageTag(), SOURCE, fixture.status(),
                fixture.metadata(), fixture.executiveSummary(), fixture.chapters(), fixture.leadingLeaves(),
                fixture.warnings(), fixture.productCoverageGaps(), fixture.discrepancies(), fixture.viewContext());
    }
}
