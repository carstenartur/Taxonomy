package com.taxonomy.export;

import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.identity.StableIdentityHash;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Two fixed, offline companion files, outside the native models and their identity domains. */
public final class FunctionalExchange {
    public enum Target { ARCHIMATE, VISIO }
    private static final String GUIDE = "index.html";
    private static final String EDITABLE = "functional-design.taxdsl";

    private final String guide;
    private final String editable;
    private final Map<String, Object> metadata;

    private FunctionalExchange(String guide, String editable, FunctionalDesign design) {
        this.guide = guide;
        this.editable = editable;
        this.metadata = Map.of("sourceSha256", design.sourceSha256(), "status", design.status().name(),
                "steps", design.steps().size(), "transfers", design.transfers().size(), "gaps", design.gaps().size(),
                "reviewQuestions", design.reviewQuestions().size(), "unassessedSources", design.unassessedSources().size(),
                "files", Map.of(GUIDE, StableIdentityHash.sha256(guide), EDITABLE, StableIdentityHash.sha256(editable)));
    }

    public static boolean available(FunctionalDesign design, String original) {
        return design != null && !design.steps().isEmpty() && design.matches(original);
    }

    public static FunctionalExchange create(Target target, String dsl, FunctionalDesign design, String original,
            RequirementEvidenceRegister register, String key, String title, String snapshot, boolean replay, Locale language) {
        if (!available(design, original) || dsl == null || dsl.isBlank()) throw new IllegalArgumentException("Unbound design");
        String html = new FunctionalReviewHtml("de".equals(language.getLanguage()))
                .render(target, design, original, register, key, title, snapshot, replay);
        return new FunctionalExchange(html, dsl, design);
    }

    public Map<String, Object> manifest() { return metadata; }

    public void writeTo(ZipOutputStream zip) throws IOException {
        write(zip, GUIDE, guide);
        write(zip, EDITABLE, editable);
    }

    private static void write(ZipOutputStream zip, String name, String text) throws IOException {
        var entry = new ZipEntry(name);
        entry.setTimeLocal(LocalDateTime.of(1980, 1, 2, 0, 0));
        zip.putNextEntry(entry);
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
