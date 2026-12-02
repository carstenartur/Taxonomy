package com.taxonomy.analysis.reformulation;

import com.taxonomy.reformulation.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Authored evidence and real admission/parser paths; never a live-model quality claim. */
class BoundedNodeCompositionTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ORIGINAL = "Keep the complete original. No automatic approval.";

    @Test void oversizedAggregateRetainsEveryCompleteGroupWithoutAnAggregateCall() throws Exception {
        // Returning the former hard failure, shortening either summary or invoking an aggregate breaks this contract.
        try (var fixture = new BoundedNodeSynthesisDriver.Fixture(16000,
                index -> "Exact group " + index + "\n" + (index == 1 ? "ä🙂" : "終").repeat(4500) + "\ncomplete tail " + index)) {
            var input = groupedInput();
            String before = JSON.writeValueAsString(input);
            var parts = new ArrayList<NodeSynthesisResult>();
            var kinds = new ArrayList<String>();
            var result = fixture.nodes.synthesize(input, recording(parts, kinds));

            assertTrue(parts.size() >= 2);
            assertEquals(Collections.nCopies(parts.size(), "NODE_GROUP"), kinds);
            assertEquals(parts.size(), fixture.prompts.size(), "Only admitted group requests may reach transport");
            assertEquals("BP", result.nodeId());
            int previous = -1;
            for (var part : parts) {
                int at = result.summary().indexOf(part.summary());
                assertTrue(at > previous, "Complete group summaries retain execution order"); previous = at;
                assertTrue(result.statementProposals().containsAll(part.statementProposals()));
                assertTrue(result.questionProposals().containsAll(part.questionProposals()));
                assertTrue(result.preservedStatementIds().containsAll(part.preservedStatementIds()));
                assertTrue(result.preservedQuestionIds().containsAll(part.preservedQuestionIds()));
            }
            assertTrue(result.statementProposals().containsAll(input.directContributions()));
            input.children().forEach(child -> {
                assertTrue(result.statementProposals().containsAll(child.statementProposals()));
                assertTrue(result.questionProposals().containsAll(child.questionProposals()));
            });
            assertTrue(result.summary().contains("Joint parent model review was not performed"));
            assertReview(result, "BOUNDED_PARENT_COMPOSITION");
            assertReview(result, "GROUPED_SYNTHESIS");
            assertEquals(before, JSON.writeValueAsString(input), "Original, anchors, answers and directed edges remain exact");
            assertNull(fixture.failure.get());
        }
    }

    @Test void oversizedUnaryParentRetainsChildAndMarksItsOwnContextUnreviewed() throws Exception {
        // Treating one child as a sibling group, losing child findings or omitting parent review must fail.
        try (var fixture = new BoundedNodeSynthesisDriver.Fixture(16000)) {
            var input = unaryInput();
            var child = input.children().getFirst();
            String before = JSON.writeValueAsString(input);
            var kinds = new ArrayList<String>();
            var result = fixture.nodes.synthesize(input, recording(new ArrayList<>(), kinds));
            assertTrue(fixture.prompts.isEmpty()); assertTrue(kinds.isEmpty());
            assertEquals(input.nodeId(), result.nodeId());
            assertTrue(result.summary().contains(child.summary()));
            assertTrue(result.summary().contains("Parent BP"));
            assertTrue(result.summary().contains("not reviewed by a model"));
            assertTrue(result.statementProposals().containsAll(child.statementProposals()));
            assertTrue(result.statementProposals().containsAll(input.directContributions()));
            assertEquals(child.questionProposals(), result.questionProposals());
            assertTrue(result.preservedStatementIds().containsAll(child.preservedStatementIds()));
            assertTrue(result.preservedQuestionIds().containsAll(child.preservedQuestionIds()));
            assertEquals(child.uncoveredSourceRefs(), result.uncoveredSourceRefs());
            assertTrue(result.conflictCandidates().containsAll(child.conflictCandidates()));
            assertReview(result, "BOUNDED_UNARY_COMPOSITION");
            assertTrue(result.conflictCandidates().stream().noneMatch(f -> f.code().equals("GROUPED_SYNTHESIS")));
            assertEquals(before, JSON.writeValueAsString(input));
        }
    }

    @Test void malformedUnsupportedAndPendingTerminalContextsCannotUseUnaryFallback() throws Exception {
        var valid = unaryInput();
        var contexts = new ArrayList<String>();
        contexts.add("Opaque parent"); contexts.add("{"); contexts.add(valid.nodeDescription() + "{}");
        contexts.add(valid.nodeDescription().replace("\"terminalContributions\":[]", "\"terminalContributions\":[{}],\"terminalContributions\":[]"));
        for (String mode : List.of("missing", "wrong-type", "pending", "wrong-node", "unknown", "unprocessed-direct", "reword")) {
            ObjectNode context = (ObjectNode) JSON.readTree(valid.nodeDescription());
            switch (mode) {
                case "missing" -> context.remove("terminalContributions");
                case "wrong-type" -> context.put("terminalContributions", "unknown");
                case "pending" -> context.putArray("terminalContributions").addObject().put("id", "unprocessed").put("description", "z".repeat(20000));
                case "wrong-node" -> ((ObjectNode) context.path("current")).put("id", "OTHER");
                case "unknown" -> context.put("unprocessedEvidence", "Do not silently ignore this");
                case "unprocessed-direct" -> ((ObjectNode) context.path("current")).putArray("directContributions").add(JSON.valueToTree(valid.directContributions().getFirst()));
                case "reword" -> { context.removeAll(); context.put("section", "BP").put("frozenDescription", "parent"); }
                default -> throw new AssertionError(mode);
            }
            contexts.add(context.toString());
        }
        try (var fixture = new BoundedNodeSynthesisDriver.Fixture(16000)) {
            for (String context : contexts) {
                var input = copy(valid, context, valid.directContributions(), valid.children(), valid.openDecisions());
                var failure = assertThrows(IllegalStateException.class, () -> fixture.nodes.synthesize(input));
                assertTrue(failure.getMessage().startsWith("INPUT_TOO_LARGE_FOR_PROVIDER"));
            }
            assertTrue(fixture.prompts.isEmpty());
        }
    }

    @Test void unaryFallbackRejectsMissingFullRecordsAndDanglingDecisionReferences() throws Exception {
        var input = unaryInput(); var child = input.children().getFirst(); var question = child.questionProposals().getFirst();
        var invalid = new ArrayList<NodeSynthesisResult>();
        invalid.add(child(child, child.statementProposals(), child.questionProposals(), List.of("missing-statement"), child.preservedQuestionIds()));
        invalid.add(child(child, child.statementProposals(), child.questionProposals(), child.preservedStatementIds(), List.of("missing-question")));
        var detail = child.statementProposals().getFirst();
        invalid.add(child(child, List.of(new Statement(detail.id(), detail.wording(), detail.sourceSpans(), detail.provenance(),
                detail.architectureLinks(), List.of("missing-question"), detail.conditionalValidity(), detail.editingOrigin(), detail.reviewState())),
                child.questionProposals(), child.preservedStatementIds(), child.preservedQuestionIds()));
        for (String missing : List.of("affected", "prerequisite", "dependent", "applicability")) {
            var schema = missing.equals("applicability") ? new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.TEXT,
                    List.of(), null, null, null, Map.of(), List.of(), List.of(new DecisionQuestion.AnswerSchema.AnswerCondition("missing-question", List.of("yes")))) : question.answerSchema();
            var broken = new DecisionQuestion(question.id(), question.key(), question.wording(), question.discoveries(),
                    missing.equals("affected") ? List.of("missing-statement") : question.affectedStatementIds(), schema,
                    missing.equals("prerequisite") ? List.of("missing-question") : question.prerequisites(),
                    missing.equals("dependent") ? List.of("missing-question") : question.dependentQuestionIds(),
                    question.consequences(), question.state(), question.aliases(), question.origins(), question.sourceResolutions());
            invalid.add(child(child, child.statementProposals(), List.of(broken), child.preservedStatementIds(), child.preservedQuestionIds()));
        }
        try (var fixture = new BoundedNodeSynthesisDriver.Fixture(16000)) {
            for (var broken : invalid) assertThrows(IllegalArgumentException.class,
                    () -> fixture.nodes.synthesize(copy(input, input.nodeDescription(), input.directContributions(), List.of(broken), List.of())));
            assertTrue(fixture.prompts.isEmpty());
        }
    }

    @Test void unaryContextMustMatchTheFrozenPlannerScoreAndDirectContributionShape() throws Exception {
        var input = unaryInput();
        try (var fixture = new BoundedNodeSynthesisDriver.Fixture(16000)) {
            var checks = new ArrayList<org.junit.jupiter.api.function.Executable>();
            for (String mode : List.of("negative-score", "excessive-score", "precision-overflow", "missing-direct", "zero-with-direct", "empty-description")) {
                ObjectNode context = (ObjectNode) JSON.readTree(input.nodeDescription());
                var current = (ObjectNode) context.path("current");
                switch (mode) {
                    case "negative-score" -> current.put("score", -1);
                    case "excessive-score" -> current.put("score", 101);
                    case "precision-overflow" -> current.put("score", new java.math.BigDecimal("100.000000000000000001"));
                    case "zero-with-direct" -> current.put("score", 0);
                    case "empty-description" -> current.put("description", "");
                    case "missing-direct" -> { }
                    default -> throw new AssertionError(mode);
                }
                var direct = context.putArray("directParentContributions");
                if (!mode.equals("missing-direct")) direct.add(current.deepCopy());
                var malformed = copy(input, context.toString(), input.directContributions(), input.children(), input.openDecisions());
                checks.add(() -> assertThrows(IllegalStateException.class, () -> fixture.nodes.synthesize(malformed), mode));
            }
            assertAll(checks); assertTrue(fixture.prompts.isEmpty());
        }
    }

    @Test void aRetainedQuestionWithoutRequiredMeaningOrStateIsIncomplete() throws Exception {
        var input = unaryInput(); var prior = input.children().getFirst(); var question = prior.questionProposals().getFirst();
        try (var fixture = new BoundedNodeSynthesisDriver.Fixture(16000)) {
            var checks = new ArrayList<org.junit.jupiter.api.function.Executable>();
            for (String mode : List.of("key", "subject", "wording", "consequences", "state")) {
                var key = mode.equals("key") ? null : mode.equals("subject") ? new DecisionQuestion.Key("", "dimension", "BP") : question.key();
                var incomplete = new DecisionQuestion(question.id(), key, mode.equals("wording") ? null : question.wording(),
                        question.discoveries(), question.affectedStatementIds(), question.answerSchema(), question.prerequisites(), question.dependentQuestionIds(),
                        mode.equals("consequences") ? null : question.consequences(), mode.equals("state") ? null : question.state(),
                        question.aliases(), question.origins(), question.sourceResolutions());
                var child = child(prior, prior.statementProposals(), List.of(incomplete), prior.preservedStatementIds(), prior.preservedQuestionIds());
                var malformed = copy(input, input.nodeDescription(), input.directContributions(), List.of(child), List.of());
                checks.add(() -> assertThrows(IllegalArgumentException.class, () -> fixture.nodes.synthesize(malformed), mode));
            }
            assertAll(checks); assertTrue(fixture.prompts.isEmpty());
        }
    }

    @Test void conflictingStatementOrQuestionIdentityCannotBeResolvedByComposition() throws Exception {
        var input = unaryInput(); var child = input.children().getFirst(); var statement = child.statementProposals().getFirst();
        var altered = new Statement(statement.id(), statement.wording() + " Different meaning.", statement.sourceSpans(), statement.provenance(),
                statement.architectureLinks(), statement.questionDependencies(), statement.conditionalValidity(), statement.editingOrigin(), statement.reviewState());
        var question = child.questionProposals().getFirst();
        var changedQuestion = new DecisionQuestion(question.id(), question.key(), question.wording(), question.discoveries(), question.affectedStatementIds(),
                new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.NUMBER, List.of(), "hours", 0.0, 24.0), question.prerequisites(),
                question.dependentQuestionIds(), question.consequences(), question.state(), question.aliases(), question.origins(), question.sourceResolutions());
        try (var fixture = new BoundedNodeSynthesisDriver.Fixture(16000)) {
            for (var broken : List.of(copy(input, input.nodeDescription(), List.of(altered), input.children(), List.of()),
                    copy(input, input.nodeDescription(), input.directContributions(), input.children(), List.of(changedQuestion)))) {
                var failure = assertThrows(IllegalArgumentException.class, () -> fixture.nodes.synthesize(broken));
                assertTrue(failure.getMessage().contains("Conflicting"));
            }
            assertTrue(fixture.prompts.isEmpty());
        }
    }

    @Test void incompleteSavedGroupCannotBecomeAComposedParent() throws Exception {
        try (var fixture = new BoundedNodeSynthesisDriver.Fixture(16000, i -> "complete summary " + i + "x".repeat(10000))) {
            var kinds = new ArrayList<String>();
            assertThrows(IllegalArgumentException.class, () -> fixture.nodes.synthesize(groupedInput(), ReformulationStepExecutor.of((kind, request, type, work) -> {
                kinds.add(kind); var part = (NodeSynthesisResult) work.get();
                return child(part, part.statementProposals(), part.questionProposals(), List.of(), part.preservedQuestionIds());
            })));
            assertFalse(kinds.contains("NODE_AGGREGATE"));
            assertEquals(kinds.size(), fixture.prompts.size());
        }
    }

    private static NodeSynthesisInput groupedInput() {
        var base = BoundedNodeSynthesisDriver.input(ORIGINAL, 6, 2500);
        return withSource(base, base.nodeDescription(), base.children());
    }
    private static NodeSynthesisInput unaryInput() {
        var base = BoundedNodeSynthesisDriver.input(ORIGINAL, 1, 20000);
        var prior = base.children().getFirst(); var span = new Statement.SourceSpan(0, ORIGINAL.length(), ORIGINAL);
        var child = new NodeSynthesisResult(prior.nodeId(), "Exact child summary\nNo automatic approval.\n末尾",
                prior.statementProposals(), List.of("detail-0"), prior.questionProposals(), List.of("existing-question"), List.of(span),
                List.of(new ValidationReport.Finding(ValidationReport.Kind.CONFLICT, "CHILD_CONFLICT", "Still unresolved", List.of("detail-0"), List.of(span))));
        var current = new WalkUpPlanner.Node("BP", List.of(), "Own parent context requires review.", 90, List.of());
        var context = new LinkedHashMap<String,Object>(); context.put("current", current); context.put("terminalContributions", List.of());
        context.put("directParentContributions", List.of(current));
        return withSource(base, JSON.writeValueAsString(context), List.of(child));
    }
    private static NodeSynthesisInput withSource(NodeSynthesisInput base, String context, List<NodeSynthesisResult> children) {
        var span = new Statement.SourceSpan(0, ORIGINAL.length(), ORIGINAL);
        var source = new Statement("source", ORIGINAL, List.of(span), Statement.Provenance.ORIGINAL, List.of(), List.of(), null,
                Statement.EditingOrigin.SOURCE, "UNREVIEWED");
        var answer = new DecisionAnswer("answer", "existing-question", "proposal", 1, List.of("Retain this exact answer"),
                DecisionQuestion.State.ANSWERED, "reviewer", Instant.parse("2026-12-02T00:00:00Z"), "Exact human rationale");
        return new NodeSynthesisInput(base.baseline(), base.nodeId(), base.parentId(), context, List.of(span), List.of(source), children,
                base.boundaryEdges(), List.of(answer), base.openDecisions(), base.preservationContract());
    }
    private static NodeSynthesisInput copy(NodeSynthesisInput input, String context, List<Statement> direct,
            List<NodeSynthesisResult> children, List<DecisionQuestion> questions) {
        return new NodeSynthesisInput(input.baseline(), input.nodeId(), input.parentId(), context, input.sourceAnchors(), direct, children,
                input.boundaryEdges(), input.answers(), questions, input.preservationContract());
    }
    private static NodeSynthesisResult child(NodeSynthesisResult prior, List<Statement> statements, List<DecisionQuestion> questions,
            List<String> preservedStatements, List<String> preservedQuestions) {
        return new NodeSynthesisResult(prior.nodeId(), prior.summary(), statements, preservedStatements, questions, preservedQuestions,
                prior.uncoveredSourceRefs(), prior.conflictCandidates());
    }
    private static ReformulationStepExecutor recording(List<NodeSynthesisResult> parts, List<String> kinds) {
        return ReformulationStepExecutor.of((kind, request, type, work) -> {
            kinds.add(kind); var result = (NodeSynthesisResult) work.get();
            if (kind.equals("NODE_GROUP")) parts.add(result);
            return result;
        });
    }
    private static void assertReview(NodeSynthesisResult result, String code) {
        assertTrue(result.conflictCandidates().stream().anyMatch(f -> f.kind() == ValidationReport.Kind.SEMANTIC_REVIEW && f.code().equals(code)), code);
    }
}
