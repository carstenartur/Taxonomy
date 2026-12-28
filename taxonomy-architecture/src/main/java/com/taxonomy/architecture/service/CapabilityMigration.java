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
            if (organisation == null || organisation.isBlank() || capability == null || capability.isBlank()
                    || service == null || service.isBlank()) {
                throw new IllegalArgumentException("Missing identity");
            }
            reference = reference == null ? "" : reference;
            if (prerequisites == null || prerequisites.stream().anyMatch(id -> id == null || id.isBlank())) {
                throw new IllegalArgumentException("Expected prerequisite service IDs");
            }
            prerequisites = Set.copyOf(prerequisites);
        }
    }

    /** Caller-supplied snapshot. Membership alone never approves a service. */
    public record Catalogue(String name, String version, Set<String> ids) {
        public Catalogue {
            if (name == null || name.isBlank() || version == null || version.isBlank()
                    || ids == null || ids.size() > 10_000 || ids.stream().anyMatch(id -> id == null || id.isBlank())) {
                throw new IllegalArgumentException("Supply a named, versioned catalogue with at most 10000 nonblank IDs");
            }
            ids = Set.copyOf(ids);
        }
    }

    public enum ReferenceStatus { MISSING, UNCHECKED, UNKNOWN, KNOWN }
    public record ReferenceCheck(String variant, String organisation, String capability, String service,
                                 String reference, ReferenceStatus status, String catalogueName, String catalogueVersion) {}

    /** Unselected prerequisites remain visible but are never added to the requested steps. */
    public record Selection(List<String> requested, List<String> directPrerequisites,
                            List<String> indirectPrerequisites, List<String> missingSelections,
                            boolean dependencyComplete) {}

    public record Comparison(Map<String, List<Assignment>> current, Map<String, List<Assignment>> target,
                             List<String> migrationOrder, List<String> findings, List<ReferenceCheck> references,
                             Selection selection) {}

    public static Comparison compare(Collection<Assignment> current, Collection<Assignment> target) {
        return compare(current, target, null);
    }

    public static Comparison compare(Collection<Assignment> current, Collection<Assignment> target, Catalogue catalogue) {
        return compare(current, target, catalogue, null);
    }

    public static Comparison compare(Collection<Assignment> current, Collection<Assignment> target,
                                     Catalogue catalogue, List<String> selectedServices) {
        var checks = new ArrayList<ReferenceCheck>();
        var findings = new ArrayList<String>();
        var before = group(current, "Current", findings, checks, catalogue);
        var after = group(target, "Target", findings, checks, catalogue);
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
        // Keep the original edges for selection review while the topological sort consumes pending.
        var dependencies = new TreeMap<String, Set<String>>();
        pending.forEach((service, required) -> dependencies.put(service, Set.copyOf(required)));
        var order = new ArrayList<String>();
        while (!pending.isEmpty()) {
            String ready = pending.entrySet().stream().filter(e -> e.getValue().isEmpty())
                    .map(Map.Entry::getKey).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Dependency cycle: " + pending.keySet()));
            order.add(ready);
            pending.remove(ready);
            pending.values().forEach(deps -> deps.remove(ready));
        }
        var selection = selectedServices == null ? null : reviewSelection(selectedServices, order, dependencies);
        return new Comparison(before, after, List.copyOf(order), List.copyOf(findings), List.copyOf(checks), selection);
    }

    private static Selection reviewSelection(List<String> selected, List<String> order,
                                              Map<String, Set<String>> dependencies) {
        if (selected.isEmpty() || selected.size() > order.size()) {
            throw new IllegalArgumentException("Select distinct target services");
        }
        var requested = new TreeSet<String>();
        var direct = new TreeSet<String>();
        for (String id : selected) {
            if (id == null || !dependencies.containsKey(id) || !requested.add(id)) {
                throw new IllegalArgumentException("Unknown or duplicate migration step");
            }
            direct.addAll(dependencies.get(id));
        }
        // Every prerequisite precedes its consumer. One reverse pass reaches the full closure.
        var required = new TreeSet<>(direct);
        for (String id : order.reversed()) {
            if (required.contains(id)) required.addAll(dependencies.get(id));
        }
        var missing = order.stream().filter(required::contains).filter(id -> !requested.contains(id)).toList();
        return new Selection(order.stream().filter(requested::contains).toList(),
                order.stream().filter(direct::contains).toList(),
                order.stream().filter(required::contains).filter(id -> !direct.contains(id)).toList(),
                missing, missing.isEmpty());
    }

    private static Map<String, List<Assignment>> group(Collection<Assignment> rows, String variant,
                                                       List<String> findings, List<ReferenceCheck> checks, Catalogue catalogue) {
        var groups = new TreeMap<String, List<Assignment>>();
        var owners = new TreeMap<String, String>();
        for (Assignment row : rows) {
            var group = groups.computeIfAbsent(row.capability(), ignored -> new ArrayList<>());
            if (group.contains(row)) throw new IllegalArgumentException("Duplicate assignment");
            group.add(row);
            String label = variant + " " + row.service();
            var status = row.reference().isBlank() ? ReferenceStatus.MISSING
                    : catalogue == null ? ReferenceStatus.UNCHECKED
                    : catalogue.ids().contains(row.reference()) ? ReferenceStatus.KNOWN : ReferenceStatus.UNKNOWN;
            checks.add(new ReferenceCheck(variant, row.organisation(), row.capability(), row.service(), row.reference(),
                    status, catalogue == null ? null : catalogue.name(), catalogue == null ? null : catalogue.version()));
            if (status == ReferenceStatus.MISSING) findings.add(label + " lacks Deutschland-Architektur reference");
            if (status == ReferenceStatus.UNKNOWN) findings.add(label + " has unknown reference " + row.reference()
                    + " in " + catalogue.name() + " " + catalogue.version());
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
