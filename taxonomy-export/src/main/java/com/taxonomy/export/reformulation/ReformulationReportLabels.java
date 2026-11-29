package com.taxonomy.export.reformulation;

import com.taxonomy.export.GeneratedDiagnosticText;
import com.taxonomy.reformulation.DecisionAnswer;
import com.taxonomy.reformulation.DecisionQuestion;
import com.taxonomy.reformulation.Statement;
import com.taxonomy.reformulation.ValidationReport;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reader-facing labels for frozen evidence. Authored statements and unrecognized findings stay verbatim. */
public final class ReformulationReportLabels {
    private ReformulationReportLabels() {}

    /** Show the saved human answer beside its question; superseded decisions remain in the audit history. */
    public static Map<String, List<String>> humanAnswers(List<DecisionAnswer> active, boolean de) {
        var byQuestion = new LinkedHashMap<String, List<String>>();
        for (var answer : active) {
            if (answer.state() != DecisionQuestion.State.ANSWERED) continue;
            var values = new ArrayList<>(answer.values());
            if (answer.otherText() != null && !answer.otherText().isBlank() && !values.contains(answer.otherText())) {
                values.add(answer.otherText());
            }
            if (!values.isEmpty()) {
                String label = de ? "Antwort von " : "Answer from ";
                byQuestion.computeIfAbsent(answer.questionId(), ignored -> new ArrayList<>())
                        .add(label + answer.author() + ": " + String.join(" · ", values));
            }
        }
        return byQuestion;
    }

    public static String questionState(DecisionQuestion.State state, boolean de) {
        return switch (state) {
            case null -> de ? "nicht dokumentiert" : "not recorded";
            case OPEN -> de ? "offen" : "open";
            case ANSWERED -> de ? "beantwortet" : "answered";
            case DEFERRED -> de ? "zurückgestellt" : "deferred";
            case NOT_APPLICABLE -> de ? "nicht zutreffend" : "not applicable";
            case CONFLICT -> de ? "widersprüchliche Antworten" : "conflicting answers";
        };
    }

    public static String statementTitle(Statement statement, int number, boolean de) {
        String provenance = switch (statement.provenance()) {
            case ORIGINAL -> de ? "Originalanforderung" : "Original requirement";
            case ADOPTED_SOURCE -> de ? "Übernommene Quelle" : "Adopted source";
            case CATALOGUE_INSPIRATION -> de ? "Anregung aus dem Katalog" : "Catalogue suggestion";
            case ARCHITECTURE_HYPOTHESIS -> de ? "Architekturhypothese" : "Architecture hypothesis";
            case MODEL_ADDITION -> de ? "Vorschlag des Modells" : "Model suggestion";
            case HUMAN_DECISION -> de ? "Menschliche Entscheidung" : "Human decision";
        };
        return (de ? "Aussage " : "Statement ") + number + " – " + provenance;
    }

    public static List<String> statementDetails(Statement statement, boolean de) {
        var details = new ArrayList<String>();
        String review = statement.reviewState();
        if (review == null || review.isBlank()) review = de ? "nicht dokumentiert" : "not recorded";
        else if ("UNREVIEWED".equals(review)) review = de ? "noch nicht geprüft" : "not yet reviewed";
        else if ("REJECTED".equals(review)) review = de ? "abgelehnt" : "rejected";
        var origin = switch (statement.editingOrigin()) {
            case HUMAN -> de ? "menschlich bearbeitet" : "human edit";
            case MODEL -> de ? "vom Modell bearbeitet" : "model edit";
            case SOURCE -> de ? "aus der Quelle" : "from the source";
        };
        details.add((de ? "Prüfstatus: " : "Review: ") + review + (de ? " · Bearbeitung: " : " · Editing origin: ") + origin);
        if (statement.conditionalValidity() != null && !statement.conditionalValidity().isBlank())
            details.add((de ? "Bedingung: " : "Condition: ") + statement.conditionalValidity());
        if (!statement.architectureLinks().isEmpty())
            details.add((de ? "Architekturbezüge: " : "Architecture references: ") + String.join(", ", statement.architectureLinks()));
        if (!statement.questionDependencies().isEmpty())
            details.add((de ? "Abhängige Fragen: " : "Question dependencies: ") + String.join(", ", statement.questionDependencies()));
        details.add((de ? "Aussagen-ID: " : "Statement ID: ") + statement.id());
        return details;
    }

    public static String finding(ValidationReport.Finding finding, boolean de) {
        String message = finding.message();
        if ("NOT_SYNTHESIZED".equals(finding.code()) && "Source coverage has not been evaluated".equals(message)) {
            message = de ? "Es wurde noch nicht geprüft, welche Aussagen der Originalanforderung im Vorschlag enthalten sind."
                    : "The proposal has not yet been checked against the statements in the original requirement.";
        } else if (message == null || message.isBlank()) {
            // Keep unidentified issues visible even if the saved record contains only its diagnostic identifiers.
            message = finding.kind() + " / " + finding.code();
        }
        String references = finding.statementIds().isEmpty() ? ""
                : (de ? " · Aussagen: " : " · Statements: ") + String.join(", ", finding.statementIds());
        return message + references;
    }

    /** Keep original messages intact unless they match a diagnostic generated by the application. */
    public static String diagnostic(String value, boolean de) {
        String german = GeneratedDiagnosticText.display(value, true);
        if (value.equals(german)) return value;
        String display = de ? german : value;
        if (value.startsWith("RELATION_SEARCH_PARTIAL: "))
            return (de ? "Beziehungssuche unvollständig: " : "Relationship search incomplete: ")
                    + display.substring(display.indexOf(": ") + 2);
        if (value.startsWith("ROOT_SOURCE_UNRESOLVED "))
            return (de ? "Offener Beitrag im Taxonomiebereich " : "Unresolved contribution in taxonomy area ")
                    + display.substring("ROOT_SOURCE_UNRESOLVED ".length());
        return display;
    }

    public static String metadataLine(boolean de, String key, String value) {
        if ("Status".equals(key) && "PARTIAL".equals(value))
            value = de ? "Analyse unvollständig" : "Analysis incomplete";
        if (value != null && switch (key) {
            case "Includes provisional relations", "Projection stale", "Index stale", "Warnings acknowledged" -> true;
            default -> false;
        }) {
            value = switch (value) {
                case "true" -> de ? "ja" : "yes";
                case "false" -> de ? "nein" : "no";
                case "Unknown" -> de ? "unbekannt" : "unknown";
                default -> value;
            };
        }
        return metadata(de, key) + ": " + value;
    }

    public static String metadata(boolean de, String key) {
        if (!de) return key;
        return switch (key) {
            case "Proposal" -> "Angebot";
            case "Project / Requirement" -> "Projekt / Anforderung";
            case "Source version" -> "Quellversion";
            case "Source SHA-256" -> "Quell-SHA-256";
            case "Analysis snapshot" -> "Analyse-Snapshot";
            case "Proposal revision" -> "Angebotsrevision";
            case "Saved by" -> "Gespeichert von";
            case "Saved at" -> "Gespeichert am";
            case "Revision rationale" -> "Begründung der Revision";
            case "Adoption command" -> "Übernahmebefehl";
            case "Adopted by" -> "Übernommen von";
            case "Adopted at" -> "Übernommen am";
            case "Adoption rationale" -> "Begründung der Übernahme";
            case "Target version" -> "Zielversion";
            case "Target version ID" -> "ID der Zielversion";
            case "Warnings acknowledged" -> "Warnungen bestätigt";
            case "Unresolved question IDs" -> "IDs offener Fragen";
            case "Preview SHA-256" -> "Vorschau-SHA-256";
            case "Inherited decision context" -> "Übernommener Entscheidungskontext";
            case "Snapshot" -> "Snapshot";
            case "Repository" -> "Repository";
            case "Workspace" -> "Arbeitsbereich";
            case "Offer workspace branch" -> "Angebotszweig";
            case "Snapshot branch" -> "Snapshot-Zweig";
            case "Analysis based-on branch" -> "Analyse-Ausgangszweig";
            case "Analysis based-on commit" -> "Analyse-Ausgangs-Commit";
            case "Includes provisional relations" -> "Vorläufige Beziehungen enthalten";
            case "Projection stale" -> "Projektion veraltet";
            case "Index stale" -> "Index veraltet";
            case "Provider / model" -> "Anbieter / Modell";
            case "Status" -> "Status";
            default -> key;
        };
    }
}
