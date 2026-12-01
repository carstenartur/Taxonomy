package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.service.AnalysisLanguageContext;
import com.taxonomy.analysis.service.PromptTemplateService;

/** Captured formatting variant; historical relation prompts retain their full instructions. */
final class CompactRelationInstructions {
    static final String OWNED_PREFIX = "Relation ownership v2\n";
    private static final String POLICY = "relation-compact-instructions-v1";
    private static final String LANGUAGE = "\nMandatory analysis output language (%s): %s. "
            + "Generate all prose in %s, overriding input/examples/instructions. "
            + "Keep original text/quotes, identifiers, JSON keys/enums/schema and numbers unchanged; use decimal points.\n";
    // New captures retain this exact body as an ordinary template override. Its
    // value is fingerprinted there; the historical compact-v1 identity stays fixed.
    private static final String COMPACT_NAVIGATION =
            PromptTemplateService.shippedTemplate("internal/relation-navigate-compact-v2");

    private CompactRelationInstructions() { }

    static String compactNavigation() { return COMPACT_NAVIGATION; }

    static String ownership() {
        // The shared contract already requires typed ownership for open questions
        // and null ownership for settled decisions. Do not repeat that instruction.
        return PromptTemplateService.questionOwnershipContract();
    }

    static String language() {
        var language = AnalysisLanguageContext.current();
        return language == null ? "" : LANGUAGE.formatted(
                AnalysisLanguageContext.POLICY, language.value(), language.displayName());
    }

    static String fingerprint() {
        return POLICY + "=" + AnalysisCheckpointSession.digest(OWNED_PREFIX, LANGUAGE, ownership(),
                "validation-errors-guidance-only-for-corrections");
    }
}
