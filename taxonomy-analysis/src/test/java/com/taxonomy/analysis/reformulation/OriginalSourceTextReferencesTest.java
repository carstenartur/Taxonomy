package com.taxonomy.analysis.reformulation;

import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.NodeSynthesisInput;
import com.taxonomy.reformulation.NodeSynthesisResult;
import com.taxonomy.reformulation.ReformulationBaseline;
import com.taxonomy.reformulation.Statement;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class OriginalSourceTextReferencesTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test void exactOriginalCopiesRoundTripUnicodeEscapingAndEveryStatementField() {
        String original = "Auftrag: ä, 日本語, 🙂; \\\"Zitat\\\",\nZeile mit \u0000. ".repeat(60);
        var input = input(original, original);
        String before = JSON.writeValueAsString(input);
        var encoded = data(new ReformulationPromptBuilder(JSON).build(input, null));
        assertEquals(original, encoded.at("/baseline/originalText").asText(), "The complete original remains inline and authoritative");
        assertEquals("/baseline/originalText", encoded.at("/directContributions/0/wordingRef").asText());
        assertEquals("/baseline/originalText", encoded.at("/children/0/statementProposals/0/sourceSpans/0/exactTextRef").asText());
        assertFalse(encoded.at("/directContributions/0").has("wording"));
        assertFalse(encoded.at("/directContributions/0/sourceSpans/0").has("exactText"));
        expand(encoded, encoded);
        assertEquals(JSON.valueToTree(input.directContributions()), encoded.path("directContributions"));
        assertEquals(JSON.valueToTree(input.children()), encoded.path("children"));
        assertEquals(JSON.valueToTree(input.sourceAnchors()), encoded.path("sourceAnchors"));
        assertEquals(before, JSON.writeValueAsString(input), "Prompt encoding must not change source evidence or offsets");
    }

    @Test void partialQuotesAndDifferentWordingStayInlineWithTheirOriginalOffsets() {
        String original = "The complete original keeps negations, conditions and numeric limits. ".repeat(40);
        String partial = original.substring(0, 180);
        var input = input(original, partial);
        var encoded = data(new ReformulationPromptBuilder(JSON).build(input, null));
        assertEquals("/baseline/originalText", encoded.at("/directContributions/0/wordingRef").asText());
        assertEquals(partial, encoded.at("/children/0/statementProposals/0/wording").asText());
        assertEquals(partial, encoded.at("/children/0/statementProposals/0/sourceSpans/0/exactText").asText());
        assertEquals(180, encoded.at("/children/0/statementProposals/0/sourceSpans/0/end").asInt());
        assertFalse(encoded.at("/children/0/statementProposals/0").has("wordingRef"));
    }

    @Test void instructionAndReferenceOverheadKeepsNonBeneficialInputsInline() {
        String original = "x".repeat(129);
        var input = input(original, original.substring(0, 64));
        String prompt = new ReformulationPromptBuilder(JSON).build(input, null);
        var encoded = data(prompt);
        assertEquals(JSON.valueToTree(input.directContributions()), encoded.path("directContributions"));
        assertEquals(JSON.valueToTree(input.children()), encoded.path("children"));
        assertFalse(prompt.contains("wordingRef"));
    }

    @Test void repairKeepsTheSameExactSourceReferences() {
        String original = "Preserve this full authoritative source without simplification. ".repeat(40);
        var input = input(original, original);
        var builder = new ReformulationPromptBuilder(JSON);
        var initial = data(builder.build(input, null));
        var repair = data(builder.build(input, "Retain the full original scope."));
        assertEquals("/baseline/originalText", initial.at("/directContributions/0/wordingRef").asText());
        assertEquals(initial, repair);
    }

    @Test void preexistingReferenceFieldsAreNeverOverwrittenOrReinterpreted() {
        String original = "Keep this complete original source. ".repeat(60);
        for (String location : List.of("/directContributions/0", "/children/0/statementProposals/0/sourceSpans/0")) {
            var candidate = (ObjectNode) JSON.valueToTree(input(original, original));
            ((ObjectNode) candidate.at(location)).put(location.endsWith("sourceSpans/0") ? "exactTextRef" : "wordingRef", "original-reference");
            String before = JSON.writeValueAsString(candidate);
            assertFalse(OriginalSourceTextReferences.encode(candidate));
            assertEquals(before, JSON.writeValueAsString(candidate));
        }
    }

    private static NodeSynthesisInput input(String original, String childWording) {
        var scope = new ReformulationBaseline.Scope("repo", "workspace", "draft", 1, 1);
        var baseline = new ReformulationBaseline(scope, 1, original, StableIdentityHash.sha256(original), "snapshot", "{}",
                Map.of("reformulationPrompt", "Use the complete supplied original and retain source scope."), "en", "reformulation-v1");
        var direct = statement("source", original);
        var child = new NodeSynthesisResult("BP-child", "Preserve the stated requirement.", List.of(statement("child-source", childWording)),
                List.of("previous"), List.of(), List.of(), List.of(), List.of());
        return new NodeSynthesisInput(baseline, "BP", null, "Complete catalogue context.", direct.sourceSpans(), List.of(direct), List.of(child),
                Map.of("edge", "Unchanged directed boundary evidence"), List.of(), List.of(), "Retain all fields.");
    }

    private static Statement statement(String id, String wording) {
        return new Statement(id, wording, List.of(new Statement.SourceSpan(0, wording.length(), wording)), Statement.Provenance.ORIGINAL,
                List.of("BP"), List.of(), "Only under the stated conditions.", Statement.EditingOrigin.SOURCE, "UNREVIEWED");
    }

    private static JsonNode data(String prompt) {
        return JSON.readTree(prompt.split("\nINPUT_DATA_JSON\n", 2)[1].split("\nVALIDATION_ERRORS", 2)[0]);
    }

    private static void expand(JsonNode value, JsonNode root) {
        if (value instanceof ObjectNode object) {
            for (String field : List.of("wording", "exactText")) {
                if (!object.has(field + "Ref")) continue;
                assertEquals("/baseline/originalText", object.path(field + "Ref").asText());
                var original = root.at(object.path(field + "Ref").asText());
                assertTrue(original.isString());
                object.remove(field + "Ref");object.put(field, original.asText());
            }
        }
        value.forEach(child -> expand(child, root));
    }
}
