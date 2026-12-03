package com.taxonomy;

import com.taxonomy.testsupport.WithLocalTestUser;
import com.taxonomy.support.AnalysisCatalogueSourceFixture;
import com.taxonomy.analysis.service.AnalysisMemoryGuard;
import com.taxonomy.dto.TaxonomyNodeDto;
import com.taxonomy.catalog.service.SearchService;
import com.taxonomy.catalog.service.TaxonomyService;
import org.mockito.MockedStatic;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.core.env.Environment;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mockStatic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.security.test.context.support.WithUserDetails;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:hsqldb:mem:taxonomy-application-contract",
    "gemini.api.key=",
    "openai.api.key=",
    "deepseek.api.key=",
    "qwen.api.key=",
    "llama.api.key=",
    "mistral.api.key=",
    "embedding.enabled=false"
})
@WithLocalTestUser(roles = {"USER", "ARCHITECT", "ADMIN"})
@Tag("ci-app-shard-spring-context-b")
class TaxonomyApplicationTests implements AnalysisCatalogueSourceFixture {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TaxonomyService taxonomyService;

    @Autowired
    private SearchService searchService;

    @Autowired
    private Environment environment;

    @Test
    void contextLoads() {
        assertThat(taxonomyService).isNotNull();
    }

    @Test
    void standardRuntimeDoesNotTrustForwardedPrefix() throws Exception {
        assertThat(environment.getProperty("server.request.header.forwarded.use-prefix", Boolean.class, false))
                .as("Forwarded prefix support belongs to the Kubernetes ingress profile")
                .isFalse();
        mockMvc.perform(get("/").param("lang", "en")
                        .header("X-Forwarded-Prefix", "/untrusted-prefix")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "untrusted.example.test"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/?lang=en#help/DATABASE_SETUP\"")))
                .andExpect(content().string(containsString("src=\"/js/shared/taxonomy-database-setup.js\"")));
    }

    @Test
    void taxonomyHasEightRoots() {
        List<TaxonomyNodeDto> tree = taxonomyService.getFullTree();
        assertThat(tree).hasSize(8);
    }

    @Test
    void rootCodesMatchExcelSheets() {
        List<TaxonomyNodeDto> tree = taxonomyService.getFullTree();
        List<String> codes = tree.stream().map(TaxonomyNodeDto::getCode).toList();
        assertThat(codes).containsExactlyInAnyOrder("BP", "BR", "CP", "CI", "CO", "CR", "IP", "UA");
    }

    @Test
    void apiTaxonomyEndpointReturnsJson() throws Exception {
        mockMvc.perform(get("/api/taxonomy").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(8));
    }

    @Test
    void apiTaxonomyRootNodesHaveChildren() throws Exception {
        mockMvc.perform(get("/api/taxonomy").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].children").isArray())
                .andExpect(jsonPath("$[0].children.length()").value(org.hamcrest.Matchers.greaterThan(0)));
    }

    @Test
    void analyzeEndpointReturnsBadRequestForEmptyText() throws Exception {
        mockMvc.perform(post("/api/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessText\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void analyzeEndpointReturnsResultForValidText() throws Exception {
        // Gemini API key will be empty in CI, so scores default to 0 — but structure is correct
        try (MockedStatic<AnalysisMemoryGuard> memory = mockStatic(AnalysisMemoryGuard.class)) {
            memory.when(AnalysisMemoryGuard::heapSample)
                    .thenReturn(new AnalysisMemoryGuard.Sample(256L * 1024 * 1024, 1024L * 1024 * 1024));
            mockMvc.perform(post("/api/analyze")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"businessText\":\"Manage satellite communications for deployed forces\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.scores").exists())
                    .andExpect(jsonPath("$.tree").isArray())
                    .andExpect(jsonPath("$.tree.length()").value(8))
                    .andExpect(jsonPath("$.status").exists())
                    .andExpect(jsonPath("$.warnings", org.hamcrest.Matchers.not(
                            org.hamcrest.Matchers.hasItem(
                                    org.hamcrest.Matchers.containsString("MEMORY_PRESSURE")))));
        }
    }

    @Test
    void analyzeEndpointReturnsPartialResultUnderEmergencyMemoryPressure() throws Exception {
        try (MockedStatic<AnalysisMemoryGuard> memory = mockStatic(AnalysisMemoryGuard.class)) {
            memory.when(AnalysisMemoryGuard::heapSample)
                    .thenReturn(new AnalysisMemoryGuard.Sample(99L * 1024 * 1024, 100L * 1024 * 1024));
            mockMvc.perform(post("/api/analyze")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"businessText\":\"Manage satellite communications for deployed forces\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PARTIAL"))
                    .andExpect(jsonPath("$.tree").isArray())
                    .andExpect(jsonPath("$.tree.length()").value(0))
                    .andExpect(jsonPath("$.errorMessage", org.hamcrest.Matchers.containsString("MEMORY_PRESSURE")))
                    .andExpect(jsonPath("$.warnings", org.hamcrest.Matchers.hasItem(
                            org.hamcrest.Matchers.containsString("MEMORY_PRESSURE"))));
        }
    }

    @Test
    void analyzeEndpointReturnsStatusWarningsAndErrorMessageFields() throws Exception {
        mockMvc.perform(post("/api/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessText\":\"Provide secure voice communications\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").exists())
                .andExpect(jsonPath("$.warnings").isArray())
                .andExpect(jsonPath("$.scores").exists())
                .andExpect(jsonPath("$.tree").isArray());
    }

    @Test
    void aiStatusEndpointReturnsJson() throws Exception {
        mockMvc.perform(get("/api/ai-status").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.level").isString())
                .andExpect(jsonPath("$.available").isBoolean())
                .andExpect(jsonPath("$.limited").isBoolean())
                .andExpect(jsonPath("$.availableProviders").isArray());
    }

    @Test
    void aiStatusEndpointReturnsUnavailableWhenNoKeyConfigured() throws Exception {
        // In CI / test environment no API key is set and embedding is disabled,
        // so the level should be UNAVAILABLE and available should be false
        mockMvc.perform(get("/api/ai-status").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.limited").value(false))
                .andExpect(jsonPath("$.provider", org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.availableProviders").isArray())
                .andExpect(jsonPath("$.availableProviders[0]").value("LOCAL_ONNX"));
    }

    @Test
    void analyzeEndpointAcceptsProviderField() throws Exception {
        // The configured provider is accepted. This fixture disables its model, so no nodes can be scored.
        mockMvc.perform(post("/api/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessText\":\"Manage library email\",\"provider\":\"LOCAL_ONNX\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.scores").isEmpty())
                .andExpect(jsonPath("$.warnings", org.hamcrest.Matchers.hasItem(
                        org.hamcrest.Matchers.containsString("LOCAL_ONNX embedding model is not available"))));
    }

    @Test
    void analyzeEndpointRejectsBadProvider() throws Exception {
        mockMvc.perform(post("/api/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessText\":\"test\",\"provider\":\"INVALID_PROVIDER\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void homePageReturnsHtml() throws Exception {
        mockMvc.perform(get("/").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
    }

    @Test
    void startupStatusEndpointReturnsBackwardCompatibleFields() throws Exception {
        mockMvc.perform(get("/api/status/startup").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.initialized").isBoolean())
                .andExpect(jsonPath("$.status").isString());
    }

    @Test
    void startupStatusEndpointReturnsPhaseFields() throws Exception {
        mockMvc.perform(get("/api/status/startup").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phase").isString())
                .andExpect(jsonPath("$.phaseMessage").isString())
                .andExpect(jsonPath("$.phaseUpdatedAt").isString());
    }

    @Test
    void startupStatusEndpointReturnsReadyAfterInit() throws Exception {
        // In test context taxonomy is loaded synchronously — so app should be ready
        mockMvc.perform(get("/api/status/startup").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.initialized").value(true))
                .andExpect(jsonPath("$.status").value("ready"))
                .andExpect(jsonPath("$.phase").value("READY"));
    }

    @Test
    void eachRootNodeHasCorrectTaxonomyRoot() {
        List<TaxonomyNodeDto> tree = taxonomyService.getFullTree();
        for (TaxonomyNodeDto root : tree) {
            assertThat(root.getTaxonomyRoot()).isEqualTo(root.getCode());
            assertThat(root.getLevel()).isEqualTo(0);
        }
    }

    @Test
    void childNodesReferenceTheirParent() {
        List<TaxonomyNodeDto> tree = taxonomyService.getFullTree();
        for (TaxonomyNodeDto root : tree) {
            for (TaxonomyNodeDto child : root.getChildren()) {
                assertThat(child.getParentCode()).isEqualTo(root.getCode());
            }
        }
    }

    @Test
    void searchEndpointReturnsBadRequestForBlankQuery() throws Exception {
        mockMvc.perform(get("/api/search").param("q", "").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }

    @Test
    void searchEndpointReturnsJsonForValidQuery() throws Exception {
        mockMvc.perform(get("/api/search").param("q", "BP").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    void searchReturnsResultsForKnownTaxonomyCode() {
        List<TaxonomyNodeDto> results = searchService.search("BP", 50);
        assertThat(results).isNotEmpty();
        assertThat(results).anyMatch(dto -> dto.getCode() != null && dto.getCode().startsWith("BP"));
    }

    @Test
    void searchReturnsResultsForWordInDescription() {
        // "Business Processes" virtual root has "Business" in its nameEn
        List<TaxonomyNodeDto> results = searchService.search("Business", 50);
        assertThat(results).isNotEmpty();
    }

    @Test
    void nodeDtoContainsNewFields() {
        List<TaxonomyNodeDto> tree = taxonomyService.getFullTree();
        // Verify that the DTO has the new fields (nameEn/descriptionEn should not be null for roots)
        TaxonomyNodeDto root = tree.get(0);
        assertThat(root.getNameEn()).isNotNull();
        assertThat(root.getDescriptionEn()).isNotNull();
        // getName() backward-compat getter should return the English name
        assertThat(root.getName()).isEqualTo(root.getNameEn());
        assertThat(root.getDescription()).isEqualTo(root.getDescriptionEn());
    }

    @Test
    void analyzeStreamEndpointSendsErrorEventForBlankText() throws Exception {
        // With blank text the endpoint should immediately send an error event and complete
        mockMvc.perform(get("/api/analyze-stream")
                        .param("businessText", "")
                        .accept(MediaType.TEXT_EVENT_STREAM_VALUE))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM_VALUE));
    }

    @Test
    void analyzeStreamEndpointReturnsEventStreamForValidText() throws Exception {
        // In CI no API key is set, so scores default to zero but the stream must complete.
        // Use the async-dispatch pattern so MockMvc waits for the SseEmitter background
        // thread to finish before reading the response (avoids ConcurrentModificationException
        // in MockHttpServletResponse when the response is inspected while SSE events are
        // still being written by the executor thread).
        MvcResult mvcResult = mockMvc.perform(get("/api/analyze-stream")
                        .param("businessText", "Manage satellite communications for deployed forces")
                        .accept(MediaType.TEXT_EVENT_STREAM_VALUE))
                .andExpect(request().asyncStarted())
                .andReturn();

        // Block until the emitter.complete() call from the background thread propagates
        // the async result back to the mock request (up to 10 s).
        mvcResult.getAsyncResult(10_000);

        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM_VALUE));
    }

    @Test
    void diagnosticsEndpointReturnsJson() throws Exception {
        mockMvc.perform(get("/api/diagnostics").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.provider").isString())
                .andExpect(jsonPath("$.apiKeyConfigured").isBoolean())
                .andExpect(jsonPath("$.totalCalls").isNumber())
                .andExpect(jsonPath("$.successfulCalls").isNumber())
                .andExpect(jsonPath("$.failedCalls").isNumber())
                .andExpect(jsonPath("$.serverTime").isString());
    }

    @Test
    void diagnosticsEndpointShowsNoKeyConfiguredInTestEnv() throws Exception {
        // In CI / test environment no API key is set
        mockMvc.perform(get("/api/diagnostics").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.apiKeyConfigured").value(false))
                .andExpect(jsonPath("$.apiKeyPrefix", org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void adminStatusReturnsFalseWhenNoPasswordConfigured() throws Exception {
        // No ADMIN_PASSWORD set in test environment — passwordRequired should be false
        mockMvc.perform(get("/api/admin/status").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordRequired").value(false));
    }

    @Test
    @WithLocalTestUser(username = "app-info-admin", roles = "ADMIN")
    void adminVerifyUsesAuthenticatedAdminRole() throws Exception {
        mockMvc.perform(post("/api/admin/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.token").value("role-admin"));
    }

    @Test
    @WithUserDetails("admin")
    void analyzeNodeEndpointIncludesErrorFieldWhenNoKeyConfigured() throws Exception {
        // In CI / test environment no API key is set — error field should be non-null
        mockMvc.perform(get("/api/analyze-node")
                        .param("parentCode", "BP")
                        .param("businessText", "Test business requirement")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.error").isString());
    }

    @Test
    void scoresExportEndpointPreservesFractionalPercentagesAndExplicitZero() throws Exception {
        mockMvc.perform(post("/api/scores/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requirement\":\"Provide secure voice communications\","
                                + "\"scores\":{\"CO\":35,\"CR\":0.125,\"BR\":0},"
                                + "\"reasons\":{\"CO\":\"Voice comms\"},"
                                + "\"provider\":\"GEMINI\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(4))
                .andExpect(jsonPath("$.requirement").value("Provide secure voice communications"))
                .andExpect(jsonPath("$.timestamp").isString())
                .andExpect(jsonPath("$.scores.CO").value(35))
                .andExpect(jsonPath("$.scores.CR").value(0.125))
                .andExpect(jsonPath("$.scores.BR").value(0))
                .andExpect(jsonPath("$.scores.CP").doesNotExist());
    }

    @Test
    void scoresExportEndpointReturnsBadRequestForBlankRequirement() throws Exception {
        mockMvc.perform(post("/api/scores/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requirement\":\"\","
                                + "\"scores\":{\"CO\":35},"
                                + "\"reasons\":{}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void scoresExportEndpointReturnsBadRequestForMissingScores() throws Exception {
        mockMvc.perform(post("/api/scores/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requirement\":\"Test requirement\","
                                + "\"scores\":{},"
                                + "\"reasons\":{}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void scoresImportEndpointReturns200ForValidJson() throws Exception {
        String json = "{\"version\":1,\"requirement\":\"Test requirement\","
                + "\"scores\":{\"CO\":35,\"BR\":0},\"reasons\":{\"CO\":\"Voice\"}}";

        mockMvc.perform(post("/api/scores/import")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requirement").value("Test requirement"))
                .andExpect(jsonPath("$.scores.CO").value(35))
                .andExpect(jsonPath("$.scores.BR").value(0))
                .andExpect(jsonPath("$.warnings").isArray());
    }

    @Test
    void scoresImportEndpointReturnsBadRequestForInvalidVersion() throws Exception {
        String json = "{\"version\":99,\"requirement\":\"Test\","
                + "\"scores\":{\"CO\":35},\"reasons\":{}}";

        mockMvc.perform(post("/api/scores/import")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isString());
    }

    @Test
    void scoresImportEndpointIncludesWarningsForUnknownCodes() throws Exception {
        String json = "{\"version\":1,\"requirement\":\"Test requirement\","
                + "\"scores\":{\"CO\":35,\"UNKNOWN_XYZ\":10},\"reasons\":{}}";

        mockMvc.perform(post("/api/scores/import")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings").isArray())
                .andExpect(jsonPath("$.warnings[0]").value(org.hamcrest.Matchers.containsString("UNKNOWN_XYZ")));
    }
}
