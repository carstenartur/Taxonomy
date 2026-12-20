package com.taxonomy.dto;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Exact ordered catalogue IDs admitted to independent candidate review. */
public record CandidateCohort(String catalogueRevision, String method, List<String> codes,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) Set<String> retainedSourceCodes,
        @JsonInclude(JsonInclude.Include.NON_NULL) PreparedRelationGraph.Focus preparedFocus,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) Set<RejectedRelation> rejectedRelations,
        @JsonInclude(JsonInclude.Include.NON_NULL) CandidateRetrievalPlan retrievalPlan) {
    /** Project-local canonical direction. Kept out of the shared catalogue preparation. */
    public record RejectedRelation(String sourceCode, String targetCode, String relationType) {
        public RejectedRelation {
            if (sourceCode == null || sourceCode.isBlank() || targetCode == null || targetCode.isBlank()
                    || sourceCode.equals(targetCode)) throw new IllegalArgumentException("Invalid rejected endpoints");
            com.taxonomy.model.RelationType.valueOf(relationType);
        }
        public static Set<RejectedRelation> ordered(Set<RejectedRelation> values) {
            if (values == null || values.isEmpty()) return Set.of();
            var sorted = new java.util.TreeSet<>(java.util.Comparator.comparing(RejectedRelation::sourceCode)
                    .thenComparing(RejectedRelation::targetCode).thenComparing(RejectedRelation::relationType));
            sorted.addAll(values);
            return java.util.Collections.unmodifiableSet(sorted);
        }
    }

    public static final int MAX_CANDIDATES = 512;
    public static final String REVIEW_POLICY = "candidate-review-v1";
    public static final String PASSAGE_REVIEW_POLICY = "candidate-review-v2/source-passages-v1";

    public static final String DUTY_REVIEW_POLICY = "candidate-review-v3/source-duties-v2";

    public static final String SHARED_CONTEXT_REVIEW_POLICY = "candidate-review-v4/source-duties-v3";
    public static final String RANKED_TARGET_REVIEW_POLICY = "candidate-review-v5/source-ranked-targets-v1";

    public static final String COMPACT_TARGET_REVIEW_POLICY = "candidate-review-v6/bounded-single-target-v1";

    public static final String ADJACENT_TARGET_REVIEW_POLICY = "candidate-review-v7/adjacent-source-targets-v1";

    public static final String OPERATIONAL_REVIEW_POLICY = "candidate-review-v8/operational-design-v1";

    public static final String DECISION_POLARITY_POLICY = "candidate-review-v9/decision-polarity-v1";

    public String reviewPolicy() {
        if (retrievalPlan == null) return REVIEW_POLICY;
        return reviewPolicy(retrievalPlan);
    }
    public static String reviewPolicy(CandidateRetrievalPlan plan) {
        String base = baseReviewPolicy(plan);
        if (plan.prioritizesGroundedPairs()) return base + "/" + plan.preparedRoutePolicy();
        return plan.completesPreparedRoutes() ? base + "/" + CandidateRetrievalPlan.COMPLETE_PREPARED_ROUTES : base;
    }
    private static String baseReviewPolicy(CandidateRetrievalPlan plan) {
        if (plan.reviewsDecisionPolarity()) return DECISION_POLARITY_POLICY;
        if (plan.reviewsOperationalDesign()) return OPERATIONAL_REVIEW_POLICY;
        if (plan.ranksAdjacentPassages()) return ADJACENT_TARGET_REVIEW_POLICY;
        if (plan.compactsOversizeTargets()) return COMPACT_TARGET_REVIEW_POLICY;
        if (plan.ranksTargets()) return RANKED_TARGET_REVIEW_POLICY;
        if (CandidateRetrievalPlan.SHARED_CONTEXT_POLICY.equals(plan.policy())) return SHARED_CONTEXT_REVIEW_POLICY;
        return plan.reviewsDuties() ? DUTY_REVIEW_POLICY : PASSAGE_REVIEW_POLICY;
    }
    public static boolean isReviewPolicy(String policy) {
        if (policy == null) return false;
        for (String route : java.util.List.of(CandidateRetrievalPlan.COMPLETE_PREPARED_ROUTES,
                CandidateRetrievalPlan.GROUNDED_PAIRS, CandidateRetrievalPlan.SHARED_PASSAGE_PAIRS,
                CandidateRetrievalPlan.COVERAGE_PAIRS)) {
            if (policy.endsWith("/" + route)) {
                policy = policy.substring(0, policy.length() - route.length() - 1);
                break;
            }
        }
        return REVIEW_POLICY.equals(policy) || PASSAGE_REVIEW_POLICY.equals(policy)
                || DUTY_REVIEW_POLICY.equals(policy) || SHARED_CONTEXT_REVIEW_POLICY.equals(policy)
                || RANKED_TARGET_REVIEW_POLICY.equals(policy) || COMPACT_TARGET_REVIEW_POLICY.equals(policy)
                || ADJACENT_TARGET_REVIEW_POLICY.equals(policy) || OPERATIONAL_REVIEW_POLICY.equals(policy) || DECISION_POLARITY_POLICY.equals(policy);
    }

    public CandidateCohort(String catalogueRevision, String method, List<String> codes) {
        this(catalogueRevision, method, codes, Set.of());
    }

    public CandidateCohort(String catalogueRevision, String method, List<String> codes, Set<String> retainedSourceCodes) {
        this(catalogueRevision, method, codes, retainedSourceCodes, null);
    }

    public CandidateCohort(String catalogueRevision, String method, List<String> codes, Set<String> retainedSourceCodes,
                           PreparedRelationGraph.Focus preparedFocus) {
        this(catalogueRevision, method, codes, retainedSourceCodes, preparedFocus, Set.of());
    }

    public CandidateCohort(String catalogueRevision, String method, List<String> codes, Set<String> retainedSourceCodes,
                           PreparedRelationGraph.Focus preparedFocus, Set<RejectedRelation> rejectedRelations) {
        this(catalogueRevision, method, codes, retainedSourceCodes, preparedFocus, rejectedRelations, null);
    }

    public void requireSource(String original) {
        if (retrievalPlan != null) retrievalPlan.requireSource(original);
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
        var admitted = Set.copyOf(codes);
        rejectedRelations = RejectedRelation.ordered(rejectedRelations);
        if (rejectedRelations.stream().anyMatch(edge -> !admitted.contains(edge.sourceCode()) || !admitted.contains(edge.targetCode())))
            throw new IllegalArgumentException("Rejected relationship is outside the admitted cohort");
        var rejected = rejectedRelations;
        if (preparedFocus != null && (!catalogueRevision.equals(preparedFocus.catalogueRevision())
                || preparedFocus.hypotheses().stream().anyMatch(edge -> !admitted.contains(edge.sourceCode())
                        || !admitted.contains(edge.targetCode()) || rejected.contains(new RejectedRelation(
                                edge.sourceCode(), edge.targetCode(), edge.relationType())))))
            throw new IllegalArgumentException("Prepared relation focus is outside the admitted cohort");
        if (codes.size() > MAX_CANDIDATES || new HashSet<>(codes).size() != codes.size()
                || codes.stream().anyMatch(code -> code.isBlank() || code.length() > 256)) {
            throw new IllegalArgumentException("Invalid candidate cohort");
        }
        if (retrievalPlan != null) {
            retrievalPlan.requireCohort(codes);
            if (retrievalPlan.organizationBlocks().stream().flatMap(block -> block.relations().stream())
                    .anyMatch(edge -> edge.rejectedBy(rejected)))
                throw new IllegalArgumentException("A published suggestion cannot reinstate a rejected relationship");
        }
    }
}
