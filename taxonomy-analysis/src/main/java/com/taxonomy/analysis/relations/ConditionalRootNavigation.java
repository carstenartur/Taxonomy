package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.service.LlmCompletionOptions;
import com.taxonomy.dto.RelationSearchModel.Decision;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.dto.RelationSearchModel.Outcome;
import com.taxonomy.dto.RelationSearchModel.Query;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

/** An optional navigation exchange for a virtual root and its only structural wrapper. */
final class ConditionalRootNavigation {
    static final String WRAPPER_INPUT = "conditionalWrapper";
    private static final String ROOT_DECISION = "rootDecision";
    private static final String WRAPPER_DECISION = "wrapperDecision";
    private static final String SCHEMA = "relation_navigate_root_wrapper_v1";
    private static final String INPUT_MARKER = "INPUT\n";
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final String GUIDANCE = readGuidance();

    private ConditionalRootNavigation() { }

    static String fingerprint() {
        return SCHEMA + "=" + AnalysisCheckpointSession.digest(GUIDANCE);
    }

    static boolean isRootWithWrapper(Node root, Node wrapper) {
        return root.container() && root.id().equals(root.root()) && wrapper.container()
                && root.root().equals(wrapper.root()) && !root.id().equals(wrapper.id());
    }

    static String prompt(String rootPrompt, Map<String, Object> wrapper) {
        int marker = inputMarker(rootPrompt);
        var input = input(rootPrompt, marker);
        input.set(WRAPPER_INPUT, JSON.valueToTree(wrapper));
        return rootPrompt.substring(0, marker) + GUIDANCE + INPUT_MARKER + JSON.writeValueAsString(input);
    }

    static boolean matchesDerivative(String parentPrompt, String childPrompt, JsonNode parentAnswer, JsonNode childAnswer) {
        int parentMarker = inputMarker(parentPrompt);
        int childMarker = inputMarker(childPrompt);
        if (!parentPrompt.substring(0, parentMarker).equals(childPrompt.substring(0, childMarker) + GUIDANCE)) return false;
        var parentInput = input(parentPrompt, parentMarker);
        var childInput = input(childPrompt, childMarker);
        var wrapper = parentInput.remove(WRAPPER_INPUT);
        if (wrapper == null || !wrapper.isObject()) return false;
        parentInput.set("candidates", JSON.valueToTree(List.of(wrapper)));
        if (!parentInput.equals(childInput)) return false;
        var rootOutcome = parentAnswer.path(ROOT_DECISION).path("outcome").asString();
        if (!"DESCEND".equals(rootOutcome) && !"MATCH".equals(rootOutcome)) return false;
        var wrapperDecision = parentAnswer.path(WRAPPER_DECISION);
        var childDecisions = childAnswer.path("decisions");
        return wrapperDecision.isObject() && childAnswer.propertyNames().equals(Set.of("decisions"))
                && childDecisions.isArray() && childDecisions.size() == 1 && wrapperDecision.equals(childDecisions.get(0))
                && wrapper.path("id").asString().equals(wrapperDecision.path("targetId").asString());
    }

    private static int inputMarker(String prompt) {
        int marker = prompt.lastIndexOf(INPUT_MARKER);
        if (marker < 0) throw new IllegalArgumentException("Missing navigation input");
        return marker;
    }

    private static ObjectNode input(String prompt, int marker) {
        return (ObjectNode) JSON.readTree(prompt.substring(marker + INPUT_MARKER.length()));
    }

    static LlmCompletionOptions completionOptions(JsonNode input, int maxOutputTokens,
            Function<List<String>, Map<String, Object>> decisionSchema) {
        var candidates = input.path("candidates");
        var root = candidates.path(0);
        var wrapper = input.path(WRAPPER_INPUT);
        String rootId = root.path("id").asString();
        String wrapperId = wrapper.path("id").asString();
        if (!"NAVIGATE".equals(input.path("phase").asString()) || !candidates.isArray() || candidates.size() != 1
                || rootId.isBlank() || !rootId.equals(root.path("root").asString()) || !root.path("container").asBoolean()
                || wrapperId.isBlank() || wrapperId.equals(rootId) || !rootId.equals(wrapper.path("root").asString())
                || !wrapper.path("container").asBoolean()) {
            throw new IllegalArgumentException("Composite navigation requires one virtual root and its structural wrapper");
        }
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put(ROOT_DECISION, decisionSchema.apply(List.of(rootId)));
        properties.put(WRAPPER_DECISION, Map.of("anyOf", List.of(decisionSchema.apply(List.of(wrapperId)), Map.of("type", "null"))));
        return new LlmCompletionOptions(SCHEMA, Map.of("type", "object", "additionalProperties", false,
                "required", List.copyOf(properties.keySet()), "properties", properties), maxOutputTokens);
    }

    record Reply(Decision root, Decision wrapper, String wrapperEvidence, String wrapperError) { }

    static Reply decode(JsonNode envelope, Query rootQuery, Query wrapperQuery,
            BiFunction<Query, String, Decision> decodeSingleton) {
        if (!envelope.isObject() || !envelope.has(ROOT_DECISION)
                || !Set.of(ROOT_DECISION, WRAPPER_DECISION).containsAll(envelope.propertyNames())) {
            throw new RelationSearchEngine.InvalidResponseException("Unexpected composite navigation fields");
        }
        Decision root = decodeSingleton.apply(rootQuery, singleton(envelope.get(ROOT_DECISION)));
        JsonNode wrapper = envelope.get(WRAPPER_DECISION);
        if (root.outcome() != Outcome.DESCEND && root.outcome() != Outcome.MATCH) {
            String failure = wrapper != null && wrapper.isNull() ? null : "A non-descending root requires a null wrapper decision";
            return new Reply(root, null, null, failure);
        }
        if (wrapper == null || wrapper.isNull()) {
            return new Reply(root, null, null, "Missing decision for the structural wrapper");
        }
        try {
            String evidence = singleton(wrapper);
            return new Reply(root, decodeSingleton.apply(wrapperQuery, evidence), evidence, null);
        } catch (RelationSearchEngine.InvalidResponseException invalid) {
            return new Reply(root, null, null, invalid.getMessage());
        }
    }

    private static String singleton(JsonNode decision) {
        return JSON.writeValueAsString(Map.of("decisions", List.of(decision)));
    }

    private static String readGuidance() {
        try (var stream = ConditionalRootNavigation.class.getResourceAsStream("/prompts/internal/relation-navigate-root-wrapper-v1.txt")) {
            if (stream == null) throw new IllegalStateException("Missing composite navigation guidance");
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not load composite navigation guidance", error);
        }
    }
}
