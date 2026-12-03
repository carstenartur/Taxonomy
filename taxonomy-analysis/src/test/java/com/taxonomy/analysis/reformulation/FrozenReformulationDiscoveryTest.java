package com.taxonomy.analysis.reformulation;

import com.taxonomy.analysis.dto.AiTargetDtos.*;
import com.taxonomy.analysis.service.*;
import com.taxonomy.reformulation.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real parser, admission, bounded service and engine; transport is authored in memory, with no network. */
class FrozenReformulationDiscoveryTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ORIGINAL = "Keep the exact source. No automatic approval.";
    private static final JsonNode RAW_QUESTION = JSON.readTree("""
            {"subject":"capture","dimension":"offline","scope":"Q","wording":"Offline required?",
             "rationale":"Clarify capture availability","affectedStatementIds":[],"sourceSpans":[],
             "nodeIds":["Q"],"edgeIds":[],
             "answerSchema":{"kind":"BOOLEAN","options":[],"unit":null,"minimum":null,"maximum":null},
             "prerequisites":[],"consequences":"Changes capture scope"}
            """);

    @Test void compatibleBoundedRediscoverySurvivesParentInputAndFinalDocument() {
        var fixture = new Fixture(true);
        var prior = parsed(fixture.baseline, "Prior recorded context A");
        var inputs = new LinkedHashMap<String, NodeSynthesisInput>();
        var raw = new LinkedHashMap<String, NodeSynthesisResult>();
        var groups = new ArrayList<NodeSynthesisResult>();
        var kinds = new ArrayList<String>();
        var result = fixture.engine.synthesize(fixture.baseline, List.of(), List.of(), List.of(prior),
                ReformulationStepExecutor.of((kind, value, type, work) -> {
                    kinds.add(kind); var input = (NodeSynthesisInput) value;
                    if (kind.equals("NODE")) inputs.put(input.nodeId(), input);
                    var generated = (NodeSynthesisResult) work.get();
                    if (kind.equals("NODE")) raw.put(input.nodeId(), generated);
                    if (kind.equals("NODE_GROUP")) groups.add(generated);
                    return generated;
                }));

        assertEquals(2, groups.size(), "The fixture must reach two admitted groups and an oversized aggregate");
        assertFalse(kinds.contains("NODE_AGGREGATE"));
        assertEquals(2, fixture.requests.size(), "The unary ancestor must not add a transport request");
        var discoveries = new ArrayList<>(prior.discoveries());
        for (var group : groups) {
            var replay = group.questionProposals().getFirst();
            assertEquals(prior.id(), replay.id(), "Identical real response objects have the same stable ID");
            assertFalse(discoveries.contains(replay.discoveries().getFirst()), "Each group supplies a distinct automatic context");
            discoveries.addAll(replay.discoveries());
            assertTrue(raw.get("Q").summary().contains(group.summary()));
        }
        assertEquals(3, discoveries.size());
        var expected = discoveries(prior, discoveries);
        assertEquals(expected, question(raw.get("Q"), prior.id()), "Bounded composition already retains the complete union");
        assertTrue(raw.get("Q").conflictCandidates().stream().anyMatch(f -> f.code().equals("BOUNDED_PARENT_COMPOSITION")));
        var finalQuestion = withPriorForm(expected, prior);
        assertAll("The engine must preserve the real parser's compatible discovery union",
                () -> assertEquals(expected, question(inputs.get("P").children().getFirst(), prior.id()), "ancestor input"),
                () -> assertEquals(List.of(finalQuestion), result.questions(), "final document"),
                () -> assertEquals(finalQuestion, question(node(result, "Q"), prior.id()), "composed node"),
                () -> assertEquals(finalQuestion, question(node(result, "P"), prior.id()), "unary ancestor"),
                () -> assertTrue(result.questions().getFirst().retains(prior), "prior publication proof"));
        assertEquals(1, prior.discoveries().size(), "The prior revision remains immutable");
    }

    @Test void compatibleRealParserRediscoverySurvivesAffectedRewording() {
        var fixture = new Fixture(false);
        var before = fixture.engine.synthesize(fixture.baseline, List.of(), List.of());
        var prior = before.questions().getFirst();
        var inputs = new LinkedHashMap<String, NodeSynthesisInput>();
        var raw = new LinkedHashMap<String, NodeSynthesisResult>();
        var result = fixture.engine.synthesizeAffected(fixture.baseline, before, List.of(),
                new ReformulationImpact(List.of(), List.of("Q", "P"), List.of(), List.of(), false),
                ReformulationStepExecutor.of((kind, value, type, work) -> {
                    var input = (NodeSynthesisInput) value; inputs.put(input.nodeId(), input);
                    var generated = (NodeSynthesisResult) work.get(); raw.put(input.nodeId(), generated); return generated;
                }));
        var replay = raw.get("Q").questionProposals().getFirst();
        assertEquals(prior.id(), replay.id());
        assertNotEquals(prior.discoveries(), replay.discoveries(), "Frozen walk-up and affected-section contexts differ");
        var expected = discoveries(prior, List.of(prior.discoveries().getFirst(), replay.discoveries().getFirst()));
        var finalQuestion = withPriorForm(expected, prior);
        assertAll("Rewording must not replace a compatible new discovery with the prior record",
                () -> assertEquals(expected, question(inputs.get("P").children().getFirst(), prior.id())),
                () -> assertEquals(List.of(finalQuestion), result.questions()),
                () -> assertEquals(finalQuestion, question(node(result, "Q"), prior.id())),
                () -> assertEquals(finalQuestion, question(node(result, "P"), prior.id())),
                () -> assertTrue(result.questions().getFirst().retains(prior), "prior publication proof"));
        assertEquals(List.of(prior), before.questions());
    }

    @Test void compatibleRediscoveryKeepsThePriorFormForPublicationAfterReconciliation() {
        var fixture = new Fixture(true);
        var prior = parsed(fixture.baseline, "Prior revision context");
        var phaseA = fixture.engine.synthesize(fixture.baseline, List.of(), List.of(), List.of(prior));
        var review = new NodeReformulationService(null, null, JSON) {
            @Override public ReconciliationResult reconcile(ReconciliationInput input) {
                return new ReconciliationResult(List.of(), Map.of(), List.of());
            }
        };
        var result = new CrossTaxonomyReconciler(review, JSON).reconcile(fixture.baseline, phaseA, List.of(), List.of(prior));
        var retained = result.questions().getFirst();
        assertEquals(3, retained.discoveries().size(), "The real bounded discovery union must survive reconciliation");
        assertAll("Publication requires the exact prior form as well as its discovery evidence",
                () -> assertTrue(retained.retains(prior), "ReformulationService.hasClosedReferences uses this proof"),
                () -> assertTrue(retained.origins().contains(prior.origin()), "Record the prior form before extending its discoveries"));
        result.nodeResults().forEach(node -> node.questionProposals().forEach(q -> assertEquals(retained, q)));
    }

    @ParameterizedTest @EnumSource(DecisionQuestion.State.class)
    void compatibleCompletedRecordsAddDiscoveriesWithoutChangingCanonicalHistory(DecisionQuestion.State state) {
        var baseline = baseline(false); var first = parsed(baseline, "Original discovery context");
        var alias = new DecisionQuestion("historical-alias", first.key(), first.wording(), first.discoveries(), first.affectedStatementIds(),
                first.answerSchema(), first.prerequisites(), first.dependentQuestionIds(), first.consequences(), state);
        var source = state == DecisionQuestion.State.ANSWERED || state == DecisionQuestion.State.CONFLICT
                ? List.of(new DecisionQuestion.SourceResolution(List.of("true"), List.of(new Statement.SourceSpan(0, ORIGINAL.length(), ORIGINAL)), "Retained source rationale"))
                : List.<DecisionQuestion.SourceResolution>of();
        var canonical = new DecisionQuestion(first.id(), first.key(), first.wording(), first.discoveries(), first.affectedStatementIds(),
                first.answerSchema(), first.prerequisites(), first.dependentQuestionIds(), first.consequences(), state,
                List.of(alias.id()), List.of(alias.origin()), source);
        var additional = parsed(baseline, "Additional complete recorded context").discoveries().getFirst();
        var completed = discoveries(canonical, List.of(canonical.discoveries().getFirst(), additional));
        var result = completedEngine(completed).synthesize(baseline, List.of(), List.of(), List.of(canonical));
        var finalQuestion = withPriorForm(completed, canonical);
        assertEquals(List.of(finalQuestion), result.questions());
        assertEquals(finalQuestion, question(node(result, "Q"), canonical.id()));
        assertEquals(finalQuestion, question(node(result, "P"), canonical.id()));
        assertTrue(result.questions().getFirst().retains(canonical));
        assertEquals(state, result.questions().getFirst().state());
        assertEquals(canonical.aliases(), result.questions().getFirst().aliases());
        assertEquals(List.of(alias.origin(), canonical.origin()), result.questions().getFirst().origins());
        assertEquals(canonical.sourceResolutions(), result.questions().getFirst().sourceResolutions());
    }

    @Test void incompatibleReplayCannotAttachItsDiscoveryToTheCanonicalDecision() {
        var baseline = baseline(false); var canonical = parsed(baseline, "Retained context");
        var additional = parsed(baseline, "Unrelated replay context").discoveries();
        for (String changed : List.of("wording", "key", "schema", "state", "aliases", "origins", "resolution")) {
            var replay = new DecisionQuestion(canonical.id(), changed.equals("key") ? new DecisionQuestion.Key("other", "dimension", "Q") : canonical.key(),
                    changed.equals("wording") ? "Different question meaning?" : canonical.wording(), additional, canonical.affectedStatementIds(),
                    changed.equals("schema") ? new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.TEXT, List.of(), null, null, null) : canonical.answerSchema(),
                    canonical.prerequisites(), canonical.dependentQuestionIds(), canonical.consequences(), changed.equals("state") ? DecisionQuestion.State.ANSWERED : canonical.state(),
                    changed.equals("aliases") ? List.of("different-alias") : canonical.aliases(),
                    changed.equals("origins") ? List.of(canonical.origin()) : canonical.origins(),
                    changed.equals("resolution") ? List.of(new DecisionQuestion.SourceResolution(List.of("true"), List.of(new Statement.SourceSpan(0, ORIGINAL.length(), ORIGINAL)), "Replay claim")) : canonical.sourceResolutions());
            var result = completedEngine(replay).synthesize(baseline, List.of(), List.of(), List.of(canonical));
            assertSame(canonical, result.questions().getFirst(), changed);
            assertEquals(canonical, question(node(result, "P"), canonical.id()), changed);
        }
    }

    @ParameterizedTest @EnumSource(value = DecisionQuestion.State.class, names = {"DEFERRED", "ANSWERED"})
    void realBoundedParserReplayPreservesADecidedCanonicalQuestion(DecisionQuestion.State state) {
        assertDecidedBoundedReplay(state, false);
    }

    @ParameterizedTest @EnumSource(value = DecisionQuestion.State.class, names = {"DEFERRED", "ANSWERED"})
    void realBoundedParserAliasReplayPreservesCanonicalAuthority(DecisionQuestion.State state) {
        assertDecidedBoundedReplay(state, true);
    }

    @Test void modelReplayNormalizationCannotResolveConflictingAuthoritativeChildren() {
        var baseline = baseline(false);
        var parsed = parsed(baseline, "Complete retained child context");
        var first = new DecisionQuestion(parsed.id(), parsed.key(), parsed.wording(), parsed.discoveries(), parsed.affectedStatementIds(),
                parsed.answerSchema(), parsed.prerequisites(), parsed.dependentQuestionIds(), parsed.consequences(), DecisionQuestion.State.DEFERRED);
        var alias = new DecisionQuestion("other-child-alias", first.key(), first.wording(), first.discoveries(), first.affectedStatementIds(),
                first.answerSchema(), first.prerequisites(), first.dependentQuestionIds(), first.consequences(), first.state());
        for (String changed : List.of("state", "schema", "aliases", "origins", "source-resolution")) {
            var second = new DecisionQuestion(first.id(), first.key(), first.wording(), first.discoveries(), first.affectedStatementIds(),
                    changed.equals("schema") ? new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.TEXT, List.of(), null, null, null) : first.answerSchema(),
                    first.prerequisites(), first.dependentQuestionIds(), first.consequences(), changed.equals("state") ? DecisionQuestion.State.ANSWERED : first.state(),
                    changed.equals("aliases") ? List.of(alias.id()) : first.aliases(),
                    changed.equals("aliases") ? List.of(alias.origin()) : changed.equals("origins") ? List.of(first.origin()) : first.origins(),
                    changed.equals("source-resolution") ? List.of(new DecisionQuestion.SourceResolution(List.of("true"),
                            List.of(new Statement.SourceSpan(0, ORIGINAL.length(), ORIGINAL)), "Distinct retained source evidence")) : first.sourceResolutions());
            var children = List.of(retainedChild("T0", first), retainedChild("T1", second));
            var input = new NodeSynthesisInput(baseline, "Q", "P", "Authoritative parent context", List.of(), List.of(), children,
                    Map.of(), List.of(), List.of(), "Preserve complete records");
            var grouping = new BoundedNodeSynthesis(JSON);
            var groups = grouping.partition(input, group -> group.children().size() <= 1);
            var parts = groups.stream().map(group -> new ReformulationResponseParser(JSON)
                    .parse(response(JSON.valueToTree(group), "Complete child summary", false), group)).toList();
            assertEquals(2, parts.size(), "Both group responses must pass the real parser");
            var failure = assertThrows(IllegalArgumentException.class, () -> grouping.composeGroups(input, groups, parts), changed);
            assertTrue(failure.getMessage().contains("Conflicting grouped question identity"), changed);
        }
    }

    private static void assertDecidedBoundedReplay(DecisionQuestion.State state, boolean replayAlias) {
        var fixture = new Fixture(true);
        var first = parsed(fixture.baseline, "Prior decided discovery context");
        var alias = new DecisionQuestion(replayAlias ? first.id() : "historical-other-alias", first.key(), first.wording(), first.discoveries(),
                first.affectedStatementIds(), first.answerSchema(), first.prerequisites(), first.dependentQuestionIds(), first.consequences(), state);
        var source = state == DecisionQuestion.State.ANSWERED
                ? List.of(new DecisionQuestion.SourceResolution(List.of("true"), List.of(new Statement.SourceSpan(0, ORIGINAL.length(), ORIGINAL)), "Retained source rationale"))
                : List.<DecisionQuestion.SourceResolution>of();
        var canonical = new DecisionQuestion(replayAlias ? "canonical-retained-question" : first.id(), first.key(), first.wording(), first.discoveries(),
                first.affectedStatementIds(), first.answerSchema(), first.prerequisites(), first.dependentQuestionIds(), first.consequences(), state,
                List.of(alias.id()), List.of(alias.origin()), source);
        var answer = new DecisionAnswer("human-answer", replayAlias ? alias.id() : canonical.id(), "proposal", 1,
                state == DecisionQuestion.State.ANSWERED ? List.of("true") : List.of(), state, "reviewer",
                Instant.parse("2026-12-02T00:00:00Z"), "Exact retained human rationale");
        String before = JSON.writeValueAsString(List.of(canonical, answer, fixture.baseline));
        var groups = new ArrayList<NodeSynthesisResult>();
        var inputs = new ArrayList<NodeSynthesisInput>();
        var kinds = new ArrayList<String>();
        ReformulationDocument result = null;
        RuntimeException failure = null;
        try {
            result = fixture.engine.synthesize(fixture.baseline, List.of(), List.of(answer), List.of(canonical),
                    ReformulationStepExecutor.of((kind, value, type, work) -> {
                        kinds.add(kind); inputs.add((NodeSynthesisInput) value);
                        var generated = (NodeSynthesisResult) work.get();
                        if (kind.equals("NODE_GROUP")) groups.add(generated);
                        return generated;
                    }));
        } catch (RuntimeException rejected) { failure = rejected; }

        assertTrue(groups.size() >= 2, "The actual budget must admit multiple complete groups");
        assertEquals(groups.size(), fixture.requests.size(), "There must be no repair or parent model call");
        assertFalse(kinds.contains("NODE_AGGREGATE"), "The complete aggregate must exceed its actual budget");
        for (var group : groups) {
            var replay = group.questionProposals().getFirst();
            assertEquals(first.id(), replay.id(), "The real parser reproduces the retained ID or historical alias");
            assertEquals(DecisionQuestion.State.OPEN, replay.state(), "Parser output is an untrusted new proposal");
            assertTrue(replay.aliases().isEmpty()); assertTrue(replay.origins().isEmpty());
            assertNotEquals(canonical.discoveries(), replay.discoveries());
        }
        inputs.forEach(input -> assertEquals(List.of(answer), input.answers(), "Human answer evidence stays exact"));
        assertEquals(before, JSON.writeValueAsString(List.of(canonical, answer, fixture.baseline)));
        if (failure != null) fail("Complete parsed groups must preserve retained authority before engine normalization", failure);
        assertNotNull(result);
        assertEquals(List.of(canonical), result.questions(), "A model replay cannot replace canonical state, history or contract");
        assertTrue(result.questions().getFirst().retains(canonical));
        assertEquals(List.of(canonical), node(result, "Q").questionProposals());
        assertEquals(List.of(canonical), node(result, "P").questionProposals());
        for (var group : groups) assertTrue(node(result, "Q").summary().contains(group.summary()));
        assertTrue(node(result, "Q").conflictCandidates().stream().anyMatch(f -> f.code().equals("BOUNDED_PARENT_COMPOSITION")));
    }

    private static NodeSynthesisResult retainedChild(String nodeId, DecisionQuestion question) {
        return new NodeSynthesisResult(nodeId, "Retained child " + nodeId, List.of(), List.of(), List.of(question),
                List.of(question.id()), List.of(), List.of());
    }

    private static DecisionQuestion parsed(ReformulationBaseline baseline, String context) {
        var input = new NodeSynthesisInput(baseline, "Q", "P", context, List.of(), List.of(), List.of(), Map.of(), List.of(), List.of(), "Preserve complete records");
        return new ReformulationResponseParser(JSON).parse(response(JSON.valueToTree(input), "Prior summary", true), input).questionProposals().getFirst();
    }

    private static FrozenReformulationEngine completedEngine(DecisionQuestion completed) {
        // Represents an already completed, typed checkpoint. Canonical state/history are application evidence, not a model answer.
        return new FrozenReformulationEngine(new NodeReformulationService(null, null, JSON) {
            @Override public NodeSynthesisResult synthesize(NodeSynthesisInput input, ReformulationStepExecutor steps) {
                return new NodeSynthesisResult(input.nodeId(), "Recorded summary", List.of(), input.directContributions().stream().map(Statement::id).toList(),
                        input.nodeId().equals("Q") ? List.of(completed) : List.of(), input.openDecisions().stream().map(DecisionQuestion::id).toList(), List.of(), List.of());
            }
        }, JSON);
    }

    private static DecisionQuestion discoveries(DecisionQuestion q, List<DecisionQuestion.Discovery> discoveries) {
        return new DecisionQuestion(q.id(), q.key(), q.wording(), discoveries, q.affectedStatementIds(), q.answerSchema(), q.prerequisites(),
                q.dependentQuestionIds(), q.consequences(), q.state(), q.aliases(), q.origins(), q.sourceResolutions());
    }
    private static DecisionQuestion withPriorForm(DecisionQuestion q, DecisionQuestion prior) {
        var origins = new ArrayList<>(q.origins()); origins.add(prior.origin());
        return new DecisionQuestion(q.id(), q.key(), q.wording(), q.discoveries(), q.affectedStatementIds(), q.answerSchema(), q.prerequisites(),
                q.dependentQuestionIds(), q.consequences(), q.state(), q.aliases(), origins, q.sourceResolutions());
    }
    private static DecisionQuestion question(NodeSynthesisResult result, String id) {
        return result.questionProposals().stream().filter(q -> q.id().equals(id)).findFirst().orElseThrow();
    }
    private static NodeSynthesisResult node(ReformulationDocument result, String id) {
        return result.nodeResults().stream().filter(node -> node.nodeId().equals(id)).findFirst().orElseThrow();
    }

    private static ReformulationBaseline baseline(boolean large) {
        var root = JSON.createObjectNode().put("code", "P").put("description", "Parent context");
        var branch = root.putArray("children").addObject().put("code", "Q").put("description", "Question parent context");
        var terminals = branch.putArray("children");
        var scores = new LinkedHashMap<String, Integer>(); scores.put("P", 10); scores.put("Q", 30);
        for (int i = 0; i < 6; i++) {
            terminals.addObject().put("code", "T" + i).put("description", "Unique terminal " + i + ": " + "z".repeat(large ? 2800 : 15)); scores.put("T" + i, 10);
        }
        var scope = new ReformulationBaseline.Scope("repo", "workspace", "draft", 1, 1);
        return ReformulationBaseline.freeze(new ReformulationBaseline.Source(scope, 1, ORIGINAL),
                new ReformulationBaseline.Snapshot(scope, "snapshot", 1, JSON.writeValueAsString(Map.of("scores", scores))),
                Map.of("catalogue", JSON.writeValueAsString(List.of(root)), "relationMappings", "[]", "elementMappings", "[]"), "en", "reformulation-v1");
    }

    private static String response(JsonNode input, String summary, boolean question) {
        var statements = new LinkedHashSet<String>(); var questions = new LinkedHashSet<String>();
        input.path("directContributions").forEach(s -> statements.add(s.path("id").asText()));
        input.path("openDecisions").forEach(q -> questions.add(q.path("id").asText()));
        input.path("children").forEach(child -> {
            child.path("statementProposals").forEach(s -> statements.add(s.path("id").asText()));
            child.path("preservedStatementIds").forEach(s -> statements.add(s.asText()));
            child.path("questionProposals").forEach(q -> questions.add(q.path("id").asText()));
            child.path("preservedQuestionIds").forEach(q -> questions.add(q.asText()));
        });
        return JSON.writeValueAsString(Map.of("summary", summary, "statementProposals", List.of(), "preservedStatementIds", statements,
                "questionProposals", question ? List.of(RAW_QUESTION) : List.of(), "preservedQuestionIds", questions,
                "uncoveredSourceRefs", List.of(), "conflictCandidates", List.of()));
    }

    private static final class Fixture {
        final ReformulationBaseline baseline;
        final List<String> requests = new ArrayList<>();
        final FrozenReformulationEngine engine;
        Fixture(boolean large) {
            baseline = baseline(large);
            var config = mock(LlmProviderConfig.class); var registry = mock(LlmGatewayRegistry.class);
            when(config.getActiveProviderId()).thenReturn(LlmProvider.OPENAI.id());
            when(config.isProviderConfigured(LlmProvider.OPENAI.id())).thenReturn(true);
            var target = new AiTargetDescriptor("test", "Test", "OPENAI", "in-memory", AiTargetMode.REMOTE, AiTargetHealth.READY,
                    true, false, false, new PromptBudget(16000, 64000, 4000), "test", null);
            var policy = new AiPromptBudgetPolicy(null);
            var gateway = new LlmGateway() {
                public String providerName() { return "in-memory-authored-response"; }
                public String extractResponseText(String response) { return response; }
                public void validatePromptBudget(String prompt) { policy.requireWithinBudget(prompt, target); }
                public String sendHttpRequest(String prompt, String key) {
                    validatePromptBudget(prompt); requests.add(prompt);
                    var input = BoundedNodeSynthesisDriver.data(prompt); boolean question = input.path("nodeId").asText().equals("Q");
                    String summary = "Recorded summary " + requests.size() + (large && question ? " " + "s".repeat(9000) + " complete tail" : "");
                    return response(input, summary, question);
                }
            };
            when(registry.getGatewayById(LlmProvider.OPENAI.id())).thenReturn(gateway);
            engine = new FrozenReformulationEngine(new NodeReformulationService(registry, config, JSON), JSON);
        }
    }
}
