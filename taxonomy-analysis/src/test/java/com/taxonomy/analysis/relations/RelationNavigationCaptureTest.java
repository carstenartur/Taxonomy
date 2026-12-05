package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.service.AnalysisLanguageContext;
import com.taxonomy.analysis.service.LlmGateway;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.dto.AnalysisLanguage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static com.taxonomy.dto.RelationSearchModel.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Retained hosted input and real request admission; only the remote answer is supplied locally. */
class RelationNavigationCaptureTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String PROVIDER = "Custom OpenAI-compatible";
    private static final RelationSearchProtocol.Templates COMPACT_V1 =
            new RelationSearchProtocol.Templates(null, null, null, true, true, true);
    private final PromptTemplateService editor = new PromptTemplateService();
    private final RequirementRelationSearchService service = new RequirementRelationSearchService(null, null, null, null);

    RelationNavigationCaptureTest() {
        ReflectionTestUtils.setField(service, "promptTemplates", editor);
    }

    @ParameterizedTest
    @CsvSource({
            "flood-navigation-bp1866-ci,16114,15777",
            "flood-navigation-bp1128-uses,16125,15788",
            "flood-navigation-bp1128-supports,16054,15717"
    })
    void completeCatalogueRequestsReachTheProviderWithinTheUnchangedLimit(
            String fixture, int historicalSize, int admittedSize) throws Exception {
        Query query = fixture(fixture);
        try (var language = AnalysisLanguageContext.open(AnalysisLanguage.ENGLISH)) {
            var captured = service.captureRelationTemplates();
            String before = prompt(query, COMPACT_V1);
            String after = prompt(query, captured);
            assertThat(RelationSearchProtocol.requestCharacters(before)).isEqualTo(historicalSize);
            assertThat(RelationSearchProtocol.requestCharacters(after)).isEqualTo(admittedSize).isLessThanOrEqualTo(16_000);
            assertThat(input(after)).isEqualTo(input(before));
            assertThat(RelationSearchProtocol.completionOptions(after, 4096))
                    .isEqualTo(RelationSearchProtocol.completionOptions(before, 4096));

            var sent = new ArrayList<String>();
            var protocol = new RelationSearchProtocol((step, ids, request) -> {
                sent.add(request);
                return """
                        {"decisions":[{"targetId":"%s","outcome":"REJECT","contribution":"",
                        "requirementQuote":"","necessity":null,"condition":"","alternativeGroup":"",
                        "rationale":"No relationship is established by this request-admission fixture.",
                        "question":"","questionOwner":null}]}
                        """.formatted(query.candidates().getFirst().id());
            }, PROVIDER, (step, ids) -> { }, 16_000, captured);
            assertThat(protocol.evaluateRecovering(query)).extracting(Decision::outcome).containsExactly(Outcome.REJECT);
            assertThat(sent).containsExactly(after);
        }
    }

    @Test void promptOnlyTransportCanReplyFromTheCompleteEmbeddedContract() throws Exception {
        Query query = fixture("flood-navigation-bp1866-ci");
        var received = new ArrayList<String>();
        // Exercise the actual LlmGateway default overload, which discards separate
        // completion options. The remote side sees only the generated prompt.
        LlmGateway gateway = new LlmGateway() {
            @Override public String sendHttpRequest(String request, String unusedKey) {
                received.add(request);
                String instructions = request.substring(0, request.lastIndexOf("INPUT\n"));
                String example = instructions.lines().filter(line -> line.startsWith("{\"decisions\":"))
                        .findFirst().orElseThrow(() -> new AssertionError("Prompt-only transport needs a complete response example"));
                var reply = JSON.readTree(example.substring(0, example.lastIndexOf('}') + 1));
                var decision = (ObjectNode) reply.path("decisions").get(0);
                assertThat(decision.propertyNames()).containsExactlyInAnyOrder("targetId", "outcome", "contribution",
                        "requirementQuote", "necessity", "condition", "alternativeGroup", "rationale", "question", "questionOwner");
                for (String field : List.of("targetId", "outcome", "contribution", "requirementQuote",
                        "condition", "alternativeGroup", "rationale", "question")) {
                    assertThat(decision.path(field).isString()).as("Prompt-only field %s is text", field).isTrue();
                }
                assertThat(decision.path("necessity").isNull()).isTrue();
                assertThat(decision.path("questionOwner").isNull()).isTrue();
                // Substitute only the offered ID; the prompt must supply all fields
                // and a valid settled decision without consulting response_format.
                decision.put("targetId", input(request).path("candidates").get(0).path("id").asString());
                return JSON.writeValueAsString(reply);
            }
            @Override public String extractResponseText(String raw) { return raw; }
            @Override public String providerName() { return "PROMPT_ONLY"; }
        };
        try (var language = AnalysisLanguageContext.open(AnalysisLanguage.ENGLISH)) {
            var captured = service.captureRelationTemplates();
            var protocol = new RelationSearchProtocol((step, ids, request) -> gateway.extractResponseText(
                    gateway.sendHttpRequest(request, "unused", RelationSearchProtocol.completionOptions(request, 4096))),
                    gateway.providerName(), (step, ids) -> { }, 16_000, captured);
            assertThat(protocol.evaluateRecovering(query)).singleElement().satisfies(decision -> {
                assertThat(decision.targetId()).isEqualTo("BP-1866");
                assertThat(decision.outcome()).isEqualTo(Outcome.REJECT);
                assertThat(decision.question()).isEmpty();
                assertThat(decision.questionOwner()).isNull();
            });
            assertThat(received).containsExactly(prompt(query, captured));
        }
    }

    @Test void compactV1KeepsTheExactQuestionThatTheHostedGuardRejected() throws Exception {
        Query query = fixture("flood-navigation-bp1866-ci");
        try (var language = AnalysisLanguageContext.open(AnalysisLanguage.ENGLISH)) {
            String retained = prompt(query, COMPACT_V1);
            assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(retained.getBytes(StandardCharsets.UTF_8))))
                    .isEqualTo("cf41bf7b8381b9de0fec8b56e3ea92a5a0a411ca216ed0ab92719d1aa1869f9d");
            assertThat(AnalysisCheckpointSession.evidenceQuestion("NAVIGATE", PROVIDER, List.of("BP-1866"), retained).key())
                    .isEqualTo("Rbfa2c63b66cf43720df840c9d3eaccf96863e7b85b612bccc33083e00cc90f7");
            var resolved = service.captureRelationTemplates(AnalysisCheckpointSession.digest(service.recoveryPolicyFingerprint(COMPACT_V1)));
            assertThat(prompt(query, resolved)).isEqualTo(retained);
        }
    }

    @Test void compactV1PoliciesResolveTheirPreviouslyPublishedLanguageIdentities() {
        record Saved(AnalysisLanguage language, String hash) { }
        // Reconstructed from b805386's compact-v1 policy, including all three
        // LANGUAGE literals (218 bytes). Even a null language scope fingerprints
        // that complete template, not just the guidance rendered for that scope.
        var saved = List.of(
                new Saved(null, "b65005b2d3d26d73e60d7bd204aa99d556aacd921a62bb40038db2c9628f0b6d"),
                new Saved(AnalysisLanguage.ENGLISH, "7d8ccefa379fc6451891343f43345fc41b59f99eb08ec841d813df7ff525342b"),
                new Saved(AnalysisLanguage.GERMAN, "ae007986d47bfa905b5600910b10c98019082f1a0dac9de68f4fcb059bfbb4b4"));
        for (var row : saved) try (var language = AnalysisLanguageContext.open(row.language())) {
            assertThat(AnalysisCheckpointSession.digest(service.recoveryPolicyFingerprint(COMPACT_V1))).isEqualTo(row.hash());
            assertThat(service.captureRelationTemplates(row.hash())).isEqualTo(COMPACT_V1);
            assertThat(AnalysisCheckpointSession.digest(service.recoveryPolicyFingerprint())).isNotEqualTo(row.hash());
        }
    }

    @Test void newCapturesFreezeAndResolveTheirOwnNavigationWithoutChangingOtherPhases() throws Exception {
        Query navigate = fixture("flood-navigation-bp1866-ci");
        var proposal = new Decision("BP-1866", Outcome.MATCH, "The retained scoped contribution", navigate.contribution().quote(),
                Necessity.REQUIRED, "", "", "The claim remains unchanged during verification.", "");
        var verify = new Query(navigate.original(), navigate.contribution(), navigate.type(), navigate.direction(),
                Phase.VERIFY, navigate.candidates(), proposal);
        for (var requestedLanguage : AnalysisLanguage.values()) try (var language = AnalysisLanguageContext.open(requestedLanguage)) {
            var captured = service.captureRelationTemplates();
            var stored = JSON.valueToTree(captured);
            assertThat(stored.path("navigate").asString()).isNotBlank();
            var restored = JSON.treeToValue(stored, RelationSearchProtocol.Templates.class);
            String current = prompt(navigate, captured);
            assertThat(prompt(navigate, restored)).isEqualTo(current);
            assertThat(prompt(navigate, service.captureRelationTemplates(
                    AnalysisCheckpointSession.digest(service.recoveryPolicyFingerprint(captured))))).isEqualTo(current);
            assertThat(prompt(verify, captured)).isEqualTo(prompt(verify, COMPACT_V1));
            assertThat(sourcePrompt(navigate, captured)).isEqualTo(sourcePrompt(navigate, COMPACT_V1));
        }
    }

    @Test void authoredNavigationOverridesKeepTheirExactBodyAndSavedIdentity() throws Exception {
        String custom = "Respect this explicitly authored navigation policy.\n"
                + PromptTemplateService.shippedTemplate("relation-navigate");
        editor.setTemplate("relation-navigate", custom);
        Query query = fixture("flood-navigation-bp1866-ci");
        var previous = new RelationSearchProtocol.Templates(null, custom, null, true, true, true);
        try (var language = AnalysisLanguageContext.open(AnalysisLanguage.ENGLISH)) {
            var captured = service.captureRelationTemplates();
            assertThat(prompt(query, captured)).isEqualTo(prompt(query, previous));
            String saved = AnalysisCheckpointSession.digest(service.recoveryPolicyFingerprint(previous));
            assertThat(service.captureRelationTemplates(saved)).isEqualTo(previous);
            assertThat(AnalysisCheckpointSession.digest(service.recoveryPolicyFingerprint(captured))).isEqualTo(saved);

            editor.setTemplate("relation-navigate", custom + "This changed policy needs new admission.\n");
            var changed = service.captureRelationTemplates(saved);
            assertThat(service.compatibleRecoveryPolicy(saved, service.recoveryPolicyFingerprint(changed))).isNull();
        }
    }

    @Test void anAuthoredBodyEqualToTheNewDefaultStillResolvesItsOlderProtocolVariants() throws Exception {
        String custom = service.captureRelationTemplates().navigate();
        editor.setTemplate("relation-navigate", custom);
        Query query = fixture("flood-navigation-bp1866-ci");
        var paired = new RelationSearchProtocol.Templates(null, custom, null, true, true);
        var ownerOnly = paired.withoutConditionalRootNavigation();
        var legacy = ownerOnly.withoutQuestionOwnership();
        try (var language = AnalysisLanguageContext.open(AnalysisLanguage.ENGLISH)) {
            for (var previous : List.of(paired, ownerOnly, legacy)) {
                String saved = AnalysisCheckpointSession.digest(service.recoveryPolicyFingerprint(previous));
                var resolved = service.captureRelationTemplates(saved);
                assertThat(resolved).isEqualTo(previous);
                assertThat(prompt(query, resolved)).isEqualTo(prompt(query, previous));
            }
        }
    }

    private static Query fixture(String name) throws Exception {
        try (var input = RelationNavigationCaptureTest.class.getResourceAsStream("/relations/" + name + ".json")) {
            assertThat(input).as("Retained request %s", name).isNotNull();
            return JSON.readValue(input, Query.class);
        }
    }

    private static String prompt(Query query, RelationSearchProtocol.Templates templates) {
        return ReflectionTestUtils.invokeMethod(RelationSearchProtocol.class, "decisionPrompt", query, Map.of(), templates, null, false);
    }

    private static String sourcePrompt(Query query, RelationSearchProtocol.Templates templates) {
        return ReflectionTestUtils.invokeMethod(RelationSearchProtocol.class, "sourcePrompt", query.original(),
                List.of(query.contribution().source()), Map.of(), templates);
    }

    private static JsonNode input(String prompt) {
        return JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
    }
}
