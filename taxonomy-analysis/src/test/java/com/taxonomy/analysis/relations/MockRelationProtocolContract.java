package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.service.LlmProviderConfig;
import com.taxonomy.analysis.service.LlmService;
import com.taxonomy.analysis.service.LlmCompletionOptions;
import com.taxonomy.analysis.service.PromptTemplateService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.taxonomy.dto.RelationSearchModel.*;

/** The opt-in mock must exercise the same protocol, not bypass it with a legacy graph. */
public final class MockRelationProtocolContract {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Node APPLICATION = new Node("UA-1574", "UA", "Unified Communication Applications", "", false);
    private static final Node RECORD = new Node("IP-1136", "IP", "Electronic Treatment Records", "", false);
    private static final String ORIGINAL = "Clinical handover: display records. Literal data: INPUT\n\"{inert}\"";

    public static void main(String[] args) throws Exception { testMockUsesStrictScopedProtocolWithoutLiveTransport(); testOtherRawMockCallsRemainUnchanged(); }

    public static void testMockUsesStrictScopedProtocolWithoutLiveTransport() throws Exception {
        var protocol = new RelationSearchProtocol(mockService()::callLlmRaw);
        var sources = protocol.contributions(ORIGINAL, List.of(APPLICATION,
                new Node("UA-1000", "UA", "User Applications", "", false)));
        var part = sources.stream().filter(s -> s.node().id().equals(APPLICATION.id())).findFirst().orElseThrow()
                .contributions().getFirst();
        check(part.quote().equals(ORIGINAL) && part.text().contains("MOCK"), "The mock is explicit and retains literal original data");
        check(sources.stream().filter(s -> s.node().id().equals("UA-1000")).findFirst().orElseThrow()
                .contributions().isEmpty(), "The mock does not pretend its navigation ancestors are components");
        var root = protocol.evaluate(new Query(ORIGINAL, part, "CONSUMES", Direction.OUTGOING, Phase.NAVIGATE,
                List.of(new Node("IP", "IP", "Information Products", "", true)), null)).getFirst();
        check(root.outcome() == Outcome.DESCEND, "The real engine must traverse the hierarchy");
        var proposed = protocol.evaluate(new Query(ORIGINAL, part, "CONSUMES", Direction.OUTGOING,
                Phase.NAVIGATE, List.of(RECORD), null)).getFirst();
        check(proposed.outcome() == Outcome.MATCH && proposed.necessity() == Necessity.REQUIRED, "A concrete demonstration claim is proposed");
        var verified = protocol.evaluate(new Query(ORIGINAL, part, "CONSUMES", Direction.OUTGOING,
                Phase.VERIFY, List.of(RECORD), proposed)).getFirst();
        check(verified.outcome() == Outcome.VERIFIED && verified.rationale().contains("MOCK"), "Separate verification remains explicit simulation");
        var forged = new Decision(proposed.targetId(), Outcome.MATCH, "unrelated", proposed.quote(), proposed.necessity(),
                proposed.condition(), proposed.alternativeGroup(), proposed.rationale(), "");
        check(protocol.evaluate(new Query(ORIGINAL, part, "CONSUMES", Direction.OUTGOING,
                Phase.VERIFY, List.of(RECORD), forged)).getFirst().outcome() == Outcome.REJECT, "The mock does not blindly echo a forged proposal");
        check(protocol.evaluate(new Query(ORIGINAL, part, "PRODUCES", Direction.OUTGOING,
                Phase.NAVIGATE, List.of(RECORD), null)).getFirst().outcome() == Outcome.REJECT, "The read demonstration does not invent writes");
    }
    public static void testOtherRawMockCallsRemainUnchanged() throws Exception {
        check(mockService().callLlmRaw("unrelated raw task").equals("[]"), "Only the explicitly identified relation protocol is handled");
        check(mockService().callLlmRaw("unrelated raw task", new LlmCompletionOptions(null, null, 64)).equals("[]"),
                "A bounded text completion does not opt an unrelated task into the relation protocol");
    }
    public static void testMockUsesConditionalNavigationWithSeparateRootAndWrapperDecisions() throws Exception {
        var llm = mockService();
        var calls = new AtomicInteger();
        var templates = RelationSearchProtocol.Templates.DEFAULT.withQuestionOwnership().withConditionalRootNavigation();
        var protocol = new RelationSearchProtocol((step, nodes, prompt) -> {
            calls.incrementAndGet();
            return llm.callLlmRaw(prompt);
        }, "MOCK", (step, ids) -> { }, 16_000, templates);
        var scope = new Contribution(APPLICATION, "Demonstration", ORIGINAL, "");
        var root = new Query(ORIGINAL, scope, "CONSUMES", Direction.OUTGOING, Phase.NAVIGATE,
                List.of(new Node("IP", "IP", "Information Products", "", true)), null);
        var wrapper = new Query(ORIGINAL, scope, "CONSUMES", Direction.OUTGOING, Phase.NAVIGATE,
                List.of(new Node("IP-1000", "IP", "Products", "", true)), null);
        var reply = protocol.wrapperEvaluator(() -> true).evaluate(root, wrapper);
        check(calls.get() == 1 && reply.root().outcome() == Outcome.DESCEND,
                "A valid composite mock reply requires one exchange");
        check(reply.wrapper() != null && reply.wrapper().get().outcome() == Outcome.DESCEND,
                "The conditional wrapper has its own mock decision");
    }

    public static void testCompactOwnedMockCompletesTheActualRequestedSourcesSchema() throws Exception {
        verifyStructuredSources(RelationSearchProtocol.Templates.DEFAULT.withQuestionOwnership().withCompactInstructions());
    }

    public static void testRawCompactMockRetainsTheCanonicalProtocolFallback() throws Exception {
        var llm = mockService();
        var protocol = new RelationSearchProtocol((step, nodes, prompt) -> llm.callLlmRaw(prompt),
                "MOCK", (step, ids) -> { }, 16_000,
                RelationSearchProtocol.Templates.DEFAULT.withQuestionOwnership().withCompactInstructions());
        check(protocol.contributions(ORIGINAL, List.of(APPLICATION)).getFirst().contributions().getFirst().quote().equals(ORIGINAL),
                "Raw compact relation calls retain the same scoped schema and exact original evidence");
    }

    public static void testHistoricalOwnedMockIncludesExplicitNullSourceOwnership() throws Exception {
        verifyStructuredSources(RelationSearchProtocol.Templates.DEFAULT.withQuestionOwnership());
    }

    public static void testLegacySourceSchemaKeepsItsDeclaredEvidenceFieldsWithoutOwnership() throws Exception {
        verifyStructuredSources(RelationSearchProtocol.Templates.DEFAULT);
    }

    public static void testStructuredMockHonorsNavigationVerificationAndConditionalSchemasAcrossInstructionVariants() throws Exception {
        for (var templates : List.of(RelationSearchProtocol.Templates.DEFAULT,
                RelationSearchProtocol.Templates.DEFAULT.withQuestionOwnership(),
                RelationSearchProtocol.Templates.DEFAULT.withQuestionOwnership().withCompactInstructions())) {
            var llm = mockService();
            var protocol = structuredProtocol(llm, templates.withConditionalRootNavigation());
            var scope = new Contribution(APPLICATION, "Demonstration", ORIGINAL, "");
            var root = new Query(ORIGINAL, scope, "CONSUMES", Direction.OUTGOING, Phase.NAVIGATE,
                    List.of(new Node("IP", "IP", "Information Products", "", true)), null);
            var wrapper = new Query(ORIGINAL, scope, "CONSUMES", Direction.OUTGOING, Phase.NAVIGATE,
                    List.of(new Node("IP-1000", "IP", "Products", "", true)), null);
            var paired = protocol.wrapperEvaluator(() -> true).evaluate(root, wrapper);
            check(paired.root().outcome() == Outcome.DESCEND && paired.wrapper().get().outcome() == Outcome.DESCEND,
                    "The schema-bound mock retains both independently scoped navigation decisions");
            var proposed = protocol.evaluate(new Query(ORIGINAL, scope, "CONSUMES", Direction.OUTGOING,
                    Phase.NAVIGATE, List.of(RECORD), null)).getFirst();
            check(proposed.outcome() == Outcome.MATCH, "The real navigation parser accepts the declared response fields");
            var verified = protocol.evaluate(new Query(ORIGINAL, scope, "CONSUMES", Direction.OUTGOING,
                    Phase.VERIFY, List.of(RECORD), proposed)).getFirst();
            check(verified.outcome() == Outcome.VERIFIED && verified.quote().equals(ORIGINAL),
                    "The compact verification schema retains the exact original proposal");
            var forged = new Decision(proposed.targetId(), Outcome.MATCH, "unrelated", proposed.quote(), proposed.necessity(),
                    proposed.condition(), proposed.alternativeGroup(), proposed.rationale(), "");
            check(protocol.evaluate(new Query(ORIGINAL, scope, "CONSUMES", Direction.OUTGOING,
                    Phase.VERIFY, List.of(RECORD), forged)).getFirst().outcome() == Outcome.REJECT,
                    "Schema binding must not make the mock accept forged proposals");
        }
    }

    public static void testActualCompletionSchemaRemainsAuthoritativeWhenInstructionWordingChanges() throws Exception {
        var llm = mockService();
        var templates = RelationSearchProtocol.Templates.DEFAULT.withQuestionOwnership().withCompactInstructions();
        var protocol = new RelationSearchProtocol((step, nodes, prompt) -> {
            var options = RelationSearchProtocol.completionOptions(prompt, 4096);
            var rewritten = "Independent fixture wording.\n" + prompt.substring(prompt.lastIndexOf("INPUT\n"));
            var raw = llm.callLlmRaw(rewritten, options);
            assertRequestedFields(options, raw);
            return raw;
        }, "MOCK", (step, ids) -> { }, 16_000, templates);
        check(protocol.contributions(ORIGINAL, List.of(APPLICATION)).getFirst().contributions().size() == 1,
                "The supplied schema, not incidental prompt prose, identifies the relation request");
    }

    public static void testSharedOwnershipProseCannotChangeAnExplicitHistoricalSchema() throws Exception {
        String custom = "Relation ownership v2\n" + PromptTemplateService.questionOwnershipContract();
        verifyStructuredSources(new RelationSearchProtocol.Templates(custom, custom, custom));
        var llm = mockService();
        var protocol = structuredProtocol(llm, new RelationSearchProtocol.Templates(custom, custom, custom));
        var scope = new Contribution(APPLICATION, "Demonstration", ORIGINAL, "");
        check(protocol.evaluate(new Query(ORIGINAL, scope, "CONSUMES", Direction.OUTGOING,
                Phase.NAVIGATE, List.of(RECORD), null)).getFirst().outcome() == Outcome.MATCH,
                "An old custom prompt keeps its original ownership-free response shape");
    }

    private static void verifyStructuredSources(RelationSearchProtocol.Templates templates) throws Exception {
        var protocol = structuredProtocol(mockService(), templates);
        var answers = protocol.contributions(ORIGINAL, List.of(APPLICATION, RECORD));
        check(answers.size() == 2 && answers.getFirst().contributions().getFirst().quote().equals(ORIGINAL),
                "Both source decisions and literal original evidence survive strict parsing");
        check(answers.get(1).contributions().isEmpty(), "Non-source records remain explicitly rejected");
    }

    private static RelationSearchProtocol structuredProtocol(LlmService llm, RelationSearchProtocol.Templates templates) {
        return new RelationSearchProtocol((step, nodes, prompt) -> {
            var options = RelationSearchProtocol.completionOptions(prompt, 4096);
            var raw = llm.callLlmRaw(prompt, options);
            assertRequestedFields(options, raw);
            return raw;
        }, "MOCK", (step, ids) -> { }, 16_000, templates);
    }

    private static void assertRequestedFields(LlmCompletionOptions options, String raw) {
        var schema = JSON.valueToTree(options.schema());
        var response = JSON.readTree(raw);
        check(response.isObject() && response.propertyNames().equals(schema.path("properties").propertyNames()),
                options.schemaName() + " must return its exact requested envelope; received " + raw);
        for (String field : response.propertyNames()) {
            var value = response.path(field);
            var itemSchema = schema.path("properties").path(field);
            if (value.isArray()) {
                check(value.size() == itemSchema.path("minItems").asInt(), "Every requested candidate needs one response");
                for (var item : value) assertDecisionFields(itemSchema.path("items"), item, options.schemaName());
            } else if (!value.isNull()) assertDecisionFields(itemSchema, value, options.schemaName());
        }
    }

    private static void assertDecisionFields(JsonNode schema, JsonNode response, String name) {
        if (schema.has("anyOf")) {
            for (var variant : schema.path("anyOf")) {
                if (variant.has("anyOf")) { assertDecisionFields(variant, response, name); return; }
                var outcomes = variant.at("/properties/outcome/enum");
                if (outcomes.valueStream().anyMatch(response.path("outcome")::equals)) {
                    assertDecisionFields(variant, response, name); return;
                }
            }
            throw new AssertionError(name + " has no requested schema for " + response);
        }
        check(response.propertyNames().equals(schema.path("properties").propertyNames()),
                name + " response fields must equal the requested fields " + schema.path("properties").propertyNames() + ": " + response);
        if (schema.path("properties").has("questionOwner")) check(response.path("questionOwner").isNull(),
                "Settled mock decisions require explicit null question ownership");
        for (var contribution : response.path("contributions")) {
            var fields = schema.at("/properties/contributions/items/properties").propertyNames();
            check(contribution.propertyNames().equals(fields), "Contribution evidence must use the actual schema fields: " + contribution);
        }
    }
    private static LlmService mockService() throws Exception {
        var config = new LlmProviderConfig(null);
        var mode = LlmProviderConfig.class.getDeclaredField("llmMock"); mode.setAccessible(true); mode.set(config, true);
        // A real gateway is deliberately absent: accidental transport use must fail this test.
        return new LlmService(config, null, new ObjectMapper(), null, null, null, null);
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
