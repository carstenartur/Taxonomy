package com.taxonomy.reporting.render.decision;

import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementNodeAssessment.EvidenceStatus;
import com.taxonomy.export.DiagramPresentation;
import com.taxonomy.export.FunctionalDesignSections;
import com.taxonomy.export.GeneratedDiagnosticText;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.render.document.RequirementEvidenceSection;
import com.taxonomy.reporting.api.decision.DecisionReportOptions.Section;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;

/** Shared reading order for the decision brief. Detailed profiles retain the complete evidence inventories. */
final class DecisionReaderBrief {
    record ParagraphGroup(String title, List<String> lines, List<FunctionalDesignSections.Section> subsections) {
        ParagraphGroup(String title, List<String> lines) { this(title, lines, List.of()); }
    }

    private static final java.util.regex.Pattern SOURCE_QUESTION = java.util.regex.Pattern.compile(
            "^(?:(?:Hinweis aus der Kandidatenprüfung|Candidate review warning): )?SOURCE_UNRESOLVED [A-Za-z0-9_-]+: (.+)$",
            java.util.regex.Pattern.DOTALL);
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
        var architecture = report.scope().options().includes(Section.ARCHITECTURE) ? report.architecture() : null;
        var design = architecture == null ? null : architecture.functionalDesign();
        result.add(new ParagraphGroup(labels.executiveSummary(), List.copyOf(status),
                design != null && design.matches(report.requirement()) ? workflow(design, de) : List.of()));

        var register = report.requirementEvidence();
        if (register != null) {
            var duties = new ArrayList<String>();
            var candidates = new ArrayList<String>();
            for (var duty : register.duties()) {
                String source = "[" + duty.span().start() + ", " + duty.span().end() + ") “" + duty.span().exactText() + "”";
                if (duty.origin() == RequirementDuty.Origin.SOURCE_CANDIDATE) {
                    candidates.add(source);
                    continue;
                }
                String state = switch (duty.state()) {
                    case OPEN -> de ? "Offen" : "Open";
                    case CONDITIONAL -> de ? "Bedingt" : "Conditional";
                    case CONFLICT -> de ? "Widersprüchlich" : "Conflicting";
                    case DESIGN_SUPPORTED -> de ? "Im Entwurf belegt" : "Supported in design";
                };
                var fields = new ArrayList<>(List.of(state, de ? "Modellinterpretation" : "Model interpretation", source));
                if (!duty.actor().isEmpty()) fields.add((de ? "Akteur: " : "Actor: ") + duty.actor());
                if (!duty.object().isEmpty()) fields.add((de ? "Fachliches Objekt: " : "Business object: ") + duty.object());
                if (!duty.condition().isEmpty()) fields.add((de ? "Bedingung: " : "Condition: ") + duty.condition());
                if (!duty.requiredEvidence().isEmpty())
                    fields.add((de ? "Vorgeschlagener Nachweis: " : "Proposed verification: ") + duty.requiredEvidence());
                duties.add(String.join(" · ", fields));
            }
            addGroup(result, de ? "Anforderungen und Prüfkriterien" : "Duties and acceptance criteria", duties, de);
            addGroup(result, de ? "Ungeprüfte Quellstellen" : "Unreviewed source passages", candidates, de);
        }

        var contributions = new LinkedHashSet<String>();
        var questions = new LinkedHashSet<String>();
        var diagnostics = new LinkedHashSet<String>();
        var typedByCode = new LinkedHashMap<String, List<GeneratedDiagnosticText.ContributionText>>();
        for (var row : report.scope().decisionTree().rows()) {
            var finding = row.finding();
            if (finding == null) continue;
            if (!finding.contributions().isEmpty()) {
                typedByCode.put(row.code(), finding.contributions().stream().map(c ->
                        new GeneratedDiagnosticText.ContributionText(c.text(), c.quote(), c.condition())).toList());
            }
            for (var contribution : finding.contributions()) {
                String condition = contribution.condition();
                contributions.add(row.code() + " · " + row.title() + " · " + contribution.text()
                        + (condition == null || condition.isBlank() ? "" : (de ? " · Bedingung: " : " · Condition: ") + condition)
                        + GeneratedDiagnosticText.sourceReference(report.requirement(), contribution.quote(), de));
            }
            addQuestion(questions, finding.question());
            finding.openRelationships().forEach(open -> addQuestion(questions, open.question()));
        }
        if (register != null) register.witnesses().forEach(witness -> addQuestion(questions, witness.question()));
        report.nodeAssessments().forEach((code, claims) -> {
            // The report service already selects these claims. Historical reports may lack a tree index.
            for (var claim : claims) {
                addQuestion(questions, claim.question());
                if (claim.evidenceStatus() != EvidenceStatus.SUPPORTED) continue;
                contributions.add(code + " · " + RequirementEvidenceSection.label(claim.contributionType(), de)
                        + " · " + RequirementEvidenceSection.label(claim.necessity(), de)
                        + " · " + claim.rationale()
                        + (claim.condition().isBlank() ? "" : (de ? " · Bedingung: " : " · Condition: ") + claim.condition())
                        + GeneratedDiagnosticText.sourceReference(report.requirement(), claim.requirementQuote(), de));
            }
        });
        addGroup(result, de ? "Vorgeschlagene Katalogbeiträge" : "Proposed catalogue contributions", contributions, de);

        if (architecture != null) {
            var elements = new LinkedHashSet<String>();
            architecture.elements().stream().filter(element -> !element.container())
                    .forEach(element -> {
                        String line = element.id() + " · " + element.title();
                        String reason = architecture.nodeReasons().get(element.id());
                        if (reason != null && !reason.isBlank())
                            line += " · " + GeneratedDiagnosticText.nodeReason(reason, report.requirement(),
                                    typedByCode.getOrDefault(element.id(), List.of()), de);
                        var origin = element.catalogueOrigin();
                        if (origin != null)
                            line += " · " + (de ? "Katalogquelle: " : "Catalogue source: ")
                                    + java.util.stream.Stream.of(origin.source(), origin.reference(), origin.edition())
                                            .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.joining(" · "));
                        elements.add(line);
                    });
            addGroup(result, de ? "Elemente des Architekturentwurfs" : "Elements in the architecture design", elements, de);
            architecture.unresolvedGaps().forEach(gap -> {
                String technical = GeneratedDiagnosticText.technicalReviewNote(gap, de);
                if (technical != null) diagnostics.add(technical);
                else if (gap.contains("?")) addQuestion(questions, GeneratedDiagnosticText.display(gap, de));
                else diagnostics.add(GeneratedDiagnosticText.display(gap, de));
            });
            var proposals = new LinkedHashMap<String, String>();
            if (architecture.diagram() != null) {
                for (var edge : architecture.diagram().edges()) {
                    if (edge.metadata() != null && edge.metadata().origin() == RelationOrigin.FRAGMENT_PROPOSAL) {
                        proposals.put(edge.id(), " · " + DiagramPresentation.briefRelationshipStatus(edge.metadata(), de));
                    }
                }
            }
            var relations = new LinkedHashSet<String>();
            architecture.relations().forEach(relation -> relations.add(relation.sourceId() + " → "
                    + relation.type() + " → " + relation.targetId() + proposals.getOrDefault(relation.id(), "")));
            addGroup(result, de ? "Gerichtete Beziehungen" : "Directed relationships", relations, de);
            for (var section : com.taxonomy.export.GuidanceSections.from(architecture.evidence().guidance(), de, true))
                result.add(new ParagraphGroup(section.title(), section.lines()));
        }
        var modelFailures = new LinkedHashSet<String>();
        questions.removeIf(question -> {
            String technical = GeneratedDiagnosticText.technicalReviewNote(question, de);
            if (technical == null) return false;
            modelFailures.add(technical);
            return true;
        });
        addGroup(result, de ? "Offene Fragen" : "Open questions", questions, de);
        if (report.scope().options().showResponsibilities()) {
            var assignments = new LinkedHashSet<String>();
            report.scope().decisionTree().responsibilitiesByCode().forEach((code, assignment) ->
                    assignments.add(code + " · " + assignment.name() + " (" + assignment.unitId() + ")"));
            if (assignments.isEmpty()) assignments.add(labels.noResponsibilities());
            addGroup(result, de ? "Zuständigkeiten" : "Responsibilities", assignments, de);
        }
        var warnings = new LinkedHashSet<>(modelFailures);
        warnings.addAll(report.warnings());
        warnings.addAll(diagnostics);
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
        if (architecture != null) provenance.add(labels.graphDigest() + ": " + architecture.evidence().graphSha256());
        if (meta.requirementVersionNumber() != null) provenance.add(labels.requirementVersion() + ": " + meta.requirementVersionNumber());
        if (meta.analysisModel() != null) provenance.add(labels.analysisModel() + ": " + labels.modelName(meta.analysisModel()));
        if (meta.taxonomyBuildCommit() != null) provenance.add(labels.buildCommit() + ": " + meta.taxonomyBuildCommit());
        provenance.add(de ? "Das Exportprofil „Vollständig“ enthält die detaillierten Entscheidungen und Nachweise. JSON enthält die maschinenlesbaren Daten der Auswahl."
                : "The Full export profile contains the detailed decisions and evidence. JSON contains the machine-readable data for the selection.");
        result.add(new ParagraphGroup(labels.reportProvenance(), provenance));
        return List.copyOf(result);
    }

    /** One saved transfer per source passage keeps a multi-step chain from crowding out other workflows. */
    private static List<FunctionalDesignSections.Section> workflow(FunctionalDesign design, boolean de) {
        var lines = new ArrayList<String>();
        String status = design.status() == FunctionalDesign.Status.PARTIAL
                ? (de ? "Teilentwurf" : "Partial design") : (de ? "Entwurf zur Prüfung" : "Proposed design");
        lines.add(status + (de ? " · Fachschritte: " : " · Functional steps: ") + design.steps().size()
                + (de ? " · Fachliche Übergaben: " : " · Functional handoffs: ") + design.transfers().size()
                + (de ? " · Offene Punkte: " : " · Outstanding issues: ") + FunctionalDesignSections.openIssueCount(design));
        var roles = new LinkedHashMap<String, String>();
        for (var step : design.steps()) roles.put(step.id(), step.role().isBlank() ? step.actor() : step.role());
        var examples = new LinkedHashMap<SourceSpan, FunctionalDesign.Transfer>();
        for (var transfer : design.transfers()) examples.putIfAbsent(transfer.source(), transfer);
        for (var transfer : examples.values().stream().limit(5).toList()) {
            String from = roles.get(transfer.fromStep()), to = roles.get(transfer.toStep());
            lines.add(transfer.fromStep() + " → " + transfer.toStep()
                    + (from.isBlank() || to.isBlank() ? "" : " · " + from + (from.equals(to) ? "" : " → " + to))
                    + " · " + transfer.state()
                    + (de ? " · Quelle [" : " · Source [") + transfer.source().start() + ", " + transfer.source().end() + ")");
        }
        int remaining = design.transfers().size() - Math.min(5, examples.size());
        if (remaining > 0) lines.add((de ? "Weitere Übergaben im Vollbericht: " : "Further handoffs in the full report: ") + remaining);
        var issues = new ArrayList<String>();
        for (var review : design.reviewQuestions()) issues.add(FunctionalDesignSections.reviewQuestion(review, de)
                + (de ? " · Quelle [" : " · Source [") + review.source().start() + ", " + review.source().end() + ")");
        issues.addAll(design.gaps());
        for (var source : design.unassessedSources()) issues.add((de ? "Ungeprüfte Quellstelle" : "Unassessed source")
                + " [" + source.start() + ", " + source.end() + ")");
        var workflow = new FunctionalDesignSections.Section(de ? "Fachlicher Ablauf" : "Functional workflow", lines);
        if (issues.isEmpty()) return List.of(workflow);
        var selected = new ArrayList<>(issues.stream().limit(5).toList());
        if (issues.size() > 5) selected.add((de ? "Weitere offene Punkte im Vollbericht: " : "Further issues in the full report: ") + (issues.size() - 5));
        return List.of(workflow, new FunctionalDesignSections.Section(de ? "Offene Punkte im Fachentwurf" : "Open design questions", selected));
    }

    private static void addQuestion(LinkedHashSet<String> questions, String question) {
        if (question == null || question.isBlank()) return;
        // The same pending question may occur as a finding and as two generated search diagnostics.
        var generated = SOURCE_QUESTION.matcher(question.strip());
        questions.add(generated.matches() ? generated.group(1).strip() : question.strip());
    }

    private static void addGroup(List<ParagraphGroup> groups, String title, Collection<String> values, boolean de) {
        if (values.isEmpty()) return;
        var lines = new ArrayList<>(values.stream().limit(5).toList());
        if (values.size() > lines.size()) lines.add((de ? "%d weitere im vollständigen Bericht." : "%d more in the full report.").formatted(values.size() - lines.size()));
        groups.add(new ParagraphGroup(title, lines));
    }
}
