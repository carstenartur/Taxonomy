package com.taxonomy.acceptance;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.service.AiPromptBudgetPolicy;
import com.taxonomy.analysis.service.LlmCompletionOptions;
import com.taxonomy.analysis.service.LlmProvider;
import com.taxonomy.analysis.service.LlmService;
import com.taxonomy.analysis.usecase.AnalyzeRequirementCommand;
import com.taxonomy.analysis.usecase.FunctionalDesignAnalysis;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ScenarioFunctionalPlaybackTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SCHEMA = ScenarioFunctionalDesignPlayback.SCHEMA;

    private static FunctionalDesign analyze(ScenarioLlmPlayback playback, String source, AnalysisLanguage language) {
        var llm = mock(LlmService.class);
        when(llm.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
        when(llm.callLlmRaw(anyString(), any())).thenAnswer(invocation -> {
            String prompt = invocation.getArgument(0);
            LlmCompletionOptions options = invocation.getArgument(1);
            var packet = JSON.readTree(prompt.substring(prompt.indexOf("\nINPUT\n") + "\nINPUT\n".length()));
            assertThat(packet.path("sourceSha256").isString()).isTrue();
            assertThat(packet.path("sourceSha256").asText()).isEqualTo(ScenarioLlmPlayback.sha256(source));
            var wire = JSON.valueToTree(Map.of("response_format", Map.of("type", "json_schema", "json_schema",
                    Map.of("name", options.schemaName(), "strict", true, "schema", options.schema()))));
            ScenarioFunctionalDesignPlayback.validateWire(wire);
            var body = JSON.readTree(playback.respond(prompt, options.schemaName()));
            return body.at("/choices/0/message/content").asText();
        });
        var service = new FunctionalDesignAnalysis(llm, mock(AiPromptBudgetPolicy.class));
        var result = new AnalysisResult();
        var cmd = new AnalyzeRequirementCommand(source, true, 20, "CUSTOM_OPENAI", "editor",
                new WorkspaceContext("editor", "review", "draft")).withAnalysisLanguage(language);
        service.completeBound(cmd, result);
        var design = result.getFunctionalDesign();
        assertThat(design.matches(source)).isTrue();
        return design;
    }

    @Test void actualProviderPacketsAndStrictSchemasWorkForOriginalAndAdoptedText() throws Exception {
        var playback = new ScenarioLlmPlayback(ReformulationScenarioCorpus.scenario("time-recording"));
        var original = playback.fixture().at("/requirement/text").asText();
        String addition = "Updated scope after review.";
        for (String source : List.of(original, original + "\n\n" + addition)) {
            if (!source.equals(original)) playback.registerAdoptedSource(source);
            var design = analyze(playback, source, AnalysisLanguage.ENGLISH);
            assertThat(design.steps()).anyMatch(s -> s.object().equals("browser entry")
                    && s.kind() == RequirementDuty.Kind.PROHIBITION);
            if (!source.equals(original)) {
                assertThat(design.gaps()).anyMatch(s -> s.contains("functional interpretation"));
                assertThat(design.unassessedSources()).extracting(s -> s.exactText()).containsExactly(addition);
            }
        }
        assertThat(playback.failures()).isEmpty();
        assertThat(playback.acceptedCalls()).as("Only the initial source belongs to the original playback").hasSize(1);
        assertThat(playback.calls()).hasSize(2).allMatch(c -> c.ruleId().startsWith("functional-design:"));
        assertThat(playback.calls().getLast().prompt()).contains(addition);
    }

    @Test void compactPlaybackPreservesBothSourcePacketsAndGermanQuestionText() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        playback.recordCompactCalls();
        var design = analyze(playback, playback.fixture().at("/requirement/text").asText(), AnalysisLanguage.GERMAN);
        assertThat(playback.failures()).isEmpty();
        assertThat(playback.acceptedCalls()).extracting(ScenarioLlmPlayback.AcceptedCall::ruleId)
                .hasSize(2).doesNotHaveDuplicates().allMatch(id -> id.startsWith("functional-design:"));
        assertThat(playback.calls()).isEmpty();
        assertThat(design.steps()).extracting(FunctionalDesign.Step::action)
                .contains("Veröffentlichte Warnungen darstellen", "Ersatz amtlicher Warnungen ausschließen");
        assertThat(design.gaps()).contains("Passage 7: Welche dieser Entwurfsannahmen wurden geprüft?");
    }

    @Test void productionRetryPacketRetainsTheSeedAndAcceptsTheAuthoredResponse() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        String source = playback.fixture().at("/requirement/text").asText();
        var passages = FunctionalDesign.passages(source, java.util.Locale.ENGLISH);
        var passage = passages.stream().filter(p -> p.exactText().startsWith("F4:")).findFirst().orElseThrow();
        var seed = new FunctionalDesign.Step("S1", "users", "", "Remove areas", "areas", "", "", "",
                RequirementDuty.Kind.FUNCTION, passage, new FunctionalDesign.Derivation(FunctionalDesign.Origin.MODEL));
        var previous = new FunctionalDesign(ScenarioLlmPlayback.sha256(source), FunctionalDesign.Status.PARTIAL,
                List.of(seed), List.of(), List.of(), passages);
        var store = mock(AnalysisCheckpointSession.Store.class);
        when(store.previousFunctionalDesign()).thenReturn(previous);
        when(store.pendingFunctionalPackets()).thenReturn(List.of(List.of(passage)));
        when(store.prepare(any())).thenAnswer(call ->
                new AnalysisCheckpointSession.Checkpoint(call.getArgument(0), "ATTEMPT", null));
        try (var session = new AnalysisCheckpointSession(store)) {
            var design = analyze(playback, source, AnalysisLanguage.ENGLISH);
            assertThat(playback.failures()).isEmpty();
            assertThat(design.steps()).contains(seed);
            assertThat(design.steps()).anyMatch(s -> s.id().equals("S2") && s.action().equals("Update contact details"));
        }

        String prompt = playback.calls().getFirst().prompt();
        assertThat(prompt).contains("\"localSteps\":", "\"actor\":\"users\"", "\"kind\":\"FUNCTION\"");
        for (String invalid : List.of(prompt.replace("\"users\"", "\"foreign actor\""),
                prompt.replace("\"FUNCTION\"", "\"UNKNOWN\""),
                prompt.replace("\"actor\":", "\"unexpected\":"))) {
            assertThatThrownBy(() -> ScenarioFunctionalDesignPlayback.parse(invalid, SCHEMA))
                    .hasMessageContaining("Unbound local proposal");
        }
    }

    @Test void englishFloodKeepsSixStepsAndBothSourceBoundClarifications() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        playback.recordCompactCalls();
        String source = playback.fixture().at("/requirement/text").asText();
        var design = analyze(playback, source, AnalysisLanguage.ENGLISH);
        assertThat(playback.failures()).isEmpty();
        assertThat(playback.acceptedCalls()).hasSize(2);
        assertThat(design.steps()).hasSize(6);
        assertThat(design.clarifications()).extracting(FunctionalDesign.Clarification::source)
                .containsExactlyElementsOf(design.unassessedSources());
        assertThat(design.clarifications()).extracting(FunctionalDesign.Clarification::question)
                .containsExactly("Which detailed passages define the scope of this title?",
                        "Which of these design assumptions have been reviewed?");
        assertThat(design.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
        assertThat(design.fullyAssessed(source)).isFalse();
        String capture = System.getProperty("taxonomy.functionalCapture");
        if (capture != null) java.nio.file.Files.write(java.nio.file.Path.of(capture), JSON.writeValueAsBytes(design));
    }

    @Test void precedingPassageSuppliesContextWithoutGeneratingDuplicateActions() throws Exception {
        var playback = new ScenarioLlmPlayback(ReformulationScenarioCorpus.scenario("cross-taxonomy"));
        var first = "Acquire observations and deliver user-selected text notices.";
        var second = playback.fixture().at("/requirement/text").asText().substring(first.length()).strip();
        String prompt = SCHEMA + ": authored test\nINPUT\n" + JSON.writeValueAsString(Map.of("language", "en",
                "nextStepId", "S3", "passages", Map.of("2", second), "priorSteps", List.of(),
                "sourceSha256", ScenarioLlmPlayback.sha256(playback.fixture().at("/requirement/text").asText()),
                "contextPassages", Map.of("1", first)));
        assertThat(playback.respond(prompt, SCHEMA)).contains("Respect the delivery time limit")
                .doesNotContain("Deliver user-selected notices");
        assertThatThrownBy(() -> playback.respond(prompt.replace("Acquire observations", "Release funds"), SCHEMA))
                .hasMessageContaining("Unknown functional design source");
        assertThatThrownBy(() -> playback.respond(prompt.replace("\"1\":", "\"2\":"), SCHEMA))
                .hasMessageContaining("Out of range context passage");
        assertThat(playback.acceptedCalls()).hasSize(1);
    }

    @Test void rejectsForeignPassagesWrongNumberAndMismatchedStructuredRequests() throws Exception {
        var playback = new ScenarioLlmPlayback(ReformulationScenarioCorpus.scenario("cross-taxonomy"));
        var first = "Acquire observations and deliver user-selected text notices.";
        String prompt = SCHEMA + ": authored test\nINPUT\n" + JSON.writeValueAsString(Map.of("language", "en",
                "nextStepId", "S1", "passages", Map.of("1", first), "priorSteps", List.of(),
                "sourceSha256", ScenarioLlmPlayback.sha256(playback.fixture().at("/requirement/text").asText())));
        assertThat(playback.respond(prompt, SCHEMA)).contains("Deliver user-selected notices");
        assertThatThrownBy(() -> playback.respond(prompt.replace("Acquire observations", "Release funds"), SCHEMA))
                .hasMessageContaining("Unknown functional design source");
        assertThatThrownBy(() -> playback.respond(prompt.replace("\"1\":", "\"2\":"), SCHEMA))
                .hasMessageContaining("Unknown functional design source");
        assertThatThrownBy(() -> playback.respond(prompt, "wrong_schema"))
                .hasMessageContaining("Mismatched functional design");
        var badSchema = JSON.valueToTree(Map.of("response_format", Map.of("type", "json_schema", "json_schema",
                Map.of("name", SCHEMA, "strict", true, "schema", Map.of()))));
        assertThatThrownBy(() -> ScenarioFunctionalDesignPlayback.validateWire(badSchema))
                .hasMessageContaining("schema fields");
        assertThat(playback.acceptedCalls()).hasSize(1);
    }

    @Test void sourceHashIsMandatoryTypedCanonicalAndUnknownPacketFieldsRemainRejected() throws Exception {
        var playback = new ScenarioLlmPlayback(ReformulationScenarioCorpus.scenario("cross-taxonomy"));
        String original = playback.fixture().at("/requirement/text").asText();
        String hash = ScenarioLlmPlayback.sha256(original);
        var packet = JSON.createObjectNode().put("language", "en").put("nextStepId", "S1")
                .put("sourceSha256", hash);
        packet.putObject("passages").put("1", "Acquire observations and deliver user-selected text notices.");
        packet.putArray("priorSteps");
        var invalid = new java.util.ArrayList<tools.jackson.databind.node.ObjectNode>();
        var missing = packet.deepCopy(); missing.remove("sourceSha256"); invalid.add(missing);
        invalid.add(packet.deepCopy().putNull("sourceSha256"));
        invalid.add(packet.deepCopy().put("sourceSha256", true));
        invalid.add(packet.deepCopy().put("sourceSha256", 1));
        var array = packet.deepCopy(); array.putArray("sourceSha256").add(hash); invalid.add(array);
        var object = packet.deepCopy(); object.putObject("sourceSha256").put("value", hash); invalid.add(object);
        for (String malformed : List.of("", "0".repeat(63), "0".repeat(65), "g".repeat(64), hash.toUpperCase(java.util.Locale.ROOT)))
            invalid.add(packet.deepCopy().put("sourceSha256", malformed));
        invalid.add(packet.deepCopy().put("unreviewedField", "not part of the protocol"));
        for (var malformed : invalid) {
            String prompt = SCHEMA + ": authored test\nINPUT\n" + JSON.writeValueAsString(malformed);
            assertThatThrownBy(() -> playback.respond(prompt, SCHEMA)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(playback.acceptedCalls()).isEmpty();
    }

    @Test void partialPacketsCannotBorrowAnotherSourcesIdenticalOpeningPassage() throws Exception {
        var playback = new ScenarioLlmPlayback(ReformulationScenarioCorpus.scenario("cross-taxonomy"));
        String original = playback.fixture().at("/requirement/text").asText();
        String adopted = original + "\n\nUpdated scope after review.";
        playback.registerAdoptedSource(adopted);
        var input = JSON.createObjectNode().put("language", "en").put("nextStepId", "S1")
                .put("sourceSha256", ScenarioLlmPlayback.sha256(original));
        input.putObject("passages").put("1", "Acquire observations and deliver user-selected text notices.");
        input.putArray("priorSteps");
        String prefix = SCHEMA + ": authored test\nINPUT\n";
        var first = ScenarioFunctionalDesignPlayback.parse(prefix + input, SCHEMA);
        assertThat(first.matches(original)).isTrue();
        assertThat(first.matches(adopted)).isFalse();
        playback.respond(prefix + input, SCHEMA);
        input.put("sourceSha256", ScenarioLlmPlayback.sha256(adopted));
        var second = ScenarioFunctionalDesignPlayback.parse(prefix + input, SCHEMA);
        assertThat(second.matches(adopted)).isTrue();
        assertThat(second.matches(original)).isFalse();
        playback.respond(prefix + input, SCHEMA);
        assertThat(playback.acceptedCalls()).as("The adopted source uses its own registered playback").hasSize(1);
        assertThat(playback.calls()).hasSize(2);
        input.put("sourceSha256", ScenarioLlmPlayback.sha256(original + " unregistered source"));
        assertThatThrownBy(() -> playback.respond(prefix + input, SCHEMA))
                .hasMessageContaining("Unknown functional design source");
        assertThat(playback.calls()).hasSize(2);
    }
}
