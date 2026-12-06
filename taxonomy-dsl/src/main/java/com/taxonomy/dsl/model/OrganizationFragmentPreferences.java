package com.taxonomy.dsl.model;

import com.taxonomy.dsl.ast.BlockAst;
import com.taxonomy.dsl.ast.PropertyAst;
import com.taxonomy.dsl.planning.ArchitectureBrief;
import com.taxonomy.dto.ArchitectureFragmentMatch;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;

/** Resolves explicitly designated local elements within a single versioned architecture. */
public final class OrganizationFragmentPreferences {

    public static final String PREFIX = "x-preferred-fragment.";

    private OrganizationFragmentPreferences() {}

    public record Preference(String targetOrgId, String targetOrgTitle, String ruleOrgId, String ruleOrgTitle,
                             String elementId, String elementTitle, String elementType) {}

    public static boolean knownFamily(String family) {
        return family != null && ArchitectureFragmentMatch.CURRENT_IDS.contains(family);
    }

    /** Preserve ambiguity from the tolerant parser before duplicate keys are collapsed into canonical maps. */
    public static boolean hasAmbiguousProperties(BlockAst block) {
        if (!"organization".equals(block.getKind()) && !"source".equals(block.getKind())) return false;
        Set<String> seen = new HashSet<>();
        for (PropertyAst property : block.getProperties()) {
            String key = property.key();
            if ((key.startsWith(PREFIX) || ArchitectureBrief.TARGET_ORGANIZATION_PROPERTY.equals(key)
                    || "organization".equals(block.getKind()) && ("title".equals(key) || "parentId".equals(key)))
                    && !seen.add(key)) return true;
        }
        return false;
    }

    public static void validate(CanonicalArchitectureModel model, BiConsumer<String, String> error) {
        if (model.hasAmbiguousFragmentPreferences())
            error.accept("AMBIGUOUS_FRAGMENT_PREFERENCE", "Organization preferences require unambiguous declarations");
        Set<String> referenced = new HashSet<>();
        for (var unit : model.getOrganizations()) unit.extensions().forEach((key, id) -> {
            if (key.startsWith(PREFIX)) referenced.add(id);
        });
        if (referenced.isEmpty()) return;
        var elements = addressableElements(model, referenced);
        for (var unit : model.getOrganizations()) {
            for (var property : unit.extensions().entrySet()) {
                if (!property.getKey().startsWith(PREFIX)) continue;
                String family = property.getKey().substring(PREFIX.length());
                if (!knownFamily(family)) error.accept("UNKNOWN_FRAGMENT_FAMILY", "Unknown reusable fragment family " + family);
                if (!elements.containsKey(property.getValue()))
                    error.accept("INVALID_FRAGMENT_ELEMENT", "Preference must identify one typed local element in " + unit.id());
            }
        }
    }

    private record Rule(ArchitectureOrganization unit, String elementId) {}

    /** The nearest ancestor with an explicit rule wins independently for each fragment family. */
    public static Map<String, Preference> resolve(CanonicalArchitectureModel model) {
        if (model.hasAmbiguousFragmentPreferences() || model.getOrganizations().isEmpty()) return Map.of();
        var brief = ArchitectureBrief.read(model);
        String targetId = brief.fields().get(ArchitectureBrief.TARGET_ORGANIZATION);
        if (targetId == null || brief.problem() != null) return Map.of();
        var units = new HashMap<String, ArchitectureOrganization>();
        for (var unit : model.getOrganizations()) {
            if (!ArchitectureOrganization.validId(unit.id()) || units.putIfAbsent(unit.id(), unit) != null) return Map.of();
        }
        var target = units.get(targetId);
        if (target == null) return Map.of();
        Map<String, Rule> rules = new HashMap<>();
        Set<String> referenced = new HashSet<>();
        var seen = new HashSet<String>();
        for (var unit = target; unit != null; unit = units.get(unit.parentId())) {
            if (!seen.add(unit.id()) || !ArchitectureOrganization.validTitle(unit.title())
                    || unit.parentId() != null && !units.containsKey(unit.parentId())) return Map.of();
            for (var property : unit.extensions().entrySet()) {
                if (!property.getKey().startsWith(PREFIX)) continue;
                String family = property.getKey().substring(PREFIX.length());
                if (!knownFamily(family)) return Map.of();
                if (rules.putIfAbsent(family, new Rule(unit, property.getValue())) == null)
                    referenced.add(property.getValue());
            }
        }
        if (rules.isEmpty()) return Map.of();
        var elements = addressableElements(model, referenced);
        if (elements.size() != referenced.size()) return Map.of();
        var result = new TreeMap<String, Preference>();
        rules.forEach((family, rule) -> {
            var element = elements.get(rule.elementId());
            String title = element.getTitle() == null || element.getTitle().isBlank() ? element.getId() : element.getTitle();
            result.put(family, new Preference(target.id(), target.title(), rule.unit().id(), rule.unit().title(),
                    element.getId(), title, element.getType()));
        });
        return Collections.unmodifiableMap(result);
    }

    private static Map<String, ArchitectureElement> addressableElements(CanonicalArchitectureModel model, Set<String> referenced) {
        var elements = new HashMap<String, ArchitectureElement>();
        var seen = new HashSet<String>();
        for (var element : model.getElements()) {
            String id = element.getId();
            if (!referenced.contains(id)) continue;
            if (!seen.add(id)) elements.remove(id);
            else if (ArchitectureOrganization.validId(id) && element.getType() != null && !element.getType().isBlank())
                elements.put(id, element);
        }
        return elements;
    }
}
