package com.taxonomy.dto;

import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** An operational design for a submitted report. These transitions are not catalogue relationships. */
public record ProcurementWorkflowDesign(Context context, List<Participant> participants, Proposal proposal, Review review) {
    public static final String DECISION_POLARITY_PROTOCOL = "procurement-design-v2";
    public enum State { SUBMITTED_REPORT_AT_AUTHORITY, DECISION_RECORDED, DECISION_SIGNED,
        AWARD_GRANTED, AWARD_CONFIRMED, REJECTED_REPORT_AT_AUTHORITY, RETURN_DISPATCHED, SAME_REPORT_AT_PANEL_FOR_REVISION,
        DECISION_TO_AWARD_RECORDED, DECISION_TO_AWARD_SIGNED, DECISION_TO_REJECT_RECORDED, DECISION_TO_REJECT_SIGNED }
    public enum Verdict { SUPPORTED, OPEN, CONFLICT }
    public record Transition(String fromCode, String toCode, State input, State output) {
        public Transition {
            Objects.requireNonNull(input); Objects.requireNonNull(output);
            bounded(fromCode); bounded(toCode);
        }
    }
    public record Path(String actorQuote, String objectQuote, String recipientQuote, String conditionQuote,
                       Boolean conditionHolds, boolean mandatoryWhenApplicable, List<Transition> steps) {
        public Path {
            for (String field : List.of(actorQuote, objectQuote, recipientQuote, conditionQuote)) bounded(field);
            steps = List.copyOf(steps);
            if (steps.size() > 2) throw new IllegalArgumentException("Too many operational transitions");
        }
    }
    public record Proposal(Path decision, Path revision, String rationale) {
        public Proposal { Objects.requireNonNull(decision); Objects.requireNonNull(revision); rationale = explanation(rationale); }
    }
    public record Finding(Verdict verdict, String rationale) {
        public Finding { Objects.requireNonNull(verdict); rationale = explanation(rationale); }
    }
    public record Review(Finding decision, Finding revision, String proposalId,
                         @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) String protocol) {
        public Review(Finding decision, Finding revision, String proposalId) { this(decision, revision, proposalId, null); }
        public Review {
            Objects.requireNonNull(decision); Objects.requireNonNull(revision);
            if (protocol != null && !DECISION_POLARITY_PROTOCOL.equals(protocol))
                throw new IllegalArgumentException("Unknown operational decision protocol");
        }
    }
    /** The same source-local catalogue descriptions shown in both model exchanges. */
    public record Participant(String id, String root, String name, String description) {
        public Participant { Objects.requireNonNull(id); Objects.requireNonNull(root); Objects.requireNonNull(name); Objects.requireNonNull(description); }
        public static Participant from(RelationSearchModel.Node node) {
            return new Participant(node.id(), node.root(), node.name(),
                    node.assessedSourceDescription() == null ? node.description() : node.assessedSourceDescription());
        }
    }
    public record Context(String sourceSha256, String authority, String report, String panel,
                          SourceSpan submission, SourceSpan decision, SourceSpan revision) {
        public Context {
            if (sourceSha256 == null || !sourceSha256.matches("[a-f0-9]{64}")
                    || Set.of(authority, report, panel).size() != 3)
                throw new IllegalArgumentException("Invalid workflow scope");
            for (String code : List.of(authority, report, panel)) if (code.isBlank()) throw new IllegalArgumentException("Missing participant");
            Objects.requireNonNull(submission); Objects.requireNonNull(decision); Objects.requireNonNull(revision);
        }
        public boolean selected(Set<String> codes) { return codes.containsAll(List.of(authority, report, panel)); }
        public void requireSource(String original) {
            if (!sourceSha256.equals(StableIdentityHash.sha256(original)) || !submission.matches(original)
                    || !decision.matches(original) || !revision.matches(original))
                throw new IllegalArgumentException("Operational design belongs to another source");
        }
    }

    public static Context scope(String hash, ArchitectureFragmentMatch fragment) {
        if (!"PROCUREMENT_AWARD".equals(fragment.id()) || fragment.status() != ArchitectureFragmentMatch.Status.SUGGESTED)
            return null;
        var nodes = List.of("award", "report", "evaluation").stream().map(role -> fragment.candidates().stream()
                .filter(b -> b.role().equals(role)).map(ArchitectureFragmentMatch.Binding::code).distinct().toList()).toList();
        var clauses = List.of("reportSubmission", "documentedAward", "returnForRevision").stream().map(id ->
                fragment.roles().stream().filter(role -> role.id().equals(id) && role.reviewRole() != null
                        && role.finding() == ArchitectureFragmentMatch.Finding.PRESENT).map(ArchitectureFragmentMatch.Role::evidence).toList()).toList();
        if (nodes.stream().anyMatch(values -> values.size() != 1) || clauses.stream().anyMatch(values -> values.size() != 1)
                || nodes.stream().distinct().count() != 3) return null;
        return new Context(hash, nodes.get(0).getFirst(), nodes.get(1).getFirst(), nodes.get(2).getFirst(),
                clauses.get(0).getFirst(), clauses.get(1).getFirst(), clauses.get(2).getFirst());
    }

    public ProcurementWorkflowDesign {
        Objects.requireNonNull(context); Objects.requireNonNull(proposal); Objects.requireNonNull(review);
        participants = List.copyOf(participants);
        if (!participants.stream().map(Participant::id).toList().equals(List.of(context.authority(), context.report(), context.panel())))
            throw new IllegalArgumentException("Operational design requires its original catalogue participants");
        if (review.protocol() == null && List.of(proposal.decision(), proposal.revision()).stream()
                .flatMap(path -> path.steps().stream()).anyMatch(step -> !legacyState(step.input()) || !legacyState(step.output())))
            throw new IllegalArgumentException("Decision polarity was not reviewed by the legacy protocol");
        if (!proposalId(context, participants, proposal, review.protocol()).equals(review.proposalId()))
            throw new IllegalArgumentException("Independent review belongs to a different operational proposal");
    }
    public boolean matchesAssessedParticipants(List<RelationSearchModel.SourceAssessment> sources) {
        for (var participant : participants) {
            var sameId = sources.stream().filter(source -> source.node().id().equals(participant.id())).toList();
            if (sameId.size() != 1) return false;
            var source = sameId.getFirst();
            if (source.node().container() || !source.question().isBlank() || source.contributions().isEmpty()
                    || !participant.equals(Participant.from(source.node()))) return false;
        }
        return true;
    }

    public static String proposalId(Context context, List<Participant> participants, Proposal proposal) {
        return proposalId(context, participants, proposal, null);
    }

    public static boolean legacyState(State state) {
        return switch (state) {
            case DECISION_TO_AWARD_RECORDED, DECISION_TO_AWARD_SIGNED, DECISION_TO_REJECT_RECORDED, DECISION_TO_REJECT_SIGNED -> false;
            default -> true;
        };
    }

    public static String proposalId(Context context, List<Participant> participants, Proposal proposal, String protocol) {
        var identity = new StringBuilder(protocol == null ? "procurement-design-v1" : protocol);
        fields(identity, context.sourceSha256(), context.authority(), context.report(), context.panel());
        for (var span : List.of(context.submission(), context.decision(), context.revision()))
            fields(identity, span.start(), span.end(), span.exactText());
        for (var participant : participants) fields(identity, participant.id(), participant.root(), participant.name(), participant.description());
        fields(identity, proposal.rationale());
        for (var path : List.of(proposal.decision(), proposal.revision())) {
            fields(identity, path.actorQuote(), path.objectQuote(), path.recipientQuote(), path.conditionQuote(),
                    path.conditionHolds(), path.mandatoryWhenApplicable(), path.steps().size());
            for (var step : path.steps()) fields(identity, step.fromCode(), step.toCode(), step.input(), step.output());
        }
        return StableIdentityHash.sha256(identity.toString());
    }

    private static void fields(StringBuilder identity, Object... fields) {
        for (Object field : fields) {
            if (field == null) identity.append("-1:");
            else {
                String value = field.toString();
                identity.append(value.length()).append(':').append(value);
            }
        }
    }

    private static void bounded(String text) {
        if (text == null || text.length() > 600) throw new IllegalArgumentException("Invalid operational evidence field");
    }
    private static String explanation(String text) {
        if (text == null || text.isBlank() || text.length() > 1200) throw new IllegalArgumentException("Missing design rationale");
        return text;
    }
}
