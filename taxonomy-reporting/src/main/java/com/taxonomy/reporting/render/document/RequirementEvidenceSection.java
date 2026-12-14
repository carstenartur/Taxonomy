package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Handoff;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.RequirementNodeAssessment.EvidenceStatus;
import com.taxonomy.dto.SiblingAssessmentReview;
import com.taxonomy.export.GeneratedDiagnosticText;
import com.taxonomy.reporting.api.document.SiblingAssessmentReviewSummary;
import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.springframework.web.util.HtmlUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

/** Common presentation of the recorded, source-bound node evidence in HTML and Word. */
public final class RequirementEvidenceSection {
    public static String sourceProcessStyles(RequirementEvidenceRegister register) {
        if (register == null || register.version() < 7) return "";
        return """
                <style>
                .source-process {padding:1rem clamp(.75rem,3vw,2rem); overflow-wrap:anywhere}
                .source-process ol {padding-inline-start:1.5rem}
                .source-process li {padding:.75rem 0; border-top:1px solid #b8c7d0; break-inside:avoid}
                .source-process li p {margin:.4rem 0}
                .source-process dl {display:grid; grid-template-columns:repeat(auto-fit,minmax(min(100%,10em),1fr)); gap:.4rem 1rem; margin:.6rem 0 0}
                .source-process dt {font-size:.85em; font-weight:600}
                .source-process dd {margin:0}
                </style>
                """;
    }


    private RequirementEvidenceSection() {}

    public static void appendHtml(StringBuilder html,
            Map<String, List<RequirementNodeAssessment>> assessments, Collection<String> reportNodes,
            List<SiblingAssessmentReview> reviews, DecisionReportLabels labels) {
        boolean german = labels.german();
        html.append("<section class=\"report-section requirement-evidence\"><h2>")
                .append(title(german)).append("</h2><p>").append(summary(assessments, reportNodes, german)).append("</p>");
        if (!assessments.isEmpty()) html.append("<p>").append(reviewNotice(german)).append("</p>");
        for (String line : SiblingAssessmentReviewSummary.lines(reviews, german))
            html.append("<p>").append(escape(line)).append("</p>");
        assessments.forEach((code, claims) -> {
            html.append("<h3>").append(escape(code)).append("</h3>");
            for (var claim : claims) {
                html.append("<article data-evidence-status=\"").append(claim.evidenceStatus().name()).append("\">")
                        .append("<p><strong style=\"color:#").append(color(claim.evidenceStatus())).append("\">")
                        .append(label(claim.evidenceStatus(), german)).append("</strong> · ")
                        .append(label(claim.contributionType(), german)).append("</p>");
                if (!claim.requirementQuote().isEmpty()) {
                    html.append("<p><strong>").append(originalQuote(german)).append("</strong></p>")
                            .append("<blockquote style=\"white-space:pre-wrap;overflow-wrap:anywhere\">")
                            .append(escape(claim.requirementQuote())).append("</blockquote>");
                }
                html.append("<dl>");
                fields(claim, german, (name, value) -> html.append("<dt>").append(name)
                        .append("</dt><dd style=\"white-space:pre-wrap;overflow-wrap:anywhere\">")
                        .append(escape(value)).append("</dd>"));
                html.append("</dl></article>");
            }
        });
        html.append("</section>");
    }

    public static void writeWord(WordDocumentWriter writer,
            Map<String, List<RequirementNodeAssessment>> assessments, Collection<String> reportNodes,
            List<SiblingAssessmentReview> reviews, DecisionReportLabels labels) {
        boolean german = labels.german();
        var quoteIds = new LinkedHashMap<String, String>();
        writer.heading(title(german), 1, null);
        writer.paragraph(summary(assessments, reportNodes, german));
        if (!assessments.isEmpty()) writer.paragraph(reviewNotice(german));
        SiblingAssessmentReviewSummary.lines(reviews, german).forEach(writer::paragraph);
        assessments.forEach((code, claims) -> {
            writer.heading(code, 2, null);
            for (var claim : claims) {
                var paragraphs = new ArrayList<XWPFParagraph>();
                var status = writer.paragraph(label(claim.evidenceStatus(), german));
                paragraphs.add(status);
                status.getRuns().getFirst().setBold(true);
                status.getRuns().getFirst().setColor(color(claim.evidenceStatus()));
                var contribution = status.createRun();
                contribution.setFontSize(10);
                contribution.setText(" · " + label(claim.contributionType(), german));
                if (!claim.requirementQuote().isEmpty()) {
                    String quote = claim.requirementQuote();
                    String id = quoteIds.get(quote);
                    if (quote.length() < 60) {
                        paragraphs.add(writer.paragraph(originalQuote(german)));
                        paragraphs.add(writer.paragraph(quote));
                    } else if (id == null) {
                        id = "Q" + (quoteIds.size() + 1);
                        quoteIds.put(quote, id);
                        var original = writer.paragraph(originalQuote(german) + " " + id);
                        writer.bookmark(original, "claim_quote_" + id);
                        paragraphs.add(original);
                        paragraphs.add(writer.paragraph(quote));
                    } else {
                        var reference = writer.paragraph("");
                        writer.link(reference, "claim_quote_" + id, originalQuote(german) + " " + id);
                        paragraphs.add(reference);
                    }
                }
                fields(claim, german, (name, value) -> paragraphs.add(writer.paragraph(name + ": " + value)));
                // Keep the claim together and allow a page break before the next claim.
                paragraphs.subList(0, paragraphs.size() - 1).forEach(paragraph -> paragraph.setKeepNext(true));
            }
        });
    }

    public static List<String> overview(RequirementEvidenceRegister register, boolean de) {
        if (register == null) return List.of(de ? "Passagenübersicht für diesen Stand nicht aufgezeichnet."
                : "Passage overview was not recorded for this revision.");
        var summary = register.getOverview();
        var textCoverage = register.getTextPassageCoverage();
        var lines = new ArrayList<String>();
        dutySummary(lines, register, de);
        branchSummary(lines, register, de);
        if (!register.externalHandoffs().isEmpty())
            lines.add(de ? "Übergaben an externe Empfänger" : "Handoffs to external recipients");
        for (var entry : register.externalHandoffs()) {
            String status = switch (entry.state()) {
                case VERIFIED_DESIGN -> de ? "Im Entwurf bestätigt" : "Verified in the design";
                case OPEN -> de ? "Prüfung offen" : "Review open";
                case REJECTED -> de ? "Im Entwurf verworfen" : "Rejected in design review";
            };
            lines.add(status + " · " + entry.sourceId() + " · " + entry.goalQuote());
            if (!entry.recipientQuote().isBlank())
                lines.add((de ? "Empfänger laut Anforderung · " : "Recipient in the requirement · ") + entry.recipientQuote());
            if (!entry.condition().isBlank())
                lines.add((de ? "Bedingung · " : "Condition · ") + entry.condition());
            lines.add(entry.inputState() + " → " + entry.outputState());
            if (!entry.rationale().isBlank()) lines.add(entry.rationale());
        }
        lines.add((de ? "Quellstand " : "Source revision ") + register.sourceSha256().substring(0, 12));
        lines.add((de ? "%d von %d Passagen mit Belegen im betrachteten Umfang · %d ohne zugeordneten Beleg · %d nicht zuordenbare Belege"
                : "%d of %d passages with evidence in scope · %d without attributed evidence · %d unattributable records")
                .formatted(textCoverage.withEvidence(), textCoverage.passages(), textCoverage.unvisited(), summary.unattributable()));
        var states = new ArrayList<String>();
        for (var state : RequirementEvidenceRegister.State.values()) {
            int count = summary.passagesByState().getOrDefault(state, 0);
            if (count > 0) states.add(label(state, de) + " " + count);
        }
        if (!states.isEmpty()) lines.add(String.join(" · ", states));
        lines.add((de ? "Zugeordnete modellgeprüfte Beziehungsbelege: " : "Attributed model-verified relationship witnesses: ")
                + summary.modelVerifiedWitnesses());
        lines.add(de ? "Die Abdeckung zählt Textpassagen mit Inhalt. Mehrere Belege für dieselbe Passage zählen einmal. Funktionale Erfüllung und fachliche Abnahme wurden hier nicht bewertet."
                : "Coverage counts nonblank source passages. Multiple records for the same passage count once. Functional fulfilment and acceptance were not assessed here.");
        for (int i : summary.priorities()) {
            var w = register.witnesses().get(i);
            String location = w.location().passage() == null ? (de ? "Ohne eindeutige Passage" : "No unique passage")
                    : "Passage " + (w.location().passage() + 1);
            var fields = new ArrayList<>(List.of(location, label(w.state(), de), excerpt(w.nodeCode())));
            if (w.relationType() != null) fields.add(excerpt(w.relationType()));
            if (w.necessity() != null) fields.add(label(RequirementNodeAssessment.Necessity.valueOf(w.necessity()), de));
            if (w.scope() != null) fields.add(label(RequirementNodeAssessment.Scope.valueOf(w.scope()), de));
            if (!w.condition().isBlank()) fields.add(excerpt(w.condition()));
            if (!w.quote().isEmpty()) fields.add("“" + excerpt(w.quote()) + "”");
            if (w.interpretation() != null && !w.interpretation().isBlank()) fields.add(excerpt(w.interpretation()));
            if (w.question() != null && !w.question().isBlank()) fields.add(excerpt(w.question()));
            if (w.questionOwner() != null) fields.add(label(w.questionOwner(), de));
            lines.add(String.join(" · ", fields));
        }
        if (!register.stopReason().isBlank()) lines.add((de ? "Aufgezeichneter Stoppgrund: " : "Recorded stop reason: ") + excerpt(GeneratedDiagnosticText.display(register.stopReason(), de)));
        lines.add((de ? "Weitere offene Punkte: %d. Alle Passagen und Belege stehen im JSON-Bericht."
                : "Additional open issues: %d. The JSON report lists every passage and evidence record.").formatted(summary.omittedIssues()));
        return List.copyOf(lines);
    }

    private record DecisionScope(String goal, String actor, String object, Handoff.Branch guard) {}

    /** Witness ordinals come from the already scoped register in this report. */
    private static void branchSummary(List<String> lines, RequirementEvidenceRegister register, boolean de) {
        var groups = new LinkedHashMap<DecisionScope, List<String>>();
        for (int i = 0; i < register.witnesses().size(); i++) {
            var witness = register.witnesses().get(i);
            var handoff = witness.confirmedHandoff();
            if (handoff == null || handoff.branch() == null) continue;
            var scope = new DecisionScope(handoff.goalQuote(), handoff.actorQuote(), handoff.objectQuote(), handoff.branch());
            String position = switch (handoff.position()) {
                case START -> de ? "Startschritt" : "Start step";
                case INTERMEDIATE -> de ? "Zwischenschritt" : "Intermediate step";
                case END -> de ? "Endschritt" : "End step";
            };
            boolean outgoing = handoff.transfer() == Direction.OUTGOING;
            String from = outgoing ? witness.nodeCode() : handoff.peerId();
            String to = outgoing ? handoff.peerId() : witness.nodeCode();
            groups.computeIfAbsent(scope, unused -> new ArrayList<>()).add(String.join(" · ", "#" + (i + 1),
                    position, from + " → " + to, (de ? "Zustandswechsel " : "State change ")
                            + handoff.inputState() + " → " + handoff.outputState()));
        }
        if (!groups.isEmpty()) lines.add(de ? "Geprüfte Einzelübergaben je Entscheidungsausgang. Die Nummern verweisen auf Belege im Umfang dieses Berichts."
                : "Verified individual handoffs by decision outcome. Numbers identify evidence records in this report’s scope.");
        groups.forEach((scope, records) -> {
            var guard = scope.guard();
            String polarity = guard.holds() ? (de ? "Trifft zu" : "Applies") : (de ? "Trifft nicht zu" : "Does not apply");
            lines.add(String.join(" · ", scope.goal(), scope.actor(), scope.object(), polarity, guard.propositionQuote(),
                    guard.conditionQuote()));
            lines.addAll(records);
        });
    }

    private static String dutyState(RequirementDuty.State state, boolean de) {
        return switch (state) {
            case OPEN -> de ? "Offen" : "Open";
            case CONDITIONAL -> de ? "Bedingt" : "Conditional";
            case CONFLICT -> de ? "Widersprüchliche Belege" : "Conflicting evidence";
            case DESIGN_SUPPORTED -> de ? "Im Entwurf belegt" : "Supported in the design";
        };
    }

    private static void dutySummary(List<String> lines, RequirementEvidenceRegister register, boolean de) {
        if (!"PARTIAL".equals(register.getExtractionStatus())) return;
        var duties = register.duties().stream().filter(duty -> duty.origin() == RequirementDuty.Origin.MODEL).toList();
        var candidates = register.duties().stream().filter(duty -> duty.origin() == RequirementDuty.Origin.SOURCE_CANDIDATE).toList();
        lines.add(de ? "Einzelne Pflichten der Anforderung · Die Liste kann unvollständig sein."
                : "Requirement duties · The inventory may be incomplete.");
        if (!candidates.isEmpty()) {
            lines.add((de ? "Zur Pflichtenerfassung vorgemerkte Textstellen: " : "Passages flagged for duty identification: ")
                    + candidates.size());
            if (candidates.size() == 1) lines.add(excerpt(candidates.getFirst().span().exactText()));
        }
        if (register.duties().isEmpty()) {
            lines.add(de ? "Originaltext auf noch zu erfassende Pflichten prüfen." : "Review the source for duties that still need recording.");
            return;
        }
        if (duties.isEmpty()) return;
        var counts = duties.stream().collect(Collectors.groupingBy(RequirementDuty::state, Collectors.counting()));
        long sourceOccurrences = duties.stream().map(RequirementDuty::span).distinct().count();
        if (sourceOccurrences < duties.size())
            lines.add((de ? "Verschiedene Originalstellen " : "Distinct source occurrences ") + sourceOccurrences
                    + (de ? " · Einträge zu diesen Stellen " : " · Entries across those occurrences ") + duties.size());
        var summary = new ArrayList<String>();
        RequirementDuty next = null;
        for (var state : List.of(RequirementDuty.State.CONFLICT, RequirementDuty.State.OPEN,
                RequirementDuty.State.CONDITIONAL, RequirementDuty.State.DESIGN_SUPPORTED)) {
            if (counts.containsKey(state)) {
                summary.add(dutyState(state, de) + " " + counts.get(state));
                if (next == null && state != RequirementDuty.State.DESIGN_SUPPORTED)
                    next = duties.stream().filter(duty -> duty.state() == state).findFirst().orElseThrow();
            }
        }
        lines.add(String.join(" · ", summary));
        if (next != null) {
            lines.add((de ? "Als Nächstes prüfen · " : "Next duty to review · ") + excerpt(next.span().exactText()));
            if (next.state() == RequirementDuty.State.CONFLICT) lines.add(de ? "Widersprüchliche Belege klären." : "Resolve conflicting evidence.");
            if (next.state() == RequirementDuty.State.CONDITIONAL) lines.add(de ? "Bedingungen prüfen." : "Check conditions.");
            next.witnessIndices().stream().map(register.witnesses()::get).filter(w -> !w.question().isBlank()).findFirst()
                    .ifPresent(w -> lines.add((w.questionOwner() == null ? "" : label(w.questionOwner(), de) + " · ") + w.question()));
            if (!next.requiredEvidence().isEmpty()) lines.add((de ? "Vorgeschlagener Nachweis · " : "Proposed verification · ") + next.requiredEvidence());
        }
    }

    static List<String> dutyInventory(RequirementEvidenceRegister register, boolean de) {
        if (register == null || register.duties().isEmpty()) return List.of();
        return register.duties().stream().map(duty -> {
            var fields = new ArrayList<String>();
            if (duty.origin() == RequirementDuty.Origin.SOURCE_CANDIDATE) {
                fields.add(de ? "Zur Pflichtenerfassung vorgemerkte Textstelle" : "Passage flagged for duty identification");
            } else {
                fields.add(dutyState(duty.state(), de));
                fields.add(de ? "Modellinterpretation" : "Model interpretation");
            }
            fields.add("[" + duty.span().start() + ", " + duty.span().end() + ") “" + duty.span().exactText() + "”");
            if (!duty.actor().isEmpty()) fields.add((de ? "Akteur · " : "Actor · ") + duty.actor());
            if (!duty.object().isEmpty()) fields.add((de ? "Fachliches Objekt · " : "Business object · ") + duty.object());
            if (!duty.condition().isEmpty()) fields.add((de ? "Bedingung · " : "Condition · ") + duty.condition());
            if (!duty.requiredEvidence().isEmpty()) fields.add((de ? "Vorgeschlagener Nachweis · " : "Proposed verification · ") + duty.requiredEvidence());
            for (int index : duty.witnessIndices()) {
                var witness = register.witnesses().get(index);
                if (witness.duty() != null && !duty.requiredEvidence().equals(witness.duty().requiredEvidence()))
                    fields.add((de ? "Vorgeschlagener Nachweis · " : "Proposed verification · ") + witness.duty().requiredEvidence());
                var handoff = witness.confirmedHandoff();
                if (handoff != null) {
                    fields.add(handoff.inputState() + " → " + handoff.outputState());
                    if (!witness.condition().isEmpty()) fields.add((de ? "Bedingung · " : "Condition · ") + witness.condition());
                    if (handoff.branch() != null) {
                        String decision = handoff.branch().holds() ? (de ? "Trifft zu" : "Applies") : (de ? "Trifft nicht zu" : "Does not apply");
                        fields.add(decision + " · " + handoff.branch().propositionQuote());
                    }
                }
                fields.add(witness.nodeCode() + (witness.counterparts().isEmpty() ? "" : " · " + witness.relationType()
                        + " · " + String.join(", ", witness.counterparts())) + " · " + witness.interpretation());
            }
            return String.join(" · ", fields);
        }).toList();
    }

    private static String excerpt(String value) {
        return value.codePointCount(0, value.length()) > 180 ? value.substring(0, value.offsetByCodePoints(0, 180)) + "…" : value;
    }

    public static void overviewHtml(StringBuilder html, RequirementEvidenceRegister register, boolean de, boolean hasInventory) {
        html.append("<section class=\"source-passage-overview\"><h2>").append(de ? "Belege nach Quellpassage" : "Evidence by source passage").append("</h2>");
        OutcomeEvidenceSection.html(html, register, de, hasInventory);
        overview(register, de).forEach(line -> html.append("<p>").append(escape(line)).append("</p>"));
        if (hasInventory) priorityPassages(register).forEach(i -> html.append("<a href=\"#source_passage_").append(i)
                .append("\">").append(de ? "Passage öffnen " : "Open passage ").append(i + 1).append("</a> "));
        html.append("</section>");
        FragmentEvidenceSection.html(html, register, de);
    }

    private static List<Integer> priorityPassages(RequirementEvidenceRegister register) {
        return register == null ? List.of() : register.getOverview().priorities().stream()
                .map(i -> register.witnesses().get(i).location().passage()).filter(java.util.Objects::nonNull).distinct().toList();
    }

    public static void overviewWord(WordDocumentWriter writer, RequirementEvidenceRegister register, boolean de, boolean hasInventory) {
        writer.heading(de ? "Belege nach Quellpassage" : "Evidence by source passage", 1, null);
        OutcomeEvidenceSection.word(writer, register, de, hasInventory);
        overview(register, de).forEach(writer::paragraph);
        if (hasInventory) priorityPassages(register).forEach(i -> writer.link(writer.paragraph(""), "source_passage_" + i,
                (de ? "Passage öffnen " : "Open passage ") + (i + 1)));
        FragmentEvidenceSection.word(writer, register, de);
    }

    /** The optional evidence appendix contains every occurrence and witness in report scope. */
    private static void inventory(RequirementEvidenceRegister register, boolean de, BiConsumer<Integer, String> line) {
        for (int i = 0; i < register.passages().size(); i++) {
            var p = register.passages().get(i).span();
            line.accept(i, "Passage " + (i + 1) + " [" + p.start() + ", " + p.end() + ") · " + p.exactText());
        }
        for (var w : register.witnesses()) {
            var fields = new ArrayList<String>();
            fields.add(label(w.kind(), de));
            fields.add(w.nodeCode());
            if (w.direction() != null) fields.add(label(w.direction(), de));
            if (w.relationType() != null) fields.add(w.relationType());
            fields.addAll(w.counterparts());
            fields.add(label(w.state(), de));
            var position = w.location();
            fields.add(position.passage() == null ? label(position.attribution(), de) : "Passage " + (position.passage() + 1));
            if (position.start() != null) fields.add("[" + position.start() + ", " + position.end() + ")");
            if (!w.quote().isEmpty()) fields.add("“" + w.quote() + "”");
            if (w.necessity() != null) fields.add(label(RequirementNodeAssessment.Necessity.valueOf(w.necessity()), de));
            if (w.scope() != null) fields.add(label(RequirementNodeAssessment.Scope.valueOf(w.scope()), de));
            if (!w.condition().isBlank()) fields.add(w.condition());
            for (var c : w.catalogueConditions()) {
                fields.add((de ? "Katalogbedingung " : "Catalogue condition ") + c.hypothesisId());
                if (c.preparationId() != null) fields.add(c.preparationId());
                fields.add(c.condition());
                fields.add(de ? "Erfüllt" : "Satisfied");
                fields.add("“" + c.requirementQuote() + "”");
                var loc = c.location();
                fields.add(loc.start() == null ? label(loc.attribution(), de) : "[" + loc.start() + ", " + loc.end() + ")");
                fields.add(c.rationale());
            }
            if (!w.interpretation().isBlank()) fields.add(w.interpretation());
            if (!w.question().isBlank()) fields.add(w.question());
            if (w.questionOwner() != null) fields.add(label(w.questionOwner(), de));
            line.accept(null, String.join(" · ", fields));
        }
    }

    public static void inventoryHtml(StringBuilder html, RequirementEvidenceRegister register, boolean de) {
        inventoryHtml(html, register, de, null);
    }

    public static void inventoryHtml(StringBuilder html, RequirementEvidenceRegister register, boolean de, ReportGlossary glossary) {
        if (register == null) return;
        html.append("<details><summary>").append(de ? "Alle Passagen und Belege" : "All passages and evidence").append("</summary>");
        dutyInventory(register, de).forEach(line -> html.append("<p>").append(escape(line)).append("</p>"));
        inventory(register, de, (i, line) -> html.append(i == null ? "<p" : "<p id=\"source_passage_" + i + "\"").append(" style=\"white-space:pre-wrap;overflow-wrap:anywhere\">")
                .append(escape(line)).append(i == null || glossary == null ? "" : glossary.htmlPassage(i)).append("</p>"));
        html.append("</details>");
    }

    public static void inventoryWord(WordDocumentWriter writer, RequirementEvidenceRegister register, boolean de) {
        inventoryWord(writer, register, de, new WordEvidenceTexts());
    }

    public static void inventoryWord(WordDocumentWriter writer, RequirementEvidenceRegister register, boolean de,
            WordEvidenceTexts texts) {
        inventoryWord(writer, register, de, texts, null);
    }

    public static void inventoryWord(WordDocumentWriter writer, RequirementEvidenceRegister register, boolean de,
                                     WordEvidenceTexts texts, ReportGlossary glossary) {
        if (register == null) return;
        writer.heading(de ? "Alle Passagen und Belege" : "All passages and evidence", 2, null);
        dutyInventory(register, de).forEach(writer::paragraph);
        var priorities = new java.util.HashSet<>(priorityPassages(register));
        OutcomeEvidenceSection.referencedPassages(register).forEach(priorities::add);
        for (int i = 0; i < register.passages().size(); i++) {
            var span = register.passages().get(i).span();
            var paragraph = writer.paragraph("Passage " + (i + 1) + " [" + span.start() + ", " + span.end() + ") · " + span.exactText());
            paragraph.setSpacingAfter(20);
            if (glossary != null) glossary.wordPassage(writer, paragraph, i);
            if (priorities.contains(i)) writer.bookmark(paragraph, "source_passage_" + i);
        }
        new WordWitnessInventory(writer, texts, de).write(register.witnesses());
        texts.complete(writer);
    }

    private static String title(boolean german) {
        return german ? "Anforderungsbeiträge und Beleglage" : "Requirement contributions and evidence";
    }

    private static String summary(Map<String, List<RequirementNodeAssessment>> assessments,
            Collection<String> reportNodes, boolean german) {
        if (assessments.isEmpty())
            return german ? "Für einzelne Katalogknoten wurden keine Anforderungsnachweise erfasst."
                    : "No requirement evidence was recorded for individual catalogue nodes.";
        long withoutEvidence = reportNodes.stream().distinct().filter(code -> !assessments.containsKey(code)).count();
        return german ? "Knoten mit erfassten Nachweisen: " + assessments.size() + " · Ohne erfassten Anforderungsnachweis: " + withoutEvidence
                : "Nodes with recorded evidence: " + assessments.size() + " · Without recorded requirement evidence: " + withoutEvidence;
    }

    private static String reviewNotice(boolean german) {
        return german ? "KI-Interpretationen zur fachlichen Prüfung. Die Übernahme in die Architektur erfordert eine separate Prüfung."
                : "AI interpretations for review. Adoption into the architecture requires a separate review.";
    }

    private static String originalQuote(boolean german) {
        return german ? "Originalpassage" : "Original passage";
    }

    private static void fields(RequirementNodeAssessment claim, boolean de, BiConsumer<String, String> show) {
        show.accept(de ? "Gegenstandsarten" : "Subject kinds", labels(claim.subjectKinds(), de));
        show.accept(de ? "Anforderungsarten" : "Requirement kinds", labels(claim.requirementKinds(), de));
        show.accept(de ? "Belegart" : "Evidence basis", label(claim.evidenceBasis(), de));
        show.accept(de ? "Verbindlichkeit" : "Necessity", label(claim.necessity(), de));
        show.accept(de ? "Geltungsbereich" : "Scope", label(claim.scope(), de));
        if (!claim.condition().isBlank()) show.accept(de ? "Bedingung" : "Condition", claim.condition());
        show.accept("Interpretation", claim.rationale());
        if (!claim.question().isBlank()) show.accept(de ? "Offene Frage" : "Open question", claim.question());
    }

    private static String color(EvidenceStatus status) {
        return switch (status) {
            case SUPPORTED -> "166534";
            case UNRESOLVED -> "92400E";
            case CONFLICT -> "991B1B";
            case NOT_APPLICABLE, OUT_OF_SCOPE -> "475569";
        };
    }

    private static String labels(List<? extends Enum<?>> values, boolean german) {
        return values.stream().map(value -> label(value, german)).collect(Collectors.joining(", "));
    }

    public static String label(Enum<?> value, boolean german) {
        String[] words = switch (value.name()) {
            case "NODE_ASSESSMENT" -> new String[]{"Node assessment", "Knotenbeurteilung"};
            case "SOURCE_CONTRIBUTION" -> new String[]{"Source contribution", "Quellbeitrag"};
            case "VERIFIED_RELATION" -> new String[]{"Model-verified relationship", "Modellgeprüfte Beziehung"};
            case "OPEN_RELATION" -> new String[]{"Pending catalogue relationship review", "Offene Beziehungsprüfung im Katalog"};
            case "INCOMING" -> new String[]{"Incoming", "Eingehend"};
            case "OUTGOING" -> new String[]{"Outgoing", "Ausgehend"};
            case "NO_QUOTE" -> new String[]{"No recorded quote", "Kein Zitat aufgezeichnet"};
            case "UNMATCHED" -> new String[]{"No exact match", "Keine exakte Fundstelle"};
            case "REPEATED" -> new String[]{"Repeated quote", "Mehrfach vorkommendes Zitat"};
            case "MULTIPLE_PASSAGES" -> new String[]{"Cross-passage quote", "Passagenübergreifendes Zitat"};
            case "OTHER_SOURCE" -> new String[]{"Different source revision", "Anderer Quellstand"};
            case "CONDITIONAL" -> new String[]{"Conditional", "Bedingt"};
            case "ARCHITECTURE" -> new String[]{"Architecture", "Architektur"};
            case "REQUIREMENT_AUTHOR" -> new String[]{"Requirement author", "Anforderungsautor"};
            case "PRODUCT" -> new String[]{"Product", "Produkt"};
            case "SERVICE" -> new String[]{"Service", "Dienstleistung"};
            case "PROCESS" -> new String[]{"Process", "Prozess"};
            case "INFORMATION" -> new String[]{"Information", "Information"};
            case "ROLE" -> new String[]{"Role", "Rolle"};
            case "CAPABILITY" -> new String[]{"Capability", "Fähigkeit"};
            case "FUNCTIONAL" -> new String[]{"Functional", "Funktional"};
            case "QUALITY" -> new String[]{"Quality", "Qualität"};
            case "CONSTRAINT" -> new String[]{"Constraint", "Randbedingung"};
            case "ORGANIZATIONAL" -> new String[]{"Organizational", "Organisatorisch"};
            case "CONTEXT" -> new String[]{"Context", "Kontext"};
            case "GOAL" -> new String[]{"Goal", "Ziel"};
            case "DIRECT_SUBJECT" -> new String[]{"Direct subject", "Direkter Gegenstand"};
            case "PROVIDES" -> new String[]{"Provides", "Stellt bereit"};
            case "SUPPORTS" -> new String[]{"Supports", "Unterstützt"};
            case "REQUIRES" -> new String[]{"Requires", "Setzt voraus"};
            case "CONSTRAINS" -> new String[]{"Constrains", "Schränkt ein"};
            case "UNDETERMINED" -> new String[]{"Undetermined", "Unbestimmt"};
            case "SUPPORTED" -> new String[]{"Supported", "Belegt"};
            case "UNRESOLVED" -> new String[]{"Clarification needed", "Klärung erforderlich"};
            case "CONFLICT" -> new String[]{"Conflicting evidence", "Widersprüchliche Belege"};
            case "NOT_APPLICABLE" -> new String[]{"Not applicable", "Nicht anwendbar"};
            case "OUT_OF_SCOPE" -> new String[]{"Outside the considered scope", "Außerhalb des betrachteten Umfangs"};
            case "EXPLICIT" -> new String[]{"Explicit source", "Explizite Quelle"};
            case "INFERRED" -> new String[]{"Inferred from source", "Aus Quelle abgeleitet"};
            case "UNSPECIFIED" -> new String[]{"Unspecified", "Nicht angegeben"};
            case "REQUIRED" -> new String[]{"Required", "Erforderlich"};
            case "OPTIONAL" -> new String[]{"Optional", "Optional"};
            case "ALTERNATIVE" -> new String[]{"Alternative", "Alternative"};
            case "DELIVERY" -> new String[]{"Requested delivery", "Geforderter Leistungsumfang"};
            case "EXISTING_ENVIRONMENT" -> new String[]{"Existing environment", "Bestehende Umgebung"};
            case "EXCLUDED" -> new String[]{"Excluded", "Ausgeschlossen"};
            default -> throw new IllegalArgumentException("Unknown requirement evidence label: " + value);
        };
        return words[german ? 1 : 0];
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }
}
