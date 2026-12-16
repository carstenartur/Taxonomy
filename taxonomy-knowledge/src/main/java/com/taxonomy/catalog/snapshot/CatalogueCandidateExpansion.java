package com.taxonomy.catalog.snapshot;

import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.CatalogueAnalysisPreview.Ranking;
import com.taxonomy.dto.CatalogueAnalysisPreview.Relationship;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.PreparedRelationGraph.Hypothesis;

import java.util.*;

/** One hop from direct anchors. A busy root retains at least three quarters of its direct ranks. */
final class CatalogueCandidateExpansion {
    private CatalogueCandidateExpansion() { }

    static Ranking expand(Ranking ranking, List<Node> direct, PreparedRelationGraph graph, List<Hypothesis> allowed,
                          Map<String, RootCatalogueSnapshot.Node> catalogue, int limitPerRoot, Set<String> supported) {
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
        // The global per-root cut already protected the direct leaders. Spend the neighbour
        // reserve on a named function before incidental semantic matches can fill it.
        var seeds = supported.isEmpty() ? direct : direct.stream()
                .sorted(Comparator.comparing(node -> !supported.contains(node.code()))).toList();
        for (var seed : seeds) {
            if (!admit(seed, admitted, counts, limitPerRoot)) continue;
            for (var edge : adjacency.getOrDefault(seed.code(), List.of())) {
                if (selected.size() >= 256) break;
                String other = seed.code().equals(edge.sourceCode()) ? edge.targetCode() : edge.sourceCode();
                Node neighbor = byCode.get(other);
                if (neighbor == null) neighbor = project(catalogue.get(other), "PREPARED_RELATION");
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

    /** Reserve at most a quarter per root for unscored alternatives on the analysis path only. */
    static Ranking withReviewHints(Ranking ranking, Map<String, RootCatalogueSnapshot.Node> catalogue,
                                   int limit, List<String> hints, Set<String> corroborated) {
        if (limit < 4 || hints.isEmpty()) return ranking;
        var selected = new LinkedHashMap<String, Node>();
        var counts = new HashMap<String, Integer>();
        var direct = new LinkedHashMap<String, Node>();
        var affected = new HashSet<String>();
        for (var hint : hints) affected.add(catalogue.get(hint).taxonomyRoot());
        for (var node : ranking.nodes()) {
            if (!node.architectureCandidate()) continue;
            direct.putIfAbsent(node.code(), node);
            if (!affected.contains(node.taxonomyRoot()) || !counts.containsKey(node.taxonomyRoot())
                    || corroborated.contains(node.code()))
                admit(node, selected, counts, limit);
        }
        var reserved = new HashMap<String, Integer>();
        for (var code : hints) {
            if (selected.containsKey(code)) continue;
            // Reordering a real result must preserve its score and provenance.
            var hint = direct.get(code);
            if (hint == null) hint = project(catalogue.get(code), "REVIEW_HINT");
            if (reserved.getOrDefault(hint.taxonomyRoot(), 0) < limit / 4 && admit(hint, selected, counts, limit))
                reserved.merge(hint.taxonomyRoot(), 1, Integer::sum);
        }
        if (reserved.isEmpty()) return ranking;
        for (var node : direct.values()) admit(node, selected, counts, limit);
        // The global position is also used to rank targets. Refill each root's own positions
        // before appending any new positions in roots with spare capacity.
        var positions = new LinkedHashMap<String, ArrayDeque<Node>>();
        for (var node : selected.values())
            positions.computeIfAbsent(node.taxonomyRoot(), unused -> new ArrayDeque<>()).add(node);
        var nodes = ancestors(selected.keySet(), catalogue);
        for (var node : direct.values()) {
            var queue = positions.get(node.taxonomyRoot());
            if (queue != null && !queue.isEmpty()) nodes.add(queue.remove());
        }
        positions.values().forEach(nodes::addAll);
        var associations = ranking.associations().stream().filter(a -> selected.containsKey(a.sourceCode())
                && selected.containsKey(a.targetCode())).toList();
        return new Ranking(ranking.method(), List.copyOf(nodes), associations);
    }

    /** Preserve every original rank. Spend the remaining budget only on neighbours with a visible edge. */
    static Ranking withRecordedNeighbors(Ranking ranking, Iterator<Relationship> verified,
                                         Map<String, RootCatalogueSnapshot.Node> catalogue,
                                         int limitPerRoot, int maxShown) {
        if (!verified.hasNext()) return ranking;
        var admitted = new LinkedHashMap<String, Node>();
        var counts = new HashMap<String, Integer>();
        for (var node : ranking.nodes()) {
            if (node.architectureCandidate() && admitted.putIfAbsent(node.code(), node) == null)
                counts.merge(node.taxonomyRoot(), 1, Integer::sum);
        }
        var original = Set.copyOf(admitted.keySet());
        var relationships = new LinkedHashSet<>(ranking.relationships());
        while (relationships.size() < maxShown && verified.hasNext()) {
            var edge = verified.next();
            // Existing pairs were already ranked. Never use newly added neighbours as seeds.
            if (original.contains(edge.sourceCode()) == original.contains(edge.targetCode())) continue;
            String other = original.contains(edge.sourceCode()) ? edge.targetCode() : edge.sourceCode();
            if (admit(project(catalogue.get(other), "RECORDED_RELATION"), admitted, counts, limitPerRoot))
                relationships.add(edge);
        }
        if (admitted.size() == original.size()) return ranking;
        var nodes = new LinkedHashMap<String, Node>();
        ancestors(admitted.keySet(), catalogue).forEach(node -> nodes.put(node.code(), node));
        ranking.nodes().forEach(node -> nodes.put(node.code(), node));
        nodes.putAll(admitted);
        return new Ranking(ranking.method(), List.copyOf(nodes.values()), ranking.associations(),
                List.copyOf(relationships), ranking.preparedFocus());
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
                .thenComparing(RootCatalogueSnapshot.Node::code)).forEach(node -> nodes.add(project(node, "ANCESTOR")));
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

    private static Node project(RootCatalogueSnapshot.Node source, String provenance) {
        return new Node(source.code(), source.parentCode(), source.taxonomyRoot(), source.nameEn(), source.nameDe(), null,
                source.analysisRole(), !"ANCESTOR".equals(provenance), source.sortOrder(), provenance);
    }
}
