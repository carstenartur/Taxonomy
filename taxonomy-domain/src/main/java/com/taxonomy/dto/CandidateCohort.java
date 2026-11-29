package com.taxonomy.dto;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Exact ordered catalogue IDs admitted to independent candidate review. */
public record CandidateCohort(String catalogueRevision, String method, List<String> codes,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) Set<String> retainedSourceCodes) {
    public static final int MAX_CANDIDATES = 512;

    public CandidateCohort(String catalogueRevision, String method, List<String> codes) {
        this(catalogueRevision, method, codes, Set.of());
    }

    public CandidateCohort {
        if (catalogueRevision == null || catalogueRevision.isBlank()
                || (!"CATALOGUE_HYBRID".equals(method) && !"CATALOGUE_LEXICAL".equals(method))) {
            throw new IllegalArgumentException("Candidate retrieval provenance is required");
        }
        codes = List.copyOf(codes);
        retainedSourceCodes = retainedSourceCodes == null ? Set.of()
                : java.util.Collections.unmodifiableSet(new java.util.TreeSet<>(retainedSourceCodes));
        if (!codes.containsAll(retainedSourceCodes))
            throw new IllegalArgumentException("Retained source decisions are outside the admitted cohort");
        if (codes.size() > MAX_CANDIDATES || new HashSet<>(codes).size() != codes.size()
                || codes.stream().anyMatch(code -> code.isBlank() || code.length() > 256)) {
            throw new IllegalArgumentException("Invalid candidate cohort");
        }
    }
}
