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

    void write(List<Witness> witnesses) {
        Map<Quote, Map<Classification, Map<Finding, List<String>>>> groups = new LinkedHashMap<>();
        for (int i = 0; i < witnesses.size(); i++) {
            var w = witnesses.get(i);
            var endpoint = new ArrayList<>(List.of("#" + (i + 1), w.nodeCode()));
            if (w.direction() != null) endpoint.add(label(w.direction()));
            if (w.relationType() != null) endpoint.add(w.relationType());
            endpoint.addAll(w.counterparts());
            groups.computeIfAbsent(new Quote(w.quote(), w.location()), ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(new Classification(w), ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(new Finding(w), ignored -> new ArrayList<>()).add(String.join(" ", endpoint));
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

    private void finding(Finding finding, List<String> witnesses) {
        var paragraph = writer.paragraph(String.join(" / ", witnesses));
        paragraph.setSpacingAfter(20);
        paragraph.getRuns().getFirst().setBold(true);
        field(paragraph, german ? "Bedingung" : "Condition", finding.condition());
        field(paragraph, "Interpretation", finding.interpretation());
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
