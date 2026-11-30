package com.taxonomy.analysis.relations;

import java.util.*;
import static com.taxonomy.dto.RelationSearchModel.*;

/** Deterministic coverage ordering; no score, relation or evidence is inferred here. */
final class RelationIntentOrder {
    private RelationIntentOrder() { }
    private record Family(String type, Direction direction) { }

    static List<Intent> fair(List<Intent> input) {
        var sources = new LinkedHashMap<String, List<Intent>>();
        for (Intent intent : input) sources.computeIfAbsent(intent.contribution().source().id(), unused -> new ArrayList<>()).add(intent);
        var contributions = new HashMap<Contribution, Integer>();
        var types = new HashMap<String, Integer>();
        var families = new HashMap<Family, Integer>();
        var ordered = new ArrayList<Intent>(input.size());
        Comparator<Intent> next = Comparator.comparingInt((Intent i) -> contributions.getOrDefault(i.contribution(), 0))
                .thenComparingInt(i -> types.getOrDefault(i.type(), 0))
                .thenComparingInt(i -> families.getOrDefault(new Family(i.type(), i.direction()), 0));
        // Every source receives one turn per round in its original priority order.
        // Stable minima retain existing evidence leads when coverage counts tie.
        while (ordered.size() < input.size()) {
            for (var pending : sources.values()) {
                if (pending.isEmpty()) continue;
                Intent intent = pending.stream().min(next).orElseThrow();
                pending.remove(intent); ordered.add(intent);
                contributions.merge(intent.contribution(), 1, Integer::sum);
                types.merge(intent.type(), 1, Integer::sum);
                families.merge(new Family(intent.type(), intent.direction()), 1, Integer::sum);
            }
        }
        return List.copyOf(ordered);
    }
}
