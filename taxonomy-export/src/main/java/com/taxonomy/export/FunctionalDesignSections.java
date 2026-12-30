package com.taxonomy.export;

import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reading order shared by the snapshot Word and PDF reports. Every source range addresses the original text. */
public final class FunctionalDesignSections {
    public enum Profile { BRIEF, FULL }
    public record Section(String title, List<String> lines) {
        public Section { lines = List.copyOf(lines); }
    }

    private FunctionalDesignSections() {}

    static String origin(FunctionalDesign.Derivation derivation, boolean de) {
        if (derivation == null) return "";
        return switch (derivation.origin()) {
            case EXPLICIT -> de ? "Ausdrückliche Schrittfolge im Text" : "Explicit sequence in the text";
            case PATTERN -> de ? "Ablaufmuster" : "Workflow pattern";
            case MODEL -> de ? "Sprachmodell" : "Language model";
            case DUTY -> de ? "Ermittelte Anforderung" : "Identified requirement";
            case STATE_MATCH -> de ? "Taxonomy · eindeutiger Zustandsabgleich" : "Taxonomy · unique state match";
            case FRAGMENT -> (de ? "Baustein " : "Building block ") + derivation.key();
        };
    }

    public static int openIssueCount(FunctionalDesign design) {
        return design.reviewQuestions().size() + design.gaps().size() + design.unassessedSources().size();
    }

    public static String reviewQuestion(FunctionalDesign.Clarification review, boolean de) {
        return (de ? "Prüffrage zum Ablaufmuster · " : "Workflow pattern review · ") + review.question();
    }

    public static List<Section> from(FunctionalDesign design, String original, RequirementEvidenceRegister register,
                                     boolean de, Profile profile) {
        if (profile == Profile.BRIEF && design != null && design.steps().size() >= 8 && design.matches(original)) {
            var evidence = register != null && design.sourceSha256().equals(register.sourceSha256()) ? register : null;
            return FunctionalWorkflowBrief.sections(design, evidence, de);
        }
        return from(design, original, register, de);
    }

    public static List<Section> from(FunctionalDesign design, String original, RequirementEvidenceRegister register,
                                     boolean de) {
        var details = details(design, original, register, de);
        var sections = new ArrayList<Section>();
        sections.add(details.summary());
        sections.addAll(details.steps());
        if (details.handoffs() != null) sections.add(details.handoffs());
        if (details.questions() != null) sections.add(details.questions());
        if (details.criteria() != null) sections.add(details.criteria());
        if (details.sources() != null) sections.add(details.sources());
        return List.copyOf(sections);
    }

    /** Named sections let diagram pages reuse the exact same citations without parsing translated headings. */
    record Details(Section summary, List<Section> steps, Section handoffs, Section questions, Section criteria, Section sources,
                   Map<SourceSpan, String> sourceIds) {}

    static Details details(FunctionalDesign design, String original, RequirementEvidenceRegister register, boolean de) {
        Section summary;
        var steps = new ArrayList<Section>();
        Section handoffs = null, questions = null;
        var duties = register != null && original != null && register.sourceSha256().equals(StableIdentityHash.sha256(original))
                ? register.duties() : List.<RequirementDuty>of();
        var sources = new LinkedHashMap<SourceSpan, String>();
        if (design != null && design.matches(original)) {
            var intro = new ArrayList<String>();
            intro.add(switch (design.status()) {
                case PROPOSED -> de ? "Fachlicher Entwurf zur Prüfung." : "Proposed functional design for review.";
                case PARTIAL -> de ? "Fachlicher Entwurf mit offenen Punkten." : "Partial functional design with outstanding questions.";
            });
            intro.add(de ? "Die Schritte beschreiben vorgesehenes Verhalten. Betriebs- oder Abnahmebelege sind gesondert zu prüfen."
                    : "The steps describe the proposed behaviour. Operational and acceptance evidence require separate verification.");
            summary = new Section(de ? "Fachlicher Ablauf" : "Functional workflow", intro);
            for (var step : design.steps()) {
                var lines = new ArrayList<String>();
                var participants = new ArrayList<String>();
                labeled(participants, de ? "Akteur" : "Actor", step.actor());
                labeled(participants, de ? "Rolle" : "Role", step.role());
                labeled(participants, de ? "Gegenstand" : "Object", step.object());
                if (step.actor().isBlank()) participants.add(de ? "Akteur offen" : "Actor unspecified");
                if (step.object().isBlank() && step.kind() == RequirementDuty.Kind.FUNCTION)
                    participants.add(de ? "Gegenstand offen" : "Object unspecified");
                lines.add(String.join(" · ", participants));
                labeled(lines, de ? "Folgt auf Schritt" : "Follows step", step.follows());
                labeled(lines, de ? "Voraussetzung" : "Condition", step.condition());
                var states = new ArrayList<String>();
                labeled(states, de ? "Eingang" : "Input state", step.inputState());
                labeled(states, de ? "Ergebnis" : "Output state", step.outputState());
                if (!states.isEmpty()) lines.add(String.join(" · ", states));
                labeled(lines, de ? "Herkunft" : "Origin", origin(step.derivation(), de));
                lines.add(cite(step.source(), sources, de));
                var criteria = duties.stream().filter(duty -> duty.origin() == RequirementDuty.Origin.MODEL
                        && duty.span().start() >= step.source().start() && duty.span().end() <= step.source().end())
                        .map(RequirementDuty::id).toList();
                if (!criteria.isEmpty()) lines.add((de ? "Prüfkriterien derselben Quellstelle: " : "Criteria from the same passage: ")
                        + String.join(", ", criteria));
                steps.add(new Section(step.id() + " · " + kind(step.kind(), de) + " · " + step.action(), lines));
            }
            var transfers = new ArrayList<String>();
            for (var transfer : design.transfers()) {
                var parts = new ArrayList<String>();
                parts.add(transfer.fromStep() + " → " + transfer.toStep());
                labeled(parts, de ? "Gegenstand" : "Object", transfer.object());
                labeled(parts, de ? "Zustand" : "State", transfer.state());
                labeled(parts, de ? "Referenz" : "Reference", transfer.reference());
                labeled(parts, de ? "Herkunft" : "Origin", origin(transfer.derivation(), de));
                parts.add(cite(transfer.source(), sources, de));
                transfers.add(String.join(" · ", parts));
            }
            if (transfers.isEmpty()) transfers.add(de ? "Keine fachliche Übergabe zwischen Schritten aufgezeichnet."
                    : "No handoff between functional steps was recorded.");
            handoffs = new Section(de ? "Fachliche Übergaben" : "Functional handoffs", transfers);
            var gaps = new ArrayList<String>();
            for (var review : design.reviewQuestions())
                gaps.add(reviewQuestion(review, de) + " · " + cite(review.source(), sources, de));
            gaps.addAll(design.gaps());
            for (var span : design.unassessedSources()) gaps.add((de ? "Fachlich noch offen · " : "Not yet assessed · ") + cite(span, sources, de));
            if (!gaps.isEmpty()) questions = new Section(de ? "Offene Punkte im Fachentwurf" : "Open design questions", gaps);
        } else {
            summary = new Section(de ? "Fachlicher Ablauf" : "Functional workflow", List.of(de
                    ? "Für diese Anforderungsfassung ist kein quellengebundener fachlicher Ablauf aufgezeichnet."
                    : "No source-bound functional workflow was recorded for this requirement revision."));
        }
        var residual = new ArrayList<String>();
        for (var duty : duties) {
            residual.add(dutySummary(duty, de) + " · " + cite(duty.span(), sources, de));
        }
        Section criteria = residual.isEmpty() ? null : new Section(de ? "Prüfkriterien und Belegstand" : "Acceptance criteria and evidence", residual);
        Section passages = sources.isEmpty() ? null : new Section(de ? "Belegstellen im Anforderungstext" : "Sources in the requirement",
                sources.entrySet().stream().map(entry -> entry.getValue() + " [" + entry.getKey().start() + ", "
                        + entry.getKey().end() + ") · " + (entry.getKey().exactText().equals(original)
                                ? (de ? "Gesamter Originaltext der Anforderung." : "Complete original requirement.")
                                : entry.getKey().exactText())).toList());
        return new Details(summary, List.copyOf(steps), handoffs, questions, criteria, passages, java.util.Collections.unmodifiableMap(sources));
    }

    public static Section catalogue(DiagramScene scene, String original, RequirementEvidenceRegister register, boolean de) {
        var lines = new ArrayList<String>();
        var nodes = scene.nodes().stream().filter(n -> !n.container()).toList();
        var witnesses = register != null && original != null && register.sourceSha256().equals(StableIdentityHash.sha256(original))
                ? register.witnesses() : List.<RequirementEvidenceRegister.Witness>of();
        lines.add((de ? "Elemente: " : "Elements: ") + nodes.size() + (de ? " · Gerichtete Beziehungen: " : " · Directed relationships: ") + scene.edges().size());
        for (var node : nodes.stream().limit(12).toList()) {
            var fields = new ArrayList<String>();
            fields.add(node.id() + " · " + DiagramPresentation.nodeLabel(node, de));
            var origin = node.catalogueOrigin();
            if (origin != null) {
                String citation = java.util.stream.Stream.of(origin.source(), origin.reference(), origin.edition())
                        .filter(value -> value != null && !value.isBlank()).collect(java.util.stream.Collectors.joining(" · "));
                labeled(fields, de ? "Katalogquelle" : "Catalogue source", citation);
            }
            witnesses.stream().filter(w -> node.id().equals(w.nodeCode()) && w.kind() == RequirementEvidenceRegister.Kind.SOURCE_CONTRIBUTION
                    && (w.state() == RequirementEvidenceRegister.State.CONDITIONAL || w.state() == RequirementEvidenceRegister.State.SUPPORTED)
                    && !w.quote().isBlank()).findFirst().ifPresent(w -> {
                if (w.state() == RequirementEvidenceRegister.State.CONDITIONAL)
                    fields.add(de ? "Bedingter Beitrag" : "Conditional contribution");
                labeled(fields, de ? "Bedingung" : "Condition", w.condition());
                fields.add(GeneratedDiagnosticText.sourceReference(original, w.quote(), de).replaceFirst("^ · ", ""));
            });
            lines.add(String.join(" · ", fields));
        }
        for (var edge : scene.edges().stream().limit(12).toList()) {
            String state = DiagramPresentation.briefRelationshipStatus(edge.metadata(), de);
            lines.add(edge.id() + " · " + edge.sourceId() + " → " + edge.targetId() + " · " + edge.relationType() + " · " + state);
        }
        if (scene.edges().isEmpty()) lines.add(de ? "Es ist keine gerichtete Katalogbeziehung gespeichert."
                : "No directed catalogue relationship was recorded.");
        if (nodes.size() > 12 || scene.edges().size() > 12)
            lines.add(de ? "Das vollständige Inventar ist im Vollbericht enthalten." : "The full report contains the complete inventory.");
        return new Section(de ? "Elemente und gerichtete Katalogbeziehungen" : "Catalogue elements and directed relationships", lines);
    }

    public static Section reviewNotes(List<String> warnings, boolean de) {
        var items = PdfSnapshotEvidence.warnings(warnings, de ? DiagramLanguage.GERMAN : DiagramLanguage.ENGLISH);
        var notes = items.stream().map(PdfSnapshotEvidence.Item::text).distinct()
                .sorted(java.util.Comparator.comparing(note -> !note.contains("?"))).toList();
        var lines = new ArrayList<>(notes.stream().limit(4).toList());
        if (notes.size() > lines.size()) lines.add((de ? "Weitere Prüfhinweise im Vollbericht: " : "Additional review notes in the full report: ")
                + (notes.size() - lines.size()));
        return new Section(de ? "Offene Fragen und Prüfhinweise" : "Open questions and review notes", lines);
    }

    static String dutySummary(RequirementDuty duty, boolean de) {
        String status = switch (duty.state()) {
            case OPEN -> de ? "Offen" : "Open";
            case CONDITIONAL -> de ? "Bedingt" : "Conditional";
            case CONFLICT -> de ? "Widersprüchlich" : "Conflicting";
            case DESIGN_SUPPORTED -> de ? "Im Entwurf belegt" : "Supported in design";
        };
        var parts = new ArrayList<String>();
        parts.add(duty.id() + " · " + status);
        if (!duty.requiredEvidence().isBlank()) parts.add(duty.requiredEvidence());
        labeled(parts, de ? "Bedingung" : "Condition", duty.condition());
        return String.join(" · ", parts);
    }

    static String kind(RequirementDuty.Kind kind, boolean de) {
        return switch (kind) {
            case FUNCTION -> de ? "Funktion" : "Function";
            case PROHIBITION -> de ? "Verbot" : "Prohibition";
            case CONSTRAINT -> de ? "Rahmenbedingung" : "Constraint";
            case QUALITY -> de ? "Qualitätsanforderung" : "Quality requirement";
        };
    }

    private static String cite(SourceSpan span, Map<SourceSpan, String> sources, boolean de) {
        return (de ? "Quelle " : "Source ") + sources.computeIfAbsent(span, key -> "Q" + (sources.size() + 1));
    }

    private static void labeled(List<String> lines, String label, String value) {
        if (value != null && !value.isBlank()) lines.add(label + ": " + value);
    }
}
