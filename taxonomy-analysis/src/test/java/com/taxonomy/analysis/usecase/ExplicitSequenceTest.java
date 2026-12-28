package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.FunctionalDesign.Step;
import com.taxonomy.identity.StableIdentityHash;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;

class ExplicitSequenceTest {
    private static final String CASE = "  Das Büro muss den Antrag erfassen.\r\n"
            + "Danach: Das Amt (Prüfung) muss die Angaben prüfen.\r\n"
            + "Zuletzt: Das Archiv muss den Bescheid ablegen.";

    @Test
    void previewNeedsNoFragmentAndSurvivesReopeningWithoutClosingReview() {
        var preview = FunctionalDesignAnalysis.preview(CASE, AnalysisLanguage.GERMAN, List.of());
        assertThat(preview).isNotNull();
        assertThat(preview.steps()).extracting(Step::action)
                .containsExactly("den Antrag erfassen", "die Angaben prüfen", "den Bescheid ablegen");
        assertThat(preview.steps()).extracting(Step::follows).containsExactly(null, "S1", "S2");
        assertThat(preview.steps().get(1).actor()).isEqualTo("Das Amt");
        assertThat(preview.steps().get(1).role()).isEqualTo("Prüfung");
        assertThat(preview.steps()).allMatch(step -> step.explicit() && step.source().matches(CASE));
        assertThat(preview.transfers()).isEmpty();
        assertThat(preview.unassessedSources()).hasSize(3);
        assertThat(preview.fullyAssessed(CASE)).isFalse();
        var json = JsonMapper.builder().build();
        var saved = json.readValue(json.writeValueAsBytes(preview), FunctionalDesign.class);
        assertThat(saved).isEqualTo(preview);
        assertThat(saved.matches(CASE)).isTrue();
        assertThat(saved.matches(CASE.replace("Amt", "Rat"))).isFalse();
    }

    @Test
    void failedModelReviewRetainsSourceStepsAndKeepsQuestionsOpen() {
        var requests = new ArrayList<String>();
        var draft = FunctionalDesignAnalysis.propose(CASE, Locale.GERMAN, null, prompt -> {
            requests.add(prompt);
            return "{";
        });
        assertThat(requests).singleElement().satisfies(p -> assertThat(p).contains("localSteps", "follows", "Prüfung"));
        assertThat(draft.steps()).hasSize(3);
        assertThat(draft.unassessedSources()).hasSize(3);
        assertThat(draft.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
    }

    @Test
    void preserveAnIndependentlyGroundedModelTransferAlongsideExplicitOrder() {
        String text = "Team A must send the form.\nThen: Team B must receive the form.";
        var result = FunctionalDesignAnalysis.propose(text, Locale.ENGLISH, null, prompt -> """
                {"steps":[
                 {"id":"S3","passage":1,"actor":"Team A","action":"send the form","role":"","kind":"FUNCTION",
                  "object":"the form","inputState":"","outputState":"sent","condition":""},
                 {"id":"S4","passage":2,"actor":"Team B","action":"receive the form","role":"","kind":"FUNCTION",
                  "object":"the form","inputState":"sent","outputState":"","condition":""}],
                 "transfers":[{"firstPassage":1,"passage":2,"fromStep":"S3","toStep":"S4",
                  "state":"sent","object":"the form","reference":""}],"gaps":[]}
                """);
        assertThat(result.steps()).extracting(Step::id).containsExactly("S1","S2","S3","S4");
        assertThat(result.steps().get(1).follows()).isEqualTo("S1");
        assertThat(result.transfers()).singleElement().satisfies(t -> {
            assertThat(t.fromStep()).isEqualTo("S3");
            assertThat(t.toStep()).isEqualTo("S4");
        });
    }

    @Test
    void aNewParagraphBreaksTheSequenceAndUnusedStepsDoNotConsumeIds() {
        String text = "A must read the form.\n\nThen: B must file the form.";
        assertThat(FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of())).isNull();
        var calls = new ArrayList<String>();
        FunctionalDesignAnalysis.propose(text, Locale.ENGLISH, null, p -> { calls.add(p); return ""; });
        assertThat(calls).singleElement().satisfies(p -> assertThat(p).contains("\"nextStepId\":\"S1\""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"The agent must not read the file.", "The agent must log and accept the file.",
            "The agent must wait if blocked.", "A note. The agent must sign.", "The proposal must describe the file.",
            "Die Stelle muss keine Daten liefern.", "Der Rat muss nur bei Bedarf antworten.", "No instruction here.",
            "Danach: Der Rat muss bei Bedarf nachfragen.", "Then: The form must be filed.",
            "Next: In case of failure the system must stop.", "Then: Staff must intervene as needed.",
            "Danach: Im Fall einer Störung muss die Leitung entscheiden.", "Danach: Niemand muss unterschreiben.", "Danach: Der Bescheid muss versendet werden."})
    void neverBridgeUncontrolledTextOrInferTransfers(String interruption) {
        String text = "Team A must check the case.\nThen: Team B must log the case.\n" + interruption
                + "\nNext: Team C must seal the record.\nThen: Team D must archive the record.";
        var design = FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of());
        assertThat(design.steps()).extracting(Step::actor).containsExactly("Team A", "Team B", "Team C", "Team D");
        assertThat(design.steps().get(2).follows()).isNull();
        assertThat(design.steps().getLast().follows()).isEqualTo(design.steps().get(2).id());
        assertThat(design.transfers()).isEmpty();
    }

    @Test
    void neitherRowOrderNorAConnectorAcrossAnOmittedPassageSupportsControl() {
        String text = "Team A must read the form.\nTeam B must file the form.";
        assertThat(FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of())).isNull();
        var spans = FunctionalDesign.passages(text, Locale.ENGLISH);
        var first = Step.explicit("S1", text, spans.getFirst(), null);
        assertThat(Step.explicit("S2", text, spans.getLast(), first).follows()).isNull();
        String gap = "Team A must read the form.\nStop.\nThen: Team B must file the form.";
        var split = FunctionalDesign.passages(gap, Locale.ENGLISH);
        var last = Step.explicit("S2", gap, split.getLast(), first);
        assertThat(last.follows()).isNull();
        var forged = new Step(last.id(), last.actor(), "", last.action(), "", "", "", "", last.kind(),
                last.source(), last.derivation(), first.id());
        var invalid = new FunctionalDesign(StableIdentityHash.sha256(gap), FunctionalDesign.Status.PARTIAL,
                List.of(first, forged), List.of(), List.of(), split);
        assertThat(invalid.matches(gap)).isFalse();
    }
}
