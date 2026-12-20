package com.taxonomy.architecture.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Read-only comparison. Service IDs and reference IDs must be stable across both variants. */
public final class CapabilityMigration {
    private CapabilityMigration() {}

    public record Assignment(String organisation, String capability, String service,
                             String owner, String reference, Set<String> prerequisites) {
        public Assignment {
            if (organisation.isBlank() || capability.isBlank() || service.isBlank()) {
                throw new IllegalArgumentException("Missing identity");
            }
            prerequisites = Set.copyOf(prerequisites);
        }
    }

    public record Comparison(Map<String, List<Assignment>> current, Map<String, List<Assignment>> target,
                             List<String> migrationOrder, List<String> findings) {}

    public static Comparison compare(Collection<Assignment> current, Collection<Assignment> target) {
        var findings = new ArrayList<String>();
        var before = group(current, "Current", findings);
        var after = group(target, "Target", findings);
        var pending = new TreeMap<String, Set<String>>();
        for (Assignment row : target) {
            pending.computeIfAbsent(row.service(), ignored -> new TreeSet<>()).addAll(row.prerequisites());
            if (!current.contains(row)) findings.add("Configure " + row);
        }
        for (Assignment row : current) {
            if (!target.contains(row)) findings.add("Review withdrawal after cutover: " + row);
            if (target.stream().noneMatch(next -> next.organisation().equals(row.organisation())
                    && next.capability().equals(row.capability()))) {
                findings.add("Lost coverage: " + row.organisation() + " / " + row.capability());
            }
        }
        for (var entry : pending.entrySet()) {
            if (!pending.keySet().containsAll(entry.getValue())) {
                throw new IllegalArgumentException("Unknown prerequisite for " + entry.getKey());
            }
        }
        var order = new ArrayList<String>();
        while (!pending.isEmpty()) {
            String ready = pending.entrySet().stream().filter(e -> e.getValue().isEmpty())
                    .map(Map.Entry::getKey).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Dependency cycle: " + pending.keySet()));
            order.add(ready);
            pending.remove(ready);
            pending.values().forEach(deps -> deps.remove(ready));
        }
        return new Comparison(before, after, List.copyOf(order), List.copyOf(findings));
    }

    private static Map<String, List<Assignment>> group(Collection<Assignment> rows, String variant,
                                                       List<String> findings) {
        var groups = new TreeMap<String, List<Assignment>>();
        var owners = new TreeMap<String, String>();
        for (Assignment row : rows) {
            var group = groups.computeIfAbsent(row.capability(), ignored -> new ArrayList<>());
            if (group.contains(row)) throw new IllegalArgumentException("Duplicate assignment");
            group.add(row);
            String label = variant + " " + row.service();
            if (row.reference().isBlank()) findings.add(label + " lacks Deutschland-Architektur reference");
            if (row.owner().isBlank()) findings.add(label + " has no owner");
            else if (!owners.computeIfAbsent(row.service(), ignored -> row.owner()).equals(row.owner())) {
                findings.add(label + " has conflicting owners");
            }
        }
        groups.forEach((capability, group) -> {
            var services = new TreeSet<String>();
            group.forEach(row -> services.add(row.service()));
            if (services.size() > 1) findings.add(variant + " review parallel services for " + capability + ": " + services);
        });
        groups.replaceAll((key, value) -> List.copyOf(value));
        return Map.copyOf(groups);
    }
}
