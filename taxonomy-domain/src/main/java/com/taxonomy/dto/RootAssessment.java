package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A root decision distinguishes supported relevance from an unanswered requirement question. */
public record RootAssessment(Status status, Double score, String reason, String question,
        @JsonInclude(JsonInclude.Include.NON_NULL) QuestionOwner questionOwner) {
    public enum Status { RELEVANT, IRRELEVANT, UNRESOLVED }

    public RootAssessment(Status status, Double score, String reason, String question) {
        this(status, score, reason, question, null);
    }

    public RootAssessment {
        if (status == null || reason == null || reason.isBlank() || reason.length() > 2000)
            throw new IllegalArgumentException("A root assessment requires a status and a bounded nonempty reason");
        reason = reason.strip();
        question = question == null ? "" : question.strip();
        if (question.length() > 1000)
            throw new IllegalArgumentException("A root clarification question must not exceed 1000 characters");
        boolean valid = switch (status) {
            case RELEVANT -> score != null && AnalysisPercentages.valid(score) && score > 0 && question.isEmpty();
            case IRRELEVANT -> score != null && score == 0 && question.isEmpty();
            case UNRESOLVED -> score == null && !question.isEmpty();
        };
        if (!valid) throw new IllegalArgumentException("Root assessment status, score and question disagree");
        if (questionOwner != null && status != Status.UNRESOLVED)
            throw new IllegalArgumentException("Only an unresolved root has a question owner");
    }

    public boolean unresolved() { return status == Status.UNRESOLVED; }

    public AnalysisCoverage.Diagnostic coverageDiagnostic() {
        if (!unresolved()) throw new IllegalStateException("Only an unresolved root has a clarification diagnostic");
        return new AnalysisCoverage.Diagnostic(AnalysisCoverage.CLARIFICATION + reason + " " + question, questionOwner);
    }
}
