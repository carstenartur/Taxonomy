package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.service.AnalysisLanguageContext;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.dto.AnalysisLanguage;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static com.taxonomy.dto.RelationSearchModel.*;
import static org.assertj.core.api.Assertions.assertThat;

class RelationCompactInstructionsTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ORIGINAL = "Read the published picture without changing it.";
    private static final Node SOURCE = new Node("UA-1", "UA", "Reader", "Read published information.", false);
    private static final Node TARGET = new Node("IP-1", "IP", "Picture", "The published environmental picture.", false);
    private final RequirementRelationSearchService service = new RequirementRelationSearchService(null, null, null, null);

    RelationCompactInstructionsTest() {
        ReflectionTestUtils.setField(service, "promptTemplates", new PromptTemplateService());
    }

    @Test void savedPoliciesResolveTheirExactHistoricalInstructionVariant() {
        record Saved(AnalysisLanguage language, Boolean ownership, Boolean paired, String hash) { }
        // Captured from the published full-instruction implementation before compaction.
        var saved = List.of(
                new Saved(null, null, null, "932438e51a7c852681c574955d2d18992b2df1384690a7b9affd48424e600356"),
                new Saved(null, true, null, "b3591b0d80fb6503d54ac94a08d0c3b4c59d838d4ddb37d32518699c873e258b"),
                new Saved(null, true, true, "bc75f2f32828493a1f844babe05e7435a054c1481b9093a045ccad45c11cf32a"),
                new Saved(AnalysisLanguage.ENGLISH, null, null, "07dea000b8891dd4fbfff86d45bdd3e95a10115cb62e0fedc8b8d4116dd454fb"),
                new Saved(AnalysisLanguage.ENGLISH, true, null, "d456292eef2679ef8605887a1c3c50a1d3889b93a90fe02da60abf57f3af5bab"),
                new Saved(AnalysisLanguage.ENGLISH, true, true, "1e0a669a32738c9d536671da494356cd395f888f84ab0affd07833abe539fea7"),
                new Saved(AnalysisLanguage.GERMAN, null, null, "51434c0612ad60c1ddad726b0f59b5ffe955bf0b8f65a9a0f550164492be7c21"),
                new Saved(AnalysisLanguage.GERMAN, true, null, "43341f0cf23633e7d7cd229017eec44ed5994a9cfabadccfd7f3ef630a7324e2"),
                new Saved(AnalysisLanguage.GERMAN, true, true, "3b6982bb7078fb8c8e96a9aa26495248df5d86337f8569b2be7aaa77d6fca324"));
        for (var row : saved) try (var language = AnalysisLanguageContext.open(row.language())) {
            var old = new RelationSearchProtocol.Templates(null, null, null, row.ownership(), row.paired());
            assertThat(AnalysisCheckpointSession.digest(service.recoveryPolicyFingerprint(old))).isEqualTo(row.hash());
            assertThat(service.captureRelationTemplates(row.hash())).isEqualTo(old);
            assertThat(AnalysisCheckpointSession.digest(service.recoveryPolicyFingerprint())).isNotEqualTo(row.hash());
        }
    }

    @Test void smallerCurrentInstructionsPreserveEveryInputAndStrictSchemaAcrossPhases() {
        var current = service.captureRelationTemplates();
        var old = new RelationSearchProtocol.Templates(null, null, null, true, true);
        for (var language : AnalysisLanguage.values()) try (var scope = AnalysisLanguageContext.open(language)) {
            assertSameTransport(sourcePrompt(old), sourcePrompt(current), "relation_sources_v2");
            for (var phase : Phase.values()) {
                var before = prompt(query(phase), Map.of(), old);
                var after = prompt(query(phase), Map.of(), current);
                assertSameTransport(before, after, "relation_" + phase.name().toLowerCase(java.util.Locale.ROOT) + "_v2");
                assertThat(before).contains(AnalysisLanguageContext.promptContract());
                assertThat(after).contains("in " + language.displayName());
                assertThat(after).contains(PromptTemplateService.questionOwnershipContract());
            }
        }
    }

    @Test void anOldCustomTemplateContainingOnlyTheSharedContractKeepsItsHistoricalSchema() {
        String custom = "Relation ownership v2\n" + PromptTemplateService.questionOwnershipContract();
        var old = new RelationSearchProtocol.Templates(custom, custom, custom);
        assertThat(RelationSearchProtocol.completionOptions(sourcePrompt(old), 512).schemaName())
                .isEqualTo("relation_sources");
        for (var phase : Phase.values()) {
            var options = RelationSearchProtocol.completionOptions(prompt(query(phase), Map.of(), old), 512);
            assertThat(options.schemaName()).isEqualTo("relation_" + phase.name().toLowerCase(java.util.Locale.ROOT));
            assertThat(JSON.valueToTree(options.schema()).path("properties").path("decisions")
                    .path("items").path("required").toString()).doesNotContain("questionOwner");
        }
    }

    @Test void frozenPlansRestoreCompactAndHistoricalPromptsWithoutChangingQuestionKeys() {
        try (var language = AnalysisLanguageContext.open(AnalysisLanguage.ENGLISH)) {
            var old = JSON.readValue("{\"questionOwnership\":true,\"conditionalRootNavigation\":true}",
                    RelationSearchProtocol.Templates.class);
            var current = service.captureRelationTemplates();
            for (var templates : List.of(old, current)) {
                var restored = JSON.readValue(JSON.writeValueAsString(templates), RelationSearchProtocol.Templates.class);
                var before = prompt(query(Phase.NAVIGATE), Map.of(), templates);
                var after = prompt(query(Phase.NAVIGATE), Map.of(), restored);
                assertThat(after).isEqualTo(before);
                assertThat(AnalysisCheckpointSession.evidenceQuestion("NAVIGATE", "CUSTOM_OPENAI", List.of(TARGET.id()), after))
                        .isEqualTo(AnalysisCheckpointSession.evidenceQuestion("NAVIGATE", "CUSTOM_OPENAI", List.of(TARGET.id()), before));
            }
            assertThat(prompt(query(Phase.NAVIGATE), Map.of(), old)).isNotEqualTo(prompt(query(Phase.NAVIGATE), Map.of(), current));
        }
    }

    @Test void correctiveRequestsKeepTheExactRejectedEntryAndItsCorrectionGuidance() {
        var current = service.captureRelationTemplates();
        var errors = Map.of(TARGET.id(), "Use a quote from the original requirement.");
        var prompt = prompt(query(Phase.NAVIGATE), errors, current);
        assertThat(input(prompt).path("validationErrors")).isEqualTo(JSON.valueToTree(errors));
        assertThat(prompt).contains("validationErrors lists entries to correct.");
        assertThat(input(prompt).path("candidates").get(0).path("description").asString()).isEqualTo(TARGET.description());
    }

    private static Query query(Phase phase) {
        var contribution = new Contribution(SOURCE, "Read the published picture", ORIGINAL, "");
        var proposal = phase == Phase.VERIFY ? new Decision(TARGET.id(), Outcome.MATCH,
                "Read the published picture", ORIGINAL, Necessity.REQUIRED, "", "", "The requirement requests reading.", "") : null;
        return new Query(ORIGINAL, contribution, "CONSUMES", Direction.OUTGOING, phase, List.of(TARGET), proposal);
    }

    private static String sourcePrompt(RelationSearchProtocol.Templates templates) {
        return ReflectionTestUtils.invokeMethod(RelationSearchProtocol.class, "sourcePrompt", ORIGINAL, List.of(SOURCE), Map.of(), templates);
    }

    private static String prompt(Query query, Map<String, String> errors, RelationSearchProtocol.Templates templates) {
        return ReflectionTestUtils.invokeMethod(RelationSearchProtocol.class, "decisionPrompt", query, errors, templates, null, false);
    }

    private static JsonNode input(String prompt) {
        return JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
    }

    private static void assertSameTransport(String before, String after, String schema) {
        assertThat(input(after)).isEqualTo(input(before));
        var oldOptions = RelationSearchProtocol.completionOptions(before, 4096);
        var newOptions = RelationSearchProtocol.completionOptions(after, 4096);
        assertThat(newOptions).isEqualTo(oldOptions);
        assertThat(newOptions.schemaName()).isEqualTo(schema);
        assertThat(RelationSearchProtocol.requestCharacters(after)).isLessThan(RelationSearchProtocol.requestCharacters(before));
    }
}
