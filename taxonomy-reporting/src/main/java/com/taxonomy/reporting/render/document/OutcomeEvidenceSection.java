package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.SourceProcessReview;
import com.taxonomy.dto.RequirementOutcomeTrace;
import com.taxonomy.dto.RequirementOutcomeTrace.Outcome;
import com.taxonomy.dto.RequirementOutcomeTrace.Step;
import org.springframework.web.util.HtmlUtils;

import java.util.stream.Stream;

/** Presents the same scoped, source-bound outcome trace as the portable JSON evidence register. */
final class OutcomeEvidenceSection {
    private OutcomeEvidenceSection() {}

    static void html(StringBuilder html, RequirementEvidenceRegister register, boolean de, boolean appendix) {
        if (register == null) return;
        sourceProcessHtml(html, register, de);
        var trace = register.getOutcomeTrace();
        for (var outcome : trace.outcomes()) {
            html.append("<article class=\"outcome-trace\" id=\"outcome-").append(outcome.id()).append("\"><h3>")
                    .append(esc(outcome.goal())).append("</h3><p>").append(esc(identity(outcome, de)))
                    .append("</p><p><strong>").append(status(outcome, de)).append("</strong></p>");
            if (!outcome.selectedPath().isEmpty())
                htmlSteps(html, outcome.selectedPath(), true, de, appendix);
            if (!outcome.additionalSteps().isEmpty()) {
                html.append("<details><summary>").append(other(de)).append(" (").append(outcome.additionalSteps().size())
                        .append(")</summary>");
                htmlSteps(html, outcome.additionalSteps(), false, de, appendix);
                html.append("</details>");
            }
            html.append("</article>");
        }
        var constraints = constraints(register, trace);
        if (!constraints.isEmpty()) {
            html.append("<h3>").append(constraintTitle(de)).append("</h3><ul>");
            constraints.forEach(d -> html.append("<li>").append(esc(constraint(d, de))).append("</li>"));
            html.append("</ul>");
        }
        if (!trace.sourceDecisions().isEmpty()) {
            html.append("<h3>").append(open(de)).append("</h3><ul>");
            trace.sourceDecisions().forEach(d -> html.append("<li>").append(esc(d.quote())).append("</li>"));
            html.append("</ul>");
        }
    }

    private static void htmlSteps(StringBuilder html, java.util.List<Step> steps, boolean ordered, boolean de, boolean appendix) {
        html.append(ordered ? "<ol>" : "<ul>");
        for (var step : steps) {
            html.append("<li style=\"overflow-wrap:anywhere\">").append(esc(detail(step, de)));
            if (appendix && step.passageIndex() != null)
                html.append(" <a href=\"#source_passage_").append(step.passageIndex()).append("\">")
                        .append("Passage ").append(step.passageIndex() + 1).append("</a>");
            html.append("</li>");
        }
        html.append(ordered ? "</ol>" : "</ul>");
    }

    static void word(WordDocumentWriter writer, RequirementEvidenceRegister register, boolean de, boolean appendix) {
        if (register == null) return;
        var process = processLines(register, de);
        if (!process.isEmpty()) {
            writer.heading(processHeading(de), 2, null);
            process.forEach(writer::paragraph);
        }
        var trace = register.getOutcomeTrace();
        for (var outcome : trace.outcomes()) {
            writer.heading(outcome.goal(), 2, null);
            writer.paragraph(identity(outcome, de));
            writer.paragraph(status(outcome, de)).setKeepNext(!outcome.selectedPath().isEmpty());
            for (int i = 0; i < outcome.selectedPath().size(); i++)
                wordStep(writer, (i + 1) + ". ", outcome.selectedPath().get(i), de, appendix);
            if (!outcome.additionalSteps().isEmpty()) {
                writer.paragraph(other(de) + " (" + outcome.additionalSteps().size() + ")").setKeepNext(true);
                outcome.additionalSteps().forEach(s -> wordStep(writer, "• ", s, de, appendix));
            }
        }
        var constraints = constraints(register, trace);
        if (!constraints.isEmpty()) {
            writer.heading(constraintTitle(de), 2, null);
            constraints.forEach(d -> writer.paragraph(constraint(d, de)));
        }
        if (!trace.sourceDecisions().isEmpty()) {
            writer.heading(open(de), 2, null);
            trace.sourceDecisions().forEach(d -> writer.paragraph(d.quote()));
        }
    }

    static Stream<String> lines(RequirementEvidenceRegister register, boolean de) {
        if (register == null) return Stream.empty();
        var trace = register.getOutcomeTrace();
        var lines = Stream.<String>builder();
        var process = processLines(register, de);
        if (!process.isEmpty()) {
            lines.add(processHeading(de));
            process.forEach(lines::add);
        }
        for (var outcome : trace.outcomes()) {
            lines.add(outcome.goal()).add(identity(outcome, de)).add(status(outcome, de));
            for (int i = 0; i < outcome.selectedPath().size(); i++) lines.add((i + 1) + ". " + detail(outcome.selectedPath().get(i), de));
            if (!outcome.additionalSteps().isEmpty()) {
                lines.add(other(de));
                outcome.additionalSteps().forEach(s -> lines.add(detail(s, de)));
            }
        }
        var constraints = constraints(register, trace);
        if (!constraints.isEmpty()) {
            lines.add(constraintTitle(de));
            constraints.forEach(d -> lines.add(constraint(d, de)));
        }
        if (!trace.sourceDecisions().isEmpty()) {
            lines.add(open(de));
            trace.sourceDecisions().forEach(d -> lines.add(d.quote()));
        }
        return lines.build();
    }

    private static String processHeading(boolean de) {
        return de ? "Fachablauf aus dem Originaltext" : "Business process in the original requirement";
    }

    private static void sourceProcessHtml(StringBuilder html, RequirementEvidenceRegister register, boolean de) {
        var review = register.getSourceProcessReview();
        if (review == null) return;
        var original = register.sourceText();
        var numbers = new java.util.HashMap<Integer, Integer>();
        html.append("<section class=\"source-process\" style=\"padding:1rem clamp(.75rem,3vw,2rem);overflow-wrap:anywhere\"><h3>")
                .append(processHeading(de)).append("</h3><p>").append(processScope(de)).append("</p>");
        if (review.unexaminedSentences() > 0)
            html.append("<p>").append(remaining(de, review.unexaminedSentences())).append("</p>");
        html.append("<ol style=\"padding-inline-start:1.5rem\">");
        for (var clause : review.clauses()) {
            numbers.put(clause.span().start(), numbers.size() + 1);
            String label = processLabel(clause, de, numbers);
            html.append("<li id=\"process-step-").append(clause.span().start())
                    .append("\" style=\"padding:.75rem 0;border-top:1px solid #b8c7d0;break-inside:avoid\"><strong>");
            if (clause.alternativeTo() == null) html.append(esc(label));
            else html.append("<a href=\"#process-step-").append(clause.alternativeTo()).append("\">")
                    .append(esc(label)).append("</a>");
            html.append("</strong><p style=\"margin:.4rem 0\">");
            var span = clause.span();
            var guard = clause.condition();
            if (guard == null) html.append(esc(span.text(original)));
            else html.append(esc(original.substring(span.start(), guard.start()))).append("<strong>")
                    .append(esc(guard.text(original))).append("</strong>").append(esc(original.substring(guard.end(), span.end())));
            html.append("</p>");
            var transfer = clause.transfer();
            if (transfer != null) {
                html.append("<dl style=\"display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,10em),1fr));gap:.4rem 1rem;margin:.6rem 0 0\">");
                processField(html, de ? "Von" : "From", transfer.sender().text(original));
                processField(html, de ? "An" : "To", transfer.recipient().text(original));
                processField(html, de ? "Gegenstand" : "Object", transfer.object().text(original));
                html.append("</dl>");
            }
            html.append("</li>");
        }
        html.append("</ol></section>");
    }

    private static void processField(StringBuilder html, String label, String value) {
        html.append("<div><dt style=\"font-size:.85em;font-weight:600\">").append(label)
                .append("</dt><dd style=\"margin:0\">").append(esc(value)).append("</dd></div>");
    }

    private static String processScope(boolean de) {
        return de ? "Die Schritte folgen dem Originaltext. Die Umsetzung im Katalogmodell benötigt eigene Nachweise."
                : "Steps follow the original requirement. Implementation in the catalogue model requires separate evidence.";
    }

    private static String remaining(boolean de, int count) {
        return (de ? "Weitere Sätze im Original zu prüfen · " : "Additional sentences to review in the original · ") + count;
    }

    private static String processLabel(SourceProcessReview.Clause clause, boolean de, java.util.Map<Integer, Integer> numbers) {
        return switch (clause.kind()) {
            case TRANSFER -> de ? "Übergabe" : "Handoff";
            case CONDITION -> de ? "Bedingter Schritt" : "Conditional step";
            case OTHERWISE -> clause.alternativeTo() == null ? (de ? "Alternative · Bezug prüfen" : "Alternative · check reference")
                    : (de ? "Andernfalls zu Schritt " : "Otherwise for step ") + numbers.get(clause.alternativeTo());
        };
    }

    private static java.util.List<String> processLines(RequirementEvidenceRegister register, boolean de) {
        var review = register.getSourceProcessReview();
        if (review == null) return java.util.List.of();
        var original = register.sourceText();
        var lines = new java.util.ArrayList<String>();
        lines.add(processScope(de));
        if (review.unexaminedSentences() > 0) lines.add(remaining(de, review.unexaminedSentences()));
        var numbers = new java.util.HashMap<Integer, Integer>();
        for (var clause : review.clauses()) {
            int number = numbers.size() + 1;
            numbers.put(clause.span().start(), number);
            String label = processLabel(clause, de, numbers);
            lines.add(number + ". " + label + " · " + clause.span().text(original));
            if (clause.condition() != null) lines.add((de ? "Bedingung · " : "Condition · ") + clause.condition().text(original)
                    + " | " + (de ? "Folge · " : "Action · ") + clause.action().text(original));
            var transfer = clause.transfer();
            if (transfer != null) lines.add((de ? "Von · " : "From · ") + transfer.sender().text(original)
                    + (de ? " | An · " : " | To · ") + transfer.recipient().text(original)
                    + (de ? " | Gegenstand · " : " | Object · ") + transfer.object().text(original));
        }
        return lines;
    }

    static Stream<Integer> referencedPassages(RequirementEvidenceRegister register) {
        return register.getOutcomeTrace().outcomes().stream().flatMap(outcome ->
                Stream.concat(outcome.selectedPath().stream(), outcome.additionalSteps().stream()))
                .map(Step::passageIndex).filter(java.util.Objects::nonNull);
    }

    private static void wordStep(WordDocumentWriter writer, String prefix, Step step, boolean de, boolean appendix) {
        var p = writer.paragraph(prefix + detail(step, de));
        if (appendix && step.passageIndex() != null)
            writer.link(p, "source_passage_" + step.passageIndex(), " Passage " + (step.passageIndex() + 1));
    }

    private static java.util.List<RequirementDuty> constraints(RequirementEvidenceRegister register, RequirementOutcomeTrace trace) {
        if (trace.outcomes().isEmpty()) return java.util.List.of();
        return register.duties().stream().filter(d -> d.kind() == RequirementDuty.Kind.PROHIBITION || d.kind() == RequirementDuty.Kind.CONSTRAINT).toList();
    }

    private static String constraintTitle(boolean de) { return de ? "Eigenständige Verbote und Randbedingungen" : "Independent prohibitions and constraints"; }

    private static String constraint(RequirementDuty duty, boolean de) {
        String state = switch (duty.state()) {
            case OPEN -> de ? "Offen" : "Open";
            case CONDITIONAL -> de ? "Bedingt" : "Conditional";
            case CONFLICT -> de ? "Widersprüchlich" : "Conflicting";
            case DESIGN_SUPPORTED -> de ? "Im Entwurf belegt" : "Supported in the design";
        };
        return state + " · " + duty.span().exactText() + (duty.requiredEvidence().isBlank() ? "" : " · " + duty.requiredEvidence());
    }

    private static String identity(Outcome outcome, boolean de) {
        return (de ? "Akteur · " : "Actor · ") + outcome.actor() + (de ? " | Gegenstand · " : " | Business object · ")
                + outcome.object() + " | ID " + outcome.id().substring(0, 12);
    }

    private static String status(Outcome outcome, boolean de) {
        return switch (outcome.state()) {
            case CONNECTED -> de ? "Ausgewählter Nachweispfad im Entwurf" : "Selected design evidence path";
            case BRANCH_CONSISTENT -> de ? "Ausgewählter bedingter Nachweispfad im Entwurf" : "Selected conditional design evidence path";
            case COMPATIBILITY_OPEN -> de ? "Vereinbarkeit der Bedingungen offen" : "Compatibility of conditions remains open";
            case CONFLICT -> de ? "Widersprüchliche Entscheidungen im geprüften Pfad" : "Conflicting decisions on the reviewed path";
            case PARTIAL -> de ? "Einzelübergaben im Entwurf belegt" : "Individual handoffs supported in the design";
        };
    }

    private static String other(boolean de) { return de ? "Weitere geprüfte Einzelübergaben" : "Additional verified handoffs"; }
    private static String open(boolean de) { return de ? "Offene Entscheidungen im Originaltext" : "Open decisions in the original requirement"; }
    private static String esc(String text) { return HtmlUtils.htmlEscape(text); }

    private static String detail(Step s, boolean de) {
        var t = s.transfer();
        String condition = t.condition().isBlank() ? "" : (de ? " | Bedingung · " : " | Condition · ") + t.condition();
        var guard = s.guard();
        if (guard != null) condition += " · " + (guard.holds() ? (de ? "Trifft zu" : "Applies") : (de ? "Trifft nicht zu" : "Does not apply"))
                + " · " + guard.propositionQuote();
        return "#" + (s.witnessIndex() + 1) + " · " + t.inputState() + " → " + t.outputState()
                + (de ? " | Operativ · " : " | Operational · ") + t.sourceId() + " → " + t.targetId()
                + (de ? " | Katalog · " : " | Catalogue · ") + t.catalogueSourceId() + " " + t.catalogueRelation()
                + " → " + t.catalogueTargetId() + condition;
    }
}
