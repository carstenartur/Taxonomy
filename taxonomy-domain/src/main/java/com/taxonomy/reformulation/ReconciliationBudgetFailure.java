package com.taxonomy.reformulation;

import java.util.Objects;

/** Persistable, content-free reason for a bounded round failing before dispatch. Item ordinals start at one. */
public record ReconciliationBudgetFailure(Reason reason, Scope scope, ItemKind itemKind, int itemOrdinal,
        Envelope envelope, int admittedViews, int maxViews) {
    public enum Reason { MINIMUM_ENVELOPE, DEPENDENCY_CLOSURE, ARCHIVE_ENTRY, VIEW_LIMIT }
    public enum Scope { DETAIL, ARCHIVE }
    public enum ItemKind { NONE, SECTION, STATEMENT, QUESTION, EDGE, ANSWER, ARCHIVE_ENTRY }

    public record Envelope(int codePoints, int maxCodePoints, int utf8Bytes, int maxUtf8Bytes,
            int estimatedTokens, int maxEstimatedTokens) {
        public Envelope {
            if (codePoints < 0 || maxCodePoints < 0 || utf8Bytes < 0 || maxUtf8Bytes < 0
                    || estimatedTokens < 0 || maxEstimatedTokens < 0
                    || codePoints <= maxCodePoints && utf8Bytes <= maxUtf8Bytes && estimatedTokens <= maxEstimatedTokens)
                throw new IllegalArgumentException("Expected a rejected prompt budget");
        }
    }

    public ReconciliationBudgetFailure {
        Objects.requireNonNull(reason);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(itemKind);
        if (itemOrdinal < 0 || (itemKind == ItemKind.NONE) != (itemOrdinal == 0))
            throw new IllegalArgumentException("Invalid bounded item ordinal");
        if (reason == Reason.VIEW_LIMIT) {
            if (envelope != null || maxViews < 1 || admittedViews <= maxViews)
                throw new IllegalArgumentException("Invalid bounded view count");
        } else if (envelope == null || admittedViews != 0 || maxViews != 0)
            throw new IllegalArgumentException("Missing rejected envelope");
    }
}
