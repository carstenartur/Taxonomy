package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.ArchitectureGuidance;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/** Dedicated row kinds keep structural observations separate from actual inventory relationships. */
public final class GuidanceTable {
    private GuidanceTable() {}

    public static final List<String> COLUMNS = List.of("row_kind", "profile_id", "profile_edition", "profile_sha256",
            "evaluator_version", "input_sha256", "catalogue_fingerprint", "id", "status", "view_scope", "section",
            "page", "view_title", "missing", "unmapped", "witnesses", "catalogue_from", "relation", "catalogue_to", "relation_origin",
            "reason", "reference_title", "reference_edition", "reference_url", "reference_sha256");

    public static void write(ArchitectureGuidance saved, Consumer<Map<String, String>> output) {
        if (saved == null) return;
        var source = Map.of("profile_id", saved.profileId(), "profile_edition", saved.edition(),
                "profile_sha256", saved.profileSha256(), "evaluator_version", saved.evaluatorVersion(),
                "input_sha256", saved.inputSha256(), "catalogue_fingerprint", Objects.toString(saved.catalogueFingerprint(), ""));
        Consumer<Map<String, String>> emit = values -> {
            var row = new LinkedHashMap<>(source);
            row.putAll(values);
            output.accept(row);
        };
        emit.accept(Map.of("row_kind", "guidance", "status", "STRUCTURAL_REVIEW_ONLY"));
        for (var f : saved.findings()) {
            emit.accept(Map.of("row_kind", "guidance_view", "id", f.viewId(), "status", f.status(), "view_scope", f.scope(),
                    "section", f.section(), "page", Integer.toString(f.page()), "view_title", f.title(), "missing", String.join(" | ", f.missing()),
                    "unmapped", String.join(" | ", f.unmapped()), "witnesses", String.join(" | ", f.witnesses())));
        }
        for (var t : saved.traces()) {
            emit.accept(Map.of("row_kind", "guidance_trace", "catalogue_from", t.source(), "relation", t.relation(),
                    "catalogue_to", t.target(), "relation_origin", t.origin(), "status", t.status(), "reason", t.basis()));
        }
        for (var p : saved.publications()) {
            emit.accept(Map.of("row_kind", "guidance_reference", "id", p.id(), "reference_title", p.title(),
                    "reference_edition", p.edition(), "reference_url", p.url(),
                    "reference_sha256", Objects.toString(p.sha256(), "")));
        }
        for (var ref : saved.references()) {
            emit.accept(Map.of("row_kind", "guidance_citation", "id", ref.owner(), "reference_title", ref.publication(),
                    "section", ref.section(), "page", ref.pages(), "status", ref.status(), "reason", ref.hint()));
        }
        for (String id : saved.suggestedFragments())
            emit.accept(Map.of("row_kind", "guidance_fragment", "id", id, "status", "PROPOSED"));
    }
}
