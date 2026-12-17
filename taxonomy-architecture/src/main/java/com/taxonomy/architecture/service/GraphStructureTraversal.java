package com.taxonomy.architecture.service;

import com.taxonomy.architecture.service.GraphSnapshotReadService.SnapshotNode;
import com.taxonomy.dto.GraphNodeEvidence;
import com.taxonomy.dto.GraphQueryEvidence;
import com.taxonomy.dto.GraphStructureView;
import com.taxonomy.dto.GraphStructureView.Direction;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/** Unweighted breadth-first traversal. Visit a vertex once but retain every distinct projected edge. */
final class GraphStructureTraversal {
    private GraphStructureTraversal() { }

    /** The caller owns the projection. Resolve evidence only for edges reached within the hop limit. */
    static <E> GraphStructureView traverse(Map<String, SnapshotNode> labels, String origin, Direction direction,
                                          GraphQueryEvidence proof, Map<String, List<E>> adjacency,
                                          BiFunction<E, Integer, GraphStructureView.Edge> describe) {
        boolean outgoing = direction == Direction.DOWNSTREAM;
        int limit = proof.effectiveMaxHops();

        record Visit(String code, int distance) { }
        var pending = new ArrayDeque<Visit>();
        var seen = new HashSet<String>();
        var nodes = new ArrayList<GraphStructureView.Node>();
        var edges = new ArrayList<GraphStructureView.Edge>();
        seen.add(origin);
        pending.add(new Visit(origin, 0));
        while (!pending.isEmpty()) {
            var visit = pending.remove();
            int hop = visit.distance() + 1;
            for (var relation : adjacency.getOrDefault(visit.code(), List.of())) {
                // Even when following incoming edges, preserve the original source and target.
                var edge = describe.apply(relation, hop);
                edges.add(edge);
                String code = outgoing ? edge.targetCode() : edge.sourceCode();
                if (!seen.add(code)) continue;
                if (hop < limit) pending.add(new Visit(code, hop));
                var node = labels.get(code);
                var evidence = new GraphNodeEvidence(node == null ? "SELECTED_RELATION_ENDPOINT"
                        : "SELECTED_DSL_ELEMENT", proof.commitId(), node != null);
                nodes.add(new GraphStructureView.Node(code, node == null || node.title() == null ? code : node.title(),
                        node == null ? "" : node.taxonomyRoot(), hop, evidence));
            }
        }
        return new GraphStructureView(proof, origin, direction, limit, nodes, edges);
    }
}
