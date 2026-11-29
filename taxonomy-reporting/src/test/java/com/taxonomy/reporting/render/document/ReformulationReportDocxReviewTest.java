package com.taxonomy.reporting.render.document;

import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.export.reformulation.FrozenReformulationArchitecture;
import com.taxonomy.export.reformulation.ReformulationReportRenderer;
import com.taxonomy.reformulation.DecisionAnswer;
import com.taxonomy.reformulation.DecisionQuestion;
import com.taxonomy.reformulation.ValidationReport;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import java.math.BigInteger;
import java.time.Instant;

import java.io.ByteArrayInputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ReformulationReportDocxReviewTest {
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"docx", "html", "markdown"})
    void currentHumanAnswerIsReadableUnderTheQuestionBeforeItsTechnicalEvidence(String format) throws Exception {
        var time = Instant.parse("2026-01-01T09:00:00Z");
        var state = DecisionQuestion.State.ANSWERED;
        var question = new DecisionQuestion("q-frozen", new DecisionQuestion.Key("data", "time", "global"),
                "Wann wird aktualisiert?", List.of(), List.of(), new DecisionQuestion.AnswerSchema(
                DecisionQuestion.AnswerSchema.Kind.TEXT, List.of(), null, null, null), List.of(), List.of(), "", state);
        var first = new DecisionAnswer("a1", question.id(), "p", 1, List.of("Ursprünglicher Termin"),
                state, "Fachstelle", time, "Erste Auskunft");
        var correction = new DecisionAnswer("a2", question.id(), "p", 2, List.of("Bei bestätigter Meldung"),
                state, "Fachstelle", time.plusSeconds(60), "Fachlich korrigiert", null, "ANSWER", List.of("a1"));
        var report = new ReformulationReportRenderer.Input("de", true, Map.of(), "Original", "Neue Fassung",
                List.of(), List.of(), List.of(question), List.of(first, correction), new ValidationReport(List.of()), "{}");
        String rendered = switch (format) {
            case "html" -> ReformulationReportRenderer.html(report);
            case "markdown" -> ReformulationReportRenderer.markdown(report);
            default -> text(report, emptyGraph(List.of()));
        };
        assertThat(rendered).containsSubsequence("Wann wird aktualisiert?", "Status: beantwortet",
                "Antwort von Fachstelle: Bei bestätigter Meldung", "Fragenkennung: q-frozen", "Ursprünglicher Termin");
    }

    @Test void capturedDiscoveryUsesTaxonomyLabelsAndPositionsRatherThanObjectSyntax() throws Exception {
        var key = new DecisionQuestion.Key("storage", "duration", "BP");
        var schema = new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.TEXT, List.of(), null, null, null);
        String context = """
                {"current":{"id":"BP-1000","parentIds":["BP"],"score":0.125,
                "description":"{\\"nameEn\\":\\"Business processes\\",\\"description\\":\\"Saved description\\"}"},
                "terminalContributions":[],"directParentContributions":[]}
                """;
        var discovery = new DecisionQuestion.Discovery("saved location", context, "saved rationale",
                List.of(new com.taxonomy.reformulation.Statement.SourceSpan(1, 5, "ABCD")), List.of(), List.of());
        var origin = new DecisionQuestion.Origin("prior", key, "Prior wording", List.of(discovery),
                List.of(), schema, List.of(), List.of(), "", DecisionQuestion.State.OPEN);
        var question = new DecisionQuestion("current", key, "Saved question", List.of(discovery), List.of(), schema,
                List.of(), List.of(), "", DecisionQuestion.State.OPEN, List.of(), List.of(origin), List.of());
        assertThat(text(input(List.of(question)), emptyGraph(List.of())))
                .contains("BP-1000", "Business processes", "Saved description", "0.125%", "1–5", "ABCD")
                .doesNotContain("SourceSpan[", "directParentContributions", "nameEn");
    }

    private final ReformulationReportDocxRenderer renderer = new ReformulationReportDocxRenderer();

    private FrozenReformulationArchitecture emptyGraph(List<String> gaps) {
        return new FrozenReformulationArchitecture(new DiagramModel("Frozen", List.of(), List.of(),
                new DiagramLayout("LR", true)), Map.of("Snapshot", "saved"), gaps, List.of(), true, List.of(), List.of());
    }

    private ReformulationReportRenderer.Input input(List<DecisionQuestion> questions) {
        return new ReformulationReportRenderer.Input("en", false, Map.of(), "Original", "Proposal",
                List.of(), List.of(), questions, List.of(), new ValidationReport(List.of()), "{}");
    }

    private String text(ReformulationReportRenderer.Input report, FrozenReformulationArchitecture graph) throws Exception {
        try (var doc = new XWPFDocument(new ByteArrayInputStream(renderer.render(report, graph)))) {
            return new XWPFWordExtractor(doc).getText();
        }
    }

    @Test void originDiscoveriesUseReadableFieldsInsteadOfRecordDump() throws Exception {
        var discovery = new DecisionQuestion.Discovery("saved location", "saved context", "saved rationale",
                List.of(), List.of(), List.of());
        var schema = new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.TEXT,
                List.of(), null, null, null);
        var origin = new DecisionQuestion.Origin("prior", new DecisionQuestion.Key("subject", "choice", "scope"),
                "Prior wording", List.of(discovery), List.of(), schema, List.of(), List.of(), "prior consequence",
                DecisionQuestion.State.OPEN);
        var question = new DecisionQuestion("current", origin.key(), "Current wording", List.of(), List.of(), schema,
                List.of(), List.of(), "consequence", DecisionQuestion.State.OPEN, List.of(), List.of(origin), List.of());
        String actual = text(input(List.of(question)), emptyGraph(List.of()));
        assertThat(actual).contains("Origin question: prior", "saved location", "saved context", "saved rationale")
                .doesNotContain("Discovery[", "sourceSpans=", "nodeIds=");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"docx", "html", "markdown"})
    void readableDiscoveryPreservesFrozenMetadataAndStatementContributions(String format) throws Exception {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var catalogue = Map.of("nameEn", "Saved name", "source", "AJP-2, 2.4, 2.",
                "uuid", "saved-uuid", "state", "approved", "analysisRole", "CATEGORY",
                "classificationReviewRequired", false, "classificationConfidence", 0,
                "unrecognizedField", Map.of("detail", "Saved extension"));
        var current = Map.of("id", "subject", "description", json.writeValueAsString(catalogue),
                "score", 0, "directContributions", List.of(Map.of("wording", "Retained statement",
                        "sourceSpans", List.of(Map.of("start", 0, "end", 3, "exactText", "ABC")))));
        String saved = json.writeValueAsString(Map.of("current", current, "terminalContributions", List.of(),
                "additionalContext", "Retained context detail"));
        assertThat(readableDiscovery(format, "en", saved)).contains("Saved name", "Source: AJP-2, 2.4, 2.",
                "UUID: saved-uuid", "State: approved", "Analysis role: CATEGORY", "Classification review required: false",
                "Classification confidence: 0", "unrecognizedField", "detail", "Saved extension", "Retained statement",
                "ABC", "Retained context detail", "0%").doesNotContain("directContributions", "classificationReviewRequired");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"docx", "html", "markdown"})
    void missingDiscoveryContextStillExportsTheRecordedLocationAndRationale(String format) throws Exception {
        assertThat(readableDiscovery(format, "en", null))
                .contains("Saved location", "Saved rationale", "Not recorded").doesNotContain("Context: null");
        assertThat(readableDiscovery(format, "en", "Legacy context  with original spacing"))
                .contains("Legacy context  with original spacing");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"docx", "html", "markdown"})
    void emptyStructuredDiscoveryUsesTheGermanAbsentValue(String format) throws Exception {
        assertThat(readableDiscovery(format, "de", "{\"current\":null,\"terminalContributions\":[]}"))
                .contains("Nicht erfasst", "Saved rationale");
    }

    private String readableDiscovery(String format, String language, String context) throws Exception {
        var discovery = new DecisionQuestion.Discovery("Saved location", context, "Saved rationale", List.of(), List.of(), List.of());
        var question = new DecisionQuestion("question", new DecisionQuestion.Key("subject", "choice", "scope"),
                "Saved question", List.of(discovery), List.of(), new DecisionQuestion.AnswerSchema(
                DecisionQuestion.AnswerSchema.Kind.TEXT, List.of(), null, null, null),
                List.of(), List.of(), "", DecisionQuestion.State.OPEN, List.of(), List.of(), List.of());
        var report = new ReformulationReportRenderer.Input(language, false, Map.of(), "Original", "Proposal",
                List.of(), List.of(), List.of(question), List.of(), new ValidationReport(List.of()), "{}");
        // The archival appendix is empty, so only the reading content can satisfy the assertions.
        return switch (format) {
            case "html" -> ReformulationReportRenderer.html(report);
            case "markdown" -> ReformulationReportRenderer.markdown(report);
            default -> text(report, emptyGraph(List.of()));
        };
    }

    @Test void repeatedDiscoveryContextsArePreservedOnceWithLinksAcrossQuestionsAndOrigins() throws Exception {
        String context = "Complete saved context\nwith its original whitespace and evidence.";
        String distinctContext = context + " Additional evidence.";
        var discovery = new DecisionQuestion.Discovery("first location", context, "first rationale",
                List.of(), List.of("saved-node"), List.of());
        var originDiscovery = new DecisionQuestion.Discovery("origin location", context, "origin rationale",
                List.of(), List.of(), List.of("saved-edge"));
        var distinctDiscovery = new DecisionQuestion.Discovery("other location", distinctContext, "other rationale",
                List.of(), List.of(), List.of());
        var schema = new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.TEXT,
                List.of(), null, null, null);
        var key = new DecisionQuestion.Key("subject", "choice", "scope");
        var origin = new DecisionQuestion.Origin("prior", key, "Prior wording", List.of(originDiscovery),
                List.of(), schema, List.of(), List.of(), "", DecisionQuestion.State.OPEN);
        var first = new DecisionQuestion("first", key, "First question", List.of(discovery), List.of(), schema,
                List.of(), List.of(), "", DecisionQuestion.State.OPEN, List.of(), List.of(origin), List.of());
        var second = new DecisionQuestion("second", key, "Second question", List.of(discovery, distinctDiscovery),
                List.of(), schema, List.of(), List.of(), "", DecisionQuestion.State.OPEN,
                List.of(), List.of(), List.of());
        for (String language : List.of("en", "de")) {
            for (boolean adoption : List.of(false, true)) {
                var report = new ReformulationReportRenderer.Input(language, adoption, Map.of(), "Original", "Proposal",
                        List.of(), List.of(), List.of(first, second), List.of(), new ValidationReport(List.of()), "{}");
                try (var doc = new XWPFDocument(new ByteArrayInputStream(renderer.render(report, emptyGraph(List.of()))))) {
                    String label = language.equals("de") ? "Kontext " : "Context ";
                    assertThat(doc.getParagraphs().stream().map(p -> p.getText()).toList())
                            .containsOnlyOnce(label + "1: " + context, label + "2: " + distinctContext);
                    assertThat(doc.getParagraphs().stream().flatMap(p -> p.getCTP().getHyperlinkList().stream())
                            .filter(link -> "rf_context_1".equals(link.getAnchor())).count()).isEqualTo(2);
                    assertThat(doc.getParagraphs().stream().flatMap(p -> p.getCTP().getBookmarkStartList().stream())
                            .filter(mark -> "rf_context_1".equals(mark.getName())).count()).isEqualTo(1);
                    assertThat(new XWPFWordExtractor(doc).getText()).contains("first location", "first rationale",
                            "origin location", "origin rationale", "other location", "other rationale",
                            "saved-node", "saved-edge", language.equals("de") ? "Siehe Kontext 1" : "See context 1");
                }
            }
        }
    }

    @Test void mergedOriginRetainsReviewStateAnswerSchemaAndDependenciesInBothLanguages() throws Exception {
        var schema = new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.SINGLE_CHOICE,
                List.of("manual", "automatic"), "days", 1d, 7d,
                Map.of("manual", DecisionQuestion.AnswerSchema.OptionMeaning.VALUE,
                        "automatic", DecisionQuestion.AnswerSchema.OptionMeaning.OTHER),
                List.of(List.of("manual", "automatic")),
                List.of(new DecisionQuestion.AnswerSchema.AnswerCondition("prior-gate", List.of("yes"))));
        var origin = new DecisionQuestion.Origin("prior-conflict",
                new DecisionQuestion.Key("processing", "channel", "BP-1"), "Which channel?", List.of(),
                List.of("saved-statement"), schema, List.of("prior-gate"), List.of("follow-up"),
                "Requires architectural choice", DecisionQuestion.State.CONFLICT);
        var question = new DecisionQuestion("merged", origin.key(), "Current wording", List.of(), List.of(),
                schema, List.of(), List.of(), "", DecisionQuestion.State.OPEN,
                List.of(), List.of(origin), List.of());
        for (var language : List.of("en", "de")) {
            var report = new ReformulationReportRenderer.Input(language, false, Map.of(), "Original", "Proposal",
                    List.of(), List.of(), List.of(question), List.of(), new ValidationReport(List.of()), "{}");
            String actual = text(report, emptyGraph(List.of()));
            assertThat(actual).contains("prior-conflict", language.equals("de") ? "widersprüchliche Antworten" : "conflicting answers", "SINGLE_CHOICE", "manual", "automatic",
                    "saved-statement", "prior-gate", "follow-up", "Requires architectural choice", "BP-1",
                    "VALUE", "yes")
                    .contains(language.equals("de")
                            ? "Optionsbedeutungen: [automatic=OTHER, manual=VALUE]"
                            : "Option meanings: [automatic=OTHER, manual=VALUE]")
                    .contains(language.equals("de") ? "Ursprungsstatus:" : "Origin state:",
                            language.equals("de") ? "Vorausgesetzte Fragen:" : "Prerequisite questions:")
                    .doesNotContain("Origin[", "AnswerSchema[");
        }
    }

    @Test void currentQuestionsWithoutOriginsRetainCompleteAnswerContractInBothLanguages() throws Exception {
        var numeric = new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.NUMBER,
                List.of(), "ms", 10d, 100d);
        var meanings = new LinkedHashMap<String, DecisionQuestion.AnswerSchema.OptionMeaning>();
        meanings.put("manual", DecisionQuestion.AnswerSchema.OptionMeaning.VALUE);
        meanings.put("automatic", DecisionQuestion.AnswerSchema.OptionMeaning.OTHER);
        var conditional = new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.SINGLE_CHOICE,
                List.of("manual", "automatic"), null, null, null, meanings,
                List.of(List.of("manual", "automatic")),
                List.of(new DecisionQuestion.AnswerSchema.AnswerCondition("enabled", List.of("yes"))));
        var key = new DecisionQuestion.Key("processing", "timing", "BP-1");
        var timeout = new DecisionQuestion("timeout", key, "What timeout?", List.of(), List.of(), numeric,
                List.of(), List.of(), "", DecisionQuestion.State.OPEN, List.of(), List.of(), List.of());
        var channel = new DecisionQuestion("channel", key, "Which channel?", List.of(), List.of(), conditional,
                List.of("enabled"), List.of("follow-up"), "", DecisionQuestion.State.OPEN,
                List.of(), List.of(), List.of());
        for (var language : List.of("en", "de")) {
            var report = new ReformulationReportRenderer.Input(language, false, Map.of(), "Original", "Proposal",
                    List.of(), List.of(), List.of(timeout, channel), List.of(), new ValidationReport(List.of()), "{}");
            String actual = text(report, emptyGraph(List.of()));
            assertThat(actual).contains("Minimum: 10.0", "Maximum: 100.0")
                    .contains(language.equals("de") ? "Antworttyp: NUMBER" : "Answer type: NUMBER",
                            language.equals("de") ? "Einheit: ms" : "Unit: ms",
                            language.equals("de") ? "Optionen: [manual, automatic]" : "Options: [manual, automatic]",
                            language.equals("de") ? "Optionsbedeutungen: [automatic=OTHER, manual=VALUE]"
                                    : "Option meanings: [automatic=OTHER, manual=VALUE]",
                            language.equals("de") ? "Unvereinbare Optionen: [[manual, automatic]]"
                                    : "Incompatible options: [[manual, automatic]]",
                            language.equals("de") ? "Anwendbarkeit: [enabled → [yes]]" : "Applicability: [enabled → [yes]]",
                            language.equals("de") ? "Vorausgesetzte Fragen: [enabled]" : "Prerequisite questions: [enabled]",
                            language.equals("de") ? "Abhängige Fragen: [follow-up]" : "Dependent questions: [follow-up]")
                    .doesNotContain("Origin question:", "Ursprungsfrage:", "AnswerSchema[");
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"docx", "html", "markdown"})
    void presentsHumanEditsAndPendingSourceReviewInGerman(String format) throws Exception {
        var statement = new com.taxonomy.reformulation.Statement("human-123", "Fachliche Entscheidung", List.of(),
                com.taxonomy.reformulation.Statement.Provenance.HUMAN_DECISION, List.of(), List.of(), null,
                com.taxonomy.reformulation.Statement.EditingOrigin.HUMAN, "UNREVIEWED");
        var validation = new ValidationReport(List.of(new ValidationReport.Finding(ValidationReport.Kind.UNMAPPED_SOURCE,
                "NOT_SYNTHESIZED", "Source coverage has not been evaluated", List.of(), List.of())));
        var report = new ReformulationReportRenderer.Input("de", false, Map.of("Saved by", "Alice"), "Original", "Vorschlag",
                List.of(), List.of(statement), List.of(), List.of(), validation, "{}");
        var result = switch (format) {
            case "html" -> ReformulationReportRenderer.html(report);
            case "markdown" -> ReformulationReportRenderer.markdown(report);
            default -> text(report, emptyGraph(List.of("Copilot reports were skipped because the retained analysis is partial or unavailable.")));
        };
        assertThat(result).contains("Aussage 1 – Menschliche Entscheidung", "Aussagen-ID: human-123", "noch nicht geprüft",
                "Gespeichert von: Alice", "welche Aussagen der Originalanforderung")
                .doesNotContain("UNMAPPED_SOURCE / NOT_SYNTHESIZED", "human-123 — HUMAN_DECISION", "UNREVIEWED", "Architektur []", "Source coverage has not been evaluated");
        assertThat(result.indexOf("Prüfstatus: noch nicht geprüft")).isLessThan(result.indexOf("Gespeichert von: Alice"));
        if (format.equals("docx")) assertThat(result).contains("Deshalb wurden keine Copilot-Berichte erstellt.");
    }

    @Test void displaysKnownRelationshipWarningsInPlainLanguageAndRetainsUnknownText() throws Exception {
        String partial = "RELATION_SEARCH_PARTIAL: 0/4096 evaluation attempts; 0 unfinished search batches.";
        String root = "ROOT_SOURCE_UNRESOLVED IP: identify a concrete required contribution below this catalogue container.";
        String custom = "ROOT_SOURCE_UNRESOLVED customer-defined text: keep verbatim.";
        var architecture = new FrozenReformulationArchitecture(emptyGraph(List.of()).graph(),
                Map.of("Status", "PARTIAL", "Index stale", "false"), List.of(), List.of(partial, root, custom),
                false, List.of(), List.of());
        var german = new ReformulationReportRenderer.Input("de", false, Map.of("Proposal", "saved-id"), "Quelle", "Entwurf",
                List.of(), List.of(), List.of(), List.of(), new ValidationReport(List.of()), "{}");
        String body = text(german, architecture);
        assertThat(body).contains("Beziehungssuche unvollständig: 0/4096", "Offener Beitrag im Taxonomiebereich IP:",
                custom, "Status: Analyse unvollständig", "Index veraltet: nein")
                .doesNotContain("RELATION_SEARCH_PARTIAL:", "ROOT_SOURCE_UNRESOLVED IP:");
        assertThat(body.indexOf("Beziehungssuche unvollständig:")).isLessThan(body.indexOf("Angebot: saved-id"));
    }

    @Test void emptyGraphStillDisplaysSavedGapInventory() throws Exception {
        assertThat(text(input(List.of()), emptyGraph(List.of("Saved unresolved gap"))))
                .contains("No architecture graph recorded", "Saved unresolved gap");
    }

    @Test void standaloneWordUsesSafePageMarginsAndConsistentDefaultFont() throws Exception {
        try (var doc = new XWPFDocument(new ByteArrayInputStream(renderer.render(input(List.of()), emptyGraph(List.of()))))) {
            var section = doc.getDocument().getBody().getSectPr();
            assertThat(section).isNotNull();
            assertThat(section.getPgSz().getW()).isEqualTo(BigInteger.valueOf(11906));
            assertThat((BigInteger) section.getPgMar().getTop()).isGreaterThanOrEqualTo(BigInteger.valueOf(1000));
            assertThat((BigInteger) section.getPgMar().getBottom()).isGreaterThanOrEqualTo(BigInteger.valueOf(1000));
            assertThat(doc.getStyles().getDefaultRunStyle().getRPr().getRFontsArray(0).getAscii()).isEqualTo("Aptos");
        }
    }

    @Test void narrativeBodyUsesCompactSpacingWithoutShrinkingTextOrHeadings() throws Exception {
        for (var language : List.of("en", "de")) {
            var report = new ReformulationReportRenderer.Input(language, false, Map.of(), "Original", "Proposal",
                    List.of(), List.of(), List.of(), List.of(), new ValidationReport(List.of()), "{}");
            try (var doc = new XWPFDocument(new ByteArrayInputStream(renderer.render(report, emptyGraph(List.of()))))) {
                var body = doc.getParagraphs().stream()
                        .filter(p -> p.getText().equals("Original") || p.getText().equals("Proposal")).toList();
                assertThat(body).hasSize(2);
                for (var paragraph : body) {
                    assertThat(paragraph.getSpacingAfter()).as("Readable two-to-three-point body gap")
                            .isBetween(40, 60);
                    assertThat(paragraph.getRuns().getFirst().getFontSizeAsDouble()).isEqualTo(10d);
                }
                assertThat(doc.getParagraphs().stream().filter(p -> "Heading1".equals(p.getStyle())))
                        .allSatisfy(p -> {
                            assertThat(p.getSpacingBefore()).isEqualTo(180);
                            assertThat(p.getSpacingAfter()).isEqualTo(100);
                        });
            }
        }
    }

    @Test void adoptionNoticeIdentifiesTheVersionForReassessmentInWordAndHtml() throws Exception {
        var rejected = new com.taxonomy.reformulation.Statement("model-1", "Option", List.of(),
                com.taxonomy.reformulation.Statement.Provenance.MODEL_ADDITION, List.of(), List.of(), null,
                com.taxonomy.reformulation.Statement.EditingOrigin.HUMAN, "REJECTED");
        for (String language : List.of("de", "en")) {
            boolean de = language.equals("de");
            String notice = de ? "Bei der Übernahme war eine neue Analyse für Anforderungsversion 3 erforderlich."
                    : "At adoption, requirement version 3 required a new analysis.";
            for (boolean adopted : List.of(false, true)) {
                for (Integer version : java.util.Arrays.asList(null, 3)) {
                    var input = new ReformulationReportRenderer.Input(language, adopted, false,
                            Map.of("Target version ID", "203"), "Original", "Revised", List.of(), List.of(rejected),
                            List.of(), List.of(), new ValidationReport(List.of()), "{\"reviewState\":\"REJECTED\"}", version);
                    String html = ReformulationReportRenderer.html(input);
                    String body = html.substring(0, html.indexOf("<details>"));
                    assertThat(html.substring(html.indexOf("<details>"))).contains("REJECTED");
                    try (var doc = new XWPFDocument(new ByteArrayInputStream(renderer.render(input, emptyGraph(List.of()))))) {
                        var paragraphs = doc.getParagraphs();
                        assertThat(body).contains(de ? "Prüfstatus: abgelehnt" : "Review: rejected").doesNotContain("REJECTED");
                        assertThat(paragraphs).anyMatch(p -> p.getText().contains(de ? "Prüfstatus: abgelehnt" : "Review: rejected"));
                        if (adopted && version != null) {
                            assertThat(body).contains("<strong>" + notice + "</strong>");
                            assertThat(body.indexOf(notice)).isBetween(body.indexOf("</h1>"), body.indexOf("<h2>"));
                            assertThat(paragraphs.get(2).getText()).isEqualTo(notice);
                            assertThat(paragraphs.get(2).getRuns()).allMatch(run -> run.isBold());
                        } else {
                            assertThat(body).doesNotContain(notice);
                            assertThat(paragraphs).noneMatch(p -> p.getText().contains(notice));
                        }
                    }
                }
            }
        }
    }

    @Test void germanVisibleMetadataAndEmptyValidationAreLocalized() throws Exception {
        var german = new ReformulationReportRenderer.Input("de", true,
                Map.of("Adopted at", "2026-01-01", "Source version", "3"), "Original", "Vorschlag",
                List.of(), List.of(), List.of(), List.of(), new ValidationReport(List.of()), "{}");
        var architecture = new FrozenReformulationArchitecture(new DiagramModel("Frozen", List.of(), List.of(),
                new DiagramLayout("LR", true)), Map.of("Includes provisional relations", "false"),
                List.of(), List.of(), true, List.of(), List.of());
        assertThat(text(german, architecture)).contains("Übernommen am: 2026-01-01", "Quellversion: 3",
                "Vorläufige Beziehungen enthalten: nein", "Keine Prüfbefunde gespeichert")
                .doesNotContain("Adopted at:", "Source version:", "Includes provisional relations:");
    }
}
