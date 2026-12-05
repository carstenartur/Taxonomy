package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.dto.RequirementDuty;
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
