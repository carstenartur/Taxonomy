package com.taxonomy.composition.architecture;

import com.taxonomy.dsl.command.ArchitectureSemanticPatch;
import com.taxonomy.dsl.requirements.RequirementRealization;
import com.taxonomy.editor.ArchitectureCheckpointWriter;
import com.taxonomy.editor.ArchitectureCommandPort.Context;
import com.taxonomy.editor.ArchitectureEditorService;
import com.taxonomy.editor.persistence.EditorJournal;
import com.taxonomy.portfolio.dto.PortfolioDtos.CreateRequirementVersionRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.UpdateProjectRequest;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import com.taxonomy.workspace.storage.DslGitRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/** Persistent application contracts; no remote analysis, shell Git, or container prerequisites. */
@SpringBootTest
@WithMockUser(username = "alice", roles = {"USER", "ARCHITECT", "ADMIN"})
@Tag("ci-app-shard-spring-context-b")
class ArchitectureLifecycleServiceTest extends LifecycleTestSupport {
    @Autowired ObjectMapper json;

    @Test
    void rejectedMappingsStayInGitButOnlyEligibleMappingsForTheRequirementCanSupportItsReview() throws Exception {
        var context = workspace("mapping-review");
        create(context, null, "MAPPINGS", "REQ-1", "Record events");
        String owner = requirement(lifecycle.overview(context, null, null), "MAPPINGS", "REQ-1").id();
        String source = editor.read(context, null).dsl() + """

                mapping %1$s -> recorder {
                  x-origin: "FRAGMENT_PROPOSAL";
                  x-review-status: "REJECTED";
                }
                mapping %1$s -> exporter {
                  x-origin: "FRAGMENT_PROPOSAL";
                  x-review-status: "CONFIRMED";
                }
                mapping %1$s -> dashboard {
                  source: "legacy";
                }
                """.formatted(owner);
        String commit = git.resolveRepository(context).commitDsl("draft", source, "alice", "Review mappings");
        var historical = lifecycle.overview(context, commit, null);
        String confirmed = "mapping:" + owner + " -> exporter";
        var mappings = historical.dependencies().stream().filter(d -> "mapping".equals(d.kind())).toList();
        assertThat(mappings).extracting(ArchitectureLifecycleService.Dependency::id)
                .containsExactlyInAnyOrder(confirmed, "mapping:" + owner + " -> dashboard");
        assertThat(mappings).allSatisfy(d -> assertThat(d.mappingRequirementId()).isEqualTo(owner));
        assertThat(editor.read(context, commit).dsl()).contains("x-review-status: \"REJECTED\"");
        rejected("INVALID_DEPENDENCY", () -> ArchitectureLifecycleService.expandDependencies(
                source, owner, List.of("mapping:" + owner + " -> recorder")));
        rejected("INVALID_DEPENDENCY", () -> ArchitectureLifecycleService.expandDependencies(
                source, owner + "0", List.of(confirmed)));
        assertThat(ArchitectureLifecycleService.expandDependencies(source, owner, List.of(confirmed)))
                .containsExactlyInAnyOrder(confirmed, "element:exporter");
    }

    @Test
    void githubReviewRejectsAnArtifactAfterTheActualCheckpointMoves(@org.junit.jupiter.api.io.TempDir Path temporary)
            throws Exception {
        var context = workspace("github-review");
        var saved = create(context, null, "HISTORY", "REQ-1", "Export <script>alert(1)</script> [events] @team");
        var reviewed = decide(context, saved.projectId(), saved.requirementId(), null, "COMPLETE",
                List.of("relation:recorder DEPENDS_ON exporter"));
        var before = lifecycle.overview(context, null, null);
        var checkpoint = lifecycle.overview(context, reviewed.checkpoint().commitId(), null);
        // The selected requirement stays unchanged. Even an unrelated commit invalidates the package.
        var second = create(context, saved.projectId(), null, "REQ-2", "DO NOT EXPORT");
        var after = lifecycle.overview(context, null, null);
        var moved = lifecycle.overview(context, second.publication().checkpoint().commitId(), null);
        assertThat(before.context().commit()).isNotEqualTo(after.context().commit());
        var inputs = temporary.resolve("inputs.json");
        Files.writeString(inputs, json.writeValueAsString(List.of(before, checkpoint, after, moved)));
        var log = temporary.resolve("probe.log");
        var process = new ProcessBuilder(System.getProperty("taxonomy.node.executable", "node"),
                "src/test/js/github-review-bridge.mjs", inputs.toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertThat(process.waitFor(40, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).as(Files.readString(log)).isZero();
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    @Test
    void briefPinsUseScopedCurrentVersionsAndRejectTheWholeStaleOrForeignSelection() throws Exception {
        var context = workspace("brief-pins");
        var elsewhere = workspace("brief-foreign");
        var first = create(context, null, "BRIEF", "R1", "First source text");
        var second = create(context, first.projectId(), null, "R2", "Second source text");
        var foreign = create(elsewhere, null, "OTHER", "R1", "Foreign source text");
        editor.execute(context, new com.taxonomy.editor.ArchitectureCommandPort.Command(editor.read(context, null).context(),
                metadata("Create brief"), new com.taxonomy.editor.ArchitectureCommandPort.SemanticCommand(
                new com.taxonomy.dsl.command.ArchitectureCommand.SetArchitectureBrief(java.util.Map.of("objective", "Document sources")))));
        var stand = editor.read(context, null).context();
        var pins = List.of(pin(first, "First source"), pin(second, "Second source"));
        var original = new ArchitectureLifecycleService.ScopeRequest(stand, metadata("Bind two requirements"), pins, null);
        var before = capture(context);
        assertThatThrownBy(() -> lifecycle.previewScope(context, new ArchitectureLifecycleService.ScopeRequest(stand,
                original.metadata(), List.of(pins.getFirst(), pin(foreign, "Foreign")), null))).isInstanceOf(PortfolioException.class);
        rejected("REQUIREMENT_EVIDENCE_CHANGED", () -> lifecycle.previewScope(context, new ArchitectureLifecycleService.ScopeRequest(
                stand, original.metadata(), List.of(pin(first, "wrong excerpt")), null)));
        projects.updateProject(first.projectId(), new UpdateProjectRequest("Pending project rename", null, null, null, null, null, null),
                "alice", scope(context));
        var preview = lifecycle.previewScope(context, original);
        assertThat(preview.changes()).extracting(com.taxonomy.dsl.command.ArchitectureSemanticPatch.BlockChange::id)
                .containsExactly("source:architecture-brief");
        assertUnchanged(context, before);
        var accepted = lifecycle.acceptScope(context, new ArchitectureLifecycleService.ScopeRequest(stand,
                original.metadata(), pins, preview.fingerprint()));
        var checkpoint = accepted.checkpoint().commitId();
        var clear = new ArchitectureLifecycleService.ScopeRequest(accepted.context(), metadata("Clear assignments"), List.of(), null);
        var clearPreview = lifecycle.previewScope(context, clear);
        assertThat(clearPreview.changes()).extracting(com.taxonomy.dsl.command.ArchitectureSemanticPatch.BlockChange::id)
                .containsExactly("source:architecture-brief");
        assertThat(editor.read(context, checkpoint).dsl()).doesNotContain("Pending project rename");
        var old = com.taxonomy.dsl.planning.ArchitectureBrief.read(new com.taxonomy.dsl.command.ArchitectureDslCommands()
                .model(editor.read(context, checkpoint).dsl()));
        assertThat(old.bindings()).extracting(com.taxonomy.dsl.planning.ArchitectureBrief.Binding::evidenceQuote)
                .containsExactly("First source", "Second source");
        var next = new ArchitectureLifecycleService.ScopeRequest(accepted.context(), metadata("Review changed quote"),
                List.of(pin(first, "text"), pin(second, "Second source")), null);
        var nextPreview = lifecycle.previewScope(context, next);
        projects.addRequirementVersion(second.projectId(), second.requirementId(), new CreateRequirementVersionRequest(
                "New second text", "Source correction", null), "alice", scope(context));
        var beforeStaleAccept = capture(context);
        rejected("REQUIREMENT_VERSION_CHANGED", () -> lifecycle.acceptScope(context, new ArchitectureLifecycleService.ScopeRequest(
                next.context(), next.metadata(), next.pins(), nextPreview.fingerprint())));
        assertUnchanged(context, beforeStaleAccept);
        assertThat(editor.read(context, checkpoint).dsl()).isEqualTo(editor.read(context, null).dsl());
    }

    private ArchitectureLifecycleService.RequirementPin pin(ArchitectureRequirementService.Saved saved, String quote) {
        return new ArchitectureLifecycleService.RequirementPin(saved.projectId(), saved.requirementId(),
                saved.requirement().currentVersionId(), saved.requirement().currentVersion().contentHash(), quote);
    }

    @Test
    void aSharedContributorExtendsTheSameRequirementLifecycleAndRevocationClosesAccess() throws Exception {
        var owner = workspace("shared-contribution");
        var first = create(owner, null, "SHARED-LIFECYCLE", "REQ-1", "Retained requirement before sharing");
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(status ->
                assertThat(workspaces.updateCollaborationFlag(owner.workspaceId(), true)).isEqualTo(1));
        membership.assignRole(owner.repositoryId(), "bob", com.taxonomy.workspace.model.RepositoryRole.CONTRIBUTOR, "fixture");
        var contributor = RepositoryContext.collaborativeWorkspace(owner.repositoryId(), owner.workspaceId(), owner.branch(), "bob");
        assertThat(requirement(lifecycle.overview(contributor, null, null), "SHARED-LIFECYCLE", "REQ-1").text())
                .isEqualTo("Retained requirement before sharing");
        var second = create(contributor, first.projectId(), null, "REQ-2", "Contributor requirement in the same architecture");
        assertThat(second.projectId()).isEqualTo(first.projectId());
        assertThat(lifecycle.overview(contributor, null, null).requirements()).hasSize(2);
        membership.assignRole(owner.repositoryId(), "bob", com.taxonomy.workspace.model.RepositoryRole.READER, "fixture");
        rejected("NOT_FOUND", () -> lifecycle.overview(contributor, null, null));
    }

    @Test
    void previewIsReadOnlyAndAcceptanceRequiresItsExactRequirementVersionAndFingerprint() throws Exception {
        var context = workspace("preview");
        var saved = create(context, null, "REVIEW", "REQ-1", "Record every accepted event");
        var request = review(context, saved.projectId(), saved.requirementId(), null, "COMPLETE", List.of("element:recorder"));
        var before = capture(context);
        var preview = lifecycle.preview(context, request);
        assertThat(preview.realization().state()).isEqualTo(RequirementRealization.State.COMPLETE);
        assertThat(preview.realization().reviewed().actor()).isEqualTo("alice");
        assertThat(preview.realization().reviewed().contentHash()).isEqualTo(saved.requirement().currentVersion().contentHash());
        assertUnchanged(context, before);
        assertThat(requirement(lifecycle.overview(context, null, null), "REVIEW", "REQ-1").realization().state())
                .isEqualTo(RequirementRealization.State.OPEN);
        var wrongVersion = new ArchitectureLifecycleService.Request(request.context(), request.metadata(), request.projectId(), request.requirementId(),
                request.expectedVersionId(), "0".repeat(64), null, request.status(), request.dependencyIds(), null);
        rejected("REQUIREMENT_VERSION_CHANGED", () -> lifecycle.preview(context, wrongVersion));
        rejected("PREVIEW_CHANGED", () -> lifecycle.accept(context, withFingerprint(request, "0".repeat(64))));
        assertUnchanged(context, before);
        var accepted = lifecycle.accept(context, withFingerprint(request, preview.fingerprint()));
        assertThat(accepted.state()).isEqualTo("CHECKPOINTED");
        assertThat(requirement(lifecycle.overview(context, null, null), "REVIEW", "REQ-1").realization().state())
                .isEqualTo(RequirementRealization.State.COMPLETE);
    }

    @Test
    void aReviewedRelationIncludesItsEndpointsWhileUnrelatedArchitectureChangesStayCurrent() throws Exception {
        var context = workspace("dependencies");
        var saved = create(context, null, "DEPENDENCIES", "REQ-1", "Export recorded events");
        decide(context, saved.projectId(), saved.requirementId(), null, "COMPLETE", List.of("relation:recorder DEPENDS_ON exporter"));
        var reviewed = requirement(lifecycle.overview(context, null, null), "DEPENDENCIES", "REQ-1").realization();
        assertThat(reviewed.reviewed().dependencies()).extracting(RequirementRealization.Dependency::id)
                .containsExactlyInAnyOrder("relation:recorder DEPENDS_ON exporter", "element:recorder", "element:exporter");
        edit(context, "dashboard", "Unrelated display change");
        assertThat(requirement(lifecycle.overview(context, null, null), "DEPENDENCIES", "REQ-1").realization()).isEqualTo(reviewed);
        edit(context, "exporter", "Changed shared export dependency");
        var stale = requirement(lifecycle.overview(context, null, null), "DEPENDENCIES", "REQ-1").realization();
        assertThat(stale.state()).isEqualTo(RequirementRealization.State.REVIEW_REQUIRED);
        assertThat(stale.changedDependencies()).containsExactly("element:exporter");
        assertThat(stale.reviewed()).isEqualTo(reviewed.reviewed());
    }

    @Test
    void comparesTwoReachableOutageCheckpointsWithoutRewritingHistory() throws Exception {
        var context = workspace("outage");
        String initial = git.resolveRepository(context).getHeadCommit("draft");
        var saved = create(context, null, "OUTAGE", "REQ-006",
                "Exchange emergency messages during a 72-hour outage of primary identity.");
        var other = create(context, saved.projectId(), null, "REQ-007", "Retain the audit export.");
        decide(context, other.projectId(), other.requirementId(), null, "COMPLETE", List.of("element:exporter"));
        var requirement = requirement(lifecycle.overview(context, null, null), "OUTAGE", "REQ-006");
        String source = editor.read(context, null).dsl() + """

                element chat type Component {
                  title: "Emergency chat";
                }
                element emergencyIdentity type Component {
                  title: "Local identity";
                }
                mapping %s -> recorder {
                  source: "review";
                }
                relation chat SUPPORTS recorder {
                  status: accepted;
                }
                relation chat USES emergencyIdentity {
                  status: accepted;
                }
                """.formatted(requirement.id());
        String link = "relation:chat USES emergencyIdentity";
        var selection = List.of("mapping:" + requirement.id() + " -> recorder", "relation:chat SUPPORTS recorder", link);
        var evidence = ArchitectureLifecycleService.expandDependencies(source, requirement.id(), selection);
        var review = new RequirementRealization.Review(requirement.version(), requirement.contentHash(), "COMPLETE",
                "OUTAGE", "alice", java.time.Instant.EPOCH, "Reviewed emergency login path", evidence);
        String reviewed = RequirementRealization.record(source, requirement.id(), review);
        var repository = git.resolveRepository(context);
        String before = repository.commitDsl("draft", reviewed, "alice", "Review emergency login");
        String removed = ArchitectureSemanticPatch.replace(reviewed, ArchitectureSemanticPatch.index(reviewed).get(link), null);
        String after = repository.commitDsl("draft", removed.replace("Dashboard", "Separate dashboard"),
                "alice", "Remove emergency login and rename unrelated dashboard");

        var introduced = lifecycle.compareImpact(context, initial, before, requirement.id());
        assertThat(introduced.before().present()).isFalse();
        assertThat(introduced.after().present()).isTrue();
        var result = lifecycle.compareImpact(context, before, after, requirement.id());
        assertThat(result.before().state()).isEqualTo(RequirementRealization.State.COMPLETE);
        assertThat(result.before().paths().candidates()).anyMatch(path -> path.dependencyIds().equals(selection));
        assertThat(result.after().paths().candidates()).noneMatch(path -> path.elementId().equals("emergencyIdentity"));
        assertThat(result.after().state()).isEqualTo(RequirementRealization.State.REVIEW_REQUIRED);
        assertThat(result.after().changedDependencies()).containsExactly(link);
        assertThat(result.modelChanges()).singleElement().satisfies(change -> {
            assertThat(change.id()).isEqualTo(link);
            assertThat(change.before()).contains("chat USES emergencyIdentity");
            assertThat(change.after()).isNull();
        });
        assertThat(lifecycle.compareImpact(context, before, after, requirement.id())).isEqualTo(result);
        var retained = requirement(lifecycle.overview(context, after, null), "OUTAGE", "REQ-007");
        assertThat(retained.realization().state()).isEqualTo(RequirementRealization.State.COMPLETE);
        assertThat(lifecycle.compareImpact(context, before, after, retained.id()).modelChanges()).isEmpty();

        var resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveCurrentRepositoryContextForRead()).thenReturn(context);
        var mvc = standaloneSetup(new ArchitectureLifecycleController(lifecycle, new LifecycleHttpContext(resolver)))
                .setControllerAdvice(new ArchitectureLifecycleExceptionHandler()).build();
        String url = "/api/architecture/lifecycle/impact-comparison";
        mvc.perform(get(url).param("before", before).param("after", after).param("requirementId", requirement.id()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.before.commit").value(before))
                .andExpect(jsonPath("$.after.commit").value(after))
                .andExpect(jsonPath("$.after.state").value("REVIEW_REQUIRED"));
        mvc.perform(get(url).param("before", before).param("after", "0".repeat(40)).param("requirementId", requirement.id()))
                .andExpect(status().isNotFound());
        mvc.perform(get(url).param("before", before).param("after", after).param("requirementId", "unknown"))
                .andExpect(status().isNotFound());
        mvc.perform(get(url).param("before", "HEAD").param("after", after).param("requirementId", requirement.id()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(url).param("before", before).param("after", after).param("requirementId", requirement.id())
                .param("branch", "other")).andExpect(status().isNotFound());
        assertThat(repository.getHeadCommit("draft")).isEqualTo(after);
        assertThat(editor.read(context, before).dsl()).isEqualTo(reviewed);
    }

    @Test
    void historicalGitSelectionKeepsItsTextReviewAndProjectWithoutCurrentDatabaseOverlay() throws Exception {
        var context = workspace("historical-git");
        var saved = create(context, null, "HISTORY", "REQ-1", "Original version text");
        var reviewed = decide(context, saved.projectId(), saved.requirementId(), null, "COMPLETE", List.of("element:recorder"));
        changes.save(context, change(context, saved.projectId(), saved.requirementId(), "Current replacement text", null));
        projects.updateProject(saved.projectId(), new UpdateProjectRequest("Renamed current project", null, null, null, null, null, null), "alice", scope(context));
        create(context, saved.projectId(), null, "REQ-2", "Later requirement");
        var historical = lifecycle.overview(context, reviewed.checkpoint().commitId(), null);
        assertThat(historical.source()).isEqualTo("GIT_CHECKPOINT");
        assertThat(historical.projectionState()).isEqualTo("HISTORICAL");
        assertThat(historical.context().commit()).isEqualTo(reviewed.checkpoint().commitId());
        assertThat(historical.mayEdit()).isFalse();
        assertThat(historical.projects()).singleElement().satisfies(project -> {
            assertThat(project.title()).isEqualTo("Project HISTORY");
            assertThat(project.id()).isNull();
        });
        assertThat(historical.requirements()).singleElement().satisfies(requirement -> {
            assertThat(requirement.text()).isEqualTo("Original version text");
            assertThat(requirement.version()).isEqualTo(1);
            assertThat(requirement.versionId()).isNull();
            assertThat(requirement.requirementId()).isNull();
            assertThat(requirement.realization().state()).isEqualTo(RequirementRealization.State.COMPLETE);
        });
        assertThat(requirement(lifecycle.overview(context, null, null), "HISTORY", "REQ-1").text()).isEqualTo("Current replacement text");
    }

    @Test
    void historicalSemanticRevisionReadsItsRetainedSourceIncludingRevisionZero() throws Exception {
        var context = workspace("historical-revision");
        var saved = create(context, null, "REVISIONS", "REQ-1", "Text at accepted revision one");
        long revision = saved.publication().context().revision();
        projects.addRequirementVersion(saved.projectId(), saved.requirementId(), new CreateRequirementVersionRequest(
                "New database text outside the old revision", "Later portfolio decision", null), "alice", scope(context));
        edit(context, "dashboard", "New retained model revision");
        var historical = lifecycle.overview(context, null, revision);
        assertThat(historical.source()).isEqualTo("WORKSPACE_REVISION");
        assertThat(historical.projectionState()).isEqualTo("HISTORICAL");
        assertThat(historical.context().revision()).isEqualTo(revision);
        assertThat(historical.mayEdit()).isFalse();
        assertThat(historical.requirements()).singleElement().satisfies(requirement -> {
            assertThat(requirement.text()).isEqualTo("Text at accepted revision one");
            assertThat(requirement.version()).isEqualTo(1);
            assertThat(requirement.versionId()).isNull();
        });
        var initial = lifecycle.overview(context, null, 0L);
        assertThat(initial.mayEdit()).isFalse();
        assertThat(initial.requirements()).isEmpty();
        assertThat(requirement(lifecycle.overview(context, null, null), "REVISIONS", "REQ-1").text())
                .isEqualTo("New database text outside the old revision");
    }

    @Test
    void contextAndPortfolioTenantChecksRejectOtherActorsWorkspacesBranchesAndRequirementsWithoutWrites() throws Exception {
        var own = workspace("authority");
        var other = workspace("other");
        var saved = create(own, null, "PRIVATE", "REQ-1", "Private requirement body");
        var original = newRequirement(own, saved.projectId(), null, "REQ-2", "Unaccepted next body");
        var expected = original.context();
        var before = capture(own);
        for (Context forged : List.of(
                new Context(expected.repositoryId() + "-other", expected.workspaceScopeKey(), expected.branch(), expected.commit(), expected.revision(), expected.actor(), expected.writeMode()),
                new Context(expected.repositoryId(), Context.of(other, null).workspaceScopeKey(), expected.branch(), expected.commit(), expected.revision(), expected.actor(), expected.writeMode()),
                new Context(expected.repositoryId(), expected.workspaceScopeKey(), "other-branch", expected.commit(), expected.revision(), expected.actor(), expected.writeMode()),
                new Context(expected.repositoryId(), expected.workspaceScopeKey(), expected.branch(), expected.commit(), expected.revision(), "bob", expected.writeMode()))) {
            var request = new ArchitectureRequirementService.Request(forged, original.metadata(), original.choice(), original.projectId(), original.newProject(),
                    original.contributorProjectId(), original.requirementId(), original.requirement(), original.expectedVersionId(), original.expectedContentHash(), original.inputHash());
            rejected("CONTEXT_CHANGED", () -> changes.save(own, request));
        }
        rejected("NOT_FOUND", () -> lifecycle.overview(RepositoryContext.workspace(own.repositoryId(), own.workspaceId(), "draft", "bob"), null, null));
        rejected("CONTEXT_CHANGED", () -> lifecycle.overview(RepositoryContext.workspace(own.repositoryId(), own.workspaceId(), "different", "alice"), null, null));
        var otherBefore = capture(other);
        var crossTenant = new ArchitectureLifecycleService.Request(editor.read(other, null).context(), metadata("Attempt another workspace requirement"),
                saved.projectId(), saved.requirementId(), saved.requirement().currentVersionId(), saved.requirement().currentVersion().contentHash(),
                null, "COMPLETE", List.of("element:recorder"), null);
        assertThatThrownBy(() -> lifecycle.preview(other, crossTenant)).isInstanceOfSatisfying(PortfolioException.class,
                failure -> assertThat(failure.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND));
        assertUnchanged(own, before); assertUnchanged(other, otherBefore);
        assertThat(projects.listRequirements(saved.projectId(), "alice", scope(own))).hasSize(1);
    }

    @Test
    void httpRequiresExactIfMatchAndTreatsQueryContextPinsOnlyAsAssertions() throws Exception {
        var context = workspace("http");
        var saved = create(context, null, "HTTP", "REQ-1", "HTTP requirement text");
        var request = review(context, saved.projectId(), saved.requirementId(), null, "PARTIAL", List.of("element:recorder"));
        WorkspaceResolver resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(context);
        var mvc = standaloneSetup(new ArchitectureLifecycleController(lifecycle, new LifecycleHttpContext(resolver)))
                .setControllerAdvice(new ArchitectureLifecycleExceptionHandler()).build();
        String body = json.writeValueAsString(request), etag = "\"workspace-revision-" + request.context().revision() + "\"";
        var before = capture(context);
        mvc.perform(post("/api/architecture/lifecycle/realizations/preview").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionRequired()).andExpect(jsonPath("$.code").value("PRECONDITION_REQUIRED"));
        mvc.perform(post("/api/architecture/lifecycle/realizations/preview").contentType(MediaType.APPLICATION_JSON).content(body).header("If-None-Match", etag))
                .andExpect(status().isPreconditionRequired());
        mvc.perform(post("/api/architecture/lifecycle/realizations/preview").contentType(MediaType.APPLICATION_JSON).content(body).header("If-Match", "\"workspace-revision-0\""))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/architecture/lifecycle/realizations/preview").contentType(MediaType.APPLICATION_JSON).content(body).header("If-Match", etag).header("If-None-Match", "*"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/architecture/lifecycle/realizations/preview").contentType(MediaType.APPLICATION_JSON).content(body).header("If-Match", etag))
                .andExpect(status().isOk()).andExpect(header().string("ETag", etag)).andExpect(header().string("Cache-Control", "no-store"));
        for (String pin : List.of("repositoryId", "workspaceScopeKey", "branch"))
            mvc.perform(get("/api/architecture/lifecycle").param(pin, "another-context"))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        assertUnchanged(context, before);
    }

    @Test
    void requirementCommandRetriesKeepTheirOriginalVersionAndCheckpointAfterLaterChanges() throws Exception {
        var context = workspace("mutation-replay");
        var firstRequest = newRequirement(context, null, "RETRY", "REQ-1", "Original command A text");
        var first = changes.save(context, firstRequest);
        var afterFirst = capture(context);
        var immediate = changes.save(context, firstRequest);
        assertThat(immediate.projectId()).isEqualTo(first.projectId());
        assertThat(immediate.requirementId()).isEqualTo(first.requirementId());
        assertThat(immediate.requirement().currentVersion()).isEqualTo(first.requirement().currentVersion());
        assertUnchanged(context, afterFirst);
        var secondRequest = change(context, first.projectId(), first.requirementId(), "Later command B text", null);
        var second = changes.save(context, secondRequest);
        var afterSecond = capture(context);
        var secondReplay = changes.save(context, secondRequest);
        assertThat(secondReplay.requirement().currentVersion()).isEqualTo(second.requirement().currentVersion());
        assertUnchanged(context, afterSecond);
        var originalReplay = changes.save(context, firstRequest);
        assertThat(originalReplay.publication().checkpoint().commitId()).isEqualTo(first.publication().checkpoint().commitId());
        assertThat(originalReplay.requirement().currentVersion()).isEqualTo(first.requirement().currentVersion());
        assertUnchanged(context, afterSecond);
        assertThat(projects.listProjects("alice", scope(context))).hasSize(1);
        assertThat(projects.listRequirements(first.projectId(), "alice", scope(context))).hasSize(1);
        assertThat(projects.listRequirementVersions(first.projectId(), first.requirementId(), "alice", scope(context))).hasSize(2);
        var reused = new ArchitectureRequirementService.Request(firstRequest.context(), firstRequest.metadata(), firstRequest.choice(), firstRequest.projectId(),
                firstRequest.newProject(), null, null, input("REQ-1", "Different command body"), null, null, RequirementRealization.textHash("Different command body"));
        rejected("COMMAND_ID_REUSED", () -> changes.save(context, reused));
        assertUnchanged(context, afterSecond);
    }

    @Test
    void publicationFailureRetainsTheDecisionAndExactRetryPublishesOnceIncludingReviewReplayAfterB() throws Exception {
        var context = workspace("pending");
        AtomicBoolean unavailable = new AtomicBoolean(true);
        var writer = new ArchitectureCheckpointWriter() {
            @Override public Result write(DslGitRepository repository, String scope, String branch, EditorJournal.Checkpoint request) throws IOException {
                if (unavailable.compareAndSet(true, false)) throw new IOException("Deterministic publication outage");
                return super.write(repository, scope, branch, request);
            }
        };
        var retainedEditor = new ArchitectureEditorService(git, journal, writer);
        var retainedLifecycle = new ArchitectureLifecycleService(retainedEditor, projects, portfolio, workspaces, repositories, membership, transactions);
        var retainedChanges = new ArchitectureRequirementService(retainedEditor, retainedLifecycle, projects, portfolio, transactions);
        String initialHead = git.resolveRepository(context).getHeadCommit("draft");
        var request = newRequirement(context, null, "PENDING", "REQ-1", "Durable requirement while Git is unavailable");
        var pending = retainedChanges.save(context, request);
        assertThat(pending.publication().state()).isEqualTo("CHECKPOINT_PENDING");
        assertThat(journal.read(context).state().pendingCheckpoint()).isNotNull();
        assertThat(git.resolveRepository(context).getHeadCommit("draft")).isEqualTo(initialHead);
        assertThat(projects.getRequirement(pending.projectId(), pending.requirementId(), "alice", scope(context)).currentVersion().text())
                .isEqualTo(request.requirement().text());
        long retainedRevision = journal.read(context).state().revision();
        var resumed = retainedChanges.save(context, request);
        assertThat(resumed.publication().state()).isEqualTo("CHECKPOINTED");
        assertThat(resumed.requirementId()).isEqualTo(pending.requirementId());
        assertThat(journal.read(context).state().revision()).isEqualTo(retainedRevision);
        assertThat(journal.read(context).state().pendingCheckpoint()).isNull();
        assertThat(git.resolveRepository(context).getDslHistory("draft")).hasSize(2);
        var reviewRequest = review(context, resumed.projectId(), resumed.requirementId(), null, "PARTIAL", List.of("element:recorder"));
        reviewRequest = withFingerprint(reviewRequest, retainedLifecycle.preview(context, reviewRequest).fingerprint());
        unavailable.set(true);
        var reviewPending = retainedLifecycle.accept(context, reviewRequest);
        assertThat(reviewPending.state()).isEqualTo("CHECKPOINT_PENDING");
        assertThat(requirement(lifecycle.overview(context, null, null), "PENDING", "REQ-1").realization().state())
                .isEqualTo(RequirementRealization.State.PARTIAL);
        var reviewPublished = retainedLifecycle.accept(context, reviewRequest);
        assertThat(reviewPublished.state()).isEqualTo("CHECKPOINTED");
        var second = retainedChanges.save(context, newRequirement(context, resumed.projectId(), null, "REQ-2", "Later operation B"));
        assertThat(second.publication().state()).isEqualTo("CHECKPOINTED");
        var afterB = capture(context);
        var reviewReplay = retainedLifecycle.accept(context, reviewRequest);
        assertThat(reviewReplay.checkpoint().commitId()).isEqualTo(reviewPublished.checkpoint().commitId());
        assertUnchanged(context, afterB);
        assertThat(git.resolveRepository(context).getDslHistory("draft")).hasSize(4);
        var reused = new ArchitectureLifecycleService.Request(reviewRequest.context(), reviewRequest.metadata(), reviewRequest.projectId(), reviewRequest.requirementId(),
                reviewRequest.expectedVersionId(), reviewRequest.expectedContentHash(), reviewRequest.contributorProjectId(), "COMPLETE", reviewRequest.dependencyIds(), reviewRequest.previewFingerprint());
        rejected("COMMAND_ID_REUSED", () -> retainedLifecycle.accept(context, reused));
        assertUnchanged(context, afterB);
    }
}
