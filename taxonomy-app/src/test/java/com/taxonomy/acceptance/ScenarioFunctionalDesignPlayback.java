package com.taxonomy.acceptance;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Authored protocol evidence for the source-bound functional-design exchange; no wildcard source. */
public final class ScenarioFunctionalDesignPlayback {
    private ScenarioFunctionalDesignPlayback() { }
    static final String SCHEMA = "functional_design_v1";
    private static final String HEADER = SCHEMA + ": ";
    private static final String INPUT = "\nINPUT\n";
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final Set<String> STEP = Set.of("id", "passage", "actor", "role", "action", "object", "inputState", "outputState", "condition", "kind");
    private static final Set<String> LOCAL_STEP = Set.of("id", "passage", "actor", "action", "object", "inputState", "outputState", "kind");
    private static final Set<String> KINDS = Set.of("FUNCTION", "CONSTRAINT", "QUALITY", "PROHIBITION");
    private static final Set<String> TRANSFER = Set.of("fromStep", "toStep", "object", "state", "firstPassage", "passage", "reference");
    private static final Set<String> GAP = Set.of("passage", "question");

    static boolean accepts(String prompt, String schemaName) {
        return prompt.startsWith(HEADER) || SCHEMA.equals(schemaName);
    }

    /** Route an isolated lineage fixture through the same provider contract as application scenarios. */
    public static java.util.Optional<String> replyFor(JsonNode request, String original) {
        String prompt = request.at("/messages/0/content").asText();
        String schema = request.at("/response_format/json_schema/name").asText();
        if (!accepts(prompt, schema)) return java.util.Optional.empty();
        validateWire(request);
        var packet = parse(prompt, schema);
        require(packet.matches(original), "Unknown functional design source/passages");
        return java.util.Optional.of(packet.response());
    }

    static void validateWire(JsonNode body) {
        var schema = body.at("/response_format/json_schema");
        require("json_schema".equals(body.at("/response_format/type").asText()) && SCHEMA.equals(schema.path("name").asText())
                && schema.path("strict").isBoolean() && schema.path("strict").asBoolean(), "Invalid functional design response schema");
        var root = schema.path("schema");
        object(root, Set.of("steps", "transfers", "gaps"));
        Map.of("steps", STEP, "transfers", TRANSFER, "gaps", GAP).forEach((key, fields) -> {
            var list = root.path("properties").path(key);
            require("array".equals(list.path("type").asText()), "Expected functional design array: " + key);
            var row = list.path("items");
            object(row, fields);
            fields.forEach(name -> require((name.equals("passage") || name.equals("firstPassage") ? "integer" : "string")
                    .equals(row.path("properties").path(name).path("type").asText()), "Invalid functional field: " + name));
        });
    }

    private static void object(JsonNode schema, Set<String> fields) {
        require("object".equals(schema.path("type").asText()) && schema.path("additionalProperties").isBoolean()
                && !schema.path("additionalProperties").asBoolean()
                && schema.path("properties").propertyNames().equals(fields)
                && schema.path("required").isArray() && schema.path("required").size() == fields.size()
                && schema.path("required").valueStream().map(JsonNode::asText).collect(java.util.stream.Collectors.toSet()).equals(fields),
                "Functional response schema fields do not match");
    }

    static Packet parse(String prompt, String schemaName) {
        require(prompt.startsWith(HEADER) && SCHEMA.equals(schemaName), "Mismatched functional design prompt/schema");
        int boundary = prompt.indexOf(INPUT);
        require(boundary >= 0, "Missing functional design source packet");
        var input = JSON.readTree(prompt.substring(boundary + INPUT.length()));
        var keys = new java.util.HashSet<>(Set.of("language", "nextStepId", "sourceSha256", "passages", "priorSteps"));
        if (input.has("contextPassages")) keys.add("contextPassages");
        if (input.has("localSteps")) keys.add("localSteps");
        if (input.has("reviewHints")) {
            keys.add("reviewHints");
            var hints = input.path("reviewHints");
            require(hints.isObject() && !hints.isEmpty()
                    && Set.of("fragments","unverifiedDependencies","localOptions").containsAll(hints.propertyNames()),
                    "Unknown review context");
            for (var list : hints.values())
                require(list.isArray() && !list.isEmpty() && list.size() <= 4 && list.values().stream().allMatch(JsonNode::isObject),
                        "Unbounded review context");
        }
        require(input.isObject() && input.propertyNames().equals(keys),
                "Malformed functional design packet");
        var sourceHash = input.path("sourceSha256");
        require(sourceHash.isString() && sourceHash.asText().matches("[a-f0-9]{64}"),
                "Invalid functional design source hash");
        var language = input.path("language").asText();
        require(Set.of("de", "en").contains(language), "Unsupported functional design fixture language");
        var next = input.path("nextStepId").asText();
        require(next.matches("S[1-9][0-9]{0,2}"), "Invalid next functional step");
        var prior = input.path("priorSteps");
        require(prior.isArray() && prior.size() <= 8, "Invalid prior functional context");
        var seen = new java.util.HashSet<String>();
        for (var step : prior) {
            require(step.isObject() && step.propertyNames().equals(Set.of("id", "object", "inputState", "outputState"))
                    && step.values().stream().allMatch(JsonNode::isString)
                    && step.path("id").asText().matches("S[1-9][0-9]{0,2}") && seen.add(step.path("id").asText())
                    && !next.equals(step.path("id").asText()), "Invalid prior functional step");
        }
        if (input.has("localSteps")) {
            var seeds = input.path("localSteps");
            require(seeds.isArray() && !seeds.isEmpty() && seeds.size() <= 36, "Invalid local proposal");
            for (var seed : seeds) {
                var passage = input.path("passages").path(seed.path("passage").asText());
                require(seed.isObject() && seed.propertyNames().equals(LOCAL_STEP)
                        && seed.path("passage").isIntegralNumber() && passage.isString()
                        && seed.path("kind").isString() && KINDS.contains(seed.path("kind").asText())
                        && seed.path("actor").isString() && passage.asText().contains(seed.path("actor").asText())
                        && seed.path("id").asText().matches("S[1-9][0-9]{0,2}") && seen.add(seed.path("id").asText())
                        && !next.equals(seed.path("id").asText()) && seed.path("object").isString()
                        && passage.asText().contains(seed.path("object").asText()), "Unbound local proposal");
            }
        }
        var values = new TreeMap<Integer, String>();
        var passages = input.path("passages");
        require(passages.isObject() && !passages.isEmpty(), "Missing functional design passages");
        passages.properties().forEach(entry -> {
            require(entry.getKey().matches("[1-9][0-9]{0,4}") && entry.getValue().isString() && !entry.getValue().asText().isBlank(),
                    "Invalid functional design passage");
            values.put(Integer.parseInt(entry.getKey()), entry.getValue().asText());
        });
        require(values.lastKey() - values.firstKey() + 1 == values.size(), "Noncontiguous functional design passages");
        var context = new TreeMap<Integer, String>();
        if (input.has("contextPassages")) {
            var previous = input.path("contextPassages");
            require(previous.isObject() && previous.size() > 0 && previous.size() <= 4, "Invalid source context");
            previous.properties().forEach(entry -> {
                require(entry.getKey().matches("[1-9][0-9]{0,4}") && entry.getValue().isString(), "Invalid context passage");
                int number = Integer.parseInt(entry.getKey());
                require(number < values.firstKey() && (number == 1 || number >= values.firstKey() - 3), "Out of range context passage");
                context.put(number, entry.getValue().asText());
            });
        }
        return new Packet(language, Integer.parseInt(next.substring(1)), java.util.Collections.unmodifiableMap(values),
                Map.copyOf(context), sourceHash.asText(), ScenarioLlmPlayback.sha256(input.toString()));
    }

    record Packet(String language, int next, Map<Integer, String> passages, Map<Integer, String> context,
                  String sourceSha256, String inputSha256) {
        String ruleId() { return "functional-design:" + inputSha256; }

        boolean matches(String original) {
            if (!sourceSha256.equals(ScenarioLlmPlayback.sha256(original))) return false;
            var sentences = BreakIterator.getSentenceInstance(Locale.forLanguageTag(language));
            sentences.setText(original);
            var units = new ArrayList<String>();
            int from = sentences.first();
            for (int to = sentences.next(); to != BreakIterator.DONE; from = to, to = sentences.next())
                original.substring(from, to).lines().map(String::strip).filter(s -> !s.isEmpty()).forEach(units::add);
            return java.util.stream.Stream.concat(passages.entrySet().stream(), context.entrySet().stream()).allMatch(e -> e.getKey() <= units.size() && units.get(e.getKey() - 1).equals(e.getValue()));
        }

        String response() {
            var result = JSON.createObjectNode();
            var steps = result.putArray("steps");
            result.putArray("transfers");
            var gaps = result.putArray("gaps");
            int id = next;
            for (var entry : passages.entrySet()) {
                var text = entry.getValue();
                var authored = RESPONSES.path(text);
                for (var clause : authored.path("steps")) {
                    steps.addObject().put("id", "S" + id++).put("passage", entry.getKey())
                            .put("actor", "").put("role", "").put("object", clause.path("object").asText())
                            .put("action", clause.path(language).asText()).put("kind", clause.path("kind").asText())
                            .put("inputState", "").put("outputState", "").put("condition", "");
                }
                if (authored.path("steps").isEmpty()) {
                    // A separately registered adopted addition can lack an authored disposition.
                    // Keep it open instead of extending evidence from similar words in another passage.
                    String pending = language.equals("de") ? "Welche fachliche Zuordnung ist für diese Quellstelle nach Prüfung belegt?"
                            : "What functional interpretation is supported for this passage after review?";
                    gaps.addObject().put("passage", entry.getKey()).put("question", authored.path(language).asText(pending));
                }
            }
            return JSON.writeValueAsString(result);
        }
    }

    private static final JsonNode RESPONSES = loadResponses();

    private static JsonNode loadResponses() {
        try (var input = ScenarioFunctionalDesignPlayback.class.getResourceAsStream("/scenarios/functional-design-replies.json")) {
            if (input == null) throw new IllegalStateException("Missing authored functional design replies");
            var rules = JSON.readTree(input);
            rules.properties().forEach(entry -> {
                var response = entry.getValue();
                require(response.path("steps").isArray(), "Missing functional steps in scenario corpus");
                for (var step : response.path("steps")) {
                    String object = step.path("object").asText();
                    require(!object.isBlank() && entry.getKey().contains(object)
                                    && KINDS.contains(step.path("kind").asText())
                                    && !step.path("de").asText().isBlank() && !step.path("en").asText().isBlank(),
                            "Invalid authored functional step");
                }
            });
            return rules;
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException("Cannot read authored functional design replies", failure);
        }
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }
}
