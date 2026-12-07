package com.taxonomy.catalog.snapshot;

import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.ArchitectureFragmentMatch.Binding;
import com.taxonomy.dto.ArchitectureFragmentMatch.LocalizedText;
import com.taxonomy.dto.ArchitectureFragmentMatch.Reference;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.ObjectMapper;

/** Reviewed, packaged C3 candidate patterns. A published edition is part of the saved evidence contract. */
record ArchitectureFragmentCatalogue(Set<String> workbooks, List<Definition> definitions, Set<String> bindingCodes) {
    record Definition(String id, Slot anchor, int sentenceWindow, List<Slot> slots, List<Binding> bindings,
                      List<Reference> references, List<LocalizedText> checks, List<LocalizedText> questions) {}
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
    private record RawDefinition(String id, String anchor, int sentenceWindow, List<RawSlot> slots, List<Binding> bindings,
                                 List<Reference> references, List<LocalizedText> checks, List<LocalizedText> questions) {
        Definition compile() {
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
            return new Definition(id, anchorSlot, sentenceWindow, compiled, List.copyOf(bindings), citations, tests, decisions);
        }
    }
    private record Edition(String version, Set<String> workbookSha256, List<RawDefinition> definitions) {}

    static ArchitectureFragmentCatalogue load() {
        String path = "/catalogue/fragments/" + ArchitectureFragmentMatch.VERSION + ".json";
        try (var input = Objects.requireNonNull(ArchitectureFragmentCatalogue.class.getResourceAsStream(path), path)) {
            var edition = new ObjectMapper().readValue(input, Edition.class);
            var all = new java.util.LinkedHashMap<String, RawDefinition>();
            // This edition adds and replaces patterns while preserving the published v3 resource.
            try (var previous = ArchitectureFragmentCatalogue.class.getResourceAsStream("/catalogue/fragments/c3-fragments-v3.json")) {
                var base = new ObjectMapper().readValue(Objects.requireNonNull(previous), Edition.class);
                if (!base.workbookSha256().equals(edition.workbookSha256()))
                    throw new IllegalArgumentException("Inherited patterns require matching workbook editions");
                base.definitions().forEach(def -> all.put(def.id(), def));
            }
            var updated = new HashSet<String>();
            for (var def : edition.definitions()) {
                if (!updated.add(def.id())) throw new IllegalArgumentException("Repeated fragment " + def.id());
                all.put(def.id(), def);
            }
            var definitions = all.values().stream().map(RawDefinition::compile).toList();
            var ids = definitions.stream().map(Definition::id).toList();
            if (!ArchitectureFragmentMatch.VERSION.equals(edition.version()) || edition.workbookSha256().isEmpty()
                    || edition.workbookSha256().stream().anyMatch(hash -> !hash.matches("[0-9a-f]{64}"))
                    || ids.size() != ArchitectureFragmentMatch.CURRENT_IDS.size()
                    || !new HashSet<>(ids).equals(ArchitectureFragmentMatch.CURRENT_IDS))
                throw new IllegalArgumentException("Unexpected architecture fragment edition or inventory in " + path);
            var codes = new HashSet<String>();
            for (var definition : definitions) definition.bindings().forEach(binding -> codes.add(binding.code()));
            return new ArchitectureFragmentCatalogue(Set.copyOf(edition.workbookSha256()), definitions, Set.copyOf(codes));
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }
}
