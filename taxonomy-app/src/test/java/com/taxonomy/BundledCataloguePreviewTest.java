package com.taxonomy;

import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore;
import com.taxonomy.dto.CatalogueAnalysisPreview;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.testsupport.LocalTestLogin;
import com.taxonomy.workspace.model.RepositoryVisibility;
import com.taxonomy.workspace.service.ArchitectureRepositoryProvisioningService;
import com.taxonomy.workspace.service.RepositoryWorkspaceService;
import com.taxonomy.workspace.service.WorkspaceContextResolver;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"embedding.enabled=false", "embedding.allow-download=false", "llm.provider="})
@AutoConfigureMockMvc
@Tag("ci-app-shard-spring-context-a")
class BundledCataloguePreviewTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String REQUIREMENT = "Blogbeiträge über ein Content-Management-System veröffentlichen.";
    @Autowired MockMvc mvc;
    @Autowired ApplicationContext application;
    @Autowired ArchitectureRepositoryProvisioningService repositories;
    @Autowired RepositoryWorkspaceService workspaces;
    @Autowired CatalogueRelationPreparationStore preparations;

    @Test
    void freshWorkspaceCanInspectAndSubmitCatalogueEvidenceWithoutPreparingAnyPairs() throws Exception {
        String owner = "catalogue-starter-reader";
        try (var login = LocalTestLogin.open(application, owner, "USER", "ARCHITECT", "ADMIN")) {
            var repo = repositories.createRepository("Catalogue starter", "catalogue-starter-" + UUID.randomUUID(),
                    "", RepositoryVisibility.PRIVATE, owner, "main");
            String workspace = workspaces.createWorkingCopy(owner, repo.getRepositoryId(), repo.getDefaultBranch(),
                    "Catalogue starter", "").getWorkspaceId();
            String projection = "/api/architecture/relations/projection";
            var readiness = mvc.perform(get(projection + "/readiness").header(WorkspaceContextResolver.WORKSPACE_HEADER, workspace))
                    .andExpect(status().isOk()).andReturn().getResponse();
            var commit = JSON.readTree(readiness.getContentAsByteArray()).required("currentHeadCommit").asString();
            mvc.perform(post(projection + "/rebuild").with(csrf()).header("If-Match", readiness.getHeader("ETag"))
                    .header(WorkspaceContextResolver.WORKSPACE_HEADER, workspace)).andExpect(status().isOk());

            assertThat(preparations.latest()).isEmpty();
            var preview = preview(workspace, commit, Set.of("UA", "CR"), REQUIREMENT);
            var blog = preview.preparedFocus().hypotheses().stream()
                    .filter(h -> h.sourceCode().equals("UA-1074") && h.targetCode().equals("CR-1016"))
                    .findFirst().orElseThrow();
            assertThat(blog.relationType()).isEqualTo("USES");
            assertThat(blog.modelFingerprint()).isEqualTo(PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE);
            assertThat(blog.catalogueRevision()).isEqualTo(preview.catalogueRevision());
            assertThat(blog.evidence()).extracting(PreparedRelationGraph.Evidence::code)
                    .containsExactlyInAnyOrder("UA-1074", "CR-1016");
            assertThat(preview.relationships()).noneMatch(r -> r.sourceCode().equals("UA-1074")
                    && r.targetCode().equals("CR-1016"));
            var calendar = preview(workspace, commit, Set.of("UA", "CR"),
                    "Termine und Räume gemeinsam in einem vernetzten Kalender verwalten.");
            assertThat(calendar.preparedFocus().hypotheses()).anyMatch(h -> h.sourceCode().equals("UA-1168")
                    && h.targetCode().equals("CR-1012") && h.relationType().equals("USES"));
            var dateField = preview(workspace, commit, Set.of("UA", "CR"),
                    "Im Formular soll ein einzelnes Datumsfeld die Abgabefrist speichern.");
            if (dateField.preparedFocus() != null) {
                assertThat(dateField.preparedFocus().hypotheses()).noneMatch(h -> h.sourceCode().equals("UA-1168")
                        && h.targetCode().equals("CR-1012"));
            }
            var scoped = preview(workspace, commit, Set.of("UA"), REQUIREMENT);
            assertThat(scoped.nodes()).allMatch(n -> "UA".equals(n.taxonomyRoot()));
            if (scoped.preparedFocus() != null) assertThat(scoped.preparedFocus().hypotheses()).doesNotContain(blog);

            var proposal = postJson(workspace, "/api/proposals/from-prepared", Map.of(
                    "preparationId", blog.preparationId(), "hypothesisId", blog.id(), "catalogueRevision", blog.catalogueRevision()));
            assertThat(proposal.required("status").asString()).isEqualTo("PENDING");
            assertThat(JSON.treeToValue(proposal.required("preparedHypothesis"), PreparedRelationGraph.Hypothesis.class))
                    .isEqualTo(blog);
            assertThat(preparations.latest()).isEmpty();
        }
    }

    private CatalogueAnalysisPreview preview(String workspace, String commit, Set<String> roots, String requirement) throws Exception {
        var body = new CatalogueAnalysisPreview.Request(requirement, roots, commit, null);
        return JSON.treeToValue(postJson(workspace, "/api/analysis/preview", body), CatalogueAnalysisPreview.class);
    }

    private JsonNode postJson(String workspace, String path, Object body) throws Exception {
        var response = mvc.perform(post(path).with(csrf()).header(WorkspaceContextResolver.WORKSPACE_HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(body)))
                .andExpect(status().isOk()).andReturn().getResponse();
        return JSON.readTree(response.getContentAsByteArray());
    }
}
