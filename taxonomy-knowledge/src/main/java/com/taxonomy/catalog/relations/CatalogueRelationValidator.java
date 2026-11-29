package com.taxonomy.catalog.relations;

import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot.Node;
import com.taxonomy.catalog.relations.CatalogueRelationCandidates.Pair;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore.Decision;
import java.util.*;

/** Validates provider decisions against the directed plan and the original bilingual scalar fields. */
public final class CatalogueRelationValidator {
    private CatalogueRelationValidator() { }

    public static void validate(Pair pair, Map<String,Node> nodes, Decision decision) {
        if (!pair.sourceCode().equals(decision.sourceCode()) || !pair.targetCode().equals(decision.targetCode()))
            throw new IllegalArgumentException("Decision does not match the claimed pair");
        boolean supported = "SUPPORTED".equals(decision.outcome());
        if (decision.outcome() == null || !Set.of("SUPPORTED", "UNSUPPORTED", "SOURCE_CONFLICT", "INSUFFICIENT_EVIDENCE").contains(decision.outcome()))
            throw new IllegalArgumentException("Invalid pair outcome");
        if (supported != (decision.relationType() != null) || supported && !pair.allowedTypes().contains(decision.relationType()))
            throw new IllegalArgumentException("Relation direction is outside the retained catalogue definition");
        if (decision.rationale() == null || decision.rationale().isBlank() || decision.rationale().length() > 4000
                || decision.conditions().size() > 16 || decision.conditions().stream().anyMatch(s -> s.isBlank() || s.length() > 1024)
                || decision.evidence().size() > 16) throw new IllegalArgumentException("Invalid catalogue decision detail");
        var endpoints = Set.of(pair.sourceCode(), pair.targetCode());
        var cited = new HashSet<String>();
        for (var evidence : decision.evidence()) {
            if (!endpoints.contains(evidence.code())) throw new IllegalArgumentException("Evidence must cite the claimed endpoints");
            var node = nodes.get(evidence.code());
            if (node == null) throw new IllegalArgumentException("Missing retained endpoint");
            String field = switch (evidence.field()) {
                case "nameEn" -> node.nameEn();
                case "nameDe" -> node.nameDe();
                case "descriptionEn" -> node.descriptionEn();
                case "descriptionDe" -> node.descriptionDe();
                default -> throw new IllegalArgumentException("Unknown retained evidence field");
            };
            if (evidence.quote().isBlank() || evidence.quote().length() > 2000 || field == null || !field.contains(evidence.quote()))
                throw new IllegalArgumentException("Evidence quote must be an exact excerpt of its named field");
            cited.add(node.code());
        }
        if ((supported || "UNSUPPORTED".equals(decision.outcome())) && !cited.equals(endpoints))
            throw new IllegalArgumentException("A supported or unsupported relationship must cite both endpoints");
        if ("SOURCE_CONFLICT".equals(decision.outcome()) && new HashSet<>(decision.evidence()).size() < 2)
            throw new IllegalArgumentException("A source conflict must cite two distinct retained excerpts");
    }
}
