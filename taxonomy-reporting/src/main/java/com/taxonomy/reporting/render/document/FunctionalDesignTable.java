package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.reformulation.Statement.SourceSpan;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Editable rows of the source-bound proposal. Step IDs are local to the same snapshot and source. */
public final class FunctionalDesignTable {
    private FunctionalDesignTable() { }

    public static final List<String> COLUMNS = List.of("row_kind", "id", "status", "kind", "actor", "role",
            "action", "object", "input_state", "output_state", "condition", "from_step", "to_step", "state",
            "reference", "source_quote", "start_utf16", "end_utf16_exclusive", "reason", "source_sha256", "proposal_origin");

    static final List<String> SOURCE_COLUMNS = List.of("row_kind", "id", "status", "kind", "duty_origin",
            "required_evidence", "actor", "object", "condition", "source_quote", "start_utf16",
            "end_utf16_exclusive", "source_sha256");

    static List<RequirementDuty> duties(FunctionalDesign design, String original, RequirementEvidenceRegister register) {
        if (register == null || !design.sourceSha256().equals(register.sourceSha256())) return List.of();
        return register.duties().stream().filter(duty -> duty.span().matches(original)).toList();
    }

    /** Offsets on the functional rows can be replayed against this complete, unmodified revision. */
    static void sources(FunctionalDesign design, String original, List<RequirementDuty> duties,
                        Consumer<Map<String, String>> write) {
        write.accept(source(design, original));
        for (var duty : duties) {
            var row = row("duty", design, duty.span());
            row.put("id", duty.id());
            row.put("status", duty.state().name());
            row.put("kind", duty.kind().name());
            row.put("duty_origin", duty.origin().name());
            row.put("required_evidence", duty.requiredEvidence());
            row.put("actor", duty.actor());
            row.put("object", duty.object());
            row.put("condition", duty.condition());
            write.accept(row);
        }
    }

    public static Map<String, String> source(FunctionalDesign design, String original) {
        return Map.of("row_kind", "source_requirement", "source_sha256", design.sourceSha256(),
                "source_quote", original, "start_utf16", "0", "end_utf16_exclusive", Integer.toString(original.length()));
    }

    public static void write(FunctionalDesign design, Consumer<Map<String, String>> write) {
        write.accept(row("functional_design", design, null));
        for (var step : design.steps()) {
            var row = row("functional_step", design, step.source());
            row.put("id", step.id());
            // A predecessor on a step is control flow. Only transfer rows carry an object and state.
            if (step.follows() != null) row.put("from_step", step.follows());
            if (step.derivation() != null) row.put("proposal_origin", step.derivation().key());
            row.put("kind", step.kind().name());
            row.put("actor", step.actor());
            row.put("role", step.role());
            row.put("action", step.action());
            row.put("object", step.object());
            row.put("condition", step.condition());
            row.put("input_state", step.inputState());
            row.put("output_state", step.outputState());
            write.accept(row);
        }
        for (var transfer : design.transfers()) {
            var row = row("functional_transfer", design, transfer.source());
            row.put("from_step", transfer.fromStep());
            if (transfer.derivation() != null) row.put("proposal_origin", transfer.derivation().key());
            row.put("to_step", transfer.toStep());
            row.put("object", transfer.object());
            row.put("state", transfer.state());
            row.put("reference", transfer.reference());
            write.accept(row);
        }
        for (var review : design.reviewQuestions()) {
            var row = row("functional_review_question", design, review.source());
            row.put("reason", review.question());
            row.put("proposal_origin", FunctionalDesign.Origin.PATTERN.name());
            write.accept(row);
        }
        for (var question : design.gaps()) {
            var row = row("functional_gap", design, null);
            row.put("reason", question);
            write.accept(row);
        }
        for (var clarification : design.clarifications()) {
            var row = row("functional_clarification", design, clarification.source());
            row.put("reason", clarification.question());
            write.accept(row);
        }
        for (var passage : design.unassessedSources()) {
            write.accept(row("functional_unassessed_source", design, passage));
        }
    }

    private static Map<String, String> row(String type, FunctionalDesign design, SourceSpan passage) {
        var row = new LinkedHashMap<String, String>();
        row.put("row_kind", type);
        row.put("status", design.status().name());
        row.put("source_sha256", design.sourceSha256());
        if (passage != null) {
            row.put("source_quote", passage.exactText());
            row.put("start_utf16", Integer.toString(passage.start()));
            row.put("end_utf16_exclusive", Integer.toString(passage.end()));
        }
        return row;
    }
}
