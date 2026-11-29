package com.taxonomy.reporting.render.document;

import com.taxonomy.reporting.api.document.ArchitectureReportDocument;

import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.export.reformulation.*;
import com.taxonomy.reformulation.DecisionQuestion;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.util.*;

/** POI adapter for the export-owned immutable reformulation and graph contracts. */
@Component
public final class ReformulationReportDocxRenderer implements ReformulationDocxPort {
    @Override public byte[] render(ReformulationReportRenderer.Input report, FrozenReformulationArchitecture architecture) {
        try (var document = new XWPFDocument(); var output = new ByteArrayOutputStream()) {
            standalonePage(document);
            // Numerous short provenance records need a compact body rhythm, not smaller type.
            var w = new WordDocumentWriter(document, new DecisionReportLabels(report.language()), 40);
            var graphNodes = new HashSet<String>();
            architecture.graph().nodes().forEach(node -> graphNodes.add(node.id()));
            var graphEdges = new HashSet<String>();
            architecture.graph().edges().forEach(edge -> graphEdges.add(edge.id()));
            boolean de = report.language().equals("de");
            String title = ReformulationReportRenderer.title(report);
            document.getProperties().getCoreProperties().setTitle(title);
            w.heading(title, 0, null);
            w.paragraph(report.adoptionReceipt()
                    ? t(de, "Dokumentierte Übernahme zum angegebenen Zeitpunkt. Keine Aussage über die heute aktive Version oder fachliche Freigabe.",
                            "Documented adoption at the stated time. Not a claim about today's active version or expert approval.")
                    : t(de, "Gespeicherter Vorschlag — nicht übernommen. Spätere Entscheidungen gehören nicht zu diesem Stand.",
                            "Saved proposal — not adopted. Later decisions are not part of this record."));
            report.reassessmentNotice().ifPresent(notice ->
                    w.paragraph(notice).getRuns().forEach(run -> run.setBold(true)));
            var contents = new LinkedHashMap<String, String>();
            contents.put("rf_source", t(de, "Original und Vorschlag", "Original and proposal"));
            contents.put("rf_questions", t(de, "Fragen und Antworten", "Questions and answers"));
            contents.put("rf_statements", t(de, "Aussagen und Herkunft", "Statements and provenance"));
            contents.put("rf_validation", t(de, "Prüfung und übernommene Evidenz", "Validation and inherited evidence"));
            contents.put("architecture_figures", t(de, "Gespeicherte Architektur", "Saved architecture"));
            contents.put("architecture_evidence", t(de, "Architekturbeleg", "Architecture provenance"));
            contents.put("rf_record", t(de, "Versionsnachweis", "Revision record"));
            w.contents(contents, 1);
            w.heading(t(de, "Original und Vorschlag", "Original and proposal"), 1, "rf_source");
            w.heading(t(de, "Originalanforderung", "Original requirement"), 2, null);
            w.sourceParagraphs(report.originalText());
            w.heading(t(de, "Vollständiger Vorschlagstext", "Complete proposed text"), 2, null);
            w.sourceParagraphs(report.reviewedText());
            w.heading(t(de, "Fragen und Antworten", "Questions and answers"), 1, "rf_questions");
            if (report.questions().isEmpty()) w.paragraph(t(de, "Keine Fragen gespeichert; dies bedeutet keine Freigabe.",
                    "No questions recorded; this does not imply approval."));
            var active = com.taxonomy.reformulation.DecisionAnswer.active(report.answers());
            var humanAnswers = ReformulationReportLabels.humanAnswers(active, de);
            var discoveryContexts = new LinkedHashMap<String, Integer>();
            for (var question : report.questions()) {
                w.heading(question.wording(), 2, bookmark("question", question.id()));
                w.paragraph("Status: " + ReformulationReportLabels.questionState(question.state(), de));
                humanAnswers.getOrDefault(question.id(), List.of()).forEach(w::paragraph);
                w.paragraph(t(de, "Fragenkennung: ", "Question ID: ") + question.id());
                answerSchema(w, question.answerSchema(), de);
                w.paragraph(t(de, "Auswirkungen: ", "Consequences: ") + Objects.toString(question.consequences(), "")
                        + " · " + t(de, "Aussagen: ", "Statements: ") + question.affectedStatementIds()
                        + " · " + t(de, "Vorausgesetzte Fragen: ", "Prerequisite questions: ") + question.prerequisites()
                        + " · " + t(de, "Abhängige Fragen: ", "Dependent questions: ") + question.dependentQuestionIds());
                question.discoveries().forEach(discovery -> {
                    w.paragraph(t(de, "Entdeckung: ", "Discovery: ")
                            + discovery.location() + " · " + discovery.rationale());
                    discoveryContext(w, discoveryContexts, discovery.context(), de);
                    sourceSpans(w, discovery.sourceSpans(), de);
                    references(w, discovery.nodeIds(), graphNodes, de);
                    references(w, discovery.edgeIds(), graphEdges, de);
                });
                question.origins().forEach(origin -> {
                    w.paragraph(t(de, "Ursprungsfrage: ", "Origin question: ")
                            + origin.id() + " · " + origin.wording());
                    w.paragraph(t(de, "Ursprungsstatus: ", "Origin state: ") + ReformulationReportLabels.questionState(origin.state(), de)
                            + " · " + t(de, "Thema: ", "Subject: ") + origin.key().subject()
                            + " · " + t(de, "Dimension: ", "Dimension: ") + origin.key().dimension()
                            + " · " + t(de, "Geltungsbereich: ", "Scope: ") + origin.key().scope());
                    answerSchema(w, origin.answerSchema(), de);
                    w.paragraph(t(de, "Auswirkungen: ", "Consequences: ")
                            + Objects.toString(origin.consequences(), "")
                            + " · " + t(de, "Aussagen: ", "Statements: ") + origin.affectedStatementIds()
                            + " · " + t(de, "Vorausgesetzte Fragen: ", "Prerequisite questions: ")
                            + origin.prerequisites()
                            + " · " + t(de, "Abhängige Fragen: ", "Dependent questions: ")
                            + origin.dependentQuestionIds());
                    origin.discoveries().forEach(discovery -> {
                        w.paragraph(t(de, "Entdeckt bei: ", "Discovered at: ") + discovery.location()
                                + " · " + t(de, "Begründung: ", "Rationale: ") + discovery.rationale());
                        discoveryContext(w, discoveryContexts, discovery.context(), de);
                        sourceSpans(w, discovery.sourceSpans(), de);
                        references(w, discovery.nodeIds(), graphNodes, de);
                        references(w, discovery.edgeIds(), graphEdges, de);
                    });
                });
                question.sourceResolutions().forEach(resolution -> {
                    w.paragraph(t(de, "Aus Original beantwortet: ", "Resolved from source: ")
                            + resolution.values() + " · " + resolution.rationale());
                    sourceSpans(w, resolution.sourceSpans(), de);
                });
            }
            if (!report.answers().isEmpty())
                w.heading(t(de, "Gespeicherte Antworten und Verlauf", "Saved answers and history"), 2, null);
            for (var answer : report.answers()) w.paragraph(answer.questionId() + " · " + ReformulationReportLabels.questionState(answer.state(), de)
                    + (active.contains(answer) ? t(de, " · wirksam", " · active")
                            : t(de, " · ersetzt", " · superseded")) + " · " + answer.values()
                    + " · " + Objects.toString(answer.otherText(), "") + " · " + answer.author() + " · "
                    + answer.occurredAt() + " · " + answer.rationale() + " · " + answer.disposition()
                    + " · " + t(de, "ersetzt ", "supersedes ") + answer.supersedes());
            w.heading(t(de, "Aussagen und Herkunft", "Statements and provenance"), 1, "rf_statements");
            for (var section : report.sections()) {
                w.heading(section.id() + " — " + section.title(), 2, bookmark("section", section.id()));
                w.paragraph(section.summary() + " · " + section.taxonomyCode() + " · " + section.children());
                w.paragraph(t(de, "Aussagen: ", "Statements: ") + section.statementIds()
                        + " · " + t(de, "Fragen: ", "Questions: ") + section.questionIds());
            }
            int statementNumber = 0;
            for (var statement : report.statements()) {
                w.heading(ReformulationReportLabels.statementTitle(statement, ++statementNumber, de), 2, bookmark("statement", statement.id()));
                w.paragraph(statement.wording());
                ReformulationReportLabels.statementDetails(statement, de).forEach(w::paragraph);
                sourceSpans(w, statement.sourceSpans(), de);
                references(w, statement.architectureLinks(), graphNodes, graphEdges, de);
            }
            w.heading(t(de, "Prüfung und übernommene Evidenz", "Validation and inherited evidence"), 1, "rf_validation");
            if (report.validation().findings().isEmpty()) w.paragraph(t(de,
                    "Keine Prüfbefunde gespeichert; dies bedeutet keine fachliche Freigabe.",
                    "No validation findings recorded; this does not imply expert approval."));
            report.validation().findings().forEach(f -> {
                w.paragraph(ReformulationReportLabels.finding(f, de));
                sourceSpans(w, f.sourceSpans(), de);
            });
            // The raw archive remains in JSON export. Word presents the reviewable evidence above.
            boolean gapsSkipped = architecture.gaps().stream().anyMatch(value ->
                    "Copilot reports were skipped because the analysis scope excludes taxonomy or relation work.".equals(value)
                            || "Copilot reports were skipped because the retained analysis is partial or unavailable.".equals(value));
            if (!gapsSkipped) w.paragraph(architecture.gapAnalysisAvailable()
                    ? t(de, "Lückenanalyse gespeichert", "Gap analysis recorded")
                    : t(de, "Lückenanalyse nicht verfügbar — nicht als lückenfrei zu interpretieren",
                            "Gap analysis unavailable — not evidence of completeness"));
            architecture.warnings().stream().distinct()
                    .map(value -> ReformulationReportLabels.diagnostic(value, de)).forEach(w::paragraph);
            architecture.elementDetails().forEach(w::paragraph);
            architecture.relationDetails().forEach(w::paragraph);
            var graph = architecture.graph();
            if (!graph.nodes().isEmpty() || !graph.edges().isEmpty())
                w.heading(t(de, "Nachweisbare Architekturbezüge", "Navigable architecture references"), 2, null);
            for (var node : graph.nodes()) {
                var p = w.paragraph(node.id() + " — " + node.label());
                w.bookmark(p, referenceBookmark(node.id()));
            }
            for (var edge : graph.edges()) {
                var p = w.paragraph(edge.id() + " · " + edge.sourceId() + " → " + edge.targetId()
                        + " · " + edge.relationType());
                w.bookmark(p, referenceBookmark(edge.id()));
            }
            if (graph.nodes().isEmpty()) {
                w.heading(t(de, "Gespeicherte Architektur", "Saved architecture"), 1, "architecture_figures");
                w.paragraph(t(de, "Kein Architekturgraph im ausgewählten Snapshot gespeichert.",
                        "No architecture graph recorded in the selected snapshot."));
                if (architecture.gapAnalysisAvailable()) {
                    w.heading(gapsSkipped ? t(de, "Lückenbewertung ausgesetzt", "Gap assessment skipped")
                            : t(de, "Gespeicherte Lücken", "Saved gaps"), 2, null);
                    if (architecture.gaps().isEmpty()) w.paragraph(t(de, "Keine Lücken gespeichert.", "No gaps recorded."));
                    else architecture.gaps().stream().map(value -> ReformulationReportLabels.diagnostic(value, de))
                            .forEach(w::paragraph);
                }
                w.heading(t(de, "Architekturbeleg", "Architecture provenance"), 1, "architecture_evidence");
                w.paragraph("SHA-256: " + ArchitectureReportDocument.graphSha256(graph));
            } else {
                var source = architecture.source();
                var evidence = new ArchitectureReportDocument.SnapshotEvidence(
                        source == null ? null : source.projectId(), source == null ? null : source.requirementId(),
                        source == null ? null : source.versionId(), source == null ? null : source.versionNumber(),
                        architecture.identity().get("Snapshot"), architecture.identity().get("Repository"),
                        architecture.identity().get("Workspace"), architecture.identity().get("Analysis based-on branch"),
                        architecture.identity().get("Analysis based-on commit"), source == null ? null : source.provider(),
                        source == null ? null : source.model(), source == null ? null : source.taxonomyFingerprint(),
                        ArchitectureReportDocument.graphSha256(graph));
                var architectureDocument = ArchitectureReportDocuments.from(title, report.language(), report.originalText(),
                        t(de, "Gespeicherte Architektur des Analysestands. Die Versionsangaben stehen am Ende des Berichts.",
                                "Architecture saved with this analysis. Version details are at the end of this report."),
                        t(de, "Historischer Stand; keine fachliche Freigabe.",
                                "Historical record; no expert approval."),
                        architecture.gapAnalysisAvailable() ? architecture.gaps().stream()
                                .map(value -> ReformulationReportLabels.diagnostic(value, de)).toList()
                                : List.of(t(de, "Nicht verfügbar", "Unavailable")), graph,
                        new LayeredDiagramLayoutService().layout(graph), null, evidence);
                new ArchitectureWordSectionRenderer().write(document, architectureDocument);
            }
            w.heading(t(de, "Versionsnachweis", "Revision record"), 1, "rf_record");
            report.metadata().forEach((key, value) -> w.paragraph(ReformulationReportLabels.metadataLine(de, key, value)).setSpacingAfter(0));
            if (!architecture.identity().isEmpty()) {
                w.heading(t(de, "Gespeicherter Analysestand", "Saved analysis record"), 2, null);
                architecture.identity().forEach((key, value) -> w.paragraph(ReformulationReportLabels.metadataLine(de, key, value)).setSpacingAfter(0));
            }
            w.completeContents();
            document.write(output);
            return output.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("Could not render frozen reformulation Word report", exception);
        }
    }
    private static void discoveryContext(WordDocumentWriter w, Map<String, Integer> contexts,
            String context, boolean de) {
        Integer number = contexts.get(context);
        if (number != null) {
            w.link(w.paragraph(t(de, "Kontext: ", "Context: ")), "rf_context_" + number,
                    t(de, "Siehe Kontext ", "See context ") + number);
        } else {
            number = contexts.size() + 1;
            contexts.put(context, number);
            var details = com.taxonomy.export.reformulation.ReformulationDiscoveryPresentation.context(context, de);
            var paragraph = w.paragraph(t(de, "Kontext ", "Context ") + number + ": " + details.getFirst());
            w.bookmark(paragraph, "rf_context_" + number);
            details.stream().skip(1).forEach(w::paragraph);
        }
    }

    private static void sourceSpans(WordDocumentWriter writer, List<com.taxonomy.reformulation.Statement.SourceSpan> spans, boolean de) {
        for (var span : spans) {
            var label = writer.paragraph(t(de, "Originalstelle (UTF-16): ", "Source span (UTF-16): ") + span.start() + "–" + span.end());
            label.setKeepNext(true);
            writer.paragraph(span.exactText());
        }
    }
    private static void answerSchema(WordDocumentWriter w, DecisionQuestion.AnswerSchema schema, boolean de) {
        w.paragraph(t(de, "Antworttyp: ", "Answer type: ") + schema.kind()
                + " · " + t(de, "Optionen: ", "Options: ") + schema.options()
                + " · " + t(de, "Einheit: ", "Unit: ") + Objects.toString(schema.unit(), "—")
                + " · " + t(de, "Minimum: ", "Minimum: ") + Objects.toString(schema.minimum(), "—")
                + " · " + t(de, "Maximum: ", "Maximum: ") + Objects.toString(schema.maximum(), "—"));
        w.paragraph(t(de, "Optionsbedeutungen: ", "Option meanings: ")
                + new TreeMap<>(schema.optionMeanings()).entrySet().stream()
                        .map(entry -> entry.getKey() + "=" + entry.getValue()).toList()
                + " · " + t(de, "Unvereinbare Optionen: ", "Incompatible options: ") + schema.incompatibleOptions()
                + " · " + t(de, "Anwendbarkeit: ", "Applicability: ")
                + schema.applicability().stream().map(condition -> condition.questionId()
                        + " → " + condition.anyOf()).toList());
    }
    private static void standalonePage(XWPFDocument document) {
        var styles = document.createStyles();
        var fonts = org.openxmlformats.schemas.wordprocessingml.x2006.main.CTFonts.Factory.newInstance();
        fonts.setAscii("Aptos"); fonts.setHAnsi("Aptos"); fonts.setCs("Aptos"); fonts.setEastAsia("Aptos");
        styles.setDefaultFonts(fonts);
        styles.getDefaultRunStyle().getRPr().addNewSz().setVal(BigInteger.valueOf(20));
        var section = document.getDocument().getBody().addNewSectPr();
        var size = section.addNewPgSz();
        size.setW(BigInteger.valueOf(11906)); size.setH(BigInteger.valueOf(16838));
        var margin = section.addNewPgMar();
        margin.setLeft(BigInteger.valueOf(1050)); margin.setRight(BigInteger.valueOf(1050));
        margin.setTop(BigInteger.valueOf(1020)); margin.setBottom(BigInteger.valueOf(1160));
        margin.setHeader(BigInteger.valueOf(420)); margin.setFooter(BigInteger.valueOf(560));
    }
    private static String t(boolean de, String german, String english) { return de ? german : english; }
    private static String bookmark(String kind, String id) {
        return "rf_" + kind + "_" + Integer.toUnsignedString(id.hashCode(), 36);
    }
    private static void references(WordDocumentWriter writer, List<String> ids, Set<String> nodes, boolean de) {
        references(writer, ids, nodes, Set.of(), de);
    }
    private static void references(WordDocumentWriter writer, List<String> ids, Set<String> nodes,
            Set<String> edges, boolean de) {
        for (String id : ids) {
            if (nodes.contains(id) || edges.contains(id)) {
                writer.link(writer.paragraph(t(de, "Architekturbezug: ", "Architecture reference: ")),
                        referenceBookmark(id), id);
            } else {
                writer.paragraph(t(de, "Bezug nicht im gespeicherten Graph verfügbar: ",
                        "Reference unavailable in saved graph: ") + id);
            }
        }
    }
    private static String referenceBookmark(String id) {
        StringBuilder out = new StringBuilder("rf_ref_");
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c == '-') out.append('_');
            else if (c == '_') out.append("_u");
            else if (Character.isLetterOrDigit(c) && c < 128) out.append(c);
            else out.append("_x").append(Integer.toHexString(c));
        }
        return out.length() <= 40 ? out.toString()
                : "rf_ref_" + Integer.toUnsignedString(id.hashCode(), 36);
    }
}
