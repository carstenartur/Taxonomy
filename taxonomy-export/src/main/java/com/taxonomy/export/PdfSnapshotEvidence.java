package com.taxonomy.export;

import com.taxonomy.diagram.DiagramSceneEdge;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.RelationSearchModel;
import com.taxonomy.dto.RelationSearchModel.Contribution;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Edge;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.dto.RequirementRelationshipView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Human-readable PDF evidence. Quoted wording, identifiers and authored notes remain attributable. */
final class PdfSnapshotEvidence {
    record Item(String label, String text, boolean quotation) { }

    private static final String SOURCE_ONLY = "SOURCE_ONLY: quoted requirement contribution proposal; no verified required relationship is implied. ";
    private static final String PROPOSALS = "Requirement-scoped contribution proposals: ";
    private static final Pattern GENERATED_CODE = Pattern.compile("^(?:RELATION_SEARCH_PARTIAL|ROOT_SOURCE_UNRESOLVED|SOURCE_LIMIT|SOURCE_ONLY|GENERIC_RELATION_CONTEXT|DECISIONS_PENDING|NODE_LIMIT|RELATION_PROFILE):\\s*");
    private static final Pattern UNRESOLVED_SOURCE = Pattern.compile("^(?:(?:Hinweis aus der Kandidatenprüfung|Candidate review warning): )?SOURCE_UNRESOLVED ([^\\s:]+):\\s*(.+)$", Pattern.DOTALL);
    private static final Pattern SEARCH_BUDGET = Pattern.compile(
            "RELATION_SEARCH_PARTIAL: (\\d+)/(\\d+) evaluation attempts; (\\d+) unfinished search batches\\. "
                    + "(\\d+) unassessed sources; (\\d+) pending and (\\d+) unresolved source/target searches\\.");
    private static final Pattern SOURCE_LIMIT = Pattern.compile("SOURCE_LIMIT: (\\d+) sources remain unassessed\\.");

    private PdfSnapshotEvidence() { }

    static String type(String type, DiagramLanguage lang) {
        if (type == null || type.isBlank()) return lang.text("Unclassified", "Ohne Zuordnung");
        String name = switch (type) {
            case "BP", "Process", "BusinessProcess" -> "Business Processes";
            case "IP", "InformationProduct" -> "Information Products";
            case "BR", "BusinessRole" -> "Business Roles";
            case "CP", "Capability" -> "Capabilities";
            case "UA", "UserApplication" -> "User Applications";
            case "CI", "COIService" -> "COI Services";
            case "CR", "CoreService" -> "Core Services";
            case "CO", "CommunicationsService" -> "Communications Services";
            case "Systems", "SY", "System" -> lang.text("Systems", "Systeme");
            case "Components", "CM", "Component" -> lang.text("Components", "Komponenten");
            default -> type;
        };
        return DiagramPresentation.labels(lang.german()).layerLabel(name);
    }

    static String relation(String type, DiagramLanguage lang) {
        return DiagramPresentation.relationshipLabel(type, lang.german());
    }

    static List<Item> node(String raw, DiagramLanguage lang) {
        return node(raw, List.of(), lang);
    }

    static List<Item> node(String raw, List<Contribution> retained, DiagramLanguage lang) {
        var out = new ArrayList<Item>();
        boolean sourceOnly = raw != null && (raw.startsWith(SOURCE_ONLY) || raw.contains("\n\n" + SOURCE_ONLY));
        String heading = RequirementElementView.CONDITIONAL_HEADING;
        boolean conditional = raw != null && (raw.startsWith(heading) || raw.contains("\n\n" + heading));
        if (conditional) add(out, lang.text("Status", "Einordnung"), lang.text(
                "Conditional proposal. Check the stated conditions before selecting this component.",
                "Bedingter Vorschlag. Vor Auswahl dieser Komponente die genannten Voraussetzungen prüfen."));
        if (sourceOnly) add(out, lang.text("Status", "Einordnung"), lang.text(
                "A contribution was proposed for this element. A required link to another element has yet to be established.",
                "Für dieses Element wurde ein Beitrag vorgeschlagen. Eine erforderliche Verbindung zu einem anderen Element ist offen."));
        if (retained != null && !retained.isEmpty()) {
            var selected = sourceOnly ? retained.stream().filter(c -> c.condition().isBlank()).toList() : retained;
            String projected = RequirementElementView.projectedContributionSummary(selected, sourceOnly || conditional);
            // Historic workbench snapshots may join an authored rationale and the generated
            // projection with a blank line. Replace only the exact, complete projection.
            String framed = "\n\n" + (raw == null ? "" : raw) + "\n\n";
            String paragraph = "\n\n" + projected + "\n\n";
            if (!selected.isEmpty() && (raw == null || raw.isBlank() || framed.contains(paragraph))) {
                add(out, lang.text("Recorded reason", "Gespeicherte Begründung"), framed.replace(paragraph, "\n\n").strip());
                for (var c : selected) {
                    add(out, lang.text("Contribution", "Beitrag zur Anforderung"), c.text());
                    add(out, lang.text("When", "Bedingung"), c.condition());
                    quote(out, lang, c.quote());
                }
                return List.copyOf(out);
            }
        }
        if (raw != null && (raw.startsWith(PROPOSALS) || raw.startsWith(SOURCE_ONLY) || raw.startsWith(heading))) {
            // This legacy field is a single flattened string. Without its typed counterpart,
            // preserve the free text, including pipes and field-like words inside quotations.
            String prefix = conditional ? heading : sourceOnly ? SOURCE_ONLY : PROPOSALS;
            String original = raw.substring(prefix.length());
            add(out, lang.text("Archived contribution (original wording)", "Archivierter Beitrag im Originalwortlaut"), original);
        } else {
            add(out, lang.text("Recorded reason", "Gespeicherte Begründung"), GeneratedDiagnosticText.nodeReason(raw, lang.german()));
        }
        return List.copyOf(out);
    }

    /** The register is already scoped to the exported architecture by its caller. */
    static List<Item> duties(RequirementEvidenceRegister register, String original, DiagramLanguage lang) {
        if (register == null || original == null || original.isBlank()
                || !StableIdentityHash.sha256(original).equals(register.sourceSha256())) return List.of();
        var result = new ArrayList<Item>();
        var coverage = register.getTextPassageCoverage();
        if (coverage.passages() == 1) {
            String summary = coverage.withEvidence() == 0
                    ? lang.text("The only recorded text passage has no assessment in this view.",
                            "Für den einzigen erfassten Textabschnitt liegt in dieser Sicht keine Auswertung vor.")
                    : lang.text("The only recorded text passage has an assessment in this view.",
                            "Für den einzigen erfassten Textabschnitt liegt in dieser Sicht eine Auswertung vor.");
            add(result, lang.text("Source text", "Auswertung des Ausgangstextes"), summary);
        } else if (coverage.passages() > 1) {
            add(result, lang.text("Source text", "Auswertung des Ausgangstextes"), lang.german()
                    ? "Für " + coverage.withEvidence() + " von " + coverage.passages() + " erfassten Textabschnitten ist in dieser Sicht eine Auswertung zugeordnet."
                    : "In this view, " + coverage.withEvidence() + " of " + coverage.passages() + " recorded text passages have an assessment.");
        }
        for (var block : register.organizationBlocks()) {
            String policy = "REQUIRE".equals(block.policy()) ? lang.text("required", "vorgeschrieben")
                    : lang.text("preferred", "bevorzugt");
            add(result, lang.text("Published block for review", "Veröffentlichter Baustein zur Prüfung"),
                    block.title() + " · " + block.blockId() + " · " + block.version() + " · " + block.targetOrgId() + " · " + policy);
            result.add(new Item(lang.text("Matching requirement text", "Passende Textstelle der Anforderung"),
                    block.evidence().exactText(), true));
            for (var element : block.elements())
                add(result, element.interfaceElement() ? lang.text("Interface", "Schnittstelle") : lang.text("Candidate", "Kandidat"),
                        element.code() + " · " + element.title());
            for (var edge : block.relations())
                add(result, lang.text("Proposed relationship", "Vorgeschlagene Beziehung"),
                        edge.sourceCode() + " · " + edge.type() + " → " + edge.targetCode());
        }
        for (var match : register.architectureFragments()) {
            var use = match.localImplementation();
            if (use != null) {
                add(result, lang.text("Preferred local implementation", "Bevorzugte lokale Umsetzung"),
                        use.elementTitle() + " (" + use.elementId() + ") · " + match.id()
                                + lang.text(" · target organization ", " · Zielorganisation ") + use.targetOrgTitle()
                                + lang.text(" · rule from ", " · Regel von ") + use.ruleOrgTitle()
                                + " · " + use.repositoryId() + " · SHA-256 " + use.modelSha256());
            }
        }
        var steps = register.getWorkflowSteps();
        if (!steps.isEmpty()) {
            for (var decision : register.getOutcomeTrace().sourceDecisions())
                result.add(new Item(lang.text("Open in the requirement", "In der Anforderung offengelassen"), decision.quote(), true));
        }
        for (var step : steps) {
            String label = switch (step.modelState()) {
                case OPEN -> lang.text("Specified in the requirement · model mapping open", "Im Auftrag festgelegt · Modellzuordnung offen");
                case CONDITIONAL -> lang.text("Specified step · conditional model evidence", "Festgelegter Schritt · bedingter Modellnachweis");
                case CONFLICT -> lang.text("Specified step · conflicting model evidence", "Festgelegter Schritt · widersprüchliche Modellbelege");
                case DESIGN_SUPPORTED -> lang.text("Specified step · model evidence recorded", "Festgelegter Schritt · Modellnachweis vorhanden");
            };
            if (step.operationalReviewId() != null) {
                label += lang.text(" · Reviewed operational design", " · Geprüfter fachlicher Ablaufentwurf");
                if ("documentedAward".equals(step.role()) && step.modelState() == com.taxonomy.dto.RequirementDuty.State.DESIGN_SUPPORTED) {
                    var form = register.operationalDesign().proposal().decision().steps().getFirst().output();
                    label += form == com.taxonomy.dto.ProcurementWorkflowDesign.State.DECISION_TO_AWARD_SIGNED
                            ? lang.text(" · Positive decision to award signed", " · Positive Zuschlagsentscheidung unterzeichnet")
                            : lang.text(" · Positive decision to award recorded", " · Positive Zuschlagsentscheidung dokumentiert");
                }
            }
            result.add(new Item(label, step.source().exactText(), true));
        }
        for (var duty : register.duties()) {
            if (duty.origin() == RequirementDuty.Origin.SOURCE_CANDIDATE) {
                result.add(new Item(lang.text("Passage flagged for duty identification",
                        "Zur Pflichtenerfassung vorgemerkte Textstelle"), duty.span().exactText(), true));
                continue;
            }
            String status = switch (duty.state()) {
                case OPEN -> lang.text("Open in the design", "Im Entwurf offen");
                case CONDITIONAL -> lang.text("Design support is conditional", "Nur unter einer Bedingung belegt");
                case CONFLICT -> lang.text("Conflicting evidence", "Widersprüchliche Belege");
                case DESIGN_SUPPORTED -> lang.text("Supported by design evidence", "Durch den Entwurf belegt");
            };
            result.add(new Item(status, duty.span().exactText(), true));
            add(result, lang.text("Condition", "Bedingung"), duty.condition());
            add(result, lang.text("Expected evidence", "Vorgesehener Nachweis"), duty.requiredEvidence());
        }
        // A question is a design decision to review. Never draw it as a verified edge.
        var open = new LinkedHashSet<Item>();
        for (var witness : register.witnesses()) {
            if (witness.kind() != RequirementEvidenceRegister.Kind.OPEN_RELATION
                    || witness.question().isBlank() || witness.counterparts().isEmpty()) continue;
            String peers = String.join(", ", witness.counterparts());
            boolean incoming = witness.direction() == Direction.INCOMING;
            String link = witness.direction() == null ? witness.nodeCode() + " · " + peers
                    : (incoming ? peers : witness.nodeCode()) + " → " + (incoming ? witness.nodeCode() : peers);
            open.add(new Item(lang.text("Open relationship question", "Offene Beziehungsfrage"),
                    link + " · " + relation(witness.relationType(), lang) + " · " + witness.question(), false));
        }
        result.addAll(open.stream().limit(5).toList());
        if (open.size() > 5) add(result, lang.text("Further questions", "Weitere Fragen"),
                lang.text("See the decision report for all ", "Alle Fragen stehen im Entscheidungsbericht: ") + open.size() + ".");
        return List.copyOf(result);
    }

    static List<Item> edge(DiagramSceneEdge edge, Map<String,String> supplemental, DiagramLanguage lang) {
        var out = new ArrayList<Item>();
        Set<String> summaries = new LinkedHashSet<>();
        var metadata = edge.metadata();
        if (metadata != null) {
            if (metadata.origin() != null) add(out, lang.text("Origin", "Herkunft der Beziehung"), switch (metadata.origin()) {
                case TAXONOMY_SEED -> lang.text("Recorded catalogue relationship", "Im Katalog hinterlegte Beziehung");
                case PROPAGATED_TRACE -> lang.text("Derived from a scoring path", "Aus einem Bewertungspfad hergeleitet");
                case IMPACT_DERIVED -> lang.text("Derived from the impact analysis", "Aus der Wirkungsanalyse hergeleitet");
                case FRAGMENT_PROPOSAL -> lang.text("Proposal from an architecture fragment", "Vorschlag aus einem Architekturbaustein");
                case SUGGESTED_CANDIDATE -> lang.text("Proposed candidate", "Als Kandidat vorgeschlagen");
                case LLM_SUPPORTED -> lang.text("Proposed by the language model", "Vom Sprachmodell vorgeschlagen");
            });
            if (metadata.relationId() != null) add(out, lang.text("Relation ID", "Beziehungskennung"), metadata.relationId().toString());
            if (metadata.confidence() != null) add(out, lang.text("Recorded confidence", "Gespeicherte Konfidenz"),
                    java.text.NumberFormat.getNumberInstance(lang.german() ? java.util.Locale.GERMAN : java.util.Locale.ENGLISH)
                            .format(metadata.confidence()));
            if (metadata.seedType() != null) add(out, lang.text("Source of catalogue relationship", "Grundlage der Katalogbeziehung"), switch (metadata.seedType()) {
                case TYPE_DEFAULT -> lang.text("Default relationship between types", "Standardbeziehung zwischen Typen");
                case FRAMEWORK_SEED -> lang.text("Architecture framework", "Architekturrahmenwerk");
                case SOURCE_DERIVED -> lang.text("Source document", "Quelldokument");
            });
            DiagramPresentation.fragmentDetails(metadata, lang.german())
                    .forEach(item -> out.add(new Item(item.label(), item.text(), item.quotation())));
            var witnesses = metadata.requirementEvidence();
            for (int i = 0; i < witnesses.size(); i++) {
                var w = witnesses.get(i);
                if (w.evidence() != null && w.evidence().outcome() == RelationSearchModel.Outcome.VERIFIED) {
                    summaries.add(RequirementRelationshipView.projectedEvidenceSummary(w, witnesses.size() > 1));
                }
                if (witnesses.size() > 1) add(out, lang.text("Assessment ", "Prüfung ") + (i + 1),
                        w.contribution().source().id() + (w.direction() == Direction.OUTGOING
                                ? lang.text(" (source)", " (Ausgangspunkt)") : lang.text(" (target)", " (Ziel)")));
                appendWitness(out, w, lang);
            }
            for (String s : new String[]{metadata.includedBecause(), metadata.derivationReason(), metadata.presenceReason()})
                if (s != null && summaries.add(s)) add(out, lang.text("Recorded reason", "Gespeicherte Begründung"), localizedReason(s, lang));
        }
        if (supplemental != null) {
            String selection = supplemental.get("presenceReason");
            if (selection != null && summaries.add(selection)) add(out, lang.text("Recorded selection reason", "Gespeicherte Auswahlbegründung"), localizedReason(selection, lang));
            add(out, lang.text("Recorded review comment", "Gespeicherter Prüfkommentar"), supplemental.get("decisionComment"));
        }
        return List.copyOf(out);
    }

    private static void appendWitness(List<Item> out, Edge witness, DiagramLanguage lang) {
        var c = witness.contribution();
        var d = witness.evidence();
        if (d != null) {
            var assessment = new ArrayList<String>();
            if (d.outcome() != null) assessment.add(switch (d.outcome()) {
                case VERIFIED -> lang.text("Checked against the requirement by the model", "Vom Modell anhand der Anforderung geprüft");
                case UNRESOLVED -> lang.text("Open question", "Offene Frage");
                case REJECT -> lang.text("Rejected by the model", "Vom Modell verworfen");
                case MATCH -> lang.text("Match proposed", "Zuordnung vorgeschlagen");
                case DESCEND -> lang.text("Further detail required", "Untergeordnete Elemente sind zu prüfen");
            });
            if (d.necessity() != null) assessment.add(switch (d.necessity()) {
                case REQUIRED -> lang.text("assessed as required", "als erforderlich eingestuft");
                case OPTIONAL -> lang.text("assessed as optional", "als optional eingestuft");
                case ALTERNATIVE -> lang.text("assessed as an alternative", "als Alternative eingestuft");
            });
            add(out, lang.text("Assessment", "Prüfergebnis"), String.join(", ", assessment));
            add(out, lang.text("Rationale", "Fachliche Begründung"), d.rationale());
        }
        add(out, lang.text("Contribution of ", "Beitrag von ") + c.source().id(), c.text());
        add(out, lang.text("Condition for ", "Bedingung für ") + c.source().id(), c.condition());
        if (d != null) {
            add(out, lang.text("Contribution of ", "Beitrag von ") + d.targetId(), d.contribution());
            add(out, lang.text("Condition for ", "Bedingung für ") + d.targetId(), d.condition());
        }
        quote(out, lang, c.quote());
        if (d != null && !java.util.Objects.equals(c.quote(), d.quote())) quote(out, lang, d.quote());
        var h = c.handoff();
        if (h != null) {
            add(out, lang.text("State before the handoff", "Ausgangslage für die Übergabe"), h.inputState());
            add(out, witness.confirmedHandoff()
                            ? lang.text("Resulting state checked by the model", "Vom Modell geprüfter Folgezustand")
                            : lang.text("Proposed resulting state", "Vorgeschlagener Folgezustand"), h.outputState());
            add(out, lang.text("Source wording for the actor", "Textstelle zur beteiligten Rolle"), h.actorQuote());
            add(out, lang.text("Source wording for the goal", "Textstelle zum Ziel"), h.goalQuote());
            add(out, lang.text("Object", "Gegenstand"), h.objectQuote());
            if (h.transfer() != null) add(out, lang.text("Operational direction", "Richtung der Übergabe"),
                    h.transfer() == Direction.OUTGOING ? c.source().id() + " → " + h.peerId() : h.peerId() + " → " + c.source().id());
            if (h.branch() != null) {
                String alternative = Boolean.TRUE.equals(h.branch().holds()) ? lang.text("Applies", "Trifft zu") : lang.text("Does not apply", "Trifft nicht zu");
                add(out, alternative, h.branch().propositionQuote());
                quote(out, lang, h.branch().conditionQuote());
            }
        }
        if (d == null) return;
        add(out, lang.text("Alternative group", "Alternativgruppe"), d.alternativeGroup());
        add(out, lang.text("Open question", "Offene Frage"), d.question());
        for (var prepared : d.preparedEvidence()) {
            var hypothesis = prepared.hypothesis();
            boolean bundled = PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE.equals(hypothesis.modelFingerprint());
            String label = bundled ? lang.text("Bundled catalogue hypothesis", "Mitgelieferte Kataloghypothese")
                    : lang.text("Catalogue hypothesis", "Kataloghypothese");
            add(out, label, hypothesis.id() + " · " + hypothesis.preparationId());
            var english = lang.german() ? null : hypothesis.english();
            if (bundled) {
                add(out, lang.text("Catalogue hypothesis rationale", "Begründung der Kataloghypothese"),
                        english == null ? hypothesis.rationale() : english.rationale());
            }
            for (var publication : hypothesis.publications()) {
                add(out, lang.text("External publication", "Externe Publikation"),
                        String.join(" · ", publication.title(), publication.edition(), publication.locator(), publication.url()));
            }
            var conditions = english == null ? hypothesis.conditions() : english.conditions();
            for (var condition : prepared.applicability()) {
                add(out, switch (condition.disposition()) {
                    case SATISFIED -> lang.text("Condition met", "Bedingung erfüllt");
                    case OPEN -> lang.text("Open condition", "Offene Bedingung");
                    case CONTRADICTED -> lang.text("Condition contradicted", "Widerspruch zur Bedingung");
                }, conditions.get(condition.conditionIndex()));
                quote(out, lang, condition.requirementQuote());
                add(out, lang.text("Assessment of condition", "Begründung zur Bedingung"), condition.rationale());
            }
        }
    }

    private static String localizedReason(String value, DiagramLanguage lang) {
        return "provisional (AI-suggested, not yet confirmed)".equals(value) ? lang.text("AI proposal pending review", "KI-Vorschlag zur Prüfung") : value;
    }

    private static void quote(List<Item> out, DiagramLanguage lang, String value) {
        if (value != null && !value.isBlank()) out.add(new Item(lang.text("Requirement excerpt", "Beleg im Anforderungstext"), value, true));
    }

    private static void add(List<Item> out, String label, String value) {
        if (value != null && !value.isBlank()) out.add(new Item(label, value, false));
    }

    static List<Item> warnings(List<String> warnings, DiagramLanguage lang) {
        var out = new ArrayList<Item>();
        if (warnings == null) return List.of();
        Set<String> includedSourceCounts = new LinkedHashSet<>();
        for (String warning : warnings) {
            if (warning != null) {
                var counts = SEARCH_BUDGET.matcher(warning);
                if (counts.matches()) includedSourceCounts.add(counts.group(4));
            }
        }
        for (String warning : new LinkedHashSet<>(warnings)) {
            if (warning == null || warning.isBlank()) continue;
            var limit = SOURCE_LIMIT.matcher(warning);
            if (limit.matches() && includedSourceCounts.contains(limit.group(1))) continue;
            var counts = SEARCH_BUDGET.matcher(warning);
            if (counts.matches()) {
                String text = lang.text(
                        "The search used %s of %s assessment attempts. At the time of capture, work remained on %s search batches and %s catalogue entries. "
                                + "For source–target pairs the search recorded %s pending and %s unresolved.",
                        "Die Suche nutzte %s von %s Bewertungsversuchen. Beim Speichern waren noch %s Suchpakete und %s Katalogeinträge zu bearbeiten. "
                                + "Bei der Prüfung von Elementpaaren lag die Zahl der ausstehenden Suchen bei %s, die der ungeklärten Ergebnisse bei %s.");
                add(out, lang.text("Search coverage", "Umfang der Beziehungssuche"),
                        text.formatted(counts.group(1), counts.group(2), counts.group(3), counts.group(4), counts.group(5), counts.group(6)));
                continue;
            }
            var open = UNRESOLVED_SOURCE.matcher(warning);
            if (open.matches()) {
                add(out, lang.text("Open question", "Offene Frage"), lang.text("Open question on ", "Offene Frage zu ")
                        + open.group(1) + ": " + open.group(2));
                continue;
            }
            String text = GeneratedDiagnosticText.display(warning, lang.german());
            if (warning.startsWith("SOURCE_ONLY: 1 quoted contribution proposals retained without verified required relationships;"))
                text = lang.text("One proposed element has no verified required relationship. Its dependencies remain open.",
                        "Bei einem vorgeschlagenen Element ist die erforderliche Verbindung offen.");
            // Strip only recognized system prefixes, leaving authored notes as recorded.
            add(out, lang.text("Analysis note", "Hinweis zur Analyse"), GENERATED_CODE.matcher(text).replaceFirst(""));
        }
        return List.copyOf(out);
    }
}
