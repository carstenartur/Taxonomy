package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.*;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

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
        assertThat(second.path("nextStepId").asText()).isEqualTo("S4");
        assertThat(second.path("contextPassages").propertyNames()).containsExactlyInAnyOrder("1","4","5","6");
        assertThat(second.at("/contextPassages/1").asText()).isEqualTo("Für dieselbe Akte.");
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
        org.mockito.Mockito.verify(llm,org.mockito.Mockito.times(2)).callLlmRaw(sent.capture(), org.mockito.ArgumentMatchers.any());
        assertThat(sent.getValue()).contains("Vollständiger Schlusssatz.").doesNotContain("\"contextPassages\":");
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
