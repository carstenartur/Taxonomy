package com.taxonomy.analysis.service;

/** Read-only runtime settings; callers capture grouped settings before admitting work. */
@FunctionalInterface
public interface AnalysisRuntimeSettings {
    int getInt(String key, int defaultValue);
    /** Persisted settings history. Unversioned configurations cannot prove a previous run had no intervening edits. */
    default String historyRevision() { return null; }
    default String getString(String key, String defaultValue) { return defaultValue; }
    default boolean getBoolean(String key, boolean defaultValue) { return defaultValue; }

    /** Mutable adapters override this to return one immutable committed version. */
    default AnalysisRuntimeSettings snapshot() { return this; }
}
