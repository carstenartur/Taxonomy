package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.FunctionalDesign;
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

class ReviewListTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Das Modell muss Freigabe und Rückkehr zum Regelbetrieb als getrennte Schritte darstellen.|CONSTRAINT|2",
            "The plan must show activation, handover and return to normal operations as separate steps.|CONSTRAINT|3",
            "Der Entwurf muss für jeden Dienst Speicher, Namensauflösung sowie Zeitdienste als Abhängigkeiten ausweisen.|CONSTRAINT|3",
            "The design shall list storage and identity services as dependencies.|CONSTRAINT|2",
            "Vor der Abnahme müssen Version und Prüfsumme identifiziert werden.|CONSTRAINT|2",
            "Before deployment, release, tools and configuration must be identified.|CONSTRAINT|3",
            "Nachrichten und Dokumente müssen nach einem Neustart erhalten bleiben.|QUALITY|2",
            "Records and files must persist after a restart.|QUALITY|2",
            "Das System muss Dateien und Berechtigungen wiederherstellen.|FUNCTION|2",
            "Die Plattform muss nicht nur Daten, sondern auch Rollen und Zuordnungen wiederherstellen.|FUNCTION|3",
            "The application must restore not only permissions but also files.|FUNCTION|2",
            "Für die Migration müssen Export und Import getrennt vom Wiederanlauf beschrieben werden.|CONSTRAINT|2",
            "For migration, export and data loss must be documented separately from recovery.|CONSTRAINT|2"})
    void distinguishesActionsFromSpecificationsAndTestCriteria(String text, Kind kind, int count) {
        for (var language : List.of(AnalysisLanguage.GERMAN, AnalysisLanguage.ENGLISH)) {
            var draft = FunctionalDesignAnalysis.preview(text, language, List.of());
            assertThat(draft).as(text).isNotNull();
            assertThat(draft.matches(text)).isTrue();
            assertThat(draft.fullyAssessed(text)).isFalse();
            assertThat(draft.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
            assertThat(draft.steps()).hasSize(count).allSatisfy(step -> {
                assertThat(step.pattern()).isTrue();
                assertThat(step.actor()).isEmpty();
                assertThat(step.kind()).isEqualTo(kind);
                assertThat(step.object()).isNotBlank();
                assertThat(step.role()).isNotBlank();
                assertThat(step.follows()).isNull();
                assertThat(text).contains(step.object(), step.condition());
                assertThat(step.inputState()).isEmpty();
                assertThat(step.outputState()).isEmpty();
            });
            assertThat(draft.transfers()).isEmpty();
            assertThat(draft.reviewQuestions()).singleElement().satisfies(question -> {
                assertThat(question.source().exactText()).isEqualTo(text);
                assertThat(question.question()).startsWith(language == AnalysisLanguage.GERMAN ? "Wer " : "Who ");
            });
            var json = JsonMapper.builder().build();
            assertThat(json.readValue(json.writeValueAsBytes(draft), FunctionalDesign.class)).isEqualTo(draft);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "The system must restore not only İİİİİİİİ but also files.",
            "The system must restore files or permissions.",
            "The system must not restore files and permissions.",
            "The system must restore not only data and files.",
            "The system must restore not only files but also not permissions.",
            "The platform must restore files, logs and permissions unless revoked.",
            "Die Plattform muss nur Daten und Rollen wiederherstellen.",
            "Das System muss nicht nur Dateien, sondern auch unbekannte Schlüssel wiederherstellen.",
            "Das System muss Daten, aber keine Rollen wiederherstellen.",
            "Das System muss Daten und Daten wiederherstellen.",
            "Die Plattform muss Dateien und Berechtigungen wiederherstellen können, sofern genehmigt.",
            "Der Entwurf muss Speicher oder Zeitdienste als Abhängigkeiten ausweisen.",
            "Der Entwurf muss Speicher und optionale Zeitdienste als Abhängigkeiten ausweisen.",
            "Vor der Abnahme müssen Version, unbekannte Dienste und Werkzeuge identifiziert werden.",
            "Vor der Abnahme müssen Version und Werkzeuge identifiziert werden?",
            "„Vor der Abnahme müssen Version und Werkzeuge identifiziert werden.“",
            "The plan must show activation and handover as separate steps if needed.",
            "Records and files may persist after a restart.",
            "Records and files must persist after a restart or migration.",
            "For migration, export and import must be documented together with recovery."})
    void rejectsUnsupportedClausesAsAWhole(String text) {
        assertThat(FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of())).isNull();
    }

    @Test void guardsAndRepeatedOriginalPassagesRemainAvailableToTheModel() {
        String sentence = "Vor der Abnahme müssen Version und Prüfsumme identifiziert werden.";
        String original = "📎\n" + sentence + "\n" + sentence;
        var prompts = new ArrayList<String>();
        var draft = FunctionalDesignAnalysis.propose(original, Locale.GERMAN, null, prompt -> {
            prompts.add(prompt);
            return "";
        });
        assertThat(draft.steps()).hasSize(4).extracting(Step::condition).containsOnly("Vor der Abnahme");
        assertThat(draft.reviewQuestions()).extracting(q -> q.source().start())
                .containsExactly(original.indexOf(sentence), original.lastIndexOf(sentence));
        assertThat(prompts).singleElement().asString().contains("CONSTRAINT", "Prüfsumme", "Vor der Abnahme");
        assertThat(draft.clarifications()).isEmpty();
    }

    @Test void documentingAPhaseNeverEstablishesAnOperationalModelStep() {
        var text = "The plan must show activation and handover as separate steps.";
        var draft = FunctionalDesignAnalysis.propose(text, Locale.ENGLISH, null, prompt -> """
                {"steps":[{"id":"S3","passage":1,"actor":"","role":"Operations","action":"Activate",
                "object":"activation","condition":"","kind":"FUNCTION","inputState":"","outputState":""}],
                "transfers":[],"gaps":[]}
                """);
        assertThat(draft.steps()).hasSize(2).extracting(Step::kind).containsOnly(Kind.CONSTRAINT);
        assertThat(draft.fullyAssessed(text)).isFalse();
    }

    @Test void onlyAnAdmittedRecoveryFragmentSuppliesTheProvenance() {
        String text = "The plan must show activation and return to normal operations as separate steps with roles and approvals.";
        var span = new SourceSpan(0, text.length(), text);
        var match = new ArchitectureFragmentMatch("SERVICE_RECOVERY", ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.SUGGESTED, List.of(new ArchitectureFragmentMatch.Role(
                "returnToNormal", true, ArchitectureFragmentMatch.Finding.PRESENT, span)),
                List.of(new ArchitectureFragmentMatch.Binding("UA-1", "00000000-0000-0000-0000-000000000001", "returnToNormal"),
                        new ArchitectureFragmentMatch.Binding("CR-2", "00000000-0000-0000-0000-000000000002", "returnToNormal")), List.of());
        var draft = FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH, List.of(match));
        assertThat(draft.steps()).hasSize(2).allSatisfy(step -> {
            assertThat(step.kind()).isEqualTo(Kind.CONSTRAINT);
            assertThat(step.derivation().fragment()).isEqualTo(match.id());
            assertThat(step.derivation().version()).isEqualTo(match.version());
        });
        assertThat(draft.reviewQuestions()).hasSize(1);
        assertThat(draft.transfers()).isEmpty();
        var prompts = new ArrayList<String>();
        FunctionalDesignAnalysis.propose(text, Locale.ENGLISH, null, prompt -> {
            prompts.add(prompt);
            return "";
        }, prompt -> {}, new FunctionalReviewContext(List.of(match), List.of(), List.of(), List.of()));
        assertThat(prompts).singleElement().asString().contains("FRAGMENT", "Process designer",
                "\"condition\":\"with roles and approvals\"");
    }
}
