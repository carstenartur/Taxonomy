package com.taxonomy.export;

import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.FunctionalDesign.Step;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.reformulation.Statement.SourceSpan;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Recipient outline for larger designs. Explicit order is distinct from an object handoff. */
final class FunctionalWorkflowBrief {
    private FunctionalWorkflowBrief() {}

    static List<FunctionalDesignSections.Section> sections(FunctionalDesign design, RequirementEvidenceRegister evidence, boolean de) {
        var sections = new ArrayList<FunctionalDesignSections.Section>();
        var byId = new LinkedHashMap<String, Step>();
        var bySource = new LinkedHashMap<SourceSpan, List<Step>>();
        var references = new LinkedHashMap<SourceSpan, String>();
        for (var step : design.steps()) {
            byId.put(step.id(), step);
            bySource.computeIfAbsent(step.source(), unused -> new ArrayList<>()).add(step);
            cite(step.source(), references);
        }
        var transfers = new ArrayList<String>();
        var linked = new HashSet<String>();
        for (var transfer : design.transfers()) {
            Step from = byId.get(transfer.fromStep()), to = byId.get(transfer.toStep());
            linked.add(from.id()); linked.add(to.id());
            var conditions = java.util.stream.Stream.of(from.condition(), to.condition()).filter(v -> !v.isBlank())
                    .distinct().collect(Collectors.joining(" / "));
            transfers.add(endpoint(from, de) + " → " + endpoint(to, de)
                    + " · " + (de ? "Gegenstand: " : "Object: ") + transfer.object()
                    + " · " + (de ? "Zustand: " : "State: ") + transfer.state()
                    + (!conditions.isEmpty() ? " · " + (de ? "Voraussetzung: " : "Condition: ") + conditions : "")
                    + attribution(transfer.derivation(), de) + " · " + cite(transfer.source(), references));
        }
        String handoffs = transfers.size() == 1
                ? (de ? "gerichtete fachliche Übergabe" : "directed functional handoff")
                : (de ? "gerichtete fachliche Übergaben" : "directed functional handoffs");
        String status = design.status() == FunctionalDesign.Status.PARTIAL
                ? (de ? "Teilentwurf" : "Partial design") : (de ? "Entwurf zur Prüfung" : "Proposed design");
        sections.add(new FunctionalDesignSections.Section(de ? "Fachlicher Ablauf" : "Functional workflow", List.of(
                status + " · " + design.steps().size() + (de ? " Schritte · " : " steps · ") + transfers.size() + " " + handoffs + ". "
                        + (de ? "Der Entwurf beschreibt vorgesehenes Verhalten. Betriebsnachweise sind gesondert zu prüfen."
                              : "The design describes intended behaviour. Operational evidence requires separate verification."))));
        if (transfers.isEmpty()) transfers.add(de ? "Keine gerichtete fachliche Übergabe zwischen Schritten aufgezeichnet."
                : "No directed functional handoff between steps was recorded.");

        var gaps = new ArrayList<String>();
        for (var review : design.reviewQuestions())
            gaps.add(FunctionalDesignSections.reviewQuestion(review, de) + " · " + cite(review.source(), references));
        gaps.addAll(design.gaps());
        for (var span : design.unassessedSources()) gaps.add((de ? "Quellstelle noch offen: " : "Passage awaiting assessment: ") + cite(span, references));
        if (gaps.isEmpty()) gaps.add(de ? "Der Fachentwurf enthält keine gesondert erfasste offene Frage."
                : "The functional design records no separate open question.");
        gaps = new ArrayList<>(first(gaps, 5, de));
        if (evidence != null && !evidence.duties().isEmpty()) {
            var groups = evidence.duties().stream().collect(Collectors.groupingBy(RequirementDuty::state, LinkedHashMap::new, Collectors.counting()));
            var tally = new ArrayList<String>();
            groups.forEach((state, count) -> tally.add(switch (state) {
                case OPEN -> de ? "offen" : "open";
                case CONDITIONAL -> de ? "bedingt" : "conditional";
                case DESIGN_SUPPORTED -> de ? "im Entwurf belegt" : "supported in design";
                case CONFLICT -> de ? "widersprüchlich" : "conflicting";
            } + ": " + count));
            gaps.add((de ? "Prüfkriterien · " : "Acceptance criteria · ") + String.join(" · ", tally));
        }
        sections.add(new FunctionalDesignSections.Section(de ? "Offene Entscheidungen und Belegstand" : "Open decisions and evidence", gaps));
        sections.add(new FunctionalDesignSections.Section(de ? "Fachliche Übergaben" : "Functional handoffs", first(transfers, 5, de)));

        var order = design.steps().stream().filter(step -> step.follows() != null)
                .map(step -> step.follows() + " → " + step.id() + " · " + cite(step.source(), references)).toList();
        if (!order.isEmpty()) sections.add(new FunctionalDesignSections.Section(
                de ? "Reihenfolge laut Anforderung" : "Order in the requirement", first(order, 5, de)));

        var controls = new ArrayList<String>();
        var actions = new ArrayList<String>();
        bySource.forEach((span, steps) -> {
            var prohibited = steps.stream().filter(s -> s.kind() == RequirementDuty.Kind.PROHIBITION).toList();
            var active = steps.stream().filter(s -> s.kind() == RequirementDuty.Kind.FUNCTION && !s.actor().isBlank()
                    && !linked.contains(s.id())).toList();
            if (!prohibited.isEmpty()) {
                String original = prohibited.stream().anyMatch(s -> !s.actor().isBlank()) && span.exactText().length() <= 300
                        ? " · “" + span.exactText().strip() + "”" : "";
                controls.add(actions(prohibited, de) + " · " + cite(span, references) + original);
            }
            if (!active.isEmpty()) actions.add(actions(active, de) + " · " + cite(span, references));
        });
        if (!actions.isEmpty()) sections.add(new FunctionalDesignSections.Section(de
                ? "Akteursaktionen ohne aufgezeichnete Übergabe" : "Actor actions without a recorded handoff", first(actions, 6, de)));
        if (!controls.isEmpty()) sections.add(new FunctionalDesignSections.Section(de ? "Verbote und Gegenfälle" : "Prohibitions and negative cases", first(controls, 6, de)));

        var index = new ArrayList<String>();
        index.add(de ? "Schritt-IDs führen zu den Einzelbelegen im Vollbericht. Q und [Beginn, Ende) verweisen auf den Originaltext der Anforderung."
                : "Step IDs locate individual evidence in the full report. Q and [start, end) identify the source in the original requirement.");
        bySource.forEach((span, steps) -> index.add(cite(span, references) + " · " + steps.stream()
                .map(s -> (s.follows() == null ? "" : s.follows() + " → ") + s.id() + " " + s.action())
                .collect(Collectors.joining(" / "))));
        sections.add(new FunctionalDesignSections.Section(de ? "Verzeichnis aller Schritte" : "Index of all steps", index));
        return List.copyOf(sections);
    }

    private static List<String> first(List<String> lines, int limit, boolean de) {
        if (lines.size() <= limit) return lines;
        var selected = new ArrayList<>(lines.subList(0, limit));
        selected.add((de ? "Weitere Einträge im Vollbericht: " : "Additional entries in the full report: ") + (lines.size() - limit));
        return selected;
    }

    private static String actions(List<Step> steps, boolean de) {
        return steps.stream().map(s -> endpoint(s, de) + (!s.object().isBlank() ? " · " + s.object() : ""))
                .collect(Collectors.joining(" / "));
    }

    private static String attribution(FunctionalDesign.Derivation derivation, boolean de) {
        return derivation == null ? "" : " · " + FunctionalDesignSections.origin(derivation, de);
    }

    private static String endpoint(Step step, boolean de) {
        var identity = new ArrayList<String>();
        if (!step.actor().isBlank()) identity.add(step.actor());
        if (!step.role().isBlank() && !step.role().equals(step.actor())) identity.add(step.role());
        if (identity.isEmpty()) identity.add(de ? "Akteur offen" : "Actor unspecified");
        return step.id() + " " + String.join(" · ", identity) + " · " + step.action() + attribution(step.derivation(), de);
    }

    private static String cite(SourceSpan span, Map<SourceSpan, String> references) {
        return references.computeIfAbsent(span, unused -> "Q" + (references.size() + 1)) + " [" + span.start() + ", " + span.end() + ")";
    }
}
