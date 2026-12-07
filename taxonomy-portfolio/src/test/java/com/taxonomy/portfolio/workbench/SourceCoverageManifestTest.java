package com.taxonomy.portfolio.workbench;

import com.taxonomy.dsl.command.ArchitectureCommand.DeleteRequirementMapping;
import com.taxonomy.dsl.command.ArchitectureCommand.UpsertRequirementMapping;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementRelationshipView;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.dto.PortfolioDtos.ProjectView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementVersionView;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotDetail;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotSummary;
import com.taxonomy.portfolio.dto.PortfolioDtos.SourceReference;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.ProjectStatus;
import com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.service.PortfolioJsonCodec;
import com.taxonomy.portfolio.service.ProjectPortfolioService;
import com.taxonomy.portfolio.workbench.SourceCoverageManifest.Gap;
import com.taxonomy.portfolio.workbench.SourceCoverageManifest.RecordExternalVerification;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceDslReadPort;
import com.taxonomy.workspace.service.WorkspaceResolver;
import com.taxonomy.workspace.service.WorkspaceVerificationLedger;
import com.taxonomy.workspace.service.WorkspaceVerificationLedger.Entry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static com.taxonomy.portfolio.workbench.SourceCoverageManifest.GapCode.*;
import static com.taxonomy.portfolio.workbench.SourceCoverageManifest.GapState.MISSING;
import static com.taxonomy.portfolio.workbench.SourceCoverageManifest.GapState.STALE;
import static com.taxonomy.portfolio.workbench.SourceCoverageManifest.VerificationOutcome.PASSED;
import static com.taxonomy.workspace.service.WorkspaceDslReadPort.CommitRelationship.ANCESTOR;
import static com.taxonomy.workspace.service.WorkspaceDslReadPort.CommitRelationship.SAME;
import static com.taxonomy.workspace.service.WorkspaceDslReadPort.CommitRelationship.UNRELATED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SourceCoverageManifestTest {
    private static final String ANALYSIS_COMMIT = "a".repeat(40);
    private static final String REVIEW_COMMIT = "b".repeat(40);
    private static final String HEAD = "c".repeat(40);
    private static final String SNAPSHOT = "snapshot-flood-warning";
    private static final String ROUTE = "/api/projects/15/architecture-workbench/" + SNAPSHOT + ".source-coverage.json";
    private static final String RECORD_ROUTE = "/api/projects/15/architecture-workbench/" + SNAPSHOT + "/external-verifications";
    private static final String TEXT = "Display the current flood warning status.";
    private static final String ORIGINAL = "Publish the current flood warning status on a public dashboard.";
    private static final String TEXT_HASH = StableIdentityHash.sha256(TEXT);
    private static final Instant REVIEWED_AT = Instant.parse("2026-11-19T13:14:15Z");
    private static final RepositoryContext SOURCE = RepositoryContext.workspace("flood-repo", "review-space", "warning-review", "alice");
    private static final SourceReference ORIGINAL_REFERENCE = new SourceReference(31L, 47L, List.of(), "Warning bulletin", 4, ORIGINAL);

    private final PortfolioAnalysisPersistenceService snapshots = mock(PortfolioAnalysisPersistenceService.class);
    private final ProjectPortfolioService projects = mock(ProjectPortfolioService.class);
    private final WorkspaceDslReadPort repositories = mock(WorkspaceDslReadPort.class);
    private final WorkspaceDslReadPort.RepositoryRead git = mock(WorkspaceDslReadPort.RepositoryRead.class);
    private final WorkspaceVerificationLedger verificationLedger = mock(WorkspaceVerificationLedger.class);
    private final SourceCoverageManifestService service = new SourceCoverageManifestService(snapshots, projects,
            repositories, new PortfolioJsonCodec(JsonMapper.builder().build()), verificationLedger);

    @BeforeEach
    void authorizeSnapshotScopeAndExactVersion() {
        var context = WorkspaceResolver.workspaceContext(SOURCE);
        when(projects.getProject(15L, "alice", context)).thenReturn(new ProjectView(15L, "FLOOD", "Flood warnings", null,
                ProjectStatus.PLANNING, "alice", SOURCE.workspaceId(), null, null, null, null, REVIEWED_AT, REVIEWED_AT, 1, 0, 0));
        version(ORIGINAL_REFERENCE);
        when(repositories.openRead(SOURCE)).thenReturn(git);
    }

    @Test
    void downloadsAStableExampleAndKeepsTheAnalysisCheckpointSeparateFromTheReviewCheckpoint() throws Exception {
        retain(ANALYSIS_COMMIT, "CP-1");
        when(git.currentHead()).thenReturn(HEAD);
        when(git.relationshipsTo(HEAD, List.of(ANALYSIS_COMMIT))).thenReturn(List.of(ANCESTOR));
        when(git.relationshipsTo(HEAD, List.of(REVIEW_COMMIT))).thenReturn(List.of(ANCESTOR));
        when(git.dslAtCommit(ANALYSIS_COMMIT)).thenReturn(Optional.of(document(ORIGINAL_REFERENCE) + element("CP-1")));
        String reviewed = document(ORIGINAL_REFERENCE) + element("CP-1") + mapping("CP-1", SNAPSHOT, "CONFIRMED");
        when(git.dslAtCommit(REVIEW_COMMIT)).thenReturn(Optional.of(reviewed));

        var resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveUnambiguousRepositoryForRead()).thenReturn(SOURCE);
        var mvc = MockMvcBuilders.standaloneSetup(new SourceCoverageManifestController(service, resolver)).build();
        String sample = mvc.perform(get(ROUTE).param("checkpoint", REVIEW_COMMIT))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"source-coverage.json\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.schemaVersion").value(1))
                .andExpect(jsonPath("$.scope.repositoryId").value("flood-repo"))
                .andExpect(jsonPath("$.scope.branch").value("warning-review"))
                .andExpect(jsonPath("$.requirementVersion.versionId").value(7))
                .andExpect(jsonPath("$.requirementVersion.versionNumber").value(2))
                .andExpect(jsonPath("$.requirementVersion.contentSha256").value(TEXT_HASH))
                .andExpect(jsonPath("$.requirementVersion.semanticRequirementId").value("flood-warning"))
                .andExpect(jsonPath("$.sourcePassages[0].evidence").value("RECORDED_ORIGINAL"))
                .andExpect(jsonPath("$.sourcePassages[0].sourceVersionId").value(47))
                .andExpect(jsonPath("$.sourcePassages[0].pageNumber").value(4))
                .andExpect(jsonPath("$.sourcePassages[0].originalTextSha256").value(StableIdentityHash.sha256(ORIGINAL)))
                .andExpect(jsonPath("$.snapshot.id").value(SNAPSHOT))
                .andExpect(jsonPath("$.snapshot.analysisCommitSha").value(ANALYSIS_COMMIT))
                .andExpect(jsonPath("$.checkpoint.commitSha").value(REVIEW_COMMIT))
                .andExpect(jsonPath("$.checkpoint.documentSha256").value(StableIdentityHash.sha256(reviewed)))
                .andExpect(jsonPath("$.checkpoint.selection").value("EXPLICIT"))
                .andExpect(jsonPath("$.decisions[0].mappingKey").value("mapping:flood-warning -> CP-1"))
                .andExpect(jsonPath("$.decisions[0].reviewStatus").value("CONFIRMED"))
                .andExpect(jsonPath("$.decisions[0].architectureId").value("CP-1"))
                .andExpect(jsonPath("$.decisions[0].actor").value("alice"))
                .andExpect(jsonPath("$.gaps").isEmpty())
                .andReturn().getResponse().getContentAsString();
        assertThat(mvc.perform(get(ROUTE).param("checkpoint", REVIEW_COMMIT))
                .andReturn().getResponse().getContentAsString()).isEqualTo(sample);

        mvc.perform(get(ROUTE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.checkpoint.commitSha").value(ANALYSIS_COMMIT))
                .andExpect(jsonPath("$.checkpoint.selection").value("ANALYSIS_RECORD"))
                .andExpect(jsonPath("$.decisions").isEmpty())
                .andExpect(jsonPath("$.gaps[0].code").value("DECISION_NOT_CHECKPOINTED"));
        verify(git, never()).dslAtCommit(HEAD);
    }

    @Test
    void recordsStableGapsForStalePassagesAndDecisionsAndForMissingSemanticElements() throws Exception {
        retain(ANALYSIS_COMMIT, "CP-4", "CP-2", "CP-1", "CP-3", "CP-5");
        var recorded = new SourceReference(31L, 47L, List.of(203L, 201L), null, null, null);
        version(new SourceReference(31L, 47L, List.of(202L, 201L), null, null, null));
        when(git.currentHead()).thenReturn(HEAD);
        when(git.relationshipsTo(HEAD, List.of(REVIEW_COMMIT))).thenReturn(List.of(ANCESTOR));
        when(git.dslAtCommit(REVIEW_COMMIT)).thenReturn(Optional.of(document(recorded)
                + element("CP-1") + mapping("CP-1", SNAPSHOT, "CONFIRMED")
                + element("CP-2") + mapping("CP-2", "old-snapshot", "CONFIRMED")
                + element("CP-3") + mapping("CP-3", SNAPSHOT, "PROPOSED")
                + mapping("CP-4", SNAPSHOT, "REJECTED") + element("CP-5")));

        var manifest = service.load(15L, SNAPSHOT, REVIEW_COMMIT, SOURCE);

        assertThat(manifest.sourcePassages()).extracting(SourceCoverageManifest.Passage::fragmentId).containsExactly(201L, 202L);
        assertThat(manifest.decisions()).extracting(SourceCoverageManifest.Decision::architectureId).containsExactly("CP-1");
        assertThat(manifest.gaps()).containsExactly(
                new Gap(STALE, SOURCE_PASSAGE_MISMATCH, "requirementVersion:FLOOD WARN 2", null),
                new Gap(STALE, DECISION_SNAPSHOT_MISMATCH, "mapping:flood-warning -> CP-2", "old-snapshot"),
                new Gap(MISSING, DECISION_EVIDENCE_INCOMPLETE, "mapping:flood-warning -> CP-3", "PROPOSED"),
                new Gap(MISSING, SEMANTIC_ELEMENT_NOT_CHECKPOINTED, "CP-4", "mapping:flood-warning -> CP-4"),
                new Gap(MISSING, DECISION_NOT_CHECKPOINTED, "mapping:flood-warning -> CP-5", null),
                new Gap(MISSING, RELATION_DECISION_NOT_CHECKPOINTED, "relation:CP-1 REALIZES CP-2", null));
    }

    @Test
    void keepsMissingSourceAndUnrelatedCheckpointExplicitWithoutReadingBranchTipContent() throws Exception {
        retain(null, "CP-1");
        version(null);
        var noCheckpoint = service.load(15L, SNAPSHOT, null, SOURCE);
        assertThat(noCheckpoint.gaps()).extracting(Gap::code).containsExactly(CHECKPOINT_NOT_RECORDED, SOURCE_PASSAGE_NOT_RECORDED);
        assertThat(noCheckpoint.snapshot().candidateArchitectureIds()).containsExactly("CP-1");
        verifyNoInteractions(repositories);

        when(git.currentHead()).thenReturn(HEAD);
        when(git.relationshipsTo(HEAD, List.of(REVIEW_COMMIT))).thenReturn(List.of(UNRELATED));
        var unrelated = service.load(15L, SNAPSHOT, REVIEW_COMMIT, SOURCE);
        assertThat(unrelated.gaps()).extracting(Gap::code).containsExactly(CHECKPOINT_UNAVAILABLE, SOURCE_PASSAGE_NOT_RECORDED);
        assertThat(unrelated.checkpoint().documentSha256()).isNull();
        verify(git, never()).dslAtCommit(anyString());
    }

    @Test
    void refusesTheWrongBranchBeforeReadingGitAndRejectsAbbreviatedCommitIds() {
        retain(ANALYSIS_COMMIT, "CP-1");
        assertThatThrownBy(() -> service.load(15L, SNAPSHOT, "abc", SOURCE)).isInstanceOf(PortfolioException.class)
                .hasMessage("checkpoint must be a full Git object ID");
        var wrongBranch = RepositoryContext.workspace(SOURCE.repositoryId(), SOURCE.workspaceId(), "other-branch", "alice");
        when(snapshots.getSnapshot(15L, SNAPSHOT, "alice", WorkspaceResolver.workspaceContext(wrongBranch)))
                .thenReturn(snapshot(ANALYSIS_COMMIT, "CP-1"));
        assertThatThrownBy(() -> service.load(15L, SNAPSHOT, REVIEW_COMMIT, wrongBranch)).isInstanceOf(PortfolioException.class)
                .hasMessage("Analysis snapshot not found in the selected source");
        verifyNoInteractions(repositories);
    }

    @Test
    void retainsExternalResultAtItsTestedCheckpointAndOnlyStalesChangedAllocations() throws Exception {
        retain(ANALYSIS_COMMIT, "CP-1");
        String unrelated = "d".repeat(40);
        String changed = "e".repeat(40);
        String removed = "f".repeat(40);
        String versionChanged = "1".repeat(40);
        String base = document(ORIGINAL_REFERENCE) + element("CP-1");
        var commands = new ArchitectureDslCommands();
        String allocated = commands.apply(base, new UpsertRequirementMapping("flood-warning", "CP-1",
                "Allocated flood warning display", Map.of())).dsl();
        verifyCheckpoint(ANALYSIS_COMMIT, base);
        verifyCheckpoint(REVIEW_COMMIT, allocated);
        verifyCheckpoint(unrelated, allocated + element("CP-2"));
        verifyCheckpoint(changed, commands.apply(allocated, new UpsertRequirementMapping("flood-warning", "CP-1",
                "Changed display allocation", Map.of())).dsl());
        verifyCheckpoint(removed, commands.apply(allocated, new DeleteRequirementMapping("flood-warning", "CP-1")).dsl());
        verifyCheckpoint(versionChanged, allocated.replace("x-version: \"2\"", "x-version: \"3\""));
        when(git.relationshipsTo(ANALYSIS_COMMIT, List.of(REVIEW_COMMIT))).thenReturn(List.of(UNRELATED));
        when(git.relationshipsTo(REVIEW_COMMIT, List.of(REVIEW_COMMIT))).thenReturn(List.of(SAME));
        for (String descendant : List.of(unrelated, changed, removed, versionChanged)) {
            when(git.relationshipsTo(descendant, List.of(REVIEW_COMMIT))).thenReturn(List.of(ANCESTOR));
        }
        var stored = new AtomicReference<Entry>();
        String subject = StableIdentityHash.sha256("FLOOD\0WARN");
        when(verificationLedger.append(eq(SOURCE), eq(subject), eq(REVIEW_COMMIT), anyString())).thenAnswer(invocation -> {
            var entry = new Entry("receipt-1", REVIEW_COMMIT, "alice", REVIEWED_AT, invocation.getArgument(3));
            stored.set(entry);
            return entry;
        });
        when(verificationLedger.list(SOURCE, subject)).thenAnswer(invocation -> List.of(stored.get()));
        var resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveUnambiguousRepositoryForRead()).thenReturn(SOURCE);
        var mvc = MockMvcBuilders.standaloneSetup(new SourceCoverageManifestController(service, resolver)).build();

        mvc.perform(post(RECORD_ROUTE).contentType(MediaType.APPLICATION_JSON).content("""
                {"checkpoint":"%s","modelId":"CP-1","outcome":"PASSED","tool":"Warning display simulator","evidenceReference":"run-533"}
                """.formatted(REVIEW_COMMIT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("receipt-1"))
                .andExpect(jsonPath("$.checkpoint").value(REVIEW_COMMIT))
                .andExpect(jsonPath("$.freshness").value("CURRENT"));
        String historical = mvc.perform(get(ROUTE).param("checkpoint", REVIEW_COMMIT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.externalVerifications[0].snapshotId").value(SNAPSHOT))
                .andExpect(jsonPath("$.externalVerifications[0].requirementVersionId").value(7))
                .andExpect(jsonPath("$.externalVerifications[0].requirementSha256").value(TEXT_HASH))
                .andExpect(jsonPath("$.externalVerifications[0].modelId").value("CP-1"))
                .andExpect(jsonPath("$.externalVerifications[0].checkpoint").value(REVIEW_COMMIT))
                .andExpect(jsonPath("$.externalVerifications[0].recordedBy").value("alice"))
                .andExpect(jsonPath("$.externalVerifications[0].evidenceReference").value("run-533"))
                .andExpect(jsonPath("$.externalVerifications[0].outcome").value("PASSED"))
                .andExpect(jsonPath("$.externalVerifications[0].freshness").value("CURRENT"))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(get(ROUTE).param("checkpoint", unrelated)).andExpect(status().isOk())
                .andExpect(jsonPath("$.externalVerifications[0].freshness").value("CURRENT"));
        mvc.perform(get(ROUTE).param("checkpoint", changed)).andExpect(status().isOk())
                .andExpect(jsonPath("$.externalVerifications[0].checkpoint").value(REVIEW_COMMIT))
                .andExpect(jsonPath("$.externalVerifications[0].outcome").value("PASSED"))
                .andExpect(jsonPath("$.externalVerifications[0].freshness").value("STALE"))
                .andExpect(jsonPath("$.externalVerifications[0].staleness").value("MODEL_ALLOCATION_CHANGED"));
        mvc.perform(get(ROUTE).param("checkpoint", removed)).andExpect(status().isOk())
                .andExpect(jsonPath("$.externalVerifications[0].staleness").value("MODEL_ALLOCATION_MISSING"));
        mvc.perform(get(ROUTE).param("checkpoint", versionChanged)).andExpect(status().isOk())
                .andExpect(jsonPath("$.externalVerifications[0].staleness").value("REQUIREMENT_VERSION_CHANGED"));
        mvc.perform(get(ROUTE)).andExpect(status().isOk()).andExpect(jsonPath("$.externalVerifications").isEmpty());
        assertThat(mvc.perform(get(ROUTE).param("checkpoint", REVIEW_COMMIT)).andReturn().getResponse().getContentAsString())
                .isEqualTo(historical);

        // Full-history import can remap the database ID without changing the business version or Git objects.
        when(snapshots.getSnapshot(15L, SNAPSHOT, "alice", WorkspaceResolver.workspaceContext(SOURCE)))
                .thenReturn(snapshot(ANALYSIS_COMMIT, 8L, "CP-1"));
        version(8L, ORIGINAL_REFERENCE);
        mvc.perform(get(ROUTE).param("checkpoint", REVIEW_COMMIT)).andExpect(status().isOk())
                .andExpect(jsonPath("$.requirementVersion.versionId").value(8))
                .andExpect(jsonPath("$.externalVerifications[0].requirementVersionId").value(7))
                .andExpect(jsonPath("$.externalVerifications[0].freshness").value("CURRENT"));
        verify(git, never()).dslAtCommit(HEAD);
    }

    @Test
    void rejectsUnreachableCheckpointsWrongVersionsAndMissingAllocationsBeforeAppending() throws Exception {
        retain(ANALYSIS_COMMIT, "CP-1");
        var request = new RecordExternalVerification(REVIEW_COMMIT, "CP-1", PASSED, "Simulator", "run-533");
        when(git.currentHead()).thenReturn(HEAD);
        when(git.relationshipsTo(HEAD, List.of(REVIEW_COMMIT))).thenReturn(List.of(UNRELATED));
        assertThatThrownBy(() -> service.recordExternalVerification(15L, SNAPSHOT, request, SOURCE))
                .isInstanceOf(PortfolioException.class).hasMessageContaining("checkpoint is unavailable");
        verify(git, never()).dslAtCommit(anyString());

        String current = document(ORIGINAL_REFERENCE) + element("CP-1");
        verifyCheckpoint(REVIEW_COMMIT, current.replace("x-version: \"2\"", "x-version: \"3\""));
        assertThatThrownBy(() -> service.recordExternalVerification(15L, SNAPSHOT, request, SOURCE))
                .isInstanceOf(PortfolioException.class).hasMessageContaining("requirement version is unavailable");
        verifyCheckpoint(REVIEW_COMMIT, current);
        assertThatThrownBy(() -> service.recordExternalVerification(15L, SNAPSHOT, request, SOURCE))
                .isInstanceOf(PortfolioException.class).hasMessageContaining("must be allocated");
        assertThatThrownBy(() -> service.recordExternalVerification(15L, SNAPSHOT, request,
                RepositoryContext.centralRead(SOURCE.repositoryId(), SOURCE.branch(), SOURCE.username())))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(verificationLedger);
    }

    private void verifyCheckpoint(String checkpoint, String dsl) throws Exception {
        when(git.currentHead()).thenReturn(HEAD);
        when(git.relationshipsTo(HEAD, List.of(checkpoint))).thenReturn(List.of(ANCESTOR));
        when(git.dslAtCommit(checkpoint)).thenReturn(Optional.of(dsl));
    }

    private void retain(String commit, String... candidates) {
        when(snapshots.getSnapshot(15L, SNAPSHOT, "alice", WorkspaceResolver.workspaceContext(SOURCE)))
                .thenReturn(snapshot(commit, candidates));
    }

    private static SnapshotDetail snapshot(String commit, String... candidates) {
        return snapshot(commit, 7L, candidates);
    }

    private static SnapshotDetail snapshot(String commit, long requirementVersionId, String... candidates) {
        var view = new RequirementArchitectureView();
        view.setIncludedElements(Arrays.stream(candidates).map(code -> {
            var element = new RequirementElementView();
            element.setNodeCode(code);
            return element;
        }).toList());
        if (candidates.length > 1) {
            var relation = new RequirementRelationshipView();
            relation.setSourceCode("CP-1");
            relation.setRelationType("REALIZES");
            relation.setTargetCode("CP-2");
            view.setIncludedRelationships(List.of(relation));
        }
        var analysis = new AnalysisResult();
        analysis.setArchitectureView(view);
        var summary = new SnapshotSummary(SNAPSHOT, 15L, 5L, "WARN", requirementVersionId, 2, "job-flood",
                AnalysisStatus.SUCCESS, "MOCK", "fixture", "taxonomy-fingerprint", "prompt-fingerprint",
                SOURCE.workspaceId(), SOURCE.branch(), commit, REVIEWED_AT.minusSeconds(500), 100, 0, null);
        return new SnapshotDetail(summary, analysis, null, null, null, List.of(), List.of());
    }

    private void version(SourceReference reference) {
        version(7L, reference);
    }

    private void version(long versionId, SourceReference reference) {
        when(projects.findRequirementVersion(15L, 5L, versionId, "alice", WorkspaceResolver.workspaceContext(SOURCE)))
                .thenReturn(Optional.of(new RequirementVersionView(versionId, 2, TEXT, TEXT_HASH, null, "alice",
                        REVIEWED_AT.minusSeconds(800), reference)));
    }

    private static String document(SourceReference source) {
        String sourceFields = "  sourceArtifactId: \"31\";\n  sourceVersionId: \"47\";\n  sourceFragmentIds: \""
                + source.sourceFragmentIds() + "\";\n";
        if (source.originalText() != null) sourceFields += "  sectionReference: \"Warning bulletin\";\n  pageNumber: \"4\";\n"
                + "  originalText: \"" + ORIGINAL + "\";\n";
        return """
                requirementVersion FLOOD WARN 2 {
                  x-portfolio-managed: "true";
                  text: "%s";
                  contentHash: "%s";
                %s}
                requirement flood-warning {
                  x-portfolio-managed: "true";
                  x-project-key: "FLOOD";
                  x-requirement-key: "WARN";
                  x-version: "2";
                  text: "%s";
                  x-content-hash: "%s";
                }
                """.formatted(TEXT, TEXT_HASH, sourceFields, TEXT, TEXT_HASH);
    }

    private static String element(String id) {
        return "element " + id + " type Capability {\n  title: \"Flood warning capability\";\n}\n";
    }

    private static String mapping(String target, String snapshot, String status) {
        return """
                mapping flood-warning -> %s {
                  x-portfolio-managed: "true";
                  source: "%s";
                  x-review-status: "%s";
                  x-decision-by: "alice";
                  x-decision-at: "%s";
                }
                """.formatted(target, snapshot, status, REVIEWED_AT);
    }
}
