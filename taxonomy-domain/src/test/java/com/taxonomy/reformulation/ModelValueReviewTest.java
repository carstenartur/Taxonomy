package com.taxonomy.reformulation;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ModelValueReviewTest {
    private static final ValidationReport EMPTY = new ValidationReport(List.of());

    @Test void linksOnlyTheNewMeasurementToTheModelStatement() {
        var statement = model("Am Pegel wurden 610 cm gemessen. Der Vorschlag ergänzt 750 cm.");
        var report = check("Am Pegel wurden 610 cm gemessen.", statement, List.of(), List.of());
        var warning = assertSingleWarning(report, "750 cm");
        assertEquals(List.of(statement.id()), warning.statementIds());
        assertEquals(ValidationReport.Kind.SEMANTIC_REVIEW, warning.kind());
        assertTrue(warning.sourceSpans().isEmpty());
    }

    @Test void anActiveNumericAnswerSupportsItsUnitAndCorrectionsReplaceOldAnswers() {
        var statement = model("Maximal 750 cm.");
        var q = new DecisionQuestion("limit", new DecisionQuestion.Key("x","limit","global"), "Maximaler Wert?",
                List.of(), List.of(statement.id()), new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.NUMBER,
                        List.of(),"cm",null,null), List.of(), List.of(), null, DecisionQuestion.State.ANSWERED);
        var accepted = new DecisionAnswer("a",q.id(),"p",2,List.of("750"),DecisionQuestion.State.ANSWERED,
                "reviewer", Instant.EPOCH, "accepted");
        var report = check("610 cm",statement,List.of(q),List.of());
        assertTrue(ModelValueReview.update(report,"610 cm",statement.wording(),List.of(statement),
                List.of(q),List.of(accepted)).findings().isEmpty());
        var correction = new DecisionAnswer("b",q.id(),"p",3,List.of("740"),DecisionQuestion.State.ANSWERED,
                "reviewer", Instant.EPOCH, "previous 750 cm corrected",null,"ANSWER",List.of(accepted.id()));
        assertSingleWarning(check("610 cm",statement,List.of(q),List.of(accepted,correction)),"750 cm");
    }

    @Test void comparesSafeDateTimeAndNumberSpellingsWithoutGuessingAtAmbiguity() {
        String original = "18.9.2024 um 9:15, 6,50 cm, 65\u00a0%, 1,000 m, 7 Tage.";
        var statement = model("2024-09-18 09:15, 6.5\u202fcm, 65 %, 7 days, BP-1000, 1.000 m, 11:30, 73 %.");
        assertSingleWarning(check(original,statement,List.of(),List.of()),"1.000 m · 11:30 · 73 %");
    }

    @Test void rejectedAndHumanWordingAndRemovedDraftValuesAreExcluded() {
        var rejected = new Statement("r","7 kg",List.of(),Statement.Provenance.MODEL_ADDITION,List.of(),List.of(),null,
                Statement.EditingOrigin.MODEL,"REJECTED");
        var human = new Statement("h","8 kg",List.of(),Statement.Provenance.HUMAN_DECISION,List.of(),List.of(),null,
                Statement.EditingOrigin.HUMAN,"UNREVIEWED");
        var oldModelStatement = model("9 kg");
        assertTrue(ModelValueReview.update(EMPTY,"", "7 kg, 8 kg", List.of(rejected,human,oldModelStatement),
                List.of(),List.of()).findings().isEmpty());
    }

    private static ValidationReport check(String source, Statement statement, List<DecisionQuestion> questions,
                                          List<DecisionAnswer> answers) {
        return ModelValueReview.update(EMPTY, source, statement.wording(), List.of(statement), questions, answers);
    }

    private static ValidationReport.Finding assertSingleWarning(ValidationReport report, String values) {
        assertEquals(1, report.findings().size());
        var finding = report.findings().getFirst();
        assertEquals(ModelValueReview.CODE, finding.code());
        assertEquals(values, finding.message());
        return finding;
    }

    private static Statement model(String text) {
        return new Statement("model-1",text,List.of(),Statement.Provenance.MODEL_ADDITION,List.of(),List.of(),null,
                Statement.EditingOrigin.MODEL,"UNREVIEWED");
    }
}
