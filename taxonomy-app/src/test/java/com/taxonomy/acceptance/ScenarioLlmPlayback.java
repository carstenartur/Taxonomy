package com.taxonomy.acceptance;

import com.taxonomy.analysis.relations.RelationSearchProtocol;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;

/** Test-only semantic response corpus. No live fallback is possible. */
public final class ScenarioLlmPlayback {
    private static final Pattern KEYS = Pattern.compile("EXACTLY these keys: ([^\\r\\n]+)");
    private static final Pattern BUDGET = Pattern.compile("distribute the parent relevance score of (\\d+(?:\\.\\d+)?)(?=\\s|$)");
    private static final String REQUIREMENT_PREFIX = "Business Requirement: ";
    private static final String ROOT_HEADING = "Taxonomy root: ";
    private static final Set<String> ROOT_CODES = Set.of("BP", "BR", "CI", "CO", "CP", "CR", "IP", "UA");
    private static final String ROOT_PROMPT = "You assess the independent relevance of the offered C3 taxonomy root";
    private static final ObjectMapper ORDERED = JsonMapper.builder().enable(JsonNodeFeature.WRITE_PROPERTIES_SORTED).build();
    private final ObjectMapper json = new ObjectMapper();
    private final JsonNode fixture;
    private final ScenarioRelationPlayback relationPlayback;
    private final ScenarioReformulationPlayback reformulationPlayback;
    private final Map<String, JsonNode> rules = new LinkedHashMap<>();
    private final List<CallEvidence> calls = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private final List<PromptEvidence> prompts = new ArrayList<>();
    private final List<ScenarioLlmPlayback> adoptedSources = new ArrayList<>();
    private ResponsePause nextReformulationPause;
    private ScenarioCallJournal.Writer callJournal;
    private boolean compact;

    private interface PromptEvidence { String prompt(); }
    private record LiteralPrompt(String prompt) implements PromptEvidence { }
    private record CallEvidence(AcceptedCall summary, Call retained, ScenarioCallJournal.Reference reference) implements PromptEvidence {
        String ruleId() { return summary.ruleId(); }
        String promptSha256() { return summary.promptSha256(); }
        Call full() {
            if (retained != null) return retained;
            try { return reference.read(); }
            catch (java.io.IOException failure) { throw new java.io.UncheckedIOException("Cannot read accepted provider exchange", failure); }
        }
        @Override public String prompt() { return full().prompt(); }
    }

    /** Hold one validated remote response while the real HTTP client changes the proposal. */
    public synchronized ResponsePause pauseNextReformulation() {
        require(nextReformulationPause == null, "A provider response is already armed");
        return nextReformulationPause = new ResponsePause();
    }
    public static final class ResponsePause implements AutoCloseable {
        private final java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        private final java.util.concurrent.CountDownLatch released = new java.util.concurrent.CountDownLatch(1);
        public boolean awaitRequest() throws InterruptedException { return entered.await(40, java.util.concurrent.TimeUnit.SECONDS); }
        private void hold() {
            entered.countDown();
            try { require(released.await(60, java.util.concurrent.TimeUnit.SECONDS), "Paused provider response timed out"); }
            catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw new IllegalStateException(failure); }
        }
        @Override public void close() { released.countDown(); }
    }

    public ScenarioLlmPlayback(JsonNode fixture) {
        this.fixture = fixture.deepCopy();
        this.relationPlayback = new ScenarioRelationPlayback(this.fixture);
        this.reformulationPlayback = new ScenarioReformulationPlayback(this.fixture);
        require(fixture.path("schemaVersion").asInt() == 1, "Unsupported scenario schema");
        require(!fixture.at("/requirement/text").asText().isBlank(), "Missing requirement");
        Set<String> ids = new HashSet<>();
        for (JsonNode rule : fixture.path("replies")) {
            String id = rule.path("id").asText();
            require(!id.isBlank() && ids.add(id), "Duplicate or missing response ID: " + id);
            List<String> keys = strings(rule.path("keys"));
            require(!keys.isEmpty() && new HashSet<>(keys).size() == keys.size(), "Duplicate or missing keys: " + id);
            String task = rule.path("task").asText();
            require(Set.of("categories", "products").contains(task), "Unknown task: " + id);
            require(rule.path("answers").isObject(), "Missing answers: " + id);
            BigDecimal total = BigDecimal.ZERO;
            for (var entry : rule.path("answers").properties()) {
                var answer = entry.getValue();
                require(keys.contains(entry.getKey()), "Answer outside requested keys: " + id);
                BigDecimal score = percentage(answer.path("score"), "answer: " + id + "/" + entry.getKey());
                require(answer.path("reason").isString() && !answer.path("reason").asText().isBlank(), "Invalid answer: " + id);
                total = total.add(score);
            }
            for (String key : keys) require(rule.path("answers").has(key), "Missing answer: " + id + "/" + key);
            BigDecimal budget = task.equals("products") ? BigDecimal.valueOf(-1)
                    : percentage(rule.path("parentScore"), "budget: " + id);
            boolean independentRoot = keys.size() == 1 && ROOT_CODES.contains(keys.getFirst());
            require(!task.equals("categories") || independentRoot || total.signum() == 0 || total.compareTo(budget) == 0,
                    "Budget mismatch: " + id);
            String signature = signature(task, budget, keys);
            require(rules.putIfAbsent(signature, rule.deepCopy()) == null, "Duplicate response scope: " + id);
        }
        require(!rules.isEmpty(), "Empty response corpus");
    }
    public static ScenarioLlmPlayback flood() throws Exception {
        try (var input = ScenarioLlmPlayback.class.getResourceAsStream("/scenarios/flood-information.json")) {
            var mapper = new ObjectMapper();
            var fixture = mapper.readTree(input);
            String exclusionResource = fixture.at("/relationPlayback/exclusionResource").asString();
            require(exclusionResource.startsWith("/scenarios/") && !exclusionResource.contains(".."),
                    "Missing scenario exclusion resource");
            try (var exclusions = ScenarioLlmPlayback.class.getResourceAsStream(exclusionResource)) {
                require(exclusions != null, "Missing authored relation exclusion resource: " + exclusionResource);
                ((tools.jackson.databind.node.ObjectNode) fixture.path("relationPlayback")).set("exclusions", ScenarioExclusionResource.expand(mapper.readTree(exclusions)));
            }
            return new ScenarioLlmPlayback(fixture);
        }
    }
    public JsonNode fixture() { return fixture.deepCopy(); }

    /** Keep accepted exchange identity and size for timed runs, without retaining their bodies. */
    public synchronized void recordCompactCalls() {
        require(callJournal == null && prompts.isEmpty() && adoptedSources.isEmpty()
                        && !fixture.path("scenarioReformulation").asBoolean(),
                "Compact evidence requires a new scoring and relation playback");
        compact = true;
    }

    public synchronized void recordCallsTo(java.nio.file.Path journal) throws java.io.IOException {
        require(!compact && callJournal == null && callCount() == 0, "Call journal must be registered before any exchange");
        if (journal.getParent() != null) java.nio.file.Files.createDirectories(journal.getParent());
        java.nio.file.Files.createFile(journal);
        callJournal = new ScenarioCallJournal.Writer(journal);
    }

    private void accepted(Call call, int promptIndex) {
        var summary = new AcceptedCall(call.ruleId(), call.promptSha256(), call.responseSha256(),
                call.prompt().length(), call.response().length());
        CallEvidence evidence;
        if (callJournal != null) {
            try { evidence = new CallEvidence(summary, null, callJournal.accept(call)); }
            catch (java.io.IOException failure) {
                throw new java.io.UncheckedIOException("Cannot journal accepted provider exchange", failure);
            }
        } else evidence = new CallEvidence(summary, compact ? null : call, null);
        calls.add(evidence);
        // Promote the same arrival slot only after the complete response is accepted.
        if (!compact) prompts.set(promptIndex, evidence);
    }

    /** Test driver registers only text read back after its explicit authenticated adoption command. */
    public synchronized void registerAdoptedSource(String source) {
        require(fixture.path("scenarioReformulation").asBoolean(false), "Only the scenario workflow binds adoption sources");
        String original = fixture.at("/requirement/text").asText();
        // Only the comparison undoes compact draft paragraph breaks. Reanalysis uses the exact adopted text.
        String restored = source.startsWith(original) ? source : source.replaceAll("(?<=[.!?])\n\n(?=\\p{Lu})", " ");
        require((restored.startsWith(original + " ") || restored.startsWith(original + "\n\n"))
                        && !restored.substring(original.length()).isBlank(),
                "Adopted fixture must retain the complete original and add reviewed offer text");
        require(adoptedSources.stream().noneMatch(p -> p.fixture.at("/requirement/text").asText().equals(source)), "Duplicate adoption source");
        var next = (tools.jackson.databind.node.ObjectNode) fixture.deepCopy();
        ((tools.jackson.databind.node.ObjectNode) next.path("requirement")).put("text", source);
        var playback = new ScenarioLlmPlayback(next);
        playback.callJournal = callJournal;
        adoptedSources.add(playback);
    }

    public String respond(String prompt) { return respond(prompt, ""); }

    public synchronized String respond(String prompt, String responseFormat) {
        int promptIndex = prompts.size();
        prompts.add(new LiteralPrompt(compact ? null : prompt));
        try {
            if (ScenarioFunctionalDesignPlayback.accepts(prompt, responseFormat)) {
                var packet = ScenarioFunctionalDesignPlayback.parse(prompt, responseFormat);
                if (!packet.matches(fixture.at("/requirement/text").asText())) {
                    var adopted = adoptedSources.stream()
                            .filter(source -> packet.matches(source.fixture.at("/requirement/text").asText()))
                            .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown functional design source/passages"));
                    return delegate(adopted, prompt, responseFormat, promptIndex);
                }
                String body = envelope(packet.response());
                accepted(new Call(packet.ruleId(), sha256(prompt), sha256(body), prompt, body), promptIndex);
                return body;
            }
            if (!adoptedSources.isEmpty()) {
                String source = requestSource(prompt);
                for (var next : adoptedSources) if (normalize(source).equals(normalize(next.fixture.at("/requirement/text").asText()))) {
                    return delegate(next, prompt, responseFormat, promptIndex);
                }
            }
            if (ScenarioReformulationPlayback.accepts(prompt, responseFormat)) {
                var reply = reformulationPlayback.respond(prompt, responseFormat);
                var pause = nextReformulationPause; nextReformulationPause = null;
                if (pause != null) pause.hold();
                String body = envelope(reply.content());
                accepted(new Call(reply.id(), sha256(prompt), sha256(body), prompt, body), promptIndex);
                return body;
            }
            if (RelationSearchProtocol.hasRelationPromptHeader(prompt)) {
                var reply = relationPlayback.respond(prompt);
                String body = envelope(reply.content());
                accepted(new Call(reply.id(), sha256(prompt), sha256(body), prompt, body), promptIndex);
                return body;
            }
            String requirement = scoringRequirement(prompt);
            require(normalize(requirement).equals(normalize(fixture.at("/requirement/text").asText())), "Unknown scenario requirement");
            String keyText = unique(KEYS, prompt, "requested keys");
            List<String> keys = Arrays.stream(keyText.split(",")).map(String::strip).toList();
            require(new HashSet<>(keys).size() == keys.size(), "Duplicate requested keys");
            boolean products = prompt.contains("Score every candidate independently from 0 to 100");
            boolean root = prompt.startsWith(ROOT_PROMPT);
            require(!(products && root), "Ambiguous task");
            if (root) {
                require(keys.size() == 1 && ROOT_CODES.contains(keys.getFirst()), "Unknown root question");
                require(prompt.contains("\n" + keys.getFirst() + ": "), "Missing offered root node");
            }
            BigDecimal budget = products ? BigDecimal.valueOf(-1) : root ? BigDecimal.valueOf(100)
                    : new BigDecimal(unique(BUDGET, prompt, "category task and budget"));
            require(!(products || root) || !BUDGET.matcher(prompt).find(), "Ambiguous task");
            JsonNode rule = rules.get(signature(products ? "products" : "categories", budget, keys));
            require(rule != null, "Unknown response scope: " + String.join(",", keys));
            var answer = json.createObjectNode();
            for (String key : new TreeSet<>(keys)) {
                answer.set(key, rule.path("answers").get(key).deepCopy());
            }
            String body = envelope(json.writeValueAsString(answer));
            accepted(new Call(rule.path("id").asText(), sha256(prompt), sha256(body), prompt, body), promptIndex);
            return body;
        } catch (RuntimeException failure) {
            failures.add(failure.getMessage());
            throw failure instanceof IllegalArgumentException invalid ? invalid
                    : new IllegalArgumentException("Invalid scenario request", failure);
        }
    }

    private String delegate(ScenarioLlmPlayback adopted, String prompt, String responseFormat, int promptIndex) {
        String body = adopted.respond(prompt, responseFormat);
        // Keep the original arrival slot without retaining a second copy of the delegated prompt.
        prompts.set(promptIndex, adopted.prompts.getLast());
        return body;
    }

    private String envelope(String content) {
        if (!compact) return json.writeValueAsString(Map.of("choices", List.of(Map.of("message",
                Map.of("role", "assistant", "content", content)))));
        // Map.of iteration is process-dependent, including in relation answer objects.
        var body = json.createObjectNode();
        var message = body.putArray("choices").addObject().putObject("message");
        message.put("role", "assistant");
        message.put("content", ORDERED.writeValueAsString(ORDERED.readTree(content)));
        return ORDERED.writeValueAsString(body);
    }

    public synchronized List<Call> calls() { var all = new ArrayList<Call>(); if (!compact) calls.forEach(call -> all.add(call.full())); adoptedSources.forEach(p -> all.addAll(p.calls())); return List.copyOf(all); }
    public synchronized List<AcceptedCall> acceptedCalls() {
        return calls.stream().map(CallEvidence::summary).toList();
    }
    public synchronized int callCount() { return calls.size() + adoptedSources.stream().mapToInt(ScenarioLlmPlayback::callCount).sum(); }
    public synchronized int promptCount() { return prompts.size(); }
    public synchronized List<String> prompts() {
        return compact ? List.of() : prompts.stream().map(PromptEvidence::prompt).toList();
    }
    public synchronized List<String> failures() { return List.copyOf(failures); }
    private String requestSource(String prompt) {
        for (String marker : List.of("\nINPUT_DATA_JSON\n", "\nRECONCILIATION_DATA_JSON\n")) {
            int at = prompt.indexOf(marker);
            if (at >= 0) return json.readTree(prompt.substring(at + marker.length()).split("\\nVALIDATION_ERRORS", 2)[0]).at("/baseline/originalText").asText();
        }
        if (RelationSearchProtocol.hasRelationPromptHeader(prompt)) {
            int input = prompt.lastIndexOf("INPUT\n");
            require(input >= 0, "Unknown relation protocol");
            return json.readTree(prompt.substring(input + 6)).path("original").asText();
        }
        return scoringRequirement(prompt);
    }

    private static String scoringRequirement(String prompt) {
        int marker = prompt.indexOf(REQUIREMENT_PREFIX);
        require(marker >= 0, "Missing requirement");
        int start = marker + REQUIREMENT_PREFIX.length();
        int end = requirementEnd(prompt, start);
        require(end >= 0, "Missing requirement");
        int next = prompt.indexOf(REQUIREMENT_PREFIX, end);
        require(next < 0 || requirementEnd(prompt, next + REQUIREMENT_PREFIX.length()) < 0, "Ambiguous requirement");
        return prompt.substring(start, end);
    }

    // Only a blank separator followed by a known heading ends the source. Scan
    // forward once, even if the source itself repeats the requirement label.
    private static int requirementEnd(String prompt, int start) {
        int separator = -1;
        int newline = prompt.indexOf('\n', start);
        while (newline >= 0) {
            int next = prompt.indexOf('\n', newline + 1);
            if (next < 0) break;
            int end = prompt.charAt(next - 1) == '\r' ? next - 1 : next;
            String line = prompt.substring(newline + 1, end);
            if (line.isBlank()) {
                if (separator < 0) separator = newline;
            } else {
                if (separator >= 0 && isScoringHeading(line)) return separator;
                separator = -1;
            }
            newline = next;
        }
        return -1;
    }

    private static boolean isScoringHeading(String line) {
        return line.indexOf('\r') < 0 && (line.endsWith("Categories:")
                || line.equals("Concrete Information Product candidates:")
                || line.equals("Nodes to evaluate:")
                || line.startsWith(ROOT_HEADING) && line.length() > ROOT_HEADING.length());
    }

    public synchronized void reject(String reason) {
        failures.add(reason);
        throw new IllegalArgumentException(reason);
    }

    public synchronized void verifyCoverage(int repetitions) {
        if (!failures.isEmpty()) throw new AssertionError("Unmatched LLM calls: " + failures);
        for (var rule : rules.values()) {
            String id = rule.path("id").asText();
            long actual = calls.stream().filter(call -> call.ruleId().equals(id)).count();
            if (actual != repetitions) throw new AssertionError(id + ": expected " + repetitions + " calls, got " + actual);
        }
    }

    public synchronized void verifyRelationCoverage(int repetitions) {
        if (!failures.isEmpty()) throw new AssertionError("Unmatched LLM calls: " + failures);
        relationPlayback.verifyCoverage(repetitions);
        Map<String, Long> frequencies = calls.stream().filter(call -> call.ruleId().startsWith("relation:"))
                .collect(java.util.stream.Collectors.groupingBy(CallEvidence::promptSha256, java.util.stream.Collectors.counting()));
        for (var entry : frequencies.entrySet()) {
            if (entry.getValue() != repetitions) {
                throw new AssertionError("Unstable repeated relation query " + entry.getKey() + ": " + entry.getValue());
            }
        }
    }

    public synchronized Map<String, Object> relationCoverage() { return relationPlayback.coverage(); }

    public synchronized void verifyReformulationCoverage(int repetitions) {
        if (!failures.isEmpty()) throw new AssertionError("Unmatched LLM calls: " + failures);
        for (var rule : fixture.path("reformulationReplies")) {
            String id = rule.path("id").asText();
            long actual = calls.stream().filter(call -> call.ruleId().equals(id)).count();
            if (actual != repetitions) throw new AssertionError(id + ": expected " + repetitions + " calls, got " + actual);
        }
    }

    private static String signature(String task, BigDecimal budget, List<String> keys) {
        return task + ":" + budget.stripTrailingZeros().toPlainString() + ":" + String.join(",", new TreeSet<>(keys));
    }
    private static BigDecimal percentage(JsonNode value, String label) {
        require(value.isNumber(), "Invalid " + label);
        BigDecimal number;
        try { number = value.decimalValue(); }
        catch (NumberFormatException invalid) { throw new IllegalArgumentException("Invalid " + label, invalid); }
        require(number.compareTo(BigDecimal.ZERO) >= 0 && number.compareTo(BigDecimal.valueOf(100)) <= 0,
                "Invalid " + label);
        return number;
    }
    private static List<String> strings(JsonNode node) {
        var result = new ArrayList<String>();
        node.forEach(value -> result.add(value.asText()));
        return result;
    }
    private static String unique(Pattern pattern, String prompt, String label) {
        var matcher = pattern.matcher(prompt);
        require(matcher.find(), "Missing " + label);
        String value = matcher.group(1);
        require(!matcher.find(), "Ambiguous " + label);
        return value;
    }
    private static String normalize(String text) { return text.replaceAll("\\s+", " ").strip(); }
    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }
    public static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }
    /** Actual exchanges make every authored decision reviewable against its rendered prompt. */
    public record Call(String ruleId, String promptSha256, String responseSha256, String prompt, String response) { }
    public record AcceptedCall(String ruleId, String promptSha256, String responseSha256,
                               int promptCharacters, int responseCharacters) { }
}
