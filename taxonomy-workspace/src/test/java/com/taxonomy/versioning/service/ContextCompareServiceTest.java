package com.taxonomy.versioning.service;

import com.taxonomy.dsl.diff.ModelDiff;
import com.taxonomy.dsl.model.ArchitectureElement;
import com.taxonomy.dsl.model.ArchitectureRelation;
import com.taxonomy.dsl.requirements.RequirementRealization;
import com.taxonomy.workspace.storage.DslGitRepository;
import com.taxonomy.workspace.storage.DslGitRepositoryFactory;
import com.taxonomy.dto.ContextComparison;
import com.taxonomy.dto.ContextComparison.DiffSummary;
import com.taxonomy.dto.ContextMode;
import com.taxonomy.dto.ContextRef;
import com.taxonomy.dto.SemanticChange;
import com.taxonomy.versioning.controller.ContextNavigationController;
import com.taxonomy.workspace.controller.WorkspaceController;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceManager;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/**
 * Unit tests for {@link ContextCompareService}.
 *
 * <p>Uses an in-memory DslGitRepository — no Spring context required.
 */
class ContextCompareServiceTest {

    private DslGitRepository gitRepo;
    private ContextCompareService compareService;

    private static final String DSL_V1 = """
            meta {
              language: "taxdsl";
              version: "2.0";
              namespace: "test";
            }

            element CP-1023 type Capability {
              title: "Secure Voice";
            }
            """;

    private static final String DSL_V2 = """
            meta {
              language: "taxdsl";
              version: "2.0";
              namespace: "test";
            }

            element CP-1023 type Capability {
              title: "Secure Voice Communications";
            }

            element CP-1024 type Capability {
              title: "Network Management";
            }
            """;
    private static final String REQUIREMENT_TEXT = "Use the ledger for billing";
    private static final String REQUIREMENT_HASH = RequirementRealization.textHash(REQUIREMENT_TEXT);
    private static final String ORIGINAL_RELATION = "billing USES ledger";
    private static final String REVERSED_RELATION = "ledger USES billing";

    @BeforeEach
    void setUp() {
        var factory = new DslGitRepositoryFactory(null);
        gitRepo = factory.getSystemRepository();
        compareService = new ContextCompareService(factory);
    }

    @Test
    void compareIdenticalCommitsReturnsEmpty() throws IOException {
        String commit = gitRepo.commitDsl("draft", DSL_V1, "alice", "initial");

        ContextRef left = buildRef("draft", commit);
        ContextRef right = buildRef("draft", commit);

        ContextComparison result = compareService.compareContexts(left, right);

        assertNotNull(result);
        assertEquals(0, result.summary().totalChanges());
        assertTrue(result.changes().isEmpty());
    }

    @Test
    void compareDifferentCommitsShowsChanges() throws IOException {
        String commit1 = gitRepo.commitDsl("draft", DSL_V1, "alice", "v1");
        String commit2 = gitRepo.commitDsl("draft", DSL_V2, "bob", "v2");

        ContextRef left = buildRef("draft", commit1);
        ContextRef right = buildRef("draft", commit2);

        ContextComparison result = compareService.compareContexts(left, right);

        assertNotNull(result);
        assertTrue(result.summary().totalChanges() > 0);
        assertFalse(result.changes().isEmpty());
    }

    @Test
    void compareBranchesReturnsComparison() throws IOException {
        String leftCommit = gitRepo.commitDsl("draft", DSL_V1, "alice", "v1");
        gitRepo.createBranch("feature", "draft");
        String rightCommit = gitRepo.commitDsl("feature", DSL_V2, "bob", "v2");

        ContextRef left = buildRef("draft", null);
        ContextRef right = buildRef("feature", null);

        ContextComparison result = compareService.compareBranches(left, right);

        assertEquals(leftCommit, result.left().commitId());
        assertEquals(rightCommit, result.right().commitId());
        assertEquals(1, result.summary().elementsAdded());
    }

    @Test
    void oneReversedRelationProducesOneFindingWithEachExactReviewedVersion() throws IOException {
        String source = reviewedDsl("billing-req", 2, reviewedDsl("fin-req", 3, architecture()));
        String from = gitRepo.commitDsl("draft", source, "alice", "Source reviewed");
        gitRepo.createBranch("feature", "draft");
        String to = gitRepo.commitDsl("feature", reverse(source), "bob", "Reverse the reviewed relationship");

        var comparison = compareService.compareBranches(buildRef("draft", null), buildRef("feature", null));

        assertEquals(1, comparison.findings().size());
        var finding = comparison.findings().getFirst();
        assertEquals("REVIEWED_RELATION_REVERSED", finding.code());
        assertEquals(from, finding.sourceCommit());
        assertEquals(to, finding.targetCommit());
        assertEquals(new ContextComparison.RelationIdentity("relation:billing USES ledger", "billing", "USES", "ledger"),
                finding.beforeRelation());
        assertEquals(new ContextComparison.RelationIdentity("relation:ledger USES billing", "ledger", "USES", "billing"),
                finding.afterRelation());
        assertEquals(List.of(new ContextComparison.ReviewedRequirementVersion("billing-req", 2, REQUIREMENT_HASH),
                new ContextComparison.ReviewedRequirementVersion("fin-req", 3, REQUIREMENT_HASH)), finding.reviewedRequirements());
        assertEquals(1, comparison.summary().relationsAdded());
        assertEquals(1, comparison.summary().relationsRemoved());
        assertTrue(comparison.rawDslDiff().contains("+relation ledger USES billing"));
    }

    @Test
    void formattingOnlyCommitChangesTextButProducesNoFinding() throws IOException {
        String source = reviewedDsl("fin-req", 3, architecture());
        String from = gitRepo.commitDsl("draft", source, "alice", "Source reviewed");
        gitRepo.createBranch("formatting", "draft");
        String to = gitRepo.commitDsl("formatting", "// Source comment\n" + source.replace("  status:", "    status:"),
                "bob", "Reformat the DSL");

        var comparison = compareService.compareBranches(buildRef("draft", null), buildRef("formatting", null));

        assertEquals(from, comparison.left().commitId());
        assertEquals(to, comparison.right().commitId());
        assertEquals(0, comparison.summary().totalChanges());
        assertTrue(comparison.findings().isEmpty());
        assertTrue(comparison.rawDslDiff().contains("+// Source comment"));
    }

    @Test
    void reversedRelationCannotBeAttributedToAnAlreadyStaleReview() throws IOException {
        String source = reviewedDsl("fin-req", 3, architecture()).replace("status: \"accepted\"", "status: \"proposed\"");
        assertEquals(RequirementRealization.State.REVIEW_REQUIRED, RequirementRealization.evaluate(source, "fin-req").state());
        gitRepo.commitDsl("draft", source, "alice", "A changed dependency invalidates the old review");
        gitRepo.createBranch("feature", "draft");
        gitRepo.commitDsl("feature", reverse(source), "bob", "Reverse the relationship");

        var comparison = compareService.compareBranches(buildRef("draft", null), buildRef("feature", null));

        assertEquals(2, comparison.summary().totalChanges());
        assertTrue(comparison.findings().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void comparisonEndpointsDeliverFilteredFindingsFromTheSelectedRepository(boolean legacyWorkspaceRoute) throws Exception {
        try (var repositories = new DslGitRepositoryFactory(null)) {
            var selected = repositories.openWorkspaceRepository("selected-copy");
            String source = reviewedDsl("fin-req", 3, architecture());
            String from = selected.commitDsl("draft", source, "alice", "Source reviewed");
            selected.createBranch("feature", "draft");
            String to = selected.commitDsl("feature", reverse(source), "alice", "Reverse the reviewed relationship");
            var scope = new WorkspaceContext("alice", "selected-copy", "draft", "selected-source");
            var resolver = mock(WorkspaceResolver.class);
            when(resolver.resolveCurrentContext()).thenReturn(scope);
            var service = new ContextCompareService(repositories);
            var mvc = standaloneSetup(new ContextNavigationController(null, service, null, resolver),
                    new WorkspaceController(mock(WorkspaceManager.class), resolver, service, null, null, null, null, null)).build();
            HttpMethod method = legacyWorkspaceRoute ? HttpMethod.POST : HttpMethod.GET;
            String endpoint = legacyWorkspaceRoute ? "/api/workspace/compare" : "/api/context/compare";

            mvc.perform(request(method, endpoint).param("leftBranch", "draft").param("rightBranch", "feature")
                            .param("filter", "relations"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.findings.length()").value(1))
                    .andExpect(jsonPath("$.left.commitId").value(from)).andExpect(jsonPath("$.right.commitId").value(to))
                    .andExpect(jsonPath("$.findings[0].sourceCommit").value(from))
                    .andExpect(jsonPath("$.findings[0].targetCommit").value(to))
                    .andExpect(jsonPath("$.findings[0].beforeRelation.id").value("relation:billing USES ledger"))
                    .andExpect(jsonPath("$.findings[0].afterRelation.id").value("relation:ledger USES billing"))
                    .andExpect(jsonPath("$.findings[0].reviewedRequirements[0].version").value(3));
            mvc.perform(request(method, endpoint).param("leftBranch", "draft").param("rightBranch", "feature")
                            .param("filter", "elements"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.findings.length()").value(0));
        }
    }

    @Test
    void compareShowsAddedElement() throws IOException {
        String commit1 = gitRepo.commitDsl("draft", DSL_V1, "alice", "v1");
        String commit2 = gitRepo.commitDsl("draft", DSL_V2, "bob", "v2");

        ContextRef left = buildRef("draft", commit1);
        ContextRef right = buildRef("draft", commit2);

        ContextComparison result = compareService.compareContexts(left, right);

        boolean hasAddedElement = result.changes().stream()
                .anyMatch(c -> "ADD".equals(c.changeType()) && "ELEMENT".equals(c.category()));
        assertTrue(hasAddedElement, "Should show CP-1024 as added");
    }

    @Test
    void buildDiffSummaryCountsCorrectly() {
        ModelDiff diff = new ModelDiff(
                List.of(new ArchitectureElement("e1", "Capability", "Title", null, null)),
                List.of(new ArchitectureElement("e2", "Capability", "Removed", null, null)),
                List.of(),
                List.of(new ArchitectureRelation("e1", "REALIZES", "e2")),
                List.of(),
                List.of()
        );

        DiffSummary summary = compareService.buildDiffSummary(diff);

        assertEquals(1, summary.elementsAdded());
        assertEquals(1, summary.elementsRemoved());
        assertEquals(0, summary.elementsChanged());
        assertEquals(1, summary.relationsAdded());
        assertEquals(3, summary.totalChanges());
    }

    @Test
    void buildSemanticChangesGeneratesDescriptions() {
        ModelDiff diff = new ModelDiff(
                List.of(new ArchitectureElement("CP-1024", "Capability", "Network Mgmt", null, null)),
                List.of(),
                List.of(),
                List.of(new ArchitectureRelation("CP-1023", "REALIZES", "CR-1047")),
                List.of(),
                List.of()
        );

        List<SemanticChange> changes = compareService.buildSemanticChanges(diff);

        assertEquals(2, changes.size());

        SemanticChange elementAdd = changes.stream()
                .filter(c -> "ELEMENT".equals(c.category()))
                .findFirst().orElseThrow();
        assertEquals("ADD", elementAdd.changeType());
        assertEquals("CP-1024", elementAdd.id());
        assertTrue(elementAdd.description().contains("CP-1024"));

        SemanticChange relationAdd = changes.stream()
                .filter(c -> "RELATION".equals(c.category()))
                .findFirst().orElseThrow();
        assertEquals("ADD", relationAdd.changeType());
        assertTrue(relationAdd.id().contains("CP-1023"));
    }

    @Test
    void compareWithNullCommitsReturnsEmptySummary() throws IOException {
        ContextRef left = buildRef("nonexistent", null);
        ContextRef right = buildRef("alsoMissing", null);

        ContextComparison result = compareService.compareContexts(left, right);

        assertNotNull(result);
        assertEquals(0, result.summary().totalChanges());
    }

    private ContextRef buildRef(String branch, String commitId) {
        return new ContextRef(null, branch, commitId, Instant.now(),
                ContextMode.READ_ONLY, null, null, null, null, null, false);
    }

    private static String architecture() {
        return """
                element billing type System {
                  title: "Billing";
                }
                element ledger type System {
                  title: "Ledger";
                }
                relation billing USES ledger {
                  status: "accepted";
                }
                """;
    }

    private static String reviewedDsl(String id, int version, String source) {
        String requirement = """
                requirement %s {
                  title: "Billing integration";
                  text: "%s";
                  x-version: "%d";
                  x-content-hash: "%s";
                }
                """.formatted(id, REQUIREMENT_TEXT, version, REQUIREMENT_HASH);
        return RequirementRealization.record(source + requirement, id, new RequirementRealization.Review(version,
                REQUIREMENT_HASH, "COMPLETE", "fin-project", "alice", Instant.parse("2026-12-01T10:00:00Z"),
                "Review the validated ledger dependency", List.of("relation:" + ORIGINAL_RELATION)));
    }

    private static String reverse(String source) {
        return source.replace("relation " + ORIGINAL_RELATION, "relation " + REVERSED_RELATION);
    }
}
