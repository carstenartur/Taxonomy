package com.taxonomy.reformulation;

/** Human-readable markers in editable text. Evidence and API records retain the original enum values. */
public final class DraftMarkers {
    private DraftMarkers() {}

    public static String state(DecisionQuestion.State state, boolean german) {
        if (!german) return state.name();
        return switch (state) {
            case OPEN -> "Offen";
            case ANSWERED -> "Beantwortet";
            case DEFERRED -> "Zurückgestellt";
            case NOT_APPLICABLE -> "Nicht zutreffend";
            case CONFLICT -> "Konflikt";
        };
    }

    /** Do not re-import attributed decisions as author questions after adopting a draft. */
    public static boolean startsDecision(String text) {
        if (!text.startsWith("[")) return false;
        int end = text.indexOf(']');
        if (end < 0 || end + 1 >= text.length() || !Character.isWhitespace(text.charAt(end + 1))) return false;
        String label = text.substring(1, end);
        for (var value : DecisionQuestion.State.values())
            if (label.equals(value.name()) || label.equals(state(value, true))) return true;
        return false;
    }

    public static String provenance(Statement.Provenance provenance, boolean german) {
        if (!german) return provenance.name();
        return switch (provenance) {
            case ORIGINAL -> "Originalanforderung";
            case ADOPTED_SOURCE -> "Übernommene Quelle";
            case CATALOGUE_INSPIRATION -> "Anregung aus dem Katalog";
            case ARCHITECTURE_HYPOTHESIS -> "Architekturhypothese";
            case MODEL_ADDITION -> "Vorschlag des Modells";
            case HUMAN_DECISION -> "Menschliche Entscheidung";
        };
    }
}
