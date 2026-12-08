package com.taxonomy.dto;

// Jackson 3 databind uses the shared com.fasterxml.jackson.annotation types.
import com.fasterxml.jackson.annotation.JsonInclude;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

/** Shared catalogue hypotheses with literal retained evidence and their generation identity. */
public record PreparedRelationGraph(String preparationId, String catalogueRevision, String definitionFingerprint,
        String modelFingerprint, String policyFingerprint, boolean complete, List<Hypothesis> hypotheses) {
    /** Origin used by packaged catalogue hypotheses. Local generation records use the provider configuration digest. */
    public static final String BUNDLED_EDITORIAL_SOURCE = "bundled-editorial-v1";

    public PreparedRelationGraph { hypotheses = List.copyOf(hypotheses); }

    public record Evidence(String code, String field, String quote) {
        public Evidence {
            Objects.requireNonNull(code);
            Objects.requireNonNull(field);
            Objects.requireNonNull(quote);
        }
    }

    /** Optional presentation text. Condition indexes always refer to the canonical conditions on the hypothesis. */
    public record English(String rationale, List<String> conditions) {
        public English {
            conditions = List.copyOf(conditions);
            if (rationale == null || rationale.isBlank() || conditions.stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException("English hypothesis text must be present");
            }
        }
    }

    /** Identifies an external publication and the exact passage used for this catalogue hypothesis. */
    public record Publication(String id, String title, String edition, String url, String sha256, String locator) {
        public Publication {
            validateSource(id, title, edition, url, sha256);
            if (!validLine(locator, 512)) throw new IllegalArgumentException("Invalid catalogue publication locator");
        }

        public static void validateSource(String id, String title, String edition, String url, String sha256) {
            if (id == null || !id.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,95}") || !validLine(title, 512)
                    || !validLine(edition, 128) || !validLine(url, 2048) || sha256 == null || !sha256.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("Invalid catalogue publication identity");
            }
            var uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null) {
                throw new IllegalArgumentException("Catalogue publications require an absolute HTTPS URL");
            }
        }

        private static boolean validLine(String value, int limit) {
            return value != null && !value.isBlank() && value.length() <= limit
                    && value.chars().noneMatch(Character::isISOControl);
        }
    }

    public record Hypothesis(String id, String sourceCode, String sourceUuid, String targetCode, String targetUuid,
            String relationType, List<Evidence> evidence, List<String> conditions, String rationale, String preparationId,
            String catalogueRevision, String modelFingerprint, String policyFingerprint,
            @JsonInclude(JsonInclude.Include.NON_NULL) English english,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Publication> publications) {
        public Hypothesis {
            evidence = List.copyOf(evidence);
            conditions = List.copyOf(conditions);
            publications = publications == null ? List.of() : List.copyOf(publications);
            if (!publications.isEmpty() && !BUNDLED_EDITORIAL_SOURCE.equals(modelFingerprint)) {
                throw new IllegalArgumentException("Only a published catalogue edition can cite external publications");
            }
            if (publications.size() > 1 && publications.stream().distinct().count() != publications.size()) {
                throw new IllegalArgumentException("Duplicate catalogue publication citations");
            }
            if (english != null && english.conditions().size() != conditions.size()) {
                throw new IllegalArgumentException("English conditions must match the canonical condition indexes");
            }
        }

        public Hypothesis(String id, String sourceCode, String sourceUuid, String targetCode, String targetUuid,
                String relationType, List<Evidence> evidence, List<String> conditions, String rationale, String preparationId,
                String catalogueRevision, String modelFingerprint, String policyFingerprint, English english) {
            this(id, sourceCode, sourceUuid, targetCode, targetUuid, relationType, evidence, conditions, rationale,
                    preparationId, catalogueRevision, modelFingerprint, policyFingerprint, english, List.of());
        }

        public Hypothesis(String id, String sourceCode, String sourceUuid, String targetCode, String targetUuid,
                String relationType, List<Evidence> evidence, List<String> conditions, String rationale, String preparationId,
                String catalogueRevision, String modelFingerprint, String policyFingerprint) {
            this(id, sourceCode, sourceUuid, targetCode, targetUuid, relationType, evidence, conditions, rationale,
                    preparationId, catalogueRevision, modelFingerprint, policyFingerprint, null);
        }
    }

    /** The bounded payload selected during preview is sufficient for replay without the mutable preparation store. */
    public record Focus(String preparationId, String catalogueRevision, boolean complete, List<Hypothesis> hypotheses) {
        public Focus {
            hypotheses = List.copyOf(hypotheses);
            if (hypotheses.size() > 256) throw new IllegalArgumentException("Too many frozen catalogue hypotheses");
            var firstByBundledOrigin = new HashMap<Boolean, Hypothesis>();
            for (var hypothesis : hypotheses) {
                boolean bundled = BUNDLED_EDITORIAL_SOURCE.equals(hypothesis.modelFingerprint());
                var first = firstByBundledOrigin.putIfAbsent(bundled, hypothesis);
                if (!Objects.equals(catalogueRevision, hypothesis.catalogueRevision())
                        || first != null && (!Objects.equals(hypothesis.modelFingerprint(), first.modelFingerprint())
                                || !Objects.equals(hypothesis.policyFingerprint(), first.policyFingerprint()))) {
                    throw new IllegalArgumentException("Frozen hypotheses have incompatible source, model or policy");
                }
            }
        }
    }
}
