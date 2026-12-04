package com.taxonomy.analysis.reformulation;

import com.taxonomy.analysis.dto.AiTargetDtos.PromptBudget;
import com.taxonomy.analysis.service.*;
import com.taxonomy.reformulation.*;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.extension.api.plugin.PluginInvocation;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceScope;
import tools.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.lang.management.ManagementFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Opt-in read-only planning replay. Evidence is external and all printed measurements are content-free. */
@EnabledIfSystemProperty(named = "reformulation.replay", matches = ".+")
class FrozenRoundReplayTest {
    private final JsonMapper json = JsonMapper.builder(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxStringLength(64_000_000).build()).build())
            // Recorded Spring/Jackson payloads use record declaration order.
            .disable(tools.jackson.databind.MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .disable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    @Test void planFrozenRound() throws Exception {
        Path dir = Path.of(System.getProperty("reformulation.replay"));
        Path read = dir.resolve("workflow-fallback-read");
        var revision = json.readTree(dir.resolve("workflow-fallback-preview/retained-revision-1.json").toFile());
        var runs = json.readTree(read.resolve("run-list.json").toFile());
        assertEquals(1, runs.size());
        var run = runs.get(0);
        assertEquals("CUSTOM_OPENAI", run.path("provider").asText());
        assertEquals(1, revision.path("number").asInt());
        assertEquals(1, run.path("sourceRevision").asInt());
        var baseline = runBaseline(dir, run);
        var statements = List.of(json.treeToValue(revision.path("statements"), Statement[].class));
        var questions = List.of(json.treeToValue(revision.path("questions"), DecisionQuestion[].class));
        var answers = List.of(json.treeToValue(revision.path("answers"), DecisionAnswer[].class));
        assertEquals(0, statements.size());
        assertEquals(5, questions.size());
        assertEquals(0, answers.size());
        var saved = new HashMap<String,NodeSynthesisResult>();
        var indexedFiles = new HashSet<String>();
        var ids = new HashMap<String,String>();
        for (var entry : json.readTree(read.resolve("partial-inventory.json").toFile())) {
            String id = entry.path("checkpointId").asText();
            assertTrue(id.matches("[a-f0-9]{64}"));
            String filename = "partial-" + id + ".json";
            assertTrue(indexedFiles.add(filename), "Duplicate checkpoint in inventory");
            var partial = json.readTree(read.resolve(filename).toFile());
            assertEquals(id, partial.path("checkpointId").asText());
            assertEquals(run.path("id"), partial.path("runId"));
            assertEquals(baseline.sourceVersionId(), partial.path("sourceVersionId").asLong());
            assertEquals(1, partial.path("sourceRevision").asInt());
            assertEquals("NODE", partial.path("kind").asText());
            var node = json.treeToValue(partial.path("node"), NodeSynthesisResult.class);
            assertTrue(node.nodeId().equals(entry.path("nodeId").asText()) && saved.put(node.nodeId(), node) == null);
            ids.put(node.nodeId(), id);
        }
        assertEquals(34, saved.size());
        try (var files = Files.list(read)) {
            var storedFiles = files.map(path -> path.getFileName().toString())
                    .filter(name -> name.matches("partial-[a-f0-9]{64}\\.json")).toList();
            assertTrue(indexedFiles.equals(new HashSet<>(storedFiles)), "Inventory and stored node files disagree");
        }

        var provider = LlmProvider.CUSTOM_OPENAI.id();
        var config = mock(LlmProviderConfig.class);
        when(config.getActiveProviderId()).thenReturn(provider);
        when(config.isProviderConfigured(provider)).thenReturn(true);
        when(config.isCustomLlmStructuredOutputEnabled()).thenReturn(true);
        when(config.getCustomLlmContextWindowTokens()).thenReturn(32_768);
        when(config.getCustomLlmMaxOutputTokens()).thenReturn(4_096);
        when(config.getMaxOutputTokens(provider)).thenReturn(4_096);
        var target = new AiTargetCatalogService(config).describeProvider("CUSTOM_OPENAI");
        assertEquals(new PromptBudget(114_688, 114_688, 28_672), target.promptBudget());
        var policy = new AiPromptBudgetPolicy(null);
        int[] checks = {0}, dispatches = {0};
        var expectedContext = new JsonNode[1];
        var attached = new HashSet<String>();
        var sectionIds = new HashSet<String>();
        var reservedSizes = new ArrayList<Integer>();
        var gateway = new LlmGateway() {
            public String providerName() { return "CUSTOM_OPENAI"; }
            public String extractResponseText(String raw) { return raw; }
            public String sendHttpRequest(String p) { throw new AssertionError("Unexpected unstructured completion"); }
            public String sendHttpRequest(String p, String k) { throw new AssertionError("Unexpected unstructured completion"); }
            public String sendHttpRequest(String p, String k, LlmCompletionOptions o) {
                validatePromptBudget(o.budgetText(p));
                dispatches[0]++;
                var data = payload(p);
                assertTrue(data.at("/baseline/originalText").asText().equals(baseline.originalText()));
                String reserved = o.budgetText(p + "\nVALIDATION_ERRORS: " + json.writeValueAsString("\u0000".repeat(256)));
                policy.requireWithinBudget(reserved, target);
                reservedSizes.add(reserved.getBytes(StandardCharsets.UTF_8).length);
                if (data.has("catalogueAttachmentIds")) {
                    Set<String> attachmentIds = new HashSet<>(data.path("catalogueAttachmentIds").values().stream().map(JsonNode::asString).toList());
                    checkContext(expectedContext[0], data.path("frozenNodeContext"), attachmentIds);
                    attached.addAll(attachmentIds);
                    data.path("sections").forEach(section -> sectionIds.add(section.path("id").asString()));
                }
                return "{\"affectedSectionIds\":[],\"sourceResolutions\":[],\"findings\":[]}";
            }
            public void validatePromptBudget(String prompt) {
                checks[0]++;
                assertTrue(prompt.contains("\"response_format\""));
                try { policy.requireWithinBudget(prompt, target); }
                catch (PromptBudgetExceededException rejected) {
                    System.out.printf("Replay rejection check=%d points=%d bytes=%d tokens=%d%n", checks[0],
                            rejected.getInputCharacters(), rejected.getInputBytes(), rejected.getEstimatedInputTokens());
                    String marker = "\nRECONCILIATION_DATA_JSON\n";
                    int offset = prompt.indexOf(marker);
                    if (offset >= 0) {
                        try (var parser = json.createParser(prompt.substring(offset + marker.length()))) {
                            JsonNode data = json.readTree(parser);
                            if (checks[0] == 1) expectedContext[0] = data.path("frozenNodeContext");
                            System.out.printf("Replay rejected payload sections=%d questions=%d descriptions=%d mappings=%d assessments=%d%n",
                                    data.path("sections").size(), data.path("questions").size(),
                                    data.at("/frozenNodeContext/descriptions").size(), data.at("/frozenNodeContext/mappings").size(),
                                    data.at("/frozenNodeContext/nodeAssessments").size());
                        }
                    }
                    throw rejected;
                }
            }
        };
        var registry = mock(LlmGatewayRegistry.class);
        when(registry.getGatewayById(provider)).thenReturn(gateway);
        var nodes = new NodeReformulationService(registry, config, json);
        var checkpointJson = json.rebuild().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();
        var runtime = json.readTree(dir.getParent().resolve("runtime.json").toFile());
        int port = runtime.path("relayPort").asInt();
        assertTrue(port > 0 && port <= 65535);
        String endpointHash = StableIdentityHash.sha256("http://127.0.0.1:" + port + "/v1/chat/completions");
        var scope = baseline.scope();
        String scopeKey = WorkspaceScope.key(run.path("actor").asString(), new WorkspaceContext(run.path("actor").asString(),
                scope.workspaceId(), scope.branch(), scope.repositoryId()));
        var reconciliation = new TreeMap<String,String>();
        run.path("reconcileContext").properties().forEach(e -> reconciliation.put(e.getKey(),e.getValue().asString()));
        var contract = new ReformulationStepFingerprint(run.path("provider").asString(),run.path("model").asString(),
                endpointHash,run.path("promptContent").asString(),run.path("promptVersion").asString(),
                run.path("schemaVersion").asString(),reconciliation,json.treeToValue(run.path("providerBinding"),PluginInvocation.class));
        var firstNode = new NodeSynthesisInput[1];
        var wholeRound = new ReconciliationInput[1];
        var phaseA = new FrozenReformulationEngine(nodes, json).synthesize(baseline, statements, answers, questions,
                ReformulationStepExecutor.of((k,i,t,w) -> {
                    assertEquals("NODE", k);
                    if (firstNode[0] == null) firstNode[0] = (NodeSynthesisInput)i;
                    String nodeId = ((NodeSynthesisInput)i).nodeId();
                    String fingerprint = contract.forInput(checkpointJson,i,t);
                    String checkpointId = StableIdentityHash.sha256(json.writeValueAsString(List.of(scopeKey, run.path("proposalId").asString(), k, fingerprint)));
                    assertTrue(checkpointId.equals(ids.get(nodeId)), "Full input fingerprint differs from the saved checkpoint identity");
                    var result = saved.remove(nodeId);
                    assertTrue(result != null, "Unknown or duplicated node");
                    return result;
                }));
        assertTrue(saved.isEmpty());
        System.out.printf("Replay restored %d nodes, %d sections and %d questions%n",
                phaseA.nodeResults().size(), phaseA.sections().size(), phaseA.questions().size());
        var meter = ManagementFactory.getPlatformMXBean(com.sun.management.ThreadMXBean.class);
        long start = System.nanoTime(), allocated = meter.getCurrentThreadAllocatedBytes();
        try {
            var result = new CrossTaxonomyReconciler(nodes, json).reconcile(baseline, phaseA, answers, questions,
                    ReformulationStepExecutor.of((k,i,t,w) -> {
                        assertEquals("RECONCILE", k);
                        if (i instanceof ReconciliationInput round) wholeRound[0] = round;
                        if (i instanceof BoundedReconciliation.View v)
                            System.out.printf("Replay admitted encoding=%s scope=%s sections=%d questions=%d%n",
                                    v.encoding(),v.scope(),v.input().sections().size(),v.input().questions().size());
                        return w.get();
                    }));
            assertTrue(dispatches[0] > 0 && dispatches[0] <= 17);
            assertEquals(34, sectionIds.size());
            assertTrue(attached.containsAll(sectionIds));
            for (String key : List.of("descriptions", "nodeAssessments", "rawScores"))
                assertTrue(attached.containsAll(expectedContext[0].path(key).propertyNames()));
            expectedContext[0].path("mappings").forEach(m -> assertTrue(attached.contains(m.path("nodeCode").asString())));
            System.out.printf("Replay wire coverage sections=%d descriptions=%d mappings=%d scores=%d assessments=%d reservedBytes=%s%n",
                    sectionIds.size(),expectedContext[0].path("descriptions").size(),expectedContext[0].path("mappings").size(),
                    expectedContext[0].path("rawScores").size(),expectedContext[0].path("nodeAssessments").size(),reservedSizes);
            assertTrue(result.validation().findings().stream().anyMatch(f -> f.code().equals("BOUNDED_RECONCILIATION")));
        } finally {
            System.out.printf("Replay checks=%d simulatedReviews=%d allocatedBytes=%d elapsedMillis=%d%n",
                    checks[0], dispatches[0], meter.getCurrentThreadAllocatedBytes() - allocated,
                    (System.nanoTime() - start) / 1_000_000);
        }
        if (Boolean.parseBoolean(System.getProperty("reformulation.replay.allocations", "true")))
            FrozenPromptAllocationProbe.measure(json, firstNode[0], wholeRound[0]);
    }

    private JsonNode payload(String prompt) {
        String marker = "\nRECONCILIATION_DATA_JSON\n";
        int pos = prompt.indexOf(marker);
        assertTrue(pos >= 0);
        return json.readTree(prompt.substring(pos + marker.length()));
    }

    /** Compare actual decoded attachment values and ordered mapping multiplicity against the whole round. */
    private void checkContext(JsonNode expected, JsonNode context, Set<String> ids) {
        for (String key : List.of("descriptions", "rawScores", "nodeAssessments")) {
            var selected = json.createObjectNode();
            expected.path(key).properties().forEach(e -> { if (ids.contains(e.getKey())) selected.set(e.getKey(),e.getValue()); });
            assertTrue(selected.isEmpty() && context.path(key).isMissingNode() || selected.equals(context.path(key)),
                    "Wire attachment differs from frozen whole round");
        }
        var mappings = json.createArrayNode();
        expected.path("mappings").forEach(m -> { if (ids.contains(m.path("nodeCode").asString())) mappings.add(m); });
        assertTrue(mappings.equals(context.path("mappings")), "Ordered mapping list differs from frozen whole round");
    }

    private ReformulationBaseline runBaseline(Path dir, JsonNode run) throws Exception {
        Path proposal;
        try (var files = Files.newDirectoryStream(dir, "*-proposal-create.json")) {
            var it = files.iterator();
            proposal = it.next();
            assertFalse(it.hasNext());
        }
        try (var parser = json.createParser(proposal.toFile())) {
            assertEquals(JsonToken.START_OBJECT, parser.nextToken());
            while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                String name = parser.currentName();
                parser.nextToken();
                if (name.equals("baseline")) {
                    var b = json.readValue(parser, ReformulationBaseline.class);
                    var context = new TreeMap<>(b.frozenContext());
                    context.put("reformulationPrompt", run.path("promptContent").asString());
                    run.path("reconcileContext").properties().forEach(e -> context.put(e.getKey(), e.getValue().asString()));
                    context.put("reformulationPromptVersion", run.path("promptVersion").asString());
                    context.put("reformulationSchemaVersion", run.path("schemaVersion").asString());
                    return new ReformulationBaseline(b.scope(), b.sourceVersionId(), b.originalText(), b.originalTextHash(),
                            b.snapshotId(), b.snapshotPayload(), context, b.language(), b.algorithmVersion());
                }
                parser.skipChildren();
            }
        }
        throw new AssertionError("Missing frozen baseline");
    }
}
