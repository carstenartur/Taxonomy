package com.taxonomy.portfolio;

import org.junit.jupiter.api.Tag;

import com.taxonomy.analysis.usecase.AnalyzeRequirementCommand;
import com.taxonomy.analysis.usecase.AnalyzeRequirementResult;
import com.taxonomy.analysis.usecase.AnalyzeRequirementUseCase;
import com.taxonomy.architecture.service.ArchitectureGapService;
import com.taxonomy.architecture.service.ArchitecturePatternService;
import com.taxonomy.architecture.service.ArchitectureRecommendationService;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.AnalysisCopilotResult;
import com.taxonomy.dto.AnalysisReasonLength;
import com.taxonomy.dto.ArchitectureRecommendation;
import com.taxonomy.dto.GapAnalysisView;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.PatternDetectionView;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.ViewContext;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalyzeProjectRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.CreateProjectRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.CreateRequirementRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.ProjectView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementView;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.Criticality;
import com.taxonomy.portfolio.model.PortfolioTypes.ProjectStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.RequirementStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.RequirementType;
import com.taxonomy.portfolio.model.PortfolioTypes.ReviewStatus;
import com.taxonomy.portfolio.service.PortfolioFingerprintService;
import com.taxonomy.portfolio.service.ProjectPortfolioService;
import com.taxonomy.portfolio.service.ProjectRequirementAnalysisService;
import com.taxonomy.workspace.service.WorkspaceResolver;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {"llm.mock=false", "custom.llm.url=http://127.0.0.1:18001/v1/chat/completions",
        "custom.llm.model=Qwen/Qwen2.5-1.5B-Instruct"})
@Tag("ci-app-shard-domain-integration")
class ProjectRequirementAnalysisServiceTest extends RetainedPortfolioCatalogue {

    @Autowired
    private WorkspaceResolver workspaceResolver;

    @Autowired
    private ProjectPortfolioService projectService;

    @Autowired
    private ProjectRequirementAnalysisService analysisService;

    @Autowired
    private com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService persistenceService;

    @Autowired
    private com.taxonomy.preferences.PreferencesService preferences;

    @MockitoBean
    private AnalyzeRequirementUseCase analyzeRequirementUseCase;

    @MockitoBean
    private ArchitectureGapService gapService;

    @MockitoBean
    private ArchitecturePatternService patternService;

    @MockitoBean
    private ArchitectureRecommendationService recommendationService;

    @MockitoBean
    private PortfolioFingerprintService fingerprintService;

    @BeforeEach
    void setUp() {
        reset(analyzeRequirementUseCase, gapService, patternService,
                recommendationService, fingerprintService);
        when(fingerprintService.contentFingerprint(anyString()))
                .thenAnswer(invocation -> sha256(invocation.getArgument(0)));
        when(fingerprintService.taxonomyFingerprint()).thenReturn("taxonomy-v1");
        when(fingerprintService.promptFingerprint()).thenReturn("prompts-v1");
        when(recommendationService.rankMatches(anyMap(), anyString(), anyInt()))
                .thenAnswer(invocation -> new ArchitectureRecommendation());
    }

    @Test
    void immutableSnapshotKeepsCanonicalCopilotReportsWithoutGlobalRecalculation() {
        var context = context("canonical-copilot");
        var project = createProject(context);
        var requirement = createRequirement(project.id(), context, "REQ-001", "Canonical requirement");
        when(analyzeRequirementUseCase.analyze(any(AnalyzeRequirementCommand.class))).thenAnswer(invocation -> {
            var result = successfulAnalysis(invocation.getArgument(0));
            result.setAnalysisProviderId("MOCK");
            result.setAnalysisModelName("taxonomy-deterministic-v1");
            var gaps = new GapAnalysisView(); gaps.setBusinessText("Canonical requirement");
            gaps.setNotes(List.of("Retained gap evidence"));
            var patterns = new PatternDetectionView(); patterns.setNotes(List.of("Retained pattern evidence"));
            var recommendation = new ArchitectureRecommendation(); recommendation.setBusinessText("Canonical requirement");
            recommendation.setNotes(List.of("Retained recommendation evidence"));
            result.setCopilot(new AnalysisCopilotResult(1, "COMPLETED", gaps, patterns, recommendation, List.of()));
            return new AnalyzeRequirementResult(result);
        });

        var job = analysisService.analyzeRequirement(project.id(), requirement.id(), "MOCK", 25,
                "canonical-copilot", context.username(), context);

        assertThat(job.status()).isEqualTo(AnalysisStatus.SUCCESS);
        var detail = analysisService.getSnapshot(project.id(), job.items().getFirst().snapshotId(), context.username(), context);
        assertThat(detail.summary().provider()).isEqualTo("MOCK");
        assertThat(detail.summary().modelName()).isEqualTo("taxonomy-deterministic-v1");
        assertThat(detail.gapAnalysis().getNotes()).containsExactly("Retained gap evidence");
        assertThat(detail.patternDetection().getNotes()).containsExactly("Retained pattern evidence");
        assertThat(detail.recommendation().getNotes()).containsExactly("Retained recommendation evidence");
        verifyNoInteractions(gapService, patternService, recommendationService);
    }

    @Test
    void snapshotKeepsTheModelAliasRecordedByAnalysis() {
        var context = context("custom-model");
        var project = createProject(context);
        var requirement = createRequirement(project.id(), context, "REQ-MODEL", "Flood warning portal");
        when(analyzeRequirementUseCase.analyze(any(AnalyzeRequirementCommand.class)))
                .thenAnswer(call -> {
                    var result = successfulAnalysis(call.getArgument(0));
                    result.setAnalysisProviderId("CUSTOM_OPENAI");
                    result.setAnalysisModelName("recorded-model-v3");
                    return new AnalyzeRequirementResult(result);
                });

        var job = analysisService.analyzeRequirement(project.id(), requirement.id(), "CUSTOM_OPENAI", 25,
                "capture-custom-model", context.username(), context);

        assertThat(job.status()).isEqualTo(AnalysisStatus.SUCCESS);
        var detail = analysisService.getSnapshot(project.id(), job.items().getFirst().snapshotId(), context.username(), context);
        assertThat(detail.summary().provider()).isEqualTo("CUSTOM_OPENAI");
        assertThat(detail.summary().modelName()).isEqualTo("recorded-model-v3");
    }

    @Test
    void progressProvenanceIdentifiesTheClaimBeforeSnapshotPersistenceAndAcrossRetries() {
        var context = context("progress-claim");
        var project = createProject(context);
        var requirement = createRequirement(project.id(), context, "REQ-PROGRESS", "Trace the exact worker claim");
        var observed = new java.util.ArrayList<tools.jackson.databind.JsonNode>();
        var mapper = new tools.jackson.databind.ObjectMapper();
        when(analyzeRequirementUseCase.analyze(any(AnalyzeRequirementCommand.class)))
                .thenAnswer(invocation -> {
                    AnalyzeRequirementCommand command = invocation.getArgument(0);
                    var running = analysisService.listJobs(project.id(), context.username(), context).stream()
                            .filter(job -> job.status() == AnalysisStatus.RUNNING).findFirst().orElseThrow();
                    var item = running.items().getFirst();
                    var provenance = mapper.valueToTree(command.provenance());
                    assertThat(item.snapshotId()).isNull();
                    assertThat(provenance.path("portfolioJobId").asText()).isEqualTo(running.id());
                    assertThat(provenance.path("portfolioItemId").asLong()).isEqualTo(item.id());
                    assertThat(provenance.path("portfolioAttempt").asInt()).isEqualTo(item.attempt());
                    assertThat(provenance.path("projectId").asLong()).isEqualTo(project.id());
                    assertThat(provenance.path("requirementId").asLong()).isEqualTo(requirement.id());
                    assertThat(provenance.path("requirementVersionId").asLong()).isEqualTo(item.requirementVersionId());
                    observed.add(provenance);
                    if (observed.size() == 1) throw new IllegalStateException("First provider attempt failed");
                    return new AnalyzeRequirementResult(successfulAnalysis(command));
                });

        var first = analysisService.analyzeRequirement(project.id(), requirement.id(), "MOCK", 25,
                "progress-first", context.username(), context);
        assertThat(first.status()).isEqualTo(AnalysisStatus.FAILED);
        var retried = analysisService.retryFailed(first.id(), project.id(), context.username(), context);
        assertThat(retried.status()).isEqualTo(AnalysisStatus.SUCCESS);
        var independent = analysisService.analyzeRequirement(project.id(), requirement.id(), "MOCK", 25,
                "progress-independent", context.username(), context);
        assertThat(independent.status()).isEqualTo(AnalysisStatus.SUCCESS);
        assertThat(observed).hasSize(3);
        assertThat(observed.get(0).path("portfolioAttempt").asInt()).isEqualTo(1);
        assertThat(observed.get(1).path("portfolioAttempt").asInt()).isEqualTo(2);
        assertThat(observed.get(1).path("portfolioJobId").asText()).isEqualTo(first.id());
        assertThat(observed.get(2).path("portfolioJobId").asText()).isNotEqualTo(first.id());
        assertThat(observed.get(2).path("portfolioItemId").asLong()).isNotEqualTo(first.items().getFirst().id());
    }

    @Test
    void olderProvenanceKeepsItsIdentityWithoutInventingAPortfolioClaim() {
        var mapper = new tools.jackson.databind.ObjectMapper();
        var legacy = mapper.readValue("""
                {"projectId":7,"requirementId":11,"snapshotId":"saved",\
                "analysisSessionId":"portfolio:saved","requirementVersionId":13}
                """, com.taxonomy.dto.AnalysisProvenance.class);
        assertThat(legacy).isEqualTo(new com.taxonomy.dto.AnalysisProvenance(7L, 11L, "saved", "portfolio:saved", 13L));
        var json = mapper.valueToTree(legacy);
        for (String field : List.of("portfolioJobId", "portfolioItemId", "portfolioAttempt")) {
            assertThat(json.hasNonNull(field)).isFalse();
        }
        assertThat(new com.taxonomy.dto.AnalysisProvenance(7L, 11L, "saved", "portfolio:saved")
                .requirementVersionId()).isNull();
    }

    @Test
    void createsOneImmutableSnapshotPerRequirement() {
        WorkspaceContext context = context("batch-success");
        ProjectView project = createProject(context);
        createRequirement(project.id(), context, "REQ-001", "First requirement");
        createRequirement(project.id(), context, "REQ-002", "Second requirement");
        createRequirement(project.id(), context, "REQ-003", "Third requirement");
        when(analyzeRequirementUseCase.analyze(any(AnalyzeRequirementCommand.class)))
                .thenAnswer(invocation -> new AnalyzeRequirementResult(
                        successfulAnalysis(invocation.getArgument(0))));

        var job = analysisService.analyzeProject(
                project.id(),
                new AnalyzeProjectRequest(List.of(), true, "MOCK", 25, "success-batch"),
                context.username(),
                context);

        assertThat(job.status()).isEqualTo(AnalysisStatus.SUCCESS);
        assertThat(job.totalItems()).isEqualTo(3);
        assertThat(job.successfulItems()).isEqualTo(3);
        assertThat(job.failedItems()).isZero();
        assertThat(job.items()).allMatch(item -> item.snapshotId() != null);
        verify(analyzeRequirementUseCase, times(3)).analyze(any(AnalyzeRequirementCommand.class));

        List<RequirementView> requirements = projectService.listRequirements(
                project.id(), context.username(), context);
        assertThat(requirements).allMatch(requirement -> requirement.currentAnalysisSnapshotId() != null);
        for (RequirementView requirement : requirements) {
            var snapshots = analysisService.listSnapshots(
                    project.id(), requirement.id(), context.username(), context);
            assertThat(snapshots).hasSize(1);
            var detail = analysisService.getSnapshot(
                    project.id(), snapshots.get(0).id(), context.username(), context);
            assertThat(detail.analysis().getScores()).containsEntry("CP-1010", 80d);
            assertThat(detail.elementMappings()).singleElement()
                    .satisfies(mapping -> {
                        assertThat(mapping.nodeCode()).isEqualTo("CP-1010");
                        assertThat(mapping.directScore()).isEqualTo(80);
                        assertThat(mapping.mappingOrigin().name()).isEqualTo("DIRECT");
                    });
        }
    }

    @Test
    void queuedJobAndFailedRetryKeepAdmittedReasonLengthAfterPreferenceChangesAndSnapshotReload() throws Exception {
        String previous = preferences.getString("analysis.reason-length", "standard");
        WorkspaceContext context = context("frozen-reasons");
        ProjectView project = createProject(context);
        RequirementView requirement = createRequirement(project.id(), context, "REQ-001", "Frozen reason requirement");
        try {
            preferences.update(Map.of("analysis.reason-length", "detailed"), "test");
            var admitted = persistenceService.createOrReuseJob(project.id(), List.of(requirement.id()),
                    "MOCK", 25, "frozen-reasons", context.username(), context);
            assertThat(admitted.analysisReasonLength()).isEqualTo(AnalysisReasonLength.DETAILED);
            preferences.update(Map.of("analysis.reason-length", "short"), "test");
            doAnswer(invocation -> {
                AnalyzeRequirementCommand command = invocation.getArgument(0);
                assertThat(command.analysisReasonLength()).isEqualTo(AnalysisReasonLength.DETAILED);
                throw new IllegalStateException("simulated first-attempt provider failure");
            }).when(analyzeRequirementUseCase).analyze(any(AnalyzeRequirementCommand.class));

            var failed = analysisService.analyzeProject(project.id(),
                    new AnalyzeProjectRequest(List.of(requirement.id()), false, "MOCK", 25, "frozen-reasons"),
                    context.username(), context);
            assertThat(failed.id()).isEqualTo(admitted.id());
            assertThat(failed.status()).isEqualTo(AnalysisStatus.FAILED);
            assertThat(failed.items()).singleElement().satisfies(item -> {
                assertThat(item.status()).isEqualTo(AnalysisStatus.FAILED);
                assertThat(item.attempt()).isEqualTo(1);
                assertThat(item.snapshotId()).isNull();
                assertThat(item.errorMessage()).contains("simulated first-attempt provider failure");
            });
            assertThat(analysisService.getJob(failed.id(), project.id(), context.username(), context)
                    .analysisReasonLength()).isEqualTo(AnalysisReasonLength.DETAILED);
            assertThat(analysisService.listSnapshots(project.id(), requirement.id(), context.username(), context))
                    .isEmpty();

            preferences.update(Map.of("analysis.reason-length", "standard"), "test");
            doAnswer(invocation -> {
                AnalyzeRequirementCommand command = invocation.getArgument(0);
                assertThat(command.analysisReasonLength()).isEqualTo(AnalysisReasonLength.DETAILED);
                var result = successfulAnalysis(command);
                result.setAnalysisReasonLength(command.analysisReasonLength());
                result.setReasons(Map.of("CP-1010", "This recorded requirement supports the scored capability."));
                return new AnalyzeRequirementResult(result);
            }).when(analyzeRequirementUseCase).analyze(any(AnalyzeRequirementCommand.class));
            var completed = analysisService.retryFailed(
                    failed.id(), project.id(), context.username(), context);
            assertThat(completed.id()).isEqualTo(admitted.id());
            assertThat(completed.status()).isEqualTo(AnalysisStatus.SUCCESS);
            assertThat(completed.analysisReasonLength()).isEqualTo(AnalysisReasonLength.DETAILED);
            assertThat(completed.items()).singleElement().satisfies(item -> {
                assertThat(item.requirementId()).isEqualTo(requirement.id());
                assertThat(item.status()).isEqualTo(AnalysisStatus.SUCCESS);
                assertThat(item.attempt()).isEqualTo(2);
                assertThat(item.snapshotId()).isNotBlank();
            });
            var snapshot = analysisService.getSnapshot(project.id(), completed.items().getFirst().snapshotId(),
                    context.username(), context).analysis();
            assertThat(snapshot.getAnalysisReasonLength()).isEqualTo(AnalysisReasonLength.DETAILED);
            assertThat(snapshot.getReasons()).containsEntry("CP-1010", "This recorded requirement supports the scored capability.");
            assertThat(analysisService.listSnapshots(project.id(), requirement.id(), context.username(), context))
                    .hasSize(1);
            verify(analyzeRequirementUseCase, times(2)).analyze(any(AnalyzeRequirementCommand.class));
            var next = persistenceService.createOrReuseJob(project.id(), List.of(requirement.id()),
                    "MOCK", 25, "new-standard-job", context.username(), context);
            assertThat(next.id()).isNotEqualTo(admitted.id());
            assertThat(next.analysisReasonLength()).isEqualTo(AnalysisReasonLength.STANDARD);
        } finally {
            preferences.update(Map.of("analysis.reason-length", previous), "test");
        }
    }

    @Test
    void isolatesFailedRequirementAndRetriesOnlyThatItem() {
        WorkspaceContext context = context("batch-partial");
        ProjectView project = createProject(context);
        createRequirement(project.id(), context, "REQ-001", "Successful requirement one");
        RequirementView failing = createRequirement(
                project.id(), context, "REQ-002", "FAIL this requirement once");
        createRequirement(project.id(), context, "REQ-003", "Successful requirement three");
        when(analyzeRequirementUseCase.analyze(any(AnalyzeRequirementCommand.class)))
                .thenAnswer(invocation -> {
                    AnalyzeRequirementCommand command = invocation.getArgument(0);
                    if (command.businessText().contains("FAIL")) {
                        throw new IllegalStateException("simulated provider failure");
                    }
                    return new AnalyzeRequirementResult(successfulAnalysis(command));
                });

        var partial = analysisService.analyzeProject(
                project.id(),
                new AnalyzeProjectRequest(List.of(), true, "MOCK", 25, "partial-batch"),
                context.username(),
                context);

        assertThat(partial.status()).isEqualTo(AnalysisStatus.PARTIAL);
        assertThat(partial.successfulItems()).isEqualTo(2);
        assertThat(partial.failedItems()).isEqualTo(1);
        assertThat(partial.items()).filteredOn(item -> item.status() == AnalysisStatus.FAILED)
                .singleElement()
                .satisfies(item -> {
                    assertThat(item.requirementId()).isEqualTo(failing.id());
                    assertThat(item.errorMessage()).contains("simulated provider failure");
                });

        when(analyzeRequirementUseCase.analyze(any(AnalyzeRequirementCommand.class)))
                .thenAnswer(invocation -> new AnalyzeRequirementResult(
                        successfulAnalysis(invocation.getArgument(0))));
        var completed = analysisService.retryFailed(
                partial.id(), project.id(), context.username(), context);

        assertThat(completed.status()).isEqualTo(AnalysisStatus.SUCCESS);
        assertThat(completed.successfulItems()).isEqualTo(3);
        assertThat(completed.failedItems()).isZero();
        assertThat(completed.items()).filteredOn(item -> item.requirementId().equals(failing.id()))
                .singleElement()
                .satisfies(item -> {
                    assertThat(item.attempt()).isEqualTo(2);
                    assertThat(item.status()).isEqualTo(AnalysisStatus.SUCCESS);
                    assertThat(item.snapshotId()).isNotBlank();
                });
        verify(analyzeRequirementUseCase, times(4)).analyze(any(AnalyzeRequirementCommand.class));
    }

    @Test
    void reusesClientIdempotencyKeyWithoutCreatingAnotherSnapshot() {
        WorkspaceContext context = context("idempotency");
        ProjectView project = createProject(context);
        createRequirement(project.id(), context, "REQ-001", "Idempotent requirement");
        when(analyzeRequirementUseCase.analyze(any(AnalyzeRequirementCommand.class)))
                .thenAnswer(invocation -> new AnalyzeRequirementResult(
                        successfulAnalysis(invocation.getArgument(0))));
        AnalyzeProjectRequest request = new AnalyzeProjectRequest(
                List.of(), true, "MOCK", 25, "stable-client-key");

        var first = analysisService.analyzeProject(
                project.id(), request, context.username(), context);
        var second = analysisService.analyzeProject(
                project.id(), request, context.username(), context);

        assertThat(second.id()).isEqualTo(first.id());
        verify(analyzeRequirementUseCase, times(1)).analyze(any(AnalyzeRequirementCommand.class));
    }

    private AnalysisResult successfulAnalysis(AnalyzeRequirementCommand command) {
        RequirementElementView element = new RequirementElementView();
        element.setNodeCode("CP-1010");
        element.setTitle("Example Capability");
        element.setTaxonomySheet("CP");
        element.setRelevance(0.80);
        element.setDirectLlmScore(80);
        element.setTaxonomyDepth(2);
        element.setHierarchyPath("CP > CP-1000 > CP-1010");
        element.setOrigin(NodeOrigin.DIRECT_SCORED);
        element.setSelectedForImpact(true);
        element.setPresenceReason("Direct match for " + command.businessText());

        RequirementArchitectureView architecture = new RequirementArchitectureView();
        architecture.setIncludedElements(List.of(element));
        architecture.setTotalElements(1);

        AnalysisResult result = new AnalysisResult(Map.of("CP-1010", 80), List.of());
        result.setStatus("SUCCESS");
        result.setArchitectureView(architecture);
        result.setViewContext(new ViewContext(
                "0123456789abcdef", "draft", Instant.now(), false, false, false));
        return result;
    }

    private ProjectView createProject(WorkspaceContext context) {
        return projectService.createProject(
                new CreateProjectRequest(
                        "P-" + shortId(),
                        "Batch analysis project",
                        null,
                        ProjectStatus.ACTIVE,
                        null,
                        null,
                        null,
                        null),
                context.username(),
                context);
    }

    private RequirementView createRequirement(Long projectId,
                                              WorkspaceContext context,
                                              String key,
                                              String text) {
        return projectService.createRequirement(
                projectId,
                new CreateRequirementRequest(
                        key,
                        key + " title",
                        text,
                        RequirementStatus.APPROVED,
                        50,
                        Criticality.MEDIUM,
                        RequirementType.FUNCTIONAL,
                        ReviewStatus.CONFIRMED,
                        context.username(),
                        "Initial version",
                        null),
                context.username(),
                context);
    }

    private WorkspaceContext context(String username) {
        return PortfolioAnalysisWorkspace.select(workspaceResolver, username);
    }

    private String shortId() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private static String sha256(String value) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
        return java.util.HexFormat.of().formatHex(digest);
    }
}
