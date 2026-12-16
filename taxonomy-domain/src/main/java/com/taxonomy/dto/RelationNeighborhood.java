package com.taxonomy.dto;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Shared bounds for one-hop reads from an indexed model or a verified Git projection. */
public record RelationNeighborhood<T>(List<T> relations, boolean truncated) {
    private static final int MAX_SEEDS = 5;
    private static final int MAX_RESULTS = 256;
    /** One extra record distinguishes an exact page from a truncated result. */
    public static final int READ_LIMIT = MAX_RESULTS + 1;

    public RelationNeighborhood {
        truncated |= relations.size() > MAX_RESULTS;
        relations = List.copyOf(relations.subList(0, Math.min(MAX_RESULTS, relations.size())));
    }

    public static Set<String> seeds(List<String> codes) {
        if (codes == null || codes.isEmpty() || codes.size() > MAX_SEEDS) {
            throw new IllegalArgumentException("Expected one to " + MAX_SEEDS + " node codes");
        }
        var result = new LinkedHashSet<String>();
        for (String code : codes) {
            if (code == null || code.isBlank()) throw new IllegalArgumentException("code must not be blank");
            result.add(code.strip());
        }
        return Collections.unmodifiableSet(result);
    }
}
