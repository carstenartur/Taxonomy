package com.taxonomy.dto;

import java.util.List;
import java.util.Objects;

/** Shared catalogue hypotheses with literal retained evidence and their generation identity. */
public record PreparedRelationGraph(String preparationId, String catalogueRevision, String definitionFingerprint,
        String modelFingerprint, String policyFingerprint, boolean complete, List<Hypothesis> hypotheses) {
    public PreparedRelationGraph { hypotheses = List.copyOf(hypotheses); }

    public record Evidence(String code, String field, String quote) {
        public Evidence {
            Objects.requireNonNull(code);
            Objects.requireNonNull(field);
            Objects.requireNonNull(quote);
        }
    }

    public record Hypothesis(String id, String sourceCode, String sourceUuid, String targetCode, String targetUuid,
            String relationType, List<Evidence> evidence, List<String> conditions, String rationale, String preparationId,
            String catalogueRevision, String modelFingerprint, String policyFingerprint) {
        public Hypothesis {
            evidence = List.copyOf(evidence);
            conditions = List.copyOf(conditions);
        }
    }

    /** The bounded payload selected during preview is sufficient for replay without the mutable preparation store. */
    public record Focus(String preparationId, String catalogueRevision, boolean complete, List<Hypothesis> hypotheses) {
        public Focus {
            hypotheses = List.copyOf(hypotheses);
            if (hypotheses.size() > 256) throw new IllegalArgumentException("Too many frozen catalogue hypotheses");
            var first = hypotheses.isEmpty() ? null : hypotheses.getFirst();
            if (hypotheses.stream().anyMatch(h -> !Objects.equals(catalogueRevision, h.catalogueRevision())
                    || !Objects.equals(h.modelFingerprint(), first.modelFingerprint())
                    || !Objects.equals(h.policyFingerprint(), first.policyFingerprint())))
                throw new IllegalArgumentException("Frozen hypotheses have incompatible source, model or policy");
        }
    }
}
