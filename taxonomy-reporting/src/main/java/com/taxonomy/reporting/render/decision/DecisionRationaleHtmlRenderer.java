package com.taxonomy.reporting.render.decision;

import com.taxonomy.reporting.api.document.DecisionTreeOverview;
import com.taxonomy.reporting.render.document.DecisionTreeFigureRenderer;
import com.taxonomy.reporting.render.document.RequirementReportText;
import com.taxonomy.reporting.render.document.CatalogueReportText;
import com.taxonomy.reporting.render.document.ElementCatalogueSources;
import com.taxonomy.reporting.render.document.ArchitectureFigurePlanner;
import com.taxonomy.reporting.render.document.ArchitectureFigureRenderer;
import com.taxonomy.reporting.render.document.RequirementEvidenceSection;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.api.decision.DecisionRationaleReportPlugin;

import com.taxonomy.reporting.render.decision.DecisionChapterDiagramRenderer.DiagramPanel;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.ChildDecision;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.DecisionChapter;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.LeafCandidate;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.PathStep;
import com.taxonomy.extension.api.report.ReportFormatDescriptor;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.extension.api.report.ReportRenderResult;
import com.taxonomy.extension.api.report.ReportRendererExtension;
import org.springframework.stereotype.Component;
import com.taxonomy.export.DiagramPresentation;
import com.taxonomy.export.ExportThemeProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Produces a self-contained, print-ready HTML decision report. */
@Component
@SuppressWarnings("serial")
public class DecisionRationaleHtmlRenderer implements ReportRendererExtension {

    private static final ReportFormatDescriptor DESCRIPTOR = new ReportFormatDescriptor(
            "html", "HTML", "html", "text/html; charset=UTF-8", false);

    private final DecisionChapterDiagramRenderer diagramRenderer;
    private final ExportThemeProvider themes;

    public DecisionRationaleHtmlRenderer(DecisionChapterDiagramRenderer diagramRenderer) {
        this(diagramRenderer, ExportThemeProvider.defaults());
    }

    public DecisionRationaleHtmlRenderer(DecisionChapterDiagramRenderer diagramRenderer, ExportThemeProvider themes) {
        this.diagramRenderer = diagramRenderer;
        this.themes = java.util.Objects.requireNonNull(themes, "themes");
    }

    @Autowired
    DecisionRationaleHtmlRenderer(DecisionChapterDiagramRenderer diagramRenderer, ObjectProvider<ExportThemeProvider> themes) {
        this(diagramRenderer, themes.getIfAvailable(ExportThemeProvider::defaults));
    }

    @Override
    public String reportTypeId() {
        return DecisionRationaleReportPlugin.REPORT_TYPE_ID;
    }

    @Override
    public Class<?> reportModelType() {
        return DecisionRationaleReport.class;
    }

    @Override
    public ReportFormatDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public ReportRenderResult render(ReportRenderContext context) {
        return new ReportRenderResult(render(
                context.payloadAs(DecisionRationaleReport.class))
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public String render(DecisionRationaleReport report) {
        DecisionReportLabels labels = DecisionReportLabels.forReport(report);
        StringBuilder html = new StringBuilder(64_000);
        html.append("<!doctype html><html lang=\"")
                .append(attr(report.languageTag())).append("\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>").append(text(report.title())).append("</title>")
                .append(styles(report, labels))
                .append(RequirementEvidenceSection.sourceProcessStyles(report.requirementEvidence()))
                .append(themes.current().htmlReportStyles())
                .append("</head><body>");

        html.append("<footer class=\"running-footer\"><span>")
                .append(text(footerText(report, labels)))
                .append("</span></footer>");

        var options = report.scope().options();
        if (options.usesBriefLayout()) {
            html.append("<main class=\"report-section\"><h1>").append(text(report.title()))
                    .append("</h1>");
            var groups = DecisionReaderBrief.sections(report, labels);
            if (options.contents() != DecisionReportOptions.Contents.NONE) {
                html.append("<nav aria-label=\"").append(attr(labels.contents())).append("\"><h2>")
                        .append(text(labels.contents())).append("</h2><ul>");
                DecisionReaderBrief.navigation(groups).forEach((anchor, title) -> html.append("<li><a href=\"#")
                        .append(anchor).append("\">").append(text(title)).append("</a></li>"));
                html.append("</ul></nav>");
            }
            for (int i = 0; i < groups.size(); i++) {
                var section = groups.get(i);
                html.append("<h2 id=\"").append(DecisionReaderBrief.anchor(i)).append("\">")
                        .append(text(section.title())).append("</h2>");
                section.lines().forEach(line -> html.append("<p>").append(text(line)).append("</p>"));
                for (var subsection : section.subsections()) {
                    html.append("<h3>").append(text(subsection.title())).append("</h3>");
                    subsection.lines().forEach(line -> html.append("<p>").append(text(line)).append("</p>"));
                }
                if (i == 0) html.append("<h2>").append(text(labels.requirement())).append("</h2><div class=\"requirement-text\">")
                        .append(RequirementReportText.html(report.requirement())).append("</div>");
            }
            return html.append("</main></body></html>").toString();
        }
        var glossary = com.taxonomy.reporting.render.document.ReportGlossary.from(
                options.includes(DecisionReportOptions.Section.ARCHITECTURE) ? report.architecture() : null, labels);
        glossary.selectPassages(report.requirementEvidence(), report.requirement());
        var visibleTree = visibleTree(report);
        var nodeEvidence = DecisionNodeEvidence.withSeparateClaimSection(report);
        var reasonCodes = nodeEvidence.linkedReasonCodes();
        boolean hasTitlePage = options.includes(DecisionReportOptions.Section.TITLE_PAGE);
        if (hasTitlePage) renderTitlePage(html, report, labels);
        html.append("<section class=\"source-notice report-scope\">");
        if (!hasTitlePage) {
            html.append("<h1>").append(text(report.title())).append("</h1><div class=\"requirement-text\">")
                    .append(RequirementReportText.html(report.requirement())).append("</div>");
        }
        DecisionReportPresentation.scopeNotice(report).forEach(line -> html.append("<p>").append(text(line)).append("</p>"));
        html.append("<a href=\"#decision_source\">").append(text(labels.reportProvenance())).append("</a></section>");
        RequirementEvidenceSection.overviewHtml(html, report.requirementEvidence(), labels.german(), options.includes(DecisionReportOptions.Section.EVIDENCE));
        var navigation = new java.util.LinkedHashMap<String, String>();
        if (options.includes(DecisionReportOptions.Section.SUMMARY)) navigation.put("decision_summary", labels.executiveSummary());
        if (options.includes(DecisionReportOptions.Section.TREE)) navigation.put("decision_tree", labels.treeOverview());
        if (options.includes(DecisionReportOptions.Section.ARCHITECTURE) && report.architecture() != null) navigation.put("architecture_figures", labels.architectureOverview());
        if (options.includes(DecisionReportOptions.Section.CHAPTERS) && !report.chapters().isEmpty()) navigation.put("decision_chapters", labels.decisionChapters());
        if (options.includes(DecisionReportOptions.Section.EVIDENCE)) navigation.put("decision_evidence", labels.appendix());
        if (!reasonCodes.isEmpty()) navigation.put("decision_node_reasons", labels.recordedNodeReasons());
        if (glossary.hasEntries()) navigation.put("report_architecture_glossary", glossary.title());
        if (options.contents() != DecisionReportOptions.Contents.NONE) {
            html.append("<nav aria-label=\"").append(attr(labels.contents())).append("\"><h2>").append(text(labels.contents())).append("</h2><ul>");
            navigation.forEach((id, title) -> html.append("<li><a href=\"#").append(id).append("\">").append(text(title)).append("</a></li>"));
            if (options.contents() == DecisionReportOptions.Contents.FULL && options.includes(DecisionReportOptions.Section.CHAPTERS))
                report.chapters().forEach(chapter -> html.append("<li><a href=\"#chapter-").append(chapter.number()).append("\">").append(text(chapter.parentCode())).append("</a></li>"));
            html.append("</ul></nav>");
        }
        if (options.includes(DecisionReportOptions.Section.SUMMARY)) {
            html.append("<div id=\"decision_summary\">");
            if (options.profile() == DecisionReportOptions.Profile.COMPACT) {
                html.append("<h2>").append(text(labels.executiveSummary())).append("</h2><p>").append(text(report.executiveSummary().conciseConclusion())).append("</p>");
                DecisionReportPresentation.compactReasons(report).forEach(line -> html.append("<p>").append(text(line)).append("</p>"));
                var summaryCodes = new java.util.LinkedHashSet<String>();
                report.scope().decisionTree().rows().stream().filter(row -> row.depth() == 0).forEach(row -> summaryCodes.add(row.code()));
                report.leadingLeaves().forEach(leaf -> summaryCodes.add(leaf.code()));
                renderNodeKey(html, summaryCodes, reasonCodes, java.util.Map.of(), labels);
            }
            else renderExecutiveSummary(html, report, labels, reasonCodes);
            html.append("</div>");
        }
        RequirementEvidenceSection.appendHtml(html, report.nodeAssessments(), report.scope().selectedNodeCodes(),
                report.siblingAssessmentReviews(), labels);
        if (options.includes(DecisionReportOptions.Section.TREE)) renderTree(html, report, labels, reasonCodes, visibleTree);
        if (options.includes(DecisionReportOptions.Section.ARCHITECTURE) && report.architecture() != null) {
            var architecture = report.architecture();
            html.append("<section id=\"architecture_figures\"><h2>").append(text(labels.architectureOverview())).append("</h2><p>")
                    .append(text(architecture.scope())).append("</p>");
            if (architecture.recommendation() != null && !architecture.recommendation().isBlank()) {
                html.append("<h3>").append(text(labels.recommendation())).append("</h3><p>")
                        .append(text(architecture.recommendation())).append("</p>");
            }
            if (!architecture.unresolvedGaps().isEmpty()) {
                html.append("<h3>").append(text(labels.gaps())).append("</h3><ul>");
                architecture.unresolvedGaps().forEach(gap -> html.append("<li>").append(text(com.taxonomy.export.GeneratedDiagnosticText.display(gap, labels.german()))).append("</li>"));
                html.append("</ul>");
            }
            for (var section : DecisionReportPresentation.functionalDetails(report, labels.german())) {
                html.append("<h3>").append(text(section.title())).append("</h3>");
                section.lines().forEach(line -> html.append("<p>").append(text(line)).append("</p>"));
            }
            if (!architecture.scene().isEmpty()) {
                var overview = ArchitectureFigurePlanner.overview(architecture.diagram(), architecture.scene());
                var figure = new ArchitectureFigureRenderer().render(overview, report.languageTag(), options.showResponsibilities());
                html.append("<figure class=\"architecture-figure\"><img alt=\"")
                        .append(attr(figure.altDescription())).append("\" src=\"data:image/png;base64,")
                        .append(java.util.Base64.getEncoder().encodeToString(figure.png()))
                        .append("\"><figcaption>").append(text(figure.caption())).append("</figcaption></figure>");
            }
            html.append("<table><thead><tr><th>").append(text(labels.node())).append("</th><th>")
                    .append(text(labels.titleLabel())).append("</th><th>").append(text(labels.score())).append("</th></tr></thead><tbody>");
            architecture.elements().forEach(e -> html.append("<tr><td>").append(glossary.htmlUse(e.id(), glossary.elementCaption())).append("</td><td>")
                    .append(text(e.title())).append("</td><td>")
                    .append(e.relevance() == null ? text(labels.notEvaluated()) : percent(e.relevance() * 100))
                    .append("</td></tr>"));
            html.append("</tbody></table>");
            if (architecture.elements().stream().anyMatch(element -> element.catalogueOrigin() != null)) {
                html.append("<h3>").append(text(labels.catalogueAttribution())).append("</h3><table class=\"catalogue-sources\"><thead><tr>");
                ElementCatalogueSources.headings(labels).forEach(label -> html.append("<th>").append(text(label)).append("</th>"));
                html.append("</tr></thead><tbody>");
                architecture.elements().stream().filter(element -> element.catalogueOrigin() != null).forEach(element -> {
                    html.append("<tr>");
                    ElementCatalogueSources.row(element.id(), element.catalogueOrigin()).forEach(value ->
                            html.append("<td>").append(text(value)).append("</td>"));
                    html.append("</tr>");
                });
                html.append("</tbody></table>");
            }
            html.append("<ul>");
            architecture.relations().forEach(e -> {
                String caption = glossary.relationCaption(e.sourceId(), e.targetId(), e.type());
                html.append("<li>").append(glossary.htmlUse(e.sourceId(), caption)).append(" → ")
                        .append(glossary.htmlUse(e.targetId(), caption)).append(" · ").append(text(e.type())).append("</li>");
            });
            html.append("</ul>");
            if (!architecture.nodeReasons().isEmpty()) {
                html.append("<div class=\"recorded-reasons\"><h3>").append(text(labels.recordedNodeReasons())).append("</h3>");
                architecture.nodeReasons().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                        .forEach(entry -> html.append("<h4>").append(text(entry.getKey())).append("</h4><p>")
                                .append(text(DecisionReportPresentation.nodeReason(entry.getValue(), labels))).append("</p>"));
                html.append("</div>");
            }
            if (!architecture.diagram().edges().isEmpty()) {
                html.append("<div class=\"recorded-reasons\"><h3>").append(text(labels.relationshipProvenance())).append("</h3>");
                architecture.diagram().edges().forEach(edge -> {
                    html.append("<article class=\"relationship-evidence\"><h4>")
                            .append(text(edge.id() + " · " + edge.sourceId() + " → " + edge.targetId()))
                            .append("</h4>");
                    DiagramPresentation.relationshipReportDetails(edge.metadata(),
                            architecture.relationReasons().get(edge.id()), labels.german())
                            .forEach(detail -> html.append("<p>").append(text(detail)).append("</p>"));
                    html.append("</article>");
                });
                html.append("</div>");
            }
            var owners = architecture.diagram().nodes().stream().filter(node -> node.responsibility() != null).toList();
            if (options.showResponsibilities() && !owners.isEmpty()) {
                html.append("<h3>").append(text(labels.organizationalResponsibilities())).append("</h3><dl class=\"evidence-list\">");
                owners.forEach(node -> evidence(html, node.id(), node.responsibility().name() + " · "
                        + labels.responsibilityUnitId() + ": " + node.responsibility().unitId() + " · "
                        + labels.responsibilitySource() + ": " + node.responsibility().sourceId()));
                html.append("</dl>");
            }
            var saved = architecture.evidence();
            html.append("<h3>").append(text(labels.architectureProvenance())).append("</h3><dl class=\"evidence-list\">");
            evidence(html, labels.analysisSnapshot(), saved.snapshotId());
            evidence(html, labels.graphDigest(), saved.graphSha256());
            evidence(html, labels.repository(), saved.repositoryId());
            evidence(html, labels.workspace(), saved.workspaceId());
            evidence(html, labels.branch(), saved.branch());
            evidence(html, labels.basedOnCommit(), saved.commit());
            evidence(html, labels.analysisProvider(), saved.provider());
            evidence(html, labels.analysisModel(), labels.modelName(saved.model()));
            evidence(html, labels.recordedTaxonomyDigest(), saved.taxonomyFingerprint());
            html.append("</dl>");
            html.append("</section>");
        }
        if (options.includes(DecisionReportOptions.Section.CHAPTERS) && !report.chapters().isEmpty()) { html.append("<div id=\"decision_chapters\">"); renderChapters(html, report, labels, visibleTree); html.append("</div>"); }
        renderRecordedReasons(html, nodeEvidence, labels);
        if (options.includes(DecisionReportOptions.Section.EVIDENCE)) { html.append("<div id=\"decision_evidence\">"); renderAppendix(html, report, labels);
            RequirementEvidenceSection.inventoryHtml(html, report.requirementEvidence(), labels.german(), glossary); html.append("</div>"); }
        glossary.writeHtml(html);
        AdministrativeReferenceSection.html(html, report.administrativeReferences(), labels.german());
        html.append("<section id=\"decision_source\" class=\"report-section source-notice\"><h2>")
                .append(text(labels.reportProvenance())).append("</h2>");
        if (hasTitlePage) renderTitleMetadata(html, report, labels);
        DecisionReportPresentation.sourceDetails(report).forEach(line -> html.append("<p>").append(text(line)).append("</p>"));
        html.append("</section></body></html>");
        return html.toString();
    }

    private void renderRecordedReasons(StringBuilder html, DecisionNodeEvidence evidence, DecisionReportLabels labels) {
        if (evidence.linkedReasonCodes().isEmpty()) return;
        html.append("<section class=\"report-section recorded-reasons\" id=\"decision_node_reasons\"><h2>")
                .append(text(labels.recordedNodeReasons())).append("</h2>");
        evidence.linkedReasonCodes().stream().sorted().forEach(code -> {
            var node = evidence.node(code);
            html.append("<h3 id=\"").append(DecisionNodeEvidence.reasonBookmark(code)).append("\">")
                    .append(text(code + " · " + node.row().title())).append("</h3><p class=\"muted\">")
                    .append(text(DecisionNodeEvidence.source(node.evidence(), labels))).append("</p><p>")
                    .append(text(DecisionReportPresentation.reason(node.evidence().text(), node.evidence().source(), labels))).append("</p>");
        });
        html.append("</section>");
    }

    private static DecisionTreeOverview visibleTree(DecisionRationaleReport report) {
        var tree = report.scope().decisionTree();
        if (report.scope().options().showResponsibilities() || tree.rows().stream().noneMatch(row -> row.responsibility() != null))
            return tree;
        return new DecisionTreeOverview(tree.rows().stream().map(row -> new DecisionTreeOverview.DecisionTreeRow(
                row.depth(), row.code(), row.title(), row.score(), row.disposition(), row.chapterNumber(), row.bookmark(), null, row.finding()))
                .toList(), tree.warnings(), tree.candidateReview());
    }

    private void renderTree(StringBuilder html, DecisionRationaleReport report, DecisionReportLabels labels,
            java.util.Set<String> reasonCodes, DecisionTreeOverview tree) {
        html.append("<section id=\"decision_tree\"><h2>").append(text(labels.treeOverview())).append("</h2>");
        if (report.scope().options().showResponsibilities() && tree.responsibilitiesByCode().isEmpty())
            html.append("<p>").append(text(labels.noResponsibilities())).append("</p>");
        var chapters = new java.util.LinkedHashMap<String, Integer>();
        if (report.scope().options().includes(DecisionReportOptions.Section.CHAPTERS))
            report.chapters().forEach(chapter -> chapters.put(chapter.parentCode(), chapter.number()));
        if (report.scope().options().treeLayout() == DecisionReportOptions.TreeLayout.TABLE) {
            html.append("<table><thead><tr><th>").append(text(labels.node())).append("</th><th>").append(text(labels.score()))
                    .append("</th><th>").append(text(labels.disposition())).append("</th><th>").append(text(labels.chapter()))
                    .append("</th></tr></thead><tbody>");
            for (var row : tree.rows()) {
                html.append("<tr><td style=\"padding-left:").append(Math.min(12, row.depth()) * 12 + 8).append("px\">")
                        .append(text(row.code() + " · " + row.title()));
                var owner = row.responsibility();
                if (owner != null) html.append("<br><span style=\"border-left:4px solid ").append(owner.color())
                        .append(";padding-left:6px\">").append(text(labels.responsibility() + ": " + owner.name())).append("</span>");
                html.append("</td><td>").append(row.score() == null ? row.finding() == null ? text(labels.notEvaluated()) : "—" : com.taxonomy.dto.AnalysisPercentages.display(row.score()))
                        .append("</td><td>").append(text(DecisionNodeEvidence.status(row, labels))).append("</td><td>");
                renderNodeActions(html, row.code(), reasonCodes, chapters, labels);
                html.append("</td></tr>");
            }
            html.append("</tbody></table>");
        } else {
            var panels = new DecisionTreeFigureRenderer().render(tree, report.languageTag(), report.scope().options().treeLayout());
            for (var panel : panels) {
                html.append("<figure class=\"tree-figure ").append(panel.a3() ? "a3" : "a4")
                        .append("\" style=\"break-inside:avoid\">").append(panel.svg()).append("<figcaption>")
                        .append(text(panel.rootCode()));
                renderNodeKey(html, panel.nodeCodes(), reasonCodes, chapters, labels);
                html.append("</figcaption></figure>");
            }
        }
        html.append("</section><style>.tree-figure svg{width:100%;height:auto}.source-notice{overflow-wrap:anywhere} @page treeA4{size:A4 landscape} @page treeA3{size:A3 landscape} @media print{.tree-figure.a4{page:treeA4}.tree-figure.a3{page:treeA3}}</style>");
    }

    private void renderNodeKey(StringBuilder html, Iterable<String> codes, java.util.Set<String> reasonCodes,
            java.util.Map<String, Integer> chapters, DecisionReportLabels labels) {
        var links = new StringBuilder();
        for (String code : codes) {
            if (!reasonCodes.contains(code) && !chapters.containsKey(code)) continue;
            if (!links.isEmpty()) links.append(" · ");
            renderNodeActions(links, code, reasonCodes, chapters, labels);
        }
        if (!links.isEmpty()) html.append("<p class=\"tree-actions\">").append(links).append("</p>");
    }

    private void renderNodeActions(StringBuilder html, String code, java.util.Set<String> reasonCodes,
            java.util.Map<String, Integer> chapters, DecisionReportLabels labels) {
        if (reasonCodes.contains(code)) {
            html.append("<a href=\"#").append(DecisionNodeEvidence.reasonBookmark(code)).append("\">")
                    .append(text(code + " · " + labels.rationale())).append("</a>");
        }
        var chapter = chapters.get(code);
        if (chapter != null) {
            if (reasonCodes.contains(code)) html.append(" · ");
            html.append("<a href=\"#chapter-").append(chapter).append("\">")
                    .append(text(labels.chapter() + " " + chapter)).append("</a>");
        }
    }

    private void renderTitlePage(
            StringBuilder html,
            DecisionRationaleReport report,
            DecisionReportLabels labels) {
        html.append("<section class=\"title-page\">")
                .append("<div class=\"brand-rule\"></div>")
                .append("<div class=\"eyebrow\">").append(text(labels.evidenceEyebrow())).append("</div>")
                .append("<h1>").append(text(report.title())).append("</h1>")
                .append("<p class=\"subtitle\">").append(text(labels.subtitle())).append("</p>")
                .append("<div class=\"status status-")
                .append(attr(report.status().name().toLowerCase(Locale.ROOT)))
                .append("\">").append(text(statusLabel(report, labels))).append("</div>")
                .append("<div class=\"requirement-card\"><h2>")
                .append(text(labels.requirement())).append("</h2><div class=\"requirement-text\">")
                .append(RequirementReportText.html(report.requirement())).append("</div></div></section>");
    }

    private void renderTitleMetadata(StringBuilder html, DecisionRationaleReport report, DecisionReportLabels labels) {
        var metadata = report.metadata();
        html.append("<div class=\"metadata-grid\">");
        metadataItem(html, labels.dataVersion(), metadata.taxonomyDataVersion());
        metadataItem(html, labels.sourceFile(), metadata.taxonomyCatalogueFile());
        metadataItem(html, labels.dataDigest(), shortHash(metadata.taxonomyDataFingerprintSha256()));
        metadataItem(html, labels.hierarchyEvidence(), metadata.hierarchyFromImmutableSnapshot()
                ? labels.frozenHierarchy() : labels.liveHierarchy());
        metadataItem(html, labels.nodes(), metadata.taxonomyNodeCount() + " / " + metadata.taxonomyRootCount());
        metadataItem(html, labels.analysisSnapshot(), metadata.analysisSnapshotId());
        metadataItem(html, labels.requirementVersion(), requirementVersion(report, labels));
        metadataItem(html, labels.analysisProvider(), metadata.analysisProvider());
        metadataItem(html, labels.analysisModel(), labels.modelName(metadata.analysisModel()));
        metadataItem(html, labels.analysisCreatedAt(),
                formatInstant(metadata.analysisCreatedAt(), metadata.reportTimeZone()));
        metadataItem(html, labels.analysisCreatedBy(), metadata.analysisCreatedBy());
        metadataItem(html, labels.analysisDuration(), labels.durationMillis(metadata.analysisDurationMillis()));
        metadataItem(html, labels.generatedAt(), formatInstant(metadata.generatedAt(), metadata.reportTimeZone()));
        metadataItem(html, labels.generatedBy(), metadata.generatedBy());
        metadataItem(html, labels.applicationVersion(), metadata.taxonomyApplicationVersion());
        metadataItem(html, labels.basedOnCommit(), shortHash(metadata.basedOnCommit()));
        html.append("</div><div class=\"classification-note\">")
                .append(text(labels.methodology())).append(": ")
                .append(text(report.executiveSummary().methodologyNote()))
                .append("</div>");
    }

    private void renderExecutiveSummary(
            StringBuilder html,
            DecisionRationaleReport report,
            DecisionReportLabels labels,
            java.util.Set<String> reasonCodes) {
        html.append("<section class=\"report-section executive\"><div class=\"section-kicker\">01</div><h2>")
                .append(text(labels.executiveSummary())).append("</h2>")
                .append("<p class=\"lead\">")
                .append(text(report.executiveSummary().conciseConclusion())).append("</p>");

        LeafCandidate leading = report.executiveSummary().leadingLeaf();
        if (leading != null) {
            html.append("<div class=\"leading-leaf\"><div><span class=\"small-label\">")
                    .append(text(labels.leadingLeaf())).append("</span><strong>")
                    .append(text(leading.code())).append(" · ").append(text(leading.title()))
                    .append("</strong><span>").append(text(leading.taxonomyRoot())).append("</span>");
            renderNodeActions(html, leading.code(), reasonCodes, java.util.Map.of(), labels);
            html.append("</div><div class=\"score-orb\">")
                    .append(leading.score()).append("<small>%</small></div></div>");
        }

        if (!report.executiveSummary().path().isEmpty()) {
            html.append("<h3 id=\"decision_highest_path\">").append(text(labels.highestPath())).append("</h3>")
                    .append("<div class=\"decision-table-scroll\" role=\"region\" aria-labelledby=\"decision_highest_path\" tabindex=\"0\">")
                    .append("<table class=\"path-table\"><thead><tr><th>")
                    .append(text(labels.step())).append("</th><th>")
                    .append(text(labels.node())).append("</th><th>")
                    .append(text(labels.score())).append("</th><th>")
                    .append(text(labels.localShare())).append("</th><th>")
                    .append(text(labels.rationale())).append("</th><th>")
                    .append(text(labels.reasonSource())).append("</th></tr></thead><tbody>");
            for (PathStep step : report.executiveSummary().path()) {
                html.append("<tr><td>").append(step.position()).append("</td><td><code>")
                        .append(text(step.code())).append("</code><br><span class=\"muted\">")
                        .append(text(step.title())).append("</span></td><td>")
                        .append(score(step.absoluteScore())).append("</td><td>")
                        .append(percent(step.localSharePercent())).append("</td><td>")
                        .append(text(DecisionReportPresentation.reason(step.reason(), step.reasonSource(), labels)));
                if (reasonCodes.contains(step.code())) {
                    html.append("<br>");
                    renderNodeActions(html, step.code(), reasonCodes, java.util.Map.of(), labels);
                }
                html.append("</td><td>").append(text(reasonSource(step.reasonSource(), labels))).append("</td></tr>");
            }
            html.append("</tbody></table></div>");
        }

        if (!report.warnings().isEmpty()) {
            html.append("<div class=\"warning-box\"><h3>")
                    .append(text(labels.warnings())).append("</h3><ul>");
            report.warnings().forEach(warning -> html.append("<li>")
                    .append(text(com.taxonomy.export.GeneratedDiagnosticText.display(warning, labels.german()))).append("</li>"));
            html.append("</ul></div>");
        }
        html.append("</section>");
    }

    private void renderChapters(
            StringBuilder html,
            DecisionRationaleReport report,
            DecisionReportLabels labels, DecisionTreeOverview tree) {
        html.append("<section class=\"report-section chapter-intro\"><div class=\"section-kicker\">02</div><h2>")
                .append(text(labels.decisionChapters())).append("</h2><p>")
                .append(text(labels.german()
                        ? "Jedes Kapitel zeigt die Auswahl auf einer Katalogebene und die Bewertungen ihrer direkten Kinder."
                        : "Each chapter shows the selection at one catalogue level and the assessments of its direct children."))
                .append("</p></section>");

        var owners = tree.responsibilitiesByCode();
        for (DecisionChapter chapter : report.chapters()) {
            html.append("<section id=\"chapter-").append(chapter.number()).append("\" class=\"report-section decision-chapter\"><div class=\"chapter-number\">")
                    .append(chapter.number()).append("</div><div class=\"chapter-heading\"><div><span class=\"small-label\">")
                    .append(text(labels.parentNode())).append("</span><h2><code>")
                    .append(text(chapter.parentCode())).append("</code> · ")
                    .append(text(chapter.parentTitle())).append("</h2></div><div class=\"parent-score\">")
                    .append(score(chapter.parentScore())).append("</div></div>");
            if (chapter.parentDescription() != null && !chapter.parentDescription().isBlank()) {
                html.append("<div class=\"parent-description\">")
                        .append(CatalogueReportText.html(chapter.parentDescription())).append("</div>");
            }

            List<DiagramPanel> panels = diagramRenderer.render(chapter, report.languageTag(), owners);
            for (DiagramPanel panel : panels) {
                html.append("<figure class=\"decision-diagram\">")
                        .append(panel.svg())
                        .append("<figcaption>")
                        .append(text(labels.parentNode() + " " + chapter.parentCode()))
                        .append(panel.panelCount() > 1
                                ? " · " + panel.panelNumber() + "/" + panel.panelCount() : "")
                        .append(panel.responsibilityCaption().isEmpty() ? "" : "<br>" + text(panel.responsibilityCaption()))
                        .append("</figcaption></figure>");
            }

            html.append("<div class=\"rationale-grid\"><div><h3>")
                    .append(text(labels.decisionResult())).append("</h3><p>")
                    .append(text(chapter.decisionSummary())).append("</p></div><div><h3>")
                    .append(text(labels.comparison())).append("</h3><p>")
                    .append(text(chapter.comparativeRationale())).append("</p></div></div>")
                    .append("<h3 id=\"decision_alternatives_").append(chapter.number()).append("\">")
                    .append(text(labels.alternatives())).append("</h3>")
                    .append("<div class=\"decision-table-scroll\" role=\"region\" aria-labelledby=\"decision_alternatives_")
                    .append(chapter.number()).append("\" tabindex=\"0\">")
                    .append("<table><thead><tr><th>").append(text(labels.rank()))
                    .append("</th><th>").append(text(labels.node()))
                    .append("</th><th>").append(text(labels.score()))
                    .append("</th><th>").append(text(labels.localShare()))
                    .append("</th><th>").append(text(labels.disposition()))
                    .append("</th><th>").append(text(labels.rationale()))
                    .append("</th><th>").append(text(labels.reasonSource()))
                    .append("</th></tr></thead><tbody>");
            for (ChildDecision child : chapter.children()) {
                html.append("<tr class=\"").append(rowClass(child)).append("\"><td>")
                        .append(child.rank() == null ? "—" : child.rank()).append("</td><td><code>")
                        .append(text(child.code())).append("</code><br><span class=\"muted\">")
                        .append(text(child.title())).append("</span></td><td>")
                        .append(score(child.absoluteScore())).append("</td><td>")
                        .append(percent(child.localSharePercent())).append("</td><td>")
                        .append(text(disposition(child, labels))).append("</td><td>")
                        .append(text(DecisionReportPresentation.reason(child.reason(), child.reasonSource(), labels))).append("</td><td>")
                        .append(text(reasonSource(child.reasonSource(), labels))).append("</td></tr>");
            }
            html.append("</tbody></table></div>");
            if (!chapter.complete()) {
                html.append("<div class=\"warning-box compact\">")
                        .append(text(labels.german()
                                ? "Nicht bewertete direkte Kinder: "
                                : "Unevaluated direct children: "))
                        .append(text(String.join(", ", chapter.missingChildCodes())))
                        .append("</div>");
            }
            html.append("</section>");
        }
    }

    private void renderAppendix(
            StringBuilder html,
            DecisionRationaleReport report,
            DecisionReportLabels labels) {
        html.append("<section class=\"report-section appendix\"><div class=\"section-kicker\">03</div><h2>")
                .append(text(labels.appendix())).append("</h2>");
        if (report.scope().decisionTree().candidateReview() == null || !report.leadingLeaves().isEmpty()) html.append("<h3 id=\"decision_leaf_ranking\">").append(text(labels.leadingLeaves())).append("</h3>");
        if (report.leadingLeaves().isEmpty()) {
            if (report.scope().decisionTree().candidateReview() == null) html.append("<p>").append(text(labels.emptyLeafRanking())).append("</p>");
        } else {
            html.append("<div class=\"decision-table-scroll\" role=\"region\" aria-labelledby=\"decision_leaf_ranking\" tabindex=\"0\">")
                    .append("<table><thead><tr><th>").append(text(labels.rank()))
                    .append("</th><th>").append(text(labels.node()))
                    .append("</th><th>").append(text(labels.score()))
                    .append("</th><th>").append(text(labels.taxonomyRoot()))
                    .append("</th><th>").append(text(labels.hierarchyPath()))
                    .append("</th><th>").append(text(labels.rationale()))
                    .append("</th></tr></thead><tbody>");
            int rank = 1;
            for (LeafCandidate leaf : report.leadingLeaves()) {
                html.append("<tr><td>").append(rank++).append("</td><td><code>")
                        .append(text(leaf.code())).append("</code><br><span class=\"muted\">")
                        .append(text(leaf.title())).append("</span></td><td>")
                        .append(leaf.score()).append(" %</td><td>")
                        .append(text(leaf.taxonomyRoot())).append("</td><td>")
                        .append(text(leaf.hierarchyPath())).append("</td><td>")
                        .append(text(DecisionReportPresentation.reason(leaf.reason(), leaf.reasonSource(), labels))).append("</td></tr>");
            }
            html.append("</tbody></table></div>");
        }
        html.append("<h3>").append(text(labels.taxonomyBasis()))
                .append("</h3><dl class=\"evidence-list\">");
        evidence(html, labels.catalogue(), report.metadata().taxonomyDataSource());
        evidence(html, labels.sourceFile(), report.metadata().taxonomyCatalogueFile());
        evidence(html, labels.sourceDigest(), report.metadata().taxonomyCatalogueResourceSha256());
        evidence(html, labels.dataDigest(), report.metadata().taxonomyDataFingerprintSha256());
        evidence(html, labels.recordedTaxonomyDigest(),
                report.metadata().recordedTaxonomyFingerprintSha256());
        evidence(html, labels.promptDigest(), report.metadata().promptFingerprintSha256());
        evidence(html, labels.analysisDigest(), report.metadata().analysisSnapshotFingerprintSha256());
        evidence(html, labels.analysisSnapshot(), report.metadata().analysisSnapshotId());
        evidence(html, labels.requirementVersion(), requirementVersion(report, labels));
        evidence(html, labels.analysisCreatedAt(),
                formatInstant(report.metadata().analysisCreatedAt(), report.metadata().reportTimeZone()));
        evidence(html, labels.analysisCreatedBy(), report.metadata().analysisCreatedBy());
        evidence(html, labels.repository(), report.metadata().repositoryId());
        evidence(html, labels.workspace(), report.metadata().workspaceId());
        evidence(html, labels.branch(), report.metadata().branch());
        evidence(html, labels.basedOnCommit(), report.metadata().basedOnCommit());
        evidence(html, labels.analysisProvider(), report.metadata().analysisProvider());
        evidence(html, labels.analysisModel(), labels.modelName(report.metadata().analysisModel()));
        evidence(html, labels.analysisStatus(), labels.analysisState(report.metadata().analysisStatus()));
        evidence(html, labels.analysisDuration(), labels.durationMillis(report.metadata().analysisDurationMillis()));
        var review = report.scope().decisionTree().candidateReview();
        if (review == null) evidence(html, labels.decisionTreeCompleteness(), percent(report.metadata().completenessPercent()));
        else evidence(html, labels.candidateReview(), review.summary(labels.german()));
        html.append("</dl><h3>").append(text(labels.methodology())).append("</h3><p>")
                .append(text(report.executiveSummary().methodologyNote())).append("</p>");
        if (!report.discrepancies().isEmpty()) {
            html.append("<h3>").append(text(labels.german()
                    ? "Dokumentierte Bewertungsabweichungen"
                    : "Documented scoring discrepancies"))
                    .append("</h3><pre>")
                    .append(text(report.discrepancies().toString())).append("</pre>");
        }
        html.append("</section>");
    }

    private String styles(DecisionRationaleReport report, DecisionReportLabels labels) {
        String pageCounter = "\"" + cssString(labels.page() + " ")
                + "\" counter(page) \" " + cssString(labels.of())
                + " \" counter(pages)";
        return """
                <style>
                :root{--navy:#0b1f33;--teal:#007a78;--teal-light:#e1f4f3;--blue-light:#e9f0f7;--ink:#26303a;--muted:#64707c;--line:#cdd5dc;--paper:#fff;--warning:#fff4d6;--warning-border:#b98200}
                *{box-sizing:border-box}html{background:#eef1f4}body{margin:0 auto;max-width:1120px;background:var(--paper);color:var(--ink);font:16px/1.5 "Segoe UI",Arial,sans-serif;box-shadow:0 0 30px rgba(11,31,51,.12)}
                .running-footer{position:fixed;left:0;right:0;bottom:0;height:34px;padding:8px 18mm;border-top:1px solid var(--line);background:#fff;color:var(--muted);font-size:10px;display:flex;justify-content:space-between;z-index:20}
                .title-page,.report-section{padding:20mm 18mm 24mm}.title-page{min-height:285mm;position:relative;page-break-after:always;background:linear-gradient(150deg,#fff 0,#fff 70%,#edf7f6 100%)}
                .brand-rule{height:8px;background:linear-gradient(90deg,var(--navy) 0 72%,var(--teal) 72%);margin-bottom:36px}.eyebrow,.section-kicker,.small-label{color:var(--teal);font-weight:700;letter-spacing:.12em;text-transform:uppercase;font-size:12px}
                h1,h2,h3,h4,h5,h6{overflow-wrap:anywhere}h1{font-size:44px;line-height:1.12;color:var(--navy);max-width:800px;margin:18px 0}.subtitle{font-size:21px;color:var(--muted);max-width:760px}.status{display:inline-block;margin-top:18px;padding:8px 14px;border-radius:999px;font-weight:700;background:var(--teal-light);color:var(--teal)}.status-draft_incomplete,.status-no_result{background:var(--warning);color:#745400}
                .requirement-card{margin-top:42px;padding:20px 24px;border-left:6px solid var(--teal);background:#f6f8fa}.requirement-card>h2{margin:0 0 8px;font-size:15px;color:var(--teal);text-transform:uppercase;letter-spacing:.08em}.requirement-text{font-size:15px;overflow-wrap:anywhere}.requirement-text p{margin:0 0 .6em}.requirement-text h1,.requirement-text h2,.requirement-text h3,.requirement-text h4,.requirement-text h5,.requirement-text h6{font-size:1em;margin:.6em 0 .25em;break-after:avoid}
                .metadata-grid{display:grid;grid-template-columns:repeat(2,1fr);gap:1px;background:var(--line);border:1px solid var(--line);margin-top:30px}.metadata-item{background:#fff;padding:13px 16px}.metadata-item span{display:block;color:var(--muted);font-size:12px;text-transform:uppercase;letter-spacing:.05em}.metadata-item strong{display:block;margin-top:3px;overflow-wrap:anywhere}.classification-note{margin-top:1em;color:var(--muted);font-size:11px}
                .report-section{page-break-before:auto}.decision-chapter{page-break-before:always}.section-kicker{margin-bottom:5px}.report-section>h2{font-size:32px;color:var(--navy);margin:0 0 20px}.report-section h3{color:var(--navy);margin:26px 0 10px}.lead{font-size:20px;color:var(--navy)}
                .leading-leaf{display:flex;justify-content:space-between;align-items:center;background:var(--navy);color:#fff;padding:22px 26px;border-radius:8px;margin:24px 0}.leading-leaf strong,.leading-leaf span{display:block}.leading-leaf .small-label{color:#8de0dd}.score-orb{width:92px;height:92px;border-radius:50%;display:flex;align-items:center;justify-content:center;background:var(--teal);font-size:35px;font-weight:800}.score-orb small{font-size:18px;margin-left:2px}
                .leading-leaf a,.leading-leaf a:visited{color:#8de0dd;text-decoration:underline;text-underline-offset:.15em}.leading-leaf a:focus-visible{outline:2px solid #fff;outline-offset:3px}
                table{width:100%;border-collapse:collapse;margin:12px 0 24px;font-size:13px;page-break-inside:auto}thead{display:table-header-group}tr{page-break-inside:avoid}th{background:var(--navy);color:#fff;text-align:left;padding:9px 8px;font-weight:650}td{border-bottom:1px solid var(--line);padding:9px 8px;vertical-align:top}tbody tr:nth-child(even){background:#f7f9fa}code{font-family:"Cascadia Mono",Consolas,monospace;color:var(--navy);font-weight:700}.muted{color:var(--muted)}
                .warning-box{background:var(--warning);border-left:5px solid var(--warning-border);padding:14px 18px;margin:22px 0}.warning-box h3{margin-top:0}.warning-box.compact{font-size:13px}.chapter-number{color:var(--teal);font-weight:800;font-size:14px}.chapter-heading{display:flex;align-items:flex-start;justify-content:space-between;border-bottom:3px solid var(--navy);padding-bottom:12px}.chapter-heading>div{min-width:0}.chapter-heading h2{margin:4px 0 0;color:var(--navy);font-size:29px}.parent-score{background:var(--teal);color:#fff;padding:10px 16px;border-radius:6px;font-weight:800;font-size:24px;white-space:nowrap}.parent-description{color:var(--muted)}
                .decision-diagram{margin:24px 0;page-break-inside:avoid}.decision-diagram svg{width:100%;height:auto;border:1px solid var(--line);border-radius:6px;background:#fff}.decision-diagram figcaption{font-size:11px;color:var(--muted);text-align:right}.rationale-grid{display:grid;grid-template-columns:1fr 1.3fr;gap:22px}.rationale-grid>div{background:#f6f8fa;padding:14px 18px;border-top:4px solid var(--teal)}.rationale-grid h3{margin-top:0}.row-leading{background:var(--teal-light)!important}.row-rejected{color:var(--muted)}.row-missing{font-style:italic;color:var(--muted)}
                .evidence-list{display:grid;grid-template-columns:210px 1fr;border-top:1px solid var(--line)}.evidence-list dt,.evidence-list dd{margin:0;padding:8px;border-bottom:1px solid var(--line)}.evidence-list dt{font-weight:700;color:var(--navy)}.evidence-list dd{overflow-wrap:anywhere}pre{white-space:pre-wrap;background:#f6f8fa;padding:12px;border:1px solid var(--line)}
                .recorded-reasons p{white-space:pre-wrap;overflow-wrap:anywhere;break-inside:auto}.recorded-reasons h3,.recorded-reasons h4{break-after:avoid}.relationship-evidence{break-inside:avoid;margin-bottom:1em}.relationship-evidence p{margin:.4em 0}td{overflow-wrap:anywhere}
                @media screen{.title-page{min-height:0;padding-bottom:1.5rem}.title-page .requirement-card{margin-top:1.4rem}
                    .report-scope,.source-passage-overview{padding:1rem clamp(20px,5vw,18mm)}.report-scope{background:#f6f8fa;border-block:1px solid var(--line)}
                    .report-scope p{margin:.15rem 0}.report-scope a{display:inline-block;margin-top:.4rem}.source-notice{overflow-wrap:anywhere}}
                .architecture-figure{margin:1em 0;break-inside:avoid}.architecture-figure img{max-width:100%;height:auto}.catalogue-sources{table-layout:fixed;width:100%}.catalogue-sources td{overflow-wrap:anywhere;white-space:pre-wrap}
                @media screen and (max-width:760px){.title-page h1{font-size:2rem}body{box-shadow:none}.title-page,.report-section{padding:28px 20px}.metadata-grid,.rationale-grid{grid-template-columns:1fr}.chapter-heading{display:block}.parent-score{display:inline-block;margin-top:12px}.running-footer{display:none}}
                .architecture-figure{margin:1em 0;break-inside:avoid}.architecture-figure img{max-width:100%;height:auto}.catalogue-sources{table-layout:fixed;width:100%}.catalogue-sources td{overflow-wrap:anywhere;white-space:pre-wrap}
                @media screen and (max-width:760px){.decision-table-scroll{overflow-x:auto}#architecture_figures p{overflow-wrap:anywhere}}
                @media print{html,body{background:#fff;box-shadow:none;max-width:none}.running-footer{display:none}
                @page{size:A4;margin:14mm 12mm 18mm;@bottom-left{content:"FOOTER_TEXT";width:145mm;font:8pt Arial,sans-serif;color:#485568}@bottom-right{content:PAGE_COUNTER;font:8pt Arial,sans-serif;color:#485568;white-space:nowrap}}.title-page,.report-section{padding:12mm 10mm 18mm}.title-page{min-height:255mm;padding:8mm}.title-page .brand-rule{margin-bottom:5mm}.title-page h1{font-size:30pt;margin:3mm 0}.title-page .subtitle{font-size:14pt;margin:2mm 0}.title-page .status{margin-top:3mm}.title-page .requirement-card{margin-top:5mm;padding:3mm 4mm}#decision_source .metadata-grid{margin-top:4mm}#decision_source .metadata-item{padding:2mm 3mm;font-size:10pt;break-inside:avoid}#decision_source>p{margin:.35em 0}}
                main.report-section{overflow-wrap:anywhere}
                main.report-section>p,#architecture_figures>p{white-space:pre-wrap;overflow-wrap:anywhere}
                main.report-section>h2,main.report-section>h3{margin:1em 0 .4em;break-after:avoid}
                main.report-section>h3{color:var(--teal);font-size:1.12em}
                @media screen{main.report-section>h1{font-size:clamp(1.7rem,7.5vw,2.75rem);text-wrap:balance}
                    main.report-section>h2{font-size:clamp(1.3rem,5vw,1.7rem)}
                    main.report-section>p{margin:.5em 0}
                    main.report-section>.requirement-text{padding:.75em 1em;border-left:4px solid var(--teal);background:#f6f8fa}}
                @media print{main.report-section{padding:0;font:10.5pt/1.26 Arial,sans-serif}
                    main.report-section>h1{font-size:20pt;margin:0 0 .45em;break-after:avoid}
                    main.report-section>h2{font-size:14pt;margin:.8em 0 .35em}
                    main.report-section>p{margin:.32em 0;widows:2;orphans:2}
                    main.report-section>.requirement-text{font-size:inherit}}
                </style>
                """.replace("PAGE_COUNTER", pageCounter).replace("FOOTER_TEXT", cssString(footerText(report, labels)));
    }

    private void metadataItem(StringBuilder html, String label, String value) {
        html.append("<div class=\"metadata-item\"><span>").append(text(label))
                .append("</span><strong>").append(text(value)).append("</strong></div>");
    }

    private void evidence(StringBuilder html, String label, String value) {
        html.append("<dt>").append(text(label)).append("</dt><dd>")
                .append(text(value)).append("</dd>");
    }

    private String statusLabel(DecisionRationaleReport report, DecisionReportLabels labels) {
        return switch (report.status()) {
            case FINAL -> labels.finalStatus();
            case FINAL_WITH_WARNINGS -> labels.finalWarnings();
            case DRAFT_INCOMPLETE -> labels.draft();
            case NO_RESULT -> labels.noResult();
        };
    }

    private String disposition(ChildDecision child, DecisionReportLabels labels) {
        return labels.disposition(child.disposition(), false);
    }

    private String reasonSource(
            DecisionRationaleReport.ReasonSource source,
            DecisionReportLabels labels) {
        if (source == null) {
            return labels.missingReason();
        }
        return switch (source) {
            case AI_SCORING -> labels.aiReason();
            case DETERMINISTIC_TRACE -> labels.deterministicReason();
            case REQUIREMENT_ASSESSMENT -> labels.german() ? "Anforderungsbeurteilung" : "Requirement assessment";
            case CANDIDATE_REVIEW -> labels.candidateReview();
            case MISSING -> labels.missingReason();
        };
    }

    private String rowClass(ChildDecision child) {
        if (child.leadingSibling()) {
            return "row-leading";
        }
        return switch (child.disposition()) {
            case REJECTED -> "row-rejected";
            case NOT_EVALUATED -> "row-missing";
            default -> "";
        };
    }

    private String requirementVersion(DecisionRationaleReport report, DecisionReportLabels labels) {
        if (report.metadata().requirementVersionNumber() == null) {
            return "—";
        }
        StringBuilder value = new StringBuilder("v")
                .append(report.metadata().requirementVersionNumber());
        if (report.metadata().requirementId() != null) {
            value.append(" · ").append(labels.requirementId()).append(' ').append(report.metadata().requirementId());
        }
        if (report.metadata().projectId() != null) {
            value.append(" · ").append(labels.project()).append(' ').append(report.metadata().projectId());
        }
        return value.toString();
    }

    private String footerText(DecisionRationaleReport report, DecisionReportLabels labels) {
        return labels.generatedNotice() + " · "
                + formatInstant(report.metadata().generatedAt(), report.metadata().reportTimeZone())
                + " · " + report.metadata().generatedBy()
                + " · Taxonomy " + report.metadata().taxonomyApplicationVersion()
                + " · " + report.metadata().taxonomyDataVersion();
    }

    private String formatInstant(Instant instant, String zone) {
        if (instant == null) {
            return "—";
        }
        ZoneId zoneId;
        try {
            zoneId = ZoneId.of(zone);
        } catch (Exception ignored) {
            zoneId = ZoneOffset.UTC;
        }
        return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss z", Locale.GERMANY)
                .withZone(zoneId)
                .format(instant);
    }

    private String score(Double value) {
        return value == null ? "—" : com.taxonomy.dto.AnalysisPercentages.display(value).replace("%", " %");
    }

    private String percent(Double value) {
        if (value == null) {
            return "—";
        }
        return com.taxonomy.dto.AnalysisPercentages.display(value).replace("%", " %");
    }

    private String shortHash(String value) {
        if (value == null || value.isBlank()) {
            return "—";
        }
        return value.length() <= 16 ? value : value.substring(0, 16) + "…";
    }

    private String text(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    static String cssString(String value) {
        if (value == null) return "";
        // This CSS string is embedded in an HTML style element. A literal less-than sign
        // could close the element even when it appears inside CSS quotes.
        return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("<", "\\3C ")
                .replace("\r", "\\D ").replace("\n", "\\A ").replace("\f", "\\C ");
    }

    private String attr(String value) {
        return text(value);
    }
}
