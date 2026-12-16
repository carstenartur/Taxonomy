package com.taxonomy.reformulation;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public record ValidationReport(List<Finding> findings) {
    public ValidationReport { findings=List.copyOf(findings); }
    public enum Kind { STRUCTURAL_LOSS, UNMAPPED_SOURCE, CONFLICT, SEMANTIC_REVIEW }
    public record Finding(Kind kind,String code,String message,List<String> statementIds,List<Statement.SourceSpan> sourceSpans) {
        public Finding { statementIds=List.copyOf(statementIds); sourceSpans=List.copyOf(sourceSpans); }
    }

    /** Only unambiguous rejections that are absent from this wording are historical. */
    public static Set<String> rejectedOutsideText(Collection<Statement> statements, String finalText) {
        String normalizedText = normalizedWords(finalText);
        var removed = new HashSet<String>();
        var seen = new HashSet<String>();
        var ambiguous = new HashSet<String>();
        for (var statement : statements) {
            if (!seen.add(statement.id())) ambiguous.add(statement.id());
            if (!"REJECTED".equals(statement.reviewState())) continue;
            String words = normalizedWords(statement.wording());
            if (!words.isBlank() && !normalizedText.contains(words)) removed.add(statement.id());
        }
        removed.removeAll(ambiguous);
        return Set.copyOf(removed);
    }

    private static String normalizedWords(String value) {
        return java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").strip();
    }

    public static boolean historical(Finding finding, Set<String> removed) {
        if (finding.statementIds().isEmpty() || !removed.containsAll(finding.statementIds())) return false;
        return switch (finding.kind()) {
            case SEMANTIC_REVIEW -> Set.of("MODEL_DRAFT_REVIEW", "UNCONFIRMED_ADDITION").contains(finding.code());
            case CONFLICT -> "STATEMENT_TEXT_CONFLICT".equals(finding.code());
            default -> false;
        };
    }
}
