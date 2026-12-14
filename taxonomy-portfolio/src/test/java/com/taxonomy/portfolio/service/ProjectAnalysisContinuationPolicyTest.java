package com.taxonomy.portfolio.service;

import com.taxonomy.dto.AnalysisRecoveryView;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.RelationSearchReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.List;
import java.util.Map;

import static com.taxonomy.dto.RelationSearchModel.*;
import static org.assertj.core.api.Assertions.assertThat;

class ProjectAnalysisContinuationPolicyTest {
    @ParameterizedTest
    @ValueSource(strings = {"CALL_BUDGET", "SOURCE_LIMIT", "WORK_LIMIT"})
    void executionLimitsPermitOneExplicitFurtherCycle(String limit) {
        assertThat(ProjectAnalysisContinuationService.budgetProblem(partial(limit))).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PAUSED", "CANCELLED", "COMPLETED_WITH_GAPS", "COMPLETED", "RUNNING"})
    void anotherRecoveryStateIsNotAnExecutionBudgetDecision(String state) {
        var analysis = partial("CALL_BUDGET");
        analysis.setRecovery(new AnalysisRecoveryView("run", 12, state, 8, 9, null, List.of()));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"OUTCOME_UNCERTAIN: timed out", "RELATION_UNRESOLVED:", "LEFT_OPEN", "FAILED"})
    void failedOrUnassessedQuestionsAreNeverRetriedOrSkippedByABudgetAction(String error) {
        var analysis = partial("CALL_BUDGET");
        analysis.setRecovery(new AnalysisRecoveryView("run", 12, "STOPPED", 8, 9, null,
                List.of(new AnalysisRecoveryView.OpenQuestion("question", List.of("BP-1"), error, 1,
                        error.equals("LEFT_OPEN"), error.startsWith("OUTCOME_UNCERTAIN")))));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNotNull();
    }

    @Test
    void acceptedRelationClarificationMayRemainOpenWhileIndependentBudgetWorkAdvances() {
        var analysis = partial("CALL_BUDGET");
        var question = new AnalysisRecoveryView.OpenQuestion("Rquestion", List.of("IP-1"),
                "RELATION_UNRESOLVED: IP-1: Which retention policy?", 1, false, false);
        analysis.setRecovery(new AnalysisRecoveryView("run", 12, "STOPPED", 8, 9, null, List.of(question)));
        var report = analysis.getRelationSearchReport();
        analysis.setRelationSearchReport(new RelationSearchReport(1, "0".repeat(64), "reference", List.of(),
                new Result(List.of(), List.of(new Unfinished("BP-1", "CONSUMES", Direction.OUTGOING,
                        List.of("IP-1"), "UNRESOLVED", "Which retention policy?")), List.of(), 3, 0, 0),
                3, 24, 0, report.warnings(), ""));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNull();

        // An open semantic question grants no additional calls when budget work is finished.
        var complete = analysis.getRelationSearchReport();
        analysis.setRelationSearchReport(new RelationSearchReport(1, "0".repeat(64), "reference", List.of(),
                complete.result(), 3, 24, 0, List.of(), ""));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).contains("No resumable execution budget");
    }

    @ParameterizedTest
    @ValueSource(strings = {"source", "unfinished", "warning"})
    void functionalClarificationCannotAuthorizeUnjournaledRelationQuestions(String form) {
        var analysis = partial("CALL_BUDGET");
        String original = "Title.";
        String sourceHash = com.taxonomy.identity.StableIdentityHash.sha256(original);
        var span = new com.taxonomy.reformulation.Statement.SourceSpan(0, original.length(), original);
        analysis.setFunctionalDesign(new com.taxonomy.dto.FunctionalDesign(sourceHash,
                com.taxonomy.dto.FunctionalDesign.Status.PARTIAL, List.of(), List.of(),
                List.of("Passage 1: Which details define this title?"), List.of(span),
                List.of(new com.taxonomy.dto.FunctionalDesign.Clarification(span, "Which details define this title?"))));
        analysis.setRecovery(new AnalysisRecoveryView("run", 12, "STOPPED", 8, 9, null, List.of(
                new AnalysisRecoveryView.OpenQuestion("F" + "a".repeat(63), List.of(),
                        "FUNCTIONAL_DESIGN_UNRESOLVED: No source passage has an accepted functional assessment", 1, false, false))));
        var previous = analysis.getRelationSearchReport();
        analysis.setRelationSearchReport(new RelationSearchReport(previous.schemaVersion(), sourceHash, previous.policy(),
                List.of(), previous.result(), previous.totalCalls(), previous.maxCalls(), previous.durationMillis(), previous.warnings(), previous.stopReason()));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).as("The F-only budget candidate remains eligible for its strict live journal check").isNull();

        var source = new Node("BP-1", "BP", "Process", "Existing evidence read", false);
        String question = "Which retention policy applies?";
        var sources = "unfinished".equals(form) ? List.<SourceAssessment>of()
                : List.of(new SourceAssessment(source, List.of(), "Open relation choice", question));
        var result = "unfinished".equals(form) ? new Result(List.of(), List.of(new Unfinished("BP-1", "CONSUMES",
                Direction.OUTGOING, List.of("IP-1"), "UNRESOLVED", question)), List.of(), 3, 0, 0) : previous.result();
        var warnings = new java.util.ArrayList<>(previous.warnings());
        if ("warning".equals(form)) warnings.add("SOURCE_UNRESOLVED BP-1: " + question);
        analysis.setRelationSearchReport(new RelationSearchReport(previous.schemaVersion(), sourceHash, previous.policy(),
                sources, result, previous.totalCalls(), previous.maxCalls(), previous.durationMillis(), warnings, previous.stopReason()));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).contains("unaccepted evidence");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CANCELLED", "TIME_LIMIT", "MEMORY_PRESSURE", "AWAITING_DECISION"})
    void cooperativeStopCannotBeHiddenByAnEarlierSourceBudget(String stop) {
        var analysis = partial("SOURCE_LIMIT");
        analysis.setErrorMessage(stop + ": analysis stopped");
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"RELATION_SEARCH_PARTIAL: 1/12 evaluation attempts", "MEMORY_PRESSURE: completed evidence retained"})
    void currentAndHistoricalMemoryStopsExplainRecoveryEvenWithAnEarlierBudgetWarning(String diagnostic) {
        var analysis = partial("SOURCE_LIMIT");
        analysis.setErrorMessage(diagnostic);
        var report = analysis.getRelationSearchReport();
        analysis.setRelationSearchReport(new RelationSearchReport(1, "0".repeat(64), "reference", List.of(),
                report.result(), 1, 12, 0, report.warnings(), "MEMORY_PRESSURE: completed evidence retained"));
        var previous = LocaleContextHolder.getLocaleContext();
        try {
            LocaleContextHolder.setLocale(java.util.Locale.ENGLISH);
            assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).startsWith("MEMORY_PRESSURE:")
                    .contains("journal", "server memory", "snapshot");
            LocaleContextHolder.setLocale(java.util.Locale.GERMAN);
            assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).startsWith("MEMORY_PRESSURE:")
                    .contains("Fragenjournal", "Entlastung des Servers", "Teilstands");
        } finally {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void cumulativeCountersTakePrecedenceOverSliceLimitsForCurrentAndHistoricalSnapshots(boolean progressOnly) {
        var analysis = partial("SOURCE_LIMIT");
        var report = analysis.getRelationSearchReport();
        var progress = new com.taxonomy.dto.RelationSearchProgress(44, 31, 88, 56, 5, 27, 12, 12, 1,
                com.taxonomy.dto.RelationSearchProgress.Step.PAUSED, null, List.of());
        for (int spent : List.of(12, 48, 50)) {
            var usage = new com.taxonomy.dto.RelationSearchBudget(12, 48, 12, spent, false, 1, 12, 4096, 12);
            analysis.setRelationSearchReport(new RelationSearchReport(1, "0".repeat(64), "reference", List.of(),
                    report.result(), 12, 12, 0, report.warnings(), "", progress.withBudget(usage), List.of(),
                    progressOnly ? null : usage));
            String decision = ProjectAnalysisContinuationService.budgetProblem(analysis);
            if (spent < 48) assertThat(decision).isNull();
            else assertThat(decision).startsWith("TOTAL_CALL_BUDGET: " + spent + "/48");
        }
        var previous = LocaleContextHolder.getLocaleContext();
        try {
            LocaleContextHolder.setLocale(java.util.Locale.GERMAN);
            assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).contains("50/48", "Gesamtbudget");
            LocaleContextHolder.setLocale(java.util.Locale.ENGLISH);
            assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).contains("50/48", "total budget");
        } finally {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }

    @Test
    void zeroStartBudgetExplainsTheRequiredSettingInGermanAndEnglish() {
        var previous = LocaleContextHolder.getLocaleContext();
        try {
            LocaleContextHolder.setLocale(java.util.Locale.GERMAN);
            assertThat(com.taxonomy.analysis.recovery.AnalysisContinuationService.relationFundingProblem(0, 0, 48))
                    .startsWith("CALL_BUDGET:").contains("Startbudget", "Servereinstellungen");
            LocaleContextHolder.setLocale(java.util.Locale.ENGLISH);
            assertThat(com.taxonomy.analysis.recovery.AnalysisContinuationService.relationFundingProblem(0, 0, 48))
                    .startsWith("CALL_BUDGET:").contains("initial budget", "Server settings");
        } finally {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }

    @Test
    void projectionFailureAlongsideABudgetStopRemainsASeparatePartialCause() {
        var analysis = partial("CALL_BUDGET");
        analysis.setWarnings(List.of("ARCHITECTURE_VIEW_INCOMPLETE: retained evidence"));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNotNull();
    }

    @Test
    void recordedRunTimeLimitMayResumeIndependentWorkWithoutResolvingAcceptedQuestions() {
        var analysis = timedPartial();
        var recovery = analysis.getRecovery();
        var report = analysis.getRelationSearchReport();
        var warnings = analysis.getWarnings();

        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNull();
        assertThat(analysis.getStatus()).isEqualTo("PARTIAL");
        assertThat(analysis.getRecovery()).isSameAs(recovery);
        assertThat(analysis.getRecovery().openQuestions()).hasSize(1);
        assertThat(analysis.getRelationSearchReport()).isSameAs(report);
        assertThat(report.result().unfinished()).extracting(Unfinished::reason)
                .containsExactly("UNRESOLVED", "INTERRUPTED");
        assertThat(analysis.getWarnings()).isSameAs(warnings);

        var exhausted = new com.taxonomy.dto.RelationSearchBudget(24, 90, 90, 90, false, 1, 128, 4096, 128);
        analysis.setRelationSearchReport(report.withBudget(exhausted));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).startsWith("TOTAL_CALL_BUDGET: 90/90");
    }

    @ParameterizedTest
    @ValueSource(strings = {"RELATION_SEARCH_STOPPED: HttpTimeoutException", "CANCELLED: user request",
            "MEMORY_PRESSURE: memory guard", "AWAITING_DECISION: provider outcome"})
    void anotherFailureCannotBorrowTheRecordedRunTimeLimit(String failure) {
        var analysis = timedPartial();
        analysis.setErrorMessage(failure);
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ARCHITECTURE_VIEW_INCOMPLETE: retained evidence", "RELATION_EVALUATION_FAILED: provider timeout",
            "CANCELLED: user request", "MEMORY_PRESSURE: memory guard"})
    void timeBudgetCannotBypassAnotherRecordedFailure(String warning) {
        var analysis = timedPartial();
        analysis.setWarnings(List.of(warning));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"OUTCOME_UNCERTAIN: timed out", "RELATION_FAILURE: HttpTimeoutException", "RELATION_UNRESOLVED:"})
    void timeBudgetCannotRetryAnUnacceptedProviderQuestion(String failure) {
        var analysis = timedPartial();
        analysis.setRecovery(new AnalysisRecoveryView("run", 12, "STOPPED", 8, 9, null,
                List.of(new AnalysisRecoveryView.OpenQuestion("Rquestion", List.of("IP-1"), failure, 1,
                        false, failure.startsWith("OUTCOME_UNCERTAIN:")))));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNotNull();
    }

    @Test
    void timeLimitWithNoDeferredWorkOrWithAnInterruptedQuestionGrantsNoFurtherCycle() {
        for (String question : List.of("", "Did the provider finish this request?")) {
            var analysis = timedPartial();
            var report = analysis.getRelationSearchReport();
            var unfinished = question.isEmpty() ? List.<Unfinished>of() : List.of(new Unfinished(
                    "BP-1", "CONSUMES", Direction.OUTGOING, List.of("IP-1"), "INTERRUPTED", question));
            analysis.setRelationSearchReport(new RelationSearchReport(report.schemaVersion(), report.originalSha256(),
                    report.policy(), report.sources(), new Result(List.of(), unfinished, List.of(), 3, 0, 0),
                    report.totalCalls(), report.maxCalls(), report.durationMillis(), report.warnings(), report.stopReason()));
            assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNotNull();
        }
    }

    @Test
    void preparedScopeGapDoesNotPreventIndependentBudgetWorkOrEraseAcceptedQuestions() {
        var analysis = partial("CALL_BUDGET");
        var question = new AnalysisRecoveryView.OpenQuestion("Rquestion", List.of("CR-1066"),
                "RELATION_UNRESOLVED: CR-1066: Which storage architecture?", 1, false, false);
        var recovery = new AnalysisRecoveryView("run", 12, "STOPPED", 8, 9, null, List.of(question));
        analysis.setRecovery(recovery);
        var source = new Node("CR-1004", "CR", "Archiving", "Archiving service", false);
        var openSource = new Node("CR-1066", "CR", "Object storage", "Storage service", false);
        var subset = "PREPARED_ROUTE_SUBSET CR-1004 OUTGOING SUPPORTS BR: unassessed candidates [BR-1276, BR-1071]";
        var warnings = List.of("CALL_BUDGET: independent work remains unassessed", subset,
                "SOURCE_UNRESOLVED CR-1066: Which storage architecture?");
        var report = new RelationSearchReport(1, "0".repeat(64), "reference",
                List.of(new SourceAssessment(source, List.of(), "Retained source", ""),
                        new SourceAssessment(openSource, List.of(), "Storage choice is open", "Which storage architecture?")),
                analysis.getRelationSearchReport().result(), 3, 24, 0, warnings, "");
        analysis.setRelationSearchReport(report);

        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNull();
        assertThat(analysis.getStatus()).isEqualTo("PARTIAL");
        assertThat(analysis.getRecovery()).isSameAs(recovery);
        assertThat(analysis.getRelationSearchReport()).isSameAs(report);
        assertThat(analysis.getRelationSearchReport().warnings()).containsExactlyElementsOf(warnings);

        // A historical omitted scope remains open; it grants no calls after real budget work ends.
        analysis.setRelationSearchReport(new RelationSearchReport(1, "0".repeat(64), "reference", report.sources(),
                report.result(), 3, 24, 0, warnings.subList(1, warnings.size()), ""));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).contains("No resumable execution budget");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "PREPARED_ROUTE_SUBSET UNKNOWN OUTGOING SUPPORTS BR: unassessed candidates [BR-1276]",
            "PREPARED_ROUTE_SUBSET CR-1004 OUTGOING SUPPORTS BR: provider response invalid",
            "PREPARED_ROUTE_SUBSET CR-1004 SIDEWAYS SUPPORTS BR: unassessed candidates [BR-1276]",
            "PREPARED_ROUTE_SUBSET CR-1004 OUTGOING SUPPORTS BR: unassessed candidates []",
            "INVALID_SOURCE_RESPONSE [CR-1004]: unsupported duty"
    })
    void onlyRecordedPreparedScopeDiagnosticsCanCoexistWithABudgetDecision(String warning) {
        var analysis = partial("CALL_BUDGET");
        var source = new Node("CR-1004", "CR", "Archiving", "Archiving service", false);
        var report = analysis.getRelationSearchReport();
        analysis.setRelationSearchReport(new RelationSearchReport(1, "0".repeat(64), "reference",
                List.of(new SourceAssessment(source, List.of(), "", "")), report.result(), 3, 24, 0,
                List.of(report.warnings().getFirst(), warning), ""));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).contains("unaccepted evidence");
    }

    @Test
    void anUnjournaledSourceQuestionCannotBeHiddenByAnotherPendingSource() {
        var analysis = partial("SOURCE_LIMIT");
        var source = new Node("BP-1", "BP", "Process", "Existing evidence read", false);
        var report = analysis.getRelationSearchReport();
        analysis.setRelationSearchReport(new RelationSearchReport(1, "0".repeat(64), "reference",
                List.of(new SourceAssessment(source, List.of(), "The role is ambiguous", "Which archive?")),
                report.result(), 3, 24, 0, report.warnings(), ""));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNotNull();
    }

    @Test
    void aLegacySourceWithoutANodeOnlyBlocksWhenItHasAnUnacceptedQuestion() {
        var analysis = partial("SOURCE_LIMIT");
        var report = analysis.getRelationSearchReport();
        analysis.setRelationSearchReport(new RelationSearchReport(1, "0".repeat(64), "reference",
                List.of(new SourceAssessment(null, List.of(), "", null)),
                report.result(), 3, 24, 0, report.warnings(), ""));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).isNull();

        analysis.setRelationSearchReport(new RelationSearchReport(1, "0".repeat(64), "reference",
                List.of(new SourceAssessment(null, List.of(), "", "Which archive?")),
                report.result(), 3, 24, 0, report.warnings(), ""));
        assertThat(ProjectAnalysisContinuationService.budgetProblem(analysis)).contains("unaccepted evidence");
    }

    private AnalysisResult partial(String limit) {
        var analysis = new AnalysisResult(Map.of("BP-1", 0.5), List.of()); analysis.setStatus("PARTIAL");
        analysis.setErrorMessage("RELATION_SEARCH_PARTIAL: pending tasks");
        analysis.setRecovery(new AnalysisRecoveryView("run", 12, "STOPPED", 8, 9, null, List.of()));
        analysis.setRelationSearchReport(new RelationSearchReport(1, "0".repeat(64), "reference", List.of(),
                new Result(List.of(), List.of(), List.of(), 3, 0, 0), 3, 24, 0,
                List.of(limit + ": independent work remains unassessed"), ""));
        return analysis;
    }

    private AnalysisResult timedPartial() {
        String stop = "TIME_LIMIT: completed evidence retained; no further model evaluations.";
        var analysis = partial("CALL_BUDGET");
        analysis.setErrorMessage(stop);
        analysis.setWarnings(List.of("RELATION_SEARCH_PARTIAL: 90/4096 evaluation attempts. " + stop, stop));
        var question = new AnalysisRecoveryView.OpenQuestion("Rquestion", List.of("IP-1"),
                "RELATION_UNRESOLVED: IP-1: Which retention policy?", 1, false, false);
        analysis.setRecovery(new AnalysisRecoveryView("run", 12, "STOPPED", 8, 9, null, List.of(question)));
        analysis.setRelationSearchReport(new RelationSearchReport(2,
                com.taxonomy.identity.StableIdentityHash.sha256("Read evidence."), "reference", List.of(),
                new Result(List.of(), List.of(
                        new Unfinished("BP-1", "CONSUMES", Direction.OUTGOING, List.of("IP-1"), "UNRESOLVED", "Which retention policy?"),
                        new Unfinished("BP-2", "CONSUMES", Direction.OUTGOING, List.of("IP-2"), "INTERRUPTED", "")),
                        List.of(), 90, 0, 0), 90, 4096, 0, List.of(), stop));
        return analysis;
    }
}
