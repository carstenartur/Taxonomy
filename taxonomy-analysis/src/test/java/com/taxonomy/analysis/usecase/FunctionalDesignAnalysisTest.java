package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.*;
import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class FunctionalDesignAnalysisTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ORIGINAL = "Die Kanzlei versendet die Akte. Die Prüferin liest sie. Ein Gast darf sie nicht lesen.";
    private static Map<String,Object> step(String id, int passage, String actor, String object, String input, String output, String kind) {
        return Map.of("id",id, "passage",passage, "actor",actor,"object",object,"action",kind.equals("PROHIBITION") ? "Zugriff verweigern" : "Akte bearbeiten",
                "inputState",input,"outputState",output,"condition","","role","","kind",kind);
    }
    private static String packet(String original, boolean ambiguous, String reference) {
        var sender = step("S1",1,"Die Kanzlei","die Akte","Vorbereitet","Akte übergeben","FUNCTION");
        int receiving = ambiguous ? 3 : 2;
        var receiver = step("S2",receiving,"Die Prüferin","sie","Akte übergeben","Gelesen","FUNCTION");
        var denied = step("S3",receiving + 1,"Ein Gast","sie","","","PROHIBITION");
        var items = new java.util.ArrayList<>(List.of(sender,receiver,denied));
        if (ambiguous) items.add(step("S4",2,"Die Kanzlei","die Rechnung","","Rechnung übergeben","FUNCTION"));
        var transfer = Map.of("fromStep","S1","toStep","S2","object","die Akte","state","Akte übergeben",
                "firstPassage",1,"passage",receiving,"reference",reference);
        return JSON.writeValueAsString(Map.of("steps",items,"transfers",List.of(transfer),"gaps",List.of()));
    }

    @Test
    void aDocumentationObligationCannotSendOrReceiveAnApprovalButRealParticipantsCan() {
        String documentation = "Ein Vorschlag muss die Freigabe und ihre Voraussetzungen ausweisen.";
        String original = documentation + " Die Leitung erteilt die Freigabe und das Büro erfasst die Freigabe.";
        var steps = List.of(step("S1", 1, "Ein Vorschlag", "die Freigabe", "", "erteilt", "FUNCTION"),
                step("S2", 1, "Vorschlag", "die Freigabe", "erteilt", "", "FUNCTION"),
                step("S3", 2, "Die Leitung", "die Freigabe", "", "erteilt", "FUNCTION"),
                step("S4", 2, "das Büro", "die Freigabe", "erteilt", "erfasst", "FUNCTION"));
        var links = List.of(
                Map.of("fromStep", "S1", "toStep", "S2", "object", "die Freigabe", "state", "erteilt",
                        "firstPassage", 1, "passage", 1, "reference", ""),
                Map.of("fromStep", "S3", "toStep", "S4", "object", "die Freigabe", "state", "erteilt",
                        "firstPassage", 2, "passage", 2, "reference", ""));
        var design = FunctionalDesignAnalysis.propose(original, Locale.GERMAN, null,
                prompt -> JSON.writeValueAsString(Map.of("steps", steps, "transfers", links, "gaps", List.of())));
        assertThat(design.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S3", "S4");
        assertThat(design.transfers()).singleElement().satisfies(link -> {
            assertThat(link.fromStep()).isEqualTo("S3");
            assertThat(link.toStep()).isEqualTo("S4");
        });
        assertThat(design.unassessedSources()).extracting(s -> s.exactText()).containsExactly(documentation);
        assertThat(design.gaps()).anyMatch(gap -> gap.contains("Dokumentationspflicht"));
        assertThat(design.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
    }

    @Test
    void keepConstraintsImplicitRolesAndOperationalComponentsEvenWithSimilarNames() {
        String original = "The architecture model shall describe the route. The model must predict the route. "
                + "The proposal service must list the route. The route must be verified.";
        var steps = List.of(step("S1", 1, "The architecture model", "the route", "", "", "CONSTRAINT"),
                step("S2", 2, "The model", "the route", "", "", "FUNCTION"),
                step("S3", 3, "The proposal service", "the route", "", "", "FUNCTION"),
                step("S4", 4, "", "The route", "", "", "FUNCTION"));
        var design = FunctionalDesignAnalysis.propose(original, Locale.ENGLISH, null,
                prompt -> JSON.writeValueAsString(Map.of("steps", steps, "transfers", List.of(), "gaps", List.of())));
        assertThat(design.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S1", "S2", "S3", "S4");
        assertThat(design.steps().getFirst().kind()).isEqualTo(RequirementDuty.Kind.CONSTRAINT);
        assertThat(design.unassessedSources()).isEmpty();
    }

    @Test
    void implicitPlanningRolesCannotTurnADocumentationDutyIntoAnOperationalHandoff() {
        String original = "Die Spezifikation muss die beteiligten Stellen ausweisen.";
        var steps = List.of(step("S1", 1, "", "Stellen", "", "zugeordnet", "FUNCTION"),
                step("S2", 1, "", "Stellen", "zugeordnet", "", "FUNCTION"),
                step("S3", 1, "", "Stellen", "", "", "CONSTRAINT"));
        var link = Map.of("fromStep", "S1", "toStep", "S2", "object", "Stellen", "state", "zugeordnet",
                "firstPassage", 1, "passage", 1, "reference", "");
        var design = FunctionalDesignAnalysis.propose(original, Locale.GERMAN, null, prompt ->
                JSON.writeValueAsString(Map.of("steps", steps, "transfers", List.of(link), "gaps", List.of())));
        assertThat(design.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S3");
        assertThat(design.transfers()).isEmpty();
        assertThat(design.unassessedSources()).extracting(s -> s.exactText()).containsExactly(original);
    }

    @Test
    void spacingAfterTheModalDoesNotChangeTheDocumentationDuty() {
        String original = "Der Entwurf muss" + "\t".repeat(10000) + "die Route darstellen.";
        var design = FunctionalDesignAnalysis.propose(original, Locale.GERMAN, null, prompt ->
                JSON.writeValueAsString(Map.of("steps", List.of(step("S1", 1, "Der Entwurf", "die Route", "", "", "FUNCTION")),
                        "transfers", List.of(), "gaps", List.of())));
        assertThat(design.steps()).isEmpty();
        assertThat(design.gaps()).anyMatch(gap -> gap.contains("Dokumentationspflicht"));
    }

    @Test
    void keepImplicitOperationalRolesInMixedPassagesAndNamedServices() {
        String original = "The proposal must identify the route. The proposal must describe the route; the route must be verified. "
                + "The specification shall describe how the route must be checked. The proposal service must list the route.";
        var steps = java.util.stream.IntStream.rangeClosed(1, 4)
                .mapToObj(i -> step("S" + i, i, "", "the route", "", "", "FUNCTION")).toList();
        var design = FunctionalDesignAnalysis.propose(original, Locale.ENGLISH, null, prompt ->
                JSON.writeValueAsString(Map.of("steps", steps, "transfers", List.of(), "gaps", List.of())));
        assertThat(design.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S2", "S3", "S4");
        assertThat(design.unassessedSources()).extracting(s -> s.exactText()).containsExactly("The proposal must identify the route.");
    }

    @Test
    void anOperationalSiblingDoesNotDischargeAnOpenDocumentationReview() {
        String original = "The proposal must describe the approval path; the clerk must record the approval.";
        var spans = FunctionalDesign.passages(original, Locale.ENGLISH);
        var document = step("S1", 1, "The proposal", "the approval path", "", "", "FUNCTION");
        var clerk = step("S2", 1, "the clerk", "the approval", "", "recorded", "FUNCTION");
        var response = JSON.writeValueAsString(Map.of("steps", List.of(document, clerk), "transfers", List.of(), "gaps", List.of()));
        for (var order : List.of(List.of(document, clerk), List.of(clerk, document))) {
            var fresh = FunctionalDesignAnalysis.propose(original, Locale.ENGLISH, null, prompt ->
                    JSON.writeValueAsString(Map.of("steps", order, "transfers", List.of(), "gaps", List.of())));
            assertThat(fresh.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S2");
            assertThat(fresh.unassessedSources()).containsExactlyElementsOf(spans);
            assertThat(fresh.fullyAssessed(original)).isFalse();
        }

        var journal = mock(AnalysisCheckpointSession.Store.class);
        when(journal.prepare(any())).thenAnswer(call -> new AnalysisCheckpointSession.Checkpoint(
                call.getArgument(0), "ATTEMPT", null));
        var llm = mock(com.taxonomy.analysis.service.LlmService.class);
        when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        var sibling = step("S3", 1, "the clerk", "the approval", "recorded", "filed", "FUNCTION");
        var review = step("S4", 1, "The proposal", "the approval path", "", "", "CONSTRAINT");
        when(llm.callLlmRaw(anyString(), any())).thenReturn(
                JSON.writeValueAsString(Map.of("steps", List.of(sibling), "transfers", List.of(), "gaps", List.of())),
                JSON.writeValueAsString(Map.of("steps", List.of(review), "transfers", List.of(), "gaps", List.of())));
        var service = new FunctionalDesignAnalysis(llm, mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class));
        var command = new AnalyzeRequirementCommand(original, true, 20, "CUSTOM_OPENAI", "editor",
                new com.taxonomy.workspace.service.WorkspaceContext("editor", "review", "draft"))
                .withAnalysisLanguage(AnalysisLanguage.ENGLISH);
        var result = new AnalysisResult();
        result.setFunctionalDesign(FunctionalDesignAnalysis.propose(original, Locale.ENGLISH, null, prompt -> response));
        try (var session = new AnalysisCheckpointSession(journal)) {
            // Restored results without access to the original reply must not silently retry.
            service.complete(command, result);
            verify(llm, never()).callLlmRaw(anyString(), any());
            when(journal.functionalAnswers()).thenReturn(List.of(new AnalysisCheckpointSession.FunctionalAnswer(spans, response, true)));
            when(journal.pendingFunctionalPackets()).thenReturn(List.of(spans));
            service.complete(command, result);
            assertThat(result.getFunctionalDesign().steps()).extracting(FunctionalDesign.Step::id).containsExactly("S2", "S3");
            assertThat(result.getFunctionalDesign().unassessedSources()).containsExactlyElementsOf(spans);
            verify(journal).finish(any(), eq("UNASSESSED"), any());
            verify(llm).callLlmRaw(anyString(), any());

            service.complete(command, result);
            assertThat(result.getFunctionalDesign().steps()).extracting(FunctionalDesign.Step::id).containsExactly("S2", "S3", "S4");
            assertThat(result.getFunctionalDesign().fullyAssessed(original)).isTrue();
            assertThat(result.getFunctionalDesign().gaps()).isEmpty();
            verify(llm, times(2)).callLlmRaw(anyString(), any());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void operationalDiagramDisplayRemainsASourceBoundFunction(boolean german) {
        String original = german ? "Das Diagramm muss die aktuellen Sensordaten jede Sekunde darstellen."
                : "The diagram must show live sensor values every second.";
        String actor = german ? "Das Diagramm" : "The diagram";
        String object = german ? "die aktuellen Sensordaten" : "live sensor values";
        String role = german ? "Anzeige" : "Display";
        String action = german ? "Aktuelle Sensordaten jede Sekunde darstellen" : "Show live sensor values every second";
        var display = Map.of("id", "S1", "passage", 1, "actor", actor, "role", role, "action", action,
                "object", object, "inputState", "", "outputState", "", "condition", "", "kind", "FUNCTION");
        String response = JSON.writeValueAsString(Map.of("steps", List.of(display), "transfers", List.of(), "gaps", List.of()));
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var design = FunctionalDesignAnalysis.propose(original, german ? Locale.GERMAN : Locale.ENGLISH, null,
                prompt -> { calls.incrementAndGet(); return response; });
        var span = new com.taxonomy.reformulation.Statement.SourceSpan(0, original.length(), original);
        var expected = new FunctionalDesign.Step("S1", actor, role, action, object, "", "", "",
                RequirementDuty.Kind.FUNCTION, span, new FunctionalDesign.Derivation(FunctionalDesign.Origin.MODEL));
        assertThat(calls).hasValue(1);
        assertThat(design.sourceSha256()).isEqualTo(com.taxonomy.identity.StableIdentityHash.sha256(original));
        assertThat(design.steps()).containsExactly(expected);
        assertThat(design.transfers()).isEmpty();
        assertThat(design.unassessedSources()).isEmpty();
        assertThat(design.gaps()).isEmpty();
        assertThat(design.clarifications()).isEmpty();
        assertThat(design.status()).isEqualTo(FunctionalDesign.Status.PROPOSED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"The architecture diagram", "The design diagram", "Das Architekturdiagramm", "Das Entwurfsdiagramm"})
    void qualifiedDesignDiagramsRemainDocumentationObligations(String actor) {
        boolean german = actor.startsWith("Das ");
        String object = german ? "den Freigabeweg" : "the approval route";
        String original = actor + (german ? " muss den Freigabeweg darstellen." : " must show the approval route.");
        var inventedAction = new java.util.HashMap<>(step("S1", 1, actor, object, "", "", "FUNCTION"));
        inventedAction.put("action", german ? "Freigabe erteilen" : "Grant approval");
        var design = FunctionalDesignAnalysis.propose(original, german ? Locale.GERMAN : Locale.ENGLISH, null,
                prompt -> JSON.writeValueAsString(Map.of("steps", List.of(inventedAction), "transfers", List.of(), "gaps", List.of())));
        assertThat(design.steps()).isEmpty();
        assertThat(design.transfers()).isEmpty();
        assertThat(design.unassessedSources()).containsExactly(
                new com.taxonomy.reformulation.Statement.SourceSpan(0, original.length(), original));
        assertThat(design.gaps()).anyMatch(gap -> gap.contains(german ? "Dokumentationspflicht" : "documentation obligation"));
        assertThat(design.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
    }

    @Test
    void aModelDutyCannotRestoreADocumentAsAnOperationalActor() {
        String original = "The design document must describe the route.";
        var span = FunctionalDesign.passages(original, Locale.ENGLISH).getFirst();
        var duty = new RequirementDuty("retained-duty", span, RequirementDuty.Kind.FUNCTION, RequirementDuty.Origin.MODEL,
                "The design document", "the route", "", "Review the route.", RequirementDuty.State.OPEN, List.of());
        var evidence = new RequirementEvidenceRegister(RequirementEvidenceRegister.CURRENT_VERSION,
                com.taxonomy.identity.StableIdentityHash.sha256(original), List.of(), List.of(), "TIME_LIMIT", List.of(duty));
        var design = FunctionalDesignAnalysis.propose(original, Locale.ENGLISH, evidence, null);
        assertThat(design.steps()).isEmpty();
        assertThat(design.unassessedSources()).containsExactly(span);
    }

    @Test
    void replayLeavesNewlyRejectedStepsOpenWithoutReaskingOrRewritingFrozenHistory() {
        String original = "The proposal must identify the route.";
        var spans = FunctionalDesign.passages(original, Locale.ENGLISH);
        var response = JSON.writeValueAsString(Map.of(
                "steps", List.of(step("S1", 1, "The proposal", "the route", "", "", "FUNCTION")),
                "transfers", List.of(), "gaps", List.of()));
        var journal = mock(AnalysisCheckpointSession.Store.class);
        when(journal.functionalAnswers()).thenReturn(List.of(new AnalysisCheckpointSession.FunctionalAnswer(spans, response, false)));
        var command = new AnalyzeRequirementCommand(original, true, 20, "CUSTOM_OPENAI", "editor",
                new com.taxonomy.workspace.service.WorkspaceContext("editor", "review", "draft"))
                .withAnalysisLanguage(AnalysisLanguage.ENGLISH);
        var llm = mock(com.taxonomy.analysis.service.LlmService.class);
        when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        var service = new FunctionalDesignAnalysis(llm, mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class));
        var result = new AnalysisResult();
        var pending = FunctionalDesignAnalysis.propose(original, Locale.ENGLISH, null, null);
        var historic = new FunctionalDesign.Step("S1", "The proposal", "", "Akte bearbeiten", "the route", "", "", "",
                RequirementDuty.Kind.FUNCTION, spans.getFirst(), new FunctionalDesign.Derivation(FunctionalDesign.Origin.MODEL));
        var frozen = new FunctionalDesign(pending.sourceSha256(), FunctionalDesign.Status.PROPOSED,
                List.of(historic), List.of(), List.of(), List.of());
        try (var session = new AnalysisCheckpointSession(journal)) {
            result.setFunctionalDesign(pending);
            service.complete(command, result);
            assertThat(result.getFunctionalDesign().steps()).isEmpty();
            assertThat(result.getFunctionalDesign().unassessedSources()).containsExactlyElementsOf(spans);
            assertThat(result.getFunctionalDesign().gaps()).anyMatch(gap -> gap.contains("documentation obligation"));
            result.setFunctionalDesign(frozen);
            service.complete(command, result);
            assertThat(result.getFunctionalDesign()).isEqualTo(frozen);
        }
        verify(journal, never()).prepare(any());
        verify(llm, never()).callLlmRaw(anyString(), any());

        // A separately authorized retry must remain possible for the same unassessed source.
        when(journal.pendingFunctionalPackets()).thenReturn(List.of(spans));
        when(journal.prepare(any())).thenAnswer(call -> new AnalysisCheckpointSession.Checkpoint(
                call.getArgument(0), "ATTEMPT", null));
        when(llm.callLlmRaw(anyString(), any())).thenReturn(JSON.writeValueAsString(Map.of(
                "steps", List.of(step("S2", 1, "The proposal", "the route", "", "", "CONSTRAINT")),
                "transfers", List.of(), "gaps", List.of())));
        try (var session = new AnalysisCheckpointSession(journal)) {
            result.setFunctionalDesign(pending);
            service.complete(command, result);
            assertThat(result.getFunctionalDesign().steps()).extracting(FunctionalDesign.Step::kind)
                    .containsExactly(RequirementDuty.Kind.CONSTRAINT);
            assertThat(result.getFunctionalDesign().unassessedSources()).isEmpty();
        }
        verify(llm).callLlmRaw(anyString(), any());
    }

    @Test
    void anEmptyPartialCanResumeInsteadOfPermanentlyFreezingUnassessedSources() {
        var llm = mock(com.taxonomy.analysis.service.LlmService.class);
        var budget = mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class);
        when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        when(llm.callLlmRaw(anyString(), any())).thenReturn(packet(ORIGINAL, false, "die Akte. Die Prüferin liest sie"));
        var result = new AnalysisResult();
        result.setFunctionalDesign(FunctionalDesignAnalysis.propose(ORIGINAL, Locale.GERMAN, null, null));
        var command = new AnalyzeRequirementCommand(ORIGINAL, true, 20, "CUSTOM_OPENAI", "editor",
                new com.taxonomy.workspace.service.WorkspaceContext("editor", "review", "draft"))
                .withAnalysisLanguage(AnalysisLanguage.GERMAN);

        new FunctionalDesignAnalysis(llm, budget).complete(command, result);

        assertThat(result.getFunctionalDesign().steps()).hasSize(3);
        assertThat(result.getFunctionalDesign().unassessedSources()).isEmpty();
        verify(llm).callLlmRaw(anyString(), any());
    }

    @Test
    void aStopRetainsCompletedPacketsAndContinuationOnlyAsksForTheMissingSource() {
        String source = "Eins. Zwei. Drei. Vier. Fünf. Sechs. Die Kanzlei versendet die Akte.";
        var llm = mock(com.taxonomy.analysis.service.LlmService.class);
        var budget = mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class);
        when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        var firstPacket = java.util.stream.IntStream.rangeClosed(1, 6)
                .mapToObj(n -> step("S" + n, n, "", "", "", "", "CONSTRAINT")).toList();
        when(llm.callLlmRaw(anyString(), any()))
                .thenReturn(JSON.writeValueAsString(Map.of("steps", firstPacket, "transfers", List.of(), "gaps", List.of())))
                .thenThrow(new com.taxonomy.analysis.service.AnalysisStoppedException(
                        com.taxonomy.analysis.service.AnalysisStoppedException.Reason.TIME_LIMIT));
        var command = new AnalyzeRequirementCommand(source, true, 20, "CUSTOM_OPENAI", "editor",
                new com.taxonomy.workspace.service.WorkspaceContext("editor", "review", "draft"))
                .withAnalysisLanguage(AnalysisLanguage.GERMAN);
        var service = new FunctionalDesignAnalysis(llm, budget);
        var result = new AnalysisResult();

        assertThatThrownBy(() -> service.complete(command, result))
                .isInstanceOf(com.taxonomy.analysis.service.AnalysisStoppedException.class);
        assertThat(result.getFunctionalDesign()).isNotNull();
        assertThat(result.getFunctionalDesign().steps()).hasSize(6);
        assertThat(result.getFunctionalDesign().unassessedSources()).extracting(s -> s.exactText())
                .containsExactly("Die Kanzlei versendet die Akte.");
        var accepted = result.getFunctionalDesign().steps();

        reset(llm);
        when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        when(llm.callLlmRaw(anyString(), any())).thenReturn(JSON.writeValueAsString(Map.of("steps", List.of(
                step("S7", 7, "Die Kanzlei", "die Akte", "", "Versendet", "FUNCTION")), "transfers", List.of(), "gaps", List.of())));
        result.setStatus("SUCCESS"); result.setErrorMessage(null);
        service.complete(command, result);

        assertThat(result.getFunctionalDesign().steps()).containsAll(accepted).hasSize(7);
        assertThat(result.getFunctionalDesign().unassessedSources()).isEmpty();
        var sent = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(llm).callLlmRaw(sent.capture(), any());
        assertThat(JSON.readTree(sent.getValue().split("\nINPUT\n", 2)[1]).path("passages").propertyNames())
                .containsExactly("7");
    }

    @Test
    void acceptedAnswersReplayOnlyForTheExactSourceWithoutAnotherProviderOrRelationBudgetCall() {
        var llm = mock(com.taxonomy.analysis.service.LlmService.class);
        var budget = mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class);
        when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        when(llm.callLlmRaw(anyString(), any())).thenReturn(packet(ORIGINAL, false, "die Akte. Die Prüferin liest sie"));
        var saved = new java.util.HashMap<String, com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint>();
        var journal = new com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Store() {
            public com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint prepare(
                    com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question) {
                return saved.getOrDefault(question.key(), new com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint(
                        question, "ATTEMPT", null));
            }
            public void finish(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question, String state, LlmCallDetail detail) {
                saved.put(question.key(), new com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint(question, state, detail));
            }
            public void checkActive() { }
            public void beforeRelationCall(int maximum) { throw new AssertionError("Functional analysis cannot consume a relation grant"); }
        };
        var command = new AnalyzeRequirementCommand(ORIGINAL, true, 20, "CUSTOM_OPENAI", "editor",
                new com.taxonomy.workspace.service.WorkspaceContext("editor", "review", "draft"))
                .withAnalysisLanguage(AnalysisLanguage.GERMAN);
        var service = new FunctionalDesignAnalysis(llm, budget);
        var first = new AnalysisResult(); var replayed = new AnalysisResult();
        try (var session = new com.taxonomy.analysis.recovery.AnalysisCheckpointSession(journal)) {
            service.complete(command, first);
            service.complete(command, replayed);
            verify(llm).callLlmRaw(anyString(), any());
            String changed = " " + ORIGINAL;
            var shifted = new AnalysisResult();
            service.complete(new AnalyzeRequirementCommand(changed, true, 20, "CUSTOM_OPENAI", "editor",
                    command.workspaceContext()).withAnalysisLanguage(AnalysisLanguage.GERMAN), shifted);
            assertThat(shifted.getFunctionalDesign().matches(changed)).isTrue();
            assertThat(shifted.getFunctionalDesign().steps().getFirst().source().start()).isEqualTo(1);
        }
        assertThat(replayed.getFunctionalDesign()).isEqualTo(first.getFunctionalDesign());
        assertThat(saved.values()).hasSize(2).allSatisfy(checkpoint -> {
            assertThat(checkpoint.state()).isEqualTo("SUCCESS");
            assertThat(checkpoint.question().key()).startsWith("F");
            assertThat(checkpoint.detail().getScores()).isEmpty();
        });
        verify(llm, times(2)).callLlmRaw(anyString(), any());
    }

    @Test
    void aRejectedFunctionalSiblingDoesNotDiscardTheAcceptedSourceOrRepeatItsAnswer() {
        String source = "A clerk sends the map.";
        var llm = mock(com.taxonomy.analysis.service.LlmService.class);
        var budget = mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class);
        when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        when(llm.callLlmRaw(anyString(), any())).thenReturn(JSON.writeValueAsString(Map.of("steps", List.of(
                step("S1", 1, "An invented actor", "the map", "", "", "FUNCTION"),
                step("S2", 1, "A clerk", "the map", "Map ready", "Map delivered", "FUNCTION")),
                "transfers", List.of(), "gaps", List.of())));
        var command = new AnalyzeRequirementCommand(source, true, 20, "CUSTOM_OPENAI", "editor",
                new com.taxonomy.workspace.service.WorkspaceContext("editor", "review", "draft"));
        var service = new FunctionalDesignAnalysis(llm, budget);
        var first = new AnalysisResult(); var replay = new AnalysisResult();
        try (var journal = new com.taxonomy.analysis.recovery.RecoveryCheckpointPersistenceProbe.Journal();
                var session = new com.taxonomy.analysis.recovery.AnalysisCheckpointSession(journal)) {
            service.complete(command, first);
            service.complete(command, replay);
            assertThat(journal.checkpoints().values()).singleElement().satisfies(checkpoint ->
                    assertThat(checkpoint.state()).isEqualTo("SUCCESS"));
        }
        assertThat(first.getFunctionalDesign().steps()).singleElement().satisfies(step -> {
            assertThat(step.id()).isEqualTo("S2"); assertThat(step.source().exactText()).isEqualTo(source);
        });
        assertThat(replay.getFunctionalDesign()).isEqualTo(first.getFunctionalDesign());
        verify(llm).callLlmRaw(anyString(), any());
    }

    @Test
    void deadlineAfterACompletedResponseRetainsThatPacketAndDoesNotCallForTheNextPassage() {
        String source = "One. Two. Three. Four. Five. Six. Seven.";
        var now = new java.util.concurrent.atomic.AtomicLong();
        var llm = mock(com.taxonomy.analysis.service.LlmService.class);
        var budget = mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class);
        when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        var steps = java.util.stream.IntStream.rangeClosed(1, 6)
                .mapToObj(n -> step("S" + n, n, "", "", "", "", "CONSTRAINT")).toList();
        when(llm.callLlmRaw(anyString(), any())).thenAnswer(call -> {
            now.set(1000);
            return JSON.writeValueAsString(Map.of("steps", steps, "transfers", List.of(), "gaps", List.of()));
        });
        var result = new AnalysisResult();
        var command = new AnalyzeRequirementCommand(source, true, 20, "CUSTOM_OPENAI", "editor",
                new com.taxonomy.workspace.service.WorkspaceContext("editor", "review", "draft"));
        var guard = new com.taxonomy.analysis.service.AnalysisMemoryGuard(
                new com.taxonomy.analysis.service.AnalysisMemoryGuard.Policy(80, 92, 16 * 1024 * 1024, 5000, 1000),
                () -> new com.taxonomy.analysis.service.AnalysisMemoryGuard.Sample(64 * 1024 * 1024, 512 * 1024 * 1024), now::get);
        try (var run = com.taxonomy.analysis.service.AnalysisRunControl.worker("deadline", () -> false, guard)) {
            assertThatThrownBy(() -> new FunctionalDesignAnalysis(llm, budget).complete(command, result))
                    .isInstanceOfSatisfying(com.taxonomy.analysis.service.AnalysisStoppedException.class,
                            stop -> assertThat(stop.reason()).isEqualTo(com.taxonomy.analysis.service.AnalysisStoppedException.Reason.TIME_LIMIT));
        }
        assertThat(result.getFunctionalDesign().steps()).hasSize(6);
        assertThat(result.getFunctionalDesign().unassessedSources()).extracting(s -> s.exactText()).containsExactly("Seven.");
        verify(llm).callLlmRaw(anyString(), any());
    }

    @Test
    void cancellationCannotStartAnotherCallForAnEmptyPartial() {
        var llm = mock(com.taxonomy.analysis.service.LlmService.class);
        var budget = mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class);
        when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        var result = new AnalysisResult();
        result.setFunctionalDesign(FunctionalDesignAnalysis.propose(ORIGINAL, Locale.GERMAN, null, null));
        var command = new AnalyzeRequirementCommand(ORIGINAL, true, 20, "CUSTOM_OPENAI", "editor",
                new com.taxonomy.workspace.service.WorkspaceContext("editor", "review", "draft"));
        var guard = mock(com.taxonomy.analysis.service.AnalysisMemoryGuard.class);
        try (var run = com.taxonomy.analysis.service.AnalysisRunControl.worker("cancelled", () -> true, guard)) {
            assertThatThrownBy(() -> new FunctionalDesignAnalysis(llm, budget).complete(command, result))
                    .isInstanceOfSatisfying(com.taxonomy.analysis.service.AnalysisStoppedException.class,
                            stop -> assertThat(stop.reason()).isEqualTo(com.taxonomy.analysis.service.AnalysisStoppedException.Reason.CANCELLED));
        }
        assertThat(result.getFunctionalDesign().matches(ORIGINAL)).isTrue();
        assertThat(result.getFunctionalDesign().steps()).isEmpty();
        verify(llm, never()).callLlmRaw(anyString(), any());
    }

    @Test
    void evidenceOnlyCompletionKeepsPositiveDutiesAndProhibitionsWithoutRepeatingOrChangingTheirSource() {
        String source = ORIGINAL + " Die Kanzlei archiviert die Akte.";
        var llm = mock(com.taxonomy.analysis.service.LlmService.class);
        var budget = mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class);
        when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        when(llm.callLlmRaw(anyString(), any())).thenReturn(packet(ORIGINAL, false, "die Akte. Die Prüferin liest sie"));
        var command = new AnalyzeRequirementCommand(source, true, 20, "CUSTOM_OPENAI", "editor",
                new com.taxonomy.workspace.service.WorkspaceContext("editor", "review", "draft"))
                .withAnalysisLanguage(AnalysisLanguage.GERMAN);
        var service = new FunctionalDesignAnalysis(llm, budget);
        var result = new AnalysisResult(); service.complete(command, result);
        var accepted = result.getFunctionalDesign();
        var quote = new com.taxonomy.reformulation.Statement.SourceSpan(ORIGINAL.length() + 1, source.length(),
                "Die Kanzlei archiviert die Akte.");
        var duty = new RequirementDuty("retained-duty", quote, RequirementDuty.Kind.FUNCTION, RequirementDuty.Origin.MODEL,
                "Die Kanzlei", "die Akte", "", "Die Akte ist archiviert.", RequirementDuty.State.OPEN, List.of());
        result.setRequirementEvidence(new RequirementEvidenceRegister(RequirementEvidenceRegister.CURRENT_VERSION,
                accepted.sourceSha256(), List.of(), List.of(), "TIME_LIMIT", List.of(duty)));
        result.setErrorMessage("TIME_LIMIT: relation evaluation stopped");

        service.retain(command, result);
        service.retain(command, result);

        assertThat(result.getFunctionalDesign().steps()).containsAll(accepted.steps()).hasSize(4);
        assertThat(result.getFunctionalDesign().transfers()).containsExactlyElementsOf(accepted.transfers());
        assertThat(result.getFunctionalDesign().steps().getLast()).satisfies(step -> {
            assertThat(step.source()).isEqualTo(quote);
            assertThat(step.kind()).isEqualTo(RequirementDuty.Kind.FUNCTION);
            assertThat(step.derivation().origin()).isEqualTo(FunctionalDesign.Origin.DUTY);
        });
        assertThat(result.getFunctionalDesign().steps().get(2).kind()).isEqualTo(RequirementDuty.Kind.PROHIBITION);
        verify(llm).callLlmRaw(anyString(), any());
    }

    @Test
    void laterPacketKeepsOpeningScopeAndBoundarySourcesWithoutReissuingEarlierSteps() {
        String source = "Für dieselbe Akte. Zwei. Drei. Vier. Fünf. Die Kanzlei sendet die Akte. Die Prüferin liest sie.";
        var prompts = new java.util.ArrayList<String>();
        var draft = FunctionalDesignAnalysis.propose(source, Locale.GERMAN, null, prompt -> {
            prompts.add(prompt);
            var step = step("S1", 6, "Die Kanzlei", "die Akte", "", "Übergeben", "FUNCTION");
            if (prompts.size() == 1) {
                var invalid = step("S2", 6, "Unbelegter Akteur", "die Akte", "", "", "FUNCTION");
                var kept = step("S3", 5, "", "", "", "", "CONSTRAINT");
                return JSON.writeValueAsString(Map.of("steps",List.of(step, invalid, kept)));
            }
            var prior = step("S2", 6, "Die Kanzlei", "die Akte", "", "Geändert", "FUNCTION");
            var recipient = step("S4", 7, "Die Prüferin", "sie", "Übergeben", "Gelesen", "FUNCTION");
            var transfer = Map.of("fromStep", "S1", "toStep", "S4", "object", "die Akte", "state", "Übergeben",
                    "firstPassage", 6, "passage", 7, "reference", "die Akte. Die Prüferin liest sie");
            return JSON.writeValueAsString(Map.of("steps", List.of(prior,recipient), "transfers", List.of(transfer)));
        });
        assertThat(prompts).hasSize(2);
        var second = JSON.readTree(prompts.getLast().split("\nINPUT\n", 2)[1]);
        assertThat(second.path("nextStepId").asString()).isEqualTo("S4");
        assertThat(second.path("contextPassages").propertyNames()).containsExactlyInAnyOrder("1","4","5","6");
        assertThat(second.at("/contextPassages/1").asString()).isEqualTo("Für dieselbe Akte.");
        assertThat(second.path("passages").propertyNames()).containsExactly("7");
        assertThat(draft.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S1", "S3", "S4");
        assertThat(draft.transfers()).hasSize(1);
    }

    @Test
    void contextThatExceedsTheProviderLimitIsRemovedBeforeDispatchWithoutLosingCurrentSource() {
        String source = "Erstens. Zweitens. Drittens. Viertens. Fünftens. Sechstens. Vollständiger Schlusssatz.";
        var llm = org.mockito.Mockito.mock(com.taxonomy.analysis.service.LlmService.class);
        var budget = org.mockito.Mockito.mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class);
        org.mockito.Mockito.when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        org.mockito.Mockito.when(budget.requireWithinBudget(org.mockito.ArgumentMatchers.contains("\"contextPassages\":"),
                org.mockito.ArgumentMatchers.anyString())).thenThrow(com.taxonomy.analysis.service.PromptBudgetExceededException.class);
        var service = new FunctionalDesignAnalysis(llm, budget);
        var context = new com.taxonomy.workspace.service.WorkspaceContext("editor","review","draft");
        var result = new AnalysisResult();
        service.complete(new AnalyzeRequirementCommand(source,true,20,"CUSTOM_OPENAI","editor",context)
                .withAnalysisLanguage(AnalysisLanguage.GERMAN), result);
        var sent = org.mockito.ArgumentCaptor.forClass(String.class);
        var options = org.mockito.ArgumentCaptor.forClass(com.taxonomy.analysis.service.LlmCompletionOptions.class);
        org.mockito.Mockito.verify(llm,org.mockito.Mockito.times(2)).callLlmRaw(sent.capture(), options.capture());
        assertThat(sent.getValue()).contains("Vollständiger Schlusssatz.").doesNotContain("\"contextPassages\":");
        var first = JSON.valueToTree(options.getAllValues().getFirst().schema()).path("properties");
        var last = JSON.valueToTree(options.getValue().schema()).path("properties");
        for (String section : List.of("steps", "transfers", "gaps")) {
            assertThat(first.path(section).at("/items/properties/passage/enum"))
                    .isEqualTo(JSON.valueToTree(List.of(1, 2, 3, 4, 5, 6)));
            assertThat(last.path(section).at("/items/properties/passage/enum")).isEqualTo(JSON.valueToTree(List.of(7)));
            assertThat(last.path(section).path("maxItems").asInt()).isEqualTo(16);
            assertThat(last.path(section).has("minItems")).isFalse();
        }
        assertThat(last.at("/transfers/items/properties/firstPassage/enum")).isEqualTo(JSON.valueToTree(List.of(4, 5, 6, 7)));
        assertThat(options.getValue().maxOutputTokens()).isEqualTo(4096);
        verify(budget).requireWithinBudget(eq(options.getValue().budgetText(sent.getValue())), anyString());
    }

    @Test
    void explicitArchitectureDispatchUsesTheSelectedProviderOnceAndSkipsTheCheapScoringRequest() {
        var llm = org.mockito.Mockito.mock(com.taxonomy.analysis.service.LlmService.class);
        var budget = org.mockito.Mockito.mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class);
        org.mockito.Mockito.when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        org.mockito.Mockito.when(llm.callLlmRaw(org.mockito.ArgumentMatchers.contains("functional_design_v1"),
                org.mockito.ArgumentMatchers.any())).thenReturn(packet(ORIGINAL,false,"die Akte. Die Prüferin liest sie"));
        var service = new FunctionalDesignAnalysis(llm,budget);
        var context = new com.taxonomy.workspace.service.WorkspaceContext("editor","review","draft");
        var result = new AnalysisResult();
        var quick = new AnalyzeRequirementCommand(ORIGINAL,false,20,"CUSTOM_OPENAI","editor",context);
        service.complete(quick,result);
        assertThat(result.getFunctionalDesign()).isNull();
        var command = new AnalyzeRequirementCommand(ORIGINAL,true,20,"CUSTOM_OPENAI","editor",context)
                .withAnalysisLanguage(AnalysisLanguage.GERMAN);
        service.completeBound(command,result);
        service.completeBound(command,result);
        assertThat(result.getFunctionalDesign().transfers()).hasSize(1);
        org.mockito.Mockito.verify(llm).callLlmRaw(org.mockito.ArgumentMatchers.contains("functional_design_v1"),
                org.mockito.ArgumentMatchers.argThat(option -> option.schemaName().equals("functional_design_v1")));
    }

    @Test
    void newOperationsAndChangedInputsGenerateTheirOwnDesign() {
        var llm = org.mockito.Mockito.mock(com.taxonomy.analysis.service.LlmService.class);
        var budget = org.mockito.Mockito.mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class);
        org.mockito.Mockito.when(llm.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.CUSTOM_OPENAI.id());
        org.mockito.Mockito.when(llm.callLlmRaw(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any()))
                .thenReturn(packet(ORIGINAL,false,"die Akte. Die Prüferin liest sie"));
        var service = new FunctionalDesignAnalysis(llm,budget);
        var context = new com.taxonomy.workspace.service.WorkspaceContext("editor","review","draft");
        var command = new AnalyzeRequirementCommand(ORIGINAL,true,20,"CUSTOM_OPENAI","editor",context);
        service.completeBound(command,new AnalysisResult());
        var another = new AnalysisResult();
        service.completeBound(command,another);
        var initial = another.getFunctionalDesign();
        String changed = ORIGINAL + " Ein Eintrag wird archiviert.";
        service.completeBound(new AnalyzeRequirementCommand(changed,true,20,"CUSTOM_OPENAI","editor",context),another);
        assertThat(another.getFunctionalDesign().matches(changed)).isTrue();
        assertThat(another.getFunctionalDesign().sourceSha256()).isNotEqualTo(initial.sourceSha256());
        org.mockito.Mockito.verify(llm,org.mockito.Mockito.times(3)).callLlmRaw(
                org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any());
    }

    @Test
    void distinctRolesAndPronounRequireAQuotedObjectHandoffAndNeverAuthoriseTheNegativeCase() {
        var model = FunctionalDesignAnalysis.propose(ORIGINAL,Locale.GERMAN,null,
                prompt -> packet(ORIGINAL,false,"die Akte. Die Prüferin liest sie"));
        assertThat(model.matches(ORIGINAL)).isTrue();
        assertThat(model.matches(ORIGINAL + " ")).isFalse();
        assertThat(model.steps()).hasSize(3);
        assertThat(model.steps().get(2).kind()).isEqualTo(RequirementDuty.Kind.PROHIBITION);
        assertThat(model.transfers()).hasSize(1);
        assertThat(model.transfers().getFirst().source().exactText()).isEqualTo("Die Kanzlei versendet die Akte. Die Prüferin liest sie.");
        assertThat(model.transfers().getFirst().connects(model.steps().getFirst(),model.steps().get(2))).isFalse();
        var result = new AnalysisResult(); result.setFunctionalDesign(model);
        assertThat(JSON.readValue(JSON.writeValueAsBytes(result),AnalysisResult.class).getFunctionalDesign()).isEqualTo(model);
    }
    @Test
    void aNamedTransferCanRecoverAnOmittedStateOnlyWhenItsTwoExplicitEndpointStatesAgree() {
        var packet = JSON.readTree(packet(ORIGINAL, false, "die Akte. Die Prüferin liest sie"));
        var transfer = (tools.jackson.databind.node.ObjectNode) packet.path("transfers").get(0);
        transfer.remove("state");
        var recovered = FunctionalDesignAnalysis.propose(ORIGINAL, Locale.GERMAN, null, prompt -> packet.toString());
        assertThat(recovered.transfers()).singleElement().satisfies(link -> assertThat(link.state()).isEqualTo("Akte übergeben"));
        transfer.put("state", "unbekannt");
        assertThat(FunctionalDesignAnalysis.propose(ORIGINAL, Locale.GERMAN, null, prompt -> packet.toString()).transfers()).isEmpty();
        transfer.remove("state");
        var consumer = (tools.jackson.databind.node.ObjectNode) packet.path("steps").get(1);
        consumer.put("inputState", "anderer Zustand");
        assertThat(FunctionalDesignAnalysis.propose(ORIGINAL, Locale.GERMAN, null, prompt -> packet.toString()).transfers()).isEmpty();
    }

    @Test
    void ambiguousOrInventedReferenceRemainsOpenWithBothFunctionsAvailable() {
        var omitted = FunctionalDesignAnalysis.propose(ORIGINAL,Locale.GERMAN,null,
                prompt -> packet(ORIGINAL,false,"Die Prüferin liest die Akte."));
        assertThat(omitted.steps()).hasSize(3);
        assertThat(omitted.transfers()).isEmpty();
        assertThat(omitted.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
        String ambiguous = ORIGINAL.replace("Die Prüferin", "Die Kanzlei versendet die Rechnung. Die Prüferin");
        var draft = FunctionalDesignAnalysis.propose(ambiguous,Locale.GERMAN,null,
                prompt -> packet(ambiguous,true,"die Akte. Die Kanzlei versendet die Rechnung. Die Prüferin liest sie"));
        assertThat(draft.steps()).hasSize(4);
        assertThat(draft.transfers()).isEmpty();
        assertThat(draft.gaps()).isNotEmpty();
    }
    @Test
    void missingOrMalformedResponseRetainsEachCompleteOriginalSource() {
        for (String response : List.of("[]","broken","")) {
            var draft = FunctionalDesignAnalysis.propose(ORIGINAL,Locale.GERMAN,null,prompt -> response);
            assertThat(draft.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
            assertThat(draft.steps()).isEmpty();
            assertThat(draft.transfers()).isEmpty();
            assertThat(draft.unassessedSources()).extracting(span -> span.exactText())
                    .containsExactly("Die Kanzlei versendet die Akte.","Die Prüferin liest sie.","Ein Gast darf sie nicht lesen.");
        }
    }
    @Test
    void deniedActorCannotBePromotedToAReceivingFunction() {
        var raw = packet(ORIGINAL,false,"die Akte. Die Prüferin liest sie").replace("PROHIBITION","FUNCTION");
        var draft = FunctionalDesignAnalysis.propose(ORIGINAL,Locale.GERMAN,null,prompt -> raw);
        assertThat(draft.steps()).extracting(FunctionalDesign.Step::actor).doesNotContain("Ein Gast");
        assertThat(draft.unassessedSources()).extracting(span -> span.exactText()).contains("Ein Gast darf sie nicht lesen.");
        assertThat(draft.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void aProhibitionReferringBackToTheCheckedObjectsCannotBecomeASuccessfulHandoff(String language) {
        boolean de = language.equals("de");
        String text = de
                ? "Die Leitung muss die Zugriffsprüfung für Entwürfe und Pläne durchführen; ein externer Gast darf diese Inhalte nicht lesen oder bearbeiten."
                : "Management must check access to drafts and plans; an external guest must not read or edit these items.";
        String reviewer = de ? "Die Leitung" : "Management";
        String guest = de ? "ein externer Gast" : "an external guest";
        for (String object : de ? List.of("Entwürfe", "Pläne") : List.of("drafts", "plans")) {
            for (String action : de
                    ? List.of("lesen", "bearbeiten", "Zugriff prüfen und lesen", "Bearbeiten und Zugriff prüfen")
                    : List.of("read", "edit", "Check access and read", "Edit and verify access")) {
                var check = new java.util.HashMap<>(step("S1", 1, reviewer, object, "", "checked", "FUNCTION"));
                check.put("action", de ? "Zugriff prüfen" : "Check access");
                var invalid = new java.util.HashMap<>(step("S2", 1, guest, object, "checked", "done", "FUNCTION"));
                invalid.put("action", action);
                var denied = step("S3", 1, guest, object, "", "", "PROHIBITION");
                var edge = Map.of("fromStep", "S1", "toStep", "S2", "object", object, "state", "checked",
                        "firstPassage", 1, "passage", 1, "reference", "");
                var draft = FunctionalDesignAnalysis.propose(text, Locale.forLanguageTag(language), null,
                        prompt -> JSON.writeValueAsString(Map.of("steps", List.of(check, invalid, denied),
                                "transfers", List.of(edge), "gaps", List.of())));
                assertThat(draft.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S1", "S3");
                assertThat(draft.steps().getLast().kind()).isEqualTo(RequirementDuty.Kind.PROHIBITION);
                assertThat(draft.transfers()).isEmpty();
                assertThat(draft.gaps()).isNotEmpty();
                assertThat(draft.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
            }
        }
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void aSingleBanDoesNotSuppressAnUnrelatedOperationOnTheSameObject(String language) {
        boolean de = language.equals("de");
        String text = de
                ? "Das Büro muss die Zugriffsprüfung für das Archiv vorsehen; Gäste dürfen es nicht ändern."
                : "Staff must check access to the register; guests must not edit it.";
        String actor = de ? "Gäste" : "guests";
        String object = de ? "Archiv" : "register";
        var read = new java.util.HashMap<>(step("S1", 1, actor, object, "", "", "FUNCTION"));
        read.put("action", de ? "Lesen" : "Read");
        var change = new java.util.HashMap<>(step("S2", 1, actor, object, "", "", "FUNCTION"));
        change.put("action", de ? "ÄNDERN" : "EDIT");
        var draft = FunctionalDesignAnalysis.propose(text, Locale.forLanguageTag(language), null,
                prompt -> JSON.writeValueAsString(Map.of("steps", List.of(read, change), "transfers", List.of(), "gaps", List.of())));
        assertThat(draft.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S1");
    }

    @ParameterizedTest @ValueSource(strings = {"de", "en"})
    void aSeparateDenialLeavesAnExplicitAccessCheckByTheSameActorIntact(String language) {
        boolean de = language.equals("de");
        String text = de
                ? "Lea muss die Prüfung des Zugriffs auf Rezepte und Preise übernehmen; Lea darf diese Inhalte nicht lesen oder ändern."
                : "Lea must check access to recipes and prices; Lea must not read or change these contents.";
        for (String action : de ? List.of("Zugriff prüfen", "Berechtigung zum Lesen prüfen")
                : List.of("Check access", "Check read access")) {
            var check = new java.util.HashMap<>(step("S1", 1, "Lea", de ? "Rezepte" : "recipes", "", "", "FUNCTION"));
            check.put("action", action);
            var draft = FunctionalDesignAnalysis.propose(text, Locale.forLanguageTag(language), null,
                    prompt -> JSON.writeValueAsString(Map.of("steps", List.of(check), "transfers", List.of(), "gaps", List.of())));
            assertThat(draft.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S1");
        }
    }

    @Test
    void validSiblingsSurviveAnUnrelatedForeignActorAndAChangedStateCannotJoin() {
        var raw = packet(ORIGINAL,false,"die Akte. Die Prüferin liest sie")
                .replace("Ein Gast","Eine Behörde").replace("\"state\":\"Akte übergeben\"","\"state\":\"Akte archiviert\"");
        var draft = FunctionalDesignAnalysis.propose(ORIGINAL,Locale.GERMAN,null,prompt -> raw);
        assertThat(draft.steps()).hasSize(2);
        assertThat(draft.transfers()).isEmpty();
        assertThat(draft.unassessedSources()).hasSize(1);
    }
}
