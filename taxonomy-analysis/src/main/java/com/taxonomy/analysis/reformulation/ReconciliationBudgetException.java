package com.taxonomy.analysis.reformulation;

import com.taxonomy.reformulation.ReconciliationBudgetFailure;

/** The category remains stable for existing clients. Only the closed diagnostic is persisted. */
public final class ReconciliationBudgetException extends IllegalStateException {
    private final ReconciliationBudgetFailure detail;

    ReconciliationBudgetException(ReconciliationBudgetFailure detail) {
        super("INPUT_TOO_LARGE_FOR_PROVIDER: " + detail.reason());
        this.detail = detail;
    }

    public ReconciliationBudgetFailure detail() { return detail; }
}
