package com.taxonomy.analysis.relations;

import java.util.*;
import static com.taxonomy.dto.RelationSearchModel.*;

/** Deterministic coverage ordering; no score, relation or evidence is inferred here. */
final class RelationIntentOrder {
    private RelationIntentOrder() { }
    private record Family(String type, Direction direction) { }

    static List<Intent> fair(List<Intent> input) {
        return fair(input, null);
    }

    /** A new frozen policy balances exact source passages without creating new claims or routes. */
    static List<Intent> fair(List<Intent> input, String original) {
        var sources = new LinkedHashMap<String, List<Intent>>();
        for (Intent intent : input) sources.computeIfAbsent(intent.contribution().source().id(), unused -> new ArrayList<>()).add(intent);
        var sourcePassages = original == null ? List.<com.taxonomy.reformulation.Statement.SourceSpan>of()
                : com.taxonomy.reformulation.Statement.SourceSpan.passages(original);
        var passageByContribution = new HashMap<Contribution, Integer>();
        if (original != null) for (Intent intent : input) passageByContribution.computeIfAbsent(intent.contribution(),
                contribution -> passage(original, sourcePassages, contribution.quote()));
        var passages = new HashMap<Integer, Integer>();
        var contributions = new HashMap<Contribution, Integer>();
        var types = new HashMap<String, Integer>();
        var families = new HashMap<Family, Integer>();
        var ordered = new ArrayList<Intent>(input.size());
        Comparator<Intent> next = Comparator.comparingInt((Intent i) -> original == null ? 0
                        : passages.getOrDefault(passageByContribution.get(i.contribution()), 0))
                .thenComparingInt(i -> contributions.getOrDefault(i.contribution(), 0))
                .thenComparingInt(i -> types.getOrDefault(i.type(), 0))
                .thenComparingInt(i -> families.getOrDefault(new Family(i.type(), i.direction()), 0));
        // Every source receives one turn per round in its original priority order.
        // Stable minima retain existing evidence leads when coverage counts tie.
        while (ordered.size() < input.size()) {
            for (var pending : sources.values()) {
                if (pending.isEmpty()) continue;
                Intent intent = pending.stream().min(next).orElseThrow();
                pending.remove(intent); ordered.add(intent);
                if (original != null) passages.merge(passageByContribution.get(intent.contribution()), 1, Integer::sum);
                contributions.merge(intent.contribution(), 1, Integer::sum);
                types.merge(intent.type(), 1, Integer::sum);
                families.merge(new Family(intent.type(), intent.direction()), 1, Integer::sum);
            }
        }
        return List.copyOf(ordered);
    }

    private static int passage(String original, List<com.taxonomy.reformulation.Statement.SourceSpan> spans, String quote) {
        if (quote == null || quote.isBlank()) return -1;
        int start = original.indexOf(quote);
        if (start < 0 || original.indexOf(quote, start + 1) >= 0) return -1;
        for (int i = 0; i < spans.size(); i++) {
            var span = spans.get(i);
            if (start >= span.start() && start + quote.length() <= span.end()) return i;
        }
        return -1; // Unclassified includes repeated and cross-passage quotes; never choose their first occurrence.
    }
}
