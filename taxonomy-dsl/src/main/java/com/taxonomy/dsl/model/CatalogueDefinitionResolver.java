package com.taxonomy.dsl.model;

import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/** Resolve the immutable workbook definition that a canonical model pins. */
@FunctionalInterface
public interface CatalogueDefinitionResolver {
    CatalogueDefinition forModel(CanonicalArchitectureModel model);

    /** Parent codes for catalogue elements in this model, including intermediate catalogue entries. */
    default java.util.Map<String, String> parentsForModel(CanonicalArchitectureModel model) {
        return java.util.Map.of();
    }

    record Node(String code, String root, String parentCode, String nameEn, String nameDe, Integer sortOrder, String uuid) {
        public Node(String code, String root, String parentCode, String nameEn, String nameDe, Integer sortOrder) {
            this(code, root, parentCode, nameEn, nameDe, sortOrder, null);
        }
    }
    record AssignmentTarget(boolean known, String catalogueRevision) {}
    record SourceText(String title, String originalTitle, String description, String descriptionLanguage) {}

    static Map<String, String> parentLinks(List<Node> nodes) {
        var parents = new HashMap<String, String>();
        for (var node : nodes) {
            if (node.parentCode() != null) parents.put(node.code(), node.parentCode());
        }
        return parents;
    }

    /** Editable catalogue nodes in parent-first order for the selected revision. */
    default List<Node> catalogueNodes(CanonicalArchitectureModel model) { return List.of(); }

    default List<Node> analysisNodes(String revision) { return List.of(); }

    /** Read-only workbook content for elements with an identifiable catalogue source. */
    default Map<String, SourceText> sourceTexts(CanonicalArchitectureModel model, String language) { return Map.of(); }

    /** Presentation-only titles resolved from source identity and the exact catalogue revision. */
    default Map<String, String> translatedTitles(CanonicalArchitectureModel model, String language) {
        if (!"de".equals(language)) return Map.of();
        Map<String, String> titles = new HashMap<>();
        for (var element : model.getElements()) {
            String display = CatalogueReference.displayTitle(element, language);
            if (display != null && !display.equals(element.getTitle())) titles.put(element.getId(), display);
        }
        return titles;
    }

    /** An editable code must belong to the actual catalogue selected by this model. */
    default AssignmentTarget assignmentTarget(CanonicalArchitectureModel model, String code) {
        var definition = forModel(model);
        return new AssignmentTarget(definition.rootCodes().contains(definition.rootFromId(code)), null);
    }

    /** Check a batch against one selected catalogue generation. */
    default Function<String, AssignmentTarget> assignmentTargets(CanonicalArchitectureModel model) {
        return code -> assignmentTarget(model, code);
    }

    /** A document names a generation which has no entry in this installation's source journal. */
    final class UnknownRevision extends IllegalStateException {
        private final String revision;

        public UnknownRevision(String revision) {
            super("The project's catalogue revision is unavailable: " + revision);
            this.revision = revision;
        }

        public String revision() { return revision; }
    }

    /** Reads the applied workbook for an exact historical generation. */
    default CatalogueDefinition forRevision(String revision) {
        throw new IllegalStateException("Historical catalogue definitions are unavailable");
    }

    static CatalogueDefinitionResolver standard() { return model -> CatalogueDefinition.standard(); }
}
