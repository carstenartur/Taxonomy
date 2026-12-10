package com.taxonomy.editor;

import com.taxonomy.dsl.command.ArchitectureCommand.ImportCatalogueResponsibilities;
import com.taxonomy.dsl.command.ArchitectureCommand.SetCatalogueResponsibility;
import com.taxonomy.dsl.model.ArchitectureOrganization;
import com.taxonomy.dsl.model.CatalogueResponsibility;
import com.taxonomy.editor.ArchitectureEditorController.CatalogueDirectory;
import com.taxonomy.exchange.CatalogueResponsibilityWorkbook.Assignment;
import com.taxonomy.exchange.CatalogueResponsibilityWorkbook.SelectedRow;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Maps worksheet values against the organizations and catalogue of the selected editor revision. */
final class CatalogueResponsibilityMapping {
    private record Input(int rowNumber, String code, String organization) {}
    record Issue(int rowNumber, String code, String value) {}
    record Change(String code, String organization) {}
    record Mapping(List<ArchitectureOrganization> newOrganizations, List<SetCatalogueResponsibility> assignments,
                   int unchanged, List<Issue> issues, List<Change> changes, List<Issue> skipped) {}

    private static final Pattern LEADING_ID = Pattern.compile("[\\p{L}\\p{N}_.-]+");
    private static final Pattern HYPHENATED_TITLE = Pattern.compile("[\\p{L}][\\p{L}-]*");
    private static final String PATH_SEPARATOR = " / ";

    private CatalogueResponsibilityMapping() {}

    static List<Assignment> export(List<ArchitectureOrganization> organizations, List<CatalogueResponsibility> assignments) {
        var units = new Units(organizations);
        return assignments.stream()
                .sorted(Comparator.comparing(CatalogueResponsibility::code))
                .map(a -> new Assignment(a.code(), units.exportLabel(a.organizationId())))
                .toList();
    }

    static Mapping plan(CatalogueDirectory directory, List<SelectedRow> rows) {
        return plan(directory, rows, false);
    }

    static Mapping plan(CatalogueDirectory directory, List<SelectedRow> rows, boolean skipUnknownTaxonomyIds) {
        var units = new Units(directory.organizations());
        var catalogue = new HashMap<String, Set<String>>();
        directory.catalogue().forEach(n -> addLabel(catalogue, n.code(), n.code()));
        var current = new HashMap<String, String>();
        directory.assignments().forEach(a -> current.put(a.code(), a.organizationId()));
        var inputs = new ArrayList<Input>();
        var issues = new ArrayList<Issue>();
        var skipped = new ArrayList<Issue>();
        for (var row : rows) {
            if (row.organization().isBlank()) continue;
            var code = leadingCode(row.taxonomyId(), catalogue);
            if (code.size() != 1) {
                String issueCode = code.isEmpty() ? "UNKNOWN_TAXONOMY_ID" : "AMBIGUOUS_TAXONOMY_ID";
                var issue = new Issue(row.rowNumber(), issueCode, row.taxonomyId());
                if (skipUnknownTaxonomyIds && code.isEmpty()) skipped.add(issue);
                else issues.add(issue);
                // Excluded rows must never create organizations or affect other rows' name resolution.
                continue;
            }
            inputs.add(new Input(row.rowNumber(), code.iterator().next(), row.organization().strip()));
        }

        // Materialize explicit paths first so that a bare name matches the same set of units in any worksheet order.
        var resolved = new HashMap<String, String>();
        var errors = new HashMap<String, String>();
        inputs.stream().map(Input::organization).distinct()
                .sorted(Comparator.comparing(name -> !name.contains(PATH_SEPARATOR))).forEach(name -> {
                    try {
                        resolved.put(name, units.resolve(name));
                    } catch (InvalidUnit ex) {
                        errors.put(name, ex.getMessage());
                    }
                });

        var selected = new HashMap<String, String>();
        var changes = new ArrayList<SetCatalogueResponsibility>();
        int unchanged = 0;
        for (var row : inputs) {
            String error = errors.get(row.organization());
            if (error != null) {
                issues.add(new Issue(row.rowNumber(), error, row.organization()));
                continue;
            }
            String unit = resolved.get(row.organization());
            String previous = selected.putIfAbsent(row.code(), unit);
            if (previous != null) {
                if (!previous.equals(unit)) issues.add(new Issue(row.rowNumber(), "CONFLICTING_ASSIGNMENTS", row.code()));
            } else if (unit.equals(current.get(row.code()))) {
                unchanged++;
            } else {
                changes.add(new SetCatalogueResponsibility(row.code(), unit));
            }
        }
        issues.sort(Comparator.comparingInt(Issue::rowNumber));
        skipped.sort(Comparator.comparingInt(Issue::rowNumber));
        var sample = changes.stream().limit(20)
                .map(a -> new Change(a.code(), units.exportLabel(a.organizationId()))).toList();
        return new Mapping(List.copyOf(units.created), List.copyOf(changes), unchanged, List.copyOf(issues), sample,
                List.copyOf(skipped));
    }

    private static Set<String> leadingCode(String value, Map<String, Set<String>> catalogue) {
        var matcher = LEADING_ID.matcher(value.strip());
        if (!matcher.lookingAt()) return Set.of();
        String token = matcher.group();
        // Try catalogue IDs longest first. A longer number or numbered child never matches a shorter ID.
        int end = token.length();
        while (end > 0) {
            if (end <= 128) {
                String candidate = token.substring(0, end);
                var codes = catalogue.get(key(candidate));
                if (codes != null) return codes.contains(candidate) ? Set.of(candidate) : codes;
            }
            char last = token.charAt(end - 1);
            if (last == '.' || last == '-') {
                end--;
            } else {
                int hyphen = token.lastIndexOf('-', end - 1);
                if (hyphen < 1 || !HYPHENATED_TITLE.matcher(token).region(hyphen + 1, end).matches()) break;
                end = hyphen;
                // An alphabetic suffix after a numeric ID can be an attached title (BP-1000-Beschreibung).
                // Never reduce an unknown BP-... entry to its top-level root BP.
                if (!Character.isDigit(token.charAt(end - 1)) && token.lastIndexOf('-', end - 1) < 0) break;
            }
        }
        return Set.of();
    }

    private static String key(String value) {
        return value.strip().toLowerCase(Locale.ROOT);
    }

    private static void addLabel(Map<String, Set<String>> labels, String name, String id) {
        labels.computeIfAbsent(key(name), ignored -> new HashSet<>()).add(id);
    }

    private static final class InvalidUnit extends IllegalArgumentException {
        private InvalidUnit(String code) { super(code); }
    }

    private static final class Units {
        private final Map<String, ArchitectureOrganization> byId = new HashMap<>();
        private final Map<String, Set<String>> labels = new HashMap<>();
        private final Map<String, Map<String, Set<String>>> children = new HashMap<>();
        private final List<ArchitectureOrganization> created = new ArrayList<>();

        Units(List<ArchitectureOrganization> initial) {
            initial.forEach(u -> byId.put(u.id(), u));
            initial.forEach(this::index);
        }

        private void index(ArchitectureOrganization unit) {
            addLabel(labels, unit.title(), unit.id());
            addLabel(children.computeIfAbsent(unit.parentId(), ignored -> new HashMap<>()), unit.title(), unit.id());
        }

        private String exportLabel(String id) {
            var titles = new ArrayDeque<String>();
            var seen = new HashSet<String>();
            int length = 0;
            for (var unit = byId.get(id); unit != null; unit = byId.get(unit.parentId())) {
                if (!seen.add(unit.id())) throw new IllegalArgumentException("Cyclic organization directory");
                length += unit.title().length() + (titles.isEmpty() ? 0 : PATH_SEPARATOR.length());
                if (length > 32767) return id; // Excel's maximum text length per cell.
                titles.push(unit.title());
            }
            if (titles.isEmpty()) return id;
            String path = String.join(PATH_SEPARATOR, titles);
            return matches(path.strip()).equals(Set.of(id)) ? path : id;
        }

        private Set<String> matches(String value) {
            if (byId.containsKey(value)) return Set.of(value);
            Set<String> names = labels.getOrDefault(key(value), Set.of());
            if (!value.contains(PATH_SEPARATOR)) return names;
            // A literal title can be identical to another unit's hierarchy path.
            Set<String> parents = Collections.singleton(null);
            for (String part : value.split(PATH_SEPARATOR, -1)) {
                var next = new HashSet<String>();
                for (var parent : parents) {
                    next.addAll(children.getOrDefault(parent, Map.of()).getOrDefault(key(part), Set.of()));
                }
                if (next.isEmpty()) return names;
                parents = next;
            }
            parents.addAll(names);
            return parents;
        }

        private String resolve(String label) {
            String existing = unique(matches(label));
            if (existing != null) return existing;

            // The directory uses ' / ' for hierarchy. A slash within a name, e.g. IT/OT, stays literal.
            String parent = null;
            for (String component : label.split(PATH_SEPARATOR, -1)) {
                String title = component.strip();
                if (!ArchitectureOrganization.validTitle(title)) {
                    throw new InvalidUnit("INVALID_ORGANIZATION");
                }
                String child = unique(children.getOrDefault(parent, Map.of()).get(key(title)));
                if (child == null) {
                    String source = "catalogue-responsibility\0" + (parent == null ? "" : parent) + "\0" + key(title);
                    child = UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8)).toString();
                    if (byId.containsKey(child) || created.size() >= ImportCatalogueResponsibilities.MAX_ROWS) {
                        throw new InvalidUnit("INVALID_ORGANIZATION");
                    }
                    var unit = new ArchitectureOrganization(child, title, parent);
                    created.add(unit);
                    byId.put(child, unit);
                    index(unit);
                }
                parent = child;
            }
            return parent;
        }

        private static String unique(Set<String> ids) {
            if (ids == null || ids.isEmpty()) return null;
            if (ids.size() > 1) throw new InvalidUnit("AMBIGUOUS_ORGANIZATION");
            return ids.iterator().next();
        }
    }
}
