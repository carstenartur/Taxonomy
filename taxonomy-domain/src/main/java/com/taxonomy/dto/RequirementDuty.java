package com.taxonomy.dto;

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

    /** Atomic, verbatim scope supplied separately from the model's assessment of a catalogue node. */
    public record Claim(String quote, Kind kind, String actor, String object, String condition, String requiredEvidence) {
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

    boolean matches(Claim claim) {
        return claim != null && claim.kind() == kind && span.exactText().equals(claim.quote()) && actor.equals(claim.actor())
                && object.equals(claim.object()) && condition.equals(claim.condition());
    }

    void validate(String source, String digest, List<Witness> witnesses, List<Integer> extractionIndices) {
        if (!span.matches(source) || !source.contains(actor) || !source.contains(object) || !source.contains(condition)
                || !id.equals(identity(digest, span, kind, origin, actor, object, condition)))
            throw new IllegalArgumentException("Duty does not belong to the selected source");
        if (origin == Origin.SOURCE_CANDIDATE) return;
        if (extractionIndices.stream().map(witnesses::get).map(Witness::duty)
                .noneMatch(claim -> requiredEvidence.equals(claim.requiredEvidence())))
            throw new IllegalArgumentException("Duty criterion requires an in-scope source assessment");
        boolean conflicting = extractionIndices.stream().anyMatch(i -> witnesses.get(i).state() == RequirementEvidenceRegister.State.CONFLICT);
        if (conflicting != (state == State.CONFLICT)) throw new IllegalArgumentException("Duty conflict differs from its source assessments");
        if (witnessIndices.stream().distinct().count() != witnessIndices.size())
            throw new IllegalArgumentException("Repeated duty witness");
        for (int index : witnessIndices)
            if (index < 0 || index >= witnesses.size()) throw new IllegalArgumentException("Duty witness is out of scope");
        if (state == State.DESIGN_SUPPORTED || state == State.CONDITIONAL) {
            if (!DutyInventory.provesPath(this, witnessIndices, witnesses))
                throw new IllegalArgumentException("Duty path requires independently confirmed connected handoffs");
        } else {
            boolean conflict = false;
            for (int index : witnessIndices) {
                Witness item = witnesses.get(index);
                if (!matches(item.duty())) throw new IllegalArgumentException("Duty witness references a different obligation");
                if (source.indexOf(span.exactText()) != source.lastIndexOf(span.exactText())) {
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
