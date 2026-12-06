package com.taxonomy.architecture.pipeline;

import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.repository.TaxonomyNodeRepository;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.RelationHypothesisDto;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementRelationshipView;
import com.taxonomy.dto.RelationOrigin;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Injects provisional (AI-suggested) relation hypotheses as virtual edges
 * when no confirmed relations exist.
 *
 * <p>When the relationship list is empty but provisional relations are available,
 * this step adds the hypothesis endpoints to the element list (if not already present)
 * and creates corresponding {@link RequirementRelationshipView} entries marked as
 * {@code provisional (AI-suggested, not yet confirmed)}.
 *
 * <p>This ensures the architecture view is immediately useful even before any
 * confirmed taxonomy relations have been saved.
 *
 * <p><b>Safe extension point</b> — this step may be replaced or augmented
 * to change how provisional relations are injected, provided the context
 * element and relationship lists remain in a consistent state on exit.
 */
@Service
public class ProvisionalRelationStep implements ArchitecturePipelineStep {

    /** Stable pipeline step ID. */
    public static final String STEP_ID = "provisional-relation";

    private final TaxonomyNodeRepository nodeRepository;
    private final TaxonomyService taxonomyService;

    public ProvisionalRelationStep(TaxonomyNodeRepository nodeRepository,
                                   TaxonomyService taxonomyService) {
        this.nodeRepository = nodeRepository;
        this.taxonomyService = taxonomyService;
    }

    @Override
    public String id() { return STEP_ID; }

    @Override
    public int order() { return 600; }

    @Override
    public void apply(ArchitectureViewContext ctx) {
        List<RequirementRelationshipView> relationships = ctx.getRelationships();
        List<RelationHypothesisDto> provisionalRelations = ctx.getProvisionalRelations();

        if (!relationships.isEmpty()
                || provisionalRelations == null
                || provisionalRelations.isEmpty()) {
            return;
        }

        List<RequirementElementView> elements = ctx.getElements();
        Set<String> includedCodes = elements.stream()
                .map(RequirementElementView::getNodeCode)
                .collect(Collectors.toSet());

        boolean restricted = ctx.hasRelationRestrictions();
        boolean addedProvisional = false;
        for (RelationHypothesisDto hyp : provisionalRelations) {
            if (!hasText(hyp.getSourceCode()) || !hasText(hyp.getTargetCode())) {
                continue;
            }

            if (restricted) {
                String sourceRoot = ctx.catalogueNode(hyp.getSourceCode(), nodeRepository)
                        .map(TaxonomyNode::getTaxonomyRoot).orElse(null);
                String targetRoot = ctx.catalogueNode(hyp.getTargetCode(), nodeRepository)
                        .map(TaxonomyNode::getTaxonomyRoot).orElse(null);
                if (!ctx.admitsRelation(hyp.getSourceCode(), sourceRoot, hyp.getRelationType(),
                        hyp.getTargetCode(), targetRoot)) continue;
            }
            ensureElement(elements, includedCodes, hyp.getSourceCode(), hyp.getSourceName(),
                    ctx);
            ensureElement(elements, includedCodes, hyp.getTargetCode(), hyp.getTargetName(),
                    ctx);

            RequirementRelationshipView rv = new RequirementRelationshipView();
            rv.setSourceCode(hyp.getSourceCode());
            rv.setTargetCode(hyp.getTargetCode());
            rv.setRelationType(hyp.getRelationType());
            rv.setPropagatedRelevance(hyp.getConfidence());
            rv.setHopDistance(0);
            rv.setIncludedBecause("provisional (AI-suggested, not yet confirmed)");
            rv.setOrigin(RelationOrigin.SUGGESTED_CANDIDATE);
            rv.setConfidence(hyp.getConfidence());
            rv.setDerivationReason(hyp.getReasoning());
            rv.setPresenceReason("AI-suggested hypothesis; human approval not recorded");
            relationships.add(rv);
            addedProvisional = true;
        }

        ctx.setUsedProvisional(addedProvisional);
    }

    private void ensureElement(List<RequirementElementView> elements,
                                Set<String> includedCodes,
                                String nodeCode, String nodeName,
                                ArchitectureViewContext ctx) {
        if (includedCodes.contains(nodeCode)) {
            return;
        }
        RequirementElementView element = new RequirementElementView();
        element.setNodeCode(nodeCode);
        element.setRelevance(ctx.getScores().getOrDefault(nodeCode, 0d) / 100.0);
        element.setHopDistance(0);
        element.setAnchor(false);
        element.setIncludedBecause("provisional relation endpoint");
        element.setOrigin(NodeOrigin.SEED_CONTEXT);
        element.setDirectLlmScore(ctx.getScores().getOrDefault(nodeCode, 0d));
        element.setTitle(nodeName);

        Optional<TaxonomyNode> nodeOpt = ctx.catalogueNode(nodeCode, nodeRepository);
        if (nodeOpt.isPresent()) {
            TaxonomyNode node = nodeOpt.get();
            if (element.getTitle() == null) {
                element.setTitle(node.getNameEn());
            }
            element.retainCatalogueTitles(node.getNameEn(), node.getNameDe());
            element.setCatalogueUuid(node.getLevel() > 0 ? node.getUuid() : null);
            element.setCatalogueTerm(node.getLevel() > 0 ? com.taxonomy.dto.CatalogueTerm.described(
                    node.getNameEn(), node.getNameDe(), node.getDescriptionEn(), node.getDescriptionDe()) : null);
            element.setCatalogueOrigin(node.getLevel() > 0
                    ? com.taxonomy.dto.CatalogueElementOrigin.of(node.getSource(), node.getReference(), null) : null);
            element.setTaxonomySheet(node.getTaxonomyRoot());
        }

        element.setHierarchyPath(ctx.buildHierarchyPath(nodeCode, taxonomyService));

        elements.add(element);
        includedCodes.add(nodeCode);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
