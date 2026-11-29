package com.taxonomy.analysis.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import com.taxonomy.dto.AnalysisReasonLength;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AnalysisReasonLengthPromptTest {
    @Test
    void categoryPolicyAllowsAJustifiedStopAtTheSupportedParent() {
        var prompts = new PromptTemplateService();
        prompts.loadDefaults();
        String prompt = prompts.renderPrompt("BR", "Provide a public information service.",
                "BR-1223: Civil Governance Roles - Establish local institutions and the rule of law.\n", 55, "BR-1223");
        assertTrue(prompt.contains("no offered child has a supported match"));
        assertTrue(prompt.contains("explicit zero for every offered child"));
        assertTrue(prompt.contains("parent assessment remains valid"));
        assertTrue(prompt.contains("not a confidence or implementation-coverage percentage"));
    }

    @Test
    void defaultReasonPolicyReachesEveryScoringTemplateIncludingOverrides() {
        var prompts = new PromptTemplateService();
        prompts.setTemplate("BP", "Legacy short text: {{BUSINESS_TEXT}} {{NODE_LIST}} {{EXPECTED_KEYS}}");
        prompts.setTemplate("root-relevance", "Root: {{BUSINESS_TEXT}} {{NODE_LIST}} {{EXPECTED_KEYS}}");
        prompts.setTemplate("IP-product", "Product: {{BUSINESS_TEXT}} {{NODE_LIST}} {{EXPECTED_KEYS}}");

        for (String prompt : List.of(
                prompts.renderPrompt("BP", "Authored requirement", "Nodes", 0.5, "BP"),
                prompts.renderRootPrompt("BP", "Authored requirement", "Nodes"),
                prompts.renderProductPrompt("Authored requirement", "Nodes", "IP", 50))) {
            assertTrue(prompt.contains("Mandatory decision reason policy (reason-length-v1): standard"), prompt);
            assertTrue(prompt.contains("1–2 sentences"), prompt);
            assertTrue(prompt.contains("supplied requirement and catalogue evidence"), prompt);
            assertTrue(prompt.contains("0.5 means 0.5%"), "Reason length must preserve the numeric contract");
        }
    }

    @Test
    void rootExclusionChecksResponsibilitiesInTheWholeSourceEvenWithAnEditedTemplate() {
        var prompts = new PromptTemplateService();
        prompts.loadDefaults();
        String requirement = "A portal displays safety notices. The operator prepares notices. "
                + "A separate authority approves publication. Subscribers receive the notice.";
        String policy = PromptTemplateService.rootRelevanceContract();
        assertTrue(policy.contains("assigned responsibility for decisions, operation or publication"));
        assertTrue(policy.contains("Receiving an output alone does not assign a duty"));
        assertTrue(policy.contains("requested functions and any stated division of responsibility"));
        assertFalse(policy.contains("BR"), "A responsibility clause can matter to any offered domain");

        String custom = "Edited: {{BUSINESS_TEXT}} / {{EXPECTED_KEYS}} / {{NODE_LIST}}";
        for (String domain : List.of("BR", "IP")) {
            String prompt = prompts.renderRootPrompt(domain, requirement, "Original catalogue text");
            assertTrue(prompt.contains(requirement));
            assertTrue(prompt.contains(policy));
        }
        prompts.setTemplate("root-relevance", custom);
        String prompt = prompts.renderRootPrompt("BR", requirement, "Original catalogue text");
        assertTrue(prompt.startsWith("Edited: " + requirement + " / BR / Original catalogue text"));
        assertTrue(prompt.contains(policy));
        assertEquals(custom, prompts.getTemplate("root-relevance"));
        assertEquals(policy, prompts.analysisFingerprintTemplates(true).get(PromptTemplateService.ROOT_RELEVANCE_POLICY));
        assertFalse(prompts.renderPrompt("BR", requirement, "Child catalogue text", 70, "BR-1").contains(policy));
    }

    @ParameterizedTest
    @EnumSource(AnalysisReasonLength.class)
    void capturedModeControlsRootCategoryProductAndLeafReasons(AnalysisReasonLength mode) {
        var prompts = new PromptTemplateService();
        prompts.loadDefaults();
        prompts.setTemplate("justify-leaf", "CUSTOM LEAF {{BUSINESS_TEXT}} {{LEAF_CODE}}");
        String expected = switch (mode) {
            case SHORT -> "one concise sentence";
            case STANDARD -> "1–2 sentences";
            case DETAILED -> "3–5 substantive sentences";
        };
        try (var ignored = AnalysisReasonContext.open(mode)) {
            for (String prompt : List.of(
                    prompts.renderPrompt("BP", "Requirement {{NODE_LIST}} $1", "Nodes", 0.5, "BP"),
                    prompts.renderRootPrompt("BP", "Requirement", "Nodes"),
                    prompts.renderProductPrompt("Requirement", "Nodes", "IP", 50),
                    prompts.renderLeafJustificationPrompt("Requirement", "BP", "Path", "References"))) {
                assertTrue(prompt.contains("reason-length-v1): " + mode.value()), prompt);
                assertTrue(prompt.contains(expected), prompt);
                assertTrue(prompt.contains("do not invent facts"), prompt);
                if (mode == AnalysisReasonLength.DETAILED) {
                    assertTrue(prompt.contains("at most 100 words"));
                    assertTrue(prompt.contains("requirement facts"));
                    assertTrue(prompt.contains("justify the assigned weight or suitability"));
                    assertTrue(prompt.contains("uncertainty only when the supplied evidence supports it"));
                }
            }
            assertTrue(prompts.renderLeafJustificationPrompt("Requirement", "BP", "Path", "References")
                    .startsWith("CUSTOM LEAF Requirement BP"));
            assertTrue(prompts.renderPrompt("BP", "Requirement {{NODE_LIST}} $1", "Nodes", 0.5, "BP")
                    .contains("Requirement {{NODE_LIST}} $1"), "User input remains literal data");
        }
        assertNull(AnalysisReasonContext.current());
    }

    @Test
    void independentScopesRestoreTheOriginalPolicyAfterFailure() {
        try (var outer = AnalysisReasonContext.open(AnalysisReasonLength.SHORT)) {
            assertThrows(IllegalArgumentException.class, () -> {
                try (var inner = AnalysisReasonContext.open(AnalysisReasonLength.DETAILED)) {
                    assertEquals(AnalysisReasonLength.DETAILED, AnalysisReasonContext.current());
                    throw new IllegalArgumentException("authored failure");
                }
            });
            assertEquals(AnalysisReasonLength.SHORT, AnalysisReasonContext.current());
        }
        assertNull(AnalysisReasonContext.current());
    }
    @ParameterizedTest
    @EnumSource(com.taxonomy.dto.AnalysisLanguage.class)
    void frozenLanguageGovernsEveryScoringAndLeafPromptWithoutChangingSourceData(com.taxonomy.dto.AnalysisLanguage language) {
        var prompts = new PromptTemplateService(); prompts.loadDefaults();
        String source = "Keep Originaltext {{NODE_LIST}} $1 CP-10.5 unverändert.";
        try (var ignored = AnalysisLanguageContext.open(language)) {
            for (String prompt : List.of(
                    prompts.renderPrompt("BP", source, "Nodes", 0.5, "BP"),
                    prompts.renderRootPrompt("BP", source, "Nodes"),
                    prompts.renderProductPrompt(source, "Nodes", "IP", 50),
                    prompts.renderLeafJustificationPrompt(source, "BP", "Path", "References"))) {
                assertTrue(prompt.contains("analysis-language-v1): " + language.value()), prompt);
                assertTrue(prompt.contains("Write all generated natural-language fields in " + language.displayName()), prompt);
                assertTrue(prompt.contains("questions and reformulated wording"));
                assertTrue(prompt.contains("Preserve original requirement text, exact quotations, catalogue IDs"));
                assertTrue(prompt.contains("decimal points"));
                assertTrue(prompt.contains(source), "The requirement remains exact input data");
            }
            assertEquals(language, AnalysisLanguageContext.resolve(null, java.util.Locale.FRENCH));
        }
        assertNull(AnalysisLanguageContext.current());
    }

    @Test
    void nestedLegacyLanguageScopeRetainsAbsenceAndRestoresAfterFailure() {
        try (var outer = AnalysisLanguageContext.open(com.taxonomy.dto.AnalysisLanguage.GERMAN)) {
            assertThrows(IllegalArgumentException.class, () -> {
                try (var legacy = AnalysisLanguageContext.open(null)) {
                    assertNull(AnalysisLanguageContext.resolve(null, java.util.Locale.ENGLISH));
                    assertEquals("", AnalysisLanguageContext.promptContract());
                    throw new IllegalArgumentException("failure");
                }
            });
            assertEquals(com.taxonomy.dto.AnalysisLanguage.GERMAN, AnalysisLanguageContext.current());
        }
        assertNull(AnalysisLanguageContext.current());
    }

}
