package com.taxonomy.analysis.reformulation;

import com.taxonomy.reformulation.*;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class GeneratedDraftTextTest {
    private static final String FIRST = "Ausbilder stellen freigegebene Inhalte bereit; Teilnehmer rufen zugeordnete Inhalte ab.";
    private static final String SECOND = "Teilnehmer dürfen nur eigene Bearbeitungsstände sehen.";
    private static final String THIRD = "Operative Systeme werden nicht angebunden.";
    private static final String SOURCE = String.join(" ", FIRST, SECOND, THIRD);

    @Test
    void generatedDraftShowsWholeSourceOnceAndKeepsEveryQuotationAndSummaryAsEvidence() {
        var fixture = fixture(SOURCE);
        var records = List.of(source("source", SOURCE, SOURCE, Statement.EditingOrigin.SOURCE, "ACCEPTED"),
                source("quote-1", FIRST, SOURCE, Statement.EditingOrigin.MODEL, "UNREVIEWED"),
                source("quote-2", FIRST, SOURCE, Statement.EditingOrigin.MODEL, "UNREVIEWED"),
                source("quote-3", SECOND, SOURCE, Statement.EditingOrigin.MODEL, "UNREVIEWED"));
        var decisions = List.of(question("logs", "Wer darf die Protokolle einsehen?", DecisionQuestion.State.OPEN));

        var result = reconcile(fixture, records, decisions, List.of(), List.of());

        assertThat(result.text()).isEqualTo(String.join("\n\n", FIRST, SECOND, THIRD, "[Offen] Wer darf die Protokolle einsehen?"));
        assertThat(result.statements()).containsExactlyElementsOf(records);
        assertThat(result.sections()).anySatisfy(s -> {
            assertThat(s.title()).isEqualTo("Technical taxonomy title");
            assertThat(s.summary()).isEqualTo("Unreviewed roll-up for reviewers");
            assertThat(s.statementIds()).containsExactly("source", "quote-1", "quote-2", "quote-3");
        });
        assertThat(result.questions()).containsExactlyElementsOf(decisions);
        assertThat(result.validation().findings()).noneMatch(f -> f.kind() == ValidationReport.Kind.STRUCTURAL_LOSS);
        var targeted = new FrozenReformulationEngine(null, fixture.json).synthesizeAffected(fixture.baseline(), result,
                List.of(), ReformulationImpact.empty());
        assertThat(targeted.text()).isEqualTo(result.text());
        assertThat(targeted.sections()).isEqualTo(result.sections());
        assertThat(targeted.statements()).isEqualTo(records);
    }

    @Test
    void regeneratedWordingOmitsOnlyHistoricalConflictsOverAbsentRejectedStatements() {
        var rejected = new Statement("gone", "Store device location.", List.of(), Statement.Provenance.MODEL_ADDITION,
                List.of(), List.of(), null, Statement.EditingOrigin.HUMAN, "REJECTED");
        var old = new ValidationReport.Finding(ValidationReport.Kind.CONFLICT, "STATEMENT_TEXT_CONFLICT",
                "The old draft retained the statement.", List.of("gone"), List.of());
        var mixed = new ValidationReport.Finding(ValidationReport.Kind.CONFLICT, "STATEMENT_TEXT_CONFLICT",
                "Another statement remains active.", List.of("gone", "other"), List.of());
        var other = new ValidationReport.Finding(ValidationReport.Kind.CONFLICT, "REJECTED_ADDITION_REINTRODUCED",
                "Review a repeated proposal.", List.of("gone"), List.of());
        var baseline = fixture("Record hours.").baseline();

        var text = GeneratedDraftText.render(baseline, List.of(rejected), List.of(), List.of(), List.of(old, mixed, other));

        assertThat(text).contains(mixed.message(), other.message()).doesNotContain(old.message(), rejected.wording());
        assertThat(GeneratedDraftText.render(fixture("STORE device  location!").baseline(),
                List.of(rejected), List.of(), List.of(), List.of(old))).contains(old.message());
        assertThat(GeneratedDraftText.render(baseline, List.of(rejected, rejected),
                List.of(), List.of(), List.of(old))).contains(old.message());
    }

    @Test
    void draftKeepsHumanApprovedUnreviewedAndConditionalWordingAndDecisionEvidence() {
        var fixture = fixture(SOURCE);
        String shared = "Optional reporting uses the recorded role.";
        var records = List.of(source("source", SOURCE, SOURCE, Statement.EditingOrigin.SOURCE, "UNREVIEWED"),
                source("human-evidence", FIRST, SOURCE, Statement.EditingOrigin.HUMAN, "UNREVIEWED"),
                new Statement("approved", "The duty officer may access the confirmed export.", List.of(), Statement.Provenance.MODEL_ADDITION,
                        List.of("BP"), List.of(), "After written authorization", Statement.EditingOrigin.HUMAN, "ACCEPTED"),
                new Statement("local", shared, List.of(), Statement.Provenance.MODEL_ADDITION,
                        List.of("BP"), List.of("resolved"), "During the local pilot", Statement.EditingOrigin.MODEL, "UNREVIEWED"),
                new Statement("remote", shared, List.of(), Statement.Provenance.MODEL_ADDITION,
                        List.of("AP"), List.of("conflicting"), "During the remote pilot", Statement.EditingOrigin.MODEL, "UNREVIEWED"),
                new Statement("dependent", "Use the selected log role.", List.of(), Statement.Provenance.MODEL_ADDITION,
                        List.of("BP"), List.of("open"), null, Statement.EditingOrigin.MODEL, "UNREVIEWED"),
                new Statement("rejected", "Unrestricted access was rejected.", List.of(), Statement.Provenance.MODEL_ADDITION,
                        List.of(), List.of(), null, Statement.EditingOrigin.HUMAN, "REJECTED"));
        var decisions = List.of(question("resolved", "What is the approved format?", DecisionQuestion.State.ANSWERED),
                question("conflicting", "Which role owns review?", DecisionQuestion.State.CONFLICT),
                question("open", "Who can view the log?", DecisionQuestion.State.OPEN));
        var previous = answer("previous-format", "resolved", "Obsolete format");
        var approved = new DecisionAnswer("approved-format", "resolved", "offer", 1, List.of("PDF"), DecisionQuestion.State.ANSWERED,
                "architect", Instant.EPOCH.plusSeconds(1), "Reviewed correction", null, "CORRECTION", List.of(previous.id()));
        var answers = List.of(previous, approved, answer("owner-1", "conflicting", "Role A"), answer("owner-2", "conflicting", "Role B"));
        var finding = new ValidationReport.Finding(ValidationReport.Kind.CONFLICT, "ROLE_CONFLICT", "The owners disagree.", List.of(), List.of());

        var result = reconcile(fixture, records, decisions, answers, List.of(finding));

        assertThat(result.text()).contains("[Originalanforderung] " + FIRST, "The duty officer may access the confirmed export.",
                "After written authorization", "[Vorschlag des Modells] " + shared, "During the local pilot", "During the remote pilot",
                "[Vorschlag des Modells] Use the selected log role.\nAbhängig von: Who can view the log?",
                "[Beantwortet] What is the approved format? — Fachentscheidung: PDF", "[Konflikt] Which role owns review?",
                "Fachentscheidung: Role A", "Fachentscheidung: Role B", "[Offen] Who can view the log?", "[Konflikt] The owners disagree.")
                .doesNotContain("Unrestricted access was rejected.", "Technical taxonomy title", "Unreviewed roll-up", "Obsolete format");
        assertThat(result.text().split(Pattern.quote(shared), -1)).hasSize(3);
        assertThat(result.statements()).containsExactlyElementsOf(records);
        assertThat(result.questions()).containsExactlyInAnyOrderElementsOf(decisions);
        var targeted = new FrozenReformulationEngine(null, fixture.json).synthesizeAffected(fixture.baseline(), result,
                answers, ReformulationImpact.empty());
        assertThat(targeted.text()).isEqualTo(result.text());
    }

    @Test
    void identicalModelAdditionsShareOneParagraphOnlyForTheSameDecisionAndKeepAllEvidence() {
        var first = question("first", "How are stale readings shown?", DecisionQuestion.State.OPEN);
        var shared = new DecisionQuestion(first.id(), first.key(), first.wording(), first.discoveries(), first.affectedStatementIds(),
                first.answerSchema(), first.prerequisites(), first.dependentQuestionIds(), first.consequences(), first.state(),
                List.of("alias"), List.of(), List.of());
        var independent = question("unrelated", shared.wording(), DecisionQuestion.State.OPEN);
        String wording = "Show stale readings explicitly.";
        var statements = List.of(
                source("source", SOURCE, SOURCE, Statement.EditingOrigin.SOURCE, "ACCEPTED"),
                addition("a", wording, "BP-1060", "first"),
                addition("b", wording, "IP-1102", "alias"),
                addition("c", wording, "CP", "unrelated"));
        var fixture = fixture(SOURCE);
        var result = reconcile(fixture, statements, List.of(shared, independent), List.of(), List.of());
        assertThat(result.text().split(Pattern.quote(wording), -1)).hasSize(3);
        assertThat(result.text()).contains("BP-1060, IP-1102").doesNotContain("IP-1102, CP");
        assertThat(result.statements()).containsExactlyElementsOf(statements);
        assertThat(result.questions()).hasSize(2);
    }

    @Test
    void canonicalDependencySetsIgnoreOrderAndRepeatedAliasesButKeepAmbiguousReferencesSeparate() {
        var a = withAliases(question("a", "Who owns access?", DecisionQuestion.State.OPEN), "old-a", "shared");
        var b = withAliases(question("b", "Who approves the export?", DecisionQuestion.State.OPEN), "shared");
        var groups = List.of(
                addition("both-1", "Same pair", "BP-1", "a", "b"),
                addition("both-2", "Same pair", "IP-2", "b", "old-a"),
                addition("one-1", "Same question", "BP-3", "old-a", "a"),
                addition("one-2", "Same question", "IP-4", "a"),
                addition("ambiguous", "Keep separate", "BP-5", "shared"),
                addition("specific", "Keep separate", "IP-6", "b"));
        var result = GeneratedDraftText.render(fixture(SOURCE).baseline(), groups, List.of(a, b), List.of(), List.of());
        assertThat(result).contains("BP-1, IP-2", "BP-3, IP-4").doesNotContain("BP-5, IP-6");
        assertThat(result.split("Same pair", -1)).hasSize(2);
        assertThat(result.split("Same question", -1)).hasSize(2);
        assertThat(result.split("Keep separate", -1)).hasSize(3);
        var one = result.substring(result.indexOf("Same question"), result.indexOf("Keep separate"));
        assertThat(one.split(Pattern.quote(a.wording()), -1)).hasSize(2);
    }

    @Test
    void interleavedSharedAliasesPreserveHistoryOrderAndEveryMatchingQuestion() {
        var first = question("one", "Who approves?", DecisionQuestion.State.CONFLICT);
        var second = question("two", first.wording(), DecisionQuestion.State.ANSWERED);
        var independent = question("three", first.wording(), DecisionQuestion.State.OPEN);
        var questions = List.of(withAliases(first, "old", "shared", "old", "one"),
                withAliases(second, "shared", "two"), independent);
        var history = List.of(
                answer("a", "old", "withdrawn"),
                answer("b", "shared", "either team"),
                answer("c", "one", "owner"),
                new DecisionAnswer("d", "old", "offer", 2, List.of(), DecisionQuestion.State.ANSWERED,
                        "reviewer", Instant.EPOCH, null, "night shift", "CORRECTION", List.of("a")),
                new DecisionAnswer("e", "shared", "offer", 2, List.of(), DecisionQuestion.State.DEFERRED,
                        "reviewer", Instant.EPOCH, "No value"),
                answer("f", "two", "deputy"),
                answer("g", "missing", "unrelated"));
        var finding = new ValidationReport.Finding(ValidationReport.Kind.CONFLICT, "OWNER", "Still disputed.", List.of(), List.of());
        var baseline = fixture(SOURCE).baseline();

        var text = GeneratedDraftText.render(baseline, List.of(), questions, history, List.of(finding));

        assertThat(text).isEqualTo(String.join("\n\n", GeneratedDraftText.render(baseline, List.of(), List.of(), List.of(), List.of()),
                "[Konflikt] Who approves? — Fachentscheidung: either team — Fachentscheidung: owner — Fachentscheidung: night shift",
                "[Beantwortet] Who approves? — Fachentscheidung: either team — Fachentscheidung: deputy",
                "[Offen] Who approves?",
                "[Konflikt] Still disputed."));
    }

    private static DecisionQuestion withAliases(DecisionQuestion question, String... aliases) {
        return new DecisionQuestion(question.id(), question.key(), question.wording(), question.discoveries(),
                question.affectedStatementIds(), question.answerSchema(), question.prerequisites(), question.dependentQuestionIds(),
                question.consequences(), question.state(), List.of(aliases), question.origins(), question.sourceResolutions());
    }

    private static Statement addition(String id, String wording, String node, String... decisions) {
        return new Statement(id, wording, List.of(), Statement.Provenance.MODEL_ADDITION, List.of(node),
                List.of(decisions), "During the pilot", Statement.EditingOrigin.MODEL, "UNREVIEWED");
    }

    @Test
    void rejectedFullOriginalCannotReturnThroughADuplicateOrATargetedRefresh() {
        var fixture = fixture(SOURCE);
        var records = List.of(source("rejected-source", SOURCE, SOURCE, Statement.EditingOrigin.SOURCE, "REJECTED"),
                source("replayed-source", SOURCE, SOURCE, Statement.EditingOrigin.MODEL, "UNREVIEWED"));
        var decisions = List.of(question("open", "Who can view the log?", DecisionQuestion.State.OPEN));

        var result = reconcile(fixture, records, decisions, List.of(), List.of());

        assertThat(result.text()).isEqualTo("[Offen] Who can view the log?");
        assertThat(result.statements()).containsExactlyElementsOf(records);
        assertThat(result.validation().findings()).anyMatch(f -> f.code().equals("ORIGINAL_NOT_VISIBLE"));
        var legacy = new ReformulationDocument("Legacy text", result.sections(), result.statements(), result.questions(),
                new ValidationReport(List.of()), List.of());
        var targeted = new FrozenReformulationEngine(null, fixture.json).synthesizeAffected(fixture.baseline(), legacy,
                List.of(), ReformulationImpact.empty());
        assertThat(targeted.text()).isEqualTo(result.text());
        assertThat(targeted.validation().findings()).anyMatch(f -> f.code().equals("ORIGINAL_NOT_VISIBLE"));
    }

    @Test
    void formattedSourceAndUnprovedQuotesKeepTheirOriginalWording() {
        String text = "| Role | Limit. Only here. |\n| trainer | read |";
        var fixture = fixture(text);
        var records = List.of(source("source", text, text, Statement.EditingOrigin.SOURCE, "UNREVIEWED"),
                new Statement("unproved", "Only here.", List.of(), Statement.Provenance.ORIGINAL, List.of(), List.of(),
                        null, Statement.EditingOrigin.MODEL, "UNREVIEWED"));

        var result = reconcile(fixture, records, List.of(), List.of(), List.of());

        assertThat(result.text()).isEqualTo(text + "\n\n[Originalanforderung] Only here.");
        assertThat(result.statements()).containsExactlyElementsOf(records);
    }

    @Test
    void paragraphBreaksKeepTitlesAndInitialsWithTheNamedActor() {
        for (String language : List.of("de", "en")) {
            String first = language.equals("de") ? "Die Freigabe liegt bei Prof. Dr. A. Müller."
                    : "The approval belongs to Mrs. T. Morgan.";
            String second = language.equals("de") ? "Der Inhalt bleibt geschützt." : "The material remains protected.";
            var base = fixture(first + " " + second).baseline();
            var selected = new ReformulationBaseline(base.scope(), base.sourceVersionId(), base.originalText(), base.originalTextHash(),
                    base.snapshotId(), base.snapshotPayload(), base.frozenContext(), language, base.algorithmVersion());

            assertThat(GeneratedDraftText.render(selected, List.of(), List.of(), List.of(), List.of()))
                    .isEqualTo(first + "\n\n" + second);
        }
    }

    @Test
    void englishDraftUsesTheOriginalMarkersAndOmitsEmptySupplementaryText() {
        var base = fixture("Adopted text").baseline();
        var english = new ReformulationBaseline(base.scope(), base.sourceVersionId(), base.originalText(),
                base.originalTextHash(), base.snapshotId(), base.snapshotPayload(), base.frozenContext(), "en", base.algorithmVersion());
        var answered = question("log", "Who can see it?", DecisionQuestion.State.ANSWERED);
        var decision = new DecisionAnswer("a", "log", "offer", 1, List.of("Reviewer"), DecisionQuestion.State.ANSWERED,
                "architect", Instant.EPOCH, "Agreed", " ", "ANSWER", List.of());
        assertThat(GeneratedDraftText.render(english, List.of(), List.of(answered), List.of(decision), List.of()))
                .isEqualTo("Adopted text\n\n[ANSWERED] Who can see it? — Human decision: Reviewer");
    }

    private static CrossTaxonomyReconciliationTest fixture(String source) {
        var fixture = new CrossTaxonomyReconciliationTest();
        fixture.originalOverride = source;
        return fixture;
    }

    private static ReformulationDocument reconcile(CrossTaxonomyReconciliationTest fixture, List<Statement> statements,
            List<DecisionQuestion> questions, List<DecisionAnswer> answers, List<ValidationReport.Finding> findings) {
        var section = new Section("BP", "BP", "Technical taxonomy title", "Unreviewed roll-up for reviewers", List.of(),
                statements.stream().map(Statement::id).toList(), questions.stream().map(DecisionQuestion::id).toList());
        var phaseA = new ReformulationDocument("Archived phase A body", List.of(section), statements, questions,
                new ValidationReport(findings), List.of());
        return fixture.reconciler().reconcile(fixture.baseline(), phaseA, answers, questions);
    }

    private static Statement source(String id, String wording, String full, Statement.EditingOrigin origin, String state) {
        int start = full.indexOf(wording);
        return new Statement(id, wording, List.of(new Statement.SourceSpan(start, start + wording.length(), wording)),
                Statement.Provenance.ORIGINAL, List.of("BP"), List.of(), null, origin, state);
    }

    private static DecisionQuestion question(String id, String wording, DecisionQuestion.State state) {
        return new DecisionQuestion(id, new DecisionQuestion.Key(id, "wording", "BP"), wording, List.of(), List.of(),
                new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.TEXT, List.of(), null, null, null),
                List.of(), List.of(), "A genuine decision", state);
    }

    private static DecisionAnswer answer(String id, String question, String value) {
        return new DecisionAnswer(id, question, "offer", 1, List.of(value), DecisionQuestion.State.ANSWERED,
                "architect", Instant.EPOCH, "Reviewed reason");
    }
}
