package com.taxonomy.portfolio.reformulation;

import org.junit.jupiter.api.Tag;

import com.taxonomy.acceptance.ScenarioFunctionalDesignPlayback;
import com.taxonomy.analysis.relations.RelationSearchProtocol;
import com.taxonomy.portfolio.dto.CopilotDtos.CopilotRunRequest;
import com.taxonomy.portfolio.model.AnalysisAutomationProfile;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.service.CopilotAutomationService;
import com.taxonomy.portfolio.service.PortablePortfolioGitService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.client.response.MockRestResponseCreators;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** Real persisted post-adoption analysis; only outbound provider HTTP replies are replaced. */
@Tag("ci-app-shard-domain-integration")
class AdoptedLineageRealReanalysisTest {
    @Test void adoptionThenRealAnalysisSnapshotNewOfferAndCheckpointPreserveFrozenLineage() throws Exception {
        AdoptedLineageReanalysisProcess.verify();
    }

    @SpringBootTest(properties = {"llm.mock=false", "llm.provider=CUSTOM_OPENAI",
            "custom.llm.url=http://localhost:9999/v1/chat/completions",
            "custom.llm.model=reformulation-test", "custom.llm.api.key="})
    @org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
    @org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
    static class Scenario extends ReformulationWorkflowFixture {
        @Autowired org.springframework.web.client.RestTemplate transport;
        @Autowired ReformulationAdoptionService adoptions;
        @Autowired CopilotAutomationService copilot;
        @Autowired PortablePortfolioGitService git;

        void verifyScenario() throws Exception {
            fixture();
            var calls = new CopyOnWriteArrayList<String>();
            var server = MockRestServiceServer.bindTo(transport).build();
            server.expect(ExpectedCount.manyTimes(), MockRestRequestMatchers.anything()).andRespond(request -> {
                String body = ((org.springframework.mock.http.client.MockClientHttpRequest) request).getBodyAsString();
                var payload = json.readTree(body);
                String prompt = payload.at("/messages/0/content").asText();
                calls.add(prompt);
                String response;
                var functional = ScenarioFunctionalDesignPlayback.replyFor(payload, requirement.currentVersion().text());
                if (functional.isPresent()) {
                    response = functional.get();
                } else if (RelationSearchProtocol.hasRelationPromptHeader(prompt)) {
                    int inputAt = prompt.lastIndexOf("INPUT\n");
                    assertThat(inputAt).isGreaterThanOrEqualTo(0);
                    var relation = json.readTree(prompt.substring(inputAt + "INPUT\n".length()));
                    assertThat(relation.path("original").asText()).isEqualTo(requirement.currentVersion().text());
                    assertThat(relation.has("nodes")).isTrue();
                    boolean questionOwnership = "relation_sources_v2".equals(
                            RelationSearchProtocol.completionOptions(prompt, 1).schemaName());
                    var offered = json.createArrayNode();
                    relation.path("nodes").forEach(node -> {
                        var selection = offered.addObject().put("nodeId", node.path("id").asText()).put("outcome", "REJECT")
                                .put("rationale", "No separately authored relationship claim in this lineage fixture").put("question", "");
                        selection.putArray("contributions");
                        if (questionOwnership) selection.putNull("questionOwner");
                    });
                    assertThat(offered).isNotEmpty();
                    response = json.writeValueAsString(Map.of("selections", offered));
                } else if (prompt.contains("RECONCILIATION_DATA_JSON\n")) {
                    response = json.writeValueAsString(Map.of("affectedSectionIds", List.of(),
                            "sourceResolutions", List.of(), "findings", List.of()));
                } else if (prompt.contains("INPUT_DATA_JSON\n")) {
                    var input = json.readTree(prompt.substring(prompt.indexOf("INPUT_DATA_JSON\n")
                            + "INPUT_DATA_JSON\n".length()));
                    var statements = new ArrayList<String>();
                    input.path("directContributions").forEach(s -> statements.add(s.path("id").asText()));
                    input.path("children").forEach(child -> {
                        child.path("statementProposals").forEach(s -> statements.add(s.path("id").asText()));
                        child.path("preservedStatementIds").forEach(s -> statements.add(s.asText()));
                    });
                    var questions = new ArrayList<String>();
                    input.path("openDecisions").forEach(q -> questions.add(q.path("id").asText()));
                    input.path("children").forEach(child -> {
                        child.path("questionProposals").forEach(q -> questions.add(q.path("id").asText()));
                        child.path("preservedQuestionIds").forEach(q -> questions.add(q.asText()));
                    });
                    response = json.writeValueAsString(Map.of("summary", "Unreviewed selected source",
                            "statementProposals", List.of(), "preservedStatementIds", statements.stream().distinct().toList(),
                            "questionProposals", List.of(), "preservedQuestionIds", questions.stream().distinct().toList(),
                            "uncoveredSourceRefs", List.of(), "conflictCandidates", List.of()));
                } else {
                    response = json.writeValueAsString(AdoptedLineageScoreReply.scores(prompt));
                }
                return MockRestResponseCreators.withSuccess(json.writeValueAsString(Map.of("choices",
                        List.of(Map.of("message", Map.of("role", "assistant", "content", response))))),
                        MediaType.APPLICATION_JSON).createResponse(request);
            });

            var old = seed();
            var preview = adoptions.preview(project.id(), requirement.id(), old.id(),
                    old.currentRevision().number(), "architect", context);
            adoptions.adopt(project.id(), requirement.id(), old.id(), old.currentRevision().number(),
                    new ReformulationAdoptionDtos.ConfirmRequest(UUID.randomUUID().toString(),
                            preview.content().id(), preview.hash(), true, true, "Adopt before real reanalysis"),
                    "architect", context);
            requirement = projects.getRequirement(project.id(), requirement.id(), "architect", context);
            var operation = copilot.enqueueManual(project.id(), requirement.id(),
                    new CopilotRunRequest("CUSTOM_OPENAI", 25, AnalysisAutomationProfile.EXHAUSTIVE,
                            1, true, true, true), "architect", context);
            org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(90)).until(() ->
                    EnumSet.of(AnalysisStatus.SUCCESS, AnalysisStatus.PARTIAL, AnalysisStatus.FAILED,
                            AnalysisStatus.CANCELLED).contains(copilot.getOperation(project.id(), operation.operationId(),
                            "architect", context).status()));
            var completed = copilot.getOperation(project.id(), operation.operationId(), "architect", context);
            var terminalSnapshot = completed.selectedSnapshotId() == null ? null
                    : analyses.getSnapshot(project.id(), completed.selectedSnapshotId(), "architect", context);
            assertThat(completed.status())
                    .as("terminal operation: %s; snapshot summary: %s; analysis warnings: %s",
                            completed, terminalSnapshot == null ? null : terminalSnapshot.summary(),
                            terminalSnapshot == null ? null : terminalSnapshot.analysis().getWarnings())
                    .isEqualTo(AnalysisStatus.SUCCESS);
            assertThat(completed.selectedSnapshotId()).isNotBlank().isNotEqualTo(snapshot);
            assertThat(completed.jobs()).isNotEmpty();
            var design = terminalSnapshot.analysis().getFunctionalDesign();
            assertThat(design.matches(requirement.currentVersion().text())).isTrue();
            assertThat(design.steps()).extracting(step -> step.source().exactText())
                    .contains("Arbeitsbeginn und Ende erfassen.", "Unabhängige Abrechnung.");
            var next = reformulations.create(project.id(), requirement.id(),
                    new ReformulationDtos.CreateRequest(requirement.currentVersionId(),
                            completed.selectedSnapshotId(), "de"), "architect", context);
            assertThat(next.baseline().frozenContext()).containsKeys("adoptedLineage", "inheritedDecisionContext");
            assertThat(next.baseline().snapshotId()).isEqualTo(completed.selectedSnapshotId());
            assertThat(git.exportPortfolio("architect", context)).contains("reformulationEvidence P R 2");
            var checkpoint = git.commit(context.currentBranch(), "Post-adoption reanalysis", "architect", context);
            assertThat(checkpoint.changed()).isTrue();
            assertThat(calls).anyMatch(prompt -> prompt.contains("EXACTLY these keys:"));
            server.verify();
        }
    }
}
