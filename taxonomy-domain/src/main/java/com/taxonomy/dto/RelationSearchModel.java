package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;

/** Immutable, request-local contracts. Scores rank work; they never prove an edge. */
public final class RelationSearchModel {
    private RelationSearchModel() { }

    public enum Direction { OUTGOING, INCOMING }
    public enum Phase { NAVIGATE, VERIFY }
    public enum Outcome { DESCEND, MATCH, REJECT, UNRESOLVED, VERIFIED }
    public enum Necessity { REQUIRED, OPTIONAL, ALTERNATIVE }

    /**
     * Full context remains the evidence for an offered catalogue node. Once its
     * contribution has been assessed, the optional second representation retains
     * its complete own description and established ancestor identities without
     * resending every ancestor's prose for each new counterpart. Both forms are
     * captured together and survive durable source/plan JSON round trips.
     */
    public record Node(String id, String root, String name, String description, boolean container,
                       String assessedSourceDescription) {
        /** Legacy retained nodes keep their entire description; never parse or cut free text. */
        public Node(String id, String root, String name, String description, boolean container) {
            this(id, root, name, description, container, null);
        }

        public Node {
            required(id, "node id"); required(root, "root"); required(name, "name");
            description = description == null ? "" : description;
            if (assessedSourceDescription != null && assessedSourceDescription.isBlank())
                throw new IllegalArgumentException("Assessed source description must retain its catalogue context");
        }
    }

    /** A proposed transfer in functional (runtime) order. Catalogue direction is independently checked. */
    public record Handoff(String goalQuote, String actorQuote, String objectQuote, String inputState,
                          String outputState, String peerId, String type, Direction direction,
                          Direction transfer, Position position, @JsonInclude(JsonInclude.Include.NON_NULL) Branch branch) {
        /** A fixed choice for this occurrence of the operation, expressed in the language of the source. */
        public record Branch(String propositionQuote, Boolean holds, String conditionQuote) {
            public Branch {
                required(propositionQuote, "branch proposition"); required(conditionQuote, "branch condition");
                Objects.requireNonNull(holds, "branch polarity");
            }
            boolean groundedIn(String original) {
                return uniqueIn(original, propositionQuote) && uniqueIn(original, conditionQuote);
            }
            public boolean opposes(Branch other) {
                return other != null && propositionQuote.equals(other.propositionQuote) && !holds.equals(other.holds);
            }
        }
        public Handoff(String goalQuote, String actorQuote, String objectQuote, String inputState,
                       String outputState, String peerId, String type, Direction direction, Direction transfer, Position position) {
            this(goalQuote, actorQuote, objectQuote, inputState, outputState, peerId, type, direction, transfer, position, null);
        }
        private static boolean uniqueIn(String source, String quote) {
            int at = source.indexOf(quote);
            return at >= 0 && source.indexOf(quote, at + 1) < 0;
        }
        public enum Position { START, INTERMEDIATE, END }
        public Handoff {
            required(goalQuote, "flow goal"); required(actorQuote, "flow actor"); required(objectQuote, "flow object");
            required(inputState, "input state"); required(outputState, "output state");
            if (inputState.equals(outputState)) throw new IllegalArgumentException("A handoff must identify a state change");
            Objects.requireNonNull(peerId); Objects.requireNonNull(type); Objects.requireNonNull(position);
            if (peerId.isEmpty()) {
                if (!type.isEmpty() || direction != null || transfer != null)
                    throw new IllegalArgumentException("An unmapped handoff cannot name a route");
            } else {
                required(type, "relation type");
                if (direction == null || transfer == null) throw new IllegalArgumentException("Mapped handoff requires both directions");
            }
        }
        public boolean groundedIn(String original) {
            return uniqueIn(original, goalQuote) && (branch == null || branch.groundedIn(original))
                    && original.contains(actorQuote) && original.contains(objectQuote);
        }
        public boolean matches(String peer, String relation, Direction orientation) {
            return !peerId.isEmpty() && peerId.equals(peer) && type.equals(relation) && direction == orientation;
        }
    }

    /** The exact original quote is distinct from the model's scoped interpretation. */
    public record Contribution(Node source, String text, String quote, String condition,
                               @JsonInclude(JsonInclude.Include.NON_NULL) Handoff handoff,
                               @JsonInclude(JsonInclude.Include.NON_NULL) String gapPredecessorKey) {
        public Contribution(Node source, String text, String quote, String condition, Handoff handoff) {
            this(source, text, quote, condition, handoff, null);
        }
        public Contribution(Node source, String text, String quote, String condition) {
            this(source, text, quote, condition, null);
        }
        public Contribution {
            if (gapPredecessorKey != null && (handoff == null || handoff.peerId().isEmpty()
                    || !gapPredecessorKey.matches("[0-9a-f]{64}")))
                throw new IllegalArgumentException("A result-side proposal requires a mapped handoff and its predecessor identity");
            Objects.requireNonNull(source); required(text, "contribution"); required(quote, "quote");
            condition = condition == null ? "" : condition;
            if (handoff != null && handoff.branch() != null && !condition.equals(handoff.branch().conditionQuote()))
                throw new IllegalArgumentException("A branch must identify the complete stated source condition");
            if (handoff != null && source.id().equals(handoff.peerId()))
                throw new IllegalArgumentException("Self handoff");
        }
    }

    public record SourceAssessment(Node node, List<Contribution> contributions, String rationale, String question,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) QuestionOwner questionOwner,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) Boolean flowPeersOffered,
                                   @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ExternalHandoffEvidence> externalHandoffs,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) ProcurementWorkflowDesign operationalDesign) {
        public SourceAssessment(Node node, List<Contribution> contributions, String rationale, String question,
                                QuestionOwner questionOwner, Boolean flowPeersOffered, List<ExternalHandoffEvidence> externalHandoffs) {
            this(node, contributions, rationale, question, questionOwner, flowPeersOffered, externalHandoffs, null);
        }
        public SourceAssessment withOperationalDesign(ProcurementWorkflowDesign design) {
            return new SourceAssessment(node, contributions, rationale, question, questionOwner, flowPeersOffered, externalHandoffs, design);
        }
        public SourceAssessment(Node node, List<Contribution> contributions, String rationale, String question,
                                QuestionOwner questionOwner, Boolean flowPeersOffered) {
            this(node, contributions, rationale, question, questionOwner, flowPeersOffered, List.of());
        }
        public SourceAssessment(Node node, List<Contribution> contributions, String rationale, String question,
                                QuestionOwner questionOwner) {
            this(node, contributions, rationale, question, questionOwner, null);
        }
        public SourceAssessment(Node node, List<Contribution> contributions, String rationale, String question) {
            this(node, contributions, rationale, question, null);
        }
        public SourceAssessment {
            contributions = List.copyOf(contributions);
            if (operationalDesign != null && !operationalDesign.context().authority().equals(node.id()))
                throw new IllegalArgumentException("Operational design belongs to another authority");
            externalHandoffs = externalHandoffs == null ? List.of() : List.copyOf(externalHandoffs);
            if (externalHandoffs.stream().anyMatch(entry -> !entry.proposal().source().equals(node)))
                throw new IllegalArgumentException("External handoff belongs to another source");
            if (questionOwner != null && (question == null || question.isBlank() || !contributions.isEmpty()))
                throw new IllegalArgumentException("Only an unresolved source contribution has a question owner");
        }
    }

    public record Intent(Contribution contribution, String type, Direction direction, List<Node> roots) {
        public Intent {
            Objects.requireNonNull(contribution); required(type, "type"); Objects.requireNonNull(direction);
            roots = List.copyOf(roots);
        }
    }

    /** Zero calls is a supported dry budget; no remote request is made. */
    public record Limits(int maxCalls, int maxDepth, int batchSize, int maxWorkItems) {
        public Limits {
            if (maxCalls < 0 || maxCalls > 10_000 || maxDepth < 0 || maxDepth > 100
                    || batchSize < 1 || batchSize > 100 || maxWorkItems < 1 || maxWorkItems > 100_000) {
                throw new IllegalArgumentException("Invalid relation-search limits");
            }
        }
    }

    public record Query(String original, Contribution contribution, String type, Direction direction,
                        Phase phase, List<Node> candidates, Decision proposal) {
        public Query {
            required(original, "original"); Objects.requireNonNull(contribution); required(type, "type");
            Objects.requireNonNull(direction); Objects.requireNonNull(phase);
            candidates = List.copyOf(candidates);
            if (candidates.isEmpty()) throw new IllegalArgumentException("Empty candidate batch");
            if (phase == Phase.VERIFY && (candidates.size() != 1 || proposal == null)) {
                throw new IllegalArgumentException("Verification requires one concrete proposal");
            }
        }
    }

    public enum Applicability { SATISFIED, OPEN, CONTRADICTED }

    /** Index refers to the exact original catalogue condition in the frozen hypothesis. */
    public record ConditionAssessment(int conditionIndex, Applicability disposition, String requirementQuote, String rationale) {
        public ConditionAssessment {
            if (conditionIndex < 0) throw new IllegalArgumentException("Negative condition index");
            Objects.requireNonNull(disposition);
            Objects.requireNonNull(requirementQuote);
            required(rationale, "applicability rationale");
            if (disposition == Applicability.SATISFIED) required(requirementQuote, "applicability requirement quote");
        }

        public boolean sameClaim(ConditionAssessment other) {
            return conditionIndex == other.conditionIndex && disposition == other.disposition
                    && requirementQuote.equals(other.requirementQuote);
        }
    }

    /** Server-owned catalogue evidence and the requirement-specific assessment of each catalogue condition. */
    public record PreparedEvidence(PreparedRelationGraph.Hypothesis hypothesis, List<ConditionAssessment> applicability) {
        public PreparedEvidence {
            Objects.requireNonNull(hypothesis);
            applicability = List.copyOf(applicability);
            if (applicability.size() != hypothesis.conditions().size())
                throw new IllegalArgumentException("Each catalogue condition requires an assessment");
            for (int i = 0; i < applicability.size(); i++) {
                if (applicability.get(i).conditionIndex() != i) throw new IllegalArgumentException("Unordered condition evidence");
            }
        }

        public boolean sameClaim(PreparedEvidence other) {
            if (!hypothesis.equals(other.hypothesis)) return false;
            for (int i = 0; i < applicability.size(); i++)
                if (!applicability.get(i).sameClaim(other.applicability.get(i))) return false;
            return true;
        }
    }

    /** Positive decisions retain required/optional/alternative semantics, never percentage shares. */
    public record Decision(String targetId, Outcome outcome, String contribution, String quote,
                           Necessity necessity, String condition, String alternativeGroup,
                           String rationale, String question,
                           @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
                           List<PreparedEvidence> preparedEvidence,
                           @JsonInclude(JsonInclude.Include.NON_NULL) QuestionOwner questionOwner,
                           @JsonInclude(JsonInclude.Include.NON_NULL) Boolean handoffConfirmed) {
        public Decision(String targetId, Outcome outcome, String contribution, String quote, Necessity necessity,
                        String condition, String alternativeGroup, String rationale, String question, List<PreparedEvidence> evidence,
                        QuestionOwner owner) {
            this(targetId, outcome, contribution, quote, necessity, condition, alternativeGroup, rationale, question, evidence, owner, null);
        }
        public Decision withHandoffConfirmation(boolean confirmed) {
            return new Decision(targetId, outcome, contribution, quote, necessity, condition, alternativeGroup, rationale,
                    question, preparedEvidence, questionOwner, confirmed);
        }
        public Decision {
            if (Boolean.TRUE.equals(handoffConfirmed) && outcome != Outcome.VERIFIED)
                throw new IllegalArgumentException("Only independently verified transfers can be confirmed");
            preparedEvidence = preparedEvidence == null ? List.of() : List.copyOf(preparedEvidence);
            if (questionOwner != null && (outcome != Outcome.UNRESOLVED || question == null || question.isBlank()))
                throw new IllegalArgumentException("Only an unresolved relationship has a question owner");
        }
        public Decision(String targetId, Outcome outcome, String contribution, String quote, Necessity necessity,
                        String condition, String alternativeGroup, String rationale, String question) {
            this(targetId, outcome, contribution, quote, necessity, condition, alternativeGroup, rationale, question, List.of());
        }
        public Decision(String targetId, Outcome outcome, String contribution, String quote, Necessity necessity,
                        String condition, String alternativeGroup, String rationale, String question, List<PreparedEvidence> evidence) {
            this(targetId, outcome, contribution, quote, necessity, condition, alternativeGroup, rationale, question, evidence, null);
        }
        public boolean preparedConditionsSupportedBy(String original) {
            return preparedEvidence.stream().flatMap(origin -> origin.applicability().stream())
                    .allMatch(condition -> condition.disposition() == Applicability.SATISFIED
                            && original != null && original.contains(condition.requirementQuote()));
        }
        public Decision withPreparedEvidence(List<PreparedEvidence> values) {
            return new Decision(targetId, outcome, contribution, quote, necessity, condition, alternativeGroup, rationale,
                    question, values, questionOwner, handoffConfirmed);
        }
    }

    public record Edge(Contribution contribution, Node target, String type, Direction direction,
                       Decision evidence) {
        public Edge {
            if (evidence != null && Boolean.TRUE.equals(evidence.handoffConfirmed()) && (contribution == null
                    || contribution.handoff() == null || target == null || !target.id().equals(evidence.targetId())
                    || !contribution.handoff().matches(target.id(), type, direction)))
                throw new IllegalArgumentException("Confirmation belongs to another handoff");
            if (evidence != null && !evidence.preparedEvidence().isEmpty()) {
                String sourceCode = direction == Direction.OUTGOING ? contribution.source().id() : target.id();
                String targetCode = direction == Direction.OUTGOING ? target.id() : contribution.source().id();
                for (var origin : evidence.preparedEvidence()) {
                    var h = origin.hypothesis();
                    if (!type.equals(h.relationType()) || !sourceCode.equals(h.sourceCode()) || !targetCode.equals(h.targetCode()))
                        throw new IllegalArgumentException("Catalogue evidence belongs to another directed relationship");
                }
            }
        }
        public boolean confirmedHandoff() {
            return evidence != null && Boolean.TRUE.equals(evidence.handoffConfirmed()) && evidence.outcome() == Outcome.VERIFIED
                    && contribution != null && contribution.handoff() != null && !contribution.source().container()
                    && target != null && !target.container() && target.id().equals(evidence.targetId())
                    && contribution.handoff().matches(target.id(), type, direction)
                    && evidence.necessity() != null && evidence.condition() != null && evidence.alternativeGroup() != null
                    && evidence.question() != null && evidence.question().isEmpty() && evidence.questionOwner() == null
                    && evidence.contribution() != null && !evidence.contribution().isBlank()
                    && evidence.quote() != null && !evidence.quote().isBlank() && evidence.rationale() != null && !evidence.rationale().isBlank()
                    && (evidence.necessity() == Necessity.ALTERNATIVE ? !evidence.alternativeGroup().isBlank() : evidence.alternativeGroup().isEmpty())
                    && (evidence.necessity() != Necessity.OPTIONAL || !evidence.condition().isBlank())
                    && evidence.preparedEvidence().stream().flatMap(h -> h.applicability().stream())
                        .allMatch(c -> c.disposition() == Applicability.SATISFIED);
        }
        /** A confirmed required step may be followed under the recorded explicit conditions. */
        public boolean requiredConditionalHandoff() {
            return confirmedHandoff() && evidence.necessity() == Necessity.REQUIRED
                    && (!contribution.condition().isBlank() || !evidence.condition().isBlank())
                    && evidence.preparedEvidence().stream().flatMap(origin -> origin.hypothesis().conditions().stream())
                            .allMatch(guard -> !guard.isBlank()
                                    && (guard.equals(contribution.condition()) || guard.equals(evidence.condition())));
        }
        public boolean unconditionalHandoff() {
            return confirmedHandoff() && evidence.necessity() == Necessity.REQUIRED && contribution.condition().isBlank()
                    && evidence.condition().isEmpty()
                    && evidence.preparedEvidence().stream().allMatch(e -> e.applicability().isEmpty());
        }
        public String sourceId() { return direction == Direction.OUTGOING ? contribution.source().id() : target.id(); }
        public String targetId() { return direction == Direction.OUTGOING ? target.id() : contribution.source().id(); }
    }

    /** Optional replay context is absent in legacy reports; never infer that missing context. */
    public record Unfinished(String sourceId, String type, Direction direction, List<String> targets,
                             String reason, String question, String contributionKey, String targetRoot,
                             @JsonInclude(JsonInclude.Include.NON_NULL) QuestionOwner questionOwner) {
        public Unfinished(String sourceId, String type, Direction direction, List<String> targets, String reason, String question) {
            this(sourceId, type, direction, targets, reason, question, null, null);
        }
        public Unfinished(String sourceId, String type, Direction direction, List<String> targets, String reason,
                          String question, String contributionKey, String targetRoot) {
            this(sourceId, type, direction, targets, reason, question, contributionKey, targetRoot, null);
        }
        public Unfinished { targets = List.copyOf(targets); }
    }

    public record Trace(String sourceId, String type, Direction direction, Phase phase,
                        String targetId, Outcome outcome, String rationale, String contributionKey) {
        public Trace(String sourceId, String type, Direction direction, Phase phase, String targetId, Outcome outcome, String rationale) {
            this(sourceId, type, direction, phase, targetId, outcome, rationale, null);
        }
    }

    public record Result(List<Edge> edges, List<Unfinished> unfinished, List<Trace> trace,
                         int calls, int visitedBatches, long durationMillis) {
        public Result {
            edges = List.copyOf(edges); unfinished = List.copyOf(unfinished); trace = List.copyOf(trace);
        }
        /** Exhausted under this pruning policy; not a proof of semantic completeness. */
        public boolean searchExhausted() { return unfinished.isEmpty(); }
    }

    @FunctionalInterface
    public interface Catalogue { List<Node> children(Node node); }

    @FunctionalInterface
    public interface Evaluator { List<Decision> evaluate(Query query); }

    private static void required(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + field);
    }
}
