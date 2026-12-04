package com.taxonomy;

import com.taxonomy.analysis.relations.RelationSearchProtocol;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.preferences.storage.GitPromptOverrideStore;
import io.github.carstenartur.jgit.storage.hibernate.HibernateRepositoryFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.security.test.context.support.WithMockUser;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
@Tag("ci-app-shard-spring-context-a")
class PromptTemplateTests {

    @Autowired
    private PromptTemplateService promptTemplateService;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private HibernateRepositoryFactory repositoryFactory;

    @Autowired
    private ObjectMapper json;

    @BeforeEach
    void resetOverrides() {
        // Clean up any overrides from previous tests
        for (String code : promptTemplateService.overrideSnapshot().keySet()) {
            promptTemplateService.resetTemplate(code);
        }
    }

    // ── Unit tests for PromptTemplateService ──────────────────────────────────

    @Test
    void defaultTemplatesAreLoaded() {
        assertThat(promptTemplateService.getAllTemplateCodes()).isNotEmpty();
        assertThat(promptTemplateService.getAllTemplateCodes()).contains("default");
    }

    @Test
    void taxonomySpecificTemplatesAreLoaded() {
        List<String> codes = promptTemplateService.getAllTemplateCodes();
        assertThat(codes).contains("BP", "BR", "CP", "CI", "CO", "CR", "IP", "IP-product", "UA");
    }

    @Test
    void analysisFingerprintsPreserveDefaultsAndIncludeRelevantOverridesOnly() {
        var baseline = promptTemplateService.analysisFingerprintTemplates(false);
        assertThat(baseline).containsKeys("default", "reformulation-node", "reformulation-node-v3")
                .doesNotContainKeys("architecture-dialogue", "architecture-focus", "mail-analysis-command",
                        "requirement-intake", "relation-sources", "relation-navigate", "relation-verify");
        var portfolio = promptTemplateService.analysisFingerprintTemplates(true);
        assertThat(portfolio).containsAllEntriesOf(baseline)
                .containsEntry("relation-prompt-policy", RelationSearchProtocol.promptPolicyFingerprint())
                .hasSize(baseline.size() + 1);

        promptTemplateService.setTemplate("requirement-intake", "Independent classification instructions");
        promptTemplateService.setTemplate("relation-verify", "Custom relation verification instructions");
        assertThat(promptTemplateService.analysisFingerprintTemplates(false)).isEqualTo(baseline);
        assertThat(promptTemplateService.analysisFingerprintTemplates(true))
                .containsAllEntriesOf(baseline)
                .containsEntry("relation-prompt-policy", RelationSearchProtocol.promptPolicyFingerprint(
                        RelationSearchProtocol.Templates.current(promptTemplateService.effectiveTemplates())))
                .containsEntry("relation-verify", "Custom relation verification instructions")
                .hasSize(portfolio.size() + 1);
    }

    @Test
    void defaultTemplateContainsPlaceholders() {
        String template = promptTemplateService.getDefaultTemplate("default");
        assertThat(template).contains("{{BUSINESS_TEXT}}");
        assertThat(template).contains("{{NODE_LIST}}");
        assertThat(template).contains("{{PARENT_SCORE}}");
        assertThat(template).contains("{{EXPECTED_KEYS}}");
    }

    @Test
    void taxonomySpecificTemplateContainsPlaceholders() {
        String bpTemplate = promptTemplateService.getDefaultTemplate("BP");
        assertThat(bpTemplate).contains("{{BUSINESS_TEXT}}");
        assertThat(bpTemplate).contains("{{NODE_LIST}}");
        assertThat(bpTemplate).contains("{{TAXONOMY_NAME}}");
        assertThat(bpTemplate).contains("{{PARENT_SCORE}}");
        assertThat(bpTemplate).contains("{{EXPECTED_KEYS}}");
    }

    @Test
    void renderPromptReplacesAllPlaceholders() {
        String rendered = promptTemplateService.renderPrompt("default", "test business text", "C1: Capability", 75, "C1, C2");
        assertThat(rendered).contains("test business text");
        assertThat(rendered).contains("C1: Capability");
        assertThat(rendered).contains("75");
        assertThat(rendered).contains("C1, C2");
        assertThat(rendered).doesNotContain("{{BUSINESS_TEXT}}");
        assertThat(rendered).doesNotContain("{{NODE_LIST}}");
        assertThat(rendered).doesNotContain("{{PARENT_SCORE}}");
        assertThat(rendered).doesNotContain("{{EXPECTED_KEYS}}");
    }

    @Test
    void renderPromptDefaultOverloadUsesHundred() {
        String rendered = promptTemplateService.renderPrompt("default", "test text", "C1: Node");
        assertThat(rendered).doesNotContain("{{PARENT_SCORE}}");
        // The default overload should use 100 as the parent score
        // Verify by checking with the 4-arg variant that produces the same result
        String renderedExplicit = promptTemplateService.renderPrompt("default", "test text", "C1: Node", 100);
        assertThat(rendered).isEqualTo(renderedExplicit);
    }

    @Test
    void renderPromptSubstitutesExpectedKeys() {
        String rendered = promptTemplateService.renderPrompt("BP", "test text", "BP-1000: Process", 100, "BP-1000, BP-2000, BP-3000");
        assertThat(rendered).contains("BP-1000, BP-2000, BP-3000");
        assertThat(rendered).doesNotContain("{{EXPECTED_KEYS}}");
    }

    @Test
    void renderPromptForTaxonomyReplacesTaxonomyName() {
        String rendered = promptTemplateService.renderPrompt("BP", "test text", "BP1: Process");
        assertThat(rendered).doesNotContain("{{TAXONOMY_NAME}}");
        assertThat(rendered).contains("Business Processes");
    }

    @Test
    void overrideReplacesDefaultTemplate() {
        String customTemplate = "Custom prompt for {{BUSINESS_TEXT}} with {{NODE_LIST}}";
        promptTemplateService.setTemplate("BP", customTemplate);

        assertThat(promptTemplateService.isOverridden("BP")).isTrue();
        assertThat(promptTemplateService.getTemplate("BP")).isEqualTo(customTemplate);
    }

    @Test
    void getDefaultTemplateIgnoresOverride() {
        String originalDefault = promptTemplateService.getDefaultTemplate("BP");
        promptTemplateService.setTemplate("BP", "override text");

        assertThat(promptTemplateService.getDefaultTemplate("BP")).isEqualTo(originalDefault);
    }

    @Test
    void resetTemplateRemovesOverride() {
        promptTemplateService.setTemplate("BP", "override text");
        assertThat(promptTemplateService.isOverridden("BP")).isTrue();

        promptTemplateService.resetTemplate("BP");
        assertThat(promptTemplateService.isOverridden("BP")).isFalse();
        assertThat(promptTemplateService.getTemplate("BP")).isEqualTo(
                promptTemplateService.getDefaultTemplate("BP"));
    }

    @Test
    void unknownCodeFallsBackToDefault() {
        String fallback = promptTemplateService.getDefaultTemplate("UNKNOWN_CODE");
        String explicitDefault = promptTemplateService.getDefaultTemplate("default");
        assertThat(fallback).isEqualTo(explicitDefault);
    }

    @Test
    void getTaxonomyNameReturnsHumanReadableName() {
        assertThat(promptTemplateService.getTaxonomyName("BP")).isEqualTo("Business Processes");
        assertThat(promptTemplateService.getTaxonomyName("CP")).isEqualTo("Capabilities");
        assertThat(promptTemplateService.getTaxonomyName("UNKNOWN")).isEqualTo("UNKNOWN");
    }

    // ── Integration tests for REST endpoints ──────────────────────────────────

    @Test
    void getPromptsReturnsAllTemplates() throws Exception {
        mockMvc.perform(get("/api/prompts").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.greaterThan(0)));
    }

    @Test
    void getPromptsResponseContainsRequiredFields() throws Exception {
        mockMvc.perform(get("/api/prompts").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").exists())
                .andExpect(jsonPath("$[0].name").exists())
                .andExpect(jsonPath("$[0].template").exists())
                .andExpect(jsonPath("$[0].overridden").isBoolean());
    }

    @Test
    void getPromptByCodeReturnsSingleTemplate() throws Exception {
        mockMvc.perform(get("/api/prompts/BP").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("BP"))
                .andExpect(jsonPath("$.template").exists())
                .andExpect(jsonPath("$.defaultTemplate").exists())
                .andExpect(jsonPath("$.overridden").value(false));
    }

    @Test
    void putPromptSavesOverride() throws Exception {
        mockMvc.perform(put("/api/prompts/BP")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"template\": \"Custom BP prompt for {{BUSINESS_TEXT}}\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overridden").value(true));

        // Verify override is stored
        mockMvc.perform(get("/api/prompts/BP").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overridden").value(true))
                .andExpect(jsonPath("$.template").value("Custom BP prompt for {{BUSINESS_TEXT}}"));

        // Clean up
        promptTemplateService.resetTemplate("BP");
    }

    @Test
    void putPromptReturnsBadRequestWhenTemplateIsMissingOrBlank() throws Exception {
        mockMvc.perform(put("/api/prompts/BP")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/prompts/requirement-intake")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"template\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deletePromptResetsToDefault() throws Exception {
        // First set an override
        promptTemplateService.setTemplate("BP", "override");
        assertThat(promptTemplateService.isOverridden("BP")).isTrue();

        // Then delete (reset)
        mockMvc.perform(delete("/api/prompts/BP").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overridden").value(false));

        assertThat(promptTemplateService.isOverridden("BP")).isFalse();
    }

    @Test
    void editorOverrideIsVisibleToIndependentDatabaseBackedNodesAndCanBeReset() throws Exception {
        String customCode = "department-routing";
        try (var peer = new GitPromptOverrideStore(repositoryFactory, json)) {
            assertThat(peer.snapshot()).doesNotContainKey(customCode);
            mockMvc.perform(put("/api/prompts/{code}", customCode).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"template\":\"Saved on a different node\"}"))
                    .andExpect(status().isOk());
            assertThat(peer.snapshot()).containsEntry(customCode, "Saved on a different node");
            assertThat(promptTemplateService.getAllTemplateCodes()).contains(customCode);
        }
        try (var reopened = new GitPromptOverrideStore(repositoryFactory, json)) {
            assertThat(reopened.snapshot()).containsEntry(customCode, "Saved on a different node");
            reopened.reset(customCode);
        }
        assertThat(promptTemplateService.isOverridden(customCode)).isFalse();
    }

    @Test
    void historicalPromptDefaultsRemainReadableOutsideTheEditor() throws Exception {
        assertThat(promptTemplateService.getAllTemplateCodes()).contains("reformulation-node", "reformulation-node-v3",
                "reformulation-reconcile-v2", "reformulation-reconcile");
        assertThat(promptTemplateService.getDefaultTemplate("reformulation-node"))
                .isEqualTo(PromptTemplateService.shippedTemplate("reformulation-node"));
        mockMvc.perform(get("/api/prompts")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.code=='reformulation-node-v4')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.code=='reformulation-reconcile-v4')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.code=='requirement-intake')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.code=='reformulation-node-v3')]").isEmpty())
                .andExpect(jsonPath("$[?(@.code=='reformulation-reconcile')]").isEmpty())
                .andExpect(jsonPath("$[?(@.code=='reformulation-node')]").isEmpty())
                .andExpect(jsonPath("$[?(@.code=='reformulation-reconcile-v2')]").isEmpty());
        mockMvc.perform(get("/api/prompts/reformulation-node"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.editable").value(false));
        mockMvc.perform(put("/api/prompts/reformulation-node").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"template\":\"Unsupported historical edit\"}"))
                .andExpect(status().isBadRequest());
    }

    // ── Tests for new prompt categories and templates ──────────────────────────

    @Test
    void extractionPromptTemplateLoaded() {
        String template = promptTemplateService.getTemplate("extract-default");
        assertThat(template).contains("{{DOCUMENT_TEXT}}");
        assertThat(template).doesNotContain("{{NODE_LIST}}");
    }

    @Test
    void extractionRegulationPromptTemplateLoaded() {
        String template = promptTemplateService.getTemplate("extract-regulation");
        assertThat(template).contains("{{DOCUMENT_TEXT}}");
        assertThat(template).doesNotContain("{{NODE_LIST}}");
    }

    @Test
    void regulationMappingPromptTemplateLoaded() {
        String template = promptTemplateService.getTemplate("reg-map-default");
        assertThat(template).contains("{{DOCUMENT_TEXT}}");
        assertThat(template).contains("{{NODE_LIST}}");
    }

    @Test
    void renderExtractionPromptSubstitutesPlaceholders() {
        String rendered = promptTemplateService.renderExtractionPrompt(
                "extract-default", "§ 4: Die Behörde muss...");
        assertThat(rendered).contains("§ 4: Die Behörde muss...");
        assertThat(rendered).doesNotContain("{{DOCUMENT_TEXT}}");
    }

    @Test
    void renderRegulationMappingPromptSubstitutesAll() {
        String rendered = promptTemplateService.renderRegulationMappingPrompt(
                "reg-map-default", "§ 4: Die Behörde muss...", "CP-1023: Capabilities");
        assertThat(rendered).contains("§ 4: Die Behörde muss...");
        assertThat(rendered).contains("CP-1023: Capabilities");
        assertThat(rendered).doesNotContain("{{DOCUMENT_TEXT}}");
        assertThat(rendered).doesNotContain("{{NODE_LIST}}");
    }

    @Test
    void categorizeCodeReturnsCorrectCategory() {
        assertThat(promptTemplateService.categorizeCode("BP"))
                .isEqualTo(PromptTemplateService.PromptCategory.SCORING);
        assertThat(promptTemplateService.categorizeCode("extract-default"))
                .isEqualTo(PromptTemplateService.PromptCategory.EXTRACTION);
        assertThat(promptTemplateService.categorizeCode("extract-regulation"))
                .isEqualTo(PromptTemplateService.PromptCategory.EXTRACTION);
        assertThat(promptTemplateService.categorizeCode("reg-map-default"))
                .isEqualTo(PromptTemplateService.PromptCategory.REGULATION_MAPPING);
        assertThat(promptTemplateService.categorizeCode("justify-leaf"))
                .isEqualTo(PromptTemplateService.PromptCategory.JUSTIFICATION);
    }

    @Test
    void getTemplateCodesByCategoryReturnsCorrectCodes() {
        List<String> scoringCodes = promptTemplateService.getTemplateCodesByCategory(
                PromptTemplateService.PromptCategory.SCORING);
        assertThat(scoringCodes).contains("BP", "CP", "default");
        assertThat(scoringCodes).doesNotContain("extract-default", "reg-map-default");

        List<String> extractionCodes = promptTemplateService.getTemplateCodesByCategory(
                PromptTemplateService.PromptCategory.EXTRACTION);
        assertThat(extractionCodes).contains("extract-default", "extract-regulation");
        assertThat(extractionCodes).doesNotContain("BP", "reg-map-default");

        List<String> mappingCodes = promptTemplateService.getTemplateCodesByCategory(
                PromptTemplateService.PromptCategory.REGULATION_MAPPING);
        assertThat(mappingCodes).contains("reg-map-default");
    }

    @Test
    void getTaxonomyNameReturnsNamesForNewPrompts() {
        assertThat(promptTemplateService.getTaxonomyName("extract-default"))
                .isEqualTo("Document Extraction (General)");
        assertThat(promptTemplateService.getTaxonomyName("extract-regulation"))
                .isEqualTo("Document Extraction (Regulations)");
        assertThat(promptTemplateService.getTaxonomyName("reg-map-default"))
                .contains("Architecture Mapping");
    }

    @Test
    void getPromptsByCategoryEndpointReturnsCategorized() throws Exception {
        mockMvc.perform(get("/api/prompts/categories").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.SCORING").isArray())
                .andExpect(jsonPath("$.EXTRACTION").isArray())
                .andExpect(jsonPath("$.REGULATION_MAPPING").isArray())
                .andExpect(jsonPath("$.JUSTIFICATION").isArray());
    }
    @Test
    void productPromptUsesIndependentScoringContract() {
        String rendered = promptTemplateService.renderProductPrompt(
                "Need a shared situation report",
                "IP-1: Product one\nIP-2: Product two",
                "IP-1, IP-2",
                50);

        assertThat(rendered).contains("MUST NOT").contains("sum to any total");
        assertThat(rendered).contains("IP-1, IP-2");
        assertThat(rendered).contains("50");
        assertThat(rendered).doesNotContain("{{MIN_SCORE}}", "{{EXPECTED_KEYS}}");
    }

}
