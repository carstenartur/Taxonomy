package com.taxonomy.analysis.reformulation;

import com.taxonomy.reformulation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.*;
import java.util.function.Predicate;

/** Bounded sibling grouping. Stored details are never replaced by an aggregate summary. */
final class BoundedNodeSynthesis {
    static final int MAX_GROUPS = 16;
    private static final String GROUP_CONTRACT = "\nBOUNDED_GROUP_V1: Formulate only the supplied sibling group. Other siblings still exist. "
            + "Keep the complete original, restrictions, decisions and directed boundary relations. Do not invent a taxonomy node for the group.";
    private static final String AGGREGATE_CONTRACT = "\nBOUNDED_AGGREGATE_V2: Combine the group summaries into this parent's short formulation. "
            + "Full group formulations, conditions and provenance are supplied in statementProposals. Deeper preserved references remain stored separately; do not claim to have rechecked unsupplied text. "
            + "All questions and details must survive. Find cross-group decisions without deciding them. Do not infer absent features are excluded.";
    private final ObjectMapper json;

    BoundedNodeSynthesis(ObjectMapper json) { this.json = json; }

    /** Only the frozen walk-up shape proves that no terminal work remains. Reword and
     * unknown contexts cannot use this shortcut, even if they happen to have one child. */
    boolean supportsUnaryComposition(NodeSynthesisInput input) {
        if (input.children().size() != 1) return false;
        try {
            var context = json.reader().with(tools.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .with(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(input.nodeDescription());
            if (!fields(context, Set.of("current", "terminalContributions", "directParentContributions"))) return false;
            var terminals = context.path("terminalContributions");
            var current = context.path("current");
            var direct = context.path("directParentContributions");
            if (!terminals.isArray() || !terminals.isEmpty() || !direct.isArray() || direct.size() > 1
                    || !fields(current, Set.of("id", "parentIds", "description", "score", "directContributions"))
                    || !current.path("id").isString() || !input.nodeId().equals(current.path("id").asText())
                    || !current.path("description").isString() || current.path("description").asText().isBlank() || !current.path("score").isNumber()
                    || !current.path("directContributions").isArray() || !current.path("directContributions").isEmpty()) return false;
            var parents = current.path("parentIds");
            if (!parents.isArray()) return false;
            var ids = new HashSet<String>();
            for (var parent : parents) if (!parent.isString() || parent.asText().isBlank() || !ids.add(parent.asText())) return false;
            if (input.parentId() == null ? !parents.isEmpty() : parents.isEmpty() || !input.parentId().equals(parents.get(0).asText())) return false;
            var score = FrozenReformulationScores.canonical(current.path("score").decimalValue());
            if (direct.isEmpty() != (score.signum() == 0)) return false;
            return direct.isEmpty() || direct.get(0).equals(current);
        } catch (RuntimeException unsupported) { return false; }
    }

    NodeSynthesisResult composeUnary(NodeSynthesisInput input) {
        if (!supportsUnaryComposition(input)) throw tooLarge();
        var child = input.children().getFirst();
        requireResult(child);
        if (input.nodeId().equals(child.nodeId())) throw incomplete("Unary child must be distinct from its parent");
        String notice = "Parent " + input.nodeId() + ": its own recorded context and cross-level interpretation were not reviewed by a model "
                + "because the complete parent input exceeds the provider budget.";
        return compose(input, List.of(), notice + "\n\nRecorded child " + child.nodeId() + "\n" + child.summary(),
                List.of(review("BOUNDED_UNARY_COMPOSITION", notice)));
    }

    NodeSynthesisResult composeGroups(NodeSynthesisInput input, List<NodeSynthesisInput> groups, List<NodeSynthesisResult> parts) {
        if (groups.size() < 2 || groups.size() != parts.size()) throw incomplete("All bounded groups must be complete");
        for (int i = 0; i < groups.size(); i++) requireCompleteGroup(groups.get(i), parts.get(i));
        String notice = "Parent " + input.nodeId() + ": Joint parent model review was not performed because the complete aggregate exceeds the provider budget.";
        var summary = new StringBuilder(notice);
        for (int i = 0; i < parts.size(); i++)
            summary.append("\n\nRecorded sibling group ").append(i + 1).append("\n").append(parts.get(i).summary());
        return compose(input, parts, summary.toString(), List.of(groupedFinding(parts.size()), review("BOUNDED_PARENT_COMPOSITION", notice)));
    }

    private NodeSynthesisResult compose(NodeSynthesisInput input, List<NodeSynthesisResult> parts, String summary,
            List<ValidationReport.Finding> reviews) {
        var result = combine(input, parts, summary, reviews, true);
        requireClosedEvidence(input, result);
        return result;
    }

    private static boolean fields(JsonNode node, Set<String> expected) {
        return node.isObject() && node.size() == expected.size() && expected.stream().allMatch(node::has);
    }

    private static ValidationReport.Finding review(String code, String message) {
        return new ValidationReport.Finding(ValidationReport.Kind.SEMANTIC_REVIEW, code, message, List.of(), List.of());
    }

    private static ValidationReport.Finding groupedFinding(int count) {
        return review("GROUPED_SYNTHESIS", "Parent composed from " + count
                + " bounded sibling groups; full detail evidence remains stored and requires semantic review");
    }

    List<NodeSynthesisInput> partition(NodeSynthesisInput input, Predicate<NodeSynthesisInput> fits) {
        ObjectNode description = description(input.nodeDescription());
        var items = new ArrayList<Item>();
        if (description != null && description.path("terminalContributions").isArray()) {
            description.path("terminalContributions").forEach(n -> items.add(new Item(null, n)));
        }
        input.children().forEach(child -> items.add(new Item(child, null)));
        if (items.size() < 2 || !fits.test(group(input, description, List.of()))) throw tooLarge();
        var groups = new ArrayList<NodeSynthesisInput>();
        var selected = new ArrayList<Item>();
        for (Item item : items) {
            selected.add(item);
            if (fits.test(group(input, description, selected))) continue;
            selected.removeLast();
            if (selected.isEmpty()) throw tooLarge();
            groups.add(group(input, description, selected));
            if (groups.size() >= MAX_GROUPS) throw tooLarge();
            selected.clear(); selected.add(item);
            if (!fits.test(group(input, description, selected))) throw tooLarge();
        }
        groups.add(group(input, description, selected));
        if (groups.size() < 2) throw tooLarge();
        return List.copyOf(groups);
    }

    private NodeSynthesisInput group(NodeSynthesisInput input, ObjectNode description, List<Item> selected) {
        String context = input.nodeDescription();
        if (description != null && description.path("terminalContributions").isArray()) {
            ObjectNode copy = description.deepCopy();
            var terminals = copy.putArray("terminalContributions");
            selected.stream().filter(i -> i.terminal() != null).forEach(i -> terminals.add(i.terminal()));
            context = json.writeValueAsString(copy);
        }
        var children = selected.stream().map(Item::child).filter(Objects::nonNull).toList();
        return dependencyClosedGroup(input, context, children);
    }

    private NodeSynthesisInput dependencyClosedGroup(NodeSynthesisInput input, String context, List<NodeSynthesisResult> children) {
        var available = new LinkedHashMap<String, DecisionQuestion>();
        input.openDecisions().forEach(q -> q.referenceIds().forEach(id -> available.put(id, q)));
        input.children().forEach(c -> c.questionProposals().forEach(q -> q.referenceIds().forEach(id -> available.put(id, q))));
        var evidence = new LinkedHashMap<String, Statement>();
        input.directContributions().forEach(s -> evidence.put(s.id(), s));
        input.children().forEach(c -> c.statementProposals().forEach(s -> evidence.put(s.id(), s)));
        var needed = new LinkedHashSet<String>();
        input.openDecisions().forEach(q -> needed.add(q.id()));
        children.forEach(c -> c.questionProposals().forEach(q -> needed.add(q.id())));
        input.directContributions().forEach(s -> needed.addAll(s.questionDependencies()));
        children.forEach(c -> c.statementProposals().forEach(s -> needed.addAll(s.questionDependencies())));
        var pending = new ArrayDeque<>(needed);
        while (!pending.isEmpty()) {
            var question = available.get(pending.removeFirst());
            if (question == null) throw new IllegalArgumentException("Unknown grouped decision prerequisite");
            var dependencies = new LinkedHashSet<>(question.prerequisites());
            question.affectedStatementIds().stream().map(evidence::get).filter(Objects::nonNull)
                    .forEach(s -> dependencies.addAll(s.questionDependencies()));
            for (String prerequisite : dependencies) if (needed.add(prerequisite)) pending.addLast(prerequisite);
        }
        var childQuestionIds = new HashSet<String>();
        var childStatementIds = new HashSet<String>();
        children.forEach(c -> {
            c.questionProposals().forEach(q -> childQuestionIds.addAll(q.referenceIds()));
            c.statementProposals().forEach(s -> childStatementIds.add(s.id())); childStatementIds.addAll(c.preservedStatementIds());
        });
        var decisions = new LinkedHashMap<String, DecisionQuestion>();
        input.openDecisions().forEach(q -> addQuestion(decisions, q));
        for (String id : needed) if (!childQuestionIds.contains(id)) addQuestion(decisions, available.get(id));
        var direct = new LinkedHashMap<String, Statement>(); input.directContributions().forEach(s -> direct.put(s.id(), s));
        decisions.values().forEach(q -> q.affectedStatementIds().forEach(id -> {
            if (!childStatementIds.contains(id) && evidence.containsKey(id)) direct.put(id, evidence.get(id));
        }));
        return new NodeSynthesisInput(input.baseline(), input.nodeId(), input.parentId(), context, input.sourceAnchors(),
                List.copyOf(direct.values()), children, input.boundaryEdges(), input.answers(), List.copyOf(decisions.values()),
                input.preservationContract() + GROUP_CONTRACT);
    }

    NodeSynthesisInput aggregate(NodeSynthesisInput input, List<NodeSynthesisResult> parts) {
        // Carry each group's actual formulation, not just its short summary or IDs.
        // Deeper already-synthesized child evidence remains stored under its stable references.
        var children = new ArrayList<NodeSynthesisResult>();
        for (NodeSynthesisResult part : parts) {
            var statements = new LinkedHashSet<>(part.preservedStatementIds());
            part.statementProposals().forEach(s -> statements.add(s.id()));
            children.add(new NodeSynthesisResult(input.nodeId(), part.summary(), part.statementProposals(), List.copyOf(statements),
                    part.questionProposals(), part.preservedQuestionIds(), part.uncoveredSourceRefs(), part.conflictCandidates()));
        }
        var retained = new LinkedHashMap<String, DecisionQuestion>();
        input.openDecisions().forEach(q -> addQuestion(retained, q));
        input.children().forEach(c -> c.questionProposals().forEach(q -> addQuestion(retained, q)));
        String context = input.nodeDescription();
        ObjectNode description = description(context);
        if (description != null && description.path("terminalContributions").isArray()) {
            // Archive and group checkpoints retain the full terminal descriptions.
            var terminalIds = description.putArray("groupedTerminalIds");
            description.path("terminalContributions").forEach(n -> {
                if (n.has("id")) terminalIds.add(n.path("id"));
                else if (n.has("code")) terminalIds.add(n.path("code"));
            });
            description.putArray("terminalContributions");
            context = json.writeValueAsString(description);
        }
        return copy(input, context, children, List.copyOf(retained.values()), AGGREGATE_CONTRACT);
    }

    NodeSynthesisResult combine(NodeSynthesisInput input, List<NodeSynthesisResult> parts, NodeSynthesisResult aggregate) {
        var results = new ArrayList<>(parts); results.add(aggregate);
        return combine(input, results, aggregate.summary(), List.of(groupedFinding(parts.size())), false);
    }

    private NodeSynthesisResult combine(NodeSynthesisInput input, List<NodeSynthesisResult> parts, String summary,
            List<ValidationReport.Finding> reviews, boolean retainCompleteInput) {
        var statements = new LinkedHashMap<String, Statement>();
        var questions = new LinkedHashMap<String, DecisionQuestion>();
        var uncovered = new LinkedHashSet<Statement.SourceSpan>();
        var conflicts = new LinkedHashSet<ValidationReport.Finding>();
        var results = new ArrayList<NodeSynthesisResult>();
        var retainedQuestions = new LinkedHashMap<String, DecisionQuestion>();
        if (retainCompleteInput) {
            input.directContributions().forEach(s -> addStatement(statements, s));
            input.openDecisions().forEach(q -> addQuestion(questions, q));
            // Establish complete retained authority before handling model replays.
            // Divergent child records must still fail the strict union.
            input.children().forEach(child -> {
                requireResult(child);
                child.questionProposals().forEach(q -> addQuestion(questions, q));
            });
            questions.values().forEach(q -> q.referenceIds().forEach(id -> {
                var previous = retainedQuestions.putIfAbsent(id, q);
                if (previous != null && !previous.id().equals(q.id()))
                    throw new IllegalArgumentException("Conflicting grouped question reference");
            }));
            results.addAll(input.children());
        }
        results.addAll(parts);
        for (NodeSynthesisResult result : results) {
            if (retainCompleteInput) requireResult(result);
            result.statementProposals().forEach(s -> addStatement(statements, s));
            result.questionProposals().forEach(q -> {
                var retained = retainedQuestions.get(q.id());
                // The parser emits OPEN proposals without canonical history. As in the
                // engine, an incompatible same-ID or alias replay keeps retained authority.
                addQuestion(questions, retained != null && !sameQuestionContract(retained, q) ? retained : q);
            });
            uncovered.addAll(result.uncoveredSourceRefs()); conflicts.addAll(result.conflictCandidates());
        }
        var preservedStatements = new LinkedHashSet<String>();
        var preservedQuestions = new LinkedHashSet<String>();
        input.directContributions().forEach(s -> preservedStatements.add(s.id()));
        input.openDecisions().forEach(q -> preservedQuestions.add(q.id()));
        input.children().forEach(c -> {
            c.statementProposals().forEach(s -> preservedStatements.add(s.id())); preservedStatements.addAll(c.preservedStatementIds());
            c.questionProposals().forEach(q -> preservedQuestions.add(q.id())); preservedQuestions.addAll(c.preservedQuestionIds());
        });
        if (retainCompleteInput) results.forEach(result -> {
            preservedStatements.addAll(result.preservedStatementIds()); preservedQuestions.addAll(result.preservedQuestionIds());
        });
        conflicts.addAll(reviews);
        return new NodeSynthesisResult(input.nodeId(), summary, List.copyOf(statements.values()), List.copyOf(preservedStatements),
                List.copyOf(questions.values()), List.copyOf(preservedQuestions), List.copyOf(uncovered), List.copyOf(conflicts));
    }

    private static void addStatement(Map<String, Statement> statements, Statement next) {
        var previous = statements.putIfAbsent(next.id(), next);
        if (previous != null && !previous.equals(next)) throw new IllegalArgumentException("Conflicting grouped statement identity");
    }

    private static void requireResult(NodeSynthesisResult result) {
        if (result == null || result.nodeId() == null || result.nodeId().isBlank() || result.summary() == null || result.summary().isBlank())
            throw incomplete("Missing completed node result");
    }

    private static void requireCompleteGroup(NodeSynthesisInput input, NodeSynthesisResult result) {
        requireResult(result);
        var statements = new LinkedHashSet<String>(); var questions = new LinkedHashSet<String>();
        input.directContributions().forEach(s -> statements.add(s.id())); input.openDecisions().forEach(q -> questions.add(q.id()));
        input.children().forEach(child -> {
            child.statementProposals().forEach(s -> statements.add(s.id())); statements.addAll(child.preservedStatementIds());
            child.questionProposals().forEach(q -> questions.add(q.id())); questions.addAll(child.preservedQuestionIds());
        });
        if (!input.nodeId().equals(result.nodeId()) || !statements.equals(new LinkedHashSet<>(result.preservedStatementIds()))
                || !questions.equals(new LinkedHashSet<>(result.preservedQuestionIds()))) throw incomplete("Incomplete bounded group references");
    }

    /** Deterministic retention cannot substitute a model's reference validation. Every retained
     * reference must resolve to its complete record, including aliases and historical evidence. */
    private static void requireClosedEvidence(NodeSynthesisInput input, NodeSynthesisResult result) {
        var statements = new LinkedHashMap<String, Statement>(); result.statementProposals().forEach(s -> addStatement(statements, s));
        var questions = new LinkedHashMap<String, DecisionQuestion>();
        String original = input.baseline().originalText();
        requireSpans(input.sourceAnchors(), original); requireSpans(result.uncoveredSourceRefs(), original);
        for (var question : result.questionProposals()) {
            requireQuestionContract(question);
            for (String ref : question.referenceIds()) {
                if (ref == null || ref.isBlank()) throw incomplete("Missing question reference");
                var previous = questions.putIfAbsent(ref, question);
                if (previous != null && !previous.id().equals(question.id())) throw new IllegalArgumentException("Conflicting grouped question reference");
            }
            for (String alias : question.aliases())
                if (question.origins().stream().noneMatch(origin -> alias.equals(origin.id()))) throw incomplete("Missing question alias origin");
            for (var origin : question.origins()) {
                var prior = new DecisionQuestion(origin.id(), origin.key(), origin.wording(), origin.discoveries(), origin.affectedStatementIds(),
                        origin.answerSchema(), origin.prerequisites(), origin.dependentQuestionIds(), origin.consequences(), origin.state());
                requireQuestionContract(prior);
                if (!question.retains(prior)) throw incomplete("Incomplete question origin");
                origin.discoveries().forEach(discovery -> requireSpans(discovery.sourceSpans(), original));
            }
            question.discoveries().forEach(discovery -> requireSpans(discovery.sourceSpans(), original));
            question.sourceResolutions().forEach(resolution -> requireSpans(resolution.sourceSpans(), original));
        }
        if (!statements.keySet().containsAll(result.preservedStatementIds()) || !questions.keySet().containsAll(result.preservedQuestionIds()))
            throw incomplete("Missing full preserved record");
        for (var statement : statements.values()) {
            requireSpans(statement.sourceSpans(), original);
            if (!questions.keySet().containsAll(statement.questionDependencies())) throw incomplete("Missing statement decision reference");
        }
        for (var question : result.questionProposals()) {
            if (!statements.keySet().containsAll(question.affectedStatementIds()) || !questions.keySet().containsAll(question.prerequisites())
                    || !questions.keySet().containsAll(question.dependentQuestionIds())) throw incomplete("Missing decision reference");
            for (var condition : question.answerSchema().applicability()) {
                var prerequisite = questions.get(condition.questionId());
                if (prerequisite == null || prerequisite.id().equals(question.id()) || !question.prerequisites().contains(condition.questionId())
                        || condition.anyOf().isEmpty()) throw incomplete("Invalid conditional prerequisite");
                var allowed = prerequisite.answerSchema().kind() == DecisionQuestion.AnswerSchema.Kind.BOOLEAN
                        ? List.of("true", "false") : prerequisite.answerSchema().options();
                if (!allowed.containsAll(condition.anyOf())) throw incomplete("Unknown conditional choice");
            }
        }
        for (var answer : input.answers()) if (!questions.containsKey(answer.questionId())) throw incomplete("Missing answer question reference");
        for (var finding : result.conflictCandidates()) {
            if (!statements.keySet().containsAll(finding.statementIds())) throw incomplete("Missing finding statement reference");
            requireSpans(finding.sourceSpans(), original);
        }
    }

    private static void requireSpans(List<Statement.SourceSpan> spans, String original) {
        if (spans.stream().anyMatch(span -> !span.matches(original))) throw incomplete("Invalid retained source span");
    }

    private static void requireQuestionContract(DecisionQuestion question) {
        if (question.key() == null || question.answerSchema() == null || question.state() == null
                || java.util.stream.Stream.of(question.id(), question.wording(), question.consequences(),
                        question.key().subject(), question.key().dimension(), question.key().scope()).anyMatch(value -> value == null || value.isBlank()))
            throw incomplete("Missing complete question contract");
    }

    private static IllegalArgumentException incomplete(String message) {
        return new IllegalArgumentException("Incomplete bounded composition: " + message);
    }

    private static void addQuestion(Map<String, DecisionQuestion> questions, DecisionQuestion next) {
        var previous = questions.putIfAbsent(next.id(), next);
        if (previous == null || previous.equals(next)) return;
        // Identical semantic output can occur in two groups. Keep all discoveries,
        // but never resolve divergent answers/contracts by last-write-wins.
        if (!sameQuestionContract(previous, next)) throw new IllegalArgumentException("Conflicting grouped question identity");
        var discoveries = new LinkedHashSet<>(previous.discoveries()); discoveries.addAll(next.discoveries());
        questions.put(next.id(), new DecisionQuestion(previous.id(), previous.key(), previous.wording(), List.copyOf(discoveries),
                previous.affectedStatementIds(), previous.answerSchema(), previous.prerequisites(), previous.dependentQuestionIds(),
                previous.consequences(), previous.state(), previous.aliases(), previous.origins(), previous.sourceResolutions()));
    }

    private static boolean sameQuestionContract(DecisionQuestion retained, DecisionQuestion proposed) {
        return retained.equals(new DecisionQuestion(proposed.id(), proposed.key(), proposed.wording(), retained.discoveries(),
                proposed.affectedStatementIds(), proposed.answerSchema(), proposed.prerequisites(), proposed.dependentQuestionIds(),
                proposed.consequences(), proposed.state(), proposed.aliases(), proposed.origins(), proposed.sourceResolutions()));
    }

    private static NodeSynthesisInput copy(NodeSynthesisInput input, String description, List<NodeSynthesisResult> children,
            List<DecisionQuestion> decisions, String contract) {
        return new NodeSynthesisInput(input.baseline(), input.nodeId(), input.parentId(), description, input.sourceAnchors(),
                input.directContributions(), children, input.boundaryEdges(), input.answers(), decisions, input.preservationContract() + contract);
    }
    private ObjectNode description(String value) {
        try { JsonNode node = json.readTree(value); return node instanceof ObjectNode object ? object : null; }
        catch (RuntimeException notStructured) { return null; }
    }
    private static IllegalStateException tooLarge() { return new IllegalStateException("INPUT_TOO_LARGE_FOR_PROVIDER: bounded grouping cannot preserve this context"); }
    private record Item(NodeSynthesisResult child, JsonNode terminal) {}
}
