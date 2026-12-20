package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.CatalogueAnalysisPreview.Ranking;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.*;
import java.util.function.Function;
import java.util.function.BiFunction;

/** Bounded local retrieval leads; all source interpretation still sees the complete requirement. */
final class PassageCandidateRanking {
    static final int MAX_PASSAGE_QUERIES = com.taxonomy.dto.CandidateRetrievalPlan.MAX_QUERIES;
    record Query(SourceSpan span, Ranking ranking, Set<String> corroborated) { }
    record Selection(Ranking ranking, Ranking whole, List<Query> queries, int totalPassages) { }

    private PassageCandidateRanking() { }

    static Selection capture(String text, Set<String> roots, int limitPerRoot, Function<String, Ranking> retrieve) {
        return capture(text, roots, limitPerRoot, retrieve, (passage, codes) -> List.of());
    }

    static Selection capture(String text, Set<String> roots, int limitPerRoot, Function<String, Ranking> retrieve,
                             BiFunction<String, List<String>, List<String>> corroborate) {
        Objects.requireNonNull(text);
        if (limitPerRoot < 1 || limitPerRoot > CandidateCohort.MAX_CANDIDATES)
            throw new IllegalArgumentException("Invalid candidate retrieval bound");
        var cache = new LinkedHashMap<String, Ranking>();
        Ranking whole = Objects.requireNonNull(retrieve.apply(text));
        cache.put(text, whole);
        var passages = CandidateRetrievalPlan.sourceSpans(text, CandidateRetrievalPlan.DUTY_POLICY);
        var queries = new ArrayList<Query>();
        var cues = new HashMap<String, Set<String>>();
        int count = Math.min(MAX_PASSAGE_QUERIES, passages.size());
        for (int i = 0; i < count; i++) {
            // Evenly cover long inputs, including their first and last useful passages.
            int position = count <= 1 ? 0 : (int) ((long) i * (passages.size() - 1) / (count - 1));
            SourceSpan span = passages.get(position);
            Ranking ranking = cache.computeIfAbsent(span.exactText(), query -> Objects.requireNonNull(retrieve.apply(query)));
            var matches = cues.computeIfAbsent(span.exactText(), passage -> Set.copyOf(corroborate.apply(passage,
                    ranking.nodes().stream().filter(Node::architectureCandidate).map(Node::code).toList())));
            queries.add(new Query(span, ranking, matches));
        }

        var allNodes = new LinkedHashMap<String, Node>();
        for (Ranking ranking : cache.values()) for (Node node : ranking.nodes()) allNodes.putIfAbsent(node.code(), node);
        var direct = new ArrayList<Node>();
        for (String root : new TreeSet<>(roots)) {
            var leaders = candidates(whole, root);
            var rootSelection = new LinkedHashMap<String, Node>();
            int reserve = Math.max(1, (limitPerRoot + 3) / 4);
            for (Node node : leaders) {
                if (rootSelection.size() == reserve) break;
                rootSelection.putIfAbsent(node.code(), node);
            }
            // Repeated identical query strings keep all their source positions, but get one retrieval turn.
            var queues = new ArrayList<ArrayDeque<Node>>();
            var supported = new ArrayList<ArrayDeque<Node>>();
            var seenQueries = new HashSet<String>();
            var distinctClauses = new HashSet<String>();
            var clauseLeaders = new LinkedHashMap<String, Integer>();
            for (Query query : queries) {
                if (!seenQueries.add(query.span().exactText())) continue;
                var ranked = candidates(query.ranking(), root);
                if (ranked.isEmpty()) continue;
                if (distinctClauses.add(query.span().exactText().strip()))
                    clauseLeaders.merge(ranked.getFirst().code(), 1, Integer::sum);
                queues.add(new ArrayDeque<>(ranked));
                var local = new ArrayDeque<Node>();
                for (Node node : ranked) if (query.corroborated().contains(node.code())) local.add(node);
                if (!local.isEmpty()) supported.add(local);
            }
            // Reserve at most half the root for complete catalogue cues. A broad semantic hit
            // in every passage must not crowd out a specific, lower ranked counterpart.
            fill(rootSelection, spread(supported, limitPerRoot / 2), Math.min(limitPerRoot, rootSelection.size() + limitPerRoot / 2));
            for (var pending : queues)
                while (!pending.isEmpty() && rootSelection.containsKey(pending.peek().code())) pending.remove();
            queues.removeIf(ArrayDeque::isEmpty);
            queues = spread(queues, limitPerRoot - rootSelection.size());
            fill(rootSelection, queues, limitPerRoot);
            for (Node node : leaders) {
                if (rootSelection.size() == limitPerRoot) break;
                rootSelection.putIfAbsent(node.code(), node);
            }
            addInReviewOrder(direct, rootSelection, clauseLeaders);
        }
        var selected = new LinkedHashMap<String, Node>();
        for (Node node : Ranking.fairCandidates(direct)) selected.put(node.code(), node);

        var ancestors = new LinkedHashMap<String, Node>();
        for (Node node : selected.values()) {
            var visited = new HashSet<String>();
            String parent = node.parentCode();
            while (parent != null && visited.add(parent)) {
                Node ancestor = allNodes.get(parent);
                if (ancestor == null || !roots.contains(ancestor.taxonomyRoot())) break;
                if (!selected.containsKey(parent)) ancestors.putIfAbsent(parent, new Node(ancestor.code(),
                        ancestor.parentCode(), ancestor.taxonomyRoot(), ancestor.nameEn(), ancestor.nameDe(), null,
                        ancestor.analysisRole(), false, ancestor.sourceOrder(), "ANCESTOR"));
                parent = ancestor.parentCode();
            }
        }
        var nodes = new ArrayList<>(ancestors.values());
        nodes.addAll(selected.values());
        var associations = cache.values().stream().flatMap(ranking -> ranking.associations().stream())
                .filter(association -> selected.containsKey(association.sourceCode()) && selected.containsKey(association.targetCode()))
                .distinct().toList();
        return new Selection(new Ranking(whole.method(), List.copyOf(nodes), associations), whole, List.copyOf(queries), passages.size());
    }

    private static void fill(Map<String, Node> rootSelection, List<ArrayDeque<Node>> queues, int limitPerRoot) {
        boolean progress = true;
        while (rootSelection.size() < limitPerRoot && progress) {
            progress = false;
            for (var pending : queues) {
                while (!pending.isEmpty() && rootSelection.containsKey(pending.peek().code())) pending.remove();
                if (!pending.isEmpty() && rootSelection.size() < limitPerRoot) {
                    Node node = pending.remove();
                    rootSelection.put(node.code(), node);
                    progress = true;
                }
            }
        }
    }

    /** Keep the full-text leader, then give a first choice shared by distinct clauses an early turn. */
    private static void addInReviewOrder(List<Node> direct, LinkedHashMap<String, Node> selected,
                                         Map<String, Integer> clauseLeaders) {
        if (selected.isEmpty()) return;
        var first = selected.pollFirstEntry();
        direct.add(first.getValue());
        String shared = null;
        int votes = 1;
        for (var leader : clauseLeaders.entrySet()) {
            if (selected.containsKey(leader.getKey()) && leader.getValue() > votes) {
                shared = leader.getKey();
                votes = leader.getValue();
            }
        }
        if (shared != null) direct.add(selected.remove(shared));
        direct.addAll(selected.values());
    }

    private static List<Node> candidates(Ranking ranking, String root) {
        return ranking.nodes().stream().filter(Node::architectureCandidate).filter(node -> root.equals(node.taxonomyRoot())).toList();
    }

    private static ArrayList<ArrayDeque<Node>> spread(List<ArrayDeque<Node>> queues, int slots) {
        if (slots <= 0 || queues.size() <= 2) return new ArrayList<>(queues);
        var firstTurns = new LinkedHashSet<Integer>();
        firstTurns.add(slots == 1 ? queues.size() - 1 : 0);
        // Smaller source batches and prepared-neighbor reservations must also reach both ends.
        // Each next turn fills the largest remaining gap; ties retain source order.
        while (firstTurns.size() < queues.size()) {
            int chosen = -1, widest = -1;
            for (int i = 0; i < queues.size(); i++) {
                if (firstTurns.contains(i)) continue;
                int distance = Integer.MAX_VALUE;
                for (int previous : firstTurns) distance = Math.min(distance, Math.abs(previous - i));
                if (distance > widest) { chosen = i; widest = distance; }
            }
            firstTurns.add(chosen);
        }
        var ordered = new ArrayList<ArrayDeque<Node>>();
        for (int index : firstTurns) ordered.add(queues.get(index));
        return ordered;
    }
}
