package com.taxonomy.catalog.snapshot;

import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.ArchitectureFragmentMatch.Binding;
import com.taxonomy.dto.ArchitectureFragmentMatch.LocalizedText;
import com.taxonomy.dto.ArchitectureFragmentMatch.Reference;
import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.databind.ObjectMapper;

/** Reviewed, packaged C3 candidate patterns. A published edition is part of the saved evidence contract. */
record ArchitectureFragmentCatalogue(Set<String> workbooks, List<Definition> definitions, Set<String> bindingCodes) {
    record Definition(String id, Slot anchor, int sentenceWindow, List<Slot> slots, List<Slot> services, List<Binding> bindings,
                      List<Reference> references, List<LocalizedText> checks, List<LocalizedText> questions,
                      Map<String, LocalizedText> serviceQuestions, Set<String> systemScopeOnly, List<Citation> citations) {}

    /** A citation may improve the source span for a present role, never add a role or change its finding. */
    record Citation(String role, Pattern subject, Pattern action, Pattern exclusion) {}
    record CitationRules(String subject, String exclusion, Map<String, String> actions) {
        private static Pattern words(String expression) {
            if (expression == null || expression.isBlank()) throw new IllegalArgumentException("Empty action expression");
            return Pattern.compile("(?iuU)\\b(?:" + expression + ")\\b");
        }
        List<Citation> compile(List<Slot> slots) {
            var subjects = words(subject);
            var exclusions = words(exclusion);
            var roles = slots.stream().filter(s -> s.reviewRole() == null).map(Slot::id).toList();
            if (actions == null || actions.isEmpty() || !roles.containsAll(actions.keySet()))
                throw new IllegalArgumentException("Unknown or empty action roles");
            return roles.stream().filter(actions::containsKey)
                    .map(role -> new Citation(role, subjects, words(actions.get(role)), exclusions)).toList();
        }
    }
    private record CitationEdition(String version, Map<String, CitationRules> fragments) {}
    record Slot(String id, boolean required, boolean polarity, Pattern expression, boolean hasNegativeReferences, String reviewRole, boolean entity) {}
    private record RawSlot(String id, boolean required, boolean polarity, String expression, String negativeReference, String reviewRole, Boolean entity) {
        Slot compile() {
            if (id == null || id.isBlank() || expression == null || expression.isBlank() || (required && !polarity))
                throw new IllegalArgumentException("Invalid fragment slot " + id);
            boolean withReference = negativeReference != null && !negativeReference.isBlank();
            String wording = withReference ? expression + "|(?<negativeReference>" + negativeReference + ")" : expression;
            return new Slot(id, required, polarity, Pattern.compile("(?iuU)\\b(?:" + wording + ")\\b"), withReference, reviewRole, Boolean.TRUE.equals(entity));
        }
    }
    private record Service(String role, String code, String uuid, String expression, LocalizedText question) {
        Service {
            if ((code == null) != (uuid == null) || code == null && question == null)
                throw new IllegalArgumentException("Expected a complete service binding or a question for " + role);
        }
        CompiledService compile() {
            var slot = new RawSlot(role, false, true, expression, null, null, null).compile();
            return new CompiledService(slot, code == null ? null : new Binding(code, uuid, role), question);
        }
    }
    private record CompiledService(Slot slot, Binding binding, LocalizedText question) {}
    private record RawDefinition(String id, String anchor, int sentenceWindow, List<RawSlot> slots, List<Binding> bindings,
                                 List<Reference> references, List<LocalizedText> checks, List<LocalizedText> questions) {
        Definition compile(List<CompiledService> services, Set<String> shared, CitationRules rules) {
            var compiled = slots.stream().map(RawSlot::compile).toList();
            var anchorSlot = compiled.stream().filter(slot -> slot.required() && slot.id().equals(anchor)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Unknown required anchor of " + id));
            var names = compiled.stream().map(Slot::id).toList();
            if (compiled.stream().anyMatch(s -> s.reviewRole() != null && !names.contains(s.reviewRole()))
                    || sentenceWindow < 1 || sentenceWindow > 8 || new HashSet<>(names).size() != names.size()
                    || bindings.isEmpty() || bindings.stream().anyMatch(binding -> !names.contains(binding.role())))
                throw new IllegalArgumentException("Invalid roles, bindings or sentence window for " + id);
            var citations = references == null ? List.<Reference>of() : List.copyOf(references);
            var tests = checks == null ? List.<LocalizedText>of() : List.copyOf(checks);
            var decisions = questions == null ? List.<LocalizedText>of() : List.copyOf(questions);
            if (ArchitectureFragmentMatch.SOURCE_IDS.contains(id) == citations.isEmpty()
                    || citations.stream().anyMatch(ref -> !names.contains(ref.role())) || citations.isEmpty() != tests.isEmpty()
                    || citations.isEmpty() != decisions.isEmpty())
                throw new IllegalArgumentException("Invalid source guidance for " + id);
            var serviceSlots = services.stream().map(CompiledService::slot).toList();
            var distinct = new HashSet<>(names);
            if (serviceSlots.stream().anyMatch(slot -> !distinct.add(slot.id())))
                throw new IllegalArgumentException("Duplicate service role for " + id);
            if (!ArchitectureFragmentMatch.serviceRoles(ArchitectureFragmentMatch.VERSION, id)
                    .equals(serviceSlots.stream().map(Slot::id).collect(java.util.stream.Collectors.toSet())))
                throw new IllegalArgumentException("Unexpected service scope for " + id);
            var serviceQuestions = new LinkedHashMap<String, LocalizedText>();
            for (var service : services) {
                if (service.question() != null) serviceQuestions.put(service.slot().id(), service.question());
            }
            var allBindings = Stream.concat(bindings.stream(),
                    services.stream().map(CompiledService::binding).filter(Objects::nonNull)).toList();
            return new Definition(id, anchorSlot, sentenceWindow, compiled, serviceSlots, allBindings, citations,
                    tests, decisions, Map.copyOf(serviceQuestions), Set.copyOf(shared),
                    rules == null ? List.of() : rules.compile(compiled));
        }
    }
    private record SharedServices(String from, List<String> roles) {}
    private record Edition(String version, Set<String> workbookSha256, List<RawDefinition> definitions,
                           Map<String, List<Service>> services, Map<String, SharedServices> sharedServices) {}

    static ArchitectureFragmentCatalogue load() {
        var mapper = new ObjectMapper();
        var all = new LinkedHashMap<String, RawDefinition>();
        var services = new LinkedHashMap<String, List<CompiledService>>();
        var shared = new LinkedHashMap<String, SharedServices>();
        Set<String> workbooks = Set.of();
        // Keep published definitions intact. Later editions may replace an inherited definition by ID.
        for (String version : List.of("c3-fragments-v3", "c3-fragments-v4", "c3-fragments-v5",
                ArchitectureFragmentMatch.SERVICE_EDITION, ArchitectureFragmentMatch.VERSION)) {
            String path = "/catalogue/fragments/" + version + ".json";
            try (var input = Objects.requireNonNull(ArchitectureFragmentCatalogue.class.getResourceAsStream(path), path)) {
                var edition = mapper.readValue(input, Edition.class);
                if (!version.equals(edition.version()) || edition.workbookSha256().isEmpty()
                        || edition.workbookSha256().stream().anyMatch(hash -> !hash.matches("[0-9a-f]{64}"))
                        || !workbooks.isEmpty() && !workbooks.equals(edition.workbookSha256()))
                    throw new IllegalArgumentException("Unexpected fragment or workbook edition in " + path);
                workbooks = Set.copyOf(edition.workbookSha256());
                var updated = new HashSet<String>();
                for (var def : edition.definitions()) {
                    if (!updated.add(def.id())) throw new IllegalArgumentException("Repeated fragment " + def.id());
                    all.put(def.id(), def);
                }
                if (edition.services() != null) edition.services().forEach((id, additions) ->
                        services.merge(id, additions.stream().map(Service::compile).toList(), (old, next) -> Stream.concat(old.stream(), next.stream()).toList()));
                if (edition.sharedServices() != null) shared.putAll(edition.sharedServices());
            } catch (IOException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
        final CitationEdition rules;
        String path = "/catalogue/fragments/action-citations-v1.json";
        try (var input = Objects.requireNonNull(ArchitectureFragmentCatalogue.class.getResourceAsStream(path), path)) {
            rules = mapper.readValue(input, CitationEdition.class);
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
        if (!ArchitectureFragmentMatch.VERSION.equals(rules.version())
                || !all.keySet().equals(ArchitectureFragmentMatch.CURRENT_IDS)
                || !all.keySet().containsAll(rules.fragments().keySet())
                || !all.keySet().containsAll(services.keySet()) || !all.keySet().containsAll(shared.keySet()))
            throw new IllegalArgumentException("Unexpected architecture fragment inventory");
        var definitions = all.values().stream().map(def -> {
            var local = services.getOrDefault(def.id(), List.of());
            var reuse = shared.get(def.id());
            var citations = rules.fragments().get(def.id());
            if (reuse == null) return def.compile(local, Set.of(), citations);
            // Share only explicitly declared services, never another fragment's inherited scope.
            if (def.id().equals(reuse.from()) || !services.containsKey(reuse.from()) || reuse.roles().isEmpty()
                    || new HashSet<>(reuse.roles()).size() != reuse.roles().size())
                throw new IllegalArgumentException("Invalid shared services for " + def.id());
            var inherited = services.get(reuse.from()).stream()
                    .filter(s -> reuse.roles().contains(s.slot().id())).toList();
            if (inherited.size() != reuse.roles().size()) throw new IllegalArgumentException("Unknown shared role for " + def.id());
            return def.compile(Stream.concat(local.stream(), inherited.stream()).toList(), Set.copyOf(reuse.roles()), citations);
        }).toList();
        var codes = new HashSet<String>();
        for (var definition : definitions) definition.bindings().forEach(binding -> codes.add(binding.code()));
        return new ArchitectureFragmentCatalogue(workbooks, definitions, Set.copyOf(codes));
    }
}
