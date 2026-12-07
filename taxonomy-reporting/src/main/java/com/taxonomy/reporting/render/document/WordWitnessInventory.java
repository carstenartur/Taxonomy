package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.QuestionOwner;
import com.taxonomy.dto.RequirementEvidenceRegister.*;
import com.taxonomy.dto.RequirementNodeAssessment;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A printed index by quotation and exact attribution. Every captured witness keeps its own ordinal and endpoints. */
final class WordWitnessInventory {
    private final WordDocumentWriter writer;
    private final WordEvidenceTexts texts;
    private final boolean german;

    WordWitnessInventory(WordDocumentWriter writer, WordEvidenceTexts texts, boolean german) {
        this.writer = writer;
        this.texts = texts;
        this.german = german;
    }

    private record Quote(String text, Location location) {}
    private record Classification(Kind kind, State state, String necessity, String scope) {
        Classification(Witness w) {
            this(w.kind(), w.state(), w.necessity(), w.scope());
        }
    }
    private record Finding(String condition, String interpretation, String question,
            QuestionOwner owner, List<CatalogueCondition> catalogue) {
        Finding(Witness w) {
            this(w.condition(), w.interpretation(), w.question(),
                    w.questionOwner(), w.catalogueConditions());
        }
    }
    private record Endpoint(String nodeCode, String subject, List<String> counterparts, int ordinal) {
        String full() {
            return "#" + ordinal + " " + subject + (counterparts.isEmpty() ? "" : " " + String.join(" ", counterparts));
        }
        String targets() {
            return "#" + ordinal + " " + nodeCode
                    + (counterparts.isEmpty() ? "" : " " + String.join(", ", counterparts));
        }
    }

    void write(List<Witness> witnesses) {
        Map<Quote, Map<Classification, Map<Finding, List<Endpoint>>>> groups = new LinkedHashMap<>();
        for (int i = 0; i < witnesses.size(); i++) {
            var w = witnesses.get(i);
            var endpoint = new ArrayList<>(List.of(w.nodeCode()));
            if (w.direction() != null) endpoint.add(label(w.direction()));
            if (w.relationType() != null) endpoint.add(german
                    ? com.taxonomy.export.DiagramPresentation.relationshipLabel(w.relationType(), true) : w.relationType());
            groups.computeIfAbsent(new Quote(w.quote(), w.location()), ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(new Classification(w), ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(new Finding(w), ignored -> new ArrayList<>())
                    .add(new Endpoint(w.nodeCode(), String.join(" ", endpoint), w.counterparts(), i + 1));
        }
        if (!groups.isEmpty()) writer.paragraph(german
                ? "Die Nummern entsprechen den Belegen im JSON-Bericht. T-Verweise führen zum identischen Wortlaut im Dokument."
                : "Numbers identify evidence records in the JSON report. T references link to the identical wording in this document.");
        groups.forEach((quote, classifications) -> {
            var header = writer.paragraph(location(quote.location()));
            header.setKeepNext(true);
            header.setSpacingBefore(80);
            header.getRuns().getFirst().setBold(true);
            if (!quote.text().isEmpty()) {
                WordEvidenceTexts.text(header, " · “" + quote.text() + "”");
            }
            classifications.forEach((category, findings) -> {
                var fields = new ArrayList<>(List.of(label(category.kind()), label(category.state())));
                if (category.necessity() != null) fields.add(label(RequirementNodeAssessment.Necessity.valueOf(category.necessity())));
                if (category.scope() != null) fields.add(label(RequirementNodeAssessment.Scope.valueOf(category.scope())));
                var subheading = writer.paragraph(String.join(" · ", fields));
                subheading.setKeepNext(true);
                subheading.setSpacingAfter(20);
                subheading.getRuns().getFirst().setBold(true);
                findings.forEach(this::finding);
            });
        });
    }

    private void finding(Finding finding, List<Endpoint> witnesses) {
        XWPFParagraph paragraph;
        if (witnesses.size() <= 4) {
            paragraph = writer.paragraph(String.join(" / ", witnesses.stream().map(Endpoint::full).toList()));
        } else {
            Map<String, List<String>> bySubject = new LinkedHashMap<>();
            witnesses.forEach(w -> bySubject.computeIfAbsent(w.subject(), ignored -> new ArrayList<>()).add(w.targets()));
            paragraph = writer.paragraph(german ? witnesses.size() + " Belege im Register" : witnesses.size() + " evidence records");
            paragraph.setKeepNext(true);
            bySubject.forEach((subject, targets) -> {
                var heading = writer.paragraph(subject);
                heading.getRuns().getFirst().setBold(true);
                heading.setKeepNext(true);
                for (int i = 0; i < targets.size(); i += 4) {
                    var line = writer.paragraph(String.join("   ·   ", targets.subList(i, Math.min(i + 4, targets.size()))));
                    line.setSpacingAfter(25);
                }
            });
        }
        paragraph.setSpacingAfter(20);
        paragraph.getRuns().getFirst().setBold(true);
        field(paragraph, german ? "Bedingung" : "Condition", finding.condition());
        String explanation = finding.interpretation();
        if ("TOTAL_CALL_BUDGET".equals(explanation)) {
            explanation = german ? "Das Gesamtbudget für die Prüfung von Beziehungen ist ausgeschöpft."
                    : "The total budget for relationship assessments has been reached.";
        }
        field(paragraph, "Interpretation", explanation);
        field(paragraph, german ? "Frage" : "Question", finding.question());
        if (finding.owner() != null) WordEvidenceTexts.text(paragraph, " · " + label(finding.owner()));
        for (var c : finding.catalogue()) {
            var condition = writer.paragraph((german ? "Katalogbedingung " : "Catalogue condition ") + c.hypothesisId()
                    + " #" + (c.conditionIndex() + 1) + (c.preparationId() == null ? "" : " · " + c.preparationId())
                    + " · " + (german ? "Erfüllt" : "Satisfied") + " · " + location(c.location()));
            condition.setSpacingAfter(20);
            field(condition, german ? "Bedingung" : "Condition", c.condition());
            field(condition, german ? "Originalpassage" : "Original passage", c.requirementQuote());
            field(condition, german ? "Begründung" : "Rationale", c.rationale());
        }
    }

    private void field(XWPFParagraph paragraph, String name, String value) {
        if (value.isBlank()) return;
        WordEvidenceTexts.text(paragraph, " · " + name + ": ");
        texts.append(writer, paragraph, value);
    }

    private String location(Location location) {
        String attribution = location.passage() == null ? label(location.attribution()) : "Passage " + (location.passage() + 1);
        return location.start() == null ? attribution : attribution + " [" + location.start() + ", " + location.end() + ")";
    }

    private String label(Enum<?> value) {
        return RequirementEvidenceSection.label(value, german);
    }
}
