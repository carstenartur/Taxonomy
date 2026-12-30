package com.taxonomy.analysis.usecase;

import com.taxonomy.analysis.service.PromptBudgetExceededException;
import com.taxonomy.dto.*;
import com.taxonomy.dto.ArchitectureFragmentMatch.*;
import com.taxonomy.dto.FunctionalDesign.*;
import com.taxonomy.dto.RequirementDuty.Kind;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class FunctionalReuseTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String UUID_A = "00000000-0000-0000-0000-000000000001";
    private static final String UUID_B = "00000000-0000-0000-0000-000000000002";

    private static ArchitectureFragmentMatch fragment(String text, String family, String role) {
        return new ArchitectureFragmentMatch(family, ArchitectureFragmentMatch.VERSION, ArchitectureFragmentMatch.Status.SUGGESTED,
                List.of(new Role(role, true, Finding.PRESENT, span(text))),
                List.of(new Binding("UA-1", UUID_A, role), new Binding("CR-2", UUID_B, role)),List.of());
    }

    private static SourceSpan span(String source) { return new SourceSpan(0,source.length(),source); }

    @Test void proposalIsDeterministicAndNeverMarksTheWholeSourceAssessed() {
        String text = "Berechtigte Beschäftigte müssen ein gemeinsames Dokument lesen und danach eine Änderung in demselben Dokument speichern, ohne das Altsystem zu verwenden.";
        var f = fragment(text,"PROTECTED_COLLABORATION","documents");
        var design = FunctionalDesignAnalysis.preview(text,AnalysisLanguage.GERMAN,List.of(f));
        assertThat(design.matches(text)).isTrue();
        assertThat(design.steps()).extracting(Step::action).containsExactly("Dokumentstand lesen","Änderung speichern");
        assertThat(design.steps()).allMatch(s -> s.condition().equals("ohne das Altsystem zu verwenden.")
                && s.derivation().origin() == Origin.FRAGMENT);
        assertThat(design.transfers()).singleElement().satisfies(t -> {
            assertThat(t.connects(design.steps().getFirst(),design.steps().getLast())).isTrue();
            assertThat(t.derivation().fragment()).isEqualTo(f.id());
        });
        assertThat(design.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
        assertThat(design.unassessedSources()).containsExactly(span(text));
        assertThat(JSON.readValue(JSON.writeValueAsBytes(design),FunctionalDesign.class)).isEqualTo(design);
    }

    @Test void instructionsAboutActivationDoNotActivateTheServiceTwice() {
        String first = "Der Prozess muss Aktivierung und Rückkehr in den Normalbetrieb enthalten.";
        var f = fragment(first,"SERVICE_RECOVERY","returnToNormal");
        var design = FunctionalDesignAnalysis.preview(first + " Eine Anleitung zur Aktivierung muss bereitstehen.",
                AnalysisLanguage.GERMAN,List.of(f));
        assertThat(design.steps()).singleElement().satisfies(step -> {
            assertThat(step.source()).isEqualTo(span(first));
            assertThat(step.action()).isEqualTo(first);
            assertThat(step.kind()).isEqualTo(Kind.CONSTRAINT);
        });
        assertThat(design.transfers()).isEmpty();
    }

    @Test void noPositiveWorkflowForDenialsQuestionsUnrelatedSubjectsOrOutOfScopePatterns() {
        String first = "Ein Chat für die Belegschaft ist vorhanden.";
        var f = fragment(first,"PROTECTED_COLLABORATION","messaging");
        for (String phrase : List.of("Nutzer müssen keine Nachrichten austauschen.",
                "Müssen Beschäftigte im Chat Nachrichten austauschen?", "Die Beschaffung muss Nachrichten über Rechnungen austauschen.",
                "Chat users must not exchange messages.", "Users must exchange messages or call the office.")) {
            assertThat(FunctionalDesignAnalysis.preview(first + " " + phrase,AnalysisLanguage.GERMAN,List.of(f))).isNull();
        }
        String text = "Team members must exchange chat messages.";
        assertThat(FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH,List.of())).isNull();
        assertThat(FunctionalDesignAnalysis.preview(text, AnalysisLanguage.ENGLISH,
                List.of(fragment(text,"PROTECTED_COLLABORATION","documents")))).isNull();
    }

    @Test void preserveExplicitOrderWhenTheSamePassageHasAFragmentDecomposition() {
        String text = "Authorized users must exchange messages in the same chat.";
        var f = fragment(text,"PROTECTED_COLLABORATION","messaging");
        var preview = FunctionalDesignAnalysis.preview(text + "\nThen: Team B must archive the record.",
                AnalysisLanguage.ENGLISH,List.of(f));
        var literal = preview.steps().stream().filter(step -> step.explicit()).toList();
        assertThat(literal).extracting(Step::action).containsExactly("exchange messages in the same chat", "archive the record");
        assertThat(literal.getLast().follows()).isEqualTo(literal.getFirst().id());
        assertThat(preview.transfers()).singleElement().satisfies(t -> {
            assertThat(t.object()).isEqualTo("messages");
            assertThat(literal).extracting(Step::id).doesNotContain(t.fromStep(), t.toStep());
        });
    }

    @Test void packetPreservesConditionsButDoesNotDiscloseOrganizationNamesOrAssertTechnicalEdges() {
        String text = "Authorized users must exchange messages in the same chat.";
        var f = fragment(text,"PROTECTED_COLLABORATION","messaging");
        var block = new OrganizationBlockMatch("internal","v2","Secret title","a".repeat(64),"r","b".repeat(64),
                "Secret team","Secret parent","PREFER",span(text),
                List.of(new OrganizationBlockMatch.Element("UA-1","App","Secret portal",true),
                        new OrganizationBlockMatch.Element("CR-2","Service","Secret API",false)),
                List.of(new OrganizationBlockMatch.Relation("UA-1","USES","CR-2")));
        var edge = new PreparedRelationGraph.Hypothesis("edge","UA-1",UUID_A,"CR-2",UUID_B,"USES",
                List.of(),List.of("Only if live delivery is required"),"proposal","p","r","m","f");
        var context = new FunctionalReviewContext(List.of(f),List.of(block),List.of(edge),List.of());
        var calls = new ArrayList<String>();
        var draft = FunctionalDesignAnalysis.propose(text,Locale.ENGLISH,null,prompt -> {
            calls.add(prompt);
            return "{}";
        }, ignored -> { },context);
        assertThat(calls).singleElement().satisfies(p -> assertThat(p).contains("localSteps","PROTECTED_COLLABORATION",
                "Only if live delivery is required","unverifiedDependencies","localOptions","PREFER").doesNotContain("Secret"));
        assertThat(draft.steps()).hasSize(2);
        assertThat(draft.transfers()).singleElement().satisfies(t -> assertThat(t.object()).isEqualTo("messages"));
        calls.clear();
        var compact = FunctionalDesignAnalysis.propose(text,Locale.ENGLISH,null,prompt -> {
            calls.add(prompt);
            return "invalid";
        },p -> { if (p.contains("\"reviewHints\":")) throw mock(PromptBudgetExceededException.class); },context);
        assertThat(calls).singleElement().satisfies(p -> assertThat(p).contains(text,"localSteps").doesNotContain("localOptions"));
        assertThat(compact.transfers()).isEqualTo(draft.transfers());
    }

    @Test void missingHandoffRequiresUniqueEndpointsAndIsNeverAConfirmedRelationship() {
        var source = span("A approves the report and B receives it.");
        var sent = step("S1","approve","","report approved",source);
        var received = step("S2","receive","report approved","received",source);
        var pair = List.of(sent,received);
        var inferred = StateHandoffs.infer(pair,List.of(),Set.of());
        assertThat(inferred).singleElement().satisfies(t -> {
            assertThat(t.connects(sent,received)).isTrue();
            assertThat(t.derivation().origin()).isEqualTo(Origin.STATE_MATCH);
        });
        assertThat(StateHandoffs.infer(pair,inferred,Set.of())).isEmpty();
        assertThat(StateHandoffs.infer(pair,List.of(),Set.of(source))).isEmpty();
        assertThat(StateHandoffs.infer(List.of(sent,received,step("S3","review","report approved","",source)),
                List.of(),Set.of())).isEmpty();
        assertThat(StateHandoffs.infer(List.of(sent,step("S3","receive","report approved","",
                span("Other report."))), List.of(),Set.of())).isEmpty();
    }

    @Test void parrotingTheSourceDoesNotCreateAnApparentClarification() {
        var result = FunctionalDesignAnalysis.propose("Annahme bestätigen.",Locale.GERMAN,null,
                prompt -> JSON.writeValueAsString(Map.of("gaps",List.of(
                        Map.of("passage",1,"question","Annahme bestätigen?"),
                        Map.of("passage",1,"question","Wer darf die Annahme bestätigen?")))));
        assertThat(result.gaps()).contains("Passage 1: Wer darf die Annahme bestätigen?")
                .doesNotContain("Passage 1: Annahme bestätigen?");
        assertThat(result.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void explicitAccessDenialPreservesEachObjectAndOperationWithoutProducingContent(String language) {
        boolean de = language.equals("de");
        String text = de
                ? "Die Verwaltung muss eine Prüfung des Zugriffs auf Karten und Fahrpläne vorsehen; ein nicht berechtigter Gast darf diese Inhalte nicht lesen oder ändern."
                : "The office must provide access checks for maps and timetables; an unauthorized guest must not read or modify these contents.";
        var design = local(text, language, "PROTECTED_COLLABORATION", "authorization");
        assertThat(design.steps()).hasSize(4).allSatisfy(step -> {
            assertThat(step.actor()).isEqualTo(de ? "ein nicht berechtigter Gast" : "an unauthorized guest");
            assertThat(step.kind()).isEqualTo(Kind.PROHIBITION);
            assertThat(step.derivation().origin()).isEqualTo(Origin.FRAGMENT);
            assertThat(step.inputState()).isEmpty();
            assertThat(step.outputState()).isEmpty();
        });
        for (String object : de ? List.of("Karten", "Fahrpläne") : List.of("maps", "timetables")) {
            assertThat(design.steps()).filteredOn(step -> step.object().equals(object)).extracting(Step::action)
                    .containsExactlyInAnyOrder(de ? "Lesen untersagt" : "Reading prohibited",
                            de ? "Ändern untersagt" : "Modification prohibited");
        }
        assertThat(design.transfers()).isEmpty();
        assertPartialSource(design, text);
    }

    @ParameterizedTest @CsvSource(delimiter = '|', value = {
            "de|Das Büro muss die Zugriffsprüfung für das Archiv vorsehen; Gäste dürfen es nicht löschen.|Archiv|Löschen untersagt",
            "en|Staff must check access to the private ledger; guests must not READ it.|private ledger|Reading prohibited",
            "de|Die Leitung muss die Zugriffskontrolle für Pläne, private Akten und Fotos vorsehen; Gäste dürfen diese Inhalte nicht bearbeiten.|Pläne,private Akten,Fotos|Ändern untersagt",
            "en|Staff must check access to maps, local files and photos; guests must not delete them.|maps,local files,photos|Deletion prohibited"})
    void onlyTheNamedOperationIsProhibitedForEachListedObject(String language, String text, String targets, String action) {
        var design = local(text, language, "PROTECTED_COLLABORATION", "authorization");
        assertThat(design.steps()).extracting(Step::object).containsExactly(targets.split(","));
        assertThat(design.steps()).allMatch(step -> step.kind() == Kind.PROHIBITION && step.action().equals(action));
        assertThat(design.transfers()).isEmpty();
        assertPartialSource(design, text);
    }

    @ParameterizedTest @CsvSource(delimiter = '|', value = {
            "de|authorization|Die Plattform muss die Zugriffsprüfung für Karten oder Fahrpläne vorsehen; Gäste dürfen diese Inhalte nicht lesen oder ändern.",
            "de|authorization|Die Plattform muss die Zugriffsprüfung für Karten und Fahrpläne vorsehen; Gäste dürfen diese Inhalte lesen oder ändern.",
            "de|authorization|Die Plattform muss die Zugriffsprüfung für Karten and Fahrpläne vorsehen; Gäste dürfen diese Inhalte nicht lesen oder ändern.",
            "de|authorization|Die Plattform muss die Zugriffsprüfung für Karten vorsehen und sie archivieren; Gäste dürfen diese Inhalte nicht lesen.",
            "de|authorization|Die Plattform muss die Zugriffsprüfung für Karten vorsehen und anschließend Berichte archivieren; Gäste dürfen diese Inhalte nicht lesen.",
            "en|authorization|Staff must check access to maps and then archive them; guests must not read them.",
            "en|authorization|Staff must check access to maps and archive them; guests must not read them.",
            "en|authorization|Staff must check access to maps and then archive reports; guests must not read them.",
            "en|authorization|The office must check access to maps and timetables; guests must not read or edit the archive.",
            "en|authorization|The office must check access to maps and timetables; guests must not read or edit them unless approved.",
            "en|authorization|The office must check access to maps and timetables; guests must not read or edit it.",
            "en|authorization|The office must check access to maps and timetables; guests must not read or ändern them.",
            "en|documents|The office must check access to maps and timetables; guests must not read or edit these items."})
    void noExpansionOfAmbiguousConditionalOrUnboundRestrictions(String language, String role, String text) {
        var design = local(text, language, "PROTECTED_COLLABORATION", role);
        assertThat(design.steps()).isEmpty();
        assertThat(design.transfers()).isEmpty();
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void savingAnotherObjectDoesNotContinueTheReadDocument(String language) {
        String text = language.equals("de")
                ? "Berechtigte Nutzer müssen das gemeinsame Dokument lesen und Änderungen an ihrem privaten Profil speichern."
                : "Authorized users must read the shared document and save changes to their private profile.";
        var design = local(text, language, "PROTECTED_COLLABORATION", "documents");
        assertThat(design.transfers()).isEmpty();
        assertThat(design.gaps()).anySatisfy(gap -> assertThat(gap).contains(language.equals("de") ? "Dokument" : "document"));
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void explicitMessageExchangeHasAHandoffWhileConversationIdentityStaysOpen(String language) {
        String text = language.equals("de")
                ? "Zwei berechtigte Testkonten müssen im gewählten Notfallprofil neue Nachrichten austauschen können; das Modell muss die dafür notwendigen gerichteten Kommunikationsbeziehungen enthalten."
                : "Two authorized test accounts must be able to exchange new messages in the selected emergency profile; the model must contain the directed communication relationships required for this.";
        var design = FunctionalDesignAnalysis.preview(text,
                language.equals("de") ? AnalysisLanguage.GERMAN : AnalysisLanguage.ENGLISH,
                List.of(fragment(text, "PROTECTED_COLLABORATION", "messaging")));
        assertThat(design).isNotNull();
        assertThat(design.steps()).hasSize(2).allMatch(step -> step.actor().isEmpty());
        assertThat(design.transfers()).singleElement().satisfies(transfer -> {
            assertThat(transfer.connects(design.steps().getFirst(), design.steps().getLast())).isTrue();
            assertThat(transfer.derivation().origin()).isEqualTo(Origin.FRAGMENT);
            assertThat(transfer.source()).isEqualTo(span(text));
            assertThat(transfer.state()).doesNotContain("selben Chat", "same chat");
        });
        assertThat(design.gaps()).anySatisfy(gap -> assertThat(gap)
                .contains(text, language.equals("de") ? "Gesprächskontext" : "conversation context"));
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void coordinatedSharedChangeContinuesTheSingleDocumentWithoutInventingAReread(String language) {
        String text = language.equals("de")
                ? "Zwei berechtigte Testkonten müssen ein vorab definiertes Notfalldokument lesen und eine neue gemeinsame Änderung speichern können, ohne die primäre Dateiablage zu verwenden."
                : "Two authorized test accounts must be able to read a predefined emergency document and save a new shared change, without using the primary file storage.";
        var design = FunctionalDesignAnalysis.preview(text,
                language.equals("de") ? AnalysisLanguage.GERMAN : AnalysisLanguage.ENGLISH,
                List.of(fragment(text, "PROTECTED_COLLABORATION", "documents")));
        assertThat(design).isNotNull();
        assertThat(design.steps()).hasSize(2).allMatch(step -> step.derivation().origin() == Origin.FRAGMENT);
        assertThat(design.reviewQuestions()).singleElement().satisfies(q -> assertThat(q.source().exactText()).isEqualTo(text));
        assertThat(design.steps()).extracting(Step::action).containsExactly(
                language.equals("de") ? "Dokumentstand lesen" : "Read document version",
                language.equals("de") ? "Änderung speichern" : "Save change");
        assertThat(design.steps()).allMatch(step -> step.condition().equals(language.equals("de")
                ? "ohne die primäre Dateiablage zu verwenden." : "without using the primary file storage."));
        assertThat(design.transfers()).singleElement().satisfies(transfer -> {
            assertThat(transfer.connects(design.steps().getFirst(), design.steps().getLast())).isTrue();
            assertThat(transfer.derivation().origin()).isEqualTo(Origin.FRAGMENT);
            assertThat(transfer.source()).isEqualTo(span(text));
            assertThat(transfer.object()).isEqualTo(design.steps().getFirst().object());
        });
        assertPartialSource(design, text);
    }

    @ParameterizedTest @CsvSource({"de,profile", "en,profile", "de,document", "en,document",
            "de,calendar", "en,calendar", "de,context", "en,context", "de,reverse", "en,reverse",
            "de,before", "en,before", "de,alternative", "en,alternative", "de,prohibition", "en,prohibition"})
    void coordinatedDocumentActionsDoNotCrossObjectsContextsOrQualifiedOrder(String language, String contrast) {
        String clause = switch (contrast) {
            case "profile" -> language.equals("de")
                    ? "das gemeinsame Dokument lesen und eine neue gemeinsame Änderung im persönlichen Profil speichern."
                    : "read the shared document and save a new shared change in the personal profile.";
            case "document" -> language.equals("de")
                    ? "das gemeinsame Dokument lesen und eine neue gemeinsame Änderung in einem anderen Dokument speichern."
                    : "read the shared document and save a new shared change in another document.";
            case "calendar" -> language.equals("de")
                    ? "das gemeinsame Dokument lesen und eine neue gemeinsame Änderung am Kalender speichern."
                    : "read the shared document and save a new shared change to the calendar.";
            case "context" -> language.equals("de")
                    ? "im Profil Alpha das gemeinsame Dokument lesen und im Profil Beta eine neue gemeinsame Änderung speichern."
                    : "read the shared document in profile Alpha and save a new shared change in profile Beta.";
            case "reverse" -> language.equals("de")
                    ? "erst eine neue gemeinsame Änderung speichern und danach das gemeinsame Dokument lesen."
                    : "first save a new shared change and then read the shared document.";
            case "before" -> language.equals("de")
                    ? "das gemeinsame Dokument lesen, bevor sie eine neue gemeinsame Änderung speichern."
                    : "read the shared document before they save a new shared change.";
            case "alternative" -> language.equals("de")
                    ? "das gemeinsame Dokument lesen oder eine neue gemeinsame Änderung speichern."
                    : "read the shared document or save a new shared change.";
            case "prohibition" -> language.equals("de")
                    ? "das gemeinsame Dokument lesen und dürfen eine neue gemeinsame Änderung nicht speichern."
                    : "read the shared document and must not save a new shared change.";
            default -> throw new IllegalArgumentException(contrast);
        };
        String text = (language.equals("de") ? "Berechtigte Nutzer müssen " : "Authorized users must ") + clause;
        var design = local(text, language, "PROTECTED_COLLABORATION", "documents");
        assertThat(design.transfers()).isEmpty();
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void separateSendAndReceiveContextsDoNotEstablishAnExchange(String language) {
        String text = language.equals("de")
                ? "Berechtigte Nutzer müssen im Profil Alpha Nachrichten senden und im Profil Beta Nachrichten empfangen."
                : "Authorized users must send messages in profile Alpha and receive messages in profile Beta.";
        var design = local(text, language, "PROTECTED_COLLABORATION", "messaging");
        assertThat(design.transfers()).isEmpty();
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void anExplicitlyForbiddenReceiptCannotBeInferredFromAnExchangeClause(String language) {
        String text = language.equals("de")
                ? "Berechtigte Nutzer müssen Nachrichten austauschen; der Empfang dieser Nachrichten ist verboten."
                : "Authorized users must exchange messages; receiving these messages is forbidden.";
        var design = local(text, language, "PROTECTED_COLLABORATION", "messaging");
        assertThat(design.transfers()).isEmpty();
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void repeatedPartialAlternativeWordsKeepTheirTokenBoundaries(String language) {
        String text = language.equals("de")
                ? "Berechtigte Nutzer müssen unter der Kennung " + "borb".repeat(150) + " Nachrichten austauschen."
                : "Authorized users must exchange messages under the identifier " + "borb".repeat(150) + ".";
        assertThat(text.length()).isLessThanOrEqualTo(800);
        var design = local(text, language, "PROTECTED_COLLABORATION", "messaging");
        assertThat(design.steps()).hasSize(2);
        assertThat(design.transfers()).singleElement().satisfies(transfer -> {
            assertThat(transfer.derivation().origin()).isEqualTo(Origin.FRAGMENT);
            assertThat(transfer.connects(design.steps().getFirst(), design.steps().getLast())).isTrue();
        });
        assertPartialSource(design, text);
    }

    @ParameterizedTest @CsvSource({"de,ODER", "en,or", "de,bevor", "en,before"})
    void standaloneAlternativesRemainExcludedAcrossLineBreaks(String language, String qualifier) {
        String text = (language.equals("de") ? "Berechtigte Nutzer müssen Nachrichten austauschen "
                : "Authorized users must exchange messages ") + "borb".repeat(150) + "\n" + qualifier + " review.";
        assertThat(text.length()).isLessThanOrEqualTo(800);
        var workflow = FragmentWorkflow.compose(List.of(fragment(text, "PROTECTED_COLLABORATION", "messaging")),
                Locale.forLanguageTag(language), List.of(span(text)));
        assertThat(workflow.steps()).isEmpty();
        assertThat(workflow.transfers()).isEmpty();
    }

    @ParameterizedTest @CsvSource({"de,true", "en,true", "de,false", "en,false"})
    void longWhitespaceSuffixesPreserveOnlyCompleteDocumentActions(String language, boolean complete) {
        String text = (language.equals("de")
                ? "Berechtigte Nutzer müssen das gemeinsame Dokument lesen und eine gemeinsame Änderung speichern"
                : "Authorized users must read the shared document and save a shared change")
                + "\t".repeat(500) + (complete ? "." : "x.");
        assertThat(text.length()).isLessThanOrEqualTo(800);
        var design = local(text, language, "PROTECTED_COLLABORATION", "documents");
        assertThat(design.steps()).hasSize(2).allMatch(step -> step.derivation().origin() == Origin.FRAGMENT);
        if (complete) {
            assertThat(design.transfers()).singleElement().satisfies(transfer -> {
                assertThat(transfer.derivation().origin()).isEqualTo(Origin.FRAGMENT);
                assertThat(transfer.connects(design.steps().getFirst(), design.steps().getLast())).isTrue();
            });
        } else {
            assertThat(design.transfers()).isEmpty();
            assertThat(design.gaps()).anySatisfy(gap -> assertThat(gap).contains(text));
        }
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void changeEndingsRetainTheirLanguageSpecificWhitespaceAndModalRules(String language) {
        boolean german = language.equals("de");
        for (String tail : List.of("", " \t\n\u000b\f\r", " \t,\t", ";")) {
            assertThat(FragmentWorkflow.changeEnding(tail, 0, german)).as("ASCII ending %s", tail).isTrue();
        }
        for (String tail : List.of("\u00a0,", "\u0085,", "\u2007\u202f,", "\tKÖNNEN\t,\t")) {
            assertThat(FragmentWorkflow.changeEnding(tail, 0, german)).as("Language-specific ending %s", tail)
                    .isEqualTo(german);
        }
        for (String tail : List.of("\u001c,", "\t,,\t", "\tKÖNNENx,", "\t. text")) {
            assertThat(FragmentWorkflow.changeEnding(tail, 0, german)).as("Incomplete ending %s", tail).isFalse();
        }
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void longWhitespaceRunsRequireACompleteChangeEnding(String language) {
        boolean german = language.equals("de");
        String prefix = "retained source";
        String padded = prefix + "\t".repeat(100_000);
        assertThat(FragmentWorkflow.changeEnding(padded, prefix.length(), german)).isTrue();
        assertThat(FragmentWorkflow.changeEnding(padded + ",\t", prefix.length(), german)).isTrue();
        assertThat(FragmentWorkflow.changeEnding(padded + "x", prefix.length(), german)).isFalse();
        assertThat(FragmentWorkflow.changeEnding(padded + ",,\t", prefix.length(), german)).isFalse();
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void oversizedSourceStillRemainsUnassessedWithoutFragmentActions(String language) {
        String text = (language.equals("de") ? "Berechtigte Nutzer müssen Nachrichten austauschen "
                : "Authorized users must exchange messages ") + "borb".repeat(300) + ".";
        assertThat(text.length()).isGreaterThan(800);
        var design = local(text, language, "PROTECTED_COLLABORATION", "messaging");
        assertThat(design.steps()).isEmpty();
        assertThat(design.transfers()).isEmpty();
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void explicitConversationIdentitySurvivesAtBothEndsOfTheProposedExchange(String language) {
        String text = language.equals("de")
                ? "Berechtigte Nutzer müssen im selben Chat Nachrichten austauschen."
                : "Authorized users must exchange messages in the same chat.";
        String context = language.equals("de") ? "selben Chat" : "same chat";
        var design = local(text, language, "PROTECTED_COLLABORATION", "messaging");
        assertThat(design.steps()).hasSize(2);
        assertThat(design.transfers()).singleElement().satisfies(transfer -> {
            assertThat(transfer.state()).contains(context);
            assertThat(transfer.connects(design.steps().getFirst(), design.steps().getLast())).isTrue();
            assertThat(design.steps().getFirst().outputState()).contains(context);
            assertThat(design.steps().getLast().inputState()).contains(context);
        });
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void aLaterDocumentReferenceCannotBindAProfileSave(String language) {
        String text = language.equals("de")
                ? "Berechtigte Nutzer müssen das gemeinsame Dokument lesen, dann Änderungen an ihrem privaten Profil speichern und dasselbe Dokument erneut lesen."
                : "Authorized users must read the shared document, then save changes to their private profile and read the same document again.";
        var design = local(text, language, "PROTECTED_COLLABORATION", "documents");
        String document = language.equals("de") ? "Dokument" : "document";
        assertThat(design.steps()).extracting(Step::object).containsExactly(
                document, language.equals("de") ? "Änderungen" : "changes", document);
        assertThat(design.steps()).allMatch(step -> step.inputState().isEmpty() && step.outputState().isEmpty());
        assertThat(design.transfers()).isEmpty();
        assertThat(design.gaps()).anySatisfy(gap -> assertThat(gap)
                .contains(text, language.equals("de") ? "Welche Übergabe" : "What handoff"));
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void aSeparateReadKeepsItsOwnObjectAndNoDocumentState(String language) {
        String text = language.equals("de")
                ? "Berechtigte Nutzer müssen das gemeinsame Dokument lesen, dann Änderungen in demselben Dokument speichern, dann den Kalender lesen."
                : "Authorized users must read the shared document, then save changes in the same document, then read the calendar.";
        var design = local(text, language, "PROTECTED_COLLABORATION", "documents");
        assertThat(design.steps()).hasSize(3);
        var read = design.steps().getLast();
        assertThat(read.action()).isEqualTo(language.equals("de") ? "Lesen" : "Read");
        assertThat(read.object()).isEqualTo(language.equals("de") ? "Kalender" : "calendar");
        assertThat(read.inputState()).isEmpty();
        assertThat(read.outputState()).isEmpty();
        assertThat(design.transfers()).singleElement().satisfies(transfer ->
                assertThat(transfer.connects(design.steps().getFirst(), design.steps().get(1))).isTrue());
        assertThat(design.gaps()).noneMatch(gap -> gap.contains("Dokumentstand") || gap.contains("document version"));
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void requestedRereadKeepsTheSavedVersionOfTheSameSharedDocument(String language) {
        String text = language.equals("de")
                ? "Berechtigte Nutzer müssen das gemeinsame Dokument lesen, danach Änderungen in demselben Dokument speichern und anschließend den gespeicherten Stand dieses Dokuments erneut lesen."
                : "Authorized users must read the shared document, then save changes in the same document, then read the saved version of that document again.";
        String context = language.equals("de") ? "demselben Dokument" : "same document";
        var design = local(text, language, "PROTECTED_COLLABORATION", "documents");
        assertThat(design.steps()).hasSize(3);
        assertThat(design.transfers()).hasSize(2);
        var reread = design.steps().getLast();
        assertThat(reread.action()).containsIgnoringCase(language.equals("de") ? "lesen" : "read");
        assertThat(reread.inputState()).contains(context, language.equals("de") ? "gespeichert" : "saved");
        assertThat(design.transfers()).anySatisfy(transfer ->
                assertThat(transfer.connects(design.steps().get(1), reread)).isTrue());
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void returnApprovalIsPreservedWithoutTurningItIntoAnActualReturn(String language) {
        String text = language.equals("de")
                ? "Die Betriebsleitung muss die Rückkehr zum Normalbetrieb nach dem Migrationsabgleich freigeben."
                : "The incident manager must approve return to normal operations after the migration comparison.";
        var design = local(text, language, "SERVICE_RECOVERY", "returnToNormal");
        assertThat(design.steps()).singleElement().satisfies(step ->
                assertThat(step.action() + " " + step.condition()).contains(
                        language.equals("de") ? "freigeben" : "approve",
                        language.equals("de") ? "Migrationsabgleich" : "migration comparison"));
        assertThat(design.steps()).extracting(Step::action)
                .doesNotContain("Zum Normalbetrieb zurückkehren", "Return to normal operation", "Activate continuity mode", "Notbetrieb aktivieren");
        assertThat(design.transfers()).isEmpty();
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void recordingActivationDecisionsDoesNotPerformTheRecordedOperations(String language) {
        String text = language.equals("de")
                ? "Der Prozess muss die Aktivierungsentscheidung und die Freigabe der Rückkehr zum Normalbetrieb dokumentieren."
                : "The process must record the activation decision and the approval for return to normal operations.";
        var design = local(text, language, "SERVICE_RECOVERY", "returnToNormal");
        assertThat(design.steps()).extracting(Step::action).doesNotContain("Über Aktivierung entscheiden", "Decide on activation",
                "Zum Normalbetrieb zurückkehren", "Return to normal operation", "Activate continuity mode", "Notbetrieb aktivieren");
        assertThat(design.transfers()).isEmpty();
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void explicitMigrationComparisonAndItsReleaseGuardRemainInTheSourceProposal(String language) {
        String text = language.equals("de")
                ? "Vor der Rückkehr zum Normalbetrieb muss die Betriebsleitung die migrierten Daten mit den ursprünglichen Daten abgleichen und das Ergebnis erst nach Übereinstimmung freigeben."
                : "Before return to normal operations, the operator must compare the migrated records with the original records and release the result only after agreement.";
        var design = local(text, language, "SERVICE_RECOVERY", "returnToNormal");
        assertThat(design.steps()).anySatisfy(step -> assertThat(step.action() + " " + step.condition())
                .contains(language.equals("de") ? "abgleichen" : "compare",
                        language.equals("de") ? "ursprünglichen Daten" : "original records",
                        language.equals("de") ? "erst nach Übereinstimmung" : "only after agreement"));
        assertThat(design.transfers()).isEmpty();
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void recoveryNegationRemainsAnOpenSourceClauseRatherThanAPositiveFunction(String language) {
        String text = language.equals("de")
                ? "Die Betriebsleitung muss die Rückkehr zum Normalbetrieb nicht freigeben."
                : "The incident manager must not approve return to normal operations.";
        var design = local(text, language, "SERVICE_RECOVERY", "returnToNormal");
        assertThat(design.steps()).noneMatch(step -> step.kind() == Kind.FUNCTION);
        assertThat(design.transfers()).isEmpty();
        assertThat(design.gaps()).anySatisfy(gap -> assertThat(gap).contains(text));
        assertPartialSource(design, text);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void anExplicitSourceQuestionRemainsTheSameUnansweredQuestion(String language) {
        String question = language.equals("de") ? "Wer darf die Rückkehr freigeben?" : "Who may authorize the return?";
        var design = FunctionalDesignAnalysis.propose(question, Locale.forLanguageTag(language), null,
                prompt -> JSON.writeValueAsString(Map.of("gaps", List.of(Map.of("passage", 1, "question", question)))));
        assertThat(design.gaps()).contains("Passage 1: " + question)
                .noneMatch(gap -> gap.contains("ungrounded proposal") || gap.contains("nicht zuordenbarer Vorschlag"));
        assertThat(design.steps()).isEmpty();
        assertPartialSource(design, question);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void identicalModelStatesDoNotJoinRepeatedObjectsInDifferentCases(String language) {
        String text = language.equals("de")
                ? "Anna genehmigt den Bericht im Vorgang Alpha und Ben empfängt den Bericht im Vorgang Beta."
                : "Alice approves the report in case Alpha and Bob receives the report in case Beta.";
        String object = language.equals("de") ? "Bericht" : "report";
        var source = span(text);
        var from = new Step("S1", "", "", "approve", object, "", "approved", "", Kind.FUNCTION,
                source, new Derivation(Origin.MODEL));
        var to = new Step("S2", "", "", "receive", object, "approved", "received", "", Kind.FUNCTION,
                source, new Derivation(Origin.MODEL));
        assertThat(StateHandoffs.infer(List.of(from, to), List.of(), Set.of())).isEmpty();
        var response = JSON.createObjectNode();
        var rows = response.putArray("steps");
        for (var step : List.of(from, to)) {
            var row = rows.addObject();
            row.put("id", step.id()); row.put("passage", 1); row.put("actor", ""); row.put("role", "");
            row.put("action", step.action()); row.put("object", step.object()); row.put("inputState", step.inputState());
            row.put("outputState", step.outputState()); row.put("condition", ""); row.put("kind", "FUNCTION");
        }
        var design = FunctionalDesignAnalysis.propose(text, Locale.forLanguageTag(language), null,
                prompt -> JSON.writeValueAsString(response));
        assertThat(design.transfers()).isEmpty();
        assertThat(design.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
        assertThat(design.gaps()).anySatisfy(gap -> assertThat(gap).contains(text));
    }

    @Test void historicalStepsWithoutRecordedAuthorshipCannotCreateAnInferredTransfer() {
        var source = span("A approves the report and B receives it.");
        var from = new Step("S1", "", "", "approve", "report", "", "approved", "", Kind.FUNCTION, source);
        var to = new Step("S2", "", "", "receive", "report", "approved", "received", "", Kind.FUNCTION, source);
        assertThat(StateHandoffs.infer(List.of(from, to), List.of(), Set.of())).isEmpty();
    }

    @ParameterizedTest @CsvSource(delimiter = '|', value = {
            "de|Bevor Anna den Bericht genehmigt, empfängt Ben ihn.",
            "de|Nachdem Ben den Bericht empfangen hat, genehmigt Anna ihn.",
            "de|Zuerst empfängt Ben den Bericht, dann genehmigt Anna ihn.",
            "de|Erst empfängt Ben den Bericht, danach genehmigt Anna ihn.",
            "de|Zunächst empfängt Ben den Bericht, anschließend genehmigt Anna ihn.",
            "en|Before Alice approves the report, Bob receives it.",
            "en|After Bob receives the report, Alice approves it.",
            "en|First Bob receives the report, then Alice approves it."})
    void temporalClausesRequireExplicitHandoffsInsteadOfMatchingModelStateLabels(String language, String text) {
        String object = language.equals("de") ? "Bericht" : "report";
        var source = span(text);
        var approval = new Step("S1", "", "", "approve", object, "", "approved", "", Kind.FUNCTION,
                source, new Derivation(Origin.MODEL));
        var receipt = new Step("S2", "", "", "receive", object, "approved", "received", "", Kind.FUNCTION,
                source, new Derivation(Origin.MODEL));
        assertThat(StateHandoffs.infer(List.of(approval, receipt), List.of(), Set.of())).isEmpty();
        var response = modelSteps(approval, receipt);
        var design = FunctionalDesignAnalysis.propose(text, Locale.forLanguageTag(language), null,
                prompt -> JSON.writeValueAsString(response));
        assertThat(design.transfers()).isEmpty();
        assertThat(design.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
        assertThat(design.gaps()).anySatisfy(gap -> assertThat(gap).contains(text));

        // The source explicitly permits reception before approval. A supplied valid handoff is kept.
        var explicit = modelSteps(
                new Step("S1", "", "", "approve", object, "received", "approved", "", Kind.FUNCTION,
                        source, new Derivation(Origin.MODEL)),
                new Step("S2", "", "", "receive", object, "", "received", "", Kind.FUNCTION,
                        source, new Derivation(Origin.MODEL)));
        var transfer = explicit.putArray("transfers").addObject();
        transfer.put("fromStep", "S2"); transfer.put("toStep", "S1"); transfer.put("object", object);
        transfer.put("state", "received"); transfer.put("firstPassage", 1); transfer.put("passage", 1); transfer.put("reference", "");
        var retained = FunctionalDesignAnalysis.propose(text, Locale.forLanguageTag(language), null,
                prompt -> JSON.writeValueAsString(explicit));
        assertThat(retained.transfers()).singleElement().satisfies(edge -> {
            assertThat(edge.fromStep()).isEqualTo("S2");
            assertThat(edge.toStep()).isEqualTo("S1");
            assertThat(edge.derivation().origin()).isEqualTo(Origin.MODEL);
        });
        assertThat(retained.gaps()).isEmpty();
    }

    @Test void reviewPacketCarriesExplicitWorkflowWordingAndRegionalEnglishPrerequisites() {
        String text = "The operations manager approves return to normal operations after migration validation.";
        var fragment = new ArchitectureFragmentMatch("SERVICE_RECOVERY", ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.SUGGESTED, List.of(
                        new Role("returnToNormal", true, Finding.PRESENT, span(text)),
                        new Role("verifiedReturn", false, Finding.PRESENT, span(text), "returnToNormal")),
                List.of(new Binding("UA-1", UUID_A, "returnToNormal"), new Binding("CR-2", UUID_B, "returnToNormal")), List.of());
        var prerequisite = new PreparedRelationGraph.Hypothesis("dependency", "UA-1", UUID_A, "CR-2", UUID_B, "USES",
                List.of(), List.of("Nur nach erfolgreichem Abgleich"), "Vorschlag", "p", "r", "m", "f",
                new PreparedRelationGraph.English("Proposal", List.of("Only after successful reconciliation")));
        var context = new FunctionalReviewContext(List.of(fragment), List.of(), List.of(prerequisite), List.of());
        var packet = JSON.valueToTree(context.packet(List.of(span(text)), 0, 1, Locale.UK, List.of()));
        assertThat(packet.at("/fragments/0/sourceClauses/0/source/exactText").asString()).isEqualTo(text);
        assertThat(packet.at("/fragments/0/sourceClauses/0/reviewRole").asString()).isEqualTo("returnToNormal");
        assertThat(packet.at("/unverifiedDependencies/0/requires/0").asString()).isEqualTo("Only after successful reconciliation");
    }

    private static FunctionalDesign local(String source, String language, String family, String role) {
        return FunctionalDesignAnalysis.propose(source, Locale.forLanguageTag(language), null, null, ignored -> { },
                new FunctionalReviewContext(List.of(fragment(source, family, role)), List.of(), List.of(), List.of()));
    }

    private static void assertPartialSource(FunctionalDesign design, String source) {
        assertThat(design.matches(source)).isTrue();
        assertThat(design.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
        assertThat(design.unassessedSources()).containsExactly(span(source));
        assertThat(design.steps()).allMatch(step -> step.source().equals(span(source)));
    }

    private static tools.jackson.databind.node.ObjectNode modelSteps(Step... steps) {
        var response = JSON.createObjectNode();
        response.putArray("transfers");
        response.putArray("gaps");
        var rows = response.putArray("steps");
        for (var step : steps) {
            var row = rows.addObject();
            row.put("id", step.id()); row.put("passage", 1); row.put("actor", step.actor()); row.put("role", step.role());
            row.put("action", step.action()); row.put("object", step.object()); row.put("inputState", step.inputState());
            row.put("outputState", step.outputState()); row.put("condition", step.condition()); row.put("kind", step.kind().name());
        }
        return response;
    }

    private Step step(String id, String action, String input, String output, SourceSpan source) {
        return new Step(id,"","",action,"report",input,output,"",Kind.FUNCTION,source,new Derivation(Origin.MODEL));
    }
}
