package com.taxonomy.editor;

import com.taxonomy.dsl.model.CatalogueReference;
import com.taxonomy.dto.CatalogueElementOrigin;
import com.taxonomy.dsl.planning.ArchitectureBrief;

import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramLayout.Strategy;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.model.CanonicalArchitectureModel;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dsl.model.CatalogueDefinitionResolver;
import org.springframework.context.i18n.LocaleContextHolder;
import com.taxonomy.dsl.validation.DslValidator;
import com.taxonomy.dto.TaxonomyResponsibilityLookup.Assignment;
import com.taxonomy.export.LayeredDiagramLayoutService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Graph, tree, forms and source are projections of the same canonical workspace revision or Git checkpoint. */
@Component
public class ArchitectureEditorProjection {
    private final LayeredDiagramLayoutService layout;

    private final CatalogueDefinitionResolver catalogues;
    public ArchitectureEditorProjection(LayeredDiagramLayoutService layout) {
        this(layout, CatalogueDefinitionResolver.standard());
    }
    @org.springframework.beans.factory.annotation.Autowired
    public ArchitectureEditorProjection(LayeredDiagramLayoutService layout, CatalogueDefinitionResolver catalogues) {
        this.layout = layout;
        this.catalogues = catalogues;
    }

    public record Schema(List<String> elementTypes, List<String> elementProperties,
                         List<String> relationTypes, List<String> relationStatuses,
                         Map<String, com.taxonomy.dsl.validation.RelationMetamodel.RelationDomain> relationDomains,
                         Map<String, String> typeRoots, Map<String, PropertyRule> properties, String layoutMode,
                         String layoutStrategy, Long layoutRevision) {
        public Schema(List<String> elementTypes, List<String> elementProperties, List<String> relationTypes,
                      List<String> relationStatuses, Map<String, com.taxonomy.dsl.validation.RelationMetamodel.RelationDomain> relationDomains,
                      Map<String, String> typeRoots, Map<String, PropertyRule> properties, String layoutMode) {
            this(elementTypes, elementProperties, relationTypes, relationStatuses, relationDomains, typeRoots,
                    properties, layoutMode, "stable", null);
        }
        public List<com.taxonomy.dsl.planning.PlanningProfile.Descriptor> getPlanningProfiles() {
            return new com.taxonomy.dsl.planning.PlanningInformation().descriptors();
        }
        public List<String> getFragmentFamilies() {
            return com.taxonomy.dto.ArchitectureFragmentMatch.CURRENT_IDS.stream().sorted().toList();
        }
        public String getMetamodelVersion() { return com.taxonomy.dsl.validation.RelationMetamodel.VERSION; }
        public List<String> getPackageProperties() { return List.of("title", "description"); }
        public List<String> getPackageCommands() { return List.of("CREATE_PACKAGE", "UPDATE_PACKAGE", "SET_PACKAGE_PLACEMENTS", "DELETE_PACKAGE"); }
    }
    public record PropertyRule(boolean required, boolean readOnly, boolean derived,
                               List<String> values, String labelKey) {}
    public record SearchEntry(String id, String text) {}
    public record View(ArchitectureEditorService.Document document, CanonicalArchitectureModel model,
                       DiagramScene scene, Schema schema, boolean mayEdit, List<SearchEntry> searchIndex,
                       WorkspaceCollaborationService.Status collaboration, Map<String, ArchitectureResponsibility.Entry> hierarchy,
                       Map<String, String> displayTitles, Map<String, CatalogueDefinitionResolver.SourceText> catalogueTexts) {
        public View(ArchitectureEditorService.Document document, CanonicalArchitectureModel model,
                    DiagramScene scene, Schema schema, boolean mayEdit, List<SearchEntry> searchIndex) {
            this(document, model, scene, schema, mayEdit, searchIndex, null, Map.of(), Map.of(), Map.of());
        }
        public View withCollaboration(WorkspaceCollaborationService.Status status) {
            return new View(document, model, scene, schema, mayEdit, searchIndex, status, hierarchy, displayTitles, catalogueTexts);
        }
        public ArchitectureBrief.Snapshot getArchitectureBrief() { return ArchitectureBrief.read(model); }
        public Map<String, List<com.taxonomy.dsl.planning.PlanningInformation.View>> getPlanningInformation() {
            var registry = new com.taxonomy.dsl.planning.PlanningInformation();
            Map<String, List<com.taxonomy.dsl.planning.PlanningInformation.View>> result = new java.util.LinkedHashMap<>();
            for (var requirement : model.getRequirements()) result.put(requirement.getId(), registry.read(model, requirement.getId()));
            return java.util.Collections.unmodifiableMap(result);
        }
    }

    public View project(ArchitectureEditorService.Document document, boolean mayEdit) {
        return project(document, mayEdit, Strategy.STABLE, null);
    }

    /** All visual and property evidence comes from the already frozen, fingerprinted preview. */
    public ArchitectureReconciliationProjection.Preview compare(ArchitectureEditorService.ReconciliationPreview preview) {
        return new ArchitectureReconciliationProjection(layout, catalogues).project(preview);
    }

    public View project(ArchitectureEditorService.Document document, boolean mayEdit, Strategy strategy,
                        ArchitectureEditorService.Document layoutReference) {
        return project(document, mayEdit, strategy, layoutReference, null);
    }

    public View project(ArchitectureEditorService.Document document, boolean mayEdit, Strategy strategy,
                        ArchitectureEditorService.Document layoutReference, String selectedViewId) {
        Long layoutRevision = layoutReference == null ? null : layoutReference.context().revision();
        if (layoutRevision == null && strategy == Strategy.REDUCE_CROSSINGS
                && "WORKSPACE_REVISION".equals(document.source())) {
            layoutRevision = document.context().revision();
        }
        requireLayoutRevision(document, strategy, layoutRevision);
        CanonicalArchitectureModel model = new ArchitectureDslCommands().model(document.dsl());
        var catalogue = catalogues.forModel(model);
        var architectureParents = catalogues.parentsForModel(model);
        var catalogueParents = model.getCatalogueResponsibilities().isEmpty() ? Map.<String, String>of()
                : com.taxonomy.dsl.model.CatalogueDefinitionResolver.parentLinks(catalogues.catalogueNodes(model));
        var hierarchy = ArchitectureResponsibility.forEditor(model, architectureParents, catalogueParents);
        var assignments = ArchitectureResponsibility.namedAssignments(model, hierarchy);
        String language = LocaleContextHolder.getLocale().getLanguage();
        var displayTitles = catalogues.translatedTitles(model, language);
        DiagramModel diagram = selectView(diagram(model, document.context().branch(), catalogue, assignments, displayTitles), model, selectedViewId);
        var referenceModel = layoutReference == null ? null : new ArchitectureDslCommands().model(layoutReference.dsl());
        DiagramModel reference = referenceModel == null ? null : diagram(referenceModel, document.context().branch(),
                catalogues.forModel(referenceModel), Map.of(), catalogues.translatedTitles(referenceModel, language));
        DiagramScene scene = layout.layout(diagram, strategy, reference);
        var brief = ArchitectureBrief.read(model);
        var relationCatalogue = brief.problem() == null && brief.requiresAdmbwRelationDirections()
                ? AdmbwFffmlvProfile.restrictCatalogueRelations(catalogue) : catalogue;
        var declared = relationCatalogue.relationDomains().keySet();
        var excluded = brief.problem() == null ? brief.excludedRelationTypes() : declared;
        var eligibleRelations = declared.stream().filter(type -> !excluded.contains(type)).sorted().toList();
        Schema schema = new Schema(types(catalogue), ArchitectureDslCommands.ELEMENT_PROPERTIES.stream().sorted().toList(),
                eligibleRelations, DslValidator.relationStatuses().stream().sorted().toList(),
                relationCatalogue.relationDomains(), catalogue.typeRoots(), properties(catalogue),
                strategy == Strategy.STABLE ? "DERIVED_SERVER_LAYOUT" : "DERIVED_SERVER_LAYOUT_REDUCE_CROSSINGS",
                strategy.id(), layoutRevision);
        return new View(document, model, scene, schema, editable(document, mayEdit),
                model.getElements().stream().map(element -> new SearchEntry(element.getId(),
                        (element.getId() + " " + element.getTitle() + " " + displayTitles.getOrDefault(element.getId(), "") + " " + element.getType()).toLowerCase(java.util.Locale.ROOT))).toList(), null,
                hierarchy, displayTitles, catalogues.sourceTexts(model, language));
    }

    public static boolean editable(ArchitectureEditorService.Document document, boolean mayEdit) {
        return mayEdit && List.of("PRIVATE_WORKSPACE", "SHARED_WORKSPACE").contains(document.context().writeMode())
                && "READY".equals(document.projectionState());
    }

    public static void requireLayoutRevision(ArchitectureEditorService.Document document, Strategy strategy, Long revision) {
        if (revision != null && (revision < 0 || revision > document.context().revision()
                || strategy != Strategy.REDUCE_CROSSINGS || !"WORKSPACE_REVISION".equals(document.source()))) {
            throw new IllegalArgumentException("Layout reference must be a retained workspace revision at or before the selected revision");
        }
    }

    private static DiagramModel selectView(DiagramModel diagram, CanonicalArchitectureModel model, String selectedViewId) {
        if (selectedViewId == null || selectedViewId.isBlank()) return diagram;
        var view = model.getViews().stream().filter(item -> selectedViewId.equals(item.getId())).findFirst()
                .orElseThrow(() -> new ArchitectureDslCommands.CommandProblem("NOT_FOUND", "viewId", "Canonical view is not present in this revision", List.of()));
        var members = new java.util.HashSet<>(view.getIncludes());
        String blockSelection = com.taxonomy.dsl.command.ArchitectureBuildingBlocks.recordedRelationMembers(view);
        String recorded = blockSelection == null ? view.getExtensions().get("x-analysis-relation-members") : blockSelection;
        var relations = recorded == null || recorded.isEmpty() ? java.util.Set.<String>of()
                : new java.util.HashSet<>(java.util.Arrays.asList(recorded.split("\n")));
        return new DiagramModel(view.getTitle(), diagram.nodes().stream().filter(node -> members.contains(node.id())).toList(),
                diagram.edges().stream().filter(edge -> members.contains(edge.sourceId()) && members.contains(edge.targetId())
                        && (recorded == null || relations.contains(edge.id()))).toList(), diagram.layout());
    }

    static DiagramModel diagram(CanonicalArchitectureModel model, String branch, CatalogueDefinition catalogue) {
        return diagram(model, branch, catalogue, Map.of(), Map.of());
    }

    private static DiagramModel diagram(CanonicalArchitectureModel model, String branch, CatalogueDefinition catalogue,
                                        Map<String, Assignment> assignments, Map<String, String> displayTitles) {
        Map<String, String> parents = new java.util.LinkedHashMap<>();
        model.getRelations().stream().filter(relation -> "CONTAINS".equals(relation.getRelationType()))
                .forEach(relation -> parents.putIfAbsent(relation.getTargetId(), relation.getSourceId()));
        List<String> elementTypes = types(catalogue);
        Map<String, Integer> typeRanks = new java.util.HashMap<>();
        for (int rank = 0; rank < elementTypes.size(); rank++) typeRanks.put(elementTypes.get(rank), rank);
        List<DiagramNode> nodes = model.getElements().stream().map(element -> new DiagramNode(
                element.getId(), displayTitles.getOrDefault(element.getId(), element.getTitle()), element.getType(), 0, false,
                typeRanks.getOrDefault(element.getType(), 0), 0, false,
                parents.get(element.getId()), false, assignments.get(element.getId()), null,
                element.getExtensions().get(CatalogueReference.UUID_PROPERTY),
                CatalogueElementOrigin.of(element.getExtensions().get(CatalogueReference.SOURCE),
                        element.getExtensions().get(CatalogueReference.REFERENCE),
                        element.getExtensions().get(CatalogueReference.EDITION)),
                com.taxonomy.export.CatalogueTermJson.read(element.getExtensions().get(CatalogueReference.TERM)))).toList();
        List<DiagramEdge> edges = model.getRelations().stream().map(relation -> new DiagramEdge(
                relation.getSourceId() + " " + relation.getRelationType() + " " + relation.getTargetId(),
                relation.getSourceId(), relation.getTargetId(), relation.getRelationType(), 0)).toList();
        return new DiagramModel("Architecture · " + branch, nodes, edges, new DiagramLayout("LR", true));
    }

    private static List<String> types(CatalogueDefinition catalogue) { return catalogue.typeRoots().keySet().stream().sorted().toList(); }

    private static Map<String, PropertyRule> properties(CatalogueDefinition catalogue) {
        Map<String, PropertyRule> properties = new java.util.TreeMap<>();
        Map<String, String> labels = Map.ofEntries(Map.entry("title", "name"), Map.entry("description", "description"),
                Map.entry("x-editor-status", "elementStatus"), Map.entry("x-owner", "owner"),
                Map.entry("x-responsible-organization", "organization"),
                Map.entry(com.taxonomy.dsl.model.ArchitectureOrganization.RESPONSIBLE_ID, "organization"),
                Map.entry("x-product-reference", "product"), Map.entry("x-system-reference", "system"),
                Map.entry(AdmbwFffmlvProfile.TYPE, "admbw.stereotype"), Map.entry(AdmbwFffmlvProfile.CATALOGUE_GUID, "admbw.catalogueGuid"),
                Map.entry(AdmbwFffmlvProfile.CATALOGUE_REFERENCE, "admbw.catalogueReference"));
        ArchitectureDslCommands.ELEMENT_PROPERTIES.forEach(key -> {
            List<String> values = switch (key) {
                case "x-editor-status" -> List.of("draft", "active", "retired");
                case AdmbwFffmlvProfile.TYPE -> AdmbwFffmlvProfile.ELEMENT_STEREOTYPES;
                default -> List.of();
            };
            properties.put(key, new PropertyRule("title".equals(key), false, false, values, "editor." + labels.get(key)));
        });
        properties.put("id", new PropertyRule(true, true, true, List.of(), "editor.identity"));
        properties.put("taxonomy", new PropertyRule(false, true, false, List.of(), "editor.taxonomy"));
        properties.put("type", new PropertyRule(true, false, false, types(catalogue), "editor.type"));
        return java.util.Collections.unmodifiableMap(properties);
    }
}
