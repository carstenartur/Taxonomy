package com.taxonomy.export;

import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.visio.VisioDocument;
import com.taxonomy.visio.VisioExportMetadata;
import com.taxonomy.visio.VisioLoss;
import com.taxonomy.visio.VisioPage;
import com.taxonomy.visio.VisioProperty;
import com.taxonomy.visio.VisioShape;
import com.taxonomy.visio.VisioTextBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Editable working notes for a saved functional design. A handoff links the two recorded
 * steps, never two catalogue elements. All sheets share the mandatory evidence budget.
 */
final class VisioFunctionalPages {
    private static final double WIDTH = 7.5;
    private static final double TOP = 10.65;
    private static final int MAX_LINES = 49;
    private final VisioDocument document;
    private final boolean de;
    private final int available;
    private final List<VisioPage> sheets = new ArrayList<>();
    private final Map<String, String> stepLinks = new HashMap<>();
    private String chapter;
    private VisioPage page;
    private double top;

    private VisioFunctionalPages(VisioDocument document) {
        this.document = document;
        de = document.isGerman();
        available = VisioPackageValidator.MAX_EVIDENCE_PAGES
                - (int) document.getPages().stream().filter(VisioPage::isEvidencePage).count();
    }

    static void describe(VisioDocument document, FunctionalDesign design, boolean emptyCatalogue) {
        boolean german = document.isGerman();
        String summary = (german ? "Fachentwurf · Schritte: " : "Functional design · Steps: ") + design.steps().size()
                + (german ? " · Übergaben: " : " · Handoffs: ") + design.transfers().size()
                + (german ? " · Offene Punkte: " : " · Open items: ") + FunctionalDesignSections.openIssueCount(design);
        if (emptyCatalogue) summary += german ? "\nKeine Katalogelemente im gespeicherten Entwurf."
                : "\nNo catalogue elements in the saved design.";
        var properties = document.getProperties();
        properties.put("taxonomy.functionalStatus", VisioProperty.text(design.status()));
        properties.put("taxonomy.functionalSourceSha256", VisioProperty.text(design.sourceSha256()));
        properties.put("taxonomy.functionalSummary", VisioProperty.text(summary));
    }

    static void append(VisioDocument document, VisioExportMetadata metadata) {
        new VisioFunctionalPages(document).render(metadata.functionalDesign(), metadata.duties());
    }

    private void render(FunctionalDesign design, List<RequirementDuty> duties) {
        chapter = de ? "Fachentwurf" : "Functional design";
        var summary = new ArrayList<String>();
        summary.add(document.getProperties().get("taxonomy.functionalSummary").value());
        var key = document.getProperties().get("taxonomy.requirementKey");
        var snapshot = document.getProperties().get("taxonomy.snapshotId");
        if (snapshot != null) summary.add((key == null ? "" : key.value() + " · ") + "Snapshot " + snapshot.value());
        summary.add(design.status() == FunctionalDesign.Status.PARTIAL
                ? (de ? "Teilentwurf mit offenen Fragen." : "Partial design with open questions.")
                : (de ? "Vorschlag zur Prüfung." : "Proposal for review."));
        summary.add(de ? "Übergaben zeigen nur ausdrücklich erfasste Abläufe. Der Entwurf belegt keine Abnahme."
                : "Only recorded handoffs are shown. The design is not evidence of acceptance.");
        summary.add(de ? "Quellen beziehen sich auf den Originaltext der Anforderung. Die Bereiche [Start, Ende) zählen UTF-16-Einheiten ab 0."
                : "Sources refer to the original requirement. Ranges [start, end) use zero-based UTF-16 offsets.");
        card("SUMMARY", summary, null, Map.of());
        for (var step : design.steps()) step(step);
        if (!design.transfers().isEmpty()) {
            start(de ? "Übergaben" : "Handoffs");
            for (var transfer : design.transfers()) transfer(transfer);
        }
        if (FunctionalDesignSections.openIssueCount(design) > 0) {
            start(de ? "Offene Punkte" : "Open items");
            for (var review : design.reviewQuestions())
                card("REVIEW_QUESTION", List.of(FunctionalDesignSections.reviewQuestion(review, de)),
                        review.source(), Map.of("question", review.question()));
            for (var gap : design.gaps())
                card("GAP", List.of((de ? "Offen · " : "Open · ") + gap), null, Map.of("question", gap));
            for (var span : design.unassessedSources())
                card("UNASSESSED", List.of((de ? "Noch nicht bewertet · " : "Not assessed · ") + span.exactText()), span, Map.of());
        }
        if (!duties.isEmpty()) {
            start(de ? "Prüfkriterien" : "Criteria");
            int index = 0;
            for (var duty : duties) criterion(++index, duty);
        }
        for (var sheet : sheets) {
            var title = sheet.getLegend();
            sheet.setLegend(new VisioTextBox(title.text() + " / " + sheets.size(),
                    title.x(), title.y(), title.width(), title.height()));
        }
        var target = VisioProperty.text(sheets.getFirst().getName());
        for (var original : document.getPages()) {
            for (var shape : original.getShapes()) {
                if (shape.getProperties().containsKey("taxonomy.contextBlock")
                        || shape.getProperties().containsKey("taxonomy.requirementContent"))
                    shape.getProperties().put("taxonomy.functionalTarget", target);
            }
        }
        // The builder places all drawings before evidence sheets, preserving sheet IDs and links.
        int insertion = 0;
        while (insertion < document.getPages().size() && !document.getPages().get(insertion).isEvidencePage()) insertion++;
        document.getPages().addAll(insertion, sheets);
        var properties = document.getProperties();
        properties.put("taxonomy.functionalPages", VisioProperty.number(sheets.size()));
        int evidencePages = Integer.parseInt(properties.getOrDefault("taxonomy.evidencePages", VisioProperty.number(0)).value());
        properties.put("taxonomy.evidencePages", VisioProperty.number(evidencePages + sheets.size()));
        document.getLosses().add(new VisioLoss("document", "", "functionalDesign", "MAPPED",
                "Editable functional cards, original source ranges and step links are a proposal for review. "
                + "They add no catalogue elements, relationships or operational acceptance evidence."));
    }

    private void step(FunctionalDesign.Step step) {
        var lines = new ArrayList<String>();
        lines.add(step.id() + " · " + kind(step.kind()) + " · " + step.action());
        var participants = new ArrayList<String>();
        if (step.actor().isBlank()) participants.add(de ? "Akteur offen" : "Actor unspecified");
        else add(participants, de ? "Akteur" : "Actor", step.actor());
        add(participants, de ? "Rolle" : "Role", step.role());
        lines.add(String.join(" · ", participants));
        if (step.object().isBlank() && step.kind() == RequirementDuty.Kind.FUNCTION)
            lines.add(de ? "Gegenstand offen" : "Object unspecified");
        else add(lines, de ? "Gegenstand" : "Object", step.object());
        if (step.follows() != null) add(lines, de ? "Folgt auf Schritt" : "Follows step", step.follows());
        add(lines, de ? "Bedingung" : "Condition", step.condition());
        add(lines, de ? "Eingang" : "Input", step.inputState());
        add(lines, de ? "Ergebnis" : "Output", step.outputState());
        add(lines, de ? "Herkunft" : "Origin", FunctionalDesignSections.origin(step.derivation(), de));
        var fields = new java.util.LinkedHashMap<>(Map.of(
                "stepId", step.id(), "dutyKind", step.kind().name(), "actor", step.actor(),
                "role", step.role(), "action", step.action(), "object", step.object(),
                "inputState", step.inputState(), "outputState", step.outputState(), "condition", step.condition()));
        if (step.follows() != null) fields.put("follows", step.follows());
        stepLinks.put(step.id(), card("STEP", lines, step.source(), fields));
    }

    private void transfer(FunctionalDesign.Transfer transfer) {
        var lines = new ArrayList<String>();
        lines.add(transfer.fromStep() + " → " + transfer.toStep() + " · " + transfer.object());
        add(lines, de ? "Zustand" : "State", transfer.state());
        add(lines, de ? "Referenz" : "Reference", transfer.reference());
        add(lines, de ? "Herkunft" : "Origin", FunctionalDesignSections.origin(transfer.derivation(), de));
        card("TRANSFER", lines, transfer.source(), Map.of(
                "operationalFrom", transfer.fromStep(), "operationalTo", transfer.toStep(),
                "functionalFrom", stepLinks.get(transfer.fromStep()), "functionalTo", stepLinks.get(transfer.toStep()),
                "object", transfer.object(), "transferState", transfer.state(),
                "transferReference", transfer.reference() == null ? "" : transfer.reference()));
    }

    private void criterion(int index, RequirementDuty duty) {
        String state = switch (duty.state()) {
            case OPEN -> de ? "Offen" : "Open";
            case CONDITIONAL -> de ? "Bedingt" : "Conditional";
            case CONFLICT -> de ? "Widersprüchlich" : "Conflicting";
            case DESIGN_SUPPORTED -> de ? "Im Entwurf belegt" : "Supported in design";
        };
        var lines = new ArrayList<String>();
        String description = duty.origin() == RequirementDuty.Origin.SOURCE_CANDIDATE
                ? (de ? "Ungeprüfte Quellstelle" : "Unreviewed source candidate") : kind(duty.kind());
        lines.add((de ? "P" : "C") + index + " · " + description + " · " + state);
        lines.add(duty.span().exactText());
        add(lines, de ? "Bedingung" : "Condition", duty.condition());
        add(lines, de ? "Erforderlicher Nachweis" : "Evidence required", duty.requiredEvidence());
        card("CRITERION", lines, duty.span(), Map.of("criterionId", duty.id(), "dutyKind", duty.kind().name(),
                "origin", duty.origin().name(), "status", duty.state().name(), "actor", duty.actor(),
                "object", duty.object(), "condition", duty.condition(), "requiredEvidence", duty.requiredEvidence()));
    }

    private String kind(RequirementDuty.Kind kind) {
        return switch (kind) {
            case FUNCTION -> de ? "Funktion" : "Function";
            case PROHIBITION -> de ? "Verbot" : "Prohibition";
            case CONSTRAINT -> de ? "Rahmenbedingung" : "Constraint";
            case QUALITY -> de ? "Qualitätsanforderung" : "Quality requirement";
        };
    }

    private static void add(List<String> fields, String label, String value) {
        if (value != null && !value.isBlank()) fields.add(label + ": " + value);
    }

    private void start(String name) {
        chapter = name;
        page = null;
    }

    private void newSheet() {
        if (sheets.size() >= available)
            throw new IllegalArgumentException("Complete Visio functional design exceeds the evidence page budget");
        int number = sheets.size() + 1;
        String name = chapter + " " + number;
        while (used(name)) name += "·";
        page = new VisioPage(Integer.toString(document.getPages().size() + sheets.size()), name);
        page.setEvidencePage(true);
        String prefix = VisioProperty.bool(true).equals(document.getProperties().get("taxonomy.recordedReplay")) ? "DEMO · " : "";
        page.setLegend(new VisioTextBox(prefix + chapter + (de ? "  ·  Zur Prüfung  ·  " : "  ·  For review  ·  ")
                + number, 4.15, 11.05, WIDTH, .4));
        sheets.add(page);
        top = TOP;
    }

    private boolean used(String name) {
        return document.getPages().stream().anyMatch(existing -> existing.getName().equalsIgnoreCase(name));
    }

    /** Keep a card on one sheet if possible. Page continuations never duplicate a semantic step or transfer. */
    private String card(String type, List<String> fields, SourceSpan source, Map<String, String> data) {
        var lines = VisioContextPages.wrap(fields, WIDTH);
        if (source != null) lines.add((de ? "Quelle [" : "Source [") + source.start() + ", " + source.end() + ")");
        String first = null;
        for (int offset = 0; offset < lines.size();) {
            var part = new ArrayList<String>();
            if (first != null) part.add(de ? "Fortsetzung" : "Continued");
            int end = Math.min(lines.size(), offset + MAX_LINES - part.size());
            part.addAll(lines.subList(offset, end));
            if (page == null || top - VisioContextPages.height(part) < .4) newSheet();
            String id = Integer.toString(page.getShapes().size() + 1);
            VisioShape shape = VisioContextPages.text(id, part, .4, top, WIDTH);
            var values = shape.getProperties();
            values.put("taxonomy.functionalCard", VisioProperty.text(first == null ? type : "CONTINUATION"));
            if (first == null) {
                first = "TaxonomyPage." + page.getId() + "/Sheet." + id;
                data.forEach((name, value) -> {
                    if (!value.isBlank()) values.put("taxonomy." + name, VisioProperty.text(value));
                });
                if (source != null) {
                    values.put("taxonomy.sourceStart", VisioProperty.number(source.start()));
                    values.put("taxonomy.sourceEnd", VisioProperty.number(source.end()));
                    values.put("taxonomy.quote", VisioProperty.text(source.exactText()));
                }
            }
            var original = document.getProperties().get("taxonomy.requirementStartPage");
            if (original != null) values.put("taxonomy.evidencePage", original);
            page.getShapes().add(shape);
            top -= shape.getHeight() + .12;
            offset = end;
        }
        return first;
    }
}
