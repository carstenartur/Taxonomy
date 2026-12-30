package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Proposed requirement-level behaviour. These statements neither select catalogue components nor verify deployment. */
public record FunctionalDesign(String sourceSha256, Status status, List<Step> steps, List<Transfer> transfers,
                               List<String> gaps, List<SourceSpan> unassessedSources,
                               @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Clarification> clarifications,
                               @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Clarification> reviewQuestions) {
    public enum Status { PROPOSED, PARTIAL }

    /** A validated question preserves unfinished human review without authorizing another unchanged model request. */
    public record Clarification(SourceSpan source, String question) {
        public Clarification {
            Objects.requireNonNull(source);
            if (question == null || question.isBlank() || question.length() > 800)
                throw new IllegalArgumentException("Invalid functional clarification");
        }
    }

    public FunctionalDesign(String sourceSha256, Status status, List<Step> steps, List<Transfer> transfers,
            List<String> gaps, List<SourceSpan> unassessedSources) {
        this(sourceSha256, status, steps, transfers, gaps, unassessedSources, List.of());
    }

    public FunctionalDesign(String sourceSha256, Status status, List<Step> steps, List<Transfer> transfers,
            List<String> gaps, List<SourceSpan> unassessedSources, List<Clarification> clarifications) {
        this(sourceSha256, status, steps, transfers, gaps, unassessedSources, clarifications, List.of());
    }

    /** Null on historical rows where authorship cannot be established. */
    public enum Origin { MODEL, DUTY, FRAGMENT, STATE_MATCH, EXPLICIT, PATTERN }

    public record Derivation(Origin origin, @JsonInclude(JsonInclude.Include.NON_NULL) String fragment,
                             @JsonInclude(JsonInclude.Include.NON_NULL) String version) {
        public Derivation {
            Objects.requireNonNull(origin);
            if (origin == Origin.FRAGMENT) {
                if (fragment == null || !fragment.matches("[A-Z_]{1,64}") || version == null
                        || !version.matches("c3-fragments-v[0-9]{1,5}"))
                    throw new IllegalArgumentException("Invalid fragment identity");
            } else if (fragment != null || version != null) {
                throw new IllegalArgumentException("Unexpected fragment identity");
            }
        }
        public Derivation(Origin origin) { this(origin, null, null); }
        public String key() { return fragment == null ? origin.name() : fragment + "@" + version; }
    }

    public record Step(String id, String actor, String role, String action, String object, String inputState,
                       String outputState, String condition, RequirementDuty.Kind kind, SourceSpan source,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Derivation derivation,
                       @JsonInclude(JsonInclude.Include.NON_NULL) String follows) {
        public Step(String id, String actor, String role, String action, String object, String inputState,
                String outputState, String condition, RequirementDuty.Kind kind, SourceSpan source, Derivation derivation) {
            this(id, actor, role, action, object, inputState, outputState, condition, kind, source, derivation, null);
        }

        public Step(String id, String actor, String role, String action, String object, String inputState,
                String outputState, String condition, RequirementDuty.Kind kind, SourceSpan source) {
            this(id, actor, role, action, object, inputState, outputState, condition, kind, source, null);
        }

        public Step {
            if (id == null || !id.matches("S[1-9][0-9]*") || action == null || action.isBlank())
                throw new IllegalArgumentException("Invalid proposed function");
            Objects.requireNonNull(kind);
            Objects.requireNonNull(source);
            for (String literal : List.of(actor, object, condition))
                if (!source.exactText().contains(literal)) throw new IllegalArgumentException("Unanchored functional field");
            Objects.requireNonNull(role); Objects.requireNonNull(inputState); Objects.requireNonNull(outputState);
            if (derivation != null && derivation.origin() == Origin.EXPLICIT) {
                var duty = ExplicitObligation.parse(source.exactText(), follows != null);
                if (duty == null || !duty.actor().equals(actor) || !duty.role().equals(role) || !duty.action().equals(action)
                        || kind != RequirementDuty.Kind.FUNCTION || !condition.isEmpty() || !object.isEmpty()
                        || !inputState.isEmpty() || !outputState.isEmpty() || follows != null && !duty.linked())
                    throw new IllegalArgumentException("Invalid explicit obligation");
            } else if (follows != null) {
                throw new IllegalArgumentException("Control requires an explicit obligation");
            }
        }

        public boolean pattern() {
            return derivation != null && derivation.origin() == Origin.PATTERN;
        }

        public boolean explicit() {
            return derivation != null && derivation.origin() == Origin.EXPLICIT;
        }

        /** A connector may only reference the preceding grounded step. No business state is inferred. */
        public static Step explicit(String id, String original, SourceSpan source, Step previous) {
            var duty = ExplicitObligation.parse(source.exactText(), true);
            if (duty == null || !source.matches(original)) return null;
            String predecessor = duty.linked() && previous != null && previous.explicit()
                    && previous.source().matches(original) && ExplicitObligation.adjacent(original, previous.source(), source)
                    ? previous.id() : null;
            if (!ExplicitObligation.bounded(original, source, duty.actor(), predecessor != null)) return null;
            return new Step(id, duty.actor(), duty.role(), duty.action(), "", "", "", "", RequirementDuty.Kind.FUNCTION,
                    source, new Derivation(Origin.EXPLICIT), predecessor);
        }
    }

    public record Transfer(String fromStep, String toStep, String object, String state, SourceSpan source, String reference,
                           @JsonInclude(JsonInclude.Include.NON_NULL) Derivation derivation) {
        public Transfer(String fromStep, String toStep, String object, String state, SourceSpan source, String reference) {
            this(fromStep, toStep, object, state, source, reference, null);
        }

        public Transfer(String fromStep, String toStep, String object, String state, SourceSpan source) {
            this(fromStep, toStep, object, state, source, "");
        }

        public boolean connects(Step from, Step to) {
            if (from == null || to == null || from.id().equals(to.id()) || from.kind() != RequirementDuty.Kind.FUNCTION
                    || to.kind() != RequirementDuty.Kind.FUNCTION || object == null || object.isBlank() || state == null
                    || state.isBlank() || !state.equals(from.outputState()) || !state.equals(to.inputState()) || source == null
                    || !object.equals(from.object()) || !source.exactText().contains(object)
                    || source.start() > Math.min(from.source().start(), to.source().start())
                    || source.end() < Math.max(from.source().end(), to.source().end())) return false;
            if (object.equals(to.object())) return reference == null || source.exactText().contains(reference);
            return !to.object().isBlank() && reference != null && !reference.isBlank()
                    && source.exactText().contains(reference) && reference.contains(object) && reference.contains(to.object());
        }
    }

    public FunctionalDesign {
        if (sourceSha256 == null || !sourceSha256.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid source identity");
        Objects.requireNonNull(status);
        steps = List.copyOf(steps); transfers = List.copyOf(transfers); gaps = List.copyOf(gaps);
        unassessedSources = List.copyOf(unassessedSources);
        // Historical snapshots have no per-passage evidence and must remain eligible for review.
        clarifications = clarifications == null ? List.of() : List.copyOf(clarifications);
        // Local prompts must never count as a validated model reply on continuation.
        reviewQuestions = reviewQuestions == null ? List.of() : List.copyOf(reviewQuestions);
        var byId = new HashMap<String, Step>();
        for (var step : steps) if (byId.put(step.id(), step) != null) throw new IllegalArgumentException("Duplicate step");
        for (var step : steps) {
            if (step.follows() == null) continue;
            var prior = byId.get(step.follows());
            if (prior == null || !prior.explicit() || prior.source().end() >= step.source().start())
                throw new IllegalArgumentException("Invalid control predecessor");
        }
        for (var transfer : transfers)
            if (!transfer.connects(byId.get(transfer.fromStep()), byId.get(transfer.toStep())))
                throw new IllegalArgumentException("Unconnected functional transfer");
    }

    /** The numbered source passages used both during extraction and in the saved design questionnaire. */
    public static List<SourceSpan> passages(String original, Locale language) {
        var spans = new ArrayList<SourceSpan>();
        var sentences = BreakIterator.getSentenceInstance(language);
        sentences.setText(original);
        int start = sentences.first();
        for (int end = sentences.next(); end != BreakIterator.DONE; start = end, end = sentences.next()) {
            int line = start;
            while (line < end) {
                int next = original.indexOf('\n', line, end);
                if (next < 0) next = end;
                int left = line, right = next;
                while (left < right && Character.isWhitespace(original.charAt(left))) left++;
                while (right > left && Character.isWhitespace(original.charAt(right - 1))) right--;
                if (right > left) spans.add(new SourceSpan(left,right,original.substring(left,right)));
                line = next + 1;
            }
        }
        return List.copyOf(spans);
    }

    private boolean validSequence(String original) {
        var explicit = new HashMap<String, Step>();
        var starts = new java.util.HashSet<Integer>();
        for (var step : steps) {
            if (!step.explicit()) continue;
            if (!starts.add(step.source().start())
                    || !ExplicitObligation.bounded(original, step.source(), step.actor(), step.follows() != null)) return false;
            explicit.put(step.id(), step);
        }
        for (var step : explicit.values()) {
            if (step.follows() != null && !ExplicitObligation.adjacent(original,
                    explicit.get(step.follows()).source(), step.source())) return false;
        }
        return true;
    }

    public boolean matches(String original) {
        return original != null && StableIdentityHash.sha256(original).equals(sourceSha256)
                && steps.stream().allMatch(s -> s.source().matches(original)) && validSequence(original)
                && transfers.stream().allMatch(t -> t.source().matches(original))
                && unassessedSources.stream().allMatch(s -> s.matches(original))
                && reviewQuestions.stream().allMatch(c -> c.source().matches(original))
                && clarifications.stream().allMatch(c -> c.source().matches(original));
    }

    /** A partial design may contain answered questions; only unfinished source review needs another call. */
    public boolean fullyAssessed(String original) {
        return matches(original) && !steps.isEmpty() && unassessedSources.isEmpty();
    }

    /** Continuation may add source-bound evidence, but cannot rewrite an accepted step or handoff. */
    public boolean retains(FunctionalDesign previous) {
        return previous == null || sourceSha256.equals(previous.sourceSha256())
                && steps.containsAll(previous.steps()) && transfers.containsAll(previous.transfers())
                && reviewQuestions.containsAll(previous.reviewQuestions())
                && clarifications.containsAll(previous.clarifications())
                && (previous.steps().isEmpty() && previous.unassessedSources().isEmpty()
                    || previous.unassessedSources().containsAll(unassessedSources));
    }
}
