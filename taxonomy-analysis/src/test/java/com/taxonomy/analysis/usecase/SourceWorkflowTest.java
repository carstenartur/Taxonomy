package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.FunctionalDesign.Origin;
import com.taxonomy.dto.FunctionalDesign.Step;
import com.taxonomy.dto.RequirementDuty.Kind;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class SourceWorkflowTest {
    private static final String CHAT = "Two authorised team members must exchange instant messages.";

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "GERMAN|Eine berechtigte Nutzerin muss die Sitzung starten, ohne den Altbestand zu laden.|Sitzung|3",
            "ENGLISH|An authorized user shall open a new session, without a network connection.|session|3",
            "GERMAN|Zwei berechtigte Mitglieder müssen im Lesesaal Chatnachrichten austauschen.|Chatnachrichten|4",
            "ENGLISH|Two authorised team members must exchange instant messages.|messages|4",
            "GERMAN|Zwei berechtigte Personen müssen das Vertragsdokument lesen und eine gemeinsame Änderung speichern.|Vertragsdokument|3",
            "ENGLISH|Two authorized users must read the signed document and save a joint edit.|document|3"})
    void proposesRolesWithoutAssigningThemOrClaimingOrder(AnalysisLanguage language, String text, String object, int count) {
        var design = FunctionalDesignAnalysis.preview(text, language, List.of());
        assertThat(design).isNotNull();
        assertThat(design.matches(text)).isTrue();
        assertThat(design.fullyAssessed(text)).isFalse();
        assertThat(design.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
        assertThat(design.steps()).hasSize(count).allSatisfy(step -> {
            assertThat(step.derivation().origin()).isEqualTo(Origin.PATTERN);
            assertThat(step.kind()).isEqualTo(Kind.FUNCTION);
            assertThat(step.actor()).isEmpty();
            assertThat(step.role()).isNotBlank();
            assertThat(step.object()).isEqualTo(object);
            assertThat(step.follows()).isNull();
            assertThat(step.condition()).isEqualTo(text.contains(", ") ? text.substring(text.indexOf(", ") + 2) : "");
        });
        assertThat(design.steps()).extracting(Step::action).doesNotHaveDuplicates();
        assertThat(design.transfers()).isEmpty();
        assertThat(design.reviewQuestions()).singleElement().satisfies(review -> {
            assertThat(review.source().exactText()).isEqualTo(text);
            assertThat(review.question()).startsWith(language == AnalysisLanguage.GERMAN ? "Wer " : "Who ").endsWith("?");
        });
        assertThat(design.clarifications()).isEmpty();
        var json = JsonMapper.builder().build();
        assertThat(json.readValue(json.writeValueAsBytes(design), FunctionalDesign.class)).isEqualTo(design);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Die Leitung muss Zugriffskontrolle für Fotos und Karten vorsehen; ein unberechtigter Gast darf beide nicht lesen oder löschen.",
            "The library must check access to photos and maps; an unauthorised guest must not read or delete them."})
    void prohibitionRemainsNegativeForEveryObjectAndOperation(String text) {
        var design = FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of());
        assertThat(design.steps()).hasSize(4).allSatisfy(step -> {
            assertThat(step.actor()).isNotBlank();
            assertThat(step.kind()).isEqualTo(Kind.PROHIBITION);
            assertThat(step.pattern()).isTrue();
        });
        assertThat(design.steps()).extracting(Step::object, Step::action).doesNotHaveDuplicates();
        assertThat(design.transfers()).isEmpty();
        assertThat(design.reviewQuestions()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Two authorized users must never exchange messages.",
            "Two authorized users must exchange messages without replying.",
            "An authorised person must start a session without checking eligibility.",
            "Zwei berechtigte Personen müssen das Dokument lesen und eine gemeinsame Änderung speichern, ohne es erneut zu öffnen.",
            "Two authorized users must prevent others from exchanging messages.",
            "Two authorized users must prevent others who exchange messages.",
            "Two authorized users must log requests to exchange messages.",
            "Two authorized users must exchange messages or call.",
            "Two authorized users must exchange messages; the recipient must not reply.",
            "Two authorised users must read a document and save a joint edit of the map.",
            "An authorised user must start a session if permitted.",
            "The specification must describe how an authorized user must start a session.",
            "Two authorized staff must read a document and save another document.",
            "The library must check access to maps or photos; an unauthorized user must not read them.",
            "Zwei berechtigte Personen müssen keine Nachrichten austauschen.",
            "Muss eine berechtigte Person eine Sitzung beginnen?",
            "Zwei berechtigte Nutzer müssen das Dokument lesen und den Plan speichern."})
    void ambiguousOrUnrelatedClausesDoNotBecomeActions(String text) {
        assertThat(FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of())).isNull();
    }

    @Test void questionsRetainTheirOwnSourceAndNeverConsumeTheModelReview() {
        String text = "Unrelated sentence.\n" + CHAT + "\n" + CHAT;
        var calls = new ArrayList<String>();
        var draft = FunctionalDesignAnalysis.propose(text, Locale.ENGLISH, null, prompt -> {
            calls.add(prompt);
            return "";
        });
        assertThat(calls).singleElement().asString().contains("PATTERN", "Send message", "S9");
        assertThat(draft.steps()).hasSize(8).extracting(Step::id).doesNotHaveDuplicates();
        assertThat(draft.reviewQuestions()).extracting(c -> c.source().start()).containsExactly(text.indexOf(CHAT), text.lastIndexOf(CHAT));
        assertThat(draft.unassessedSources()).hasSize(3);
        var historical = new FunctionalDesign(draft.sourceSha256(), draft.status(), draft.steps(), draft.transfers(),
                draft.gaps(), draft.unassessedSources(), draft.clarifications());
        assertThat(historical.retains(draft)).isFalse();
        assertThat(draft.retains(historical)).isTrue();
        var bad = new FunctionalDesign(draft.sourceSha256(), draft.status(), draft.steps(), draft.transfers(),
                draft.gaps(), draft.unassessedSources(), draft.clarifications(),
                List.of(new FunctionalDesign.Clarification(new SourceSpan(0, 3, "bad"), "Who?")));
        assertThat(bad.matches(text)).isFalse();
    }

    @Test void limitsNeverSplitAProposal() {
        String text = "An authorized user must begin a session.\n".repeat(55);
        var design = FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of());
        assertThat(design.steps()).hasSize(159);
        assertThat(design.reviewQuestions()).hasSize(53);
        assertThat(design.unassessedSources()).hasSize(55);
    }
}
