package com.taxonomy.architecture.pipeline;

import com.taxonomy.architecture.service.LayerRepresentativeSelector;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.repository.TaxonomyNodeRepository;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.pipeline.PipelineConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Enriches the architecture view with the top-scoring leaf nodes from the
 * analysis, so each taxonomy layer shows concrete named elements (e.g.
 * "CO-1023 Secure Messaging Service") rather than just abstract root codes.
 *
 * <p>For every taxonomy root already represented in the element list, the
 * step examines the full LLM score map and adds the highest-scoring leaf nodes
 * (codes with a dash, e.g. "CO-1063") that are not already included.
 * The number of additions per root is capped at
 * {@link PipelineConstants#MAX_LEAF_ENRICHMENT}.
 *
 * <p><b>Safe extension point</b> — this step may be replaced or augmented
 * without affecting downstream invariants, as long as the context element
 * list remains sorted anchors-first by relevance on exit.
 */
@Service
public class LeafEnrichmentStep implements ArchitecturePipelineStep {

    /** Stable pipeline step ID. */
    public static final String STEP_ID = "leaf-enrichment";

    private static final Logger log = LoggerFactory.getLogger(LeafEnrichmentStep.class);

    private static final int MAX_LEAF_ENRICHMENT       = PipelineConstants.MAX_LEAF_ENRICHMENT;
    private static final int LEAF_ENRICHMENT_MIN_SCORE = PipelineConstants.LEAF_ENRICHMENT_MIN_SCORE;
    private static final int ANCHOR_THRESHOLD_HIGH     = PipelineConstants.ANCHOR_THRESHOLD_HIGH;

    private final TaxonomyNodeRepository nodeRepository;
    private final TaxonomyService taxonomyService;

    public LeafEnrichmentStep(TaxonomyNodeRepository nodeRepository,
                               TaxonomyService taxonomyService) {
        this.nodeRepository = nodeRepository;
        this.taxonomyService = taxonomyService;
    }

    @Override
    public String id() { return STEP_ID; }

    @Override
    public int order() { return 400; }

    @Override
    public void apply(ArchitectureViewContext ctx) {
        List<RequirementElementView> elements = ctx.getElements();
        Map<String, Double> scores = ctx.getScores();

        Set<String> includedCodes = elements.stream()
                .map(RequirementElementView::getNodeCode)
                .collect(Collectors.toCollection(HashSet::new));

        Set<String> representedRoots = elements.stream()
                .map(RequirementElementView::getTaxonomySheet)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        // Group leaf-level scores by their taxonomy root
        Map<String, List<Map.Entry<String, Double>>> leafScoresByRoot = new LinkedHashMap<>();
        boolean restricted = ctx.hasRelationRestrictions();
        for (Map.Entry<String, Double> entry : scores.entrySet()) {
            String code = entry.getKey();
            double score = entry.getValue();
            if (score < LEAF_ENRICHMENT_MIN_SCORE) continue;
            if (includedCodes.contains(code)) continue;
            String rootPrefix = restricted
                    ? ctx.catalogueNode(code, nodeRepository).map(TaxonomyNode::getTaxonomyRoot).orElse(null)
                    : ImpactRelationStep.rootOf(code);
            if (code.equals(rootPrefix) || !representedRoots.contains(rootPrefix)) continue;

            leafScoresByRoot.computeIfAbsent(rootPrefix, k -> new ArrayList<>()).add(entry);
        }

        // Pre-compute which root layers have deep-leaf candidates (depth > 1)
        Map<String, Boolean> rootHasDeepLeaf = new LinkedHashMap<>();
        for (Map.Entry<String, List<Map.Entry<String, Double>>> rootEntry : leafScoresByRoot.entrySet()) {
            String root = rootEntry.getKey();
            boolean hasDeep = rootEntry.getValue().stream()
                    .anyMatch(e -> {
                        Optional<TaxonomyNode> opt = ctx.catalogueNode(e.getKey(), nodeRepository);
                        return opt.isPresent() && opt.get().getLevel() > 1;
                    });
            rootHasDeepLeaf.put(root, hasDeep);
        }

        LayerRepresentativeSelector layerSelector = new LayerRepresentativeSelector(nodeRepository);

        for (Map.Entry<String, List<Map.Entry<String, Double>>> rootEntry : leafScoresByRoot.entrySet()) {
            String root = rootEntry.getKey();
            List<Map.Entry<String, Double>> candidates = rootEntry.getValue();
            candidates.sort(
                    Comparator.<Map.Entry<String, Double>, Double>comparing(Map.Entry::getValue)
                              .reversed());

            double rootScore = scores.getOrDefault(root, 0d);
            boolean hasDeepLeaf = rootHasDeepLeaf.getOrDefault(root, false);

            int added = 0;
            for (Map.Entry<String, Double> candidate : candidates) {
                if (added >= MAX_LEAF_ENRICHMENT) break;
                String leafCode = candidate.getKey();
                double leafScore = candidate.getValue();

                RequirementElementView element = new RequirementElementView();
                element.setNodeCode(leafCode);
                element.setRelevance(leafScore / 100.0);
                boolean isAnchor = leafScore >= ANCHOR_THRESHOLD_HIGH;
                element.setHopDistance(isAnchor ? 0 : 1);
                element.setAnchor(isAnchor);
                element.setIncludedBecause("leaf-enrichment: top-scoring in " + root);
                element.setOrigin(NodeOrigin.ENRICHED_LEAF);
                element.setDirectLlmScore(leafScore);

                Optional<TaxonomyNode> nodeOpt = ctx.catalogueNode(leafCode, nodeRepository);
                if (nodeOpt.isPresent()) {
                    TaxonomyNode node = nodeOpt.get();
                    if (!layerSelector.shouldInclude(node, rootScore, hasDeepLeaf)) {
                        continue;
                    }
                    element.setTitle(node.getNameEn());
                    element.retainCatalogueTitles(node.getNameEn(), node.getNameDe());
                    element.setCatalogueUuid(node.getLevel() > 0 ? node.getUuid() : null);
                    element.setCatalogueTerm(node.getLevel() > 0 ? com.taxonomy.dto.CatalogueTerm.described(
                            node.getNameEn(), node.getNameDe(), node.getDescriptionEn(), node.getDescriptionDe()) : null);
                    element.setCatalogueOrigin(node.getLevel() > 0
                            ? com.taxonomy.dto.CatalogueElementOrigin.of(node.getSource(), node.getReference(), null) : null);
                    element.setTaxonomySheet(node.getTaxonomyRoot());
                    element.setTaxonomyDepth(node.getLevel());
                } else {
                    element.setTaxonomySheet(root);
                }

                element.setHierarchyPath(ctx.buildHierarchyPath(leafCode, taxonomyService));

                elements.add(element);
                includedCodes.add(leafCode);
                added++;
            }

            if (added > 0) {
                log.debug("Enriched layer {} with {} leaf node(s)", root, added);
            }
        }

        // Re-sort: anchors first, then by relevance descending
        elements.sort(Comparator
                .comparing(RequirementElementView::isAnchor).reversed()
                .thenComparing(Comparator.comparingDouble(RequirementElementView::getRelevance).reversed()));
    }
}
