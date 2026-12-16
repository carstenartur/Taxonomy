package com.taxonomy.architecture.service;

import com.taxonomy.architecture.service.GraphSnapshotReadService.SelectedGraphSnapshot;
import com.taxonomy.dto.GraphNodeEvidence;
import com.taxonomy.dto.GraphQueryEvidence;
import com.taxonomy.dto.GraphStructureView;
import com.taxonomy.dto.GraphStructureView.Direction;
import com.taxonomy.relations.service.RelationProjectionReadService.SnapshotRelation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Unweighted breadth-first traversal. Visit a vertex once but retain every distinct projected edge. */
final class GraphStructureTraversal {
    private GraphStructureTraversal() { }

    static GraphStructureView traverse(SelectedGraphSnapshot graph, String origin, Direction direction,
                                       int limit, GraphQueryEvidence proof) {
        boolean outgoing = Objects.requireNonNull(direction) == Direction.DOWNSTREAM;
        var adjacency = new HashMap<String, List<SnapshotRelation>>();
        for (var edge : graph.proof().relations()) {
            String from = outgoing ? edge.sourceCode() : edge.targetCode();
            adjacency.computeIfAbsent(from, ignored -> new ArrayList<>()).add(edge);
        }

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
            for (var edge : adjacency.getOrDefault(visit.code(), List.of())) {
                // Even when following incoming edges, preserve the original source and target.
                edges.add(new GraphStructureView.Edge(edge.id(), edge.sourceCode(), edge.targetCode(),
                        edge.relationType().name(), hop, graph.evidenceFor(edge)));
                String code = outgoing ? edge.targetCode() : edge.sourceCode();
                if (!seen.add(code)) continue;
                if (hop < limit) pending.add(new Visit(code, hop));
                var node = graph.nodes().get(code);
                var evidence = new GraphNodeEvidence(node == null ? "SELECTED_RELATION_ENDPOINT"
                        : "SELECTED_DSL_ELEMENT", graph.proof().commitId(), node != null);
                nodes.add(new GraphStructureView.Node(code, node == null || node.title() == null ? code : node.title(),
                        node == null ? "" : node.taxonomyRoot(), hop, evidence));
            }
        }
        return new GraphStructureView(proof, origin, direction, limit, nodes, edges);
    }
}
