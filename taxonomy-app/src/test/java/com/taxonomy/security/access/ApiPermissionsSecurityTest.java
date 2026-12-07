package com.taxonomy.security.access;

import com.taxonomy.catalog.controller.ApiController;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.security.config.AuthorizationRulesConfigurer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Exercises the production request policy through the real authorization filter. */
class ApiPermissionsSecurityTest {
    private static AnnotationConfigWebApplicationContext context;
    private static MockMvc mvc;

    @BeforeAll
    static void start() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(Fixture.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterAll
    static void stop() { if (context != null) context.close(); }

    @Test
    void selectingAReusableSnapshotRequiresCurrentWriteAndAnalysisPermissionsAndCsrf() throws Exception {
        String route = "/api/projects/p/requirements/r/version-comparison";
        mvc.perform(post(route).with(csrf()).with(user("reader").roles("READER"))).andExpect(status().isOk());
        mvc.perform(post(route + "/select").with(csrf()).with(user("reader").roles("READER"))).andExpect(status().isForbidden());
        mvc.perform(post(route + "/select").with(csrf()).with(user("analyst").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(post(route + "/select").with(user("architect").roles("ARCHITECT"))).andExpect(status().isForbidden());
        mvc.perform(post(route + "/select").with(csrf()).with(user("architect").roles("ARCHITECT"))).andExpect(status().isOk());
        mvc.perform(post(route + "/export").with(csrf()).with(user("reader").roles("READER"))).andExpect(status().isOk());
    }

    @Test
    void recordingExternalVerificationRequiresArchitectureWriteAndAnalysisRead() throws Exception {
        String route = "/api/projects/p/architecture-workbench/s/external-verifications";
        mvc.perform(post(route).with(csrf()).with(user("reader").roles("READER"))).andExpect(status().isForbidden());
        mvc.perform(post(route).with(user("architect").roles("ARCHITECT"))).andExpect(status().isForbidden());
        mvc.perform(post(route).with(csrf()).with(user("architect").roles("ARCHITECT"))).andExpect(status().isOk());
        var role = new SimpleGrantedAuthority("ROLE_ARCHITECT");
        var write = new SimpleGrantedAuthority("SCOPE_architecture:write");
        var analysisRead = new SimpleGrantedAuthority("SCOPE_analysis:read");
        mvc.perform(post(route).with(csrf()).with(jwt().authorities(role, write))).andExpect(status().isForbidden());
        mvc.perform(post(route).with(csrf()).with(jwt().authorities(role, analysisRead))).andExpect(status().isForbidden());
        mvc.perform(post(route).with(csrf()).with(jwt().authorities(role, write, analysisRead))).andExpect(status().isOk());
    }

    @Test
    void readerCanReadButCannotRunAnalysisOrCreateDrafts() throws Exception {
        mvc.perform(get("/api/projects/p").with(user("reader").roles("READER"))).andExpect(status().isOk());
        mvc.perform(post("/api/analyze").with(csrf()).with(user("reader").roles("READER")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/analysis-drafts").with(csrf()).with(user("reader").roles("READER")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/workspace/provision").with(csrf()).with(user("reader").roles("READER")))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/workspace/upstream/rebase-plan", "/api/repositories/fork/upstream/rebase-plan"})
    void inspectingAReplayPlanRequiresArchitectureRead(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(head(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(user("reader").roles("READER"))).andExpect(status().isOk());
        mvc.perform(head(path).with(user("reader").roles("READER"))).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/workspace/upstream/fetch", "/api/workspace/upstream/fetch-tag"})
    void upstreamPublicationRequiresAnExecutionRoleAndSessionCsrf(String path) throws Exception {
        mvc.perform(post(path).with(csrf()).with(user("reader").roles("READER")))
                .andExpect(status().isForbidden());
        mvc.perform(post(path).with(user("analyst").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(user("analyst").roles("USER")))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/repositories/fork/upstream/fetch", "/api/repositories/fork/upstream/fetch-tag",
            "/api/repositories/fork/upstream/rebase", "/api/workspace/upstream/rebase", "/api/workspace/upstream/rebase/resume"})
    void centralForkPublicationRequiresArchitectureWriteAndSessionCsrf(String path) throws Exception {
        mvc.perform(post(path).with(csrf()).with(user("analyst").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(user("architect").roles("ARCHITECT"))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(user("architect").roles("ARCHITECT"))).andExpect(status().isOk());
    }

    @Test
    void deliveryReceiptIsReadableWhileResumingRequiresArchitectureWriteAndSessionCsrf() throws Exception {
        String receipt = "/api/architecture/editor/admbw/operations/operation";
        mvc.perform(get(receipt).with(user("architect").roles("ARCHITECT"))).andExpect(status().isOk());
        mvc.perform(post(receipt + "/resume").with(user("architect").roles("ARCHITECT"))).andExpect(status().isForbidden());
        mvc.perform(post(receipt + "/resume").with(csrf()).with(user("reader").roles("READER"))).andExpect(status().isForbidden());
        mvc.perform(post(receipt + "/resume").with(csrf()).with(user("architect").roles("ARCHITECT"))).andExpect(status().isOk());
    }

    @Test
    void externalAdministrativeReadAndPrivateImportHaveIndependentPermissions() throws Exception {
        String catalogue = "/api/analysis/administrative-catalogues";
        for (String route : java.util.List.of(catalogue,catalogue + "/bundled-1",catalogue + "/bundled-2")) {
            mvc.perform(get(route)).andExpect(status().isUnauthorized());
            mvc.perform(get(route).with(user("reader").roles("READER"))).andExpect(status().isOk());
            mvc.perform(post(route).with(csrf()).with(user("architect").roles("ARCHITECT"))).andExpect(status().isForbidden());
        }
        for (var scheme : java.util.List.of("fim", "eira")) {
            String upload = "/api/integrations/" + scheme + "/administrative-catalogues";
            mvc.perform(post(upload).with(csrf())).andExpect(status().isUnauthorized());
            for (String role : java.util.List.of("READER","USER","ADMIN"))
                mvc.perform(post(upload).with(csrf()).with(user("only").roles(role))).andExpect(status().isForbidden());
            mvc.perform(post(upload).with(user("architect").roles("ARCHITECT"))).andExpect(status().isForbidden());
            mvc.perform(post(upload).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                    new SimpleGrantedAuthority("SCOPE_architecture:read")))).andExpect(status().isForbidden());
            mvc.perform(post(upload).with(csrf()).with(user("architect").roles("ARCHITECT"))).andExpect(status().isOk());
            mvc.perform(get(upload).with(user("architect").roles("ARCHITECT"))).andExpect(status().isForbidden());
        }
    }

    @Test
    void provisionalCatalogueQueueRequiresTechnicalAdministrationBeforeReadingEvidence() throws Exception {
        String path = "/api/admin/catalogue/provisional-information-products";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        for (String filter : java.util.List.of("IP-3", "unknown")) {
            mvc.perform(get(path).param("q", filter).with(user("reader").roles("READER")))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"),
                new SimpleGrantedAuthority("SCOPE_architecture:read")))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(user("operator").roles("ADMIN"))).andExpect(status().isServiceUnavailable());
        mvc.perform(post(path).with(csrf()).with(user("operator").roles("ADMIN"))).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void mappingReviewHistorySubmissionAndDownloadsRequireTechnicalAdministration() throws Exception {
        String history = "/api/admin/catalogue/provisional-information-products/IP-1/reviews";
        String proposal = history + "/0000000000000000000000000000000000000001/overlay";
        for (String path : java.util.List.of(history, proposal)) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).with(user("architect").roles("ARCHITECT"))).andExpect(status().isForbidden());
            mvc.perform(get(path).with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        }
        mvc.perform(post(history).with(csrf()).with(user("reader").roles("READER"))).andExpect(status().isForbidden());
        mvc.perform(post(history).with(csrf()).with(user("architect").roles("ARCHITECT"))).andExpect(status().isForbidden());
        mvc.perform(post(history).with(csrf()).with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    @Test
    void readerCanUsePureValidationAndPermittedExportPosts() throws Exception {
        mvc.perform(post("/api/dsl/validate").with(csrf()).with(user("reader").roles("READER")))
                .andExpect(status().isOk());
        mvc.perform(post("/api/export/mermaid").with(csrf()).with(user("reader").roles("READER")))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/architecture/focus/suggestions", "/api/architecture/editor/focus/suggestions", "/api/architecture/dialogue",
            "/api/documents/extract-ai", "/api/documents/map-regulation"})
    void modelProducingInvestigationsRequireExecutionInsteadOfReadOrBusinessWrite(String path) throws Exception {
        for (String scope : java.util.List.of("architecture:read", "analysis:read", "architecture:write")) {
            mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                    new SimpleGrantedAuthority("SCOPE_" + scope)))).andExpect(status().isForbidden());
        }
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"),
                new SimpleGrantedAuthority("SCOPE_analysis:run")))).andExpect(status().isOk());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_analysis:run")))).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/diagram/visio", "/api/diagram/archimate", "/api/diagram/mermaid",
            "/api/diagram/structurizr", "/api/diagram/export/mermaid"})
    void inputReanalysisDownloadsRequireBothExecutionAndExport(String path) throws Exception {
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_integration:export")))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"),
                new SimpleGrantedAuthority("SCOPE_analysis:run")))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"),
                new SimpleGrantedAuthority("SCOPE_analysis:run"), new SimpleGrantedAuthority("SCOPE_integration:export"))))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/diagram/current/pdf", "/api/diagram/current/mermaid", "/api/scores/export"})
    void retainedViewAndScoreDownloadsKeepExportOnlyAuthority(String path) throws Exception {
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_integration:export")))).andExpect(status().isOk());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_architecture:read")))).andExpect(status().isForbidden());
    }

    @Test
    void analystCanRunAnalysisButCannotEditArchitecture() throws Exception {
        mvc.perform(post("/api/analyze").with(csrf()).with(user("analyst").roles("USER")))
                .andExpect(status().isOk());
        mvc.perform(put("/api/projects/p").with(csrf()).with(user("analyst").roles("USER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void administratorNeedsExplicitBusinessRolesToEditOrAnalyze() throws Exception {
        mvc.perform(get("/api/admin/users").with(user("operator").roles("ADMIN"))).andExpect(status().isOk());
        mvc.perform(put("/api/projects/p").with(csrf()).with(user("operator").roles("ADMIN")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/analyze").with(csrf()).with(user("operator").roles("ADMIN")))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/projects/p").with(csrf()).with(user("operator").roles("ADMIN", "ARCHITECT")))
                .andExpect(status().isOk());
    }

    @Test
    void bearerScopeLimitsAnArchitectToReadOnly() throws Exception {
        var token = jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_architecture:read"));
        mvc.perform(get("/api/projects/p").with(token)).andExpect(status().isOk());
        mvc.perform(put("/api/projects/p").with(csrf()).with(token)).andExpect(status().isForbidden());
    }

    @Test
    void bearerNeedsBothScopeAndRole() throws Exception {
        mvc.perform(put("/api/projects/p").with(csrf()).with(jwt().authorities(
                new SimpleGrantedAuthority("ROLE_ARCHITECT"))))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/projects/p").with(csrf()).with(jwt().authorities(
                new SimpleGrantedAuthority("ROLE_READER"), new SimpleGrantedAuthority("SCOPE_architecture:write"))))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/projects/p").with(csrf()).with(jwt().authorities(
                new SimpleGrantedAuthority("ROLE_ARCHITECT"), new SimpleGrantedAuthority("SCOPE_architecture:write"))))
                .andExpect(status().isOk());
    }

    @Test
    void deletionNeedsItsOwnScopeAndUnknownWritesStayDenied() throws Exception {
        mvc.perform(delete("/api/projects/p").with(csrf()).with(jwt().authorities(
                new SimpleGrantedAuthority("ROLE_ARCHITECT"), new SimpleGrantedAuthority("SCOPE_architecture:write"))))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/projects/p").with(csrf()).with(jwt().authorities(
                new SimpleGrantedAuthority("ROLE_ARCHITECT"), new SimpleGrantedAuthority("SCOPE_architecture:delete"))))
                .andExpect(status().isOk());
        mvc.perform(post("/api/unclassified-write").with(csrf()).with(user("root").roles("ADMIN", "ARCHITECT")))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/architecture/editor/change-sets/preview", "/api/architecture/editor/change-sets/accept"})
    void reviewedChangesRequireArchitectureWritingAuthorityAndBrowserCsrf(String path) throws Exception {
        mvc.perform(post(path).with(user("architect").roles("ARCHITECT"))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(user("operator").roles("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_architecture:read")))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_architecture:write")))).andExpect(status().isOk());
        mvc.perform(post(path).with(csrf()).with(user("architect").roles("ARCHITECT"))).andExpect(status().isOk());
    }

    @Test
    void authenticatedAccountIntrospectionDoesNotGrantBusinessDataAccess() throws Exception {
        var token = jwt().authorities(new SimpleGrantedAuthority("SCOPE_openid"));
        mvc.perform(get("/api/account/me").with(token)).andExpect(status().isOk());
        mvc.perform(get("/api/projects/p").with(token)).andExpect(status().isForbidden());
    }

    @Test
    void contextPathAndHeadUseTheSameReadPermission() throws Exception {
        var token = jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_architecture:read"));
        mvc.perform(head("/Taxonomy/api/projects/p").contextPath("/Taxonomy").with(token))
                .andExpect(status().isOk());
        mvc.perform(put("/Taxonomy/api/projects/p").contextPath("/Taxonomy").with(csrf()).with(token))
                .andExpect(status().isForbidden());
    }

    @Test
    void analysisGetRoutesRequireExecutionPermissionIncludingHead() throws Exception {
        for (String path : java.util.List.of("/api/analyze-stream", "/api/analyze-node")) {
            mvc.perform(get(path).with(user("reader").roles("READER"))).andExpect(status().isForbidden());
            mvc.perform(get(path).with(user("operator").roles("ADMIN"))).andExpect(status().isForbidden());
            mvc.perform(head(path).with(user("reader").roles("READER"))).andExpect(status().isForbidden());
            mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                    new SimpleGrantedAuthority("SCOPE_architecture:read")))).andExpect(status().isForbidden());
            mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"),
                    new SimpleGrantedAuthority("SCOPE_analysis:run")))).andExpect(status().isOk());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/projects/p/analysis-jobs/j/items/i/continue",
            "/api/projects/p/analysis-jobs/j/items/i/recover",
            "/api/projects/p/copilot-operations/o/cancel",
            "/api/projects/p/requirements/r/reformulations",
            "/api/projects/p/requirements/r/reformulations/f/synthesis-runs",
            "/api/projects/p/requirements/r/reformulations/f/synthesis-runs/u/cancel",
            "/api/projects/p/requirements/r/reformulations/f/revisions",
            "/api/projects/p/requirements/r/reformulations/f/answers",
            "/api/projects/p/requirements/r/reformulations/f/statements/t",
            "/api/projects/p/requirements/r/reformulations/f/variants"
    })
    void personalAnalysisWorkRequiresExecutionWithoutRequiringBusinessEditing(String path) throws Exception {
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"),
                new SimpleGrantedAuthority("SCOPE_analysis:run")))).andExpect(status().isOk());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_architecture:write")))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(user("reader").roles("READER")))
                .andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(user("operator").roles("ADMIN")))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/projects/p/requirements/r/copilot",
            "/api/projects/p/copilot-operations/o/resume",
            "/api/projects/p/autopilot/run"
    })
    void automaticBusinessEnrichmentRequiresEditingAndModelExecution(String path) throws Exception {
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_architecture:write")))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"),
                new SimpleGrantedAuthority("SCOPE_analysis:run")))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_architecture:write"),
                new SimpleGrantedAuthority("SCOPE_analysis:run")))).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/architecture/editor.admbw.qea", "/api/architecture/editor.admbw.qea/preflight"})
    void nativeAdmbwCopyRequiresExportScope(String path) throws Exception {
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_architecture:write")))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_integration:export")))).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/architecture/editor.svg", "/api/architecture/editor.pdf", "/api/architecture/editor.vsdx", "/api/architecture/editor.admbw.json", "/api/architecture/editor/catalogue-responsibilities.xlsx", "/api/dsl/export",
            "/api/projects/git/export",
            "/api/projects/p/reports/docx",
            "/api/projects/p/snapshots/s/architecture-report/docx",
            "/api/projects/p/snapshots/s/decision-report/docx",
            "/api/projects/p/architecture-workbench/s.svg", "/api/projects/p/architecture-workbench/s.csv", "/api/projects/p/architecture-workbench/s.xlsx",
                "/api/projects/p/architecture-workbench/s.pdf",
            "/api/projects/p/architecture-workbench/s.archimate.xml",
            "/api/projects/p/architecture-workbench/s.archimate.zip",
            "/api/projects/p/architecture-workbench/s.vsdx",
            "/api/projects/p/architecture-workbench/s.visio.zip",
            "/api/projects/p/architecture-workbench/s.source-coverage.json",
            "/api/projects/p/requirements/r/reformulations/f/revisions/1/export",
            "/api/projects/p/requirements/r/reformulations/f/adoptions/c/export"
    })
    void downloadedArtifactsRequireExportScopeInsteadOfGenericOrAnalysisReading(String path) throws Exception {
        mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_architecture:read")))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_analysis:read")))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_integration:export")))).andExpect(status().isOk());
        mvc.perform(head(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_architecture:read")))).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/projects/p/analysis-jobs", "/api/projects/p/analysis-jobs/j",
            "/api/projects/p/analysis-jobs/j/items/i/continuation",
            "/api/projects/p/requirements/r/snapshots", "/api/projects/p/snapshots/s",
            "/api/projects/p/snapshots/diff", "/api/projects/p/architecture-workbench/s",
            "/api/projects/p/snapshots/s/decision-report/options",
            "/api/projects/p/requirements/r/copilot/latest", "/api/projects/p/copilot-operations/o",
            "/api/projects/p/requirements/r/reformulations",
            "/api/projects/p/requirements/r/reformulations/f",
            "/api/projects/p/requirements/r/reformulations/f/revisions/1",
            "/api/projects/p/requirements/r/reformulations/f/synthesis-runs",
            "/api/projects/p/requirements/r/reformulations/f/synthesis-runs/u/progress",
            "/api/projects/p/requirements/r/reformulations/f/synthesis-runs/u/usage"
    })
    void retainedProjectAnalysisRequiresAnalysisReadScope(String path) throws Exception {
        mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_analysis:read")))).andExpect(status().isOk());
        mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_architecture:read")))).andExpect(status().isForbidden());
    }

    @Test
    void reportFormatMetadataRemainsAnArchitectureCapabilityRead() throws Exception {
        mvc.perform(get("/api/projects/p/snapshots/s/decision-report/formats").with(jwt().authorities(
                new SimpleGrantedAuthority("ROLE_READER"), new SimpleGrantedAuthority("SCOPE_architecture:read"))))
                .andExpect(status().isOk());
        mvc.perform(get("/api/projects/p/snapshots/s/decision-report/formats").with(jwt().authorities(
                new SimpleGrantedAuthority("ROLE_READER"), new SimpleGrantedAuthority("SCOPE_integration:export"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void adoptingAReformulationRemainsABusinessEdit() throws Exception {
        String path = "/api/projects/p/requirements/r/reformulations/f/adoptions";
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"),
                new SimpleGrantedAuthority("SCOPE_analysis:run")))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_architecture:write")))).andExpect(status().isOk());
    }

    @Test
    void businessPublicationRequiresThePublicationScopeAndBusinessRole() throws Exception {
        String path = "/api/integrations/c/publish";
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_architecture:publish")))).andExpect(status().isOk());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_integration:import")))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(user("operator").roles("ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    void integrationRetryAdmitsEachPossibleCapabilityForThePersistedDirectionCheck() throws Exception {
        String path = "/api/integrations/c/operations/o/retry";
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_integration:export")))).andExpect(status().isOk());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_architecture:publish")))).andExpect(status().isOk());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                new SimpleGrantedAuthority("SCOPE_integration:import")))).andExpect(status().isOk());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_READER"),
                new SimpleGrantedAuthority("SCOPE_integration:import")))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(csrf()).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"),
                new SimpleGrantedAuthority("SCOPE_admin:configuration")))).andExpect(status().isForbidden());
    }

    @Test
    void externalPublicationRequiresBothTechnicalAdministrationAndBusinessPublication() throws Exception {
        for (String path : java.util.List.of("/api/workspace/external/push", "/api/workspace/external/full-sync")) {
            mvc.perform(post(path).with(csrf()).with(user("operator").roles("ADMIN"))).andExpect(status().isForbidden());
            mvc.perform(post(path).with(csrf()).with(user("architect").roles("ARCHITECT"))).andExpect(status().isForbidden());
            mvc.perform(post(path).with(csrf()).with(jwt().authorities(
                    new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                    new SimpleGrantedAuthority("SCOPE_admin:configuration")))).andExpect(status().isForbidden());
            mvc.perform(post(path).with(csrf()).with(jwt().authorities(
                    new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("ROLE_ARCHITECT"),
                    new SimpleGrantedAuthority("SCOPE_admin:configuration"),
                    new SimpleGrantedAuthority("SCOPE_architecture:publish")))).andExpect(status().isOk());
        }
    }

    @Test
    void workspaceOperationsUseTheirBusinessCapabilityRatherThanAnAdminNamespaceFallback() throws Exception {
        mvc.perform(post("/api/workspace/create").with(csrf()).with(user("operator").roles("ADMIN")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/workspace/copy").with(csrf()).with(user("operator").roles("ADMIN")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/workspace/create").with(csrf()).with(user("analyst").roles("USER")))
                .andExpect(status().isOk());
        mvc.perform(post("/api/workspace/compare").with(csrf()).with(user("reader").roles("READER")))
                .andExpect(status().isOk());
        mvc.perform(post("/api/workspace/unclassified").with(csrf()).with(user("root").roles("ADMIN", "ARCHITECT")))
                .andExpect(status().isForbidden());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    static class Fixture {
        @Bean AuthorizationRulesConfigurer rules() { return new AuthorizationRulesConfigurer(); }
        @Bean ApiController catalogue() { return new ApiController(mock(TaxonomyService.class), new StaticMessageSource()); }
        @Bean Probe probe() { return new Probe(); }
        @Bean InMemoryUserDetailsManager users() { return new InMemoryUserDetailsManager(); }
        @Bean SecurityFilterChain chain(HttpSecurity http, AuthorizationRulesConfigurer rules) throws Exception {
            http.authorizeHttpRequests(rules::configure).httpBasic(basic -> {});
            return http.build();
        }
    }

    @RestController
    static class Probe {
        @RequestMapping({"/api/analysis/administrative-catalogues","/api/analysis/administrative-catalogues/bundled-1",
                "/api/analysis/administrative-catalogues/bundled-2","/api/integrations/eira/administrative-catalogues",
                "/api/integrations/fim/administrative-catalogues","/api/admin/catalogue/provisional-information-products/IP-1/reviews",
                "/api/admin/catalogue/provisional-information-products/IP-1/reviews/0000000000000000000000000000000000000001/overlay",
                "/api/projects/p", "/api/analyze", "/api/analysis-drafts", "/api/workspace/provision",
                "/api/workspace/upstream/fetch", "/api/workspace/upstream/fetch-tag", "/api/workspace/upstream/rebase", "/api/workspace/upstream/rebase/resume",
                "/api/workspace/upstream/rebase-plan", "/api/repositories/fork/upstream/rebase-plan",
                "/api/repositories/fork/upstream/rebase",
                "/api/repositories/fork/upstream/fetch", "/api/repositories/fork/upstream/fetch-tag",
                "/api/export/mermaid", "/api/dsl/validate", "/api/admin/users", "/api/unclassified-write", "/api/account/me",
                "/api/analyze-stream", "/api/analyze-node", "/api/workspace/external/push", "/api/workspace/external/full-sync",
                "/api/workspace/create", "/api/workspace/copy", "/api/workspace/compare", "/api/workspace/unclassified",
                "/api/projects/p/**", "/api/architecture/editor.svg", "/api/architecture/editor.pdf", "/api/architecture/editor.vsdx",
                "/api/architecture/editor.admbw.json", "/api/architecture/editor/catalogue-responsibilities.xlsx", "/api/architecture/editor.admbw.qea", "/api/architecture/editor.admbw.qea/preflight", "/api/dsl/export",
                "/api/architecture/editor/admbw/operations/operation", "/api/architecture/editor/admbw/operations/operation/resume",
                "/api/architecture/editor/change-sets/preview", "/api/architecture/editor/change-sets/accept",
                "/api/projects/git/export", "/api/documents/**", "/api/architecture/focus/suggestions",
                "/api/architecture/editor/focus/suggestions", "/api/architecture/dialogue", "/api/diagram/**", "/api/scores/export",
                "/api/integrations/c/publish", "/api/integrations/c/operations/o/retry"})
        String ok() { return "ok"; }
    }
}
