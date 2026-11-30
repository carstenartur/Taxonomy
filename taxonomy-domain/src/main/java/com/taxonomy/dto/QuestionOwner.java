package com.taxonomy.dto;

/** Who can settle an open question. Earlier evidence may have no recorded owner. */
public enum QuestionOwner {
    REQUIREMENT_AUTHOR,
    ARCHITECTURE;

    /** Validate an explicitly supplied field on the provider wire. */
    public static QuestionOwner fromWire(Object value, boolean unresolved) {
        if (!unresolved && value == null) return null;
        if (unresolved && value instanceof String owner) return valueOf(owner);
        throw new IllegalArgumentException("Question owner must be specified only for unresolved evidence");
    }
}
