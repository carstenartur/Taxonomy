package com.taxonomy.analysis.reformulation;

import com.taxonomy.analysis.service.*;
import com.taxonomy.reformulation.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReformulationCompletionTest {
    private final ObjectMapper json = new ObjectMapper();
    private final LlmGateway gateway = mock(LlmGateway.class);
    private final LlmProviderConfig config = mock(LlmProviderConfig.class);
    private final LlmGatewayRegistry registry = mock(LlmGatewayRegistry.class);

    private NodeReformulationService service(boolean structured) {
        var provider = LlmProvider.CUSTOM_OPENAI.id();
        when(config.getActiveProviderId()).thenReturn(provider);
        when(config.isProviderConfigured(provider)).thenReturn(true);
        when(config.isCustomLlmStructuredOutputEnabled()).thenReturn(structured);
        when(config.getMaxOutputTokens(provider)).thenReturn(1536);
        when(registry.getGatewayById(provider)).thenReturn(gateway);
        when(gateway.extractResponseText(anyString())).thenAnswer(inv -> inv.getArgument(0));
        return new NodeReformulationService(registry, config, json);
    }

    private NodeSynthesisInput frozen() { return frozen("reformulation-structured-v1"); }
    private NodeSynthesisInput frozen(String transport) {
        var prior = ReformulationResponseParserTest.input();
        var b = prior.baseline();
        var context = new TreeMap<>(b.frozenContext());
        context.putAll(ReformulationPromptBuilder.freezeInteractive(Map.of()));
        context.put("reformulationCompletionVersion", transport);
        var baseline = new ReformulationBaseline(b.scope(), b.sourceVersionId(), b.originalText(),
                b.originalTextHash(), b.snapshotId(), b.snapshotPayload(), context, b.language(), b.algorithmVersion());
        var source = new Statement("source-72763fa8afb26a132a6b07a6", b.originalText(), List.of(
                new Statement.SourceSpan(0, b.originalText().length(), b.originalText())), Statement.Provenance.ORIGINAL,
                List.of(), List.of(), null, Statement.EditingOrigin.SOURCE, "UNREVIEWED");
        return new NodeSynthesisInput(baseline, prior.nodeId(), null, prior.nodeDescription(), source.sourceSpans(),
                List.of(source), List.of(), Map.of(), List.of(), List.of(), prior.preservationContract());
    }

    @Test void sendsClosedSchemaBoundedOutputAndTheRealRetainedIdsOnBothAttempts() {
        var service = service(true);
        var input = frozen();
        String id = input.directContributions().getFirst().id();
        String repaired = ReformulationResponseParserTest.EMPTY.replace("\"preservedStatementIds\":[]",
                "\"preservedStatementIds\":[\"" + id + "\"]");
        when(gateway.sendHttpRequest(anyString(), isNull(), any())).thenReturn(
                "```json\n" + repaired + "\n```", repaired);
        assertThat(service.synthesize(input).preservedStatementIds()).containsExactly(id);
        var options = ArgumentCaptor.forClass(LlmCompletionOptions.class);
        var prompts = ArgumentCaptor.forClass(String.class);
        verify(gateway, times(2)).sendHttpRequest(prompts.capture(), isNull(), options.capture());
        var schema = json.valueToTree(options.getValue().schema());
        assertThat(options.getAllValues()).allSatisfy(value -> {
            assertThat(value.maxOutputTokens()).isEqualTo(1536);
            assertThat(value.schemaName()).isEqualTo("reformulation_node_v1");
        });
        assertThat(schema.at("/properties/preservedStatementIds/items/enum/0").asString()).isEqualTo(id);
        assertThat(schema.at("/properties/preservedStatementIds/minItems").asInt()).isOne();
        assertThat(schema.at("/properties/preservedQuestionIds/maxItems").asInt()).isZero();
        assertThat(schema.at("/properties/statementProposals/items/additionalProperties").asBoolean()).isFalse();
        assertThat(schema.at("/properties/statementProposals/items/required").toString()).contains("wording", "provenance");
        assertThat(prompts.getAllValues().getLast()).contains("VALIDATION_ERRORS", input.baseline().originalText());
        verify(gateway).validatePromptBudget(contains("reformulation_node_v1"));
    }

    @Test void invalidReferenceRemainsAnErrorAfterOneRepairEvenWithStructuredTransport() {
        var service = service(true);
        when(gateway.sendHttpRequest(anyString(), isNull(), any())).thenReturn(ReformulationResponseParserTest.EMPTY);
        assertThatThrownBy(() -> service.synthesize(frozen())).hasMessageContaining("INVALID_MODEL_RESPONSE");
        verify(gateway, times(2)).sendHttpRequest(anyString(), isNull(), any());
    }

    @Test void reconciliationCannotResolveUnknownQuestionsOrInventSourceSpans() {
        var service = service(true);
        var input = new ReconciliationInput(frozen().baseline(), 1, List.of(), List.of(), List.of(),
                List.of(), Map.of(), Map.of(), List.of());
        String raw = "{\"affectedSectionIds\":[],\"sourceResolutions\":[],\"findings\":[]}";
        when(gateway.sendHttpRequest(anyString(), isNull(), any())).thenReturn(raw);
        assertThat(service.reconcile(input).sourceResolutions()).isEmpty();
        var options = ArgumentCaptor.forClass(LlmCompletionOptions.class);
        verify(gateway).sendHttpRequest(anyString(), isNull(), options.capture());
        assertThat(options.getValue().schemaName()).isEqualTo("reformulation_reconcile_v1");
        assertThat(json.valueToTree(options.getValue().schema()).at("/properties/sourceResolutions/maxItems").asInt()).isZero();
        String invented = "{\"kind\":\"CONFLICT\",\"code\":\"x\",\"message\":\"x\",\"statementIds\":[],"
                + "\"sourceSpans\":[{\"start\":0,\"end\":4,\"exactText\":\"Fake\"}]}";
        when(gateway.sendHttpRequest(anyString(), isNull(), any())).thenReturn(raw.replace("\"findings\":[]", "\"findings\":[" + invented + "]"));
        assertThatThrownBy(() -> service.reconcile(input)).hasMessageContaining("INVALID_MODEL_RESPONSE");
    }

    @Test void typedWirePairsPreserveStableIdsAndRejectDuplicateLabelsOrTrailingCommentary() {
        var typed = new ReformulationTypedQuestionParserTest();
        var input = typed.input("reformulation-response-v2");
        String raw = typed.response().replace("{\"Custom\":\"OTHER\",\"Later\":\"OPEN\"}",
                "[{\"option\":\"Custom\",\"meaning\":\"OTHER\"},{\"option\":\"Later\",\"meaning\":\"OPEN\"}]")
                .replace("\"optionMeanings\":{}", "\"optionMeanings\":[]");
        var parser = new ReformulationResponseParser(json);
        assertThat(parser.parseStructured(raw, input)).isEqualTo(parser.parse(typed.response(), input));
        assertThatThrownBy(() -> parser.parseStructured(raw.replace("\"option\":\"Later\"", "\"option\":\"Custom\""), input))
                .hasMessageContaining("Duplicate option meaning");
        assertThatThrownBy(() -> parser.parseStructured(raw + " explanation", input)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void shortSingleSourceDraftPreservesTheActualOriginalAndOnlyAddsUnconfirmedModelContent() {
        var input = frozen(ReformulationCompletion.VERSION);
        var service = service(true);
        String response = """
                {"summary":"Portalwarnungen","suggestions":["Eine Warnung könnte den betroffenen Abschnitt nennen."],
                 "questions":[{"question":"Wer darf eine Warnung veröffentlichen?",
                               "decisionImpact":"Die Antwort bestimmt die Freigabeberechtigung."}]}
                """;
        when(gateway.sendHttpRequest(anyString(), isNull(), any())).thenReturn(response);
        var result = service.synthesize(input);
        var statement = result.statementProposals().getFirst();
        assertThat(statement.provenance()).isEqualTo(Statement.Provenance.MODEL_ADDITION);
        assertThat(statement.sourceSpans()).isEmpty();
        assertThat(statement.reviewState()).isEqualTo("UNREVIEWED");
        assertThat(result.preservedStatementIds()).containsExactly(input.directContributions().getFirst().id());
        assertThat(result.questionProposals().getFirst().state()).isEqualTo(DecisionQuestion.State.OPEN);
        assertThat(result.questionProposals().getFirst().affectedStatementIds()).isEqualTo(result.preservedStatementIds());
        var options = ArgumentCaptor.forClass(LlmCompletionOptions.class);
        verify(gateway).sendHttpRequest(contains(input.baseline().originalText()), isNull(), options.capture());
        assertThat(options.getValue().schemaName()).isEqualTo("reformulation_short_source_v2");
        assertThat(options.getValue().maxOutputTokens()).isEqualTo(1000);
        assertThat(json.valueToTree(options.getValue().schema()).at("/properties/questions/maxItems").asInt()).isEqualTo(2);
    }

    @Test void compactBoundaryRejectsFabricatedProvenanceExcessItemsDuplicatesAndRepeatedSource() {
        var input = frozen(ReformulationCompletion.VERSION);
        var parser = new ReformulationResponseParser(json);
        String empty = "{\"summary\":\"Portal\",\"suggestions\":[],\"questions\":[]}";
        for (var invalid : List.of(empty.replace("\"suggestions\":[]", "\"suggestions\":[\"A\",\"B\",\"C\"]"),
                empty.replace("\"suggestions\":[]", "\"suggestions\":[\"A\",\"A\"]"),
                empty.replace("\"suggestions\":[]", "\"suggestions\":[" + json.writeValueAsString(input.baseline().originalText()) + "]"),
                empty.replace("\"questions\":", "\"sourceSpans\":[],\"questions\":"),
                empty.replace("\"summary\":", "\"summary\":\"first\",\"summary\":"))) {
            assertThatThrownBy(() -> parser.parseCompact(invalid, input)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(CompactSourceReformulation.applies(frozen())).isFalse();
        var complex = new NodeSynthesisInput(input.baseline(), input.nodeId(), input.parentId(), input.nodeDescription(),
                input.sourceAnchors(), input.directContributions(), input.children(), Map.of("edge", "{}"), input.answers(),
                input.openDecisions(), input.preservationContract());
        assertThat(CompactSourceReformulation.applies(complex)).isFalse();
    }

    @Test void compactPromptUsesFrozenLanguageAndHonoursAnOperatorTemplate() {
        var input = frozen(ReformulationCompletion.VERSION);
        var prompts = new ReformulationPromptBuilder(json);
        var b = input.baseline();
        for (String language : List.of("de", "en")) {
            var baseline = new ReformulationBaseline(b.scope(), b.sourceVersionId(), b.originalText(), b.originalTextHash(),
                    b.snapshotId(), b.snapshotPayload(), b.frozenContext(), language, b.algorithmVersion());
            var selected = new NodeSynthesisInput(baseline, input.nodeId(), input.parentId(), input.nodeDescription(),
                    input.sourceAnchors(), input.directContributions(), input.children(), input.boundaryEdges(),
                    input.answers(), input.openDecisions(), input.preservationContract());
            String prompt = CompactSourceReformulation.prompt(selected, "Check duplicate questions", json, prompts);
            assertThat(prompt).contains(language.equals("de") ? "Sie befragen die Fachseite" : "interviewing the business owner",
                    b.originalText(), input.nodeDescription(), "Check duplicate questions");
            assertThat(prompt).doesNotContain("new-question:0");
        }
        var overridden = new TreeMap<>(b.frozenContext());
        overridden.put("reformulationPrompt", "A custom review policy");
        var customized = new ReformulationBaseline(b.scope(), b.sourceVersionId(), b.originalText(), b.originalTextHash(),
                b.snapshotId(), b.snapshotPayload(), overridden, b.language(), b.algorithmVersion());
        var selected = new NodeSynthesisInput(customized, input.nodeId(), input.parentId(), input.nodeDescription(),
                input.sourceAnchors(), input.directContributions(), input.children(), input.boundaryEdges(),
                input.answers(), input.openDecisions(), input.preservationContract());
        assertThat(CompactSourceReformulation.applies(selected)).isFalse();
        assertThat(prompts.build(selected, null)).contains("A custom review policy");
        assertThat(CompactSourceReformulation.prompt(frozen(ReformulationCompletion.COMPACT_V2), null, json, prompts))
                .contains(CompactSourceReformulation.INSTRUCTION, "new-question:0");
    }

    @Test void sourceOnlyReviewRetainsQuestionsAndCannotTurnAModelCommentIntoASourceResolution() {
        var service = service(true);
        var fresh = frozen(ReformulationCompletion.VERSION);
        var result = new ReformulationResponseParser(json).parseCompact("""
                {"summary":"Portal", "suggestions":["Eine Warnung könnte den Abschnitt nennen."], "questions":[
                {"question":"Wann wird eine Warnung aktualisiert?","decisionImpact":"Die Antwort definiert den Auslöser."}]}
                """, fresh);
        var source = fresh.directContributions().getFirst();
        var question = result.questionProposals().getFirst();
        var statement = result.statementProposals().getFirst();
        var section = new Section("P", "P", "P", "Portal", List.of(), List.of(source.id(), statement.id()), List.of(question.id()));
        var in = new ReconciliationInput(fresh.baseline(), 1, List.of(section), List.of(source, statement), List.of(question),
                List.of(), Map.of(), Map.of(), List.of(source.id()));
        String note = "{\"recordId\":" + json.writeValueAsString(question.id()) + ",\"observation\":\"Zeitpunkt offen\"}";
        String response = "{\"reviewNotes\":[" + note + "]}";
        when(gateway.sendHttpRequest(anyString(), isNull(), any())).thenReturn(response);
        var review = service.reconcile(in);
        assertThat(review.sourceResolutions()).isEmpty();
        assertThat(review.affectedSectionIds()).isEmpty();
        var finding = review.findings().getFirst();
        assertThat(finding.kind()).isEqualTo(ValidationReport.Kind.SEMANTIC_REVIEW);
        assertThat(finding.sourceSpans()).isEmpty();
        assertThat(finding.statementIds()).containsExactly(source.id());
        var options = ArgumentCaptor.forClass(LlmCompletionOptions.class);
        verify(gateway).sendHttpRequest(contains(source.wording()), isNull(), options.capture());
        assertThat(options.getValue().schemaName()).isEqualTo("reformulation_short_review_v1");
        var scoped = new CompactSourceReview(in, json);
        assertThatThrownBy(() -> scoped.parse(response.replace(question.id(), "invented"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scoped.parse(response.replace("\"reviewNotes\":", "\"sourceResolutions\":[],\"reviewNotes\":")))
                .isInstanceOf(IllegalArgumentException.class);
        var multi = new ReconciliationInput(in.baseline(), 1, List.of(section, section), in.statements(), in.questions(),
                List.of(), Map.of(), Map.of(), in.globalConstraintIds());
        assertThat(CompactSourceReview.applies(multi)).isFalse();
        var answered = new ReconciliationInput(in.baseline(), 1, in.sections(), in.statements(), in.questions(),
                List.of(mock(DecisionAnswer.class)), Map.of(), Map.of(), in.globalConstraintIds());
        assertThat(CompactSourceReview.applies(answered)).isFalse();
    }

    @Test void optedOutAndHistoricalRunsKeepTheirFrozenUnstructuredCall() {
        var service = service(false);
        when(gateway.sendHttpRequest(anyString(), isNull())).thenReturn(ReformulationResponseParserTest.EMPTY);
        assertThatThrownBy(() -> service.synthesize(frozen())).hasMessageContaining("INVALID_MODEL_RESPONSE");
        var available = service(true);
        assertThat(available.synthesize(ReformulationResponseParserTest.input()).summary()).isEqualTo("Zusammenfassung");
        verify(gateway, never()).sendHttpRequest(anyString(), isNull(), any());
    }
}
