package com.taxonomy.portfolio.service;

import com.taxonomy.dsl.ast.BlockAst;
import com.taxonomy.dsl.parser.TaxDslParser;
import com.taxonomy.portfolio.dto.PortfolioDtos.AggregatedTaxonomyNode;
import com.taxonomy.portfolio.model.PortfolioTypes.ActionStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.MappingOrigin;
import com.taxonomy.portfolio.model.PortfolioTypes.ReviewStatus;
import com.taxonomy.portfolio.model.RequirementAnalysisSnapshot;
import com.taxonomy.portfolio.model.RequirementElementMapping;
import com.taxonomy.portfolio.repository.ArchitectureProjectRepository;
import com.taxonomy.portfolio.repository.CurrentPortfolioElementMappingRow;
import com.taxonomy.portfolio.repository.ProjectRequirementRepository;
import com.taxonomy.portfolio.repository.ProjectRequirementVersionRepository;
import com.taxonomy.portfolio.repository.RequirementAnalysisSnapshotRepository;
import com.taxonomy.portfolio.repository.RequirementElementMappingRepository;
import com.taxonomy.portfolio.repository.RequirementSolutionLinkRepository;
import com.taxonomy.portfolio.repository.SolutionProductCandidateRepository;
import com.taxonomy.workspace.service.WorkspacePortfolioDocumentPort;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.taxonomy.portfolio.service.PortfolioSnapshotPayloadReadTest.Fixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Real read owners must retain mapping decisions without hydrating immutable result payloads. */
class PortfolioCurrentMappingReadTest {
    private static final Instant DIRECT_DECISION = Instant.parse("2026-10-17T06:00:17Z");
    private static final Instant PROPAGATED_DECISION = Instant.parse("2026-10-17T06:00:29Z");
    private static final List<String> PAYLOAD_COLUMNS = List.of(
            "analysis_payload", "gap_payload", "pattern_payload", "recommendation_payload");

    @Test
    void selectedSnapshotProjectionRetainsContentStatusAndExactScopeWithoutPayloadReads() {
        try (var f = new Fixture()) {
            var repository = new JpaRepositoryFactory(f.shared)
                    .getRepository(RequirementAnalysisSnapshotRepository.class);
            String scope = PortfolioScope.key("owner", f.scope);
            var ids = Set.copyOf(f.snapshotIds);
            f.resetReads();

            var selected = repository.findSelectedVersions(f.projectId, scope, ids);
            assertThat(selected).hasSize(2);
            var json = JsonMapper.builder().build();
            for (var row : selected) {
                assertThat(row.requirementId()).isEqualTo(f.requirementId);
                assertThat(row.versionId()).isEqualTo(f.versionId);
                assertThat(json.valueToTree(row).path("status").asString())
                        .as("Current-version provenance must not erase a saved partial result")
                        .isEqualTo("PARTIAL");
            }
            assertThat(repository.findSelectedVersions(f.otherProjectId, scope, ids)).isEmpty();
            assertThat(repository.findSelectedVersions(f.projectId, "foreign-scope", ids)).isEmpty();
            assertThat(repository.findSelectedVersions(f.projectId, null, ids)).isEmpty();
            assertNoSnapshotHydration(f);
        }
    }

    @Test
    void currentProjectionPreservesOrderingNullDecisionsAndExactProjectScope() {
        try (var f = new Fixture()) {
            replaceCurrentMappings(f);
            f.transaction(em -> {
                var current = em.find(RequirementAnalysisSnapshot.class, f.snapshotIds.get(1));
                // Insert the lexically first node last, with no reviewer decision or title.
                em.persist(new RequirementElementMapping(current, "BP-1100", null, "BP",
                        0, .125, .5, MappingOrigin.PROPAGATED, null, null, false));
            });
            f.factory.getCache().evictAllRegions();
            var repository = new JpaRepositoryFactory(f.shared)
                    .getRepository(RequirementElementMappingRepository.class);
            String scope = PortfolioScope.key("owner", f.scope);
            f.resetReads();

            assertThat(repository.findCurrentPortfolioMappingsForProject(f.projectId, scope)).containsExactly(
                    new CurrentPortfolioElementMappingRow(f.snapshotIds.get(1), f.requirementId, "REQ-1",
                            "BP-1100", null, "BP", 0, .125, .5, MappingOrigin.PROPAGATED,
                            ReviewStatus.PROPOSED, ActionStatus.UNDECIDED, null, null, null, null),
                    new CurrentPortfolioElementMappingRow(f.snapshotIds.get(1), f.requirementId, "REQ-1",
                            "BP-1200", "Direct capability", "BP", 73.25, .625, .875, MappingOrigin.DIRECT,
                            ReviewStatus.CONFIRMED, ActionStatus.REUSE, "Direct evidence <retained> & reviewed",
                            "reviewer-one", DIRECT_DECISION, "Keep the direct decision"),
                    new CurrentPortfolioElementMappingRow(f.snapshotIds.get(1), f.requirementId, "REQ-1",
                            "CP-2200", "Propagated service", "CP", 0, .375, .25, MappingOrigin.PROPAGATED,
                            ReviewStatus.PROPOSED, ActionStatus.CHANGE, "Different propagated evidence",
                            "reviewer-two", PROPAGATED_DECISION, "Keep the proposed change"));
            assertThat(repository.findCurrentPortfolioMappingsForProject(f.otherProjectId, scope)).isEmpty();
            assertThat(repository.findCurrentPortfolioMappingsForProject(f.projectId, "foreign-scope")).isEmpty();
            assertThat(repository.findCurrentPortfolioMappingsForProject(f.projectId, null)).isEmpty();
            assertNoSnapshotHydration(f);
        }
    }

    @Test
    void fragmentMappingsStayReviewableButDoNotDriveScoresOrUnreviewedGitChanges() {
        try (var f = new Fixture()) {
            replaceCurrentMappings(f);
            f.transaction(em -> {
                var current = em.find(RequirementAnalysisSnapshot.class, f.snapshotIds.get(1));
                for (String code : List.of("CP-3100", "CP-3200", "CP-3300")) {
                    var mapping = new RequirementElementMapping(current, code, "Fragment candidate", "CP",
                            0, 0, 0, MappingOrigin.FRAGMENT_PROPOSAL, null, "Source passage", false);
                    if (!"CP-3100".equals(code)) {
                        mapping.review("CP-3200".equals(code) ? ReviewStatus.CONFIRMED : ReviewStatus.REJECTED,
                                ActionStatus.UNDECIDED, null, "reviewer", "Manual review", DIRECT_DECISION);
                    }
                    em.persist(mapping);
                }
            });
            var repositories = new JpaRepositoryFactory(f.shared);
            var repository = repositories.getRepository(RequirementElementMappingRepository.class);
            String scope = PortfolioScope.key("owner", f.scope);
            assertThat(repository.findCurrentPortfolioMappingsForProject(f.projectId, scope))
                    .filteredOn(m -> m.mappingOrigin() == MappingOrigin.FRAGMENT_PROPOSAL)
                    .extracting(CurrentPortfolioElementMappingRow::reviewStatus)
                    .containsExactly(ReviewStatus.PROPOSED, ReviewStatus.CONFIRMED, ReviewStatus.REJECTED);
            assertThat(repository.findCurrentProposalInputsForProject(f.projectId, scope))
                    .extracting(m -> m.nodeCode()).containsExactly("BP-1200", "CP-2200");

            var service = f.proxy(new PortfolioGitService(f.projects,
                    repositories.getRepository(ArchitectureProjectRepository.class),
                    repositories.getRepository(ProjectRequirementRepository.class),
                    repositories.getRepository(ProjectRequirementVersionRepository.class),
                    repository, mock(WorkspacePortfolioDocumentPort.class)));
            String contributed = service.contributeTo("", "owner", f.scope);
            assertThat(contributed).doesNotContain("CP-3100");
            assertThat(new TaxDslParser().parse(contributed).getBlocks())
                    .filteredOn(block -> "mapping".equals(block.getKind()) && "FRAGMENT_PROPOSAL".equals(block.property("x-origin")))
                    .hasSize(2).allSatisfy(mapping -> {
                        assertThat(mapping.property("x-decision-by")).isEqualTo("reviewer");
                        assertThat(mapping.property("x-decision-at")).isNotBlank();
                        assertThat(mapping.property("score")).isNull();
                        assertThat(mapping.property("x-relevance")).isNull();
                        assertThat(mapping.property("x-confidence")).isNull();
                    }).extracting(mapping -> mapping.getHeaderTokens().get(2), mapping -> mapping.property("x-review-status"))
                    .containsExactlyInAnyOrder(tuple("CP-3200", "CONFIRMED"), tuple("CP-3300", "REJECTED"));
        }
    }

    @Test
    void gitContributionRetainsCurrentMappingDecisionsWithoutLoadingSnapshotPayloads() {
        try (var f = new Fixture()) {
            replaceCurrentMappings(f);
            var repositories = new JpaRepositoryFactory(f.shared);
            var service = f.proxy(new PortfolioGitService(f.projects,
                    repositories.getRepository(ArchitectureProjectRepository.class),
                    repositories.getRepository(ProjectRequirementRepository.class),
                    repositories.getRepository(ProjectRequirementVersionRepository.class),
                    repositories.getRepository(RequirementElementMappingRepository.class),
                    mock(WorkspacePortfolioDocumentPort.class)));

            f.resetReads();
            String contributed = service.contributeTo("", "owner", f.scope);

            List<BlockAst> mappings = new TaxDslParser().parse(contributed).getBlocks().stream()
                    .filter(block -> "mapping".equals(block.getKind())).toList();
            assertThat(mappings).hasSize(2);
            assertThat(contributed).contains("Original requirement text")
                    .doesNotContain(f.snapshotIds.getFirst(), "BP-1000");

            BlockAst direct = mappings.getFirst();
            assertThat(direct.getHeaderTokens()).containsExactly("READ__REQ-1", "->", "BP-1200");
            assertThat(direct.property("source")).isEqualTo(f.snapshotIds.get(1));
            assertThat(direct.property("score")).isEqualTo("73.25");
            assertThat(direct.property("x-relevance")).isEqualTo("0.625");
            assertThat(direct.property("x-confidence")).isEqualTo("0.875");
            assertThat(direct.property("x-origin")).isEqualTo("DIRECT");
            assertThat(direct.property("x-review-status")).isEqualTo("CONFIRMED");
            assertThat(direct.property("x-action-status")).isEqualTo("REUSE");
            assertThat(direct.property("x-evidence")).isEqualTo("Direct evidence <retained> & reviewed");
            assertThat(direct.property("x-decision-by")).isEqualTo("reviewer-one");
            assertThat(direct.property("x-decision-at")).isEqualTo("2026-10-17T06:00:17Z");
            assertThat(direct.property("x-decision-comment")).isEqualTo("Keep the direct decision");
            assertThat(direct.property("x-portfolio-managed")).isEqualTo("true");

            BlockAst propagated = mappings.get(1);
            assertThat(propagated.getHeaderTokens()).containsExactly("READ__REQ-1", "->", "CP-2200");
            assertThat(propagated.property("source")).isEqualTo(f.snapshotIds.get(1));
            assertThat(propagated.property("score")).isEqualTo("0");
            assertThat(propagated.property("x-relevance")).isEqualTo("0.375");
            assertThat(propagated.property("x-confidence")).isEqualTo("0.25");
            assertThat(propagated.property("x-origin")).isEqualTo("PROPAGATED");
            assertThat(propagated.property("x-review-status")).isEqualTo("PROPOSED");
            assertThat(propagated.property("x-action-status")).isEqualTo("CHANGE");
            assertThat(propagated.property("x-evidence")).isEqualTo("Different propagated evidence");
            assertThat(propagated.property("x-decision-by")).isEqualTo("reviewer-two");
            assertThat(propagated.property("x-decision-at")).isEqualTo("2026-10-17T06:00:29Z");
            assertThat(propagated.property("x-decision-comment")).isEqualTo("Keep the proposed change");
            assertThat(propagated.property("x-portfolio-managed")).isEqualTo("true");

            assertNoSnapshotHydration(f);
        }
    }

    @Test
    void portfolioAggregationRetainsCurrentMappingValuesWithoutLoadingSnapshotPayloads() {
        try (var f = new Fixture()) {
            replaceCurrentMappings(f);
            var repositories = new JpaRepositoryFactory(f.shared);
            // These independent parts of the portfolio are empty. The project, requirements,
            // versions, current mappings and snapshot provenance all use real JPA repositories.
            var solutions = mock(SolutionPortfolioService.class);
            var conflicts = mock(ProjectConflictService.class);
            var links = mock(RequirementSolutionLinkRepository.class);
            var candidates = mock(SolutionProductCandidateRepository.class);
            when(solutions.listProjectSolutions(f.projectId, "owner", f.scope)).thenReturn(List.of());
            when(conflicts.list(f.projectId, "owner", f.scope)).thenReturn(List.of());
            when(links.findByProjectId(f.projectId)).thenReturn(List.of());
            when(candidates.findByProjectId(f.projectId)).thenReturn(List.of());
            var service = f.proxy(new PortfolioAggregationService(f.projects, solutions, conflicts,
                    repositories.getRepository(RequirementElementMappingRepository.class), links, candidates,
                    repositories.getRepository(RequirementAnalysisSnapshotRepository.class), 30));

            f.resetReads();
            var portfolio = service.build(f.projectId, "owner", f.scope);

            assertThat(portfolio.project().id()).isEqualTo(f.projectId);
            assertThat(portfolio.requirements()).singleElement().satisfies(requirement -> {
                assertThat(requirement.id()).isEqualTo(f.requirementId);
                assertThat(requirement.requirementKey()).isEqualTo("REQ-1");
                assertThat(requirement.currentAnalysisSnapshotId()).isEqualTo(f.snapshotIds.get(1));
            });
            assertThat(portfolio.taxonomyNodes()).containsExactly(
                    new AggregatedTaxonomyNode("BP-1200", "Direct capability", "BP", 1, .625, 73.25,
                            List.of("REQ-1"), List.of(f.snapshotIds.get(1)), Map.of(ActionStatus.REUSE, 1)),
                    new AggregatedTaxonomyNode("CP-2200", "Propagated service", "CP", 1, .375, 0,
                            List.of("REQ-1"), List.of(f.snapshotIds.get(1)), Map.of(ActionStatus.CHANGE, 1)));
            assertThat(portfolio.requirementTaxonomyMatrix().rows()).containsExactly("REQ-1");
            assertThat(portfolio.requirementTaxonomyMatrix().columns()).containsExactly("BP-1200", "CP-2200");
            assertThat(portfolio.requirementTaxonomyMatrix().values()).isEqualTo(Map.of(
                    "REQ-1", Map.of("BP-1200", 73.25, "CP-2200", 37.5)));
            assertThat(portfolio.selectedSnapshotVersionIds()).isEqualTo(Map.of(f.requirementId, f.versionId));
            assertThat(JsonMapper.builder().build().valueToTree(portfolio)
                    .path("selectedSnapshotStatuses").path(f.requirementId.toString()).asString())
                    .as("The overview must receive the selected snapshot's actual partial status")
                    .isEqualTo("PARTIAL");

            assertNoSnapshotHydration(f);
        }
    }

    private static void replaceCurrentMappings(Fixture f) {
        // The fixture retains the first snapshot's BP-1000 mapping as an excluded historical row.
        // Commit this setup before either owner starts its own transaction, so managed seed
        // entities cannot conceal secondary SELECTs during the measured read.
        f.transaction(em -> {
            String scopeKey = PortfolioScope.key("owner", f.scope);
            em.createQuery("delete from RequirementElementMapping mapping "
                            + "where mapping.snapshotId = :snapshot and mapping.scopeKey = :scope")
                    .setParameter("snapshot", f.snapshotIds.get(1))
                    .setParameter("scope", scopeKey).executeUpdate();
            var current = em.find(RequirementAnalysisSnapshot.class, f.snapshotIds.get(1));
            var direct = new RequirementElementMapping(current, "BP-1200", "Direct capability", "BP",
                    73.25, .625, .875, MappingOrigin.DIRECT, "BP/BP-1200", "Direct current mapping", true);
            direct.review(ReviewStatus.CONFIRMED, ActionStatus.REUSE,
                    "Direct evidence <retained> & reviewed", "reviewer-one", "Keep the direct decision", DIRECT_DECISION);
            em.persist(direct);
            var propagated = new RequirementElementMapping(current, "CP-2200", "Propagated service", "CP",
                    0, .375, .25, MappingOrigin.PROPAGATED, "CP/CP-2200", "Propagated current mapping", false);
            propagated.review(ReviewStatus.PROPOSED, ActionStatus.CHANGE,
                    "Different propagated evidence", "reviewer-two", "Keep the proposed change", PROPAGATED_DECISION);
            em.persist(propagated);
        });
        f.factory.getCache().evictAllRegions();
    }

    private static void assertNoSnapshotHydration(Fixture f) {
        List<String> payloadReads = f.sql.stream()
                .map(sql -> sql.toLowerCase(Locale.ROOT))
                .filter(sql -> PAYLOAD_COLUMNS.stream().anyMatch(sql::contains)).toList();
        assertAll("Current mapping reads must stay scalar",
                () -> assertThat(payloadReads)
                        .as("Owner SELECTs must not read any of the four immutable snapshot payload columns")
                        .isEmpty(),
                () -> assertThat(f.factory.getStatistics()
                        .getEntityStatistics(RequirementAnalysisSnapshot.class.getName()).getLoadCount())
                        .as("Current mapping reads must not hydrate complete snapshot entities").isZero(),
                () -> assertThat(f.factory.getStatistics()
                        .getEntityStatistics(RequirementElementMapping.class.getName()).getLoadCount())
                        .as("Current mapping reads must not hydrate mutable mapping entities").isZero());
    }
}
