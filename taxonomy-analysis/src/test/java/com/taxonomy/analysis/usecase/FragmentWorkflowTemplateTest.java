package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.ArchitectureFragmentMatch.Binding;
import com.taxonomy.dto.ArchitectureFragmentMatch.Finding;
import com.taxonomy.dto.ArchitectureFragmentMatch.Role;
import com.taxonomy.dto.ArchitectureFragmentMatch.Status;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.FunctionalDesign.Step;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class FragmentWorkflowTemplateTest {
    private static ArchitectureFragmentMatch selected(String id, Binding binding, String text, String version) {
        var source = new SourceSpan(0, text.length(), text);
        return new ArchitectureFragmentMatch(id, version, Status.SUGGESTED,
                List.of(new Role(binding.role(), false, Finding.PRESENT, source)), List.of(binding), List.of());
    }

    private static final Binding REPORT = new Binding("IP-1158", "0a32df88-d25a-4513-a0f0-f8ca6fda534a", "report");

    @ParameterizedTest
    @CsvSource({
        "PROCUREMENT_AWARD,report,IP-1158,0a32df88-d25a-4513-a0f0-f8ca6fda534a,Bewertungsbericht",
        "APPLICATION_DECISION,application,UA-1584,0ca1d6cd-c11e-4f74-8a71-f2a3bc46c867,Antrag",
        "SERVICE_RECOVERY,recoveryPlan,IP-1418,508aeec0-3e0e-4252-b072-1a164091f25b,Wiederanlaufplan"
    })
    void documentApprovalRetainsActorsAndTheSameSourceObject(String family, String role, String code, String uuid, String object) {
        String text = "Die Sachbearbeitung muss den " + object + " prüfen und die Leitung muss ihn anschließend freigeben.";
        var match = selected(family, new Binding(code, uuid, role), text, ArchitectureFragmentMatch.VERSION);
        var design = FunctionalDesignAnalysis.preview(text, AnalysisLanguage.GERMAN, List.of(match));
        assertThat(design.matches(text)).isTrue();
        assertThat(design.steps()).extracting(Step::actor).containsExactly("Die Sachbearbeitung", "die Leitung");
        assertThat(design.steps()).extracting(Step::action).containsExactly("Dokument prüfen", "Dokument freigeben");
        assertThat(design.steps()).allMatch(step -> step.object().equals(object) && step.derivation().fragment().equals(family));
        assertThat(design.transfers()).singleElement().satisfies(transfer ->
                assertThat(transfer.connects(design.steps().getFirst(), design.steps().getLast())).isTrue());
        assertThat(design.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
    }

    @Test void oneExplicitActorCanReviewAndApproveButOldVersionsDoNotAcquireNewBehaviours() {
        String text = "The committee must review the assessment report and then approve it.";
        var match = selected("PROCUREMENT_AWARD", REPORT, text, ArchitectureFragmentMatch.VERSION);
        var design = FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of(match));
        assertThat(design.steps()).extracting(Step::actor).containsExactly("The committee", "The committee");
        assertThat(design.steps()).extracting(Step::action).containsExactly("Review document", "Approve document");
        var historical = selected("PROCUREMENT_AWARD", REPORT, text, "c3-fragments-v5");
        assertThat(FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of(historical))).isNull();
        var later = "The committee must review the assessment report and then approve it.";
        var earlier = selected("PROCUREMENT_AWARD", REPORT, "The assessment report exists.", ArchitectureFragmentMatch.VERSION);
        assertThat(FunctionalDesignAnalysis.preview("The assessment report exists. " + later, AnalysisLanguage.ENGLISH,
                List.of(earlier))).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "The committee must review the assessment report or approve it.",
            "The committee must review the assessment report and then approve the application.",
            "The committee must review the assessment report and then approve it?",
            "The committee must review the assessment report and then approve it if the director agrees.",
            "Die Leitung muss den Bewertungsbericht prüfen und danach nicht freigeben.",
            "Die Leitung muss den Antrag prüfen und danach freigeben.",
            "Die Leitung muss den Bewertungsbericht prüfen und freigeben."
    })
    void alternativesConditionsAndForeignDocumentsNeverAuthorizeHandoffs(String text) {
        var match = selected("PROCUREMENT_AWARD", REPORT, text, ArchitectureFragmentMatch.VERSION);
        assertThat(FunctionalDesignAnalysis.preview(text, AnalysisLanguage.GERMAN, List.of(match))).isNull();
    }
}
