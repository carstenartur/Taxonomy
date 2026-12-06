package com.taxonomy.reporting.render.decision;

import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Handoff;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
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
    void partialDesignMakesTheUnverifiedEffectVisibleInForwardedReports() throws Exception {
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
        assertThat(html).contains("Next duty to review", "Open 1", "&lt;stock&gt;", "The inventory may be incomplete.");
        try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)));
                var extractor = new XWPFWordExtractor(document)) {
            assertThat(extractor.getText()).contains("Next duty to review", "Open 1", source);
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
                        assertThat(text).contains(failure, de ? "Als Nächstes prüfen" : "Next duty to review");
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
    void otherwiseLinkReturnsToTheQuotedConditionInTheRenderedPage() {
        String original = "The clerk sends the file to the archivist. "
                + "If the notice mentions <draft>, the archivist sends the file to the reviewer. "
                + "Otherwise the archivist returns the file to the clerk.";
        var register = com.taxonomy.dto.RequirementEvidenceRegister.freeze(original, Map.of(), null, "");
        var html = new StringBuilder();
        com.taxonomy.reporting.render.document.RequirementEvidenceSection.overviewHtml(html, register, false, false);
        int condition = original.indexOf("If the notice");
        assertThat(html.toString()).contains("id=\"process-step-" + condition + "\"",
                "href=\"#process-step-" + condition + "\">Otherwise for step 2</a>",
                "<strong>If the notice mentions &lt;draft&gt;</strong>",
                "<dt>To</dt><dd>the reviewer</dd>", "<dt>To</dt><dd>the clerk</dd>")
                .doesNotContain("<draft>");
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

    private DecisionRationaleReport baseReport() {
        var fixture = DecisionRationaleTemplateRendererTest.report();
        return new DecisionRationaleReport(fixture.title(), fixture.languageTag(), SOURCE, fixture.status(),
                fixture.metadata(), fixture.executiveSummary(), fixture.chapters(), fixture.leadingLeaves(),
                fixture.warnings(), fixture.productCoverageGaps(), fixture.discrepancies(), fixture.viewContext());
    }
}
