package com.taxonomy.architecture.service;

import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.dto.ChangeImpactView;
import com.taxonomy.dto.GraphNeighborhoodView;
import com.taxonomy.dto.GraphStructureView;
import com.taxonomy.dto.RequirementImpactView;

/**
 * Service for graph-based architecture queries over the taxonomy.
 *
 * <p>Provides three categories of queries:
 * <ol>
 *   <li><b>Requirement Impact</b> — Which elements are affected by a business requirement?</li>
 *   <li><b>Upstream / Downstream</b> — What supports or depends on a given element?</li>
 *   <li><b>Failure / Change Impact</b> — What is affected if an element fails or changes?</li>
 * </ol>
 *
 * <p>Weighted queries traverse Git-present relations (SUPPORTS, REALIZES, USES) under
 * their declared score and hop policy. Canonical presence does not imply human
 * acceptance. Every query requires an explicitly selected exact revision.
 */
public interface ArchitectureGraphQueryService {
    /** All declared relation types, without any inference about impact, strength or acceptance. */
    GraphStructureView findStructure(RepositoryContext context, String commitId, String nodeCode,
                                     int maxHops, GraphStructureView.Direction direction);

    /** Internal composition entry point, reusing the same frozen snapshot for enriched answers. */
    ChangeImpactView findFailureImpact(GraphSnapshotReadService.SelectedGraphSnapshot snapshot, String nodeCode, int maxHops);


    /**
     * Finds elements impacted by a business requirement text.
     * Uses supplied scores to select anchors, then traverses the selected graph.
     * Scores never establish model membership, acceptance or relation evidence.
     *
     * @param scores    map of nodeCode → LLM score (0–100)
     * @param businessText  the requirement text
     * @param maxHops   maximum graph hops from anchors (1–5, clamped)
     * @return view of impacted elements and relationships
     */
    RequirementImpactView findImpactForRequirement(RepositoryContext context, String commitId, java.util.Map<String, Double> scores,
                                                    String businessText, int maxHops);

    /**
     * Finds upstream neighbors of a node (elements that feed into it).
     * Traverses incoming edges only.
     *
     * @param nodeCode  the starting node code
     * @param maxHops   maximum graph hops (1–5, clamped)
     * @return upstream neighborhood view
     */
    GraphNeighborhoodView findUpstream(RepositoryContext context, String commitId, String nodeCode, int maxHops);

    /**
     * Finds downstream neighbors of a node (elements that depend on it).
     * Traverses outgoing edges only.
     *
     * @param nodeCode  the starting node code
     * @param maxHops   maximum graph hops (1–5, clamped)
     * @return downstream neighborhood view
     */
    GraphNeighborhoodView findDownstream(RepositoryContext context, String commitId, String nodeCode, int maxHops);

    /**
     * Analyzes failure/change impact for a node.
     * Determines directly and indirectly affected elements using
     * relation-type-weighted propagation.
     *
     * @param nodeCode  the node that fails or changes
     * @param maxHops   maximum graph hops (1–5, clamped)
     * @return change impact view with directly and indirectly affected elements
     */
    ChangeImpactView findFailureImpact(RepositoryContext context, String commitId, String nodeCode, int maxHops);
}
