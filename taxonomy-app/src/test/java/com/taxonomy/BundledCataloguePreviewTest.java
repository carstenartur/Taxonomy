package com.taxonomy;

import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore;
import com.taxonomy.catalog.snapshot.CataloguePreviewRelationIndex;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.CatalogueSourceIdentity;
import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.CandidateCohort;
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

import java.util.List;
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
    @Autowired JsonMapper applicationJson;
    @Autowired ApplicationContext application;
    @Autowired ArchitectureRepositoryProvisioningService repositories;
    @Autowired RepositoryWorkspaceService workspaces;
    @Autowired CatalogueRelationPreparationStore preparations;
    @Autowired CatalogueSnapshotService catalogue;
    @Autowired CataloguePreviewRelationIndex relations;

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
            String releaseUri = "/api/admin/catalogue-relations/preparations/release";
            var release = JSON.readTree(mvc.perform(get(releaseUri)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsByteArray());
            assertThat(release.required("catalogueNodes").intValue()).isEqualTo(2564);
            assertThat(release.required("businessProcesses").intValue()).isEqualTo(408);
            assertThat(release.required("processesWithSourceReference").intValue()).isEqualTo(383);
            assertThat(release.required("nispMatches").intValue()).isEqualTo(128);
            var index = JSON.readTree(mvc.perform(get(releaseUri + "/index")).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsByteArray());
            assertThat(index.required("publishedRelations")).isEqualTo(release.required("publishedRelations"));
            var crm = preview(workspace, commit, Set.of("BP", "IP"),
                    "Das Kundenbeziehungsmanagement verwendet den aktuellen IT-Servicekatalog und bestehende Dienstgütevereinbarungen.");
            var customerCatalogue = crm.preparedFocus().hypotheses().stream()
                    .filter(h -> h.sourceCode().equals("BP-1246") && h.targetCode().equals("IP-1472"))
                    .findFirst().orElseThrow();
            assertThat(customerCatalogue.relationType()).isEqualTo("CONSUMES");
            assertThat(customerCatalogue.publications()).anyMatch(p -> p.locator().contains("PR7"));
            var crmProposal = postJson(workspace, "/api/proposals/from-prepared", Map.of(
                    "preparationId", customerCatalogue.preparationId(), "hypothesisId", customerCatalogue.id(),
                    "catalogueRevision", customerCatalogue.catalogueRevision()));
            assertThat(JSON.treeToValue(crmProposal.required("preparedHypothesis"), PreparedRelationGraph.Hypothesis.class))
                    .isEqualTo(customerCatalogue);
            var preview = preview(workspace, commit, Set.of("UA", "CR"), REQUIREMENT);
            var blog = preview.preparedFocus().hypotheses().stream()
                    .filter(h -> h.sourceCode().equals("UA-1074") && h.targetCode().equals("CR-1016"))
                    .findFirst().orElseThrow();
            var local = new PreparedRelationGraph.Hypothesis(blog.id(), blog.sourceCode(), blog.sourceUuid(),
                    blog.targetCode(), blog.targetUuid(), blog.relationType(), blog.evidence(), blog.conditions(),
                    blog.rationale(), blog.preparationId(), blog.catalogueRevision(), "local-model", blog.policyFingerprint());
            assertThat(applicationJson.valueToTree(local).has("english")).isFalse();
            assertThat(applicationJson.valueToTree(blog).hasNonNull("english")).isTrue();
            assertThat(mvc.perform(get("/")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                    .contains("data-bundled-editorial-source=\"" + PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE + "\"");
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

            checkShippedProfileDirections(new CatalogueSourceIdentity(repo.getRepositoryId(), workspace,
                    repo.getDefaultBranch(), commit), preview.catalogueRevision());

            var proposal = postJson(workspace, "/api/proposals/from-prepared", Map.of(
                    "preparationId", blog.preparationId(), "hypothesisId", blog.id(), "catalogueRevision", blog.catalogueRevision()));
            assertThat(proposal.required("status").asString()).isEqualTo("PENDING");
            assertThat(JSON.treeToValue(proposal.required("preparedHypothesis"), PreparedRelationGraph.Hypothesis.class))
                    .isEqualTo(blog);
            assertThat(preparations.latest()).isEmpty();
        }
    }

    private void checkShippedProfileDirections(CatalogueSourceIdentity source, String revision) {
        var roots = Set.of("CP", "CR", "BR", "BP");
        var captured = catalogue.captureRevision(source, revision, roots);
        var anchors = Set.of("CP-1125", "BR-1005");
        var matches = captured.stream().flatMap(root -> root.nodes().stream()).filter(n -> anchors.contains(n.code()))
                .map(n -> new CatalogueAnalysisPreview.Node(n.code(), n.parentCode(), n.taxonomyRoot(), n.nameEn(), n.nameDe(),
                        100d, n.analysisRole(), true, n.sortOrder())).toList();
        assertThat(matches).hasSize(2);
        var ranking = new CatalogueAnalysisPreview.Ranking("CATALOGUE_LEXICAL", matches, List.of());
        var bundled = preparations.readCurrent(captured, anchors).orElseThrow().hypotheses();
        var realization = bundled.stream().filter(h -> h.sourceCode().equals("CP-1125") && h.targetCode().equals("CR-1025")
                && h.relationType().equals("REALIZES")).findFirst().orElseThrow();
        var assignment = bundled.stream().filter(h -> h.sourceCode().equals("BR-1005") && h.targetCode().equals("BP-1171")
                && h.relationType().equals("ASSIGNED_TO")).findFirst().orElseThrow();
        var profile = new AnalysisModelBinding.Reference("contract", "federal", null, null, Map.of(
                "rule", AdmbwFffmlvProfile.ID, "role", "binding", "scope", "architecture", "edition", "2", "section", "C1-S1"));
        var standard = testBinding(source, revision, roots, "1", List.of());
        var strict = testBinding(source, revision, roots, "2", List.of(profile));
        var decided = testBinding(source, revision, roots, "3", List.of(profile));
        assertThat(relations.open(standard, captured, List.of()).expand(ranking, roots, 32).preparedFocus().hypotheses())
                .contains(realization, assignment);
        assertThat(relations.open(strict, captured, List.of()).expand(ranking, roots, 32).preparedFocus().hypotheses())
                .contains(realization).doesNotContain(assignment);
        var rejected = new CatalogueAnalysisPreview.Relationship(realization.sourceCode(), realization.targetCode(),
                realization.relationType(), "project review", "rejected", false);
        var project = new CataloguePreviewRelationIndex.ProjectRelation(rejected, "CP", "CR",
                realization.sourceUuid(), realization.targetUuid());
        var reviewed = relations.open(decided, captured, List.of(project));
        assertThat(reviewed.rejectedWithin(Set.of(realization.sourceCode(), realization.targetCode())))
                .containsExactly(new CandidateCohort.RejectedRelation(realization.sourceCode(),
                        realization.targetCode(), realization.relationType()));
        var focus = reviewed.expand(ranking, roots, 32).preparedFocus();
        if (focus != null) assertThat(focus.hypotheses()).doesNotContain(realization, assignment);
    }

    private static AnalysisModelBinding testBinding(CatalogueSourceIdentity source, String revision, Set<String> roots,
            String digestDigit, List<AnalysisModelBinding.Reference> references) {
        return new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, source.repositoryId(), source.workspaceId(),
                source.branch(), source.sourceCommit(), 1L, "WORKSPACE_REVISION", digestDigit.repeat(64), revision,
                CatalogueDefinition.standard().spec().version(), roots, AnalysisScope.full(), "1", Map.of(),
                references, Set.of(), null);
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
