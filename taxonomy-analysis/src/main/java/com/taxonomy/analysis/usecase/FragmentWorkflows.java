package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.ArchitectureFragmentMatch;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import tools.jackson.databind.ObjectMapper;

/** Packaged mappings between admitted catalogue roles and reusable, source-bound behaviours. */
final class FragmentWorkflows {
    enum Template { SESSION, ACCESS_DENIAL, EXCHANGE, EDIT_DOCUMENT, RECOVERY, REVIEW_AND_APPROVE }

    record Rule(Template template, String role, String contextRole, List<Pattern> clauses) {}
    private record Terms(List<String> de, List<String> en) {
        private static String alternatives(List<String> phrases) {
            if (phrases == null || phrases.isEmpty() || phrases.stream().anyMatch(String::isBlank))
                throw new IllegalArgumentException("Expected literal German and English workflow terms");
            return phrases.stream().map(Pattern::quote).collect(Collectors.joining("|", "(?:", ")"));
        }
    }

    private record Source(Template template, String role, String contextRole, Terms objects) {
        Rule compile(Terms actors) {
            if (template == null || role == null || role.isBlank()
                    || (template == Template.SESSION) != (contextRole != null) || contextRole != null && contextRole.isBlank()
                    || (template == Template.REVIEW_AND_APPROVE) != (objects != null))
                throw new IllegalArgumentException("Invalid fragment workflow rule for role " + role);
            return new Rule(template, role, contextRole, template == Template.REVIEW_AND_APPROVE
                    ? approvalClauses(actors, objects) : List.of());
        }
    }

    private record Edition(String catalogue, Terms actors, Map<String, List<Source>> bindings) {}
    private static final Map<String, List<Rule>> RULES = load();

    private FragmentWorkflows() {}

    static List<Rule> rules(ArchitectureFragmentMatch match) {
        return RULES.getOrDefault(match.id(), List.of()).stream()
                .filter(rule -> rule.template() != Template.REVIEW_AND_APPROVE || ArchitectureFragmentMatch.VERSION.equals(match.version()))
                .filter(rule -> match.candidates().stream().anyMatch(binding -> binding.role().equals(rule.role())))
                .toList();
    }

    private static Map<String, List<Rule>> load() {
        String path = "/catalogue/fragments/workflows-v1.json";
        try (var input = Objects.requireNonNull(FragmentWorkflows.class.getResourceAsStream(path), path)) {
            var edition = new ObjectMapper().readValue(input, Edition.class);
            if (!ArchitectureFragmentMatch.VERSION.equals(edition.catalogue())
                    || !ArchitectureFragmentMatch.CURRENT_IDS.containsAll(edition.bindings().keySet()))
                throw new IllegalArgumentException("Unsupported workflow catalogue");
            return edition.bindings().entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> {
                var roles = new HashSet<String>();
                var rules = entry.getValue().stream().map(item -> item.compile(edition.actors())).toList();
                if (rules.isEmpty() || rules.stream().anyMatch(rule -> !roles.add(rule.role())))
                    throw new IllegalArgumentException("Missing or repeated workflow role in " + entry.getKey());
                return rules;
            }));
        } catch (IOException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    // Only the explicit sequence on the same document authorizes a proposed transfer. Catalogue
    // values are literals, not regexes. Capture the original actors, including a repeated subject.
    private static List<Pattern> approvalClauses(Terms actors, Terms objects) {
        String germanActor = Terms.alternatives(actors.de());
        String englishActor = Terms.alternatives(actors.en());
        return List.of(
                Pattern.compile("(?iuU)(?<reviewer>" + germanActor + ") muss (?:den|einen) (?<object>" + Terms.alternatives(objects.de())
                        + ") prüfen und (?:(?<approver>" + germanActor + ") muss ihn )?(?:danach|anschließend|dann) (?:freigeben|genehmigen)[.!]?"),
                Pattern.compile("(?iuU)(?<reviewer>" + englishActor + ") (?:must|shall) review the (?<object>" + Terms.alternatives(objects.en())
                        + ") and (?:(?<approver>" + englishActor + ") (?:must|shall) )?then approve it[.!]?"));
    }
}
