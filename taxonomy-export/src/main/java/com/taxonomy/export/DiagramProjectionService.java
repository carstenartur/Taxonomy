package com.taxonomy.export;

import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.dto.CatalogueSourceUuids.RetainedRows;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.AnalysisCoverage;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementRelationshipView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Projects a {@link RequirementArchitectureView} into a neutral {@link DiagramModel}
 * suitable for rendering to various diagram formats (Visio, Mermaid, GraphViz, etc.).
 *
 * <p>The projection converts domain-level {@link RequirementElementView} /
 * {@link RequirementRelationshipView} objects to the format-independent
 * {@link DiagramModel}.  Selection and curation (filtering, suppression,
 * containment) are delegated to a pluggable {@link DiagramSelectionPolicy}.</p>
 */
public class DiagramProjectionService {

    private static final Logger log = LoggerFactory.getLogger(DiagramProjectionService.class);

    static final int MAX_NODES = 25;
    static final int MAX_EDGES = 40;
    static final double MIN_RELEVANCE = 0.35;

    /**
     * Maps two-letter taxonomy root codes to human-readable layer names.
     * The architecture view pipeline stores root codes (e.g. "BP") in the
     * {@code taxonomySheet} field; this mapping resolves them to the full
     * English names expected by downstream exporters (Mermaid, Visio, etc.).
     */
    private static final Map<String, String> ROOT_CODE_TO_LAYER = Map.ofEntries(
            Map.entry("CP", "Capabilities"),
            Map.entry("BP", "Business Processes"),
            Map.entry("BR", "Business Roles"),
            Map.entry("CR", "Core Services"),
            Map.entry("CI", "COI Services"),
            Map.entry("CO", "Communications Services"),
            Map.entry("UA", "User Applications"),
            Map.entry("IP", "Information Products")
    );

    private static final Map<String, Integer> LAYER_MAP = Map.ofEntries(
            Map.entry("Capabilities", 1),
            Map.entry("Business Processes", 2),
            Map.entry("Business Roles", 2),
            Map.entry("Services", 3),
            Map.entry("COI Services", 3),
            Map.entry("Core Services", 3),
            Map.entry("Applications", 4),
            Map.entry("User Applications", 4),
            Map.entry("Information Products", 5),
            Map.entry("Communications Services", 6)
    );

    private DiagramSelectionPolicy policy =
            new ConfigurableDiagramSelectionPolicy(DiagramSelectionConfig.defaultImpact());

    /** Replaces the active selection policy. */
    public void setPolicy(DiagramSelectionPolicy policy) {
        this.policy = java.util.Objects.requireNonNull(policy, "policy must not be null");
    }

    /** Returns the active selection policy. */
    public DiagramSelectionPolicy getPolicy() {
        return policy;
    }

    /**
     * Converts a {@link RequirementArchitectureView} to a {@link DiagramModel},
     * applying the active {@link DiagramSelectionPolicy} to curate the result.
     *
     * @param view  the architecture view produced by analysis
     * @param title diagram title (typically the business text summary)
     * @return a curated diagram model
     */
    public DiagramModel project(RequirementArchitectureView view, String title) {
        return project(view, title, false);
    }

    public DiagramModel project(RequirementArchitectureView view, String title, boolean german) {
        DiagramModel raw = projectRaw(view, title, german);
        DiagramModel curated = policy.apply(raw);
        if (view != null && view.getRelationSearchReport() != null) {
            // A visual policy may omit nodes/edges, but may not transform a verified
            // relation into an unverified one by rerouting or changing its type.
            var verified = new java.util.HashSet<EdgeSignature>();
            raw.edges().forEach(edge -> verified.add(EdgeSignature.of(edge)));
            var endpoints = new java.util.HashSet<String>();
            curated.nodes().forEach(node -> endpoints.add(node.id()));
            var retained = curated.edges().stream().filter(edge -> verified.contains(EdgeSignature.of(edge))
                    && endpoints.contains(edge.sourceId()) && endpoints.contains(edge.targetId())).toList();
            curated = new DiagramModel(curated.title(), curated.nodes(), retained, curated.layout());
        }
        log.info("DiagramProjection: {} nodes, {} edges from architecture view",
                curated.nodes().size(), curated.edges().size());
        return curated;
    }

    /** Suffix generated from the frozen catalogue coverage. User-authored title text stays separate. */
    public static String coverageTitleSuffix(AnalysisCoverage coverage, boolean german) {
        String counts = german
                ? "Teilergebnis (PARTIAL) · " + coverage.unknownNodes() + " ohne Bewertung, davon "
                        + coverage.failedOrBlockedNodes() + " offen oder blockiert"
                : "PARTIAL · " + coverage.unknownNodes() + " unassessed, including "
                        + coverage.failedOrBlockedNodes() + " open or blocked";
        String open = openNodeCodes(coverage);
        return " — " + counts + (open.isEmpty() ? "" : " (" + open + ")");
    }

    static String openNodeCodes(AnalysisCoverage coverage) {
        return coverage.nodes().entrySet().stream()
                .filter(e -> e.getValue().reason() != null && (e.getValue().reason().startsWith("FAILED:")
                        || e.getValue().reason().startsWith("LEFT_OPEN:")
                        || e.getValue().reason().startsWith("INTERRUPTED:")))
                .map(Map.Entry::getKey).sorted().limit(6).collect(java.util.stream.Collectors.joining(", "));
    }

    private record EdgeSignature(String source, String target, String type) {
        static EdgeSignature of(DiagramEdge edge) {
            return new EdgeSignature(edge.sourceId(), edge.targetId(), edge.relationType());
        }
    }

    /**
     * Converts a {@link RequirementArchitectureView} to a raw (unfiltered)
     * {@link DiagramModel}.  All elements and relationships are included;
     * no selection or suppression is applied.
     *
     * @param view  the architecture view produced by analysis
     * @param title diagram title
     * @return a raw diagram model with all projected nodes and edges
     */
    public DiagramModel projectRaw(RequirementArchitectureView view, String title) {
        return projectRaw(view, title, false);
    }

    public DiagramModel projectRaw(RequirementArchitectureView view, String title, boolean german) {
        return projectRaw(view, title, german, null);
    }

    /** A retained tree, when supplied, disambiguates catalogue identities for this snapshot only. */
    public DiagramModel projectRaw(RequirementArchitectureView view, String title, boolean german,
                                   Map<String, String> retainedUuids) {
        return projectRaw(view, title, german, retainedUuids, false);
    }

    public DiagramModel projectRaw(RequirementArchitectureView view, String title, boolean german,
                                   Map<String, String> retainedUuids, boolean candidateReview) {
        return projectRaw(view, title, german, retainedUuids, candidateReview, null, null);
    }

    /** Resolve bibliography and UUID against the same frozen row before any identity sanitization. */
    public DiagramModel projectRetained(RequirementArchitectureView view, String title, boolean german,
                                        RetainedRows retained, String revision, boolean candidateReview) {
        return projectRaw(view, title, german, retained == null ? null : retained.uuids(), candidateReview,
                retained, revision);
    }

    private DiagramModel projectRaw(RequirementArchitectureView view, String title, boolean german,
                                    Map<String, String> retainedUuids, boolean candidateReview,
                                    RetainedRows retained, String revision) {
        if (view == null) {
            return new DiagramModel(title, List.of(), List.of(),
                    new DiagramLayout("LR", true));
        }

        if (view.getAnalysisCoverage() != null && view.getAnalysisCoverage().hasOpenEvaluations()) {
            title += coverageTitleSuffix(view.getAnalysisCoverage(), german);
        } else if ("PARTIAL".equals(view.getAnalysisStatus())) {
            // Legacy partial outcomes do not supply an honest count of missing assessments.
            title = title + " — PARTIAL / TEILERGEBNIS";
        }

        // Build a lookup for parentId resolution from hierarchy paths
        Map<String, String> parentMap = buildParentMap(view.getIncludedElements());

        boolean unscored = candidateReview || view.hasCandidateReview();
        List<DiagramNode> nodes = new ArrayList<>();
        for (RequirementElementView el : view.getIncludedElements()) {
            String rawType = el.getTaxonomySheet() != null ? el.getTaxonomySheet() : "Unknown";
            String type = ROOT_CODE_TO_LAYER.getOrDefault(rawType, rawType);
            int layer = LAYER_MAP.getOrDefault(type, 0);
            String parentId = parentMap.get(el.getNodeCode());
            Double recordedRelevance = unscored && el.getScoreDetail() == null ? null : el.recordedRelevance();
            Integer recordedDepth = el.recordedTaxonomyDepth();
            boolean relevanceMissing = recordedRelevance == null;
            boolean depthMissing = recordedDepth == null;
            String sourceUuid = el.getCatalogueUuid();
            if (retainedUuids != null) {
                String recorded = retainedUuids.get(el.getNodeCode());
                String claimed = el.claimedCatalogueUuid();
                sourceUuid = claimed == null || claimed.equals(recorded) ? recorded : null;
            }
            var origin = el.getCatalogueOrigin();
            var term = el.getCatalogueTerm();
            if (retained != null) {
                var row = retained.row(el.getNodeCode(), el.getTaxonomySheet(), el.claimedCatalogueUuid());
                origin = row == null ? null : com.taxonomy.dto.CatalogueElementOrigin.of(row.getSource(), row.getReference(), revision);
                term = com.taxonomy.dto.CatalogueTerm.from(row);
            } else if (el.claimedCatalogueUuid() != null && sourceUuid == null) {
                origin = null;
                term = null;
            }
            nodes.add(new DiagramNode(
                    el.getNodeCode(),
                    DiagramPresentation.elementTitle(el, german),
                    type,
                    relevanceMissing ? el.getRelevance() : recordedRelevance,
                    el.isAnchor(),
                    layer,
                    depthMissing ? el.getTaxonomyDepth() : recordedDepth,
                    el.isSelectedForImpact(),
                    parentId,
                    false,
                    el.getResponsibility(), relevanceMissing || depthMissing
                            ? new DiagramNode.MissingMeasurements(relevanceMissing, depthMissing) : null, sourceUuid,
                    origin, term, el.getOrigin() == NodeOrigin.FRAGMENT_PROPOSAL
                            ? new DiagramNode.FragmentProposal(el.getIncludedBecause(), el.getPresenceReason()) : null));
        }

        List<DiagramEdge> edges = new ArrayList<>();
        int edgeIdx = 0;
        for (RequirementRelationshipView rel : view.getIncludedRelationships()) {
            edges.add(new DiagramEdge(
                    "e" + (++edgeIdx),
                    rel.getSourceCode(),
                    rel.getTargetCode(),
                    rel.getRelationType(),
                    rel.getPropagatedRelevance(),
                    rel.getRelationCategory(),
                    new com.taxonomy.diagram.DiagramRelationMetadata(rel.getRelationId(), rel.getOrigin(),
                            rel.getRecordedConfidence(), rel.getIncludedBecause(), rel.getDerivationReason(),
                            rel.getPresenceReason(), rel.getSeedType(), rel.getRequirementEvidence(),
                            unscored || rel.getOrigin() == RelationOrigin.FRAGMENT_PROPOSAL, rel.getFragmentProposal())));
        }

        return new DiagramModel(title, nodes, edges, new DiagramLayout("LR", true));
    }

    /**
     * Builds a map from node code to its nearest ancestor code that is also
     * present in the element list.  Uses the {@code hierarchyPath} field
     * (format: "CP &gt; CP-1000 &gt; CP-1023") to resolve parent codes.
     */
    private Map<String, String> buildParentMap(List<RequirementElementView> elements) {
        var codes = new java.util.HashSet<String>();
        for (RequirementElementView el : elements) {
            codes.add(el.getNodeCode());
        }

        Map<String, String> parentMap = new java.util.LinkedHashMap<>();
        for (RequirementElementView el : elements) {
            String hp = el.getHierarchyPath();
            if (hp == null || hp.isEmpty()) continue;
            // Split only on the literal separator; trim candidates below.
            // Optional whitespace in the regex makes long untrusted prefixes quadratic.
            String[] parts = hp.split(">");
            // Walk backwards from the element's position to find the nearest ancestor in the model
            for (int i = parts.length - 2; i >= 0; i--) {
                String candidate = parts[i].trim();
                if (codes.contains(candidate)) {
                    parentMap.put(el.getNodeCode(), candidate);
                    break;
                }
            }
        }
        return parentMap;
    }
}
