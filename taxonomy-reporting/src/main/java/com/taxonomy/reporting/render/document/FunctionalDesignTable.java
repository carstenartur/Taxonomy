package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.FunctionalDesign;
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
            "reference", "source_quote", "start_utf16", "end_utf16_exclusive", "reason", "source_sha256");

    public static void write(FunctionalDesign design, Consumer<Map<String, String>> write) {
        write.accept(row("functional_design", design, null));
        for (var step : design.steps()) {
            var row = row("functional_step", design, step.source());
            row.put("id", step.id());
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
            row.put("to_step", transfer.toStep());
            row.put("object", transfer.object());
            row.put("state", transfer.state());
            row.put("reference", transfer.reference());
            write.accept(row);
        }
        for (var question : design.gaps()) {
            var row = row("functional_gap", design, null);
            row.put("reason", question);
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
