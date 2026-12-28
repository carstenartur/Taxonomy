package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.*;
import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import org.springframework.stereotype.Component;
import com.taxonomy.export.DiagramProjectionService;
import com.taxonomy.export.ExportThemeProvider;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.export.GuidanceSections;
import com.taxonomy.export.PersistedDiagramProjection;
import com.taxonomy.export.SvgDiagramRenderer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Format-only rendering of an already captured architecture report. */
@Component
public final class ArchitectureReportTextRenderer {
    private final ExportThemeProvider themes;

    public ArchitectureReportTextRenderer() { this(ExportThemeProvider.defaults()); }

    public ArchitectureReportTextRenderer(ExportThemeProvider themes) {
        this.themes = Objects.requireNonNull(themes, "themes");
    }

    @Autowired
    ArchitectureReportTextRenderer(ObjectProvider<ExportThemeProvider> themes) {
        this(themes.getIfAvailable(ExportThemeProvider::defaults));
    }
    /**
     * Renders an {@link ArchitectureReport} as Markdown text.
     */
    public String renderMarkdown(ArchitectureReport report) {
        return renderMarkdown(report, report.getLanguageTag());
    }

    public String renderMarkdown(ArchitectureReport report, String language) {
        return renderMarkdown(report, language, report.getNodeReasons());
    }

    public String renderMarkdown(ArchitectureReport report, String language, Map<String, String> nodeReasons) {
        return renderMarkdown(report, language, nodeReasons, List.of());
    }

    String renderMarkdown(ArchitectureReport report, String language, Map<String, String> nodeReasons,
            List<String> reviewNotes) {
        var labels = new DecisionReportLabels(language);
        StringBuilder markdown = reportOpening(report, labels);
        fragmentMarkdown(markdown, report, labels);
        var glossary = ReportGlossary.from(report, labels);
        glossary.selectPassages(report.getRequirementEvidence(), report.getBusinessText());
        reportBody(markdown, report, nodeReasons, labels, glossary, null);
        glossary.writeMarkdown(markdown, report.getRequirementEvidence());
        if (!reviewNotes.isEmpty())
            table(markdown, reviewNotes.stream().map(List::of).toList(), labels.german() ? "Prüfhinweis" : "Review note");
        return finishMarkdown(markdown, report, labels);
    }

    private static String finishMarkdown(StringBuilder markdown, ArchitectureReport report, DecisionReportLabels labels) {
        if (report.getMermaidDiagram() != null && !report.getMermaidDiagram().isBlank()) {
            markdown.append(diagramHeading(report, labels)).append("```mermaid\n").append(report.getMermaidDiagram());
            if (!report.getMermaidDiagram().endsWith("\n")) markdown.append('\n');
            markdown.append("```\n\n");
        }
        return markdown.append(footer(labels)).toString();
    }

    static boolean copilotSkipped(ArchitectureReport report) {
        return report.getCopilot() != null && ("SKIPPED_PARTIAL".equals(report.getCopilot().state())
                || "SKIPPED_SCOPE".equals(report.getCopilot().state()));
    }

    static boolean showArchitectureCounts(RequirementArchitectureView view, boolean skipped) {
        return view != null && (!skipped || view.getTotalElements() > 0 || view.getTotalRelationships() > 0
                || view.getTotalAnchors() > 0 || !view.getAnchors().isEmpty() || !view.getIncludedElements().isEmpty()
                || !view.getIncludedRelationships().isEmpty());
    }

    static List<String> copilotNotes(ArchitectureReport report, DecisionReportLabels labels) {
        var notes = new LinkedHashSet<>(report.getCopilot().notes());
        if (copilotSkipped(report)) {
            // Skipped reports store the same notice in several sections. Preserve distinct archived qualifications.
            if (report.getGapAnalysis() != null) notes.addAll(report.getGapAnalysis().getNotes());
            if (report.getPatternDetection() != null) notes.addAll(report.getPatternDetection().getNotes());
            if (report.getRecommendation() != null) {
                notes.addAll(report.getRecommendation().getNotes());
                notes.addAll(report.getRecommendation().getReasoning());
            }
        }
        if (copilotSkipped(report) && (report.getScores() == null || report.getScores().isEmpty())) {
            notes.add(labels.german()
                    ? "Für diesen Stand sind keine Knotenbewertungen gespeichert. Die fachliche Abdeckung der Anforderung bleibt offen."
                    : "No taxonomy node scores were recorded. Coverage of the requirement remains undetermined.");
        }
        if (report.getAnalysisNotes().isEmpty() && copilotSkipped(report) && !showArchitectureCounts(report.getArchitectureView(), true)) {
            notes.add(labels.german() ? "Für diesen Analysestand ist kein Architekturdiagramm gespeichert."
                    : "No architecture diagram was recorded for this analysis.");
        }
        return notes.stream().map(note -> com.taxonomy.export.GeneratedDiagnosticText.display(note, labels.german())).toList();
    }

    private StringBuilder reportOpening(ArchitectureReport report, DecisionReportLabels labels) {
        StringBuilder md = new StringBuilder();

        md.append("# ").append(labels.architectureAnalysisTitle()).append("\n\n");

        // Metadata
        md.append("**").append(labels.generatedAt()).append(":** ").append(formatTimestamp(report.getGeneratedAt())).append("  \n");
        md.append("**").append(labels.requirement()).append(":** ").append(
                report.getBusinessText() != null ? report.getBusinessText() : labels.unknown()).append("\n\n");
        table(md, java.util.stream.Stream.concat(OutcomeEvidenceSection.lines(report.getRequirementEvidence(), labels.german()),
                        RequirementEvidenceSection.overview(report.getRequirementEvidence(), labels.german()).stream())
                        .map(line -> List.of(tableCode(line))).toList(),
                labels.german() ? "Belege nach Quellpassage" : "Evidence by source passage");
        return md;
    }

    private static void fragmentMarkdown(StringBuilder md, ArchitectureReport report, DecisionReportLabels labels) {
        var fragments = FragmentEvidenceSection.project(report.getRequirementEvidence(), labels.german());
        if (!fragments.isEmpty())
            md.append("## ").append(FragmentEvidenceSection.title(labels.german())).append("\n\n");
        for (var fragment : fragments) {
            md.append("### ").append(fragment.heading()).append("\n\n");
            for (var group : fragment.groups()) {
                table(md, group.entries().stream().map(entry -> List.of(tableCode(entry.text())
                        + (entry.citation().isEmpty() ? "" : " · [" + tableCode(entry.citation()) + "](" + entry.url() + ")")))
                        .toList(), group.label());
            }
        }
    }

    private void reportBody(StringBuilder md, ArchitectureReport report, Map<String, String> nodeReasons, DecisionReportLabels labels,
                            ReportGlossary glossary, Map<Integer, Map<Integer, String>> htmlCells) {
        var design = report.getFunctionalDesign();
        if (design != null && design.matches(report.getBusinessText())) {
            for (var section : com.taxonomy.export.FunctionalDesignSections.from(design, report.getBusinessText(), null, labels.german())) {
                md.append("### ").append(literalMarkdown(section.title())).append("\n\n");
                for (String line : section.lines()) md.append(literalMarkdown(line)).append("\n\n");
            }
        }
        var duties = RequirementEvidenceSection.dutyInventory(report.getRequirementEvidence(), labels.german());
        if (!duties.isEmpty())
            table(md, duties.stream().map(line -> List.of(tableCode(line))).toList(),
                    labels.german() ? "Pflichten und Entwurfsbelege" : "Duties and design evidence");
        if (!report.getAnalysisNotes().isEmpty())
            table(md, report.getAnalysisNotes().stream().map(List::of).toList(),
                    labels.german() ? "Hinweise zum Teilstand" : "Partial analysis notes");
        boolean skipped = copilotSkipped(report);
        if (report.getCopilot() != null) {
            md.append("**Copilot:** ").append(labels.retainedCopilotStatus(report.getCopilot().state())).append("\n\n");
            copilotNotes(report, labels).forEach(note -> md.append(note).append("\n\n"));
        }

        for (var section : GuidanceSections.from(GuidanceSections.retained(report), labels.german(), false)) {
            md.append("## ").append(section.title()).append("\n\n");
            for (String line : section.lines()) md.append(literalMarkdown(line)).append("\n\n");
        }
        var provenance = new ArrayList<>(AnalysisModelEvidence.rows(report, labels));
        provenance.addAll(graphProvenance(report.getViewContext(), labels));
        if (!provenance.isEmpty()) {
            md.append("## ").append(labels.provenance()).append("\n\n");
            table(md, provenance, labels.titleLabel(), labels.value());
        }

        // Architecture Summary
        RequirementArchitectureView view = report.getArchitectureView();
        if (showArchitectureCounts(view, skipped)) {
            md.append("## 1. ").append(labels.architectureSummary()).append("\n\n");
            table(md, architectureCounts(view, labels), labels.metric(), labels.value());

            if (!view.getAnchors().isEmpty()) {
                md.append("### ").append(labels.anchorNodes()).append("\n\n");
                tableHeader(md, labels.node(), labels.directScore(), labels.rationale());
                for (RequirementAnchor anchor : view.getAnchors()) {
                    md.append("| ").append(tableCode(anchor.getNodeCode())).append(" | ");
                    md.append(anchor.getDirectScore()).append("% | ");
                    md.append(tableText(anchor.getReason())).append(" |\n");
                }
                md.append("\n");
            }
        }

        if (report.getScores() != null && !report.getScores().isEmpty()) {
            md.append("### ").append(labels.score()).append("\n\n");
            table(md, report.getScores().entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .map(entry -> List.of(entry.getKey(), entry.getValue() == null ? labels.notEvaluated() : entry.getValue() + "%"))
                    .toList(), labels.node(), labels.score());
        }

        if (view != null && !view.getIncludedElements().isEmpty()) {
            md.append("### ").append(labels.elements()).append("\n\n");
            tableHeader(md, labels.node(), labels.titleLabel(), labels.score(), labels.rationale());
            for (var element : view.getIncludedElements()) {
                Double relevance = element.recordedRelevance();
                String code = element.getNodeCode();
                String linkedCode = glossaryCell(glossary, htmlCells, md.length(), 0, code,
                        glossary.elementCaption(), tableCode(code));
                md.append("| ").append(linkedCode).append(" | ")
                        .append(tableText(com.taxonomy.export.DiagramPresentation.elementTitle(element, labels.german()))).append(" | ")
                        .append(relevance == null ? labels.notEvaluated() : com.taxonomy.export.DiagramPresentation.percent(relevance)).append(" | ")
                        .append(tableText(element.getIncludedBecause())).append(" |\n");
            }
            md.append("\n");
            var sources = view.getIncludedElements().stream().filter(element -> element.getCatalogueOrigin() != null)
                    .map(element -> ElementCatalogueSources.row(element.getNodeCode(), element.getCatalogueOrigin())).toList();
            if (!sources.isEmpty()) {
                md.append("### ").append(labels.catalogueAttribution()).append("\n\n");
                table(md, sources, ElementCatalogueSources.headings(labels).toArray(String[]::new));
            }
            var responsibilities = view.getIncludedElements().stream().filter(element -> element.getResponsibility() != null)
                    .map(element -> {
                        var owner = element.getResponsibility();
                        return List.of(element.getNodeCode(), owner.name(), owner.unitId(), owner.sourceId());
                    }).toList();
            if (!responsibilities.isEmpty()) {
                md.append("### ").append(labels.organizationalResponsibilities()).append("\n\n");
                table(md, responsibilities, labels.node(), labels.responsibility(), labels.responsibilityUnitId(), labels.responsibilitySource());
            }
        }
        if (nodeReasons != null && !nodeReasons.isEmpty()) {
            md.append("### ").append(labels.recordedNodeReasons()).append("\n\n");
            nodeReasons.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry ->
                    md.append("#### ").append(tableCode(entry.getKey())).append("\n\n")
                            .append(entry.getValue()).append("\n\n"));
        }

        if (view != null && !view.getIncludedRelationships().isEmpty()) {
            md.append("### ").append(labels.includedRelationships()).append("\n\n");
            tableHeader(md, labels.identifier(), labels.source(), labels.target(), labels.type(), labels.category(), labels.rationale());
            for (RequirementRelationshipView relation : view.getIncludedRelationships()) {
                String caption = glossary.relationCaption(relation.getSourceCode(), relation.getTargetCode(), relation.getRelationType());
                String source = glossaryCell(glossary, htmlCells, md.length(), 1, relation.getSourceCode(), caption, tableText(relation.getSourceCode()));
                String target = glossaryCell(glossary, htmlCells, md.length(), 2, relation.getTargetCode(), caption, tableText(relation.getTargetCode()));
                md.append("| ").append(relation.getRelationId() == null ? "—" : relation.getRelationId())
                        .append(" | ").append(source)
                        .append(" | ").append(target)
                        .append(" | ").append(tableText(relation.getRelationType()))
                        .append(" | ").append(tableText(relation.getRelationCategory()))
                        .append(" | ").append(tableText(relationshipReasons(relation, labels))).append(" |\n");
            }
            md.append("\n");
        }

        // Gap Analysis
        if (!skipped) md.append("## 2. ").append(labels.gapAnalysis()).append("\n\n");
        GapAnalysisView gaps = report.getGapAnalysis();
        if (!skipped && gaps != null) {
            gaps.getNotes().forEach(note -> md.append(note).append("\n\n"));
            md.append("**").append(labels.totalGaps()).append(":** ").append(gaps.getTotalGaps()).append("\n\n");

            md.append("Profile: ").append(tableText(gaps.getProfileId())).append(" @ ").append(tableText(gaps.getProfileVersion())).append("\n\n");
            md.append("Evidence: ").append(tableText(gaps.getEvidenceAuthority())).append(" / ").append(gaps.getEvidenceCompleteness())
                    .append("; revision ").append(tableText(gaps.getCommitId())).append("\n\n");
            if (!gaps.getJudgments().isEmpty()) {
                tableHeader(md, labels.gapRule(), labels.source(), "Status", labels.gapCardinality(), labels.description());
                for (var judgment : gaps.getJudgments()) {
                    md.append("| ").append(tableText(judgment.ruleId())).append(" | ").append(tableCode(judgment.sourceNodeCode()))
                            .append(" | ").append(judgment.status()).append(" | ").append(cardinality(judgment))
                            .append(" | ").append(tableText(judgment.description())).append(" |\n");
                }
                md.append("\n");
            }
        }

        // Pattern Detection
        if (!skipped) md.append("## 3. ").append(labels.detectedPatterns()).append("\n\n");
        PatternDetectionView patterns = report.getPatternDetection();
        if (!skipped && patterns != null) {
            patterns.getNotes().forEach(note -> md.append(note).append("\n\n"));
            md.append("**").append(labels.patternCoverage()).append(":** ").append(
                    patterns.getPatternCoverage() == null ? labels.notAssessed() : formatBoundedPercentage(patterns.getPatternCoverage(), 1)).append("\n\n");

            if (!patterns.getMatchedPatterns().isEmpty()) {
                md.append("### ").append(labels.matchedPatterns()).append("\n\n");
                for (DetectedPattern dp : patterns.getMatchedPatterns()) {
                    md.append("- **").append(dp.getPatternName()).append("** — ");
                    md.append(formatBoundedPercentage(dp.getCompleteness(), 0)).append(" ").append(labels.complete());
                    md.append("\n");
                    appendPatternEvidence(md, dp, labels);
                }
                md.append("\n");
            }

            if (!patterns.getIncompletePatterns().isEmpty()) {
                md.append("### ").append(labels.incompletePatterns()).append("\n\n");
                for (DetectedPattern dp : patterns.getIncompletePatterns()) {
                    md.append("- **").append(dp.getPatternName()).append("** — ");
                    md.append(formatBoundedPercentage(dp.getCompleteness(), 0)).append(" ").append(labels.completeMissing());
                    md.append(String.join(", ", dp.getMissingSteps()));
                    md.append("\n");
                    appendPatternEvidence(md, dp, labels);
                }
                md.append("\n");
            }
        }

        // Recommendations
        if (!skipped) md.append("## 4. ").append(labels.recommendation()).append("\n\n");
        ArchitectureRecommendation rec = report.getRecommendation();
        if (!skipped && rec != null) {
            md.append("**").append(labels.meanRelevance()).append(":** ").append((rec.getMeanRelevance() == null ? labels.unknown() : String.format(Locale.ROOT, "%.1f%%", rec.getMeanRelevance()))).append("\n\n");

            rec.getReasoning().forEach(reason -> md.append(reason).append("\n\n"));
            rec.getNotes().forEach(note -> md.append(note).append("\n\n"));

            if (!rec.getAcceptedElements().isEmpty()) {
                md.append("### ").append(labels.acceptedModelElements()).append("\n\n");
                tableHeader(md, labels.node(), labels.titleLabel(), labels.taxonomyRoot(), labels.rationale());
                for (var element : rec.getAcceptedElements()) md.append("| ").append(tableCode(element.getNodeCode()))
                        .append(" | ").append(tableText(element.getTitle())).append(" | ").append(tableText(element.getTaxonomyRoot()))
                        .append(" | ").append(tableText(element.getReasoning())).append(" |\n");
                md.append("\n");
            }
            if (!rec.getMatchedElements().isEmpty()) {
                md.append("### ").append(labels.matchedElements()).append("\n\n");
                md.append(labels.matchedElementNotice()).append("\n\n");
                tableHeader(md, labels.node(), labels.titleLabel(), labels.taxonomyRoot(), labels.score(), labels.rationale());
                for (RecommendedElement el : rec.getMatchedElements()) {
                    md.append("| ").append(tableCode(el.getNodeCode())).append(" | ");
                    md.append(tableText(el.getTitle())).append(" | ");
                    md.append(tableText(el.getTaxonomyRoot())).append(" | ");
                    md.append(el.getScore()).append("% | ");
                    md.append(tableText(el.getReasoning())).append(" |\n");
                }
                md.append("\n");
            }

            if (!rec.getProposedElements().isEmpty()) {
                md.append("### ").append(labels.proposedElements()).append("\n\n");
                tableHeader(md, labels.node(), labels.titleLabel(), labels.taxonomyRoot(), labels.score(), labels.rationale());
                for (RecommendedElement el : rec.getProposedElements()) {
                    md.append("| ").append(tableCode(el.getNodeCode())).append(" | ");
                    md.append(tableText(el.getTitle())).append(" | ");
                    md.append(tableText(el.getTaxonomyRoot())).append(" | ");
                    md.append(el.getScore()).append("% | ");
                    md.append(tableText(el.getReasoning())).append(" |\n");
                }
                md.append("\n");
            }

            if (!rec.getSuggestedRelations().isEmpty()) {
                md.append("### ").append(labels.suggestedRelations()).append("\n\n");
                tableHeader(md, labels.source(), "→", labels.target(), labels.type(), labels.rationale());
                for (SuggestedRelation sr : rec.getSuggestedRelations()) {
                    md.append("| ").append(tableCode(sr.getSourceCode())).append(" | → | ");
                    md.append(tableCode(sr.getTargetCode())).append(" | ");
                    md.append(tableText(sr.getRelationType())).append(" | ");
                    md.append(tableText(sr.getReasoning())).append(" |\n");
                }
                md.append("\n");
            }
        }

        // Pending Proposals
        if (!report.getPendingProposals().isEmpty()) {
            md.append("## 5. ").append(labels.pendingRelationProposals()).append("\n\n");
            tableHeader(md, labels.identifier(), labels.source(), labels.target(), labels.type(), labels.confidence(), labels.status(), labels.rationale());
            for (RelationProposalDto p : report.getPendingProposals()) {
                md.append("| ").append(p.getId() == null ? "—" : p.getId()).append(" | ");
                md.append(tableCode(p.getSourceCode())).append(" | ");
                md.append(tableCode(p.getTargetCode())).append(" | ");
                md.append(tableText(p.getRelationType())).append(" | ");
                md.append(AnalysisPercentages.display(p.getConfidence() * 100)).append(" | ");
                md.append(tableText(p.getStatus())).append(" | ");
                md.append(tableText(proposalReasons(p, labels))).append(" |\n");
            }
            md.append("\n");
        }

    }

    /**
     * Renders an {@link ArchitectureReport} as a self-contained HTML document.
     */
    public String renderHtml(ArchitectureReport report) {
        return renderHtml(report, report.getLanguageTag());
    }

    public String renderHtml(ArchitectureReport report, String language) {
        return renderHtml(report, language, report.getNodeReasons());
    }

    public String renderHtml(ArchitectureReport report, String language, Map<String, String> nodeReasons) {
        var labels = new DecisionReportLabels(language);
        StringBuilder html = new StringBuilder();

        html.append("<!DOCTYPE html>\n<html lang=\"").append(labels.german() ? "de" : "en").append("\">\n<head>\n");
        html.append("  <meta charset=\"UTF-8\">\n");
        html.append("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n");
        html.append("  <title>").append(labels.architectureAnalysisTitle()).append("</title>\n");
        html.append("  <style>\n");
        html.append("    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif; ");
        html.append("max-width: 960px; margin: 2rem auto; padding: 0 1rem; line-height: 1.6; color: #333; }\n");
        html.append("    h1 { color: #2c3e50; border-bottom: 2px solid #3498db; padding-bottom: 0.5rem; }\n");
        html.append("    h2 { color: #34495e; margin-top: 2rem; }\n");
        html.append("    h3 { color: #7f8c8d; }\n");
        html.append("    table { border-collapse: collapse; width: 100%; margin: 1rem 0; }\n");
        html.append("    th, td { border: 1px solid #ddd; padding: 8px; text-align: left; }\n");
        html.append("    th { background-color: #f8f9fa; font-weight: 600; }\n");
        html.append("    tr:nth-child(even) { background-color: #f2f2f2; }\n");
        html.append("    code { background: #f4f4f4; padding: 2px 6px; border-radius: 3px; font-size: 0.9em; }\n");
        html.append("    pre { background: #f8f9fa; padding: 1rem; border-radius: 4px; overflow-x: auto; }\n");
        html.append("    .mermaid { background: #fff; padding: 1rem; border: 1px solid #eee; border-radius: 4px; }\n");
        html.append("    .architecture-figure { margin: 1rem 0; overflow: auto; } .architecture-figure svg { display: block; }\n");
        html.append("    @media print { .architecture-figure { overflow: visible; } .architecture-figure svg { max-width: 100%; height: auto; } }\n");
        html.append("    hr { border: none; border-top: 1px solid #eee; margin: 2rem 0; }\n");
        html.append("    strong { color: #2c3e50; }\n");
        html.append("    .fragment-evidence {overflow-wrap:anywhere}.fragment-evidence li {margin:.4rem 0}.fragment-evidence ul {padding-inline-start:1.5rem}\n");
        html.append("    p,td,th { overflow-wrap: anywhere; } h2,h3,h4 { break-after: avoid; }\n");
        html.append("  </style>\n");
        html.append(RequirementEvidenceSection.sourceProcessStyles(report.getRequirementEvidence()));
        html.append(themes.current().htmlReportStyles());
        html.append("</head>\n<body>\n");

        var body = reportOpening(report, labels);
        var register = report.getRequirementEvidence();
        if (register != null && (!register.architectureFragments().isEmpty() || !register.organizationBlocks().isEmpty())) {
            html.append(markdownToHtml(body.toString()));
            FragmentEvidenceSection.html(html, register, labels.german());
            body.setLength(0);
        }
        var glossary = ReportGlossary.from(report, labels);
        glossary.selectPassages(register, report.getBusinessText());
        var htmlCells = new HashMap<Integer, Map<Integer, String>>();
        reportBody(body, report, nodeReasons, labels, glossary, htmlCells);
        var view = report.getArchitectureView();
        if (view == null || view.getIncludedElements().isEmpty()) {
            html.append(markdownToHtml(finishMarkdown(body, report, labels), htmlCells));
        } else {
            html.append(markdownToHtml(body.append(diagramHeading(report, labels)).toString(), htmlCells));
            var graph = PersistedDiagramProjection.project(new DiagramProjectionService(), view, labels.architectureTitle(), labels.german(), report.isCandidateReview());
            var scene = new LayeredDiagramLayoutService().layout(graph);
            // The projected scene already carries the relationship evidence recorded in the view.
            String svg = new SvgDiagramRenderer(themes).render(scene, nodeReasons, Map.of(), labels.german() ? Locale.GERMAN : Locale.ENGLISH);
            html.append("<figure class=\"architecture-figure\">").append(svg, svg.indexOf("<svg"), svg.length()).append("</figure>");
            html.append(markdownToHtml(footer(labels)));
        }

        RequirementEvidenceSection.appendHtml(html, report.getNodeAssessments(),
                report.getScores() == null ? java.util.Set.of() : report.getScores().keySet(), report.getSiblingAssessmentReviews(), labels);
        RequirementEvidenceSection.inventoryHtml(html, report.getRequirementEvidence(), labels.german(), glossary);
        glossary.writeHtml(html);
        html.append("\n</body>\n</html>\n");

        return html.toString();
    }

    /**
     * Renders an {@link ArchitectureReport} as a DOCX byte array.
     * Uses Apache POI which is already a project dependency.
     */
    public byte[] renderDocx(ArchitectureReport report) {
        return new com.taxonomy.reporting.render.document.ArchitectureReportDocxRenderer().render(report);
    }

    private static void tableHeader(StringBuilder markdown, String... headers) {
        markdown.append("| ").append(String.join(" | ", headers)).append(" |\n|")
                .append("---|".repeat(headers.length)).append("\n");
    }

    private static void table(StringBuilder markdown, List<List<String>> rows, String... headers) {
        tableHeader(markdown, headers);
        for (var row : rows) {
            markdown.append("| ").append(String.join(" | ", row.stream().map(ArchitectureReportTextRenderer::tableText).toList()))
                    .append(" |\n");
        }
        markdown.append('\n');
    }

    static List<List<String>> architectureCounts(RequirementArchitectureView view, DecisionReportLabels labels) {
        return List.of(List.of(labels.anchors(), String.valueOf(view.getTotalAnchors())),
                List.of(labels.elementCount(), String.valueOf(view.getTotalElements())),
                List.of(labels.relationshipCount(), String.valueOf(view.getTotalRelationships())),
                List.of(labels.maxHopDistance(), String.valueOf(view.getMaxHopDistance())));
    }

    static List<List<String>> graphProvenance(ViewContext view, DecisionReportLabels labels) {
        if (view == null) return List.of();
        return List.of(List.of(labels.german() ? "Zweig des Architekturgraphen" : "Architecture graph branch",
                        Objects.toString(view.basedOnBranch(), labels.unknown())),
                List.of(labels.german() ? "Commit des Architekturgraphen" : "Architecture graph commit",
                        Objects.toString(view.basedOnCommit(), labels.unknown())));
    }

    static String cardinality(ObligationJudgment judgment) {
        return judgment.observedCount() + " / " + judgment.minCount() + ".." + (judgment.maxCount() == null ? "*" : judgment.maxCount());
    }

    private static String diagramHeading(ArchitectureReport report, DecisionReportLabels labels) {
        return "## " + (report.getPendingProposals().isEmpty() ? 5 : 6) + ". " + labels.architectureDiagram() + "\n\n";
    }

    private static String footer(DecisionReportLabels labels) {
        return "---\n*" + labels.generatedNotice() + "*\n";
    }

    // ── Internal helpers ──────────────────────────────────────────────────────

    private static String formatBoundedPercentage(double value, int fractionDigits) {
        double bounded = Double.isFinite(value)
                ? Math.max(0.0, Math.min(100.0, value))
                : 0.0;
        return switch (fractionDigits) {
            case 0 -> String.format(Locale.ROOT, "%.0f%%", bounded);
            case 1 -> String.format(Locale.ROOT, "%.1f%%", bounded);
            default -> throw new IllegalArgumentException(
                    "Unsupported percentage precision: " + fractionDigits);
        };
    }

    private String formatTimestamp(Instant instant) {
        if (instant == null) return "N/A";
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'")
                .withZone(ZoneOffset.UTC)
                .format(instant);
    }

    /**
     * Simple markdown-to-HTML converter for report rendering.
     * Handles headings, tables, bold text, code, and lists.
     */
    String markdownToHtml(String markdown) {
        return markdownToHtml(markdown, Map.of());
    }

    // Typed table cells supply links independently of user-authored Markdown and HTML.
    private static String glossaryCell(ReportGlossary glossary, Map<Integer, Map<Integer, String>> htmlCells,
                                       int offset, int column, String code, String caption, String formattedCode) {
        if (!glossary.contains(code)) return formattedCode;
        if (htmlCells == null) return glossary.markdownUse(code, caption, formattedCode);
        htmlCells.computeIfAbsent(offset, key -> new HashMap<>()).put(column, glossary.htmlUse(code, caption));
        return formattedCode;
    }

    private String markdownToHtml(String markdown, Map<Integer, Map<Integer, String>> htmlCells) {
        StringBuilder html = new StringBuilder();
        boolean inTable = false;
        boolean inCodeBlock = false;

        int offset = 0;
        for (String line : markdown.split("\n")) {
            var links = htmlCells.get(offset);
            offset += line.length() + 1;
            if (line.startsWith("```")) {
                if (inCodeBlock) {
                    html.append("</pre>\n");
                    inCodeBlock = false;
                } else {
                    String lang = line.length() > 3 ? line.substring(3) : "";
                    html.append("<pre class=\"").append(escapeHtml(lang)).append("\">\n");
                    inCodeBlock = true;
                }
                continue;
            }
            if (inCodeBlock) {
                html.append(escapeHtml(line)).append("\n");
                continue;
            }

            // Close table if no longer in table row
            if (inTable && !line.startsWith("|")) {
                html.append("</tbody></table>\n");
                inTable = false;
            }

            if (line.startsWith("# ")) {
                html.append("<h1>").append(inlineFormat(line.substring(2))).append("</h1>\n");
            } else if (line.startsWith("## ")) {
                html.append("<h2>").append(inlineFormat(line.substring(3))).append("</h2>\n");
            } else if (line.startsWith("### ")) {
                html.append("<h3>").append(inlineFormat(line.substring(4))).append("</h3>\n");
            } else if (line.startsWith("#### ")) {
                html.append("<h4>").append(inlineFormat(line.substring(5))).append("</h4>\n");
            } else if (line.startsWith("|---") || line.startsWith("| ---")) {
                // Skip separator row
            } else if (line.startsWith("| ")) {
                List<String> cells = tableCells(line);
                if (!inTable) {
                    html.append("<table><thead><tr>");
                    for (String cell : cells) {
                        html.append("<th>").append(inlineFormat(cell.trim())).append("</th>");
                    }
                    html.append("</tr></thead><tbody>\n");
                    inTable = true;
                } else {
                    html.append("<tr>");
                    for (int column = 0; column < cells.size(); column++) {
                        String link = links == null ? null : links.get(column);
                        html.append("<td>").append(link != null ? link : inlineFormat(cells.get(column).trim())).append("</td>");
                    }
                    html.append("</tr>\n");
                }
            } else if (line.startsWith("- ")) {
                html.append("<li>").append(inlineFormat(line.substring(2))).append("</li>\n");
            } else if (line.startsWith("---")) {
                html.append("<hr>\n");
            } else if (line.startsWith("*") && !line.startsWith("**") && line.endsWith("*")) {
                html.append("<p><em>").append(inlineFormat(line.substring(1, line.length() - 1)))
                    .append("</em></p>\n");
            } else if (!line.isBlank()) {
                html.append("<p>").append(inlineFormat(line)).append("</p>\n");
            }
        }

        if (inTable) {
            html.append("</tbody></table>\n");
        }
        if (inCodeBlock) {
            html.append("</pre>\n");
        }

        return html.toString();
    }

    private String inlineFormat(String text) {
        return inlineFormat(text, true, true);
    }

    /** Render only authored Markdown tokens; all content is escaped at its output boundary. */
    private String inlineFormat(String text, boolean bold, boolean links) {
        StringBuilder html = new StringBuilder();
        for (int i = 0; i < text.length();) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()
                    && "\\`*_{}[]<>()#+-.!|~&".indexOf(text.charAt(i + 1)) >= 0) {
                html.append(escapeHtml(text.substring(i + 1, i + 2)));
                i += 2;
                continue;
            }
            if (c == '`') {
                int length = 1;
                while (i + length < text.length() && text.charAt(i + length) == '`') length++;
                int end = codeSpanEnd(text, i, length);
                if (end >= 0) {
                    html.append("<code>").append(escapeHtml(codeText(text.substring(i + length, end))))
                            .append("</code>");
                    i = end + length;
                    continue;
                }
                html.append(escapeHtml(text.substring(i, i + length)));
                i += length;
                continue;
            }
            if (bold && text.startsWith("**", i)) {
                int end = text.indexOf("**", i + 2);
                if (end > i + 2) {
                    html.append("<strong>").append(inlineFormat(text.substring(i + 2, end), false, links))
                            .append("</strong>");
                    i = end + 2;
                    continue;
                }
            }
            if (links && c == '[') {
                int labelEnd = text.indexOf("](", i + 1);
                int end = labelEnd < 0 ? -1 : linkEnd(text, labelEnd + 2);
                if (end >= 0) {
                    String destination = text.substring(labelEnd + 2, end);
                    if (safeLink(destination)) {
                        html.append("<a href=\"").append(escapeHtml(destination)).append("\">")
                                .append(inlineFormat(text.substring(i + 1, labelEnd), bold, false))
                                .append("</a>");
                    } else {
                        html.append(escapeHtml(text.substring(i, end + 1)));
                    }
                    i = end + 1;
                    continue;
                }
                // No later complete link is possible; avoid rescanning long literal bracket runs.
                links = false;
            }
            html.append(escapeHtml(String.valueOf(c)));
            i++;
        }
        return html.toString();
    }

    private boolean safeLink(String destination) {
        try {
            var uri = new java.net.URI(destination);
            String scheme = uri.getScheme();
            return scheme != null && Set.of("https", "http", "mailto")
                    .contains(scheme.toLowerCase(Locale.ROOT));
        } catch (java.net.URISyntaxException exception) {
            return false;
        }
    }

    private int linkEnd(String text, int start) {
        int depth = 1;
        for (int i = start; i < text.length(); i++) {
            if (text.charAt(i) == '(') depth++;
            else if (text.charAt(i) == ')' && --depth == 0) return i;
        }
        return -1;
    }

    /** Pipes escaped by table authors or inside code spans are content, not separators. */
    private List<String> tableCells(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        for (int i = 1; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\' && i + 1 < line.length()) {
                cell.append(c).append(line.charAt(++i));
            } else if (c == '`') {
                int length = 1;
                while (i + length < line.length() && line.charAt(i + length) == '`') length++;
                int end = codeSpanEnd(line, i, length);
                if (end >= 0) {
                    // Table escaping is separate from literal code content, including backslashes.
                    cell.append(line, i, i + length)
                            .append(line.substring(i + length, end).replace("\\|", "|"))
                            .append(line, end, end + length);
                    i = end + length - 1;
                } else {
                    cell.append("`".repeat(length));
                    i += length - 1;
                }
            } else if (c == '|') {
                cells.add(cell.toString());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        if (!cell.toString().isBlank()) cells.add(cell.toString());
        return cells;
    }

    static String relationshipReasons(RequirementRelationshipView relation) {
        return relationshipReasons(relation, new DecisionReportLabels("en"));
    }

    static String relationshipReasons(RequirementRelationshipView relation, DecisionReportLabels labels) {
        var metadata = new com.taxonomy.diagram.DiagramRelationMetadata(relation.getRelationId(),
                relation.getOrigin(), relation.getRecordedConfidence(), relation.getIncludedBecause(),
                relation.getDerivationReason(), relation.getPresenceReason(), relation.getSeedType(),
                relation.getRequirementEvidence(), relation.getOrigin() == com.taxonomy.dto.RelationOrigin.FRAGMENT_PROPOSAL,
                relation.getFragmentProposal());
        return String.join("; ", com.taxonomy.export.DiagramPresentation.relationshipDetails(metadata, labels.german()));
    }

    static String proposalReasons(RelationProposalDto proposal) {
        return proposalReasons(proposal, new DecisionReportLabels("en"));
    }

    static String proposalReasons(RelationProposalDto proposal, DecisionReportLabels labels) {
        List<String> reasons = new ArrayList<>();
        if (proposal.getRationale() != null) reasons.add((labels.german() ? "Begründung: " : "Rationale: ") + proposal.getRationale());
        if (proposal.getProvenance() != null) reasons.add((labels.german() ? "Herkunft: " : "Provenance: ") + proposal.getProvenance());
        if (proposal.getExplanationBasis() != null) reasons.add(labels.explanation() + ": " + proposal.getExplanationBasis());
        return String.join("; ", reasons);
    }

    /** Keep source text and model-proposed actions literal in Markdown and its HTML rendering. */
    private static String literalMarkdown(String text) {
        StringBuilder escaped = new StringBuilder();
        for (char c : normalizedTableText(text).toCharArray()) {
            if ("\\`*_{}[]<>()#+-.!|~&".indexOf(c) >= 0) escaped.append('\\');
            escaped.append(c);
        }
        return escaped.toString();
    }

    private static String tableCode(String value) {
        String text = normalizedTableText(value).replace("|", "\\|");
        int maximum = 0;
        int run = 0;
        for (int i = 0; i < text.length(); i++) {
            run = text.charAt(i) == '`' ? run + 1 : 0;
            maximum = Math.max(maximum, run);
        }
        String delimiter = "`".repeat(maximum + 1);
        return delimiter + (text.startsWith("`") || text.endsWith("`") ? " " + text + " " : text) + delimiter;
    }

    private static String codeText(String text) {
        // Padding permits literal backticks at either end of a Markdown code span.
        if (text.startsWith(" ") && text.endsWith(" ") && !text.isBlank())
            return text.substring(1, text.length() - 1);
        return text;
    }

    private static String tableText(String value) {
        String text = normalizedTableText(value);
        StringBuilder escaped = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '`') {
                int length = 1;
                while (i + length < text.length() && text.charAt(i + length) == '`') length++;
                int end = codeSpanEnd(text, i, length);
                if (end >= 0) {
                    escaped.append(text.substring(i, end + length).replace("|", "\\|"));
                    i = end + length - 1;
                    continue;
                }
                escaped.append("\\`".repeat(length));
                i += length - 1;
                continue;
            }
            if (c == '\\' || c == '|' || c == '`') escaped.append('\\');
            escaped.append(c);
        }
        return escaped.toString();
    }

    private static String normalizedTableText(String value) {
        return value == null ? "—" : value.replace('\n', ' ').replace('\r', ' ');
    }

    /** Code delimiters match an entire backtick run, never part of a longer one. */
    private static int codeSpanEnd(String text, int start, int length) {
        for (int i = start + length; i < text.length(); i++) {
            if (text.charAt(i) != '`') continue;
            int run = 1;
            while (i + run < text.length() && text.charAt(i + run) == '`') run++;
            if (run == length) return i;
            i += run - 1;
        }
        return -1;
    }

    private static void appendPatternEvidence(StringBuilder md, DetectedPattern pattern, DecisionReportLabels labels) {
        if (!pattern.getExpectedSteps().isEmpty()) md.append("\n").append(labels.expectedSteps()).append(": ")
                .append(String.join(", ", pattern.getExpectedSteps())).append("\n\n");
        if (!pattern.getPresentSteps().isEmpty()) md.append("\n").append(labels.retainedSteps()).append(": ")
                .append(String.join(", ", pattern.getPresentSteps())).append("\n\n");
    }

    private String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;")
                   .replace("<", "&lt;")
                   .replace(">", "&gt;")
                   .replace("\"", "&quot;");
    }
}
