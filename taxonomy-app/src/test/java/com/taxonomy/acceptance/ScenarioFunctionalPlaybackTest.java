package com.taxonomy.acceptance;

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

    @Test void precedingPassageSuppliesContextWithoutGeneratingDuplicateActions() throws Exception {
        var playback = new ScenarioLlmPlayback(ReformulationScenarioCorpus.scenario("cross-taxonomy"));
        var first = "Acquire observations and deliver user-selected text notices.";
        var second = playback.fixture().at("/requirement/text").asText().substring(first.length()).strip();
        String prompt = SCHEMA + ": authored test\nINPUT\n" + JSON.writeValueAsString(Map.of("language", "en",
                "nextStepId", "S3", "passages", Map.of("2", second), "priorSteps", List.of(),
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
                "nextStepId", "S1", "passages", Map.of("1", first), "priorSteps", List.of()));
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
}
