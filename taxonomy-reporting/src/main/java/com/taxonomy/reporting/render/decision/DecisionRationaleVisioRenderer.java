package com.taxonomy.reporting.render.decision;

import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.diagram.VisioDrawingOptions;
import com.taxonomy.export.VisioDecisionTree;
import com.taxonomy.export.VisioDiagramService;
import com.taxonomy.export.VisioPackageBuilder;
import com.taxonomy.extension.api.report.ReportFormatDescriptor;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.extension.api.report.ReportRenderResult;
import com.taxonomy.extension.api.report.ReportRendererExtension;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionRationaleReportPlugin;
import com.taxonomy.reporting.api.decision.DecisionReportOptions.Section;
import com.taxonomy.visio.VisioExportMetadata;
import com.taxonomy.visio.VisioDocument;
import com.taxonomy.visio.VisioLoss;
import com.taxonomy.visio.VisioProperty;
import com.taxonomy.visio.VisioShape;
import org.springframework.beans.factory.ObjectProvider;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native Visio drawings from the same captured hierarchy and architecture as the other decision reports. */
public class DecisionRationaleVisioRenderer implements ReportRendererExtension {
    private static final ReportFormatDescriptor DESCRIPTOR = new ReportFormatDescriptor(
            "visio", "Visio", "vsdx", "application/vnd.ms-visio.drawing", true);

    private final VisioDiagramService diagrams;
    private final VisioPackageBuilder packages;

    public DecisionRationaleVisioRenderer(ObjectProvider<VisioDiagramService> diagrams,
                                           ObjectProvider<VisioPackageBuilder> packages) {
        this.diagrams = diagrams.getIfAvailable(VisioDiagramService::new);
        this.packages = packages.getIfAvailable(VisioPackageBuilder::new);
    }

    @Override public String reportTypeId() { return DecisionRationaleReportPlugin.REPORT_TYPE_ID; }
    @Override public Class<?> reportModelType() { return DecisionRationaleReport.class; }
    @Override public ReportFormatDescriptor descriptor() { return DESCRIPTOR; }

    @Override
    public ReportRenderResult render(ReportRenderContext context) {
        var report = context.payloadAs(DecisionRationaleReport.class);
        var labels = DecisionReportLabels.forReport(report);
        boolean german = labels.german();
        var evidence = new DecisionNodeEvidence(report);
        var options = report.scope().options();
        // Visio always draws the recorded hierarchy for the selected taxonomies.
        var nodes = report.scope().decisionTree().rows().stream()
                .map(row -> new VisioDecisionTree.Node(row.depth(), row.code(), row.title(), row.score(),
                        evidence.node(row.code()).evidence().text(),
                        options.showResponsibilities() ? row.responsibility() : null,
                        row.finding() == null ? null : row.finding().state().name(),
                        row.finding() == null ? null : DecisionNodeEvidence.status(row, labels))).toList();
        DiagramModel architecture = options.includes(Section.ARCHITECTURE) && report.architecture() != null
                ? report.architecture().diagram() : null;
        if (architecture == null) {
            architecture = new DiagramModel(report.title(), List.of(), List.of(), new DiagramLayout("LR", false));
        } else if (!options.showResponsibilities()) {
            // A frozen architecture can already contain assignments independent of the decision tree.
            var visibleNodes = architecture.nodes().stream().map(node -> new DiagramNode(node.id(), node.label(),
                    node.type(), node.relevance(), node.anchor(), node.layer(), node.depth(), node.selectedForImpact(),
                    node.parentId(), node.container(), null, node.missingMeasurements(), node.catalogueUuid(), node.catalogueOrigin(), node.catalogueTerm(), node.fragmentProposal())).toList();
            architecture = new DiagramModel(architecture.title(), visibleNodes, architecture.edges(), architecture.layout());
        }
        var drawingOptions = options.visio() == null ? VisioDrawingOptions.screen(german) : options.visio().drawingOptions(german);
        // The authorized graph is already scoped. As in Word and Excel, the proposal covers the requirement.
        var design = options.includes(Section.ARCHITECTURE) && report.architecture() != null
                ? report.architecture().functionalDesign() : null;
        boolean available = design != null && !design.steps().isEmpty() && design.matches(report.requirement());
        boolean includeDesign = available && drawingOptions.appendix();
        if (nodes.isEmpty() && architecture.nodes().isEmpty() && !includeDesign) {
            throw new IllegalArgumentException("The selection contains no Visio drawing.");
        }
        var documentProperties = new LinkedHashMap<String, VisioProperty>();
        documentProperties.put("taxonomy.requirementText", VisioProperty.text(report.requirement()));
        var metadata = report.metadata();
        if (metadata != null) {
            put(documentProperties, "snapshotId", metadata.analysisSnapshotId());
            put(documentProperties, "snapshotStatus", metadata.analysisStatus());
            put(documentProperties, "analysisSha256", metadata.analysisSnapshotFingerprintSha256());
            put(documentProperties, "projectId", metadata.projectId());
            put(documentProperties, "requirementId", metadata.requirementId());
            put(documentProperties, "requirementVersionId", metadata.requirementVersionId());
            put(documentProperties, "requirementVersion", metadata.requirementVersionNumber());
            put(documentProperties, "snapshotCreatedAt", metadata.analysisCreatedAt());
            put(documentProperties, "workspaceId", metadata.workspaceId());
            put(documentProperties, "branch", metadata.branch());
        }
        put(documentProperties, "reportStatus", report.status());
        documentProperties.put("taxonomy.analysisComplete", VisioProperty.bool(report.scope().analysisComplete()));
        documentProperties.put("taxonomy.selectionComplete", VisioProperty.bool(report.scope().selectionComplete()));
        var reviewed = report.scope().decisionTree().candidateReview();
        var shownWarnings = reviewed == null ? List.<String>of() : reviewed.diagnostics(german);
        boolean omittedWarnings = !shownWarnings.containsAll(report.warnings())
                || report.architecture() != null && !report.architecture().unresolvedGaps().isEmpty();
        var losses = omittedWarnings ? List.of(new VisioLoss("document",
                metadata == null || metadata.analysisSnapshotId() == null ? "" : metadata.analysisSnapshotId(),
                "warnings", "OMITTED", "Report warnings and architecture unresolved gaps are outside the visual handoff profile; "
                + "consult the complete JSON or Word report for the same snapshot and selection.")) : List.<VisioLoss>of();
        String summary = analysisSummary(report, labels, omittedWarnings);
        if (available) {
            if (includeDesign && !options.taxonomyRoots().isEmpty()) {
                summary += "\n" + (german ? "Die Katalogauswahl gilt für die Elemente. Der Fachentwurf gilt für die gesamte Anforderung."
                        : "The catalogue selection filters elements. The functional design covers the entire requirement.");
            }
            summary += "\n" + (includeDesign
                    ? (german ? "Fachentwurf und Belegstellen im Anhang." : "Functional design and sources in the appendix.")
                    : (german ? "Für den Fachentwurf den Anhang beim Export auswählen."
                            : "Select the appendix when exporting to include the functional design."));
        }
        put(documentProperties, "analysisSummary", summary);
        var elements = new LinkedHashMap<String, Map<String, VisioProperty>>();
        var relations = new LinkedHashMap<String, Map<String, VisioProperty>>();
        if (options.includes(Section.ARCHITECTURE) && report.architecture() != null) {
            report.architecture().nodeReasons().forEach((id, reason) ->
                    elements.put(id, Map.of("taxonomy.presenceReason", VisioProperty.text(reason))));
            report.architecture().relationReasons().forEach((id, fields) -> {
                var properties = new LinkedHashMap<String, VisioProperty>();
                put(properties, "selectionReason", fields.get("presenceReason"));
                put(properties, "decisionRationale", fields.get("decisionComment"));
                relations.put(id, properties);
            });
        }
        var register = includeDesign && options.includes(Section.EVIDENCE)
                ? com.taxonomy.export.ArchitecturePdfRenderer.DocumentSource.select(report.requirementEvidence(),
                        report.requirement(), report.scope().selectedNodeCodes()) : null;
        var drawing = diagrams.convert(architecture, new VisioExportMetadata(documentProperties, elements, relations, losses, german,
                includeDesign ? design : null, register == null ? List.of() : register.duties()),
                new VisioDecisionTree(nodes, german), drawingOptions);
        // Drawing profiles can omit appendices; saved completeness must still be visible on their pages.
        addDrawingSummary(drawing, summary);
        try {
            return new ReportRenderResult(packages.build(drawing));
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not export the decision drawings as Visio", failure);
        }
    }

    private static String analysisSummary(DecisionRationaleReport report, DecisionReportLabels labels, boolean omittedWarnings) {
        boolean german = labels.german();
        var metadata = report.metadata();
        var lines = new ArrayList<String>();
        lines.add((german ? "Gespeicherter Analysestatus: " : "Saved analysis status: ")
                + labels.analysisState(metadata == null ? null : metadata.analysisStatus()));
        String status = switch (report.status()) {
            case FINAL -> labels.finalStatus();
            case FINAL_WITH_WARNINGS -> labels.finalWarnings();
            case DRAFT_INCOMPLETE -> labels.draft();
            case NO_RESULT -> labels.noResult();
        };
        lines.add(labels.documentStatus() + ": " + status);
        var reviewed = report.scope().decisionTree().candidateReview();
        if (reviewed != null) {
            lines.add(reviewed.summary(german));
            lines.addAll(reviewed.diagnostics(german));
        }
        lines.add((german ? "Katalogbewertung im Berichtsumfang: " : "Catalogue assessment in report scope: ")
                + (report.scope().analysisComplete() ? labels.complete() : german ? "unvollständig" : "incomplete"));
        lines.add((german ? "Auswahl: " : "Selection: ")
                + (report.scope().selectionComplete() ? labels.complete() : german ? "unvollständig" : "incomplete"));
        if (metadata != null && metadata.analysisSnapshotId() != null)
            lines.add(labels.analysisSnapshot() + ": " + metadata.analysisSnapshotId());
        if (metadata != null && metadata.requirementVersionNumber() != null)
            lines.add(labels.requirementVersion() + ": " + metadata.requirementVersionNumber());
        if (omittedWarnings) {
            lines.add(german ? "Weitere gespeicherte Hinweise sind in dieser Zeichnung nicht enthalten."
                    : "Additional recorded warnings are not included in this drawing.");
            lines.add(german ? "Prüfen Sie den vollständigen JSON- oder Word-Bericht desselben Snapshots."
                    : "Review the complete JSON or Word report for the same snapshot.");
        }
        return String.join("\n", lines);
    }

    private static void addDrawingSummary(VisioDocument drawing, String summary) {
        double height = .25 + summary.lines().count() * .20;
        var designPage = drawing.getPages().stream().filter(page -> page.isEvidencePage() && !page.getShapes().isEmpty()
                && VisioProperty.text("SUMMARY").equals(page.getShapes().getFirst().getProperties().get("taxonomy.functionalCard")))
                .findFirst();
        for (var page : drawing.getPages()) {
            if (page.isEvidencePage()) continue;
            double top = page.getShapes().stream().mapToDouble(shape -> shape.getY() + shape.getHeight() / 2).max().orElse(0);
            top = Math.max(top, page.getConnects().stream().map(connect -> connect.getTextBox())
                    .filter(java.util.Objects::nonNull).mapToDouble(box -> box.y() + box.height() / 2).max().orElse(0));
            if (page.getLegend() != null) top = Math.max(top, page.getLegend().y() + page.getLegend().height() / 2);
            long id = page.getShapes().stream().mapToLong(shape -> Long.parseLong(shape.getId())).max().orElse(0) + 1;
            var shape = new VisioShape(Long.toString(id), summary, 5.5, top + .35 + height / 2, 10, height, "Evidence", false);
            shape.getProperties().put("taxonomy.presentationOnly", VisioProperty.bool(true));
            shape.getProperties().put("taxonomy.contextBlock", VisioProperty.bool(true));
            shape.getProperties().put("taxonomy.analysisSummary", VisioProperty.text(summary));
            designPage.ifPresent(target -> shape.getProperties().put("taxonomy.functionalTarget", VisioProperty.text(target.getName())));
            page.getShapes().add(shape);
        }
    }

    private static void put(Map<String, VisioProperty> properties, String field, Object value) {
        if (value != null) properties.put("taxonomy." + field, VisioProperty.text(value.toString()));
    }
}
