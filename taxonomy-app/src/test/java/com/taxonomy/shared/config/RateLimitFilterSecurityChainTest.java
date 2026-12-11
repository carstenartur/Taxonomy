package com.taxonomy.shared.config;

import com.taxonomy.support.AnalysisCatalogueSourceFixture;
import com.taxonomy.security.repository.UserRepository;
import com.taxonomy.security.service.DatabaseUserDetailsService;
import com.taxonomy.security.service.UserManagementService;
import com.taxonomy.preferences.PreferencesService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Proves the productive form-login chain authorizes before consuming LLM quota. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:hsqldb:mem:rate-limit-security-chain",
    "llm.mock=true",
    "taxonomy.rate-limit.per-minute=1",
    "taxonomy.init.async=false",
    "taxonomy.git.bootstrap=false"
})
@Tag("ci-app-shard-spring-context-b")
class RateLimitFilterSecurityChainTest implements AnalysisCatalogueSourceFixture {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository users;

    @Autowired
    private UserManagementService accounts;

    @Autowired
    private DatabaseUserDetailsService authentication;

    @Autowired
    private RateLimitFilter rateLimitFilter;

    @Autowired
    private FilterRegistrationBean<RateLimitFilter> rateLimitRegistration;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    private FilterChainProxy securityFilterChain;

    @MockitoBean
    private PreferencesService preferencesService;

    @BeforeEach
    void configureLimit() {
        when(preferencesService.getInt(
                eq("rate-limit.per-minute"), anyInt())).thenReturn(1);
        rateLimitFilter.clearCounters();

    }

    @Test
    void limiterRunsExactlyOnceAfterAuthorizationAndNotAsAContainerFilter() {
        List<Filter> filters = securityFilterChain.getFilters("/api/analyze-node");

        int authorizationIndex = indexOf(filters, AuthorizationFilter.class);
        int limiterIndex = filters.indexOf(rateLimitFilter);

        assertThat(rateLimitRegistration.isEnabled()).isFalse();
        assertThat(authorizationIndex).isGreaterThanOrEqualTo(0);
        assertThat(limiterIndex).isGreaterThan(authorizationIndex);
        assertThat(filters.stream().filter(rateLimitFilter::equals)).hasSize(1);
    }

    @Test
    void unauthenticatedRequestIsRejectedBeforeLimiterAllocatesState()
            throws Exception {
        mockMvc.perform(get("/api/analyze-node")
                        .param("parentCode", "BP")
                        .param("businessText", "resilient communications"))
                .andExpect(status().isUnauthorized());

        assertThat(rateLimitFilter.trackedPrincipalCount()).isZero();
    }

    @Test
    void invalidCsrfMutationDoesNotConsumeOrAllocateQuota() throws Exception {
        mockMvc.perform(post("/api/analyze")
                        .with(user("alice").roles("USER"))
                        .with(csrf().useInvalidToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessText\":\"resilient communications\"}"))
                .andExpect(status().isForbidden());

        assertThat(rateLimitFilter.trackedPrincipalCount()).isZero();
    }

    @Test
    void administratorWithoutAnalysisPermissionDoesNotConsumeOrAllocateQuota() throws Exception {
        mockMvc.perform(get("/api/analyze-node")
                        .with(user("operator").roles("ADMIN"))
                        .param("parentCode", "BP")
                        .param("businessText", "resilient communications"))
                .andExpect(status().isForbidden());

        assertThat(rateLimitFilter.trackedPrincipalCount()).isZero();
    }

    @Test
    void forwardingHeaderCannotResetAuthenticatedPrincipalBudget()
            throws Exception {
        analyzeNode("", "alice", "203.0.113.10")
                .andExpect(status().isOk());
        analyzeNode("", "alice", "203.0.113.99")
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void authenticatedPrincipalsBehindOnePeerHaveIndependentBudgets()
            throws Exception {
        analyzeNode("", "alice", "203.0.113.10")
                .andExpect(status().isOk());
        analyzeNode("", "bob", "203.0.113.10")
                .andExpect(status().isOk());
    }

    @Test
    void servletContextPathReceivesTheSamePrincipalQuota() throws Exception {
        analyzeNode("/taxonomy", "alice", "203.0.113.10")
                .andExpect(status().isOk());
        analyzeNode("/taxonomy", "alice", "203.0.113.99")
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void previewExplanationUsesTheExistingAuthorizedPrincipalQuota() throws Exception {
        analyzeNode("/taxonomy", "alice", "203.0.113.10")
                .andExpect(status().isOk());
        mockMvc.perform(post("/taxonomy/api/analysis/preview/justify")
                        .contextPath("/taxonomy").servletPath("/api/analysis/preview/justify")
                        .with(user(authentication.loadUserByUsername("rate-limit-alice")))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isTooManyRequests());
        assertThat(rateLimitFilter.trackedPrincipalCount()).isOne();
    }

    private ResultActions analyzeNode(
            String contextPath,
            String username,
            String forwardedFor) throws Exception {
        String account = "rate-limit-" + username;
        if (users.findByUsername(account).isEmpty()) {
            accounts.createUser(Map.of("username", account, "roles", List.of("ROLE_USER")),
                    java.util.UUID.randomUUID().toString(), "rate-limit-test");
        }
        String requestPath = contextPath + "/api/analyze-node";
        var request = get(requestPath)
                .with(user(authentication.loadUserByUsername(account)))
                .header("X-Forwarded-For", forwardedFor)
                .param("parentCode", "BP")
                .param("businessText", "resilient communications");
        if (!contextPath.isEmpty()) {
            request.contextPath(contextPath).servletPath("/api/analyze-node");
        }
        return mockMvc.perform(request);
    }

    private static int indexOf(List<Filter> filters, Class<? extends Filter> type) {
        for (int index = 0; index < filters.size(); index++) {
            if (type.isInstance(filters.get(index))) {
                return index;
            }
        }
        return -1;
    }
}
