package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.dto.RequirementEvidenceRegister.Witness;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;

import java.util.List;
import java.util.Objects;

/** A source obligation, its proposed acceptance criterion and the evidence available in this architecture view. */
public record RequirementDuty(String id, SourceSpan span, Kind kind, Origin origin, String actor, String object,
                              String condition, String requiredEvidence, State state, List<Integer> witnessIndices) {
    public enum Kind { FUNCTION, PROHIBITION, QUALITY, CONSTRAINT }
    public enum Origin { MODEL, SOURCE_CANDIDATE }
    public enum State { OPEN, CONDITIONAL, CONFLICT, DESIGN_SUPPORTED }

    /** Exact UTF-16 occurrences selected from one issued source revision. Empty fields have no position. */
    public record Selection(String sourceId, int quoteStart, Integer actorStart, Integer objectStart, Integer conditionStart) {
        public Selection {
            if (sourceId == null || !sourceId.matches("[0-9a-f]{64}") || quoteStart < 0
                    || actorStart != null && actorStart < 0 || objectStart != null && objectStart < 0
                    || conditionStart != null && conditionStart < 0)
                throw new IllegalArgumentException("Invalid selected source positions");
        }
        private boolean matchesField(String source, String text, Integer start, int quoteEnd) {
            return text.isEmpty() ? start == null : start != null && start >= quoteStart
                    && start <= quoteEnd - text.length() && source.startsWith(text, start);
        }
        private void requireSource(String source, Claim claim) {
            int quoteEnd = quoteStart + claim.quote().length();
            if (!source.startsWith(claim.quote(), quoteStart) || !sourceId.equals(StableIdentityHash.sha256(source))
                    || !matchesField(source, claim.actor(), actorStart, quoteEnd)
                    || !matchesField(source, claim.object(), objectStart, quoteEnd)
                    || !matchesField(source, claim.condition(), conditionStart, quoteEnd))
                throw new IllegalArgumentException("Selected duty occurrence belongs to another source");
        }
    }

    /** Atomic, verbatim scope supplied separately from the model's assessment of a catalogue node. */
    public record Claim(String quote, Kind kind, String actor, String object, String condition, String requiredEvidence,
                        @JsonInclude(JsonInclude.Include.NON_NULL) Selection selection) {
        public Claim(String quote, Kind kind, String actor, String object, String condition, String requiredEvidence) {
            this(quote, kind, actor, object, condition, requiredEvidence, null);
        }
        public Claim {
            Objects.requireNonNull(kind);
            if (quote == null || quote.isBlank() || quote.length() > RequirementNodeAssessment.MAX_QUOTE_LENGTH)
                throw new IllegalArgumentException("Missing or oversized duty quote");
            for (String value : List.of(actor, object, condition, requiredEvidence))
                if (value.length() > RequirementNodeAssessment.MAX_CONDITION_LENGTH || !value.isEmpty() && value.isBlank())
                    throw new IllegalArgumentException("Invalid duty metadata");
            if (requiredEvidence.isBlank()) throw new IllegalArgumentException("A proposed duty needs a verification criterion");
        }

        public void requireSource(String original) {
            if (original == null || !original.contains(quote) || !original.contains(actor)
                    || !original.contains(object) || !original.contains(condition))
                throw new IllegalArgumentException("Duty fields must identify the original requirement");
            if (selection != null) selection.requireSource(original, this);
        }

        /** Locate the complete assessment quote at its unique occurrence enclosing this selected duty. */
        int selectedAssessmentStart(String original, String assessmentQuote) {
            Objects.requireNonNull(selection, "A selected duty is required");
            requireSource(original);
            int found = -1;
            for (int relative = assessmentQuote.indexOf(quote); relative >= 0;
                    relative = assessmentQuote.indexOf(quote, relative + 1)) {
                int candidate = selection.quoteStart() - relative;
                if (candidate < 0) break;
                if (original.startsWith(assessmentQuote, candidate)) {
                    if (found >= 0)
                        throw new IllegalArgumentException("Assessment quotation has multiple source occurrences around the selected duty");
                    found = candidate;
                }
            }
            if (found < 0)
                throw new IllegalArgumentException("Assessment quotation does not enclose the selected duty occurrence");
            return found;
        }
    }

    public RequirementDuty {
        Objects.requireNonNull(id);
        Objects.requireNonNull(span);
        Objects.requireNonNull(kind);
        Objects.requireNonNull(origin);
        Objects.requireNonNull(actor);
        Objects.requireNonNull(object);
        Objects.requireNonNull(condition);
        Objects.requireNonNull(requiredEvidence);
        Objects.requireNonNull(state);
        witnessIndices = List.copyOf(witnessIndices);
        if (origin == Origin.SOURCE_CANDIDATE && (state != State.OPEN || !witnessIndices.isEmpty()
                || !actor.isEmpty() || !object.isEmpty() || !condition.isEmpty() || !requiredEvidence.isEmpty()))
            throw new IllegalArgumentException("An unreviewed source candidate cannot claim design evidence");
        if (origin == Origin.MODEL) new Claim(span.exactText(), kind, actor, object, condition, requiredEvidence);
    }

    static String identity(String digest, SourceSpan span, Kind kind, Origin origin, String actor, String object, String condition) {
        // Each variable field is length-framed, including when source wording contains delimiters.
        return StableIdentityHash.sha256("source-duty-v1/" + digest + "/" + span.start() + "/" + span.end()
                + "/" + kind + "/" + origin + "/" + actor.length() + ":" + actor + object.length() + ":" + object
                + condition.length() + ":" + condition);
    }

    static String modelIdentity(String digest, SourceSpan span, Claim claim, boolean bindFieldPositions) {
        String base = identity(digest, span, claim.kind(), Origin.MODEL, claim.actor(), claim.object(), claim.condition());
        var selected = claim.selection();
        if (!bindFieldPositions || selected == null || selected.actorStart() == null
                && selected.objectStart() == null && selected.conditionStart() == null) return base;
        return StableIdentityHash.sha256("source-duty-fields-v1/" + base + "/" + selected.actorStart() + "/"
                + selected.objectStart() + "/" + selected.conditionStart());
    }

    /** Handoff records carry text anchors. They cannot distinguish two occurrences of that text within one duty. */
    static boolean ambiguousHandoffAnchor(Claim claim) {
        if (claim.selection() == null) return false;
        return List.of(claim.actor(), claim.object(), claim.condition()).stream()
                .anyMatch(field -> !field.isEmpty() && claim.quote().indexOf(field) != claim.quote().lastIndexOf(field));
    }

    boolean matches(Claim claim) {
        return claim != null && claim.kind() == kind && span.exactText().equals(claim.quote()) && actor.equals(claim.actor())
                && object.equals(claim.object()) && condition.equals(claim.condition());
    }

    void validate(String source, String digest, List<Witness> witnesses, List<Integer> extractionIndices, int inventoryVersion) {
        boolean bindFieldPositions = inventoryVersion >= 3;
        if (!span.matches(source) || !source.contains(actor) || !source.contains(object) || !source.contains(condition)
                || origin == Origin.SOURCE_CANDIDATE && !id.equals(identity(digest, span, kind, origin, actor, object, condition)))
            throw new IllegalArgumentException("Duty does not belong to the selected source");
        if (origin == Origin.SOURCE_CANDIDATE) return;
        if (extractionIndices.stream().map(witnesses::get).map(Witness::duty)
                .noneMatch(claim -> matches(claim) && id.equals(modelIdentity(digest, span, claim, bindFieldPositions))
                        && requiredEvidence.equals(claim.requiredEvidence())))
            throw new IllegalArgumentException("Duty criterion requires an in-scope source assessment");
        boolean conflicting = extractionIndices.stream().anyMatch(i -> witnesses.get(i).state() == RequirementEvidenceRegister.State.CONFLICT);
        if (conflicting != (state == State.CONFLICT)) throw new IllegalArgumentException("Duty conflict differs from its source assessments");
        if (witnessIndices.stream().distinct().count() != witnessIndices.size())
            throw new IllegalArgumentException("Repeated duty witness");
        for (int index : witnessIndices)
            if (index < 0 || index >= witnesses.size()) throw new IllegalArgumentException("Duty witness is out of scope");
        if (state == State.DESIGN_SUPPORTED || state == State.CONDITIONAL) {
            if (bindFieldPositions && extractionIndices.stream().anyMatch(i -> ambiguousHandoffAnchor(witnesses.get(i).duty()))
                    || !DutyInventory.provesPath(this, witnessIndices, witnesses, inventoryVersion))
                throw new IllegalArgumentException("Duty path requires independently confirmed connected handoffs");
        } else {
            boolean conflict = false;
            var assigned = new java.util.HashSet<>(extractionIndices);
            for (int index : witnessIndices) {
                Witness item = witnesses.get(index);
                if (!assigned.contains(index) || !matches(item.duty())) throw new IllegalArgumentException("Duty witness references a different obligation");
                if (item.duty().selection() != null) {
                    if (item.duty().selection().quoteStart() != span.start())
                        throw new IllegalArgumentException("Duty witness references another source occurrence");
                } else if (source.indexOf(span.exactText()) != source.lastIndexOf(span.exactText())) {
                    Integer anchor = item.location().start();
                    int within = item.quote().indexOf(span.exactText());
                    if (anchor == null || within < 0 || within != item.quote().lastIndexOf(span.exactText()) || anchor + within != span.start())
                        throw new IllegalArgumentException("Duty witness references another source occurrence");
                }
                conflict |= item.state() == RequirementEvidenceRegister.State.CONFLICT;
            }
            if (conflict != (state == State.CONFLICT)) throw new IllegalArgumentException("Incorrect duty conflict attribution");
        }
    }

    RequirementDuty with(State value, List<Integer> indices) {
        return new RequirementDuty(id, span, kind, origin, actor, object, condition, requiredEvidence, value, indices);
    }
}
