package com.taxonomy.reporting.render.decision;

import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementNodeAssessment.EvidenceStatus;
import com.taxonomy.export.GeneratedDiagnosticText;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.render.document.RequirementEvidenceSection;
import com.taxonomy.reporting.api.decision.DecisionReportOptions.Section;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;

/** Shared reading order for the decision brief. Detailed profiles retain the complete evidence inventories. */
final class DecisionReaderBrief {
    record ParagraphGroup(String title, List<String> lines) {}

    private DecisionReaderBrief() {}

    static String anchor(int index) { return "brief_section_" + (index + 1); }

    static Map<String, String> navigation(List<ParagraphGroup> groups) {
        var entries = new LinkedHashMap<String, String>();
        for (int i = 0; i < groups.size(); i++) entries.put(anchor(i), groups.get(i).title());
        return entries;
    }

    static List<ParagraphGroup> sections(DecisionRationaleReport report, DecisionReportLabels labels) {
        boolean de = labels.german();
        var result = new ArrayList<ParagraphGroup>();
        var status = new LinkedHashSet<>(DecisionReportPresentation.scopeNotice(report));
        if (report.executiveSummary() != null && report.executiveSummary().conciseConclusion() != null)
            status.add(report.executiveSummary().conciseConclusion());
        status.add(de ? "Katalogwerte beschreiben die fachliche Relevanz eines Elements. Die Nachweise für die Erfüllung der Anforderung stehen gesondert."
                : "Catalogue scores describe an element’s relevance. Evidence of requirement fulfilment is recorded separately.");
        result.add(new ParagraphGroup(labels.executiveSummary(), List.copyOf(status)));

        var register = report.requirementEvidence();
        if (register != null) {
            var duties = new LinkedHashSet<String>();
            for (var duty : register.duties()) {
                String state = switch (duty.state()) {
                    case OPEN -> de ? "Offen" : "Open";
                    case CONDITIONAL -> de ? "Bedingt" : "Conditional";
                    case CONFLICT -> de ? "Widersprüchlich" : "Conflicting";
                    case DESIGN_SUPPORTED -> de ? "Im Entwurf belegt" : "Supported in design";
                };
                String description = duty.requiredEvidence().isBlank() ? duty.span().exactText() : duty.requiredEvidence();
                duties.add(state + " · " + description);
            }
            addGroup(result, de ? "Anforderungen und Prüfkriterien" : "Duties and acceptance criteria", duties, de);
        }

        var contributions = new LinkedHashSet<String>();
        var findingCodes = new LinkedHashSet<String>();
        var questions = new LinkedHashSet<String>();
        for (var row : report.scope().decisionTree().rows()) {
            var finding = row.finding();
            if (finding == null) continue;
            if (!finding.contributions().isEmpty()) findingCodes.add(row.code());
            for (var contribution : finding.contributions()) {
                String condition = contribution.condition();
                contributions.add(row.code() + " · " + row.title() + " · " + contribution.text()
                        + (condition == null || condition.isBlank() ? "" : (de ? " · Bedingung: " : " · Condition: ") + condition)
                        + sourceReference(report.requirement(), contribution.quote(), de));
            }
            addQuestion(questions, finding.question());
            finding.openRelationships().forEach(open -> addQuestion(questions, open.question()));
        }
        if (register != null) register.witnesses().forEach(witness -> addQuestion(questions, witness.question()));
        report.nodeAssessments().forEach((code, claims) -> {
            // The report service already selects these claims. Historical reports may lack a tree index.
            for (var claim : claims) {
                addQuestion(questions, claim.question());
                if (claim.evidenceStatus() != EvidenceStatus.SUPPORTED || findingCodes.contains(code)) continue;
                contributions.add(code + " · " + RequirementEvidenceSection.label(claim.contributionType(), de)
                        + " · " + RequirementEvidenceSection.label(claim.necessity(), de)
                        + " · " + claim.rationale()
                        + (claim.condition().isBlank() ? "" : (de ? " · Bedingung: " : " · Condition: ") + claim.condition())
                        + sourceReference(report.requirement(), claim.requirementQuote(), de));
            }
        });
        addGroup(result, de ? "Vorgeschlagene Katalogbeiträge" : "Proposed catalogue contributions", contributions, de);

        if (report.scope().options().includes(Section.ARCHITECTURE) && report.architecture() != null) {
            var architecture = report.architecture();
            var elements = new LinkedHashSet<String>();
            architecture.elements().stream().filter(element -> !element.container())
                    .forEach(element -> {
                        String line = element.id() + " · " + element.title();
                        String reason = architecture.nodeReasons().get(element.id());
                        if (reason != null && !reason.isBlank())
                            line += " · " + architectureReason(reason, report.requirement(), de);
                        var origin = element.catalogueOrigin();
                        if (origin != null)
                            line += " · " + (de ? "Katalogquelle: " : "Catalogue source: ")
                                    + java.util.stream.Stream.of(origin.source(), origin.reference(), origin.edition())
                                            .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.joining(" · "));
                        elements.add(line);
                    });
            addGroup(result, de ? "Elemente des Architekturentwurfs" : "Elements in the architecture design", elements, de);
            architecture.unresolvedGaps().forEach(gap -> addQuestion(questions,
                    com.taxonomy.export.GeneratedDiagnosticText.display(gap, de)));
            var relations = new LinkedHashSet<String>();
            architecture.relations().forEach(relation -> relations.add(relation.sourceId() + " → "
                    + relation.type() + " → " + relation.targetId()));
            addGroup(result, de ? "Gerichtete Beziehungen" : "Directed relationships", relations, de);
        }
        addGroup(result, de ? "Offene Fragen" : "Open questions", questions, de);
        if (report.scope().options().showResponsibilities()) {
            var assignments = new LinkedHashSet<String>();
            report.scope().decisionTree().responsibilitiesByCode().forEach((code, assignment) ->
                    assignments.add(code + " · " + assignment.name() + " (" + assignment.unitId() + ")"));
            if (assignments.isEmpty()) assignments.add(labels.noResponsibilities());
            addGroup(result, de ? "Zuständigkeiten" : "Responsibilities", assignments, de);
        }
        var warnings = new LinkedHashSet<>(report.warnings());
        var review = report.scope().decisionTree().candidateReview();
        if (review != null) {
            // Diagnostics may repeat the same model question in several technical search batches.
            // Keep the readable question here and retain the original protocol in the full report.
            warnings.removeAll(review.diagnostics(de));
            if (!review.diagnostics(de).isEmpty()) warnings.add(de
                    ? "Die Kandidatenprüfung enthält offene Prüfaufträge. Die Suchdiagnostik steht im vollständigen Bericht."
                    : "The candidate review has outstanding checks. The full report includes its search diagnostics.");
        }
        addGroup(result, de ? "Prüfhinweise" : "Review notes", warnings, de);
        var provenance = new ArrayList<String>();
        var meta = report.metadata();
        provenance.add(labels.generatedAt() + ": " + meta.generatedAt() + " · " + labels.generatedBy() + ": " + meta.generatedBy());
        if (meta.analysisSnapshotId() != null) provenance.add(labels.analysisSnapshot() + ": " + meta.analysisSnapshotId());
        if (meta.requirementVersionNumber() != null) provenance.add(labels.requirementVersion() + ": " + meta.requirementVersionNumber());
        if (meta.analysisModel() != null) provenance.add(labels.analysisModel() + ": " + labels.modelName(meta.analysisModel()));
        if (meta.taxonomyBuildCommit() != null) provenance.add(labels.buildCommit() + ": " + meta.taxonomyBuildCommit());
        provenance.add(de ? "Das Exportprofil „Vollständig“ enthält die detaillierten Entscheidungen und Nachweise. JSON enthält die maschinenlesbaren Daten der Auswahl."
                : "The Full export profile contains the detailed decisions and evidence. JSON contains the machine-readable data for the selection.");
        result.add(new ParagraphGroup(labels.reportProvenance(), provenance));
        return List.copyOf(result);
    }

    private static String architectureReason(String reason, String source, boolean de) {
        String heading = RequirementElementView.CONDITIONAL_HEADING;
        int line = reason.indexOf("\n\n" + heading);
        int start = reason.startsWith(heading) ? 0 : line < 0 ? -1 : line + 2;
        if (start < 0) return GeneratedDiagnosticText.nodeReason(reason, de);

        // Only the generated paragraph has field labels. Preserve any preceding authored text
        // and reference a quote only when its entire remaining value occurs in the requirement.
        String payload = reason.substring(start + heading.length());
        String marker = " | Original: ";
        for (int i = payload.indexOf(marker); i >= 0; i = payload.indexOf(marker, i + marker.length())) {
            String quote = payload.substring(i + marker.length());
            if (!quote.isBlank() && source != null && source.contains(quote)) {
                payload = payload.substring(0, i) + sourceReference(source, quote, de);
                break;
            }
        }
        if (de && payload.startsWith("Condition: ")) payload = "Bedingung: " + payload.substring("Condition: ".length());
        return GeneratedDiagnosticText.nodeReason(reason.substring(0, start), de)
                + (de ? "Bedingter Beitragsvorschlag. Voraussetzungen vor einer Übernahme prüfen. " : heading) + payload;
    }

    private static String sourceReference(String source, String quote, boolean de) {
        if (quote == null || quote.isBlank()) return "";
        int start = source == null ? -1 : source.indexOf(quote);
        if (start >= 0 && source.indexOf(quote, start + 1) < 0)
            return (de ? " · Quelltext [%d, %d)" : " · Source text [%d, %d)").formatted(start, start + quote.length());
        return (de ? " · Quellzitat: " : " · Source quote: ") + quote;
    }

    private static void addQuestion(LinkedHashSet<String> questions, String question) {
        if (question != null && !question.isBlank()) questions.add(question.strip());
    }

    private static void addGroup(List<ParagraphGroup> groups, String title, LinkedHashSet<String> values, boolean de) {
        if (values.isEmpty()) return;
        var lines = new ArrayList<>(values.stream().limit(5).toList());
        if (values.size() > lines.size()) lines.add((de ? "%d weitere im vollständigen Bericht." : "%d more in the full report.").formatted(values.size() - lines.size()));
        groups.add(new ParagraphGroup(title, lines));
    }
}
