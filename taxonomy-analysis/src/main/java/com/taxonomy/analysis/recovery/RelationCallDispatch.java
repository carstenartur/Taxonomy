package com.taxonomy.analysis.recovery;

import java.util.function.Supplier;

/** One logical relation question, including transport retries on the same thread. */
public final class RelationCallDispatch implements AutoCloseable {
    private static final ThreadLocal<RelationCallDispatch> CURRENT = new ThreadLocal<>();
    private final RelationCallDispatch previous;
    private boolean debited;
    private Runnable grant;
    private boolean gateway;
    private boolean started;

    RelationCallDispatch() {
        previous = CURRENT.get();
        CURRENT.set(this);
    }

    /** Saved same-delivery evidence recounts its grant without opening a fresh dispatch scope. */
    public static void grant(Runnable apply) {
        var current = CURRENT.get();
        if (current == null) apply.run();
        else current.grant = apply;
    }

    static void debit(Runnable apply) {
        var current = CURRENT.get();
        apply.run();
        if (current != null) current.debited = true;
    }

    /** The built-in gateways publish the actual first send. Uninstrumented suppliers stay conservative. */
    public static void trackingGateway() {
        var current = CURRENT.get();
        if (current != null) current.gateway = true;
    }

    public static boolean gatewayDispatched() {
        var current = CURRENT.get();
        return current != null && current.gateway && current.started;
    }

    public static void start() {
        var current = CURRENT.get();
        if (current == null || current.started) return;
        if (current.grant != null) current.grant.run();
        current.started = true;
    }

    <T> T evaluate(Runnable admission, Supplier<T> operation) {
        admission.run();
        T result = operation.get();
        // A configured provider can return an ordinary local failure (e.g. no credentials).
        // Preserve its original logical-call accounting.
        start();
        return result;
    }

    boolean definitelyUnsent() { return gateway && !started; }

    boolean debited() { return debited; }

    @Override public void close() {
        if (previous == null) CURRENT.remove();
        else CURRENT.set(previous);
    }
}
