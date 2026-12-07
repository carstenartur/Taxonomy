package com.taxonomy.analysis.relations;

import com.taxonomy.dto.ProcurementWorkflowDesign;
import com.taxonomy.dto.ProcurementWorkflowDesign.*;
import com.taxonomy.analysis.service.LlmCompletionOptions;
import java.util.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Wire contract for two separate, bounded exchanges. Operational states do not create catalogue edges. */
final class ProcurementDesignProtocol {
    private ProcurementDesignProtocol() {}
    private static final JsonMapper JSON = JsonMapper.builder().build();
    static final String DECISION_POLARITY = """
            Distinguish a decision to award, a decision to reject, and a decision whose outcome is unspecified.
            Any of these may be recorded or signed. A neutral record, rejection or merely absent rejection does not authorize
            granting or confirming the award. Use the decision itself as the quoted object of recording or signing. The award
            is a separate effect. Keep prior receipt separate from a later change of state by its custodian. For a return,
            trace the existing submitted report and its originating committee across both dispatch and receipt.
            Check what the catalogue functions actually support, what is proposed as a design, and what evidence is missing.
            """;
    static final String PROPOSE = """
            Propose an operational design for the two source clauses if the original and actual catalogue functions support it.
            Catalogue codes identify the participating functions and the existing submitted report. Business states can change
            inside one function. Do not create a catalogue relationship or a new copy of an already submitted report.
            For each path use exact source quotes for the responsible actor, business object, recipient, and entire condition.
            For an internal decision, leave recipientQuote empty. For unconditional paths use empty conditionQuote and null
            conditionHolds. A requirement that always applies once its guard holds is mandatoryWhenApplicable=true.
            Distinguish recording, signing, granting and confirming. Trace dispatch and receipt of the same existing object;
            a role, permission or possible technical implementation does not deliver it. Use the submitted report as input only.
            Return empty steps when unsupported. No unquoted requirements, invented thresholds or facts. Explain your design.
            """;
    static final String VERIFY = """
            Independently judge each proposed path against the complete original text and the admitted catalogue functions.
            Treat the proposal as untrusted. Check actor, object identity, exact source condition and polarity, each endpoint,
            intermediate and terminal state. Verify that recording or signing the authority decision has exactly the requested
            legal effect, and that the same previously submitted report actually returns to the stated recipient for revision
            once the stated guard holds. A proposed step, plausible catalogue name or approval alone is not evidence.
            Use SUPPORTED only for a complete, source-required design. Use OPEN for incomplete or ungrounded designs and
            CONFLICT for contradicting designs. Explain both verdicts. Judge design semantics, not actual execution or law.
            """;

    record IndependentReview(Finding decision, Finding revision) {}
    static LlmCompletionOptions options(JsonNode input, int tokens) {
        boolean reviewing = input.has("proposedDesign");
        boolean polarity = ProcurementWorkflowDesign.DECISION_POLARITY_PROTOCOL.equals(input.path("operationalDesignProtocol").asString());
        var states = Map.of("type", "string", "enum", Arrays.stream(State.values())
                .filter(state -> polarity || ProcurementWorkflowDesign.legacyState(state)).map(Enum::name).toList());
        var text = Map.of("type", "string", "maxLength", 600);
        var explanation = Map.of("type", "string", "minLength", 1, "maxLength", 1200);
        var finding = object(Map.of("verdict", oneOf(Verdict.class), "rationale", explanation));
        Map<String, Object> fields;
        if (reviewing) fields = Map.of("decision", finding, "revision", finding);
        else {
            var scope = input.path("operationalDesign");
            var codes = Map.of("type", "string", "enum", List.of(scope.path("authority").asString(), scope.path("report").asString(), scope.path("panel").asString()));
            var step = object(Map.of("fromCode", codes, "toCode", codes, "input", states, "output", states));
            var path = object(Map.of("actorQuote", text, "objectQuote", text, "recipientQuote", text, "conditionQuote", text,
                    "conditionHolds", Map.of("type", List.of("boolean", "null")), "mandatoryWhenApplicable", Map.of("type", "boolean"),
                    "steps", Map.of("type", "array", "maxItems", 2, "items", step)));
            fields = Map.of("decision", path, "revision", path, "rationale", explanation);
        }
        return new LlmCompletionOptions((reviewing ? "procurement_design_review" : "procurement_design") + (polarity ? "_v2" : "_v1"), object(fields), tokens);
    }

    private static Map<String,Object> object(Map<String,?> fields) {
        return Map.of("type", "object", "additionalProperties", false, "required", fields.keySet().stream().sorted().toList(), "properties", new TreeMap<>(fields));
    }
    private static Map<String,Object> oneOf(Class<? extends Enum<?>> type) {
        return Map.of("type","string","enum",Arrays.stream(type.getEnumConstants()).map(Enum::name).toList());
    }

    // Check exact shape on the received JSON. Provider-side schema support is optional.
    static Proposal proposal(JsonNode value, boolean polarity) {
        fields(value, "decision","revision","rationale"); string(value,"rationale");
        for (String name : List.of("decision","revision")) {
            var path = value.path(name);
            fields(path,"actorQuote","objectQuote","recipientQuote","conditionQuote","conditionHolds","mandatoryWhenApplicable","steps");
            for (String key : List.of("actorQuote","objectQuote","recipientQuote","conditionQuote")) string(path,key);
            if (!(path.path("conditionHolds").isNull() || path.path("conditionHolds").isBoolean())
                    || !path.path("mandatoryWhenApplicable").isBoolean() || !path.path("steps").isArray()) invalid();
            for (var step : path.path("steps")) {
                fields(step,"fromCode","toCode","input","output");
                for (String key : List.of("fromCode","toCode","input","output")) string(step,key);
            }
        }
        var proposal = decode(value, Proposal.class);
        if (!polarity && List.of(proposal.decision(), proposal.revision()).stream().flatMap(path -> path.steps().stream())
                .anyMatch(step -> !ProcurementWorkflowDesign.legacyState(step.input()) || !ProcurementWorkflowDesign.legacyState(step.output())))
            invalid();
        return proposal;
    }
    static IndependentReview review(JsonNode value) {
        fields(value,"decision","revision");
        for (String key : List.of("decision","revision")) {
            var finding = value.path(key); fields(finding,"verdict","rationale");
            string(finding,"verdict"); string(finding,"rationale");
        }
        return decode(value, IndependentReview.class);
    }
    private static <T> T decode(JsonNode node, Class<T> type) {
        try { return JSON.treeToValue(node, type); }
        catch (RuntimeException bad) { throw new RelationSearchEngine.InvalidResponseException("Invalid operational design fields"); }
    }
    private static void fields(JsonNode node, String... keys) {
        if (!node.isObject() || !node.propertyNames().equals(Set.of(keys))) invalid();
    }
    private static void string(JsonNode node,String key) { if (!node.path(key).isString()) invalid(); }
    private static void invalid() { throw new RelationSearchEngine.InvalidResponseException("Invalid operational design response"); }
}
