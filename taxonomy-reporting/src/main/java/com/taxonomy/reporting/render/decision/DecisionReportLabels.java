package com.taxonomy.reporting.render.decision;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;

import com.taxonomy.dto.AnalysisCoverage;
import com.taxonomy.reporting.api.document.CatalogueCoverageSummary;

import java.util.Locale;

/** Small bilingual label set shared by report renderers. */
public final class DecisionReportLabels {

    private final boolean german;
    private final boolean completeTree;

    public DecisionReportLabels(String languageTag) {
        this(languageTag, true);
    }

    public static DecisionReportLabels forReport(com.taxonomy.reporting.api.decision.DecisionRationaleReport report) {
        var scope = report.scope();
        return new DecisionReportLabels(report.languageTag(), scope.analysisComplete() && scope.selectionComplete());
    }

    private DecisionReportLabels(String languageTag, boolean completeTree) {
        this.completeTree = completeTree;
        String tag = languageTag == null ? "en" : languageTag;
        this.german = "de".equalsIgnoreCase(Locale.forLanguageTag(tag).getLanguage());
    }

    public boolean german() { return german; }
    public String candidateReview() { return german ? "Kandidatenprüfung" : "Candidate review"; }

    public String disposition(DecisionRationaleReport.Disposition disposition, boolean shortLabel) {
        return switch (disposition) {
            case CONTINUED -> shortLabel ? continuedLabel() : continued();
            case LEAF_CANDIDATE -> shortLabel ? leafLabel() : leafCandidate();
            case REJECTED -> shortLabel ? rejectedLabel() : rejected();
            case NOT_EVALUATED -> shortLabel ? notEvaluatedLabel() : notEvaluated();
            case NAVIGATION -> com.taxonomy.reporting.api.document.DecisionTreeOverview.State.CONTEXT.label(german);
            case CANDIDATE_REVIEW -> candidateReview();
            case SELECTED_PARENT -> com.taxonomy.reporting.api.document.DecisionTreeOverview.State.STOPPED.label(german);
            case CHILDREN_OPEN -> com.taxonomy.reporting.api.document.DecisionTreeOverview.State.CHILDREN_OPEN.label(german);
        };
    }
    public String responsibility() { return german ? "Zuständig" : "Responsible unit"; }
    public String organizationalResponsibilities() { return german ? "Organisatorische Zuständigkeiten" : "Organizational responsibilities"; }
    public String responsibilitySource() { return german ? "Quelle der Zuweisung" : "Assignment source"; }
    public String responsibilityUnitId() { return german ? "Kennung der Einheit" : "Unit ID"; }
    public String noResponsibilities() { return german ? "Für diese Auswahl liegen keine Zuständigkeitsangaben vor."
            : "No responsibility information is available for this selection."; }


    public String subtitle() { return german ? "Nachvollziehbare KI-gestützte Zuordnung einer Anforderung zur Taxonomiehierarchie" : "Traceable AI-assisted mapping of a requirement to the taxonomy hierarchy"; }
    public String documentStatus() { return german ? "Dokumentstatus" : "Document status"; }
    public String finalStatus() { return german ? "Abschließend" : "Final"; }
    public String finalWarnings() { return german ? "Abschließend mit Hinweisen" : "Final with warnings"; }
    public String draft() { return german ? "Entwurf – Analyse unvollständig" : "Draft – analysis incomplete"; }
    public String noResult() { return german ? "Kein Blattknoten ermittelt" : "No leaf identified"; }
    public String requirement() { return german ? "Zugrunde liegende Anforderung" : "Underlying requirement"; }
    public String catalogueAssessmentCoverage(AnalysisCoverage coverage) {
        return (german ? "Bewertete Katalogelemente: %d. Ohne eigene Bewertung: %d. Fehlgeschlagene, offene oder blockierte Bewertungen: %d. Gesamtumfang: %d."
                : "Catalogue elements assessed: %d. Without an individual assessment: %d. Failed, open or blocked assessments: %d. Total catalogue size: %d.")
                .formatted(coverage.assessedNodes(), coverage.unknownNodes(), coverage.failedOrBlockedNodes(), coverage.nodes().size());
    }

    public String recordedScoresWithoutCatalogueScope(int scored) {
        return CatalogueCoverageSummary.recordedScoresWithoutCatalogueScope(scored, german);
    }

    public String reviewOpenCatalogueAssessments() {
        return german ? "Prüfen Sie die offenen Bewertungen und klären Sie vorhandene Rückfragen. Bewerten Sie die betroffenen Katalogzweige erneut, bevor Sie die Architektur übernehmen."
                : "Review the open assessments and resolve any outstanding questions. Reassess the affected catalogue branches before adopting the architecture.";
    }

    public String taxonomyBasis() { return german ? "Grundlage der Taxonomiedaten" : "Taxonomy data basis"; }
    public String catalogue() { return german ? "Katalog" : "Catalogue"; }
    public String dataVersion() { return german ? "Deklarierte Datenversion" : "Declared data version"; }
    public String sourceFile() { return german ? "Quelldatei" : "Source file"; }
    public String sourceDigest() { return german ? "SHA-256 der Quelldatei" : "Source file SHA-256"; }
    public String dataDigest() { return german ? "SHA-256 des geladenen Datenbestands" : "Loaded data SHA-256"; }
    public String analysisDigest() { return german ? "SHA-256 des Analysesnapshots" : "Analysis snapshot SHA-256"; }
    public String nodes() { return german ? "Knoten / Wurzelbereiche" : "Nodes / root areas"; }
    public String architectureProvenance() { return german ? "Architekturquelle und Versionsnachweis" : "Architecture source and version evidence"; }
    public String reportProvenance() { return german ? "Berichtsquelle und Versionsnachweis" : "Report source and version evidence"; }
    public String provenance() { return german ? "Erzeugung und Versionsnachweis" : "Generation and version evidence"; }
    public String generatedAt() { return german ? "Erzeugt am" : "Generated at"; }
    public String generatedBy() { return german ? "Erzeugt durch Account" : "Generated by account"; }
    public String applicationVersion() { return german ? "Taxonomy-Anwendungsversion" : "Taxonomy application version"; }
    public String buildCommit() { return german ? "Anwendungs-Build-Commit" : "Application build commit"; }
    public String repository() { return german ? "Repository" : "Repository"; }
    public String workspace() { return german ? "Workspace" : "Workspace"; }
    public String branch() { return german ? "Branch" : "Branch"; }
    public String basedOnCommit() { return german ? "Datenstand / Commit" : "Data state / commit"; }
    public String analysisProvider() { return german ? "KI-Anbieter" : "AI provider"; }
    public String analysisStatus() { return german ? "Analysestatus" : "Analysis status"; }
    public String analysisState(String state) {
        String value = java.util.Objects.toString(state, "");
        if (value.isBlank()) return unknown();
        if (!german) return value;
        return switch (value) {
            case "PENDING" -> "Ausstehend";
            case "RUNNING" -> "Läuft";
            case "SUCCESS" -> "Erfolgreich";
            case "PARTIAL" -> "Teilergebnis";
            case "FAILED" -> "Fehlgeschlagen";
            case "CANCELLED" -> "Abgebrochen";
            case "UNKNOWN" -> unknown();
            default -> value;
        };
    }
    public String analysisModel() { return german ? "KI-Modell" : "AI model"; }
    public String modelName(String value) {
        return german && (value == null || value.equalsIgnoreCase("unknown")) ? unknown() : value;
    }
    public String analysisSnapshot() { return german ? "Unveränderlicher Analysesnapshot" : "Immutable analysis snapshot"; }
    public String requirementVersion() { return german ? "Anforderungsversion" : "Requirement version"; }
    public String analysisCreatedAt() { return german ? "Analyse erstellt am" : "Analysis created at"; }
    public String analysisCreatedBy() { return german ? "Analyse erstellt durch" : "Analysis created by"; }
    public String recordedTaxonomyDigest() { return german ? "Im Snapshot gespeicherter Taxonomie-Fingerabdruck" : "Taxonomy fingerprint recorded in snapshot"; }
    public String promptDigest() { return german ? "Prompt-Fingerabdruck" : "Prompt fingerprint"; }
    public String hierarchyEvidence() { return german ? "Hierarchiequelle" : "Hierarchy evidence"; }
    public String frozenHierarchy() { return german ? "Im Analysesnapshot eingefrorene Taxonomiehierarchie" : "Taxonomy hierarchy frozen in the analysis snapshot"; }
    public String liveHierarchy() { return german ? "Aktuell geladene Taxonomiehierarchie" : "Currently loaded taxonomy hierarchy"; }
    public String completeness() { return german ? "Vollständigkeit" : "Completeness"; }
    public String decisionTreeCompleteness() { return german ? "Erwartete Entscheidungsknoten mit Bewertung" : "Expected decision-tree nodes scored"; }
    public String executiveSummary() { return german ? "Kurzfassung" : "Executive summary"; }
    public String leadingLeaf() { return german ? "Führender Blattknoten nach effektiver Relevanz" : "Leading leaf by effective relevance"; }
    public String highestPath() { return german ? "Führender Entscheidungspfad" : "Leading decision path"; }
    public String step() { return german ? "Schritt" : "Step"; }
    public String node() { return german ? "Knoten" : "Node"; }
    public String score() { return german ? "Effektive Relevanz" : "Effective relevance"; }
    public String directScore() { return german ? "Direkte Bewertung" : "Direct score"; }
    public String localShare() { return german ? "Lokaler Anteil / Produkteignung" : "Local share / product suitability"; }
    public String rationale() { return german ? "Kurzbegründung" : "Short rationale"; }
    public String reasonSource() { return german ? "Herkunft" : "Source"; }
    public String methodology() { return german ? "Methodischer Hinweis" : "Methodology note"; }
    public String decisionChapters() { return german ? "Einzelentscheidungen entlang der Hierarchie" : "Individual hierarchy decisions"; }
    public String chapter() { return german ? "Entscheidung" : "Decision"; }
    public String parentNode() { return german ? "Vaterknoten" : "Parent node"; }
    public String parentScore() { return german ? "Wert des Vaterknotens" : "Parent score"; }
    public String decisionResult() { return german ? "Entscheidungsergebnis" : "Decision result"; }
    public String comparison() { return german ? "Vergleichende Begründung" : "Comparative rationale"; }
    public String alternatives() { return german ? "Direkte Kindknoten und Alternativen" : "Direct children and alternatives"; }
    public String rank() { return german ? "Rang" : "Rank"; }
    public String disposition() { return german ? "Folge" : "Disposition"; }
    public String leadingSibling() { return german ? "Führend" : "Leading"; }
    public String continued() { return german ? "Pfad fortgeführt" : "Path continued"; }
    public String leafCandidate() { return german ? "Blattkandidat" : "Leaf candidate"; }
    public String rejected() { return german ? "0 % – nicht fortgeführt" : "0% – not continued"; }
    public String notEvaluated() { return german ? "Nicht bewertet" : "Not evaluated"; }
    public String aiReason() { return german ? "Ursprüngliche KI-Begründung" : "Original AI reason"; }
    public String deterministicReason() { return german ? "Deterministische Herleitung" : "Deterministic derivation"; }
    public String missingReason() { return german ? "Keine Begründung vorhanden" : "No reason available"; }
    public String warnings() { return german ? "Hinweise und Prüfvorbehalte" : "Warnings and review reservations"; }
    public String leadingLeaves() { return german ? "Rangliste nach effektiver Relevanz" : "Ranking by effective relevance"; }
    public String emptyLeafRanking() {
        return german() ? "Für diese Berichtsauswahl ist kein bewerteter Blattkandidat in der Rangliste gespeichert."
                : "No scored leaf candidate is recorded in the ranking for this report selection.";
    }

    public String taxonomyRoot() { return german ? "Taxonomiebereich" : "Taxonomy root"; }
    public String hierarchyPath() { return german ? "Hierarchiepfad" : "Hierarchy path"; }
    public String appendix() { return german ? "Nachweis und Methodik" : "Evidence and methodology"; }
    public String page() { return german ? "Seite" : "Page"; }
    public String panel() { return german ? "Teil" : "Panel"; }
    public String depth() { return german ? "Tiefe" : "Depth"; }
    public String of() { return german ? "von" : "of"; }
    public String continuedLabel() { return german ? "FORTGEFÜHRT" : "CONTINUED"; }
    public String leafLabel() { return german ? "BLATT" : "LEAF"; }
    public String rejectedLabel() { return german ? "0 %" : "0%"; }
    public String notEvaluatedLabel() { return german ? "NICHT BEWERTET" : "NOT EVALUATED"; }
    public String leadingLabel() { return german ? "FÜHREND" : "LEADING"; }
    public String generatedNotice() { return german ? "Erzeugt durch Taxonomy Architecture Analyzer" : "Generated by Taxonomy Architecture Analyzer"; }
    public String architectureTitle() { return german ? "Architekturbericht" : "Architecture report"; }
    public String contents() { return german ? "Inhalt und Navigation" : "Contents and navigation"; }
    public String treeOverview() {
        if (completeTree) return german ? "Vollständiger Entscheidungsbaum" : "Complete decision tree";
        return german ? "Entscheidungsbaum (Teilstand)" : "Decision tree (partial assessment)";
    }
    public String scope() { return german ? "Geltungsbereich" : "Scope"; }
    public String recommendation() { return german ? "Empfehlung aus gespeicherter Evidenz" : "Recommendation from saved evidence"; }
    public String gaps() { return german ? "Offene Lücken und Vorbehalte" : "Unresolved gaps and reservations"; }
    public String noSnapshotArchitecture() {
        return german ? "Für diesen Analysestand ist keine Architekturansicht verfügbar."
                : "No architecture view is available for this analysis snapshot.";
    }
    public String architectureOverview() { return german ? "Architekturübersicht" : "Architecture overview"; }
    public String architectureDetail() { return german ? "Architekturdetail" : "Architecture detail"; }
    public String elements() { return german ? "Elementinventar" : "Element inventory"; }
    public String relations() { return german ? "Beziehungsinventar" : "Relation inventory"; }
    public String relationKeyNotice() { return german ? "Beziehungstypen oder Kennungen erscheinen bei ausreichendem Platz. Gestrichelte Pfeile kennzeichnen Vorschläge. Die zugehörigen Beziehungsschlüssel und das vollständige Inventar enthalten jede Kennung, Quelle, jedes Ziel und jeden Typ." : "Relation types or IDs appear where space permits. Dashed arrows indicate proposals. The associated relation keys and complete inventory identify every relation by ID, source, target and type."; }
    public String legend() { return german ? "Legende" : "Legend"; }
    public String anchor() { return german ? "Anforderungsanker" : "Requirement anchor"; }
    public String directedRelation() { return german ? "Gerichtete Beziehung; Pfeil zeigt zum Ziel" : "Directed relation; arrow points to target"; }
    public String container() { return german ? "Visueller Container" : "Visual container"; }
    public String figure() { return german ? "Abbildung" : "Figure"; }
    public String table() { return german ? "Tabelle" : "Table"; }
    public String catalogueAttribution() { return german ? "Originalquellen der Architekturelemente" : "Original sources of architecture elements"; }
    public String catalogueSource() { return german ? "Katalogquelle (Source)" : "Catalogue source (Source)"; }
    public String catalogueReference() { return german ? "Katalogreferenz (Reference)" : "Catalogue reference (Reference)"; }
    public String catalogueEdition() { return german ? "Katalogstand" : "Catalogue edition or revision"; }
    public String source() { return german ? "Quelle" : "Source"; }
    public String target() { return german ? "Ziel" : "Target"; }
    public String type() { return german ? "Typ" : "Type"; }
    public String category() { return german ? "Kategorie" : "Category"; }
    public String relationCategory(String category) {
        if (category == null) return unknown();
        if (!german) return category;
        return switch (category) {
            case "trace" -> "Herleitung";
            case "impact" -> "Auswirkung";
            case "seed" -> "Katalogbasis";
            default -> category;
        };
    }
    public String identifier() { return german ? "Kennung" : "Identifier"; }
    public String titleLabel() { return german ? "Titel" : "Title"; }
    public String graphDigest() { return german ? "SHA-256 des Architekturgraphen" : "Architecture graph SHA-256"; }
    public String sourceGraphDigest() { return german ? "SHA-256 des Quellgraphen" : "Source graph SHA-256"; }
    public String notAssessed() { return german ? "Nicht bewertet" : "Not assessed"; }
    public String unknown() { return german ? "Unbekannt" : "Unknown"; }
    public String noneRecorded() { return german ? "Keine im Snapshot dokumentiert" : "None recorded in snapshot"; }
    public String frozenScope() { return german ? "Gespeicherte Architektur und Entscheidungsevidenz der ausgewählten Anforderungsversion." : "Saved architecture and decision evidence for the selected requirement version."; }
    public String overviewPurpose() { return german ? "Gesamtübersicht mit den Kennungen aus den folgenden Detailansichten und dem Elementinventar." : "Whole-graph view using the identifiers from the detail views and element inventory below."; }
    public String detailPurpose() { return german ? "Detailansicht; Randknoten können in weiteren Ansichten wiederholt werden." : "Detail view; boundary nodes may repeat in other panels."; }
    public String includedNodes() { return german ? "Enthaltene Knoten" : "Included nodes"; }
    public String relationTypes() { return german ? "Beziehungstypen" : "Relation types"; }
    public String orphanWarning() { return german ? "Verwaiste Entscheidungskomponente ohne dokumentierten Vater" : "Orphan decision component without a recorded parent"; }
    public String openChapter() { return german ? "Kapitel öffnen" : "Open chapter"; }
    public String project() { return german ? "Projekt" : "Project"; }
    public String requirementId() { return german ? "Anforderungskennung" : "Requirement ID"; }
    public String evidenceEyebrow() { return german ? "TAXONOMY · ENTSCHEIDUNGSNACHWEIS" : "TAXONOMY · DECISION EVIDENCE"; }
    public String analysisDuration() { return german() ? "Analysedauer" : "Analysis duration"; }
    public String architectureAnalysisTitle() { return german ? "Architekturbericht" : "Architecture Analysis Report"; }
    public String liveReportNotice() { return german ? "Ad-hoc-Bericht aus der bereitgestellten aktuellen Analyse; es wird kein unveränderlicher Snapshot ausgewiesen." : "Ad-hoc report from the supplied live analysis; no frozen snapshot identity is asserted."; }
    public String retainedReportNotice() { return german ? "Bericht aus gespeicherten Analysedaten." : "Report from retained analysis evidence."; }
    public String reportSourceUnspecified() { return german ? "Bericht aus der bereitgestellten Anforderung und den Analysedaten." : "Report from the supplied requirement and analysis evidence."; }
    public String architectureSummary() { return german ? "Architekturübersicht" : "Architecture Summary"; }
    public String metric() { return german ? "Kennzahl" : "Metric"; }
    public String value() { return german ? "Wert" : "Value"; }
    public String anchors() { return german ? "Anker" : "Anchors"; }
    public String elementCount() { return german ? "Elemente" : "Elements"; }
    public String relationshipCount() { return german ? "Beziehungen" : "Relationships"; }
    public String maxHopDistance() { return german ? "Maximale Beziehungsdistanz" : "Max Hop Distance"; }
    public String anchorNodes() { return german ? "Ankerknoten" : "Anchor Nodes"; }
    public String includedRelationships() { return german ? "Enthaltene Beziehungen" : "Included Relationships"; }
    public String gapAnalysis() { return german ? "Lückenanalyse" : "Gap Analysis"; }
    public String totalGaps() { return german ? "Lücken insgesamt" : "Total Gaps"; }
    public String gapRule() { return german ? "Regel" : "Rule"; }
    public String gapCardinality() { return german ? "Beobachtet / Soll-Anzahl" : "Observed / required count"; }
    public String missingRelations() { return german ? "Fehlende Beziehungen" : "Missing Relations"; }
    public String expectedType() { return german ? "Erwarteter Typ" : "Expected Type"; }
    public String expectedTargetRoot() { return german ? "Erwarteter Zielbereich" : "Expected Target Root"; }
    public String description() { return german ? "Beschreibung" : "Description"; }
    public String incompletePatterns() { return german ? "Unvollständige Muster" : "Incomplete Patterns"; }
    public String pattern() { return german ? "Muster" : "Pattern"; }
    public String missing() { return german ? "Fehlend" : "Missing"; }
    public String detectedPatterns() { return german ? "Erkannte Muster" : "Detected patterns"; }
    public String patternCoverage() { return german ? "Musterabdeckung" : "Pattern Coverage"; }
    public String matchedPatterns() { return german ? "Passende Muster" : "Matched Patterns"; }
    public String complete() { return german ? "vollständig" : "complete"; }
    public String completeMissing() { return german ? "vollständig, fehlend: " : "complete, missing: "; }
    public String acceptedModelElements() { return german ? "Elemente im kanonischen Modell" : "Canonical model elements"; }
    public String meanRelevance() { return german ? "Mittlere Relevanz" : "Mean relevance"; }
    public String confidence() { return german ? "Konfidenz" : "Confidence"; }
    public String matchedElements() { return german ? "Passende Elemente" : "Matched Elements"; }
    public String matchedElementNotice() { return german ? "Treffer mit hoher Relevanz; eine menschliche Freigabe ist nicht dokumentiert." : "High-score matches; human approval is not recorded."; }
    public String proposedElements() { return german ? "Vorgeschlagene Elemente" : "Proposed Elements"; }
    public String suggestedRelations() { return german ? "Vorgeschlagene Beziehungen" : "Suggested Relations"; }
    public String pendingRelationProposals() { return german ? "Offene Beziehungsvorschläge" : "Pending Relation Proposals"; }
    public String status() { return "Status"; }
    public String expectedSteps() { return german ? "Erwartete Schritte" : "Expected steps"; }
    public String retainedSteps() { return german ? "Gespeicherte Belege" : "Retained supporting evidence"; }
    public String retainedCopilotStatus(String state) {
        return switch (java.util.Objects.toString(state, "")) {
            case "COMPLETED" -> german ? "Gespeicherter Bericht abgeschlossen" : "Saved report complete";
            case "PARTIAL" -> german ? "Gespeicherter Bericht teilweise verfügbar" : "Saved report partial";
            case "SKIPPED_PARTIAL" -> german ? "Nicht bewertet: Analyse unvollständig" : "Not assessed: analysis incomplete";
            case "SKIPPED_SCOPE" -> german ? "Nicht bewertet: außerhalb des gewählten Umfangs" : "Not assessed: outside the selected scope";
            default -> unknown();
        };
    }
    public String architectureDiagram() { return german ? "Architekturdiagramm" : "Architecture Diagram"; }
    public String explanation() { return german ? "Erläuterung" : "Explanation"; }
    public String recordedNodeReasons() { return german ? "Gespeicherte Knotenbegründungen" : "Recorded node reasons"; }
    public String relationshipProvenance() { return german ? "Beziehungsherkunft" : "Relationship provenance"; }

    public String durationMillis(Long millis) {
        if (millis == null) return german() ? "Nicht aufgezeichnet" : "Not recorded";
        if (millis < 0) throw new IllegalArgumentException("Negative duration");
        return String.format(java.util.Locale.ROOT, "%d min %02d.%03d s", millis / 60000, (millis / 1000) % 60, millis % 1000);
    }

}
