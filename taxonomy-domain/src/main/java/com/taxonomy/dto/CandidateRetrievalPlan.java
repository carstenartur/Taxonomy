package com.taxonomy.dto;

import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Frozen local search provenance. A retrieved candidate is not a supported requirement claim. */
public record CandidateRetrievalPlan(String policy, String originalSha256, int totalPassages,
        List<String> wholeSourceCodes, List<Query> queries) {
    public static final String POLICY = "source-passage-candidates-v1";
    public static final int MAX_QUERIES = 16;

    public record Query(SourceSpan span, String method, List<String> codes) {
        public Query {
            if (span == null || span.exactText().isBlank()
                    || !("CATALOGUE_LEXICAL".equals(method) || "CATALOGUE_HYBRID".equals(method)))
                throw new IllegalArgumentException("Invalid source retrieval query");
            codes = checkedCodes(codes);
        }
    }

    public CandidateRetrievalPlan {
        if (!POLICY.equals(policy) || originalSha256 == null || !originalSha256.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Invalid source retrieval identity");
        wholeSourceCodes = checkedCodes(wholeSourceCodes);
        queries = List.copyOf(queries);
        if (totalPassages < queries.size() || queries.size() > MAX_QUERIES)
            throw new IllegalArgumentException("Invalid source retrieval coverage");
        int end = 0;
        for (Query query : queries) {
            if (query.span().start() < end) throw new IllegalArgumentException("Overlapping source retrieval queries");
            end = query.span().end();
        }
    }

    public void requireCohort(List<String> codes) {
        var admitted = Set.copyOf(codes);
        if (!admitted.containsAll(wholeSourceCodes) || queries.stream().anyMatch(query -> !admitted.containsAll(query.codes())))
            throw new IllegalArgumentException("Source retrieval provenance is outside the admitted cohort");
    }

    /** Full input identity remains authoritative even if just one passage changed. */
    public void requireSource(String original) {
        if (original == null || !originalSha256.equals(StableIdentityHash.sha256(original)))
            throw new IllegalArgumentException("Candidate retrieval belongs to another original requirement");
        var passages = SourceSpan.passages(original).stream().filter(span -> !span.exactText().isBlank()).toList();
        if (passages.size() != totalPassages || queries.size() != Math.min(MAX_QUERIES, totalPassages))
            throw new IllegalArgumentException("Candidate retrieval source coverage differs");
        for (int i = 0; i < queries.size(); i++) {
            int position = queries.size() <= 1 ? 0 : (int) ((long) i * (passages.size() - 1) / (queries.size() - 1));
            if (!queries.get(i).span().equals(passages.get(position)))
                throw new IllegalArgumentException("Candidate retrieval source position differs");
        }
    }

    private static List<String> checkedCodes(List<String> codes) {
        var result = List.copyOf(codes);
        if (result.size() > CandidateCohort.MAX_CANDIDATES || new HashSet<>(result).size() != result.size()
                || result.stream().anyMatch(code -> code.isBlank() || code.length() > 256))
            throw new IllegalArgumentException("Invalid source retrieval candidates");
        return result;
    }
}
