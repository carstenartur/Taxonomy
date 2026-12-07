package com.taxonomy.composition.architecture;

import com.taxonomy.composition.architecture.ArchitectureBuildingBlockService.*;
import com.taxonomy.dsl.model.CatalogueDefinitionResolver;
import com.taxonomy.dsl.command.ArchitectureDslCommands.CommandProblem;
import com.taxonomy.editor.ArchitectureCommandPort.Context;
import com.taxonomy.editor.persistence.EditorJournal.RevisionConflict;
import com.taxonomy.security.config.AuthorizationRulesConfigurer;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import java.util.List;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real authorization and CSRF filters, MVC binding, ETags, scope pins and error semantics. */
@SpringJUnitWebConfig(ArchitectureBuildingBlockSecurityTest.Fixture.class)
class ArchitectureBuildingBlockSecurityTest {
    private static final String BASE = "/api/architecture/editor/building-blocks";
    private static final RepositoryContext TARGET = RepositoryContext.workspace("consumer", "copy", "draft", "alice");
    private static final String BODY = """
            {"context":{"repositoryId":"consumer","workspaceScopeKey":"copy","branch":"draft","commit":null,
             "revision":0,"actor":"alice","writeMode":"PRIVATE_WORKSPACE"},
             "metadata":{"commandId":"00000000-0000-0000-0000-000000000001",
             "correlationId":"00000000-0000-0000-0000-000000000002",
             "causationId":"00000000-0000-0000-0000-000000000003","rationale":"Reviewed graph"},
             "definition":{"blockId":"example","version":"1","title":"Example","description":"",
             "elementIds":["one"],"relations":[],"interfaceElementIds":[]}}
            """;
    @Autowired WebApplicationContext context;
    @Autowired ArchitectureBuildingBlockService service;
    @Autowired WorkspaceResolver resolver;
    private MockMvc mvc;
    @BeforeEach void setup() {
        reset(service, resolver);
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(TARGET);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test void sixWriteEndpointsRequireArchitectAndCsrf() throws Exception {
        for (String endpoint : List.of("/publications/preview", "/publications", "/installations/preview",
                "/installations", "/policies/preview", "/policies")) {
            mvc.perform(post(BASE + endpoint).with(user("alice").roles("USER")).with(csrf())).andExpect(status().isForbidden());
            mvc.perform(post(BASE + endpoint).with(user("alice").roles("ARCHITECT"))).andExpect(status().isForbidden());
            mvc.perform(post(BASE + endpoint).with(user("alice").roles("ARCHITECT")).with(csrf().useInvalidToken())).andExpect(status().isForbidden());
            mvc.perform(post(BASE + endpoint).with(csrf())).andExpect(status().isUnauthorized());
            mvc.perform(post(BASE + endpoint).with(user("alice").roles("ADMIN")).with(csrf())).andExpect(status().isForbidden());
            mvc.perform(post(BASE + endpoint).with(user("alice").roles("ARCHITECT")).with(csrf())).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test void previewRequiresTheExactRevisionBeforeInvokingTheService() throws Exception {
        mvc.perform(post(BASE + "/publications/preview").with(user("alice").roles("ARCHITECT")).with(csrf())
                .contentType("application/json").content(BODY)).andExpect(status().is(428));
        mvc.perform(post(BASE + "/publications/preview").with(user("alice").roles("ARCHITECT")).with(csrf())
                .header("If-Match", "\"workspace-revision-1\"").contentType("application/json").content(BODY))
                .andExpect(status().isBadRequest());
        mvc.perform(post(BASE + "/publications/preview").with(user("alice").roles("ARCHITECT")).with(csrf())
                .header("If-Match", "\"workspace-revision-0\"").header("If-None-Match", "*")
                .contentType("application/json").content(BODY)).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
        when(service.previewPublication(eq(TARGET), any())).thenReturn(new PreviewResult(null, null, "definition", "digest", List.of(), null));
        mvc.perform(post(BASE + "/publications/preview").with(user("alice").roles("ARCHITECT")).with(csrf())
                .header("If-Match", "\"workspace-revision-0\"").contentType("application/json").content(BODY))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("ETag", "\"workspace-revision-0\"")).andExpect(jsonPath("$.fingerprint").value("digest"));
    }

    @Test void readsRemainAuthenticatedAndRejectChangedContextPins() throws Exception {
        when(service.sources(TARGET)).thenReturn(List.of(new SourceRepository("publisher", "Published", "draft")));
        mvc.perform(get(BASE + "/sources")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/sources").with(user("alice").roles("READER")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].repositoryId").value("publisher"));
        clearInvocations(service);
        mvc.perform(get(BASE + "/sources?repositoryId=another").with(user("alice").roles("READER")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONTEXT_CHANGED"));
        verifyNoInteractions(service);
    }

    @Test void catalogueAndInventoryKeepTheirExactVersionSelection() throws Exception {
        String commit = "a".repeat(40);
        when(service.catalogue(TARGET, "publisher", "released", commit))
                .thenReturn(new Catalogue("publisher", "released", commit, List.of()));
        mvc.perform(get(BASE + "/catalogue").with(user("alice").roles("READER"))
                .param("sourceRepositoryId", "publisher").param("sourceBranch", "released").param("sourceCommit", commit))
                .andExpect(status().isOk()).andExpect(jsonPath("$.commit").value(commit));
        when(service.inventory(TARGET, null, 4L)).thenReturn(new Inventory(List.of(), List.of(), List.of()));
        mvc.perform(get(BASE + "/installations").with(user("alice").roles("READER")).param("revision", "4"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.obligations").isEmpty());
        verify(service).inventory(TARGET, null, 4L);
    }

    @Test void canonicalEmptyWorkspacePinSelectsTheCentralGitHistory() throws Exception {
        var central = RepositoryContext.centralRead("consumer", "draft", "alice");
        String commit = "b".repeat(40);
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(central);
        when(service.inventory(central, commit, null)).thenReturn(new Inventory(List.of(), List.of(), List.of()));
        mvc.perform(get(BASE + "/installations").with(user("alice").roles("READER"))
                .param("repositoryId", "consumer").param("branch", "draft")
                .param("workspaceScopeKey", Context.of(central, null).workspaceScopeKey()).param("workspaceId", "")
                .param("commit", commit)).andExpect(status().isOk());
        verify(service).inventory(central, commit, null);
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(TARGET);
        clearInvocations(service);
        mvc.perform(get(BASE + "/installations").with(user("alice").roles("READER")).param("workspaceId", ""))
                .andExpect(status().isConflict());
        verifyNoInteractions(service);
    }

    @Test void errorsExposeReviewAndStorageStatesWithoutAcceptingWrites() throws Exception {
        for (var item : List.of(new Object[]{"NOT_FOUND", 404}, new Object[]{"READ_ONLY", 403},
                new Object[]{"PREVIEW_CHANGED", 409}, new Object[]{"SOURCE_CHANGED", 409}, new Object[]{"INVALID_BUILDING_BLOCK", 422})) {
            doThrow(new CommandProblem((String)item[0], "buildingBlock", "Review again", List.of())).when(service).previewPublication(eq(TARGET), any());
            mvc.perform(post(BASE + "/publications/preview").with(user("alice").roles("ARCHITECT")).with(csrf())
                    .header("If-Match", "\"workspace-revision-0\"").contentType("application/json").content(BODY))
                    .andExpect(status().is((Integer)item[1])).andExpect(jsonPath("$.code").value(item[0]));
        }
        doThrow(new java.io.IOException("storage details")).when(service).previewPublication(eq(TARGET), any());
        mvc.perform(post(BASE + "/publications/preview").with(user("alice").roles("ARCHITECT")).with(csrf())
                .header("If-Match", "\"workspace-revision-0\"").contentType("application/json").content(BODY))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("GIT_UNAVAILABLE"));
        doThrow(new RevisionConflict(0, 1)).when(service).previewPublication(eq(TARGET), any());
        mvc.perform(post(BASE + "/publications/preview").with(user("alice").roles("ARCHITECT")).with(csrf())
                .header("If-Match", "\"workspace-revision-0\"").contentType("application/json").content(BODY))
                .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.currentRevision").value(1));
    }

    @Configuration @EnableWebMvc @EnableWebSecurity
    @Import({AuthorizationRulesConfigurer.class, ArchitectureBuildingBlockController.class})
    static class Fixture {
        @Bean ArchitectureBuildingBlockService service() { return mock(ArchitectureBuildingBlockService.class); }
        @Bean CatalogueDefinitionResolver catalogueDefinitionResolver() { return CatalogueDefinitionResolver.standard(); }
        @Bean WorkspaceResolver resolver() { return mock(WorkspaceResolver.class); }
        @Bean SecurityFilterChain chain(HttpSecurity http, AuthorizationRulesConfigurer rules) throws Exception {
            http.authorizeHttpRequests(rules::configure).exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, error) -> response.setStatus(401)));
            return http.build();
        }
    }
}
