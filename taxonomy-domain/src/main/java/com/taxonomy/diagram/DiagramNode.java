package com.taxonomy.diagram;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.dto.TaxonomyResponsibilityLookup.Assignment;
import com.taxonomy.dto.CatalogueElementOrigin;
import com.taxonomy.dto.CatalogueTerm;

/**
 * Represents a single node in a neutral diagram model.
 *
 * @param id                node identifier (typically a taxonomy code like "CP-1023")
 * @param label             human-readable display name
 * @param type              layer/category name (e.g. "Capabilities", "Core Services")
 * @param relevance         relevance score 0.0–1.0
 * @param anchor            whether this node is an anchor for the requirement
 * @param layer             numeric layer order for layout sorting
 * @param depth             taxonomy depth (0 = virtual root, 1 = first-level container, 2+ = concrete)
 * @param selectedForImpact whether the node was selected by the impact selector
 * @param parentId          taxonomy parent node ID within the diagram, or {@code null} for top-level nodes
 * @param container         {@code true} if this node exists only as a visual container/cluster
 *                          in the diagram — it groups child nodes but is <em>not</em> a
 *                          semantically valid architecture element.  Export formats such as
 *                          ArchiMate must skip container-only nodes (or map them to a
 *                          grouping construct) to avoid false architecture semantics.
 * @param responsibility    effective organizational assignment from this node's source evidence
 * @param missingMeasurements records where primitive layout values stand in for unavailable evidence
 * @param fragmentProposal source rationale for an unconfirmed local fragment match, if any
 * @param catalogueUuid optional identity of the recorded catalogue entry, distinct from diagram and native exchange IDs
 */
public record DiagramNode(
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
    @JsonInclude(JsonInclude.Include.NON_NULL) Assignment responsibility,
    @JsonInclude(JsonInclude.Include.NON_NULL) MissingMeasurements missingMeasurements,
    @JsonInclude(JsonInclude.Include.NON_NULL) String catalogueUuid,
    @JsonInclude(JsonInclude.Include.NON_NULL) CatalogueElementOrigin catalogueOrigin,
    @JsonInclude(JsonInclude.Include.NON_NULL) CatalogueTerm catalogueTerm,
    @JsonInclude(JsonInclude.Include.NON_NULL) FragmentProposal fragmentProposal
) {
    public record FragmentProposal(String includedBecause, String presenceReason) { }

    /** Distinguishes unavailable retained measurements from a recorded score or depth of zero. */
    public record MissingMeasurements(boolean relevance, boolean depth) { }

    public DiagramNode {
        catalogueUuid = com.taxonomy.dto.CatalogueSourceUuids.normalize(catalogueUuid);
    }

    public DiagramNode(String id, String label, String type, double relevance, boolean anchor, int layer,
                       int depth, boolean selectedForImpact, String parentId, boolean container,
                       Assignment responsibility, MissingMeasurements missingMeasurements, String catalogueUuid,
                       CatalogueElementOrigin catalogueOrigin, CatalogueTerm catalogueTerm) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container,
                responsibility, missingMeasurements, catalogueUuid, catalogueOrigin, catalogueTerm, null);
    }

    public DiagramNode(String id, String label, String type, double relevance, boolean anchor, int layer,
                       int depth, boolean selectedForImpact, String parentId, boolean container,
                       Assignment responsibility, MissingMeasurements missingMeasurements, String catalogueUuid, CatalogueElementOrigin catalogueOrigin) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container,
                responsibility, missingMeasurements, catalogueUuid, catalogueOrigin, null);
    }

    public DiagramNode(String id, String label, String type, double relevance, boolean anchor, int layer,
                       int depth, boolean selectedForImpact, String parentId, boolean container,
                       Assignment responsibility, MissingMeasurements missingMeasurements, String catalogueUuid) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container,
                responsibility, missingMeasurements, catalogueUuid, null);
    }

    public DiagramNode(String id, String label, String type, double relevance, boolean anchor, int layer,
                       int depth, boolean selectedForImpact, String parentId, boolean container,
                       Assignment responsibility, MissingMeasurements missingMeasurements) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container,
                responsibility, missingMeasurements, null);
    }

    public boolean relevanceRecorded() { return missingMeasurements == null || !missingMeasurements.relevance(); }

    public boolean depthRecorded() { return missingMeasurements == null || !missingMeasurements.depth(); }

    public DiagramNode(String id, String label, String type, double relevance, boolean anchor, int layer,
                       int depth, boolean selectedForImpact, String parentId, boolean container,
                       Assignment responsibility) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container,
                responsibility, null);
    }
    /**
     * Backward-compatible constructor for existing code that does not need
     * the extended metadata fields.
     */
    public DiagramNode(String id, String label, String type,
                       double relevance, boolean anchor, int layer) {
        this(id, label, type, relevance, anchor, layer, 0, false, null, false, null);
    }

    public DiagramNode(String id, String label, String type, double relevance, boolean anchor, int layer,
                       int depth, boolean selectedForImpact, String parentId, boolean container) {
        this(id, label, type, relevance, anchor, layer, depth, selectedForImpact, parentId, container, null);
    }
}
