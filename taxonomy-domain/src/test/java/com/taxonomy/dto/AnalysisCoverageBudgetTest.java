package com.taxonomy.dto;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnalysisCoverageBudgetTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void explainsDirectAndRecoveredBudgetFailuresWithoutExposingInternalDetails(boolean recovered) {
        String error = "PromptBudgetExceededException: PROMPT_BUDGET_EXCEEDED: AI target private-model-identity"
                + " cannot accept the requirement within its configured prompt budget";
        String key = "internal-question-fingerprint";
        var coverage = new AnalysisCoverage(Map.of("BP", new AnalysisCoverage.NodeAssessment(
                AnalysisCoverage.State.UNKNOWN, null, null, AnalysisCoverage.Descendants.UNASSESSED,
                recovered ? "FAILED:" + key : "FAILED:" + error)), 0, 1, 1);
        var recovery = recovered ? new AnalysisRecoveryView("internal-run-id", 1, "PAUSED", 0, 1, null,
                List.of(new AnalysisRecoveryView.OpenQuestion(key, List.of("BP"), error, 1, false, false))) : null;

        String german = coverage.assessmentProblem(recovery, AnalysisLanguage.GERMAN);
        String english = coverage.assessmentProblem(recovery, AnalysisLanguage.ENGLISH);

        assertAll(() -> assertTrue(german.contains("Vorlage, Katalogdaten und das Antwortschema")),
                () -> assertTrue(german.contains("für die Ausgabe reservierte Tokenzahl")),
                () -> assertTrue(german.contains("größerem Kontextfenster")),
                () -> assertTrue(english.contains("template, catalogue data and response schema")),
                () -> assertTrue(english.contains("tokens reserved for output")),
                () -> assertTrue(english.contains("larger context window")));
        for (String message : List.of(german, english)) {
            assertTrue(message.contains("BP"));
            assertFalse(message.contains("private-model-identity"));
            assertFalse(message.contains("Exception"));
            assertFalse(message.contains("PROMPT_BUDGET_EXCEEDED"));
            assertFalse(message.contains("internal-"));
        }
    }
}
