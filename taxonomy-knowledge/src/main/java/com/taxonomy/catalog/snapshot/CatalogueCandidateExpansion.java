package com.taxonomy.catalog.snapshot;

import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.CatalogueAnalysisPreview.Ranking;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.PreparedRelationGraph.Hypothesis;

import java.util.*;

/** One hop from direct anchors. A busy root retains at least three quarters of its direct ranks. */
final class CatalogueCandidateExpansion {
    private CatalogueCandidateExpansion() { }

    static Ranking expand(Ranking ranking, List<Node> direct, PreparedRelationGraph graph, List<Hypothesis> allowed,
                          Map<String, RootCatalogueSnapshot.Node> catalogue, int limitPerRoot) {
        var byCode = new HashMap<String, Node>();
        var adjacency = new HashMap<String, List<Hypothesis>>();
        for (var edge : allowed) {
            adjacency.computeIfAbsent(edge.sourceCode(), unused -> new ArrayList<>()).add(edge);
            adjacency.computeIfAbsent(edge.targetCode(), unused -> new ArrayList<>()).add(edge);
        }
        adjacency.values().forEach(edges -> edges.sort(Comparator.comparing(Hypothesis::id)));
        var admitted = new LinkedHashMap<String, Node>();
        var counts = new HashMap<String, Integer>();
        for (var node : direct) {
            byCode.put(node.code(), node);
            admit(node, admitted, counts, limitPerRoot - limitPerRoot / 4);
        }
        var selected = new LinkedHashSet<Hypothesis>();
        for (var seed : direct) {
            if (!admit(seed, admitted, counts, limitPerRoot)) continue;
            for (var edge : adjacency.getOrDefault(seed.code(), List.of())) {
                if (selected.size() >= 256) break;
                String other = seed.code().equals(edge.sourceCode()) ? edge.targetCode() : edge.sourceCode();
                Node neighbor = byCode.get(other);
                if (neighbor == null) neighbor = project(catalogue.get(other), true);
                if (admit(neighbor, admitted, counts, limitPerRoot)) selected.add(edge);
            }
        }
        var nodes = ancestors(admitted.keySet(), catalogue);
        direct.stream().filter(n -> admitted.containsKey(n.code())).forEach(nodes::add);
        admitted.values().stream().filter(n -> !byCode.containsKey(n.code())).forEach(nodes::add);
        var associations = ranking.associations().stream().filter(pair -> admitted.containsKey(pair.sourceCode())
                && admitted.containsKey(pair.targetCode())).toList();
        return new Ranking(ranking.method(), List.copyOf(nodes), associations, List.of(),
                new PreparedRelationGraph.Focus(graph.preparationId(), graph.catalogueRevision(), graph.complete(),
                        List.copyOf(selected)));
    }

    static Ranking exclude(Ranking ranking, Set<String> excluded, Map<String, RootCatalogueSnapshot.Node> catalogue) {
        if (excluded.isEmpty() || ranking.nodes().stream().noneMatch(n -> n.architectureCandidate()
                && excluded.contains(n.code()))) return ranking;
        var retained = ranking.nodes().stream().filter(Node::architectureCandidate)
                .filter(n -> !excluded.contains(n.code())).toList();
        var selected = retained.stream().map(Node::code).collect(java.util.stream.Collectors.toSet());
        var nodes = ancestors(selected, catalogue);
        nodes.addAll(retained);
        var associations = ranking.associations().stream().filter(a -> selected.contains(a.sourceCode())
                && selected.contains(a.targetCode())).toList();
        return new Ranking(ranking.method(), List.copyOf(nodes), associations);
    }

    private static List<Node> ancestors(Set<String> selected, Map<String, RootCatalogueSnapshot.Node> catalogue) {
        var ancestors = new HashSet<String>();
        for (var code : selected) {
            var parent = catalogue.get(code).parentCode();
            while (parent != null && ancestors.add(parent)) parent = catalogue.get(parent).parentCode();
        }
        ancestors.removeAll(selected);
        var nodes = new ArrayList<Node>();
        ancestors.stream().map(catalogue::get).sorted(Comparator.comparingInt(RootCatalogueSnapshot.Node::level)
                .thenComparing(RootCatalogueSnapshot.Node::code)).forEach(node -> nodes.add(project(node, false)));
        return nodes;
    }

    private static boolean admit(Node node, Map<String, Node> admitted, Map<String, Integer> counts, int cap) {
        if (admitted.containsKey(node.code())) return true;
        if (admitted.size() >= CandidateCohort.MAX_CANDIDATES || counts.getOrDefault(node.taxonomyRoot(), 0) >= cap)
            return false;
        admitted.put(node.code(), node);
        counts.merge(node.taxonomyRoot(), 1, Integer::sum);
        return true;
    }

    private static Node project(RootCatalogueSnapshot.Node source, boolean candidate) {
        return new Node(source.code(), source.parentCode(), source.taxonomyRoot(), source.nameEn(), source.nameDe(), null,
                source.analysisRole(), candidate, source.sortOrder(), candidate ? "PREPARED_RELATION" : "ANCESTOR");
    }
}
