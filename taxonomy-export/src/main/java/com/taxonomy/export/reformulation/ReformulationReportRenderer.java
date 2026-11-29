package com.taxonomy.export.reformulation;

import com.taxonomy.reformulation.DecisionAnswer;
import com.taxonomy.reformulation.DecisionQuestion;
import com.taxonomy.reformulation.Section;
import com.taxonomy.reformulation.Statement;
import com.taxonomy.reformulation.ValidationReport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/** Framework-free rendering of saved data. External strings are literal text, never markup. */
public final class ReformulationReportRenderer {
    private ReformulationReportRenderer() {}

    public record Input(String language, boolean adoptionReceipt, boolean demo, Map<String, String> metadata,
            String originalText, String reviewedText, List<Section> sections, List<Statement> statements,
            List<DecisionQuestion> questions, List<DecisionAnswer> answers, ValidationReport validation,
            String evidenceJson, Integer versionRequiringAnalysis) {
        public Input(String language, boolean adoptionReceipt, boolean demo, Map<String, String> metadata,
                String originalText, String reviewedText, List<Section> sections, List<Statement> statements,
                List<DecisionQuestion> questions, List<DecisionAnswer> answers, ValidationReport validation,
                String evidenceJson) {
            this(language, adoptionReceipt, demo, metadata, originalText, reviewedText, sections, statements,
                    questions, answers, validation, evidenceJson, null);
        }

        public Input(String language, boolean adoptionReceipt, Map<String, String> metadata,
                String originalText, String reviewedText, List<Section> sections, List<Statement> statements,
                List<DecisionQuestion> questions, List<DecisionAnswer> answers, ValidationReport validation,
                String evidenceJson) {
            this(language, adoptionReceipt, false, metadata, originalText, reviewedText, sections, statements,
                    questions, answers, validation, evidenceJson);
        }

        public Optional<String> reassessmentNotice() {
            if (!adoptionReceipt || versionRequiringAnalysis == null) return Optional.empty();
            return Optional.of(language.equals("de")
                    ? "Bei der Übernahme war eine neue Analyse für Anforderungsversion " + versionRequiringAnalysis + " erforderlich."
                    : "At adoption, requirement version " + versionRequiringAnalysis + " required a new analysis.");
        }

        public Input {
            if (!List.of("de", "en").contains(language)) throw new IllegalArgumentException("Report language must be de or en");
            metadata = Collections.unmodifiableMap(new TreeMap<>(metadata));
            Objects.requireNonNull(originalText); Objects.requireNonNull(reviewedText); Objects.requireNonNull(evidenceJson);
            sections = List.copyOf(sections); statements = List.copyOf(statements); questions = List.copyOf(questions);
            answers = List.copyOf(answers); Objects.requireNonNull(validation);
        }
    }
    private record Block(int level, String text, boolean emphasized) {
        Block(int level, String text) { this(level, text, false); }
    }

    public static String markdown(Input input) {
        StringBuilder output = new StringBuilder();
        for (Block block : blocks(input)) {
            if (block.level() > 0) output.append("#".repeat(block.level())).append(' ').append(heading(block.text())).append("\n\n");
            else if (block.emphasized()) output.append("**").append(heading(block.text())).append("**\n\n");
            else output.append(fenced(block.text())).append("\n\n");
        }
        return output.append("## ").append(archiveTitle(input)).append("\n\n")
                .append(fenced(input.evidenceJson())).append("\n\n").toString();
    }

    public static String html(Input input) {
        StringBuilder output = new StringBuilder("<!doctype html>\n<html lang=\"")
                .append(input.language()).append("\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                .append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'\">")
                .append("<title>").append(escape(title(input))).append("</title>")
                .append("<style>body{max-width:72rem;margin:2rem auto;padding:0 1rem;font:1rem/1.55 system-ui,sans-serif}")
                .append("pre{white-space:pre-wrap;overflow-wrap:anywhere;font:inherit}h2,h3{break-after:avoid;overflow-wrap:anywhere}")
                .append("h1{font-size:1.8rem}h2{border-top:1px solid;padding-top:1rem}")
                .append("@media print{body{margin:0}pre{orphans:3;widows:3}}</style></head><body><main>\n");
        for (Block block : blocks(input)) {
            if (block.emphasized()) {
                output.append("<p><strong>").append(escape(block.text())).append("</strong></p>\n");
                continue;
            }
            String tag = block.level() == 0 ? "pre" : "h" + block.level();
            output.append('<').append(tag).append('>').append(escape(block.text()))
                    .append("</").append(tag).append(">\n");
        }
        return output.append("<details><summary>").append(escape(archiveTitle(input))).append("</summary><pre>")
                .append(escape(input.evidenceJson())).append("</pre></details>\n</main></body></html>\n").toString();
    }

    private static List<Block> blocks(Input in) {
        var out = new ArrayList<Block>();
        out.add(new Block(1, title(in)));
        out.add(new Block(0, in.adoptionReceipt()
                ? t(in, "Dokumentierte Übernahme zum angegebenen Zeitpunkt. Keine Aussage über die heute aktive Version oder eine fachliche Freigabe.",
                        "Documented adoption at the stated time. Not a claim about the currently active version or expert approval.")
                : t(in, "Gespeicherte Vorschlagsrevision – keine Übernahmebestätigung. Spätere Entscheidungen sind nicht Teil dieses historischen Stands.",
                        "Saved proposal revision — not an adoption receipt. Later decisions are not part of this historical record.")));
        in.reassessmentNotice().ifPresent(notice -> out.add(new Block(0, notice, true)));
        boolean de = in.language().equals("de");
        section(out, t(in, "Originalanforderung", "Original requirement"), in.originalText());
        section(out, t(in, "Vollständiger Text dieses Stands", "Complete text of this record"), in.reviewedText());
        if (!in.sections().isEmpty()) out.add(new Block(2, t(in, "Taxonomienahe Gliederung", "Taxonomy-aligned structure")));
        for (Section section : in.sections()) {
            out.add(new Block(3, section.id() + " — " + section.title()));
            out.add(new Block(0, section.summary()));
            out.add(new Block(0, t(in, "Taxonomie: ", "Taxonomy: ") + section.taxonomyCode()
                    + "\n" + t(in, "Unterabschnitte: ", "Children: ") + section.children()
                    + "\n" + t(in, "Aussagen: ", "Statements: ") + section.statementIds()
                    + "\n" + t(in, "Fragen: ", "Questions: ") + section.questionIds()));
        }
        out.add(new Block(2, t(in, "Aussagen, Bedingungen und Herkunft", "Statements, conditions and provenance")));
        int statementNumber = 0;
        for (Statement statement : in.statements()) {
            out.add(new Block(3, ReformulationReportLabels.statementTitle(statement, ++statementNumber, de)));
            out.add(new Block(0, statement.wording()));
            out.add(new Block(0, String.join("\n", ReformulationReportLabels.statementDetails(statement, de))));
            spans(out, in, statement.sourceSpans());
        }
        out.add(new Block(2, t(in, "Entscheidungsfragen", "Decision questions")));
        if (in.questions().isEmpty()) out.add(new Block(0, t(in, "Keine Fragen gespeichert. Dies ist keine fachliche Freigabe.", "No questions recorded. This does not mean expert approval.")));
        var active = DecisionAnswer.active(in.answers());
        var humanAnswers = ReformulationReportLabels.humanAnswers(active, de);
        for (DecisionQuestion q : in.questions()) {
            out.add(new Block(3, q.wording()));
            out.add(new Block(0, "Status: " + ReformulationReportLabels.questionState(q.state(), de)));
            humanAnswers.getOrDefault(q.id(), List.of()).forEach(answer -> out.add(new Block(0, answer)));
            out.add(new Block(0, t(in, "Fragenkennung: ", "Question ID: ") + q.id() + "\n" + t(in, "Geltungsbereich: ", "Scope: ") + q.key().scope()
                    + "\n" + answerSchema(in, q.answerSchema())
                    + "\n" + t(in, "Auswirkungen: ", "Consequences: ") + Objects.toString(q.consequences(), "")
                    + "\n" + t(in, "Vorausgesetzte Fragen: ", "Prerequisite questions: ") + q.prerequisites()
                    + "\n" + t(in, "Abhängige Fragen: ", "Dependent questions: ") + q.dependentQuestionIds()
                    + "\n" + t(in, "Aussagen: ", "Statements: ") + q.affectedStatementIds() + "\nAliases: " + q.aliases()));
            for (DecisionQuestion.Discovery discovery : q.discoveries()) discovery(out, in, discovery);
            for (DecisionQuestion.Origin origin : q.origins()) {
                out.add(new Block(0, t(in, "Ursprüngliche Frage: ", "Original question: ") + origin.id() + " — " + origin.wording()));
                out.add(new Block(0, t(in, "Ursprungsstatus: ", "Origin state: ") + ReformulationReportLabels.questionState(origin.state(), de)
                        + "\n" + t(in, "Thema: ", "Subject: ") + origin.key().subject()
                        + "\n" + t(in, "Dimension: ", "Dimension: ") + origin.key().dimension()
                        + "\n" + t(in, "Geltungsbereich: ", "Scope: ") + origin.key().scope()
                        + "\n" + answerSchema(in, origin.answerSchema())
                        + "\n" + t(in, "Auswirkungen: ", "Consequences: ") + Objects.toString(origin.consequences(), "")
                        + "\n" + t(in, "Vorausgesetzte Fragen: ", "Prerequisite questions: ") + origin.prerequisites()
                        + "\n" + t(in, "Abhängige Fragen: ", "Dependent questions: ") + origin.dependentQuestionIds()
                        + "\n" + t(in, "Aussagen: ", "Statements: ") + origin.affectedStatementIds()));
                for (DecisionQuestion.Discovery discovery : origin.discoveries()) discovery(out, in, discovery);
            }
            for (DecisionQuestion.SourceResolution resolution : q.sourceResolutions()) {
                out.add(new Block(0, t(in, "Aus dem Original abgeleitete Antwort: ", "Answer derived from original: ")
                        + resolution.values() + "\n" + resolution.rationale()));
                spans(out, in, resolution.sourceSpans());
            }
        }
        if (!in.answers().isEmpty()) out.add(new Block(2, t(in, "Gespeicherte Antworten und Entscheidungsverlauf", "Recorded answers and decision history")));
        for (DecisionAnswer answer : in.answers()) {
            out.add(new Block(3, answer.questionId() + " — " + (active.contains(answer)
                    ? t(in, "in diesem Stand wirksam", "active in this record") : t(in, "ersetzt", "superseded"))));
            out.add(new Block(0, "ID: " + answer.id() + "\nStatus: " + ReformulationReportLabels.questionState(answer.state(), de)
                    + "\n" + t(in, "Werte: ", "Values: ") + answer.values()
                    + "\n" + t(in, "Andere Antwort: ", "Other: ") + Objects.toString(answer.otherText(), "")
                    + "\n" + t(in, "Autor: ", "Author: ") + answer.author()
                    + "\n" + t(in, "Zeitpunkt: ", "Time: ") + answer.occurredAt()
                    + "\n" + t(in, "Begründung: ", "Rationale: ") + answer.rationale()
                    + "\nDisposition: " + answer.disposition() + "\n" + t(in, "Ersetzt: ", "Supersedes: ") + answer.supersedes()));
        }
        out.add(new Block(2, t(in, "Prüfhinweise", "Validation findings")));
        in.validation().findings().forEach(f -> {
            out.add(new Block(0, ReformulationReportLabels.finding(f, de)));
            spans(out, in, f.sourceSpans());
        });
        if (!in.metadata().isEmpty()) out.add(new Block(2, t(in, "Versionsnachweis", "Revision record")));
        in.metadata().forEach((key, value) -> out.add(new Block(0, ReformulationReportLabels.metadataLine(de, key, value))));
        return List.copyOf(out);
    }

    private static String archiveTitle(Input input) {
        return t(input, "Vollständige strukturierte Evidenz", "Complete structured evidence");
    }

    private static void discovery(List<Block> out, Input in, DecisionQuestion.Discovery discovery) {
        out.add(new Block(0, t(in, "Entdeckt bei: ", "Discovered at: ") + discovery.location()
                + "\n" + t(in, "Begründung: ", "Rationale: ") + discovery.rationale()
                + "\n" + t(in, "Knoten: ", "Nodes: ") + discovery.nodeIds()
                + "\n" + t(in, "Verbindungen: ", "Edges: ") + discovery.edgeIds()));
        out.add(new Block(0, t(in, "Kontext: ", "Context: ")
                + String.join("\n", ReformulationDiscoveryPresentation.context(discovery.context(), in.language().equals("de")))));
        spans(out, in, discovery.sourceSpans());
    }
    private static String answerSchema(Input in, DecisionQuestion.AnswerSchema schema) {
        return t(in, "Antworttyp: ", "Answer type: ") + schema.kind()
                + "\n" + t(in, "Antwortmöglichkeiten: ", "Answer options: ") + schema.options()
                + "\n" + t(in, "Einheit / Minimum / Maximum: ", "Unit / minimum / maximum: ")
                + Objects.toString(schema.unit(), "—") + " / " + Objects.toString(schema.minimum(), "—") + " / " + Objects.toString(schema.maximum(), "—")
                + "\n" + t(in, "Optionsbedeutungen: ", "Option meanings: ") + new TreeMap<>(schema.optionMeanings())
                + "\n" + t(in, "Unvereinbare Optionen: ", "Incompatible options: ") + schema.incompatibleOptions()
                + "\n" + t(in, "Anwendbarkeit: ", "Applicability: ") + schema.applicability().stream()
                        .map(condition -> condition.questionId() + " → " + condition.anyOf()).toList();
    }

    private static void spans(List<Block> out, Input in, List<Statement.SourceSpan> spans) {
        for (var span : spans) out.add(new Block(0, t(in, "Originalstelle (UTF-16): ", "Source span (UTF-16): ")
                + span.start() + "–" + span.end() + "\n" + span.exactText()));
    }
    private static void section(List<Block> out, String title, String text) { out.add(new Block(2, title)); out.add(new Block(0, text)); }
    public static String title(Input in) {
        String title = in.adoptionReceipt() ? t(in, "Neuformulierung — Übernahmebeleg", "Reformulation — adoption receipt")
                : t(in, "Neuformulierungsangebot — gespeicherte Revision", "Reformulation offer — saved revision");
        return in.demo() ? "DEMO · " + title : title;
    }
    private static String t(Input in, String de, String en) { return in.language().equals("de") ? de : en; }
    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
    private static String heading(String text) {
        return escape(text).replace("\\", "\\\\").replace("`", "\\`").replace("*", "\\*").replace("_", "\\_").replace("~", "\\~")
                .replace("[", "\\[").replace("]", "\\]").replace("#", "\\#").replace("\r", " ").replace("\n", " ");
    }
    /** User-provided backticks must never terminate a literal field block. */
    private static String fenced(String text) {
        int longest = 0, run = 0;
        for (int i = 0; i < text.length(); i++) { run = text.charAt(i) == '`' ? run + 1 : 0; longest = Math.max(longest, run); }
        String delimiter = "`".repeat(Math.max(3, longest + 1));
        return delimiter + "text\n" + text + "\n" + delimiter;
    }
}
