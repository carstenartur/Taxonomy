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

    @ParameterizedTest
    @ValueSource(strings = {"The agent must not read the file.", "The agent must log and accept the file.",
            "The agent must wait if blocked.", "A note. The agent must sign.", "The proposal must describe the file.",
            "Die Stelle muss keine Daten liefern.", "Der Rat muss nur bei Bedarf antworten.", "No instruction here."})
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
