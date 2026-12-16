package com.taxonomy.analysis.service;

import com.taxonomy.dto.LlmCallDetail;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.Function;
import java.util.Objects;

/** Request/worker-scoped callbacks; no global prompt, result or credential retention. */
public final class AnalysisRunControl implements AutoCloseable {
    public interface Observer {
        /** Durable operation identity of the observed run, when it has one. */
        default String operationId() { return null; }
        default void planNodes(java.util.List<com.taxonomy.dto.TaxonomyNodeDto> tree) { }
        default void assessment(LlmCallDetail detail) { }
        default com.taxonomy.dto.FunctionalDesign previousFunctionalDesign() { return null; }
        default void functionalDesign(com.taxonomy.dto.FunctionalDesign design) { }
        default void relations(com.taxonomy.dto.RelationSearchProgress progress) { }
        default void checkpoint() { }
        void phase(String phase, String node);
        long started(String provider, String node);
        default void prepared(long callId, String prompt) { }
        void completed(long callId, LlmCallDetail detail, long durationMillis);
        void failed(long callId, String failure, long durationMillis);
        void stopped(AnalysisStoppedException.Reason reason);
        default void stoppedAfterResponse(long callId, LlmCallDetail detail, long durationMillis,
                                          AnalysisStoppedException.Reason reason) {
            stopped(reason);
        }
    }

    private static final ThreadLocal<AnalysisRunControl> CURRENT = new ThreadLocal<>();
    private final AnalysisRunControl previous;
    private final Observer observer;
    private final BooleanSupplier cancelled;
    private final AnalysisMemoryGuard guard;
    private boolean closed;
    private AnalysisStoppedException.Reason postResponseResourceStop;
    // Thread-confined identity only: the observer owns the bounded prompt preview.
    private long activeCallId = -1;

    AnalysisRunControl(Observer observer, BooleanSupplier cancelled, AnalysisMemoryGuard guard) {
        this.previous = CURRENT.get();
        this.observer = observer;
        this.cancelled = cancelled;
        this.guard = guard;
        CURRENT.set(this);
    }

    public static boolean active() { return CURRENT.get() != null; }

    /** Bind cooperative controls on a broker worker without registering another local user job. */
    public static AnalysisRunControl worker(String operationId, BooleanSupplier cancelled, AnalysisMemoryGuard guard) {
        Objects.requireNonNull(operationId); Objects.requireNonNull(cancelled); Objects.requireNonNull(guard);
        return new AnalysisRunControl(new Observer() {
            @Override public String operationId() { return operationId; }
            @Override public void phase(String phase, String node) { }
            @Override public long started(String provider, String node) { return 0; }
            @Override public void completed(long id, LlmCallDetail detail, long duration) { }
            @Override public void failed(long id, String failure, long duration) { }
            @Override public void stopped(AnalysisStoppedException.Reason reason) { }
        }, cancelled, guard);
    }

    /** Bind an analysis-owned durable observer without registering a process-local job. */
    public static AnalysisRunControl worker(Observer observer, BooleanSupplier cancelled, AnalysisMemoryGuard guard) {
        return new AnalysisRunControl(Objects.requireNonNull(observer), Objects.requireNonNull(cancelled), Objects.requireNonNull(guard));
    }

    /** Durable operation identity of the active run, or {@code null}. */
    public static String currentOperationId() {
        var current = CURRENT.get();
        return current == null ? null : current.observer.operationId();
    }

    public static void planNodes(java.util.List<com.taxonomy.dto.TaxonomyNodeDto> tree) {
        var current = CURRENT.get();
        if (current != null) current.observer.planNodes(tree);
    }

    /** Also publishes durable replay; the registry deduplicates by catalogue identity. */
    public static LlmCallDetail assessment(LlmCallDetail detail) {
        var current = CURRENT.get();
        if (current != null) current.observer.assessment(detail);
        return detail;
    }

    public static com.taxonomy.dto.FunctionalDesign previousFunctionalDesign() {
        var current = CURRENT.get();
        return current == null ? null : current.observer.previousFunctionalDesign();
    }

    /** Publish validated source progress inside the current worker's existing ownership boundary. */
    public static void functionalDesign(com.taxonomy.dto.FunctionalDesign design) {
        var current = CURRENT.get();
        if (current != null) current.observer.functionalDesign(design);
    }

    public static void relations(com.taxonomy.dto.RelationSearchProgress progress) {
        var current = CURRENT.get();
        if (current != null) current.observer.relations(progress);
    }

    /** Records prepared request evidence, not proof that a provider received it. */
    static void preparedPrompt(String prompt) {
        var current = CURRENT.get();
        if (current != null && current.activeCallId >= 0) {
            current.observer.prepared(current.activeCallId, prompt);
        }
    }

    public static void checkpoint() {
        AnalysisRunControl current = CURRENT.get();
        try {
            com.taxonomy.analysis.recovery.AnalysisCheckpointSession.checkpoint();
            if (current != null) current.observer.checkpoint();
            if (Thread.currentThread().isInterrupted()
                    || (current != null && current.cancelled.getAsBoolean())) {
                throw new AnalysisStoppedException(AnalysisStoppedException.Reason.CANCELLED);
            }
            if (current != null && current.postResponseResourceStop != null)
                throw new AnalysisStoppedException(current.postResponseResourceStop);
            if (current != null) current.guard.check();
        } catch (AnalysisStoppedException stopped) {
            if (current != null) current.observer.stopped(stopped.reason());
            throw stopped;
        }
    }

    /** A complete relation reply must reach its strict validator even if a gateway discovers a resource stop here. */
    static void checkpointWithReturnedResponse() {
        checkpointWithReturnedResponse(() -> true);
    }

    static void checkpointWithReturnedResponse(BooleanSupplier available) {
        try {
            checkpoint();
        } catch (AnalysisStoppedException stopped) {
            var current = CURRENT.get();
            if (current == null || !com.taxonomy.analysis.recovery.RelationCallDispatch.gatewayDispatched()
                    || !available.getAsBoolean() || (stopped.reason() != AnalysisStoppedException.Reason.MEMORY_PRESSURE
                        && stopped.reason() != AnalysisStoppedException.Reason.TIME_LIMIT)) throw stopped;
            current.postResponseResourceStop = stopped.reason();
        }
    }

    public static void phase(String phase, String node) {
        checkpoint();
        AnalysisRunControl current = CURRENT.get();
        if (current != null) current.observer.phase(phase, node);
    }

    public static LlmCallDetail call(String provider, String node, Supplier<LlmCallDetail> operation) {
        return call(provider, node, operation, Function.identity());
    }

    /** Validate and journal the already returned relation before enforcing a resource stop at the next boundary. */
    public static LlmCallDetail relationCall(String provider, String prompt, Supplier<LlmCallDetail> operation) {
        try {
            return call(provider, "RELATION_SEARCH", operation);
        } catch (AnalysisStoppedException stopped) {
            var current = CURRENT.get();
            var answer = stopped.completedCallEvidence();
            if (current == null || answer == null || !Objects.equals(prompt, answer.getPrompt())
                    || answer.getError() != null || answer.getRawResponse() == null || answer.getRawResponse().isBlank()
                    || (stopped.reason() != AnalysisStoppedException.Reason.MEMORY_PRESSURE
                        && stopped.reason() != AnalysisStoppedException.Reason.TIME_LIMIT)) throw stopped;
            current.postResponseResourceStop = stopped.reason();
            return answer;
        }
    }

    /** Run a typed assessment through the existing cancellation, memory and evidence path. */
    public static <T> T call(String provider, String node, Supplier<T> operation,
                             Function<? super T, LlmCallDetail> describe) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(describe, "describe");
        checkpoint();
        var current = CURRENT.get();
        long id = current == null ? 0 : current.observer.started(provider, node);
        long started = System.nanoTime();
        long previousCallId = current == null ? -1 : current.activeCallId;
        if (current != null) current.activeCallId = id;
        T result;
        LlmCallDetail detail;
        try {
            result = Objects.requireNonNull(operation.get(), "assessment result");
            detail = Objects.requireNonNull(describe.apply(result), "assessment evidence");
        } catch (AnalysisStoppedException stopped) {
            // A cooperative stop is not a provider failure, including stops inside retries.
            if (current != null) current.observer.stopped(stopped.reason());
            throw stopped;
        } catch (RuntimeException failure) {
            // An explicit provider truncation carries a known reply for strict relation diagnostics.
            if (failure instanceof LlmIncompleteResponseException) checkpointWithReturnedResponse();
            else checkpoint();
            if (current != null) current.observer.failed(id, failure.getClass().getSimpleName(),
                    (System.nanoTime() - started) / 1_000_000);
            throw failure;
        } finally {
            // Restore nesting and prevent later, unobserved gateway calls from
            // attaching their prompt to this completed, failed or stopped call.
            if (current != null) current.activeCallId = previousCallId;
        }
        try {
            // The final provider call may outlive cancellation, the deadline or heap reserves.
            checkpoint();
        } catch (AnalysisStoppedException stopped) {
            if (current != null) current.observer.stoppedAfterResponse(
                    id, detail, (System.nanoTime() - started) / 1_000_000, stopped.reason());
            throw stopped.withCompletedCall(detail);
        }
        if (current != null) current.observer.completed(id, detail, (System.nanoTime() - started) / 1_000_000);
        return result;
    }

    public static void pause(String phase, long millis) {
        phase(phase, null);
        long remaining = Math.max(0, millis);
        while (remaining > 0) {
            checkpoint();
            long step = Math.min(250, remaining);
            try {
                Thread.sleep(step);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                checkpoint();
            }
            remaining -= step;
        }
        checkpoint();
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
    }
}
