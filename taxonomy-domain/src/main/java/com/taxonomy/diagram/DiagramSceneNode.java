package com.taxonomy.diagram;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.dto.TaxonomyResponsibilityLookup.Assignment;
import com.taxonomy.dto.CatalogueElementOrigin;
import com.taxonomy.dto.CatalogueTerm;

/** A diagram node with deterministic render coordinates. */
public record DiagramSceneNode(
        String id,
        String label,
        String type,
        double relevance,
        boolean anchor,
        int layer,
        int depth,
        boolean selectedForImpact,
        String parentId,
        boolean container,
        double x,
        double y,
        double width,
        double height,
        @JsonInclude(JsonInclude.Include.NON_NULL) Assignment responsibility,
        @JsonInclude(JsonInclude.Include.NON_NULL) DiagramNode.MissingMeasurements missingMeasurements,
        @JsonInclude(JsonInclude.Include.NON_NULL) String catalogueUuid,
        @JsonInclude(JsonInclude.Include.NON_NULL) CatalogueElementOrigin catalogueOrigin,
        @JsonInclude(JsonInclude.Include.NON_NULL) CatalogueTerm catalogueTerm,
        @JsonInclude(JsonInclude.Include.NON_NULL) DiagramNode.FragmentProposal fragmentProposal) {

    public DiagramSceneNode(String id, String label, String type, double relevance, boolean anchor,
                            int layer, int depth, boolean selectedForImpact, String parentId, boolean container,
                            double x, double y, double width, double height, Assignment responsibility,
                            DiagramNode.MissingMeasurements missingMeasurements, String catalogueUuid,
                            CatalogueElementOrigin catalogueOrigin, CatalogueTerm catalogueTerm) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container,
                x, y, width, height, responsibility, missingMeasurements, catalogueUuid, catalogueOrigin, catalogueTerm, null);
    }

    public DiagramSceneNode(String id, String label, String type, double relevance, boolean anchor,
                            int layer, int depth, boolean selectedForImpact, String parentId, boolean container,
                            double x, double y, double width, double height, Assignment responsibility,
                            DiagramNode.MissingMeasurements missingMeasurements, String catalogueUuid, CatalogueElementOrigin catalogueOrigin) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container,
                x, y, width, height, responsibility, missingMeasurements, catalogueUuid, catalogueOrigin, null);
    }

    public DiagramSceneNode(String id, String label, String type, double relevance, boolean anchor,
                            int layer, int depth, boolean selectedForImpact, String parentId, boolean container,
                            double x, double y, double width, double height, Assignment responsibility,
                            DiagramNode.MissingMeasurements missingMeasurements, String catalogueUuid) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container,
                x, y, width, height, responsibility, missingMeasurements, catalogueUuid, null);
    }

    public DiagramSceneNode(String id, String label, String type, double relevance, boolean anchor,
                            int layer, int depth, boolean selectedForImpact, String parentId, boolean container,
                            double x, double y, double width, double height, Assignment responsibility,
                            DiagramNode.MissingMeasurements missingMeasurements) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container,
                x, y, width, height, responsibility, missingMeasurements, null);
    }

    public DiagramSceneNode withLabel(String translated) {
        if (java.util.Objects.equals(label, translated)) return this;
        return new DiagramSceneNode(id, translated, type, relevance, anchor, layer, depth, selectedForImpact,
                parentId, container, x, y, width, height, responsibility, missingMeasurements, catalogueUuid, catalogueOrigin, catalogueTerm, fragmentProposal);
    }

    public boolean relevanceRecorded() { return missingMeasurements == null || !missingMeasurements.relevance(); }

    public boolean depthRecorded() { return missingMeasurements == null || !missingMeasurements.depth(); }

    public DiagramSceneNode(String id, String label, String type, double relevance, boolean anchor,
                            int layer, int depth, boolean selectedForImpact, String parentId, boolean container,
                            double x, double y, double width, double height, Assignment responsibility) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container,
                x, y, width, height, responsibility, null);
    }

    public DiagramSceneNode(String id, String label, String type, double relevance, boolean anchor,
                            int layer, int depth, boolean selectedForImpact, String parentId, boolean container,
                            double x, double y, double width, double height) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container,
                x, y, width, height, null);
    }
}
