package com.taxonomy.dsl;

import com.taxonomy.testsupport.WithLocalTestUser;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.versioning.service.DslOperationsFacade;
import com.taxonomy.support.AnalysisCatalogueSourceFixture;
import com.taxonomy.model.HypothesisStatus;
import com.taxonomy.relations.model.RelationHypothesis;
import com.taxonomy.model.RelationType;
import com.taxonomy.relations.repository.RelationHypothesisRepository;
import com.taxonomy.versioning.service.RepositoryStateService;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.springframework.security.core.context.SecurityContextHolder;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.taxonomy.architecture.model.ArchitectureDslDocument;
import com.taxonomy.dto.ViewContext;

/**
 * Integration tests for the DSL API endpoints.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:hsqldb:mem:dsl-api-controller")
@AutoConfigureMockMvc
@WithLocalTestUser(roles = {"USER", "ARCHITECT", "ADMIN"})
@Tag("ci-app-shard-spring-context-b")
class DslApiControllerTest implements AnalysisCatalogueSourceFixture {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RelationHypothesisRepository hypothesisRepository;

    @Autowired
    private RepositoryStateService repositoryStateService;

    @Autowired
    private WorkspaceResolver workspaceResolver;

    @Autowired
    private com.taxonomy.workspace.service.ArchitectureRepositoryProvisioningService repositoryProvisioning;

    @Autowired
    private com.taxonomy.workspace.service.RepositoryWorkspaceService workingCopies;

    private String createOwnedDeletionFixture() {
        String slug = "variant-" + java.util.UUID.randomUUID();
        var repository = repositoryProvisioning.createRepository("Variant fixture", slug, "Deletion contract",
                com.taxonomy.workspace.model.RepositoryVisibility.PRIVATE, "admin", "draft");
        return workingCopies.createWorkingCopy("admin", repository.getRepositoryId(), "draft",
                slug, null).getWorkspaceId();
    }

    @Test
    void exportCurrentArchitectureReturnsText() throws Exception {
        mockMvc.perform(get("/api/dsl/export"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN));
    }

    @Test
    void exportWithCustomNamespace() throws Exception {
        mockMvc.perform(get("/api/dsl/export").param("namespace", "test.namespace"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("namespace: \"test.namespace\";")));
    }

    @Test
    void parseValidDslReturnsJsonResult() throws Exception {
        String dsl = """
                element CP-1023 type Capability {
                  title: "Test";
                }
                
                relation CP-1023 REALIZES BP-1327 {
                  status: accepted;
                }
                """;

        mockMvc.perform(post("/api/dsl/parse")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elements").value(1))
                .andExpect(jsonPath("$.relations").value(1));
    }

    @Test
    void parseEmptyDslReturnsValidResult() throws Exception {
        mockMvc.perform(post("/api/dsl/parse")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.elements").value(0));
    }

    @Test
    void validateValidDslReturnsNoErrors() throws Exception {
        String dsl = """
                element CP-1023 type Capability {
                  title: "Test";
                }
                """;

        mockMvc.perform(post("/api/dsl/validate")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void foreignCatalogueRevisionReturnsActionableDiagnosticsAndCannotBeCommitted(
            @Autowired CatalogueSourceJournal sources, @Autowired DslOperationsFacade operations) throws Exception {
        String foreign = "42822c2e-edca-4f2a-8734-4545e6150a45";
        String draft = """
                meta {
                  catalogueRevision: "%s";
                  x-analysis-catalogue-revision: "historical-source";
                }
                element CP-1023 type Capability {
                  title: "Imported working copy";
                }
                """;
        var history = operations.getDslHistory("draft");
        for (String endpoint : List.of("parse", "validate", "commit")) {
            mockMvc.perform(post("/api/dsl/" + endpoint).param("lang", "de")
                            .contentType(MediaType.TEXT_PLAIN).content(draft.formatted(foreign)))
                    .andExpect(endpoint.equals("commit") ? status().isBadRequest() : status().isOk())
                    .andExpect(jsonPath("$.valid").value(false))
                    .andExpect(jsonPath("$.errors[0]").value(allOf(
                            containsString(foreign), containsString("Zielarbeitskopie"),
                            containsString("meta.catalogueRevision"))));
        }
        assertThat(operations.getDslHistory("draft")).isEqualTo(history);
        mockMvc.perform(post("/api/dsl/validate").param("lang", "en")
                        .contentType(MediaType.TEXT_PLAIN).content(draft.formatted(foreign)))
                .andExpect(jsonPath("$.errors[0]").value(containsString("target working copy")));
        mockMvc.perform(post("/api/dsl/validate").contentType(MediaType.TEXT_PLAIN)
                        .content(draft.formatted(sources.current().id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void validateDslWithDuplicateIdsReturnsErrors() throws Exception {
        String dsl = """
                element CP-1023 type Capability {
                  title: "First";
                }
                
                element CP-1023 type Capability {
                  title: "Duplicate";
                }
                """;

        mockMvc.perform(post("/api/dsl/validate")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.errors[0]").value(org.hamcrest.Matchers.containsString("Duplicate")));
    }

    @Test
    void formatDslReturnsFormattedText() throws Exception {
        String unformatted = """
                element CP-1023 type Capability {
                  title: "Test";
                }
                """;

        mockMvc.perform(post("/api/dsl/format")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(unformatted))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("CP-1023")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Capability")))
                // Canonical format: 2-space indentation
                .andExpect(content().string(org.hamcrest.Matchers.containsString("  title:")))
                // Canonical format: semicolons after values
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"Test\";")));
    }

    @Test
    void formatEmptyDslReturnsText() throws Exception {
        mockMvc.perform(post("/api/dsl/format")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(""))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN));
    }

    @Test
    void listHypothesesReturnsArray() throws Exception {
        mockMvc.perform(get("/api/dsl/hypotheses").param("view", "working"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    void acceptNonExistentHypothesisReturns404() throws Exception {
        mockMvc.perform(post("/api/dsl/hypotheses/99999/accept"))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectNonExistentHypothesisReturns404() throws Exception {
        mockMvc.perform(post("/api/dsl/hypotheses/99999/reject"))
                .andExpect(status().isNotFound());
    }

    @Test
    void listDocumentsReturnsEmptyList() throws Exception {
        mockMvc.perform(get("/api/dsl/documents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    // --- New endpoints ---

    @Test
    void getCurrentArchitectureReturnsStructuredJson() throws Exception {
        mockMvc.perform(get("/api/dsl/current"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elements").isArray())
                .andExpect(jsonPath("$.relations").isArray())
                .andExpect(jsonPath("$.requirements").isArray())
                .andExpect(jsonPath("$.mappings").isArray())
                .andExpect(jsonPath("$.views").isArray())
                .andExpect(jsonPath("$.evidence").isArray());
    }

    @Test
    void materializeDslWithInvalidContentReturnsBadRequest() throws Exception {
        String dsl = """
                element CP-1023 type Capability {
                  title: "First";
                }
                
                element CP-1023 type Capability {
                  title: "Duplicate";
                }
                """;

        mockMvc.perform(post("/api/dsl/materialize")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.errors").isNotEmpty());
    }

    @Test
    void materializeValidDslReturnsSuccess() throws Exception {
        // Use real taxonomy node codes that exist in the test database
        String dsl = """
                meta {
                  language: "taxdsl";
                  version: "2.0";
                  namespace: "test";
                }
                
                element CP-1010 type Capability {
                  title: "Test Capability";
                }
                
                element BP-1327 type Process {
                  title: "Test Process";
                }
                """;

        mockMvc.perform(post("/api/dsl/materialize")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.documentId").isNotEmpty());
    }

    @Test
    void acceptHypothesisCreatesRelation() throws Exception {
        // Use root-level codes with a relation type not preloaded from CSV
        RelationHypothesis h = new RelationHypothesis();
        h.setSourceNodeId("UA");
        h.setTargetNodeId("BP");
        h.setRelationType(RelationType.REALIZES);
        h.setStatus(HypothesisStatus.PROVISIONAL);
        h.setConfidence(0.85);
        h.setAnalysisSessionId("test-session-accept");
        scopeToCurrentWorkspace(h);
        RelationHypothesis saved = hypothesisRepository.save(h);

        mockMvc.perform(post("/api/dsl/hypotheses/" + saved.getId() + "/accept"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.sourceNodeId").value("UA"))
                .andExpect(jsonPath("$.targetNodeId").value("BP"));
    }

    @Test
    void rejectHypothesisUpdatesStatus() throws Exception {
        RelationHypothesis h = new RelationHypothesis();
        h.setSourceNodeId("BP");
        h.setTargetNodeId("CP");
        h.setRelationType(RelationType.SUPPORTS);
        h.setStatus(HypothesisStatus.PROVISIONAL);
        h.setConfidence(0.50);
        h.setAnalysisSessionId("test-session-2");
        scopeToCurrentWorkspace(h);
        RelationHypothesis saved = hypothesisRepository.save(h);

        mockMvc.perform(post("/api/dsl/hypotheses/" + saved.getId() + "/reject"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void acceptAlreadyAcceptedHypothesisReturnsBadRequest() throws Exception {
        RelationHypothesis h = new RelationHypothesis();
        h.setSourceNodeId("BP");
        h.setTargetNodeId("CP");
        h.setRelationType(RelationType.DEPENDS_ON);
        h.setStatus(HypothesisStatus.ACCEPTED);
        h.setConfidence(0.60);
        h.setAnalysisSessionId("test-session-3");
        scopeToCurrentWorkspace(h);
        RelationHypothesis saved = hypothesisRepository.save(h);

        mockMvc.perform(post("/api/dsl/hypotheses/" + saved.getId() + "/accept"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void getHypothesisEvidenceReturnsArray() throws Exception {
        RelationHypothesis h = new RelationHypothesis();
        h.setSourceNodeId("BP");
        h.setTargetNodeId("CP");
        h.setRelationType(RelationType.RELATED_TO);
        h.setStatus(HypothesisStatus.PROVISIONAL);
        h.setConfidence(0.50);
        h.setAnalysisSessionId("test-session-4");
        scopeToCurrentWorkspace(h);
        RelationHypothesis saved = hypothesisRepository.save(h);

        mockMvc.perform(get("/api/dsl/hypotheses/" + saved.getId() + "/evidence"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    void listHypothesesFilteredByStatus() throws Exception {
        RelationHypothesis h1 = new RelationHypothesis();
        h1.setSourceNodeId("BP");
        h1.setTargetNodeId("CP");
        h1.setRelationType(RelationType.FULFILLS);
        h1.setStatus(HypothesisStatus.PROPOSED);
        h1.setConfidence(0.70);
        h1.setAnalysisSessionId("test-filter");
        scopeToCurrentWorkspace(h1);
        hypothesisRepository.save(h1);

        mockMvc.perform(get("/api/dsl/hypotheses").param("view", "working").param("status", "PROPOSED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    // --- Commit / History / Diff / Branch endpoints ---

    @Test
    void commitDslStoresVersionedDocument() throws Exception {
        String dsl = """
                meta {
                  language: "taxdsl";
                  version: "2.0";
                  namespace: "test.commit";
                }
                
                element CP-2001 type Capability {
                  title: "Commit Test";
                }
                """;

        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl)
                        .param("branch", "draft")
                        .param("message", "initial commit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commitId").isNotEmpty())
                .andExpect(jsonPath("$.branch").value("draft"))
                .andExpect(jsonPath("$.author").value("user"))
                .andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void commitInvalidDslReturnsBadRequest() throws Exception {
        String dsl = """
                element CP-1023 type Capability {
                  title: "First";
                }
                
                element CP-1023 type Capability {
                  title: "Duplicate";
                }
                """;

        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl)
                        .param("branch", "draft"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.valid").value(false));
    }

    @Test
    void commitDefaultsToDraftBranch() throws Exception {
        String dsl = """
                element CP-3001 type Capability {
                  title: "Default Branch Test";
                }
                """;

        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.branch").value("draft"));
    }

    @Test
    void getHistoryReturnsDocumentsForBranch() throws Exception {
        // First commit
        String dsl1 = """
                element CP-4001 type Capability {
                  title: "History V1";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl1)
                        .param("branch", "history-test"));

        // Second commit
        String dsl2 = """
                element CP-4001 type Capability {
                  title: "History V2";
                }
                element CP-4002 type Capability {
                  title: "Added";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl2)
                        .param("branch", "history-test"));

        mockMvc.perform(get("/api/dsl/history").param("branch", "history-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commits").isArray())
                .andExpect(jsonPath("$.commits.length()").value(2))
                .andExpect(jsonPath("$.currentBranch").value("history-test"))
                .andExpect(jsonPath("$.headCommit").isNotEmpty())
                .andExpect(jsonPath("$.viewContext").exists());
    }

    @Test
    void getHistoryEmptyBranchReturnsEmptyList() throws Exception {
        mockMvc.perform(get("/api/dsl/history").param("branch", "nonexistent-branch"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commits").isArray())
                .andExpect(jsonPath("$.commits.length()").value(0))
                .andExpect(jsonPath("$.viewContext").exists());
    }

    @Test
    void diffBetweenTwoDocuments() throws Exception {
        // Commit two different versions and then diff them using Git SHAs
        String dsl1 = """
                element CP-5001 type Capability {
                  title: "V1";
                }
                """;
        String dsl2 = """
                element CP-5001 type Capability {
                  title: "V2 Changed";
                }
                element CP-5002 type Capability {
                  title: "V2 Added";
                }
                """;

        // Commit both to get Git SHAs
        var result1 = mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl1)
                        .param("branch", "diff-test"))
                .andReturn();
        String commitId1 = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(result1.getResponse().getContentAsString())
                .get("commitId").asText();

        var result2 = mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl2)
                        .param("branch", "diff-test"))
                .andReturn();
        String commitId2 = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(result2.getResponse().getContentAsString())
                .get("commitId").asText();

        mockMvc.perform(get("/api/dsl/diff/" + commitId1 + "/" + commitId2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalChanges").isNumber())
                .andExpect(jsonPath("$.isEmpty").value(false))
                .andExpect(jsonPath("$.addedElements").value(1))
                .andExpect(jsonPath("$.changedElements").value(1));
    }

    @Test
    void diffWithNonExistentDocReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/dsl/diff/99999/99998"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void listBranchesReturnsArray() throws Exception {
        mockMvc.perform(get("/api/dsl/branches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    void createBranchForksDocument() throws Exception {
        // First create a commit on the source branch
        String dsl = """
                element CP-6001 type Capability {
                  title: "Branch Source";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl)
                        .param("branch", "branch-source"))
                .andExpect(status().isOk());

        // Create a new branch forked from that branch
        mockMvc.perform(post("/api/dsl/branches")
                        .param("name", "review-branch")
                        .param("fromBranch", "branch-source"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.branch").value("review-branch"))
                .andExpect(jsonPath("$.commitId").isNotEmpty())
                .andExpect(jsonPath("$.forkedFrom").value("branch-source"));
    }

    @Test
    void createBranchFromNonExistentBranchReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/dsl/branches")
                        .param("name", "bad-branch")
                        .param("fromBranch", "nonexistent-branch"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void incrementalMaterializationEndpoint() throws Exception {
        // Use materialize endpoint (not commit) to get document IDs,
        // since materialize stores ArchitectureDslDocument in JPA
        String dsl1 = """
                element CP-7001 type Capability {
                  title: "Incr V1";
                }
                """;
        String dsl2 = """
                element CP-7001 type Capability {
                  title: "Incr V1";
                }
                element CP-7002 type Capability {
                  title: "Incr Added";
                }
                """;

        var result1 = mockMvc.perform(post("/api/dsl/materialize")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl1))
                .andReturn();
        Long docId1 = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(result1.getResponse().getContentAsString())
                .get("documentId").asLong();

        var result2 = mockMvc.perform(post("/api/dsl/materialize")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl2))
                .andReturn();
        Long docId2 = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(result2.getResponse().getContentAsString())
                .get("documentId").asLong();

        mockMvc.perform(post("/api/dsl/materialize-incremental")
                        .param("beforeDocId", docId1.toString())
                        .param("afterDocId", docId2.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));
    }

    // --- Cherry-pick, merge, and text diff endpoints ---

    @Test
    void textDiffBetweenTwoCommits() throws Exception {
        String dsl1 = """
                element CP-8001 type Capability {
                  title: "TextDiff V1";
                }
                """;
        String dsl2 = """
                element CP-8001 type Capability {
                  title: "TextDiff V2 Changed";
                }
                element CP-8002 type Capability {
                  title: "TextDiff Added";
                }
                """;

        var result1 = mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl1)
                        .param("branch", "textdiff-test"))
                .andReturn();
        String commitId1 = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(result1.getResponse().getContentAsString())
                .get("commitId").asText();

        var result2 = mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl2)
                        .param("branch", "textdiff-test"))
                .andReturn();
        String commitId2 = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(result2.getResponse().getContentAsString())
                .get("commitId").asText();

        mockMvc.perform(get("/api/dsl/diff/text/" + commitId1 + "/" + commitId2))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN));
    }

    @Test
    void textDiffWithInvalidCommitReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/dsl/diff/text/0000000000000000000000000000000000000000/0000000000000000000000000000000000000001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void cherryPickCommitOntoNewBranch() throws Exception {
        // Create a common base commit
        String baseDsl = """
                element CP-9000 type Capability {
                  title: "Cherry Base";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(baseDsl)
                        .param("branch", "cherry-source"))
                .andExpect(status().isOk());

        // Fork cherry-target from cherry-source (they share the base)
        mockMvc.perform(post("/api/dsl/branches")
                        .param("name", "cherry-target")
                        .param("fromBranch", "cherry-source"))
                .andExpect(status().isOk());

        // Add a second commit on cherry-source (this is the one we'll cherry-pick)
        String dsl2 = """
                element CP-9000 type Capability {
                  title: "Cherry Base";
                }
                element CP-9001 type Capability {
                  title: "Cherry Source Added";
                }
                """;
        var commitResult = mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl2)
                        .param("branch", "cherry-source"))
                .andReturn();
        String commitId = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(commitResult.getResponse().getContentAsString())
                .get("commitId").asText();

        var preview = mockMvc.perform(get("/api/dsl/cherry-pick/preview")
                        .param("commitId", commitId)
                        .param("targetBranch", "cherry-target"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCherryPick").value(true))
                .andReturn();
        String reviewedHead = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(preview.getResponse().getContentAsString()).get("targetCommit").asText();

        mockMvc.perform(post("/api/dsl/cherry-pick")
                        .param("commitId", commitId)
                        .param("targetBranch", "cherry-target")
                        .param("expectedTargetHead", reviewedHead))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commitId").isNotEmpty())
                .andExpect(jsonPath("$.targetBranch").value("cherry-target"))
                .andExpect(jsonPath("$.cherryPickedFrom").value(commitId));
    }

    @Test
    void cherryPickInvalidCommitReturnsBadRequest() throws Exception {
        // Target branch must exist first
        String dsl = """
                element CP-9010 type Capability {
                  title: "Target for bad cherry-pick";
                }
                """;
        var target = mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl)
                        .param("branch", "cherry-bad-target"))
                .andExpect(status().isOk())
                .andReturn();
        String targetHead = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(target.getResponse().getContentAsString()).get("commitId").asText();

        mockMvc.perform(post("/api/dsl/cherry-pick")
                        .param("commitId", "0000000000000000000000000000000000000000")
                        .param("targetBranch", "cherry-bad-target")
                        .param("expectedTargetHead", targetHead))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void mergeBranchesSucceeds() throws Exception {
        // Create a common base commit
        String baseDsl = """
                element CP-9100 type Capability {
                  title: "Merge Base";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(baseDsl)
                        .param("branch", "merge-from"))
                .andExpect(status().isOk());

        // Fork merge-into from merge-from (they share the base)
        mockMvc.perform(post("/api/dsl/branches")
                        .param("name", "merge-into")
                        .param("fromBranch", "merge-from"))
                .andExpect(status().isOk());

        // Add a second commit on merge-from
        String dsl2 = """
                element CP-9100 type Capability {
                  title: "Merge Base";
                }
                element CP-9101 type Capability {
                  title: "From Branch Added";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl2)
                        .param("branch", "merge-from"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/dsl/merge")
                        .param("fromBranch", "merge-from")
                        .param("intoBranch", "merge-into"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commitId").isNotEmpty())
                .andExpect(jsonPath("$.fromBranch").value("merge-from"))
                .andExpect(jsonPath("$.intoBranch").value("merge-into"));
    }

    @Test
    void mergeNonExistentBranchReturnsBadRequest() throws Exception {
        // Create target branch
        String dsl = """
                element CP-9110 type Capability {
                  title: "Merge target";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl)
                        .param("branch", "merge-existing"));

        mockMvc.perform(post("/api/dsl/merge")
                        .param("fromBranch", "nonexistent-merge-branch")
                        .param("intoBranch", "merge-existing"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void getGitHeadReturnsDslContent() throws Exception {
        String dsl = """
                element CP-9201 type Capability {
                  title: "Git Head Test";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl)
                        .param("branch", "git-head-test"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/dsl/git/head").param("branch", "git-head-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.branch").value("git-head-test"))
                .andExpect(jsonPath("$.dslText").isNotEmpty())
                .andExpect(jsonPath("$.length").isNumber());
    }

    @Test
    void getGitHeadNonExistentBranchReturns404() throws Exception {
        mockMvc.perform(get("/api/dsl/git/head").param("branch", "nonexistent-git-branch"))
                .andExpect(status().isNotFound());
    }

    @Test
    void getGitCommitReturnsDslContent() throws Exception {
        String dsl = """
                element CP-9301 type Capability {
                  title: "Git Commit Test";
                }
                """;
        var result = mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl)
                        .param("branch", "git-commit-test"))
                .andReturn();
        String commitId = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(result.getResponse().getContentAsString())
                .get("commitId").asText();

        mockMvc.perform(get("/api/dsl/git/commit/" + commitId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commitId").value(commitId))
                .andExpect(jsonPath("$.dslText").isNotEmpty());
    }

    // --- History index + search endpoints ---

    @Test
    @org.springframework.security.test.context.support.WithUserDetails("admin")
    void indexAndSearchHistory() throws Exception {
        String dsl = """
                element CP-9401 type Capability {
                  title: "Indexable Cap";
                }
                relation CP-9401 REALIZES CR-9402 {
                  status: proposed;
                }
                element CR-9402 type CoreService {
                  title: "Indexable Svc";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl)
                        .param("branch", "index-test"))
                .andExpect(status().isOk());

        // Index the branch
        mockMvc.perform(post("/api/dsl/history/index")
                        .param("branch", "index-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.indexed").value(1));

        // Search by element ID
        mockMvc.perform(get("/api/dsl/history/element/CP-9401"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        // Full-text search
        mockMvc.perform(get("/api/dsl/history/search")
                        .param("query", "CP-9401"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    @WithLocalTestUser(username = "hypothesis-apply-user", roles = {"USER", "ARCHITECT", "ADMIN"})
    void applyHypothesisForSession() throws Exception {
        // Create a hypothesis
        RelationHypothesis h = new RelationHypothesis();
        h.setSourceNodeId("BP");
        h.setTargetNodeId("CP");
        h.setRelationType(RelationType.SUPPORTS);
        h.setStatus(HypothesisStatus.PROVISIONAL);
        h.setConfidence(0.80);
        h.setAnalysisSessionId("session-apply-test");
        scopeToCurrentWorkspace(h);
        h = hypothesisRepository.save(h);

        mockMvc.perform(post("/api/dsl/hypotheses/" + h.getId() + "/apply-session"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appliedInCurrentAnalysis").value(true))
                .andExpect(jsonPath("$.status").value("PROVISIONAL"));
    }

    @Test
    void applyHypothesisForSessionNotFound() throws Exception {
        mockMvc.perform(post("/api/dsl/hypotheses/999999/apply-session"))
                .andExpect(status().isNotFound());
    }

    // ── ViewContext in API responses ────────────────────────────────

    @Test
    void materializeResponseContainsViewContext() throws Exception {
        String dsl = """
                element CP-1023 type Capability {
                  title: "ViewContext Test";
                }
                """;

        mockMvc.perform(post("/api/dsl/materialize")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.viewContext").exists())
                .andExpect(jsonPath("$.viewContext.basedOnBranch").isString())
                .andExpect(jsonPath("$.viewContext.includesProvisionalRelations").isBoolean())
                .andExpect(jsonPath("$.viewContext.projectionStale").isBoolean())
                .andExpect(jsonPath("$.viewContext.indexStale").isBoolean());
    }

    @Test
    void currentArchitectureContainsViewContext() throws Exception {
        mockMvc.perform(get("/api/dsl/current"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.viewContext").exists())
                .andExpect(jsonPath("$.viewContext.basedOnBranch").value("draft"));
    }

    @Test
    void commitResponseContainsViewContext() throws Exception {
        String dsl = """
                element CP-1023 type Capability {
                  title: "ViewContext Commit Test";
                }
                """;

        mockMvc.perform(post("/api/dsl/commit")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(dsl)
                        .param("branch", "vc-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.viewContext").exists())
                .andExpect(jsonPath("$.viewContext.basedOnBranch").value("vc-test"))
                .andExpect(jsonPath("$.viewContext.basedOnCommit").isNotEmpty());
    }

    @Test
    void gitHeadResponseContainsViewContext() throws Exception {
        // First commit something
        String dsl = """
                element CP-1023 type Capability {
                  title: "GitHead ViewContext";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                .contentType(MediaType.TEXT_PLAIN)
                .content(dsl)
                .param("branch", "vc-git-head"));

        mockMvc.perform(get("/api/dsl/git/head").param("branch", "vc-git-head"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.viewContext").exists())
                .andExpect(jsonPath("$.viewContext.basedOnBranch").value("vc-git-head"));
    }

    @Test
    void historyResponseContainsViewContext() throws Exception {
        String dsl = """
                element CP-1023 type Capability {
                  title: "History ViewContext";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                .contentType(MediaType.TEXT_PLAIN)
                .content(dsl)
                .param("branch", "vc-history"));

        mockMvc.perform(get("/api/dsl/history").param("branch", "vc-history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.viewContext").exists())
                .andExpect(jsonPath("$.viewContext.basedOnBranch").value("vc-history"))
                .andExpect(jsonPath("$.viewContext.basedOnCommit").isNotEmpty());
    }

    // ── Branch deletion ─────────────────────────────────────────────

    @Test
    @org.springframework.security.test.context.support.WithUserDetails("admin")
    void deleteBranchRequiresTheReviewedCommit() throws Exception {
        String copy = createOwnedDeletionFixture();
        String branch = "deletable-branch";
        var write = post("/api/dsl/commit").param("workspaceId", copy).param("branch", branch)
                .contentType(MediaType.TEXT_PLAIN).content("element CP-1023 type Capability { title: \"Review\"; }");
        mockMvc.perform(write).andExpect(status().isOk());
        var remove = delete("/api/dsl/branch").param("workspaceId", copy).param("name", branch);
        mockMvc.perform(remove).andExpect(status().isPreconditionRequired());
        var preview = get("/api/dsl/branch/deletion-preview").param("workspaceId", copy).param("name", branch);
        String first = mockMvc.perform(preview).andExpect(status().isOk()).andReturn().getResponse().getHeader("ETag");
        mockMvc.perform(write.content("element CP-1023 type Capability { title: \"Revised\"; }")).andExpect(status().isOk());
        mockMvc.perform(remove.header("If-Match", first)).andExpect(status().isPreconditionFailed());
        String current = mockMvc.perform(preview).andExpect(status().isOk()).andReturn().getResponse().getHeader("ETag");
        mockMvc.perform(delete("/api/dsl/branch").param("workspaceId", copy).param("name", branch).header("If-Match", current))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(branch)).andExpect(jsonPath("$.success").value(true));
        mockMvc.perform(preview).andExpect(status().isNotFound());
    }

    @Test
    @org.springframework.security.test.context.support.WithUserDetails("admin")
    void deleteBranch_protectedBranch() throws Exception {
        String copy = createOwnedDeletionFixture();
        mockMvc.perform(delete("/api/dsl/branch").param("workspaceId", copy).param("name", "draft"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Cannot delete protected branch: draft"));
    }

    // ── Merge conflict details ──────────────────────────────────────

    @Test
    void mergeConflictDetails_noConflict() throws Exception {
        String dsl = """
                element CP-1023 type Capability {
                  title: "Conflict Test";
                }
                """;
        mockMvc.perform(post("/api/dsl/commit")
                .contentType(MediaType.TEXT_PLAIN)
                .content(dsl)
                .param("branch", "conflict-base"));

        mockMvc.perform(post("/api/dsl/branches")
                .param("name", "conflict-target")
                .param("fromBranch", "conflict-base"));

        mockMvc.perform(get("/api/dsl/merge/conflicts")
                        .param("from", "conflict-base")
                        .param("into", "conflict-target"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conflict").value(false));
    }

    // ── Merge resolve ───────────────────────────────────────────────

    @Test
    void mergeResolve_commitsResolvedContent() throws Exception {
        String dsl = """
                element CP-1023 type Capability {
                  title: "Resolve Test";
                }
                """;
        // Create both source and target branches for a realistic scenario
        var target = mockMvc.perform(post("/api/dsl/commit")
                .contentType(MediaType.TEXT_PLAIN)
                .content(dsl)
                .param("branch", "resolve-target")).andExpect(status().isOk()).andReturn();
        String reviewedHead = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(target.getResponse().getContentAsString()).get("commitId").asText();

        mockMvc.perform(post("/api/dsl/branches")
                .param("name", "resolve-source")
                .param("fromBranch", "resolve-target"));

        // Simulate divergent content on source
        mockMvc.perform(post("/api/dsl/commit")
                .contentType(MediaType.TEXT_PLAIN)
                .content(dsl.replace("Resolve Test", "Source Version"))
                .param("branch", "resolve-source"));

        String resolvedDsl = """
                element CP-1023 type Capability {
                  title: "Manually Resolved";
                }
                """;
        mockMvc.perform(post("/api/dsl/merge/resolve")
                        .param("fromBranch", "resolve-source")
                        .param("intoBranch", "resolve-target")
                        .param("expectedTargetHead", reviewedHead)
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(resolvedDsl))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commitId").isNotEmpty())
                .andExpect(jsonPath("$.resolution").value("manual"));
    }

    private void scopeToCurrentWorkspace(RelationHypothesis hypothesis) {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        repositoryStateService.ensureWorkspaceState(username);
        RepositoryContext context = workspaceResolver.resolveCurrentRepositoryContext();
        hypothesis.setRepositoryId(context.repositoryId());
        hypothesis.setBranchName(context.branch());
        hypothesis.setWorkspaceId(context.workspaceId());
        hypothesis.setOwnerUsername(context.username());
    }

}
