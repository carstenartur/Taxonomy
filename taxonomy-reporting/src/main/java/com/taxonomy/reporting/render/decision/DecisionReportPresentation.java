package com.taxonomy.reporting.render.decision;

import com.taxonomy.export.FunctionalDesignSections;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.api.document.DecisionTreeOverview;
import com.taxonomy.reporting.render.document.AnalysisModelEvidence;

import java.util.ArrayList;
import java.util.List;

/** Small mandatory source notice, independent of optional presentation sections. */
public final class DecisionReportPresentation {
    private DecisionReportPresentation() {}

    public static String nodeReason(String value, DecisionReportLabels labels) {
        return com.taxonomy.export.GeneratedDiagnosticText.nodeReason(value, labels.german());
    }

    /** Only explicitly typed fallback text is translated; original reasons remain byte-for-byte text. */
    public static String reason(String value, DecisionRationaleReport.ReasonSource source, DecisionReportLabels labels) {
        return source == DecisionRationaleReport.ReasonSource.DETERMINISTIC_TRACE
                ? com.taxonomy.export.GeneratedDiagnosticText.deterministicReason(value, labels.german()) : value;
    }

    /** One representative outcome per root, using the complete tree rather than the top-20 ranking. */
    public static List<String> compactReasons(DecisionRationaleReport report) {
        var labels = new DecisionReportLabels(report.languageTag());
        var groups = new ArrayList<List<com.taxonomy.reporting.api.document.DecisionTreeOverview.DecisionTreeRow>>();
        for (var row : report.scope().decisionTree().rows()) {
            if (row.depth() == 0 || groups.isEmpty()) groups.add(new ArrayList<>());
            groups.getLast().add(row);
        }
        var lines = new ArrayList<String>();
        for (var group : groups) {
            var root = group.getFirst();
            if (report.scope().decisionTree().candidateReview() != null) {
                lines.add(root.code() + " · " + root.title());
                group.stream().filter(row -> row.finding() != null && !row.finding().contributions().isEmpty())
                        .findFirst().ifPresent(row -> lines.add(row.code() + " · " + row.finding().evidenceText(labels.german())));
                continue;
            }
            var outcome = group.stream().filter(row -> row.disposition() == DecisionRationaleReport.Disposition.LEAF_CANDIDATE)
                    .sorted(java.util.Comparator.comparingDouble((com.taxonomy.reporting.api.document.DecisionTreeOverview.DecisionTreeRow row) -> row.score() == null ? -1 : row.score()).reversed()
                            .thenComparing(row -> row.code())).findFirst().orElse(root);
            // Legacy callers may only carry ranked-leaf evidence. Prefer its saved reason when available.
            var legacyLeaf = report.leadingLeaves().stream().filter(leaf -> root.code().equals(leaf.taxonomyRoot())).findFirst().orElse(null);
            String code = outcome.code(), title = outcome.title(), reason = report.scope().recordedReasons().get(code);
            if (reason == null && legacyLeaf != null) { code = legacyLeaf.code(); title = legacyLeaf.title(); reason = legacyLeaf.reason(); }
            lines.add(root.code() + " · " + code + " · " + title);
            String rootReason = report.scope().recordedReasons().get(root.code());
            if (!root.code().equals(code) && rootReason != null && !rootReason.equals(reason))
                lines.add(labels.aiReason() + " (" + root.code() + "): " + rootReason);
            String provenance = legacyLeaf != null && report.scope().recordedReasons().get(code) == null
                    ? switch (legacyLeaf.reasonSource()) {
                        case AI_SCORING -> labels.aiReason();
                        case DETERMINISTIC_TRACE -> labels.deterministicReason();
                        case REQUIREMENT_ASSESSMENT -> labels.german() ? "Anforderungsbeurteilung" : "Requirement assessment";
                        case CANDIDATE_REVIEW -> labels.candidateReview();
                        case MISSING -> labels.missingReason();
                    } : labels.aiReason();
            if (legacyLeaf != null && report.scope().recordedReasons().get(code) == null)
                reason = reason(reason, legacyLeaf.reasonSource(), labels);
            lines.add(reason == null || reason.isBlank() ? labels.missingReason() : provenance + ": " + reason);
        }
        return List.copyOf(lines);
    }

    public static List<String> sourceNotice(DecisionRationaleReport report) {
        var lines = new ArrayList<>(scopeNotice(report));
        lines.addAll(sourceDetails(report));
        return List.copyOf(lines);
    }

    static List<String> scopeNotice(DecisionRationaleReport report) {
        var labels = DecisionReportLabels.forReport(report);
        boolean de = labels.german();
        var scope = report.scope();
        var lines = new ArrayList<String>();
        String status = switch (report.status()) {
            case FINAL -> labels.finalStatus(); case FINAL_WITH_WARNINGS -> labels.finalWarnings();
            case DRAFT_INCOMPLETE -> labels.draft(); case NO_RESULT -> labels.noResult();
        };
        lines.add("Status: " + status);
        if (scope.decisionTree().candidateReview() != null)
            lines.add(scope.decisionTree().candidateReview().summary(de));
        lines.add((de ? "Berichtsauswahl: " : "Report selection: ") + String.join(", ", scope.reportRoots()));
        lines.add((de ? "Analyseumfang: " : "Analysis scope: ") + (scope.analysisScope() == null
                ? (de ? "historisch nicht aufgezeichnet" : "not recorded in this source")
                : AnalysisModelEvidence.describeScope(scope.analysisScope(), labels)));
        if (scope.analysisReasonLength() != null) {
            String length = switch (scope.analysisReasonLength()) {
                case SHORT -> de ? "Kurz" : "Short";
                case STANDARD -> "Standard";
                case DETAILED -> de ? "Ausführlich" : "Detailed";
            };
            lines.add((de ? "Vorgabe für Begründungen: " : "Requested explanation length: ") + length);
        }
        if (scope.options().includes(DecisionReportOptions.Section.ARCHITECTURE)) {
            var architecture = report.architecture();
            if (architecture == null) {
                lines.add(report.scope().options().usesBriefLayout() && report.metadata().hierarchyFromImmutableSnapshot()
                        ? labels.noSnapshotArchitecture()
                        : de ? "Keine gespeicherte Architektur für diese Berichtsauswahl." : "No saved architecture for this report selection.");
            } else {
                long elements = architecture.elements().stream().filter(row -> !row.container())
                        .map(row -> row.id()).distinct().count();
                lines.add(de ? "Architektur der Berichtsauswahl · Elemente: " + elements
                        + " · Beziehungen: " + architecture.relations().size()
                        : "Architecture in this report selection · Elements: " + elements
                        + " · Relationships: " + architecture.relations().size());
            }
        }
        return List.copyOf(lines);
    }

    /** Full architecture detail, without duplicating the decision report's own evidence register. */
    static List<FunctionalDesignSections.Section> functionalDetails(DecisionRationaleReport report, boolean german) {
        var architecture = report.architecture();
        if (architecture == null || !report.scope().options().includes(DecisionReportOptions.Section.ARCHITECTURE))
            return List.of();
        var sections = new ArrayList<FunctionalDesignSections.Section>();
        if (architecture.functionalDesign() != null && architecture.functionalDesign().matches(report.requirement()))
            sections.addAll(FunctionalDesignSections.from(architecture.functionalDesign(), report.requirement(), null, german));
        sections.addAll(com.taxonomy.export.GuidanceSections.from(architecture.evidence().guidance(), german, false));
        return List.copyOf(sections);
    }

    static List<String> sourceDetails(DecisionRationaleReport report) {
        var labels = DecisionReportLabels.forReport(report);
        var scope = report.scope();
        boolean de = labels.german();
        var lines = new ArrayList<String>();
        lines.add("Snapshot: " + report.metadata().analysisSnapshotId() + " · "
                + (de ? "Anforderungsversion: " : "Requirement version: ") + report.metadata().requirementVersionNumber());
        lines.add((de ? "Quellfingerabdruck: " : "Source fingerprint: ") + report.metadata().analysisSnapshotFingerprintSha256());
        lines.addAll(com.taxonomy.reporting.render.document.ReportInventory.tree(scope.decisionTree(), de));
        if (scope.options().includes(DecisionReportOptions.Section.ARCHITECTURE) && report.architecture() != null)
            lines.addAll(com.taxonomy.reporting.render.document.ReportInventory.diagram(report.architecture().diagram(), de));
        report.warnings().stream().map(value -> com.taxonomy.export.GeneratedDiagnosticText.display(value, de)).forEach(lines::add);
        AnalysisModelEvidence.rows(scope.modelBinding(), scope.analysisScope(), labels)
                .forEach(row -> lines.add(row.get(0) + ": " + row.get(1)));
        return List.copyOf(lines);
    }
}
