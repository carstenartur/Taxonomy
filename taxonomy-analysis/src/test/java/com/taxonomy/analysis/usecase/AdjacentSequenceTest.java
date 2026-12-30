package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.FunctionalDesign.Step;
import com.taxonomy.identity.StableIdentityHash;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class AdjacentSequenceTest {
    private static final String FIRST = "The clerk must record the claim.";
    private static final String SECOND = "Then the reviewer must verify the claim.";

    @Test void linksCompleteSentencesWithoutInferringHandoffs() {
        String text = "  " + FIRST + "  " + SECOND + " Afterwards the manager shall sign the decision.";
        var result = FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of());
        assertThat(result.steps()).extracting(Step::actor).containsExactly("The clerk", "the reviewer", "the manager");
        assertThat(result.steps()).extracting(Step::follows).containsExactly(null, "S1", "S2");
        assertThat(result.steps()).allMatch(step -> step.explicit() && step.source().matches(text));
        assertThat(result.transfers()).isEmpty();
        assertThat(result.fullyAssessed(text)).isFalse();
        var json = JsonMapper.builder().build();
        var reopened = json.readValue(json.writeValueAsBytes(result), FunctionalDesign.class);
        assertThat(reopened).isEqualTo(result);
        assertThat(reopened.matches(text)).isTrue();
    }

    @Test void extractsTheActorAfterTheGermanModal() {
        String text = "Die Leitung muss den Wechsel freigeben. Danach muss der Betrieb den Dienst starten. "
                + "Anschließend muss die Prüfstelle das Ergebnis dokumentieren.";
        var result = FunctionalDesignAnalysis.preview(text, AnalysisLanguage.GERMAN, List.of());
        assertThat(result.steps()).extracting(Step::actor).containsExactly("Die Leitung", "der Betrieb", "die Prüfstelle");
        assertThat(result.steps()).extracting(Step::action)
                .containsExactly("den Wechsel freigeben", "den Dienst starten", "das Ergebnis dokumentieren");
        assertThat(result.steps()).extracting(Step::follows).containsExactly(null, "S1", "S2");
        assertThat(result.matches(text)).isTrue();
    }

    @Test void generatedSubstepsNeverBecomePredecessors() {
        String text = "Two authorised team members must exchange instant messages. " + SECOND;
        var result = FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of());
        assertThat(result.steps()).hasSize(4).allMatch(step -> step.pattern() && step.follows() == null);
        assertThat(result.transfers()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"The reviewer must verify the claim.", "Then the reviewer must not verify the claim.",
            "Then the reviewer must sign if permitted.", "Then the reviewer must sign or return the claim.",
            "Then the reviewer must verify the claim?", "Then: The reviewer must sign.",
            "Note. " + SECOND, "Then the proposal must describe the claim.", "Then in an emergency the clerk must sign.",
            "Danach muss die zuständige Stelle das Ergebnis prüfen.", "Danach muss der Leiter der Stelle das Ergebnis prüfen.",
            "Danach muss die Leitung nur bei Bedarf antworten.", "Danach muss der Bericht geprüft werden."})
    void neverInventOrderOrGuessActorBoundaries(String next) {
        assertThat(FunctionalDesignAnalysis.preview(FIRST + " " + next, AnalysisLanguage.ENGLISH, List.of())).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"" + FIRST + " " + SECOND + "\"", "Example. " + FIRST + " " + SECOND,
            FIRST + "\n\n" + SECOND, FIRST + " An interruption. " + SECOND,
            "If ready the clerk must sign. " + SECOND, "The clerk must sign? " + SECOND})
    void noQuotedConditionalOrInterruptedChains(String text) {
        assertThat(FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of())).isNull();
    }

    @Test void retainedFirstLineKeepsItsHistoricalActor() {
        String text = "Then the clerk must sign.\nThen: Team B must archive.";
        var spans = FunctionalDesign.passages(text, Locale.ENGLISH);
        var first = new Step("S1", "Then the clerk", "", "sign", "", "", "", "",
                com.taxonomy.dto.RequirementDuty.Kind.FUNCTION, spans.getFirst(),
                new FunctionalDesign.Derivation(FunctionalDesign.Origin.EXPLICIT));
        var last = Step.explicit("S2", text, spans.getLast(), first);
        var result = new FunctionalDesign(StableIdentityHash.sha256(text), FunctionalDesign.Status.PARTIAL,
                List.of(first, last), List.of(), List.of(), spans);
        assertThat(last.follows()).isEqualTo("S1");
        assertThat(result.matches(text)).isTrue();
    }

    @Test void reopeningRejectsAControlLinkThatSkipsText() {
        String text = FIRST + " " + SECOND + " Pause. Afterwards the manager must sign.";
        var spans = FunctionalDesign.passages(text, Locale.ENGLISH);
        var first = Step.explicit("S1", text, spans.getFirst(), null);
        var forged = new Step("S2", "the manager", "", "sign", "", "", "", "", first.kind(),
                spans.getLast(), first.derivation(), first.id());
        var result = new FunctionalDesign(StableIdentityHash.sha256(text), FunctionalDesign.Status.PARTIAL,
                List.of(first, forged), List.of(), List.of(), spans);
        assertThat(result.matches(text)).isFalse();
    }
}
