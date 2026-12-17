package com.taxonomy.dto;

import java.util.List;

/** Directed neighborhood of the selected projection, deliberately without relevance or propagated scores. */
public record GraphStructureView(GraphQueryEvidence evidence, String originNodeCode, Direction direction,
                                 int maxHops, List<Node> neighbors, List<Edge> traversedRelationships) {
    public enum Direction { UPSTREAM, DOWNSTREAM }

    public GraphStructureView {
        neighbors = List.copyOf(neighbors);
        traversedRelationships = List.copyOf(traversedRelationships);
    }

    @com.fasterxml.jackson.annotation.JsonProperty("totalNeighbors")
    public int totalNeighbors() { return neighbors.size(); }

    @com.fasterxml.jackson.annotation.JsonProperty("totalRelationships")
    public int totalRelationships() { return traversedRelationships.size(); }

    public record Node(String nodeCode, String title, String taxonomySheet, int hopDistance,
                       GraphNodeEvidence nodeEvidence) { }

    public record Edge(Long relationId, String sourceCode, String targetCode, String relationType,
                       int hopDistance, GraphEdgeEvidence evidence) { }
}
