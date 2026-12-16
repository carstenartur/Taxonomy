package com.taxonomy.analysis.recovery;

import com.taxonomy.analysis.relations.RelationSearchProtocol;
import com.taxonomy.analysis.service.AnalysisStoppedException;
import com.taxonomy.analysis.service.RootAssessmentEvidence;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.RootAssessment;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Request-local adapter around the existing evaluator, not a second traversal implementation. */
public final class AnalysisCheckpointSession implements AutoCloseable {
    public record Question(String key, String inputHash, String provider, List<String> nodes, String prompt) {
        public Question { nodes = List.copyOf(nodes); }
    }
    public record Checkpoint(Question question, String state, LlmCallDetail detail, boolean chargeReplay) {
        /** Existing journals retain their original admission behavior for cached answers. */
        public Checkpoint(Question question, String state, LlmCallDetail detail) {
            this(question, state, detail, true);
        }
    }
    public record FunctionalAnswer(List<com.taxonomy.reformulation.Statement.SourceSpan> passages, String response, boolean requiresRetry) {
        public FunctionalAnswer { passages = List.copyOf(passages); Objects.requireNonNull(response); }
    }
    public interface Store {
        Checkpoint prepare(Question question);
        void finish(Question question, String state, LlmCallDetail detail);
        /** Release only a reservation from this live, provably unsent attempt. */
        default void releaseUnsent(Question question, LlmCallDetail detail, boolean debited) {
            finish(question, "READY", detail);
        }
        void checkActive();
        default void supersedeEvidence(String kind, String provider, java.util.function.Predicate<Question> covered) { }
        /** Older journal adapters still apply their original full-input predicate. */
        default void supersedeEvidence(String kind, String provider, Set<String> singletonCodes,
                java.util.function.Predicate<Question> covered) {
            supersedeEvidence(kind, provider, covered);
        }
        default com.taxonomy.dto.RelationSearchReport previousRelations() { return null; }
        default com.taxonomy.dto.FunctionalDesign previousFunctionalDesign() { return null; }
        /** Distributed adapters retain their existing namespace-owned replay planning. */
        default boolean skipRetainedFunctionalClarifications() { return true; }
        default List<List<com.taxonomy.reformulation.Statement.SourceSpan>> pendingFunctionalPackets() { return List.of(); }
        default List<FunctionalAnswer> functionalAnswers() { return List.of(); }
        default int sourceCohortSize() { return 0; }
        default com.taxonomy.analysis.relations.RequirementRelationSearch.BudgetPolicy relationBudget() { return null; }
        /** Cumulative admitted relation calls; accepted answer replay does not spend again. */
        default int relationCallsSpent() { return 0; }
        /** Called only inside a new relation completion, after its local/grant allowance succeeds. */
        default void beforeRelationCall(int maximum) { }
        default boolean supportsDerivedRelationEvidence() { return false; }
        default boolean hasRelationEvidence(Question question) { return false; }
        default boolean adoptRelationEvidence(Question parent, Question child, String parentDigest, LlmCallDetail detail) { return false; }
    }
    private static final ThreadLocal<AnalysisCheckpointSession> CURRENT = new ThreadLocal<>();
    private final AnalysisCheckpointSession previous;
    private final Store store;
    private final RelationSearchProtocol.Templates relationTemplates;
    private final FunctionalProgress functionalProgress;
    private static final class FunctionalProgress { com.taxonomy.dto.FunctionalDesign latest; }
    private boolean closed;
    public AnalysisCheckpointSession(Store store) {
        this(store, null);
    }
    AnalysisCheckpointSession(Store store, RelationSearchProtocol.Templates relationTemplates) {
        this(store, relationTemplates, new FunctionalProgress());
    }
    private AnalysisCheckpointSession(Store store, RelationSearchProtocol.Templates relationTemplates, FunctionalProgress progress) {
        this.store = Objects.requireNonNull(store); previous = CURRENT.get(); CURRENT.set(this);
        this.relationTemplates = relationTemplates;
        this.functionalProgress = progress;
    }
    public static boolean active() { return CURRENT.get() != null; }
    public static com.taxonomy.dto.RelationSearchReport previousRelations() {
        var current = CURRENT.get();
        return current == null ? null : current.store.previousRelations();
    }
    /** A design completed by this same admitted operation before it ran out of relation budget. */
    public static com.taxonomy.dto.FunctionalDesign previousFunctionalDesign() {
        var current = CURRENT.get();
        return current == null ? null : current.latestFunctionalDesign();
    }
    private com.taxonomy.dto.FunctionalDesign latestFunctionalDesign() {
        var saved = store.previousFunctionalDesign();
        var latest = functionalProgress.latest;
        return latest != null && latest.retains(saved) ? latest : saved;
    }
    /** Preserve validated progress for subsequent passes of this same admitted operation. */
    public static void functionalDesign(com.taxonomy.dto.FunctionalDesign design) {
        var current = CURRENT.get();
        if (current == null || design == null) return;
        var previous = current.latestFunctionalDesign();
        if (previous != null && design.sourceSha256().equals(previous.sourceSha256()) && !design.retains(previous))
            throw new IllegalArgumentException("Functional progress discarded accepted evidence");
        current.functionalProgress.latest = design;
    }
    public static boolean skipRetainedFunctionalClarifications() {
        var current = CURRENT.get();
        return current == null || current.store.skipRetainedFunctionalClarifications();
    }
    public static List<List<com.taxonomy.reformulation.Statement.SourceSpan>> pendingFunctionalPackets() {
        var current = CURRENT.get();
        return current == null ? List.of() : current.store.pendingFunctionalPackets();
    }
    public static List<FunctionalAnswer> functionalAnswers() {
        var current = CURRENT.get();
        return current == null ? List.of() : current.store.functionalAnswers();
    }
    public static int relationCallsSpent() {
        var current = CURRENT.get();
        return current == null ? 0 : current.store.relationCallsSpent();
    }
    public static int sourceCohortSize() {
        var current = CURRENT.get();
        return current == null ? 0 : current.store.sourceCohortSize();
    }
    public static com.taxonomy.analysis.relations.RequirementRelationSearch.BudgetPolicy relationBudget() {
        var current = CURRENT.get();
        return current == null ? null : current.store.relationBudget();
    }
    public static RelationSearchProtocol.Templates relationTemplates() {
        var current = CURRENT.get();
        return current == null ? null : current.relationTemplates;
    }
    public static void beforeRelationCall(int maximum) {
        var current = CURRENT.get();
        if (current != null) RelationCallDispatch.debit(() -> current.store.beforeRelationCall(maximum));
    }

    /** Advances a slice's retained report while every journal and ownership callback stays authoritative. */
    public static AnalysisCheckpointSession withPreviousRelations(
            Supplier<com.taxonomy.dto.RelationSearchReport> previousRelations) {
        Objects.requireNonNull(previousRelations, "previousRelations");
        var owner = CURRENT.get();
        if (owner == null) throw new IllegalStateException("A retained relation scope requires an active checkpoint session");
        Store delegate = owner.store;
        return new AnalysisCheckpointSession(new Store() {
            public Checkpoint prepare(Question question) { return delegate.prepare(question); }
            public void finish(Question question, String state, LlmCallDetail detail) { delegate.finish(question, state, detail); }
            public void releaseUnsent(Question question, LlmCallDetail detail, boolean debited) {
                delegate.releaseUnsent(question, detail, debited);
            }
            public void checkActive() { delegate.checkActive(); }
            public void supersedeEvidence(String kind, String provider, java.util.function.Predicate<Question> covered) {
                delegate.supersedeEvidence(kind, provider, covered);
            }
            public void supersedeEvidence(String kind, String provider, Set<String> singletonCodes,
                    java.util.function.Predicate<Question> covered) {
                delegate.supersedeEvidence(kind, provider, singletonCodes, covered);
            }
            public com.taxonomy.dto.RelationSearchReport previousRelations() { return previousRelations.get(); }
            public com.taxonomy.dto.FunctionalDesign previousFunctionalDesign() { return delegate.previousFunctionalDesign(); }
            public boolean skipRetainedFunctionalClarifications() { return delegate.skipRetainedFunctionalClarifications(); }
            public int sourceCohortSize() { return delegate.sourceCohortSize(); }
            public com.taxonomy.analysis.relations.RequirementRelationSearch.BudgetPolicy relationBudget() { return delegate.relationBudget(); }
            public int relationCallsSpent() { return delegate.relationCallsSpent(); }
            public void beforeRelationCall(int maximum) { delegate.beforeRelationCall(maximum); }
            public List<List<com.taxonomy.reformulation.Statement.SourceSpan>> pendingFunctionalPackets() { return delegate.pendingFunctionalPackets(); }
            public List<FunctionalAnswer> functionalAnswers() { return delegate.functionalAnswers(); }
            public boolean supportsDerivedRelationEvidence() { return delegate.supportsDerivedRelationEvidence(); }
            public boolean hasRelationEvidence(Question question) { return delegate.hasRelationEvidence(question); }
            public boolean adoptRelationEvidence(Question parent, Question child, String parentDigest, LlmCallDetail detail) {
                return delegate.adoptRelationEvidence(parent, child, parentDigest, detail);
            }
        }, owner.relationTemplates, owner.functionalProgress);
    }
    /** No provider request was made; the existing question remains ready for explicit continuation. */
    public static final class DeferredException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public DeferredException(String reason) { super(reason); }
    }
    public static boolean isRelationQuestion(String key) { return key != null && key.startsWith("R"); }
    public static boolean isFunctionalQuestion(String key) { return key != null && key.startsWith("F"); }
    public static boolean isNodeQuestion(String key) { return !isRelationQuestion(key) && !isFunctionalQuestion(key); }

    public static void supersedeEvidence(String kind, String provider, java.util.function.Predicate<Question> covered) {
        var current = CURRENT.get();
        if (current != null) current.store.supersedeEvidence(kind, provider, covered);
    }

    public static void supersedeEvidence(String kind, String provider, Set<String> singletonCodes,
            java.util.function.Predicate<Question> covered) {
        var current = CURRENT.get();
        if (current != null) current.store.supersedeEvidence(kind, provider, Set.copyOf(singletonCodes), covered);
    }

    public static Question evidenceQuestion(String kind, String provider, List<String> nodes, String input) {
        // 252-bit namespace-separated identity fits the existing 64-character schema.
        String key = ("FUNCTIONAL_DESIGN".equals(kind) ? "F" : "R")
                + digest(kind, provider, String.join("\n", nodes), input).substring(1);
        return new Question(key, digest(provider, input), provider, nodes, input);
    }

    public static boolean supportsDerivedRelationEvidence() {
        var current = CURRENT.get();
        return current == null || current.store.supportsDerivedRelationEvidence();
    }

    public static boolean hasRelationEvidence(Question question) {
        var current = CURRENT.get();
        return current != null && current.store.hasRelationEvidence(question);
    }

    public static boolean adoptRelationEvidence(Question parent, Question child, String parentDigest, LlmCallDetail detail) {
        var current = CURRENT.get();
        return current == null || current.store.adoptRelationEvidence(parent, child, parentDigest, detail);
    }

    /** Source and relation evidence use the same scoped journal without fabricating node scores. */
    public static LlmCallDetail evaluateEvidence(String kind, String provider, List<String> nodes,
                                                String input, Supplier<LlmCallDetail> operation) {
        return evaluateEvidence(kind, provider, nodes, input, operation, () -> { });
    }

    /** Prior-operation evidence is free; same-delivery replay retains its original grant debit. */
    public static LlmCallDetail evaluateEvidence(String kind, String provider, List<String> nodes,
                                                String input, Supplier<LlmCallDetail> operation, Runnable admission) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(admission, "admission");
        // Check ownership and resources before preparing a new attempt or debiting its budget.
        com.taxonomy.analysis.service.AnalysisRunControl.checkpoint();
        var current = CURRENT.get();
        if (current == null) {
            try (var dispatch = new RelationCallDispatch()) { return dispatch.evaluate(admission, operation); }
        }
        Question question = evidenceQuestion(kind, provider, nodes, input);
        Checkpoint saved = current.store.prepare(question);
        question = saved.question();
        if (saved.chargeReplay() && Set.of("SUCCESS", "CLARIFICATION", "DECOMPOSED", "UNASSESSED", "SKIPPED").contains(saved.state()))
            admission.run();
        if (Set.of("SUCCESS", "CLARIFICATION", "DECOMPOSED").contains(saved.state())) return copy(saved.detail());
        if ("UNASSESSED".equals(saved.state())) return unassessed(saved.detail());
        if ("SKIPPED".equals(saved.state())) {
            var skipped = new LlmCallDetail(); skipped.setScores(Map.of()); skipped.setProvider(provider);
            skipped.setError("RELATION_LEFT_OPEN"); return skipped;
        }
        if (!"ATTEMPT".equals(saved.state())) throw paused();
        LlmCallDetail result;
        var dispatch = new RelationCallDispatch();
        try (dispatch) { result = Objects.requireNonNull(dispatch.evaluate(admission, operation)); }
        catch (DeferredException deferred) {
            var ready = new LlmCallDetail(); ready.setProvider(provider); ready.setScores(Map.of());
            ready.setError(deferred.getMessage()); current.store.finish(question, "READY", ready);
            throw deferred;
        } catch (AnalysisStoppedException stopped) {
            var completed = stopped.completedCallEvidence();
            if (isFunctionalQuestion(question.key()) && completed != null && Objects.equals(input, completed.getPrompt())
                    && completed.getRawResponse() != null && !completed.getRawResponse().isBlank()) {
                current.store.finish(question, evidenceState(completed), copy(completed));
            }
            if (dispatch.definitelyUnsent() && (stopped.reason() == AnalysisStoppedException.Reason.MEMORY_PRESSURE
                    || stopped.reason() == AnalysisStoppedException.Reason.TIME_LIMIT
                    || stopped.reason() == AnalysisStoppedException.Reason.CALL_BUDGET)) {
                var ready = new LlmCallDetail(); ready.setProvider(provider); ready.setScores(Map.of());
                ready.setError(stopped.reason().name()); current.store.releaseUnsent(question, ready, dispatch.debited());
            }
            throw stopped;
        } catch (RuntimeException failed) {
            com.taxonomy.analysis.service.AnalysisExecutionFailures.rethrow(failed);
            result = new LlmCallDetail(); result.setProvider(provider); result.setPrompt(input);
            result.setScores(Map.of()); result.setError((isFunctionalQuestion(question.key()) ? "FUNCTIONAL_DESIGN_FAILURE: " : "RELATION_FAILURE: ")
                    + failed.getClass().getSimpleName());
        }
        String state = evidenceState(result);
        if (!"SUCCESS".equals(state)) {
            // A valid answer with a question may contain useful sibling decisions.
            // Preserve it for strict protocol replay, without marking it a success.
            // A decomposed response is retained verbatim. Independently keyed corrective
            // questions own the failed entries; replay reconstructs the same validated siblings.
            current.store.finish(question, state, copy(result));
            try { current.store.checkActive(); } // Storage/ownership failures remain blocking.
            catch (AnalysisStoppedException stopped) {
                throw isFunctionalQuestion(question.key()) ? stopped.withCompletedCall(result) : stopped;
            }
            return "CLARIFICATION".equals(state) ? copy(result) : unassessed(result);
        }
        current.store.finish(question, "SUCCESS", copy(result));
        try { current.store.checkActive(); }
        catch (AnalysisStoppedException stopped) {
            throw isFunctionalQuestion(question.key()) ? stopped.withCompletedCall(result) : stopped;
        }
        return copy(result);
    }

    private static String evidenceState(LlmCallDetail result) {
        String error = result.getError();
        boolean response = result.getRawResponse() != null && !result.getRawResponse().isBlank();
        if ((error == null || error.isBlank()) && response) return "SUCCESS";
        if (error != null && error.startsWith("RELATION_DECOMPOSED:")) return "DECOMPOSED";
        if (response && error != null && (error.startsWith("RELATION_UNRESOLVED:")
                || error.startsWith("FUNCTIONAL_DESIGN_UNRESOLVED:"))) return "CLARIFICATION";
        return "UNASSESSED";
    }
    public static void checkpoint() {
        var current = CURRENT.get();
        if (current != null) current.store.checkActive();
    }
    /** An initial, validated exclusion can be retained without completing a root or opening a second recovery question. */
    public static final class RootReviewCheckpoint {
        private static final String PENDING = "ROOT_REVIEW_PENDING";
        private final String root;
        private final Consumer<LlmCallDetail> persist;
        private LlmCallDetail initial;

        private RootReviewCheckpoint(String root, LlmCallDetail prior, Consumer<LlmCallDetail> persist) {
            this.root = root;
            this.persist = persist;
            if (prior != null && PENDING.equals(prior.getError())) {
                if (prior.getScores() == null || !prior.getScores().isEmpty()) {
                    throw new IllegalStateException("A pending root review must not contain an accepted score");
                }
                var restored = copy(prior);
                restored.setError(null);
                restored.setScores(Map.of(root, 0d));
                requireInitialExclusion(restored);
                initial = restored;
            }
        }

        public LlmCallDetail initialResponse() { return initial == null ? null : copy(initial); }

        public void retainInitial(LlmCallDetail detail) {
            if (initial != null) throw new IllegalStateException("The initial root response is already retained");
            requireInitialExclusion(detail);
            var pending = copy(detail);
            pending.setScores(Map.of());
            pending.setError(PENDING);
            persist.accept(pending);
            initial = copy(detail);
        }

        private void requireInitialExclusion(LlmCallDetail detail) {
            var decision = detail == null ? null : detail.getRootAssessments().get(root);
            if (decision == null || detail.getRootAssessments().size() != 1
                    || decision.status() != RootAssessment.Status.IRRELEVANT
                    || !Map.of(root, 0d).equals(detail.getScores()) || detail.getError() != null && !detail.getError().isBlank()
                    || detail.getRawResponse() == null || detail.getRawResponse().isBlank()) {
                throw new IllegalArgumentException("Only a parsed initial exclusion of the offered root can be reviewed");
            }
        }
    }

    public static LlmCallDetail evaluateRoot(String provider, List<String> nodes, String input,
            Function<RootReviewCheckpoint, LlmCallDetail> operation) {
        Objects.requireNonNull(operation, "operation");
        if (nodes.size() != 1) throw new IllegalArgumentException("A root assessment requires one offered node");
        return evaluate("ROOT_RELEVANCE", provider, nodes, input, (prior, persist) -> {
            var review = new RootReviewCheckpoint(nodes.getFirst(), prior, persist);
            try {
                return operation.apply(review);
            } catch (AnalysisStoppedException stopped) {
                if (review.initial == null || stopped.completedCallEvidence() == null) throw stopped;
                // Stop evidence from either physical call belongs to an unfinished pair.
                // The outer assessment may publish only the decision actually returned by this operation.
                var unfinished = new AnalysisStoppedException(stopped.reason());
                unfinished.initCause(stopped);
                throw unfinished;
            }
        });
    }

    public static LlmCallDetail evaluate(String kind, String provider, List<String> nodes,
                                        String input, Supplier<LlmCallDetail> operation) {
        Objects.requireNonNull(operation, "operation");
        return evaluate(kind, provider, nodes, input, (prior, persist) -> operation.get());
    }

    private static LlmCallDetail evaluate(String kind, String provider, List<String> nodes, String input,
            BiFunction<LlmCallDetail, Consumer<LlmCallDetail>, LlmCallDetail> operation) {
        var current = CURRENT.get();
        if (current == null) return operation.apply(null, ignored -> {});
        current.store.checkActive();
        List<String> offered = List.copyOf(nodes);
        if (offered.isEmpty() || new HashSet<>(offered).size() != offered.size()
                || offered.stream().anyMatch(node -> node == null || node.isBlank())) {
            throw new IllegalArgumentException("A recovery question requires unique catalogue node identities");
        }
        Question question = new Question(digest(com.taxonomy.dto.AnalysisPercentages.POLICY, kind, String.join("\n", offered)),
                digest(com.taxonomy.dto.AnalysisPercentages.POLICY, provider, input), provider, offered, input);
        Checkpoint checkpoint = current.store.prepare(question);
        question = checkpoint.question();
        if ("SUCCESS".equals(checkpoint.state())) return copy(checkpoint.detail());
        if ("CLARIFICATION".equals(checkpoint.state())) {
            return rootClarification(kind, offered, checkpoint.detail())
                    ? copy(checkpoint.detail()) : unassessed(checkpoint.detail());
        }
        if ("UNASSESSED".equals(checkpoint.state())) return unassessed(checkpoint.detail());
        if ("SKIPPED".equals(checkpoint.state())) {
            var unknown = new LlmCallDetail();
            unknown.setScores(Map.of()); unknown.setReasons(Map.of());
            unknown.setProvider(provider);
            unknown.setError("UNASSESSED: " + String.join(", ", offered));
            return unknown;
        }
        if (!"ATTEMPT".equals(checkpoint.state())) throw paused();
        LlmCallDetail result;
        var dispatch = new RelationCallDispatch();
        try (dispatch) {
            var ownedQuestion = question;
            result = Objects.requireNonNull(operation.apply(checkpoint.detail(), pending -> {
                current.store.checkActive();
                current.store.finish(ownedQuestion, "ATTEMPT", pending);
                current.store.checkActive();
            }), "assessment result");
        } catch (AnalysisStoppedException stopped) {
            // A response may have completed just before cancellation. Retain it exactly once,
            // but never turn an erroneous response's fallback zeros into completed evidence.
            var completed = stopped.completedCallEvidence();
            if (rootClarification(kind, offered, completed)) {
                current.store.finish(question, "CLARIFICATION", copy(completed));
            } else if (completed != null && (completed.getError() == null || completed.getError().isBlank())
                    && completed.getScores() != null
                    && completed.getScores().keySet().equals(new HashSet<>(offered))) {
                current.store.finish(question, "SUCCESS", copy(completed));
            }
            if (dispatch.definitelyUnsent() && stopped.reason() == AnalysisStoppedException.Reason.CALL_BUDGET) {
                var ready = new LlmCallDetail(); ready.setProvider(provider); ready.setScores(Map.of());
                ready.setError(stopped.reason().name()); current.store.releaseUnsent(question, ready, false);
            }
            throw stopped;
        } catch (RuntimeException failure) {
            com.taxonomy.analysis.service.AnalysisExecutionFailures.rethrow(failure);
            result = new LlmCallDetail();
            result.setProvider(provider); result.setPrompt(input); result.setScores(Map.of());
            result.setError(failure.getClass().getSimpleName() + ": "
                    + Objects.toString(failure.getMessage(), "Provider call failed"));
        }
        if (rootClarification(kind, offered, result)) {
            current.store.finish(question, "CLARIFICATION", copy(result));
            try { current.store.checkActive(); }
            catch (AnalysisStoppedException stopped) { throw stopped.withCompletedCall(result); }
            return copy(result);
        }
        String problem = result.getError();
        Map<String, Double> scores = result.getScores();
        if (problem == null || problem.isBlank()) {
            if (scores == null || !scores.keySet().equals(new HashSet<>(offered))
                    || scores.values().stream().anyMatch(value -> !com.taxonomy.dto.AnalysisPercentages.valid(value))) {
                problem = "INCOMPLETE_ASSESSMENT: response must cover the complete question with valid scores";
            }
        }
        if (problem != null && !problem.isBlank()) {
            var evidence = copy(result); evidence.setError(problem);
            // Retain failed raw evidence for inspection, but never return its error zeros to traversal.
            current.store.finish(question, "UNASSESSED", evidence);
            current.store.checkActive();
            return unassessed(evidence);
        }
        current.store.finish(question, "SUCCESS", copy(result));
        try { current.store.checkActive(); }
        catch (AnalysisStoppedException stopped) { throw stopped.withPartial(result); }
        return copy(result);
    }

    private static boolean rootClarification(String kind, List<String> offered, LlmCallDetail detail) {
        return "ROOT_RELEVANCE".equals(kind) && RootAssessmentEvidence.isClarificationFor(detail, offered)
                && detail.getRawResponse() != null && !detail.getRawResponse().isBlank();
    }

    /** Keep raw diagnostics, but never expose error fallback scores to traversal. */
    private static LlmCallDetail unassessed(LlmCallDetail detail) {
        var result = detail == null ? new LlmCallDetail() : copy(detail);
        result.setScores(Map.of()); result.setReasons(Map.of()); result.setDiscrepancy(null);
        result.setRootAssessments(Map.of());
        result.setNodeAssessments(Map.of());
        result.setSiblingAssessmentReviews(List.of());
        if (result.getError() == null || result.getError().isBlank()) result.setError("UNASSESSED: no accepted assessment");
        return result;
    }

    private static AnalysisStoppedException paused() {
        return new AnalysisStoppedException(AnalysisStoppedException.Reason.AWAITING_DECISION);
    }
    public static String digest(String... values) {
        return AnalysisEvidenceFingerprint.digest(values);
    }
    public static LlmCallDetail copy(LlmCallDetail value) {
        var copy = new LlmCallDetail();
        copy.setScores(value.getScores() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(value.getScores()));
        copy.setReasons(value.getReasons() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(value.getReasons()));
        copy.setRootAssessments(value.getRootAssessments());
        copy.setNodeAssessments(value.getNodeAssessments());
        copy.setSiblingAssessmentReviews(value.getSiblingAssessmentReviews());
        copy.setAssessedProductScores(value.getAssessedProductScores());
        copy.setDerivedRelationEvidence(value.getDerivedRelationEvidence());
        copy.setProvider(value.getProvider()); copy.setPrompt(value.getPrompt()); copy.setRawResponse(value.getRawResponse());
        copy.setError(value.getError()); copy.setDurationMs(value.getDurationMs()); copy.setDiscrepancy(value.getDiscrepancy());
        return copy;
    }
    @Override public void close() {
        if (closed) return;
        closed = true;
        if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
    }
}
