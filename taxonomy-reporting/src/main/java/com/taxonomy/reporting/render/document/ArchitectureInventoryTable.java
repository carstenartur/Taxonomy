package com.taxonomy.reporting.render.document;

import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.reporting.api.document.ArchitectureInventory;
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
    private static final List<String> TERM = List.of("catalogue_term_id", "catalogue_name_en", "catalogue_name_de",
            "catalogue_description_en", "catalogue_description_de", "catalogue_aliases_en", "catalogue_aliases_de");
    private static List<String> glossaryColumns(boolean german) {
        String suffix = german ? "_de" : "_en";
        return joined(List.of("id", "catalogue_name" + suffix, "catalogue_description" + suffix, "related_label",
                "source_quote", "catalogue_aliases" + suffix, "catalogue_source", "catalogue_reference", "row_kind",
                "related_kind", "related_id", "catalogue_edition"), TERM);
    }
    private static final List<String> ELEMENTS = joined(List.of("row_kind", "id", "element_title", "kind", "parent_id", "anchor",
            "depth", "relevance", "catalogue_uuid", "catalogue_source", "catalogue_reference", "catalogue_edition",
            "responsible", "responsible_id", "responsibility_source", "reason"), TERM);
    private static final List<String> RELATIONS = List.of("row_kind", "id", "catalogue_from", "relation", "catalogue_to",
            "relation_category", "relation_origin", "status", "relevance", "reason");
    public static final List<String> COLUMNS = joined(joined(ELEMENTS, RELATIONS), List.of("related_kind", "related_id", "related_label", "source_quote"));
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
        if (context.payload() instanceof ArchitectureInventory inventory) {
            return new ReportRenderResult(render(inventory.graph(), inventory.nodeReasons(), inventory.relationReasons(),
                    inventory.metadata(), inventory.german(), inventory.evidence(), inventory.requirement(), inventory.functionalDesign(), inventory.guidance()));
        }
        var report = context.report();
        var labels = new DecisionReportLabels(DecisionReportLanguage.rendererLanguage(context));
        var view = report.getArchitectureView();
        var graph = view == null || view.getIncludedElements().isEmpty()
                ? new DiagramModel(labels.architectureTitle(), List.of(), List.of(), null)
                : PersistedDiagramProjection.project(new DiagramProjectionService(), view, labels.architectureTitle(), labels.german());
        return new ReportRenderResult(render(graph, DecisionReportLanguage.rendererReasons(context), Map.of(),
                Map.of(), labels.german(), report.getRequirementEvidence(), report.getBusinessText(), report.getFunctionalDesign(),
                com.taxonomy.export.GuidanceSections.retained(report)));
    }

    /** Snapshot metadata is repeated on every logical row so filtered or detached rows remain traceable. */
    public byte[] render(DiagramModel graph, Map<String,String> nodeReasons, Map<String,Map<String,String>> relationReasons,
                         Map<String,String> metadata, boolean german) {
        return render(graph, nodeReasons, relationReasons, metadata, german, null, null);
    }

    public byte[] render(DiagramModel graph, Map<String,String> nodeReasons, Map<String,Map<String,String>> relationReasons,
                         Map<String,String> metadata, boolean german, com.taxonomy.dto.RequirementEvidenceRegister register,
                         String original) {
        return render(graph, nodeReasons, relationReasons, metadata, german, register, original, null, null);
    }

    private byte[] render(DiagramModel graph, Map<String,String> nodeReasons, Map<String,Map<String,String>> relationReasons,
                          Map<String,String> metadata, boolean german, com.taxonomy.dto.RequirementEvidenceRegister register,
                          String original, FunctionalDesign design, com.taxonomy.dto.ArchitectureGuidance guidance) {
        boolean hasDesign = design != null && design.matches(original);
        var duties = hasDesign ? FunctionalDesignTable.duties(design, original, register) : List.<com.taxonomy.dto.RequirementDuty>of();
        Consumer<Consumer<Map<String,String>>> elements = write -> writeElements(graph, nodeReasons, true, write);
        Consumer<Consumer<Map<String,String>>> relations = write -> writeRelations(graph, relationReasons, german, write);
        try {
            if (excel) {
                var tables = new ArrayList<TabularReportWriter.Table>();
                if (hasDesign) tables.add(table(german ? "Fachentwurf" : "Functional design",
                        FunctionalDesignTable.COLUMNS, metadata, rows -> FunctionalDesignTable.write(design, rows)));
                tables.add(table(german ? "Elemente" : "Elements", ELEMENTS, metadata, elements));
                tables.add(table(german ? "Beziehungen" : "Relationships", RELATIONS, metadata, relations));
                if (hasDesign) tables.add(table(german ? "Quellen" : "Sources", FunctionalDesignTable.SOURCE_COLUMNS,
                        metadata, rows -> FunctionalDesignTable.sources(design, original, duties, rows)));
                if (guidance != null) tables.add(table(german ? "Sichtenprüfung" : "Viewpoint assessment",
                        GuidanceTable.COLUMNS, metadata, rows -> GuidanceTable.write(guidance, rows)));
                return workbookWithGlossary(tables, graph, german, register, original, metadata, hasDesign
                        ? new ArchitectureReviewSheet(design, duties, graph, metadata.get("snapshot_id"), german, true, "") : null);
            }
            var columns = hasDesign ? joined(joined(COLUMNS, FunctionalDesignTable.COLUMNS),
                    FunctionalDesignTable.SOURCE_COLUMNS) : COLUMNS;
            if (guidance != null) columns = joined(columns, GuidanceTable.COLUMNS);
            return TabularReportWriter.csv(table("Architecture", columns, metadata, row -> {
                if (hasDesign) FunctionalDesignTable.write(design, row);
                elements.accept(row);
                relations.accept(row);
                GuidanceTable.write(guidance, row);
                writeUses(graph, register, original, german, row);
                if (hasDesign) FunctionalDesignTable.sources(design, original, duties, row);
            }));
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot export architecture inventory", ex);
        }
    }

    public static byte[] workbookWithGlossary(List<TabularReportWriter.Table> tables, DiagramModel graph, boolean german,
            com.taxonomy.dto.RequirementEvidenceRegister register, String original, Map<String,String> metadata) throws IOException {
        return workbookWithGlossary(tables, graph, german, register, original, metadata, null);
    }

    /** The decision report supplies its already-scoped graph and evidence, never the unfiltered snapshot. */
    public static byte[] decisionWorkbook(TabularReportWriter.Table table,
            com.taxonomy.reporting.api.decision.DecisionRationaleReport report, boolean german,
            com.taxonomy.dto.RequirementEvidenceRegister evidence, FunctionalDesign design) throws IOException {
        var graph = report.architecture().diagram();
        var review = design == null ? null : new ArchitectureReviewSheet(design,
                FunctionalDesignTable.duties(design, report.requirement(), evidence), graph,
                report.metadata() == null ? null : report.metadata().analysisSnapshotId(), german,
                report.scope().options().showResponsibilities(), String.join(", ", report.scope().reportRoots()));
        return workbookWithGlossary(List.of(table), graph, german, evidence, report.requirement(), Map.of(), review);
    }

    private static byte[] workbookWithGlossary(List<TabularReportWriter.Table> tables, DiagramModel graph, boolean german,
            com.taxonomy.dto.RequirementEvidenceRegister register, String original, Map<String,String> metadata,
            ArchitectureReviewSheet review) throws IOException {
        var collation = java.text.Collator.getInstance(german ? java.util.Locale.GERMAN : java.util.Locale.ENGLISH);
        var terms = graph.nodes().stream().filter(n -> !n.container() && n.catalogueTerm() != null)
                .sorted(java.util.Comparator.comparing((com.taxonomy.diagram.DiagramNode n) ->
                        Objects.toString(n.catalogueTerm().name(german), Objects.toString(n.label(), n.id())), collation)
                        .thenComparing(com.taxonomy.diagram.DiagramNode::id)).toList();
        if (terms.isEmpty()) return TabularReportWriter.workbook(tables, java.util.Set.of(), review);
        var sheets = new ArrayList<>(tables);
        sheets.add(table(german ? "Glossar" : "Glossary", glossaryColumns(german), metadata, write -> {
            for (var node : terms) {
                var row = new LinkedHashMap<String,String>();
                row.put("row_kind", "glossary_term");
                row.put("id", node.id());
                termFields(node, row);
                if (node.catalogueOrigin() != null) {
                    row.put("catalogue_source", node.catalogueOrigin().source());
                    row.put("catalogue_reference", node.catalogueOrigin().reference());
                    row.put("catalogue_edition", node.catalogueOrigin().edition());
                }
                write.accept(row);
            }
            writeUses(graph, register, original, german, write);
        }));
        return TabularReportWriter.workbook(sheets, graph.nodes().stream().map(com.taxonomy.diagram.DiagramNode::id)
                .collect(java.util.stream.Collectors.toSet()), review);
    }

    private static void termFields(com.taxonomy.diagram.DiagramNode node, Map<String,String> row) {
        var term = node.catalogueTerm();
        if (term == null || node.container()) return;
        row.put("catalogue_term_id", node.id());
        row.put("catalogue_name_en", term.nameEn());
        row.put("catalogue_name_de", term.nameDe());
        row.put("catalogue_description_en", term.descriptionEn());
        row.put("catalogue_description_de", term.descriptionDe());
        if (!term.aliasesEn().isEmpty()) row.put("catalogue_aliases_en", com.taxonomy.export.CatalogueTermJson.aliases(term.aliasesEn()));
        if (!term.aliasesDe().isEmpty()) row.put("catalogue_aliases_de", com.taxonomy.export.CatalogueTermJson.aliases(term.aliasesDe()));
    }

    public static void writeUses(DiagramModel graph, com.taxonomy.dto.RequirementEvidenceRegister register, String original, boolean german,
                                 Consumer<Map<String,String>> write) {
        var ids = graph.nodes().stream().filter(n -> !n.container() && n.catalogueTerm() != null)
                .map(com.taxonomy.diagram.DiagramNode::id).collect(java.util.stream.Collectors.toSet());
        if (ids.isEmpty()) return;
        for (var edge : graph.edges()) {
            String label = edge.sourceId() + " → " + edge.targetId() + " · " + edge.relationType();
            if (ids.contains(edge.sourceId())) usage(write, edge.sourceId(), "architecture_relation", edge.id(), label);
            if (!edge.targetId().equals(edge.sourceId()) && ids.contains(edge.targetId()))
                usage(write, edge.targetId(), "architecture_relation", edge.id(), label);
        }
        var mapped = com.taxonomy.dto.GlossaryPassages.forText(register, original);
        var used = new java.util.TreeSet<Integer>();
        for (var node : graph.nodes()) {
            if (!ids.contains(node.id())) continue;
            for (int index : mapped.getOrDefault(node.id(), List.of())) {
                usage(write, node.id(), "glossary_passage", register.passages().get(index).id(), (german ? "Textstelle " : "Passage ") + (index + 1));
                used.add(index);
            }
        }
        for (int index : used) {
            var passage = register.passages().get(index);
            write.accept(Map.of("row_kind", "glossary_passage", "id", passage.id(), "source_quote", passage.span().exactText()));
        }
    }

    private static void usage(Consumer<Map<String,String>> write, String id, String kind, String target, String label) {
        write.accept(Map.of("row_kind", "glossary_use", "id", id, "related_kind", kind, "related_id", target, "related_label", label));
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
            termFields(node, row);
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
            row.put("reason", DiagramPresentation.nodeReason(reasons.get(node.id()), node.fragmentProposal()));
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
