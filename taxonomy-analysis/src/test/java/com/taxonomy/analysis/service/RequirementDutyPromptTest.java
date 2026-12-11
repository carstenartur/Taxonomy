package com.taxonomy.analysis.service;

import com.taxonomy.analysis.assessment.AssessmentSourceSpans;
import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementDutyHints;
import org.junit.jupiter.api.Test;

import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class RequirementDutyPromptTest {
    @Test void rootsChildrenAndProductsReceiveTheSameIndexedActionsWithoutChangingAcceptedEvidence() {
        String source = "Die Behörde muss recherchieren und bei Bedarf auf Unterlagen zugreifen können.";
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        AssessmentSourceSpans.bind(source, LocalEmbeddingService.analysisQuery(source)).run(() -> {
            var offer = AssessmentSourceSpans.offer(source);
            String guide = AssessmentSourceSpans.prompt(source);
            assertThat(guide).contains("[1,4] action=recherchieren", "[6,12] action=zugreifen condition cue=[6,7]");
            assertThat(AssessmentSourceSpans.offer(source)).isSameAs(offer);
            assertThat(AssessmentSourceSpans.prompt(source)).isSameAs(guide);
            assertThat(RequirementDutyHints.analyze(source)).isSameAs(RequirementDutyHints.analyze(source));
            for (String prompt : new String[]{templates.renderRootPrompt("UA", source, "UA: Applications"),
                    templates.renderPrompt("UA", source, "UA-1: Activity", 60, "UA-1"),
                    templates.renderProductPrompt(source, "IP-1: Product", "IP-1", 5)}) {
                assertThat(prompt).contains(source, guide, "A named application category needs");
            }
            var claim = offer.claim(Map.of("sourceId", offer.selectionId(), "quote", "S1", "condition", "[6,7]"),
                    RequirementDuty.Kind.FUNCTION, "Test the conditional retrieval.");
            assertThat(claim.quote()).isEqualTo(source);
            assertThat(claim.condition()).isEqualTo("bei Bedarf");
        });
    }

    @Test void publicPromptEntryPointsAlsoBuildShortSourceGuidesOutsideATraversal() {
        String source = "Users must submit jobs and retrieve their status.";
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        assertThat(templates.renderRootPrompt("UA", source, "Applications")).contains(source, "action=submit", "action=retrieve");
        assertThat(templates.renderPrompt("UA", source, "Activity", 50, "UA-1")).contains(source, "action=submit", "action=retrieve");
    }

    @Test void anaphoraReferencesOnlyOriginalContextAndLongInputRemainsVerbatim() {
        String source = "Users must retain records. These records must never be deleted.";
        assertThat(AssessmentSourceSpans.prompt(source)).contains("action=deleted", "negation cue=[9,9]", "read with [1,5]");
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        String longSource = "Ein umfangreicher Originaltext. ".repeat(250);
        assertThat(templates.renderRootPrompt("BP", longSource, "BP")).contains(longSource).doesNotContain("Possible actions (token ranges");
    }

    @Test void outputLanguagePreservesSourceBoundDutyFieldsIncludingConditions() {
        String source = "Das Amt muss bei Bedarf die Akte freigeben.";
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        try (var language = AnalysisLanguageContext.open(com.taxonomy.dto.AnalysisLanguage.ENGLISH)) {
            assertThat(templates.renderPrompt("BP", source, "BP-1: Release records", 100, "BP-1"))
                    .contains("duty.quote, duty.actor, duty.object and duty.condition", "must never be translated", source);
        }
    }

    @Test void candidateJustificationRemainsCriticalWithDefaultFallbackAndOldOverrides() {
        for (boolean defaults : new boolean[]{true, false}) {
            var templates = new PromptTemplateService();
            if (defaults) templates.loadDefaults();
            assertThat(templates.renderLeafJustificationPrompt("Original", "CP-1", "CP-1 [not assessed]", "none"))
                    .contains("candidate, not an accepted decision", "Do not invent a score or treat it as zero");
            templates.setTemplate("justify-leaf", "Explain why {{LEAF_CODE}} was chosen. {{PATH_DESCRIPTION}}");
            assertThat(templates.renderLeafJustificationPrompt("Original", "CP-1", "CP-1 [not assessed]", "none"))
                    .contains("Do not assert that a candidate was selected", "supported contributions, exclusions and missing facts");
        }
    }
}
