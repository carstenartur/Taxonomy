package com.taxonomy.export.reformulation;

import com.taxonomy.reformulation.Statement;
import com.taxonomy.reformulation.ValidationReport;

import java.util.ArrayList;
import java.util.List;

/** Reader-facing labels for frozen evidence. Authored statements and unrecognized findings stay verbatim. */
public final class ReformulationReportLabels {
    private ReformulationReportLabels() {}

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
        if (de && "NOT_SYNTHESIZED".equals(finding.code()) && "Source coverage has not been evaluated".equals(message))
            message = "Es wurde noch nicht geprüft, welche Aussagen der Originalanforderung im Vorschlag enthalten sind.";
        String references = finding.statementIds().isEmpty() ? ""
                : (de ? " · Aussagen: " : " · Statements: ") + String.join(", ", finding.statementIds());
        return message + " (" + finding.kind() + " / " + finding.code() + ")" + references;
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
