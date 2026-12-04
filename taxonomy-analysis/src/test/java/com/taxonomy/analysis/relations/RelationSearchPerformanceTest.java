package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.service.*;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import com.taxonomy.dsl.model.CatalogueDefinition;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static com.taxonomy.dto.RelationSearchModel.*;
import static com.taxonomy.dto.RelationSearchProgress.*;
import static org.junit.jupiter.api.Assertions.*;

class RelationSearchPerformanceTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ORIGINAL = RequirementRelationSearchContract.READ;
    private static final Node SOURCE = RequirementRelationSearchContract.SOURCE;
    private static final Node ROOT = RequirementRelationSearchContract.ROOT;
    private static final Node TARGET = RequirementRelationSearchContract.TARGET;

    @Test void progressMarksOnlyTheSingleProposedHandoffWithoutDisclosingSourceText() {
        var plan = new RelationWorkPlan(List.of(SOURCE), List.of(ROOT), CatalogueDefinition.standard(), 12, false);
        var h = new Handoff("private goal", "private actor", "private object", "unopened", "opened",
                TARGET.id(), "CONSUMES", Direction.OUTGOING, Direction.OUTGOING, Handoff.Position.START);
        var source = new Contribution(SOURCE, "private contribution", "private quote", "", h);
        var proposal = new Decision(TARGET.id(), Outcome.MATCH, "private proposal", "", Necessity.REQUIRED, "", "", "", "");
        for (Phase phase : List.of(Phase.NAVIGATE, Phase.VERIFY)) {
            plan.started(new Query("private original", source, "CONSUMES", Direction.OUTGOING, phase,
                    List.of(TARGET), phase == Phase.VERIFY ? proposal : null), 0);
            var current = plan.snapshot().current();
            assertEquals(Boolean.TRUE, current.functionalHandoff());
            assertFalse(JSON.writeValueAsString(current).contains("private"));
        }
        for (var query : List.of(
                new Query("private original", source, "CONSUMES", Direction.INCOMING, Phase.NAVIGATE, List.of(TARGET), null),
                new Query("private original", source, "CONSUMES", Direction.OUTGOING, Phase.NAVIGATE, List.of(ROOT), null),
                new Query("private original", source, "CONSUMES", Direction.OUTGOING, Phase.NAVIGATE, List.of(TARGET, ROOT), null))) {
            plan.started(query, 0);
            assertNull(plan.snapshot().current().functionalHandoff());
            assertFalse(JSON.writeValueAsString(plan.snapshot().current()).contains("functionalHandoff"));
        }
        var legacy = new Current(SOURCE.id(), ROOT.root(), "CONSUMES", Direction.OUTGOING, 0, List.of(TARGET.id()));
        assertEquals(legacy, JSON.readValue(JSON.writeValueAsBytes(legacy), Current.class));
    }

    @Test void sourceProgressCompletesANodeOnlyAfterEveryTargetAndTypeAndKeepsUnknownSourcesOpen() {
        var a = new Node("BP-a", "BP", "A", "", false);
        var b = new Node("BP-b", "BP", "B", "", false);
        var c = new Node("CP-c", "CP", "C", "", false);
        var otherRoot = new Node("CR", "CR", "Services", "", true);
        var plan = new RelationWorkPlan(List.of(a, b, c), List.of(ROOT, otherRoot), CatalogueDefinition.standard(), 24);
        plan.assessed(new SourceAssessment(a, List.of(contribution(a)), "Required", ""));
        plan.assessed(new SourceAssessment(b, List.of(), "Uncertain", "Which function?"));
        plan.assessed(new SourceAssessment(c, List.of(), "Not requested", ""));
        var first = new Intent(contribution(a), "CONSUMES", Direction.OUTGOING, List.of(ROOT));
        var second = new Intent(contribution(a), "PRODUCES", Direction.OUTGOING, List.of(ROOT));
        var last = new Intent(contribution(a), "USES", Direction.OUTGOING, List.of(otherRoot));
        plan.expect(List.of(first, second, last)); plan.finished(first, true); plan.finished(second, true);
        var parts = JSON.valueToTree(plan.snapshot()).path("sourceTaxonomies");
        assertEquals(2, parts.size());
        assertEquals("BP", parts.get(0).path("root").asText());
        assertEquals(2, parts.get(0).path("total").asInt());
        assertEquals(0, parts.get(0).path("completed").asInt());
        assertEquals(1, parts.get(0).path("unresolved").asInt());
        assertEquals(1, parts.get(1).path("completed").asInt(), "A rejected contribution is assessed, not a found relation");
        plan.finished(last, true); plan.finished(last, true);
        parts = JSON.valueToTree(plan.snapshot()).path("sourceTaxonomies");
        assertEquals(1, parts.get(0).path("completed").asInt(), "Repeating a completed query cannot complete a second source");
        assertEquals(0, plan.snapshot().verifiedRelations());
        plan.assessed(new SourceAssessment(b, List.of(), "Not requested", ""));
        assertEquals(2, JSON.valueToTree(plan.snapshot()).path("sourceTaxonomies").get(0).path("completed").asInt());
    }

    @Test void repeatedDescentsLoadScalarsOnceAndPreserveEveryAssessment() {
        assertCatalogueWork(true, 13);
    }

    @Test void emptyChildListsAreCachedOnlyWithinTheirSearch() {
        assertCatalogueWork(false, 7);
    }

    private static void assertCatalogueWork(boolean populated, int expectedCalls) {
        var prompts = new ArrayList<String>();
        var childLoads = new AtomicInteger();
        var descriptions = new AtomicInteger();
        var catalogue = new TaxonomyService(null, null, null) {
            @Override public TaxonomyNode getNodeByCode(String id) { return entity(SOURCE); }
            @Override public List<TaxonomyNode> getRootNodes() { return List.of(entity(ROOT)); }
            @Override public List<TaxonomyNode> getChildrenOf(String id) {
                childLoads.incrementAndGet();
                return populated ? List.of(entity(TARGET)) : List.of();
            }
            @Override public Map<String, RelationAssessmentDescriptions> getRelationAssessmentDescriptions(List<TaxonomyNode> nodes) {
                descriptions.incrementAndGet();
                var result = new LinkedHashMap<String, RelationAssessmentDescriptions>();
                nodes.forEach(node -> result.put(node.getCode(), new RelationAssessmentDescriptions(
                        node.getDescriptionEn(), null)));
                return result;
            }
        };
        var llm = new LlmService(null, null, JSON, null, null, null, null) {
            @Override public com.taxonomy.extension.api.llm.ProviderId getActiveProviderId() { return LlmProvider.CUSTOM_OPENAI.id(); }
            @Override public String getActiveProviderName() { return "TEST"; }
            @Override public String callLlmRaw(String prompt) { prompts.add(prompt); return answer(prompt); }
            @Override public String callLlmRaw(String prompt, com.taxonomy.analysis.service.LlmCompletionOptions options) { return callLlmRaw(prompt); }
        };
        var budget = new AiPromptBudgetPolicy(null) {
            @Override public com.taxonomy.analysis.dto.AiTargetDtos.AiTargetDescriptor requireWithinBudget(String text, String provider) { return null; }
        };
        var service = new RequirementRelationSearchService(catalogue, new RelationCompatibilityMatrix(), llm, budget);
        for (int run = 1; run <= 2; run++) {
            prompts.clear();
            var actual = service.search(ORIGINAL, Map.of(SOURCE.id(), 1d));
            var referencePrompts = new ArrayList<String>();
            var referenceLoads = new AtomicInteger();
            var reference = new RequirementRelationSearch(new RequirementRelationSearch.InputCatalogue() {
                public Node find(String id) { return SOURCE; }
                public List<Node> roots() { return List.of(ROOT); }
                public List<Node> children(Node node) {
                    referenceLoads.incrementAndGet();
                    return populated ? List.of(TARGET) : List.of();
                }
            }, new RelationCompatibilityMatrix(), prompt -> {
                referencePrompts.add(prompt); return answer(prompt);
            }, () -> {}, "TEST").searchWithSourceContinuation(ORIGINAL, Map.of(SOURCE.id(), 1d),
                    new RequirementRelationSearch.Options(new Limits(4096, 8, 3, 4096), 128, 16_000,
                            new RequirementRelationSearch.BudgetPolicy(256, 4096, 0, true, 128, 4096, 128,
                                    RequirementRelationSearch.BatchSchedule.FAIR_INTENTS_ORDERED_DESCENT_V1)));
            assertEquals(referencePrompts, prompts, "prompts and evaluation order");
            assertEquals(normalize(reference), normalize(actual), "all evidence except elapsed time");
            assertEquals(expectedCalls, actual.totalCalls());
            assertEquals(3, referenceLoads.get(), "uncached fixture operation count");
            assertEquals(run, childLoads.get(), "one child read per run, including empty lists");
            assertEquals(3 * run, descriptions.get(), "root, source and one child conversion per run");
        }
    }

    private static TaxonomyNode entity(Node node) {
        var result = new TaxonomyNode();
        result.setCode(node.id()); result.setTaxonomyRoot(node.root());
        result.setNameEn(node.name()); result.setDescriptionEn(node.description());
        result.setParentCode(node.container() ? null : node.root());
        return result;
    }

    private static String answer(String prompt) {
        var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
        if (!input.has("nodes")) return RequirementRelationSearchContract.answer(prompt);
        var parts = new ArrayList<Map<String, String>>();
        for (int i = 0; i < 3; i++) parts.add(Map.of("text", "requested evidence access " + i,
                "quote", ORIGINAL, "condition", ""));
        return JSON.writeValueAsString(Map.of("selections", List.of(Map.of("nodeId", SOURCE.id(),
                "outcome", "EXPLICIT", "contributions", parts, "rationale", "Exact access scope", "question", ""))));
    }

    private static Object normalize(RelationSearchReport report) {
        var normalized = JSON.valueToTree(report);
        ((tools.jackson.databind.node.ObjectNode) normalized).remove("durationMillis");
        ((tools.jackson.databind.node.ObjectNode) normalized.get("result")).remove("durationMillis");
        return normalized;
    }

    @Test void freshAnswerIsDecodedOnceBeforeDurableSuccessAndReplayIsDecodedOnce() throws Exception {
        var journal = new Journal();
        var completions = new AtomicInteger();
        var decodes = new AtomicInteger();
        var protocol = new RelationSearchProtocol((step, nodes, prompt) -> {
            completions.incrementAndGet(); return "retained raw";
        }, "TEST");
        Function<String, String> decoder = raw -> { decodes.incrementAndGet(); return "decoded:" + raw; };
        journal.beforeSuccess = () -> assertEquals(1, decodes.get(), "validated before durable success");
        try (var ignored = new AnalysisCheckpointSession(journal)) {
            assertEquals("decoded:retained raw", exchange(protocol, decoder));
            assertEquals(1, decodes.get(), "fresh response parsed once");
            journal.beforeSuccess = () -> fail("replay cannot commit another provider answer");
            decodes.set(0);
            assertEquals("decoded:retained raw", exchange(protocol, decoder));
            assertEquals(1, decodes.get(), "replay still decoded and validated");
            assertEquals(1, completions.get());
        }
    }

    private static Object exchange(RelationSearchProtocol protocol, Function<String, String> decoder) throws Exception {
        var method = RelationSearchProtocol.class.getDeclaredMethod("exchange", Step.class, List.class,
                String.class, Function.class, Function.class);
        method.setAccessible(true);
        try { return method.invoke(protocol, Step.NAVIGATE, List.of(ROOT.id()), "identical prompt", decoder, (Function<String, String>) value -> ""); }
        catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failure.getCause() instanceof Error error) throw error;
            throw failure;
        }
    }

    @Test void freshInvalidAnswerIsDecodedOnceWithoutCheckpoint() throws Exception {
        var decodes = new AtomicInteger();
        var protocol = new RelationSearchProtocol((step, nodes, prompt) -> "malformed", "TEST");
        var invalid = new RelationSearchEngine.InvalidResponseException("invalid fixture response");
        var failure = assertThrows(RelationSearchEngine.InvalidResponseException.class, () -> exchange(protocol, raw -> {
            decodes.incrementAndGet(); throw invalid;
        }));
        assertSame(invalid, failure);
        assertEquals(1, decodes.get(), "invalid fresh response is not parsed again");
    }

    @Test void invalidAndUnresolvedProviderAnswersNeverBecomeDurableSuccess() {
        var query = query(SOURCE, ROOT, "CONSUMES");
        // Settled invalid answers stay inspectable without pausing independent relation work.
        for (String response : List.of("{", "{\"decisions\":[]}")) {
            var journal = new Journal();
            var protocol = new RelationSearchProtocol((step, nodes, prompt) -> response, "TEST");
            try (var ignored = new AnalysisCheckpointSession(journal)) {
                assertThrows(RelationSearchEngine.InvalidResponseException.class, () -> protocol.evaluate(query));
                assertEquals("UNASSESSED", journal.saved.state());
                assertEquals(response, journal.saved.detail().getRawResponse());
            }
        }
        // A valid clarification retains its validated decisions for replay, but is not a success.
        String unresolved = JSON.writeValueAsString(Map.of("decisions",
                List.of(new Decision(ROOT.id(), Outcome.UNRESOLVED, "", "", null, "", "", "Uncertain", "Which record?"))));
        var journal = new Journal();
        var protocol = new RelationSearchProtocol((step, nodes, prompt) -> unresolved, "TEST");
        try (var ignored = new AnalysisCheckpointSession(journal)) {
            var decisions = protocol.evaluate(query);
            assertEquals(List.of(Outcome.UNRESOLVED), decisions.stream().map(Decision::outcome).toList());
            assertEquals("CLARIFICATION", journal.saved.state());
            assertTrue(journal.saved.detail().getError().contains("Which record?"));
            assertEquals(unresolved, journal.saved.detail().getRawResponse());
        }
    }

    @Test void durableReplayIsStillValidatedAgainstTheOfferedCandidates() {
        var journal = new Journal();
        var detail = new LlmCallDetail(); detail.setRawResponse("{\"decisions\":[]}");
        journal.saved = new AnalysisCheckpointSession.Checkpoint(null, "SUCCESS", detail);
        var protocol = new RelationSearchProtocol((step, nodes, prompt) -> { throw new AssertionError("replay called provider"); }, "TEST");
        try (var ignored = new AnalysisCheckpointSession(journal)) {
            assertThrows(RelationSearchEngine.InvalidResponseException.class, () -> protocol.evaluate(query(SOURCE, ROOT, "CONSUMES")));
        }
    }

    private static final class Journal implements AnalysisCheckpointSession.Store {
        AnalysisCheckpointSession.Checkpoint saved;
        Runnable beforeSuccess = () -> {};
        public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question question) {
            return saved == null ? new AnalysisCheckpointSession.Checkpoint(question, "ATTEMPT", null) : saved;
        }
        public void finish(AnalysisCheckpointSession.Question question, String state, LlmCallDetail detail) {
            if (state.equals("SUCCESS")) beforeSuccess.run();
            saved = new AnalysisCheckpointSession.Checkpoint(question, state, detail);
        }
        public void checkActive() {}
    }

    @Test void progressAggregatesMatchTaskStatesThroughoutRestoreAndTransitions() {
        Node otherRoot = new Node("CR", "CR", "Services", "", true);
        var rejected = new Node("rejected", "BP", "Rejected", "", false);
        var unknown = new Node("unknown", "BP", "Unknown", "", false);
        var later = new Node("later", "BP", "Later", "", false);
        var pending = new Node("pending", "BP", "Pending", "", false);
        var plan = new RelationWorkPlan(List.of(SOURCE, rejected, unknown, later, pending), List.of(ROOT, otherRoot),
                CatalogueDefinition.standard(), 24);
        var restoredTasks = plan.tasks().stream().map(task -> new Task(task.sourceId(), task.targetRoot(),
                task.sourceId().equals(later.id()) ? State.COMPLETED : task.state())).toList();
        var previous = new RelationSearchReport(2, "hash", "policy", List.of(), new Result(List.of(), List.of(), List.of(), 0, 0, 0),
                0, 24, 0, List.of(), "", null, restoredTasks);
        plan.restore(previous); assertAggregates(plan);
        assertEquals(2, plan.snapshot().completedSearches(), "restored completed tasks");
        plan.assessed(new SourceAssessment(rejected, List.of(), "Rejected", "")); assertAggregates(plan);
        assertEquals(4, plan.snapshot().completedSearches());
        plan.assessed(new SourceAssessment(rejected, List.of(), "Uncertain on reassessment", "Which?")); assertAggregates(plan);
        assertEquals(2, plan.snapshot().completedSearches());
        assertEquals(2, plan.snapshot().unresolvedSearches());
        plan.assessed(new SourceAssessment(rejected, List.of(), "Rejected", "")); assertAggregates(plan);
        plan.assessed(new SourceAssessment(unknown, List.of(), "Unknown", "Which?")); assertAggregates(plan);
        var first = new Intent(contribution(SOURCE), "CONSUMES", Direction.OUTGOING, List.of(ROOT));
        var second = new Intent(contribution(SOURCE), "PRODUCES", Direction.OUTGOING, List.of(ROOT));
        var other = new Intent(contribution(SOURCE), "USES", Direction.OUTGOING, List.of(otherRoot));
        plan.expect(List.of(first, second, other));
        plan.started(query(SOURCE, ROOT, first.type()), 1); assertAggregates(plan);
        plan.calls(3); assertAggregates(plan);
        plan.finished(first, true); assertAggregates(plan);
        plan.finished(first, true); assertAggregates(plan);
        assertEquals(State.RUNNING, plan.tasks().getFirst().state(), "duplicate finish cannot complete all types");
        plan.finished(second, true); assertAggregates(plan);
        plan.started(query(SOURCE, otherRoot, other.type()), 0);
        plan.finished(other, false); assertAggregates(plan);
        var edge = new Edge(contribution(SOURCE), TARGET, "CONSUMES", Direction.OUTGOING,
                new Decision(TARGET.id(), Outcome.VERIFIED, "access", ORIGINAL, Necessity.REQUIRED, "", "", "Verified", ""));
        plan.verified(edge); plan.verified(edge); assertEquals(1, plan.snapshot().verifiedRelations());
        plan.started(query(pending, otherRoot, "USES"), 0); assertAggregates(plan);
        plan.finish(false); assertAggregates(plan); assertEquals(Step.PAUSED, plan.snapshot().step());
        assertTrue(plan.tasks().stream().filter(task -> task.sourceId().equals(pending.id()))
                .allMatch(task -> task.state() == State.PENDING), "unfinished running work becomes pending");
        plan.finish(true); assertAggregates(plan); assertEquals(Step.FINISHED, plan.snapshot().step());
        assertEquals(5, plan.snapshot().completedSearches());
        assertEquals(3, plan.snapshot().unresolvedSearches());
        assertEquals(2, plan.snapshot().pendingSearches());
    }

    @Test void progressSnapshotsDoNotVisitTheCompleteTaskMap() throws Exception {
        var plan = new RelationWorkPlan(List.of(SOURCE), List.of(ROOT), CatalogueDefinition.standard(), 24);
        var field = RelationWorkPlan.class.getDeclaredField("work"); field.setAccessible(true);
        @SuppressWarnings("unchecked") var original = (Map<Object, Object>) field.get(plan);
        var measured = new CountingMap(original); field.set(plan, measured);
        for (int i = 0; i < 20; i++) plan.snapshot();
        assertEquals(0, measured.visited, "snapshots use maintained aggregates, not full task scans");
    }

    private static final class CountingMap extends LinkedHashMap<Object, Object> {
        int visited;
        CountingMap(Map<Object, Object> source) { super(source); }
        @Override public Set<Map.Entry<Object, Object>> entrySet() {
            var entries = super.entrySet();
            return new AbstractSet<>() {
                public int size() { return entries.size(); }
                public Iterator<Map.Entry<Object, Object>> iterator() {
                    var iterator = entries.iterator();
                    return new Iterator<>() {
                        public boolean hasNext() { return iterator.hasNext(); }
                        public Map.Entry<Object, Object> next() { visited++; return iterator.next(); }
                    };
                }
            };
        }
    }

    private static Contribution contribution(Node source) { return new Contribution(source, "access", ORIGINAL, ""); }
    private static Query query(Node source, Node root, String type) {
        return new Query(ORIGINAL, contribution(source), type, Direction.OUTGOING, Phase.NAVIGATE, List.of(root), null);
    }
    private static void assertAggregates(RelationWorkPlan plan) {
        var tasks = plan.tasks(); var snapshot = plan.snapshot();
        assertEquals(tasks.size(), snapshot.totalSearches());
        assertEquals(tasks.stream().filter(task -> task.state() == State.COMPLETED).count(), snapshot.completedSearches());
        assertEquals(tasks.stream().filter(task -> task.state() == State.UNRESOLVED).count(), snapshot.unresolvedSearches());
        assertEquals(tasks.size() - snapshot.completedSearches() - snapshot.unresolvedSearches(), snapshot.pendingSearches());
        for (var taxonomy : snapshot.taxonomies()) {
            var scoped = tasks.stream().filter(task -> task.targetRoot().equals(taxonomy.root())).toList();
            assertEquals(scoped.size(), taxonomy.total());
            assertEquals(scoped.stream().filter(task -> task.state() == State.COMPLETED).count(), taxonomy.completed());
            assertEquals(scoped.stream().filter(task -> task.state() == State.UNRESOLVED).count(), taxonomy.unresolved());
            assertEquals(scoped.size() - taxonomy.completed() - taxonomy.unresolved(), taxonomy.pending());
        }
    }
}
