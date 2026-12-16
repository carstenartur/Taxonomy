package com.taxonomy.workspace.preset;

import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisMode;
import com.taxonomy.dto.AnalysisScope;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Organisation defaults for the standard catalogue. All graph IDs are stable across versions. */
record ArchitecturePreset(String id, String version, String objective, Map<String, String> lexicon,
                          Map<String, String> promptRules, Map<String, String> reviewRules,
                          Map<String, Block> blocks, Analysis analysis) {
    ArchitecturePreset {
        identifier(id);
        identifier(version);
        requireText(objective);
        lexicon = terms(lexicon);
        promptRules = terms(promptRules);
        reviewRules = terms(reviewRules);
        blocks = entries(blocks);
        Objects.requireNonNull(analysis);
        int elements = blocks.values().stream().mapToInt(b -> b.elements.size()).sum();
        int relations = blocks.values().stream().mapToInt(b -> b.relations.size()).sum();
        if (blocks.isEmpty() || blocks.size() > 16 || elements > 128 || relations > 256)
            throw new IllegalArgumentException("Expected 1–16 building blocks, up to 128 elements and 256 relations");
    }

    record Block(String title, String description, Map<String, Element> elements, Map<String, Relation> relations) {
        Block {
            requireText(title);
            requireText(description);
            elements = entries(elements);
            relations = entries(relations);
        }
    }

    record Element(String type, String title, String description) {
        Element {
            identifier(type);
            requireText(title);
            requireText(description);
        }
    }

    record Relation(String source, String type, String target, String rationale) {
        Relation {
            identifier(source);
            identifier(type);
            identifier(target);
            requireText(rationale);
        }
    }

    record Analysis(String provider, String modelId, String modelRevision, String language,
                    Set<String> taxonomyRoots, boolean architectureFragments) {
        Analysis {
            identifier(provider);
            if (modelId == null || !modelId.matches("[A-Za-z0-9][A-Za-z0-9._/-]{0,127}"))
                throw new IllegalArgumentException("Expected a model ID for review");
            identifier(modelRevision);
            AnalysisLanguage.fromValue(Objects.requireNonNull(language));
            taxonomyRoots = Collections.unmodifiableSet(new TreeSet<>(taxonomyRoots));
            if (taxonomyRoots.isEmpty()) throw new IllegalArgumentException("Select at least one taxonomy root");
            new AnalysisScope(taxonomyRoots, AnalysisMode.FULL).validateRoots(CatalogueDefinition.standard().rootCodes());
        }

        /** Keep the requirement separate from model instructions, glossary terms and review guidance. */
        Map<String, Object> request(String businessText) {
            // Explicit candidateReview needs a live catalogue preview revision. The server admits
            // architecture fragments against its actual model and catalogue when available.
            return Map.of("businessText", businessText, "provider", provider, "analysisLanguage", language,
                    "includeArchitectureView", true,
                    "analysisScope", new AnalysisScope(taxonomyRoots, AnalysisMode.FULL, architectureFragments));
        }
    }

    static void identifier(String value) {
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,63}"))
            throw new IllegalArgumentException("Invalid preset identifier");
    }

    private static <T> Map<String, T> entries(Map<String, T> entries) {
        entries.keySet().forEach(ArchitecturePreset::identifier);
        return Collections.unmodifiableMap(new TreeMap<>(Map.copyOf(entries)));
    }

    private static Map<String, String> terms(Map<String, String> entries) {
        entries.values().forEach(ArchitecturePreset::requireText);
        return entries(entries);
    }

    private static void requireText(String value) {
        if (value == null || value.isBlank() || value.length() > 2048)
            throw new IllegalArgumentException("Preset text must have 1–2048 characters");
    }
}
