package com.taxonomy.dto;

import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Frozen local search provenance. A retrieved candidate is not a supported requirement claim. */
public record CandidateRetrievalPlan(String policy, String originalSha256, int totalPassages,
        List<String> wholeSourceCodes, List<Query> queries,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, String> scopeNotes,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ArchitectureFragmentMatch> architectureFragments,
        @JsonInclude(JsonInclude.Include.NON_NULL) String publicAdministrationRevision,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<AdministrativeSourceMatch> administrativeSources,
        @JsonInclude(JsonInclude.Include.NON_NULL) String preparedRoutePolicy,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<OrganizationBlockMatch> organizationBlocks) {
    public CandidateRetrievalPlan(String policy, String originalSha256, int totalPassages, List<String> wholeSourceCodes,
            List<Query> queries, Map<String,String> scopeNotes, List<ArchitectureFragmentMatch> architectureFragments,
            String publicAdministrationRevision, List<AdministrativeSourceMatch> administrativeSources, String preparedRoutePolicy) {
        this(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes, architectureFragments,
                publicAdministrationRevision, administrativeSources, preparedRoutePolicy, List.of());
    }

    public CandidateRetrievalPlan withOrganizationBlocks(List<OrganizationBlockMatch> matches) {
        return new CandidateRetrievalPlan(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes,
                architectureFragments, publicAdministrationRevision, administrativeSources, preparedRoutePolicy, matches);
    }

    public CandidateRetrievalPlan(String policy, String originalSha256, int totalPassages, List<String> wholeSourceCodes,
            List<Query> queries, Map<String,String> scopeNotes, List<ArchitectureFragmentMatch> architectureFragments,
            String publicAdministrationRevision, List<AdministrativeSourceMatch> administrativeSources) {
        this(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes, architectureFragments,
                publicAdministrationRevision, administrativeSources, null);
    }
    public CandidateRetrievalPlan(String policy, String originalSha256, int totalPassages, List<String> wholeSourceCodes,
            List<Query> queries, Map<String,String> scopeNotes, List<ArchitectureFragmentMatch> architectureFragments) {
        this(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes, architectureFragments, null, List.of());
    }
    public CandidateRetrievalPlan withAdministrativeSources(String revision,List<AdministrativeSourceMatch> matches) {
        return new CandidateRetrievalPlan(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes,
                architectureFragments, revision, matches, preparedRoutePolicy, organizationBlocks);
    }
    /** New live admissions may use the complete endpoint description with the captured ancestor identities
     * when sending all ancestor prose would otherwise prevent a single candidate from being examined. */
    public CandidateRetrievalPlan withBoundedTargetPackets() {
        return new CandidateRetrievalPlan(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes,
                architectureFragments, publicAdministrationRevision, administrativeSources, BOUNDED_TARGET_PACKETS, organizationBlocks);
    }
    /** Scheduling hints only. These admissions retain independent source and target decisions. */
    public CandidateRetrievalPlan withGroundedPairPriority() {
        return new CandidateRetrievalPlan(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes,
                architectureFragments, publicAdministrationRevision, administrativeSources, GROUNDED_PAIRS, organizationBlocks);
    }
    public CandidateRetrievalPlan withCoveragePriority() {
        return new CandidateRetrievalPlan(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes,
                architectureFragments, publicAdministrationRevision, administrativeSources, COVERAGE_PAIRS, organizationBlocks);
    }
    /** Also allow independently reviewed alternatives sharing a passage with a corroborated endpoint. */
    public CandidateRetrievalPlan withSharedPassagePriority() {
        return new CandidateRetrievalPlan(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes,
                architectureFragments, publicAdministrationRevision, administrativeSources, SHARED_PASSAGE_PAIRS, organizationBlocks);
    }
    /** New admissions may also constrain a single source review to its own offered excerpts. */
    public CandidateRetrievalPlan withSourceQuoteChoices() {
        return new CandidateRetrievalPlan(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes,
                architectureFragments, publicAdministrationRevision, administrativeSources, SOURCE_QUOTE_CHOICES, organizationBlocks);
    }
    /** Freeze corroboration against the same catalogue revision used for admission, never a worker's current index. */
    public CandidateRetrievalPlan withReviewedSourceQuotes(
            java.util.function.BiFunction<String, List<String>, List<String>> review) {
        var reviewed = queries.stream().map(q -> new Query(q.span(), q.method(), q.codes(),
                review.apply(q.span().exactText(), q.codes()))).toList();
        return new CandidateRetrievalPlan(policy, originalSha256, totalPassages, wholeSourceCodes, reviewed, scopeNotes,
                architectureFragments, publicAdministrationRevision, administrativeSources, REVIEWED_SOURCE_QUOTES, organizationBlocks);
    }
    public CandidateRetrievalPlan withCompletePreparedRoutes() {
        return new CandidateRetrievalPlan(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes,
                architectureFragments, publicAdministrationRevision, administrativeSources, COMPLETE_PREPARED_ROUTES, organizationBlocks);
    }
    public CandidateRetrievalPlan(String policy, String originalSha256, int totalPassages,
            List<String> wholeSourceCodes, List<Query> queries, Map<String,String> scopeNotes) {
        this(policy, originalSha256, totalPassages, wholeSourceCodes, queries, scopeNotes, List.of());
    }
    public CandidateRetrievalPlan(String policy, String originalSha256, int totalPassages,
            List<String> wholeSourceCodes, List<Query> queries) {
        this(policy, originalSha256, totalPassages, wholeSourceCodes, queries, Map.of());
    }
    public static final String POLICY = "source-passage-candidates-v1";
    public static final String DUTY_POLICY = "source-duty-candidates-v2";
    public static final String SHARED_CONTEXT_POLICY = "source-duty-candidates-v3";
    public static final String RANKED_TARGET_POLICY = "source-duty-candidates-v4";
    public static final String COMPACT_TARGET_POLICY = "source-duty-candidates-v5";
    public static final String ADJACENT_TARGET_POLICY = "source-duty-candidates-v6";
    public static final String WORKFLOW_REVIEW_POLICY = "source-duty-candidates-v7";
    public static final String OPERATIONAL_REVIEW_POLICY = "source-duty-candidates-v8";
    public static final String DECISION_POLARITY_POLICY = "source-duty-candidates-v9";
    public static final String COMPLETE_PREPARED_ROUTES = "complete-prepared-routes-v1";
    public static final String BOUNDED_TARGET_PACKETS = "complete-prepared-routes-bounded-targets-v2";
    public static final String SOURCE_QUOTE_CHOICES = "complete-prepared-routes-source-quotes-v3";
    public static final String REVIEWED_SOURCE_QUOTES = "complete-prepared-routes-reviewed-source-quotes-v4";
    public static final String GROUNDED_PAIRS = "complete-prepared-routes-grounded-pairs-v5";
    public static final String SHARED_PASSAGE_PAIRS = "complete-prepared-routes-shared-passage-v6";
    public static final String COVERAGE_PAIRS = "complete-prepared-routes-coverage-v7";
    public boolean prioritizesCoverage() { return COVERAGE_PAIRS.equals(preparedRoutePolicy); }
    public boolean prioritizesSharedPassages() { return SHARED_PASSAGE_PAIRS.equals(preparedRoutePolicy); }
    public boolean prioritizesGroundedPairs() { return GROUNDED_PAIRS.equals(preparedRoutePolicy) || prioritizesSharedPassages() || prioritizesCoverage(); }
    public boolean reviewsSourceQuotes() { return REVIEWED_SOURCE_QUOTES.equals(preparedRoutePolicy); }
    public boolean usesSourceQuoteChoices() { return SOURCE_QUOTE_CHOICES.equals(preparedRoutePolicy) || reviewsSourceQuotes(); }
    public boolean boundedTargetPackets() { return BOUNDED_TARGET_PACKETS.equals(preparedRoutePolicy) || usesSourceQuoteChoices() || prioritizesGroundedPairs(); }
    public boolean completesPreparedRoutes() { return COMPLETE_PREPARED_ROUTES.equals(preparedRoutePolicy) || boundedTargetPackets(); }
    public boolean reviewsDecisionPolarity() { return DECISION_POLARITY_POLICY.equals(policy); }
    public boolean reviewsOperationalDesign() { return OPERATIONAL_REVIEW_POLICY.equals(policy) || reviewsDecisionPolarity(); }
    public boolean prioritizesWorkflowReview() { return WORKFLOW_REVIEW_POLICY.equals(policy) || reviewsOperationalDesign(); }
    public boolean ranksAdjacentPassages() { return ADJACENT_TARGET_POLICY.equals(policy) || prioritizesWorkflowReview(); }
    public boolean compactsOversizeTargets() { return COMPACT_TARGET_POLICY.equals(policy) || ranksAdjacentPassages(); }
    public boolean ranksTargets() { return RANKED_TARGET_POLICY.equals(policy) || compactsOversizeTargets(); }
    public boolean usesSharedContext() { return ranksTargets() || SHARED_CONTEXT_POLICY.equals(policy); }
    public boolean reviewsDuties() { return reviewsDuties(policy); }
    private static boolean reviewsDuties(String policy) {
        return DUTY_POLICY.equals(policy) || SHARED_CONTEXT_POLICY.equals(policy) || RANKED_TARGET_POLICY.equals(policy) || COMPACT_TARGET_POLICY.equals(policy) || ADJACENT_TARGET_POLICY.equals(policy) || WORKFLOW_REVIEW_POLICY.equals(policy) || OPERATIONAL_REVIEW_POLICY.equals(policy) || DECISION_POLARITY_POLICY.equals(policy);
    }
    public static final int MAX_QUERIES = 16;

    public record Query(SourceSpan span, String method, List<String> codes,
                        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> corroboratedCodes) {
        public Query(SourceSpan span, String method, List<String> codes) {
            this(span, method, codes, List.of());
        }
        public Query {
            if (span == null || span.exactText().isBlank()
                    || !("CATALOGUE_LEXICAL".equals(method) || "CATALOGUE_HYBRID".equals(method)))
                throw new IllegalArgumentException("Invalid source retrieval query");
            codes = checkedCodes(codes);
            corroboratedCodes = corroboratedCodes == null ? List.of() : checkedCodes(corroboratedCodes);
            if (!codes.containsAll(corroboratedCodes))
                throw new IllegalArgumentException("Source corroboration outside the retrieved candidates");
        }
    }

    public CandidateRetrievalPlan {
        if (preparedRoutePolicy != null && (!Set.of(COMPLETE_PREPARED_ROUTES, BOUNDED_TARGET_PACKETS, SOURCE_QUOTE_CHOICES, REVIEWED_SOURCE_QUOTES, GROUNDED_PAIRS, SHARED_PASSAGE_PAIRS, COVERAGE_PAIRS)
                .contains(preparedRoutePolicy) || !reviewsDuties(policy)))
            throw new IllegalArgumentException("Unknown prepared relation route policy");
        organizationBlocks = OrganizationBlockMatch.checked(organizationBlocks);
        if (!organizationBlocks.isEmpty() && !reviewsDuties(policy)) throw new IllegalArgumentException("Invalid block review policy");
        AdministrativeSourceMatch.checkRevision(publicAdministrationRevision);
        administrativeSources = administrativeSources == null ? List.of() : List.copyOf(administrativeSources);
        if (administrativeSources.size() > 12 || (publicAdministrationRevision == null && !administrativeSources.isEmpty()))
            throw new IllegalArgumentException("Invalid administrative source selection");
        if (!(POLICY.equals(policy) || reviewsDuties(policy)) || originalSha256 == null || !originalSha256.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Invalid source retrieval identity");
        architectureFragments = architectureFragments == null ? List.of() : List.copyOf(architectureFragments);
        if (architectureFragments.size() > ArchitectureFragmentMatch.CURRENT_IDS.size() || architectureFragments.stream().map(ArchitectureFragmentMatch::id)
                .distinct().count() != architectureFragments.size() || (!architectureFragments.isEmpty() && !reviewsDuties(policy)))
            throw new IllegalArgumentException("Invalid architecture fragment selection");
        scopeNotes = scopeNotes == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.TreeMap<>(scopeNotes));
        if (scopeNotes.size() > CandidateCohort.MAX_CANDIDATES || (!reviewsDuties(policy) && !scopeNotes.isEmpty())
                || scopeNotes.values().stream().anyMatch(note -> note == null || note.isBlank() || note.length() > 512))
            throw new IllegalArgumentException("Invalid catalogue scope notes");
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
        if (organizationBlocks.stream().flatMap(block -> block.elements().stream()).anyMatch(e -> !admitted.contains(e.code())))
            throw new IllegalArgumentException("Published block outside admitted cohort");
        if (architectureFragments.stream().flatMap(f -> f.candidates().stream()).anyMatch(c -> !admitted.contains(c.code())))
            throw new IllegalArgumentException("Fragment binding outside admitted cohort");
        if (!admitted.containsAll(scopeNotes.keySet()) || !admitted.containsAll(wholeSourceCodes) || queries.stream().anyMatch(query -> !admitted.containsAll(query.codes())))
            throw new IllegalArgumentException("Source retrieval provenance is outside the admitted cohort");
    }

    /** Full input identity remains authoritative even if just one passage changed. */
    public void requireSource(String original) {
        if (original == null || !originalSha256.equals(StableIdentityHash.sha256(original)))
            throw new IllegalArgumentException("Candidate retrieval belongs to another original requirement");
        if (organizationBlocks.stream().anyMatch(block -> !block.evidence().matches(original)))
            throw new IllegalArgumentException("Published block wording differs from the original requirement");
        architectureFragments.forEach(fragment -> fragment.requireSource(original));
        var passages = sourceSpans(original, policy);
        if (passages.size() != totalPassages || queries.size() != Math.min(MAX_QUERIES, totalPassages))
            throw new IllegalArgumentException("Candidate retrieval source coverage differs");
        for (int i = 0; i < queries.size(); i++) {
            int position = queries.size() <= 1 ? 0 : (int) ((long) i * (passages.size() - 1) / (queries.size() - 1));
            if (!queries.get(i).span().equals(passages.get(position)))
                throw new IllegalArgumentException("Candidate retrieval source position differs");
        }
    }

    /** Reopening a historical cohort repeats its original segmentation and offsets. */
    public static List<SourceSpan> sourceSpans(String original, String policy) {
        var passages = SourceSpan.passages(original).stream().filter(span -> !span.exactText().isBlank()).toList();
        if (POLICY.equals(policy)) return passages;
        if (!reviewsDuties(policy)) throw new IllegalArgumentException("Unknown source retrieval policy");
        var hints = RequirementDutyHints.analyze(original);
        if (!hints.isComplete() || hints.fragments().isEmpty()) return passages;
        var fragments = hints.fragments().stream().map(RequirementDutyHints.Fragment::span).toList();
        // Reuse the former keys and their verbatim whitespace when semantic boundaries agree.
        if (fragments.size() == passages.size()) {
            boolean same = true;
            for (int i = 0; i < fragments.size() && same; i++) {
                same = passages.get(i).exactText().strip().equals(fragments.get(i).exactText());
            }
            if (same) return passages;
        }
        return fragments;
    }

    private static List<String> checkedCodes(List<String> codes) {
        var result = List.copyOf(codes);
        if (result.size() > CandidateCohort.MAX_CANDIDATES || new HashSet<>(result).size() != result.size()
                || result.stream().anyMatch(code -> code.isBlank() || code.length() > 256))
            throw new IllegalArgumentException("Invalid source retrieval candidates");
        return result;
    }
}
