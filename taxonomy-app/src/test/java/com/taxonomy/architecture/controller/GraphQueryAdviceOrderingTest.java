package com.taxonomy.architecture.controller;

import com.taxonomy.architecture.service.ApqcHierarchyService;
import com.taxonomy.architecture.service.ArchitectureGraphQueryService;
import com.taxonomy.architecture.service.EnrichedImpactService;
import com.taxonomy.relations.service.RelationBranchProjectionReadinessService.ReadinessState;
import com.taxonomy.relations.service.RelationProjectionReadService.RelationProjectionUnavailableException;
import com.taxonomy.shared.config.GlobalExceptionHandler;
import com.taxonomy.workspace.controller.ExplicitRepositoryReadSelection;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The application's catch-all must not hide the graph's unavailable-source contract. */
class GraphQueryAdviceOrderingTest {
    private static final String COMMIT = "a".repeat(40);
    private static final String ADVANCED = "b".repeat(40);
    private static final String PRIVATE_DETAIL = "private backend diagnostic / database.internal";
    private static final RepositoryContext CONTEXT =
            RepositoryContext.workspace("repo", "workspace", "draft", "alice");
    private static final Query ENRICHED = new Query("enriched-failure-impact", 2);

    static Stream<Arguments> unavailableQueries() {
        return Stream.of(
                new UnavailableSource(ReadinessState.NOT_BUILT, 409, "MISSING", COMMIT, 0),
                new UnavailableSource(ReadinessState.STALE, 409, "STALE", ADVANCED, 2),
                new UnavailableSource(ReadinessState.CORRUPT, 409, "FAILED", COMMIT, 1),
                new UnavailableSource(ReadinessState.BRANCH_MISSING, 404, "MISSING", null, 0))
                .flatMap(source -> Stream.of(new Query("upstream", 1), new Query("downstream", 2), ENRICHED)
                        .flatMap(query -> Stream.of(Arguments.of(source, query, false),
                                Arguments.of(source, query, true))));
    }

    @ParameterizedTest
    @MethodSource("unavailableQueries")
    void unavailableGraphSourcesKeepTheirBoundedStatusAndIdentityInEitherAdviceOrder(
            UnavailableSource source, Query query, boolean domainFirst) throws Exception {
        var failure = new RelationProjectionUnavailableException(
                CONTEXT, source.projection(), source.head(), null, source.pending());
        failure.initCause(new IllegalStateException(PRIVATE_DETAIL));

        var result = mvc(failure, domainFirst).perform(request(query))
                .andExpect(status().is(source.httpStatus()))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Taxonomy-Repository", "repo"))
                .andExpect(header().string("X-Taxonomy-Workspace-Id", "workspace"))
                .andExpect(header().string("X-Taxonomy-Branch", "draft"))
                .andExpect(header().string("X-Taxonomy-Source-State", source.sourceState()))
                .andExpect(header().string("X-Taxonomy-Relation-Projection-State", source.projection().name()))
                .andExpect(jsonPath("$.status").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.evidence").doesNotExist());
        if (source.head() == null) result.andExpect(header().doesNotExist("X-Taxonomy-Commit"));
        else result.andExpect(header().string("X-Taxonomy-Commit", source.head()));
        if (source.pending() == 0) result.andExpect(header().doesNotExist("X-Taxonomy-Relation-Pending-Recovery"));
        else result.andExpect(header().string("X-Taxonomy-Relation-Pending-Recovery", Long.toString(source.pending())));
        assertThat(result.andReturn().getResponse().getContentAsString())
                .doesNotContain(PRIVATE_DETAIL, "RelationProjectionUnavailableException");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unexpectedGraphFailuresStillReachTheSanitizedGlobalFallback(boolean domainFirst) throws Exception {
        var result = mvc(new UnsupportedOperationException(PRIVATE_DETAIL), domainFirst)
                .perform(request(ENRICHED))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(header().doesNotExist("X-Taxonomy-Source-State"))
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain(PRIVATE_DETAIL);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sourceAuthorizationFailuresStillReachTheGlobalForbiddenHandler(boolean domainFirst) throws Exception {
        var result = mvc(new AccessDeniedException(PRIVATE_DETAIL), domainFirst)
                .perform(request(ENRICHED))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(header().doesNotExist("X-Taxonomy-Source-State"))
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain(PRIVATE_DETAIL);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unrelatedControllersRemainOutsideTheScopedIllegalStateHandler(boolean domainFirst) throws Exception {
        var result = mvc(new UnsupportedOperationException(PRIVATE_DETAIL), domainFirst)
                .perform(get("/advice-test/unrelated"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(header().doesNotExist("X-Taxonomy-Source-State"))
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain(PRIVATE_DETAIL);
    }

    private static MockHttpServletRequestBuilder request(Query query) {
        return get("/api/graph/node/BP-1128/" + query.route())
                .param("repositoryId", "repo").param("workspaceId", "workspace")
                .param("branch", "draft").param("commitId", COMMIT)
                .param("maxHops", Integer.toString(query.hops()));
    }

    private static MockMvc mvc(RuntimeException failure, boolean domainFirst) {
        // Only the external source/service boundary is substituted; source selection,
        // real endpoint methods and both competing application advice classes run.
        var resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveCurrentRepositoryContextForRead()).thenReturn(CONTEXT);
        var graph = mock(ArchitectureGraphQueryService.class);
        when(graph.findUpstream(CONTEXT, COMMIT, "BP-1128", 1)).thenThrow(failure);
        when(graph.findDownstream(CONTEXT, COMMIT, "BP-1128", 2)).thenThrow(failure);
        var enriched = mock(EnrichedImpactService.class);
        when(enriched.findEnrichedFailureImpact(CONTEXT, COMMIT, "BP-1128", 2)).thenThrow(failure);
        var controller = new GraphQueryApiController(graph, enriched, mock(ApqcHierarchyService.class),
                new ExplicitRepositoryReadSelection(resolver));
        var global = new GlobalExceptionHandler(new StaticMessageSource());
        var domain = new ObligationApiErrors();
        Object[] advice = domainFirst ? new Object[] {domain, global} : new Object[] {global, domain};
        return MockMvcBuilders.standaloneSetup(controller, new UnrelatedController())
                .setControllerAdvice(advice).build();
    }

    private record Query(String route, int hops) {}
    private record UnavailableSource(ReadinessState projection, int httpStatus, String sourceState,
                                     String head, long pending) {}

    @RestController
    static class UnrelatedController {
        @GetMapping("/advice-test/unrelated")
        void fail() {
            throw new IllegalStateException(PRIVATE_DETAIL);
        }
    }
}
