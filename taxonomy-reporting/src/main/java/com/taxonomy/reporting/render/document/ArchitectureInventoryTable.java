package com.taxonomy.reporting.render.document;

import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.export.DiagramPresentation;
import com.taxonomy.export.DiagramProjectionService;
import com.taxonomy.export.PersistedDiagramProjection;
import com.taxonomy.extension.api.report.ReportFormatDescriptor;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.extension.api.report.ReportRenderResult;
import com.taxonomy.extension.api.report.ReportRendererExtension;
import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import com.taxonomy.reporting.render.decision.DecisionReportLanguage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/** Structured exports of the selected graph, including the original per-element catalogue evidence. */
public final class ArchitectureInventoryTable implements ReportRendererExtension {
    private static final List<String> ELEMENTS = List.of("row_kind", "id", "element_title", "kind", "parent_id", "anchor",
            "depth", "relevance", "catalogue_uuid", "catalogue_source", "catalogue_reference", "catalogue_edition",
            "responsible", "responsible_id", "responsibility_source", "reason");
    private static final List<String> RELATIONS = List.of("row_kind", "id", "catalogue_from", "relation", "catalogue_to",
            "relation_category", "relation_origin", "status", "relevance", "reason");
    public static final List<String> COLUMNS = joined(ELEMENTS, RELATIONS);
    private final boolean excel;

    public ArchitectureInventoryTable(boolean excel) {
        this.excel = excel;
    }

    @Override public ReportFormatDescriptor descriptor() {
        return excel ? new ReportFormatDescriptor("xlsx", "Excel", "xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", true)
                : new ReportFormatDescriptor("csv", "CSV", "csv", "text/csv; charset=UTF-8", false);
    }

    @Override public ReportRenderResult render(ReportRenderContext context) {
        var report = context.report();
        var labels = new DecisionReportLabels(DecisionReportLanguage.rendererLanguage(context));
        var view = report.getArchitectureView();
        var graph = view == null || view.getIncludedElements().isEmpty()
                ? new DiagramModel(labels.architectureTitle(), List.of(), List.of(), null)
                : PersistedDiagramProjection.project(new DiagramProjectionService(), view, labels.architectureTitle(), labels.german());
        return new ReportRenderResult(render(graph, DecisionReportLanguage.rendererReasons(context), Map.of(),
                Map.of(), labels.german()));
    }

    /** Snapshot metadata is repeated on every logical row so filtered or detached rows remain traceable. */
    public byte[] render(DiagramModel graph, Map<String,String> nodeReasons, Map<String,Map<String,String>> relationReasons,
                         Map<String,String> metadata, boolean german) {
        Consumer<Consumer<Map<String,String>>> elements = write -> writeElements(graph, nodeReasons, true, write);
        Consumer<Consumer<Map<String,String>>> relations = write -> writeRelations(graph, relationReasons, german, write);
        try {
            if (excel) {
                return TabularReportWriter.workbook(List.of(table(german ? "Elemente" : "Elements", ELEMENTS, metadata, elements),
                        table(german ? "Beziehungen" : "Relationships", RELATIONS, metadata, relations)));
            }
            return TabularReportWriter.csv(table("Architecture", COLUMNS, metadata, row -> {
                elements.accept(row);
                relations.accept(row);
            }));
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot export architecture inventory", ex);
        }
    }

    private static TabularReportWriter.Table table(String name, List<String> fields, Map<String,String> metadata,
                                                    Consumer<Consumer<Map<String,String>>> records) {
        var columns = joined(fields, new ArrayList<>(metadata.keySet()));
        return new TabularReportWriter.Table(name, columns, write -> records.accept(row -> write.accept(columns.stream()
                .map(key -> Objects.toString(row.getOrDefault(key, metadata.get(key)), "")).toList())));
    }

    private static List<String> joined(List<String> first, List<String> second) {
        var columns = new LinkedHashSet<>(first);
        columns.addAll(second);
        return List.copyOf(columns);
    }

    public static void writeElements(DiagramModel graph, Map<String,String> reasons, boolean includeResponsibilities,
                                     Consumer<Map<String,String>> write) {
        for (var node : graph.nodes()) {
            var row = new LinkedHashMap<String,String>();
            row.put("row_kind", node.container() ? "architecture_container" : "architecture_element");
            row.put("id", node.id());
            row.put("element_title", node.label());
            row.put("kind", node.type());
            row.put("parent_id", node.parentId());
            row.put("anchor", Boolean.toString(node.anchor()));
            if (node.depthRecorded()) row.put("depth", Integer.toString(node.depth()));
            if (node.relevanceRecorded()) row.put("relevance", Double.toString(node.relevance()));
            row.put("catalogue_uuid", node.catalogueUuid());
            var origin = node.catalogueOrigin();
            if (origin != null) {
                row.put("catalogue_source", origin.source());
                row.put("catalogue_reference", origin.reference());
                row.put("catalogue_edition", origin.edition());
            }
            if (includeResponsibilities && node.responsibility() != null) {
                row.put("responsible", node.responsibility().name());
                row.put("responsible_id", node.responsibility().unitId());
                row.put("responsibility_source", node.responsibility().sourceId());
            }
            row.put("reason", reasons.get(node.id()));
            write.accept(row);
        }
    }

    public static void writeRelations(DiagramModel graph, Map<String,Map<String,String>> reasons, boolean german,
                                      Consumer<Map<String,String>> write) {
        for (var edge : graph.edges()) {
            var row = new LinkedHashMap<String,String>();
            row.put("row_kind", "architecture_relation");
            row.put("id", edge.id());
            row.put("catalogue_from", edge.sourceId());
            row.put("relation", edge.relationType());
            row.put("catalogue_to", edge.targetId());
            row.put("relation_category", edge.relationCategory());
            row.put("status", DiagramPresentation.relationshipStatus(edge.metadata(), german));
            if (edge.metadata() != null && edge.metadata().origin() != null)
                row.put("relation_origin", edge.metadata().origin().name());
            if (edge.relevanceRecorded()) row.put("relevance", Double.toString(edge.relevance()));
            row.put("reason", String.join("\n", DiagramPresentation.relationshipReportDetails(
                    edge.metadata(), reasons.get(edge.id()), german)));
            write.accept(row);
        }
    }
}
