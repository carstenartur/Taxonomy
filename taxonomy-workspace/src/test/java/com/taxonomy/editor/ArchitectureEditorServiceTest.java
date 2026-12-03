package com.taxonomy.editor;

import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.command.ArchitectureDslCommands.CommandProblem;
import com.taxonomy.editor.ArchitectureCommandPort.*;
import com.taxonomy.editor.persistence.EditorJournal;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.storage.DslCommit;
import org.junit.jupiter.api.*;

import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ArchitectureEditorServiceTest {
    private EditorPersistenceFixture fixture;
    private ArchitectureEditorService service;
    private final RepositoryContext alice = RepositoryContext.workspace("repo-a", "workspace-a1", "draft", "alice");
    private static final String SEED = "// source before editor\nelement arch-existing type System {\n  title: \"Original\";\n}\n";

    @BeforeEach void setUp() throws Exception {
        fixture = new EditorPersistenceFixture("jdbc:hsqldb:mem:editor-" + UUID.randomUUID());
        service = fixture.service;
        fixture.repositories.resolveRepository(alice).commitDsl("draft", SEED, "seed", "Initial architecture version");
    }
    @AfterEach void close() { fixture.close(); }

    @Test void sourceReadinessChecksTheExactGitBranch() throws Exception {
        assertThat(service.hasSourceAtHead(alice)).isTrue();
        assertThat(service.hasSourceAtHead(RepositoryContext.workspace("repo-a", "workspace-a1", "unpublished", "alice")))
                .isFalse();
    }

    @Test void sourceReadSelectsTheRequestedGitCheckpointWithoutEnumeratingVersions() throws Exception {
        var git = fixture.repositories.resolveRepository(alice);
        String original = git.getHeadCommit(alice.branch());
        String latest = git.commitDsl(alice.branch(), SEED.replace("Original", "Latest"), "alice", "Later version");

        var selected = editorWithoutGitHistory().readSource(alice, original, null);
        assertThat(selected).isEqualTo(new ArchitectureEditorService.Document(
                Context.version(alice, original), SEED, "HISTORICAL", List.of(), List.of(), 0, null, "GIT_CHECKPOINT"));
        assertThat(service.read(alice, original).versions()).extracting(DslCommit::commitId).containsExactly(latest, original);
    }

    @Test void sourceReadPreservesTheCurrentWorkspaceOperationHistory() throws Exception {
        var accepted = execute(update("Unpublished title"));
        var selected = editorWithoutGitHistory().readSource(alice, null, null);

        assertThat(selected.context()).isEqualTo(accepted.context());
        assertThat(selected.dsl()).isEqualTo(SEED.replace("Original", "Unpublished title"));
        assertThat(selected.source()).isEqualTo("WORKSPACE_REVISION");
        assertThat(selected.projectionState()).isEqualTo("READY");
        assertThat(selected.checkpointRevision()).isZero();
        assertThat(selected.pendingCheckpointId()).isNull();
        assertThat(selected.history()).extracting(ArchitectureEditorService.HistoryEntry::operationId)
                .containsExactly(accepted.operationId());
        assertThat(selected.historyTargets().undo()).isEqualTo(selected.history().getFirst());
        assertThat(selected.historyTargets().redo()).isNull();
        assertThat(selected.versions()).isEmpty();
    }

    @Test void sourceReadRejectsACommitFromAnUnreachableBranch() throws Exception {
        var git = fixture.repositories.resolveRepository(alice);
        git.createBranch("other", alice.branch());
        String unreachable = git.commitDsl("other", SEED, "alice", "Other branch's version");
        var sourceReader = editorWithoutGitHistory();

        assertCode(() -> sourceReader.readSource(alice, unreachable, null), "NOT_FOUND");
    }

    @Test void sourceReadRejectsAnInvalidSemanticRevision() throws Exception {
        execute(update("First revision"));
        var sourceReader = editorWithoutGitHistory();

        assertCode(() -> sourceReader.readSource(alice, null, 2L), "NOT_FOUND");
    }

    @Test void editorReadReturnsServerSelectedPersonalUndoAndRedoTargets() throws Exception {
        var change = execute(update("Changed"));
        var changed = service.read(alice, null);
        assertThat(changed.historyTargets().undo().operationId()).isEqualTo(change.operationId());
        assertThat(changed.historyTargets().redo()).isNull();
        var undo = execute(new UndoArchitectureCommand(UUID.fromString(change.operationId())));
        var undone = service.read(alice, null);
        assertThat(undone.historyTargets().undo()).isNull();
        assertThat(undone.historyTargets().redo().operationId()).isEqualTo(undo.operationId());
        var redo = execute(new RedoArchitectureCommand(UUID.fromString(undo.operationId())));
        assertThat(service.read(alice, null).historyTargets().undo().operationId()).isEqualTo(redo.operationId());
        assertThat(service.read(alice, null, 1L).historyTargets().undo()).isNull();
    }

    @Test void collaboratorsShareRevisionsButOnlyInvertTheirOwnOperationsAndRetainUnrelatedChanges() throws Exception {
        var owner = RepositoryContext.collaborativeWorkspace("repo-a", "workspace-a1", "draft", "alice");
        var contributor = RepositoryContext.collaborativeWorkspace("repo-a", "workspace-a1", "draft", "bob");
        var first = service.read(owner, null).context();
        var stale = service.read(contributor, null).context();
        var changed = service.execute(owner, new Command(first, metadata(), update("Alice shared edit")));
        assertThatThrownBy(() -> service.execute(contributor, new Command(stale, metadata(), update("Bob stale edit"))))
                .isInstanceOf(EditorJournal.RevisionConflict.class);
        var unrelated = service.execute(contributor, new Command(service.read(contributor, null).context(), metadata(),
                new SemanticCommand(new CreateArchitectureElement("arch-bob", "Component", Map.of("title", "Bob retained")))));
        assertThat(service.read(owner, null).history()).extracting(ArchitectureEditorService.HistoryEntry::actor)
                .containsExactly("bob", "alice");
        assertThat(service.read(owner, null).historyTargets().undo().operationId()).isEqualTo(changed.operationId());
        assertThat(service.read(contributor, null).historyTargets().undo().operationId()).isEqualTo(unrelated.operationId());
        assertCode(() -> service.preview(contributor, new Command(service.read(contributor, null).context(), metadata(),
                new UndoArchitectureCommand(UUID.fromString(changed.operationId())))), "NOT_FOUND");
        var undone = service.execute(owner, new Command(service.read(owner, null).context(), metadata(),
                new UndoArchitectureCommand(UUID.fromString(changed.operationId()))));
        assertThat(service.read(contributor, null).dsl()).contains("Original", "Bob retained").doesNotContain("Alice shared edit");
        var restarted = new ArchitectureEditorService(fixture.repositories, fixture.journal, new ArchitectureCheckpointWriter());
        restarted.execute(owner, new Command(restarted.read(owner, null).context(), metadata(),
                new RedoArchitectureCommand(UUID.fromString(undone.operationId()))));
        assertThat(restarted.read(contributor, null).dsl()).contains("Alice shared edit", "Bob retained");
        assertThat(fixture.repositories.resolveRepository(owner).getCommitCount("draft")).isEqualTo(1);
    }

    @Test void anotherActorsLaterChangeBlocksRatherThanSkipsThePersonalTarget() throws Exception {
        var aliceChange = execute(update("Alice"));
        var bob = RepositoryContext.workspace("repo-a", "workspace-a1", "draft", "bob");
        var bobChange = service.execute(bob, new Command(service.read(bob, null).context(), metadata(), update("Bob")));
        var aliceView = service.read(alice, null);
        var bobView = service.read(bob, null);
        assertThat(aliceView.historyTargets().undo().operationId()).isEqualTo(aliceChange.operationId());
        assertThat(bobView.historyTargets().undo().operationId()).isEqualTo(bobChange.operationId());
        var inverse = new UndoArchitectureCommand(UUID.fromString(aliceChange.operationId()));
        assertCode(() -> service.preview(alice, new Command(aliceView.context(), metadata(), inverse)), "UNDO_CONFLICT");
    }

    @Test void frozenSnapshotAdoptionUsesTheJournalAndSupportsReplayRestartCheckpointUndoRedo() throws Exception {
        var adoption = new AdoptAnalysisSnapshot("analysis-test", "Frozen snapshot", "Old text", "a".repeat(64),
                List.of(new SnapshotElement("arch-existing", "System", "Recorded name", "Recorded description"),
                        new SnapshotElement("component", "Component", "New component", "")),
                List.of(new RelationKey("arch-existing", "CONTAINS", "component")), Map.of("x-analysis-snapshot-id", "old-snapshot"));
        Command request = command(new SemanticCommand(adoption));
        String head = fixture.repositories.resolveRepository(alice).getHeadCommit("draft");
        assertThat(service.preview(alice, request).change().changedIds()).hasSize(3);
        assertThat(fixture.journal.read(alice)).isNull();
        var accepted = service.execute(alice, request);
        assertThat(accepted.context().revision()).isEqualTo(1);
        assertThat(fixture.repositories.resolveRepository(alice).getHeadCommit("draft")).isEqualTo(head);
        var restarted = new ArchitectureEditorService(fixture.repositories, fixture.journal, new ArchitectureCheckpointWriter());
        assertThat(restarted.execute(alice, request).replayed()).isTrue();
        var altered = new AdoptAnalysisSnapshot(adoption.viewId(), adoption.title(), adoption.description(), adoption.graphFingerprint(),
                List.of(new SnapshotElement("arch-existing", "System", "Different payload", ""), adoption.elements().getLast()),
                adoption.relations(), adoption.provenance());
        assertCode(() -> restarted.execute(alice, new Command(request.context(), request.metadata(), new SemanticCommand(altered))), "COMMAND_ID_REUSED");
        String retained = service.read(alice, null).dsl();
        assertThat(retained).contains("Original").doesNotContain("Recorded name");
        var checkpoint = service.checkpoint(alice, new CreateCheckpointCommand(service.read(alice, null).context(), metadata()));
        assertThat(fixture.repositories.resolveRepository(alice).getDslAtCommit(checkpoint.commitId())).isEqualTo(retained);
        var undo = execute(new UndoArchitectureCommand(UUID.fromString(accepted.operationId())));
        assertThat(service.read(alice, null).dsl()).doesNotContain("analysis-test", "element component");
        execute(new RedoArchitectureCommand(UUID.fromString(undo.operationId())));
        assertThat(service.read(alice, null).dsl()).isEqualTo(retained);
        assertThat(service.preview(alice, command(new SemanticCommand(adoption))).change().changes()).isEmpty();
        assertThat(fixture.journal.read(alice).operations()).hasSize(3);
    }

    @Test void historicalCheckpointReceiptRequiresTheExactWorkspaceRevisionContentAndOptionalCommit() throws Exception {
        execute(update("Published service interface"));
        String historical = service.read(alice, null).dsl();
        var first = service.checkpoint(alice, new CreateCheckpointCommand(service.read(alice, null).context(), metadata()));
        execute(update("Revised service interface"));
        var second = service.checkpoint(alice, new CreateCheckpointCommand(service.read(alice, null).context(), metadata()));
        var selected = editorWithoutGitHistory().readSource(alice, null, 1L);
        assertThat(selected.dsl()).isEqualTo(historical);
        assertThat(selected.context()).isEqualTo(Context.of(alice, second.commitId(), 1L));
        assertThat(selected.source()).isEqualTo("WORKSPACE_REVISION");
        assertThat(selected.projectionState()).isEqualTo("HISTORICAL");
        assertThat(selected.checkpointRevision()).isEqualTo(2L);
        assertThat(selected.versions()).isEmpty();
        assertThat(service.historicalCheckpoint(alice, selected, null)).isEqualTo(first.commitId());
        assertThat(service.historicalCheckpoint(alice, selected, first.commitId())).isEqualTo(first.commitId());
        assertThat(service.historicalCheckpoint(alice, selected, second.commitId())).isNull();
        var otherWorkspace = RepositoryContext.workspace("repo-a", "workspace-b", "draft", "alice");
        assertCode(() -> service.historicalCheckpoint(otherWorkspace, selected, null), "CONTEXT_CHANGED");
        assertThatThrownBy(() -> service.historicalCheckpoint(alice, service.read(alice, null), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(fixture.journal.checkpointAtRevision(alice, 1, service.read(alice, null).dsl(), null)).isNull();
    }

    @Test void hundredMixedEditsAreJournaledWithoutMovingGitAndCheckpointsCollectTheirSnapshots() throws Exception {
        var git = fixture.repositories.resolveRepository(alice);
        String original = git.getHeadCommit("draft");
        for (int i = 0; i < 25; i++) {
            execute(new SemanticCommand(new CreateArchitectureElement("arch-child-" + i, "Component", Map.of("title", "Child " + i))));
            execute(update("Title " + i));
            RelationKey relation = new RelationKey("arch-existing", "CONTAINS", "arch-child-" + i);
            execute(new SemanticCommand(new CreateArchitectureRelation(relation, "proposed")));
            execute(new SemanticCommand(new DeleteArchitectureRelation(relation)));
        }
        assertThat(fixture.journal.read(alice).operations()).hasSize(100);
        assertThat(service.read(alice, null).context().revision()).isEqualTo(100);
        assertThat(git.getCommitCount("draft")).isEqualTo(1);
        assertThat(git.getHeadCommit("draft")).isEqualTo(original);
        var request = new CreateCheckpointCommand(service.read(alice, null).context(), metadata());
        var first = service.checkpoint(alice, request);
        assertThat(first.commitCreated()).isTrue();
        assertThat(first.fromRevision()).isZero();
        assertThat(first.throughRevision()).isEqualTo(100);
        assertThat(service.checkpoint(alice, request).replayed()).isTrue();
        assertThat(git.getCommitCount("draft")).isEqualTo(2);
        assertThat(git.getDslAtCommit(first.commitId())).isEqualTo(service.read(alice, null).dsl());
        execute(update("After checkpoint"));
        assertThat(git.getHeadCommit("draft")).isEqualTo(first.commitId());
        assertThat(git.getDslAtHead("draft")).doesNotContain("After checkpoint");
        var second = service.checkpoint(alice, new CreateCheckpointCommand(service.read(alice, null).context(), metadata()));
        assertThat(second.fromRevision()).isEqualTo(100);
        assertThat(second.throughRevision()).isEqualTo(101);
        assertThat(git.getDslAtHead("draft")).contains("After checkpoint");
        assertThat(git.getCommitCount("draft")).isEqualTo(3);
        assertThat(fixture.journal.read(alice).operations()).hasSize(101);
        var unchanged = service.checkpoint(alice, new CreateCheckpointCommand(service.read(alice, null).context(), metadata()));
        assertThat(unchanged.commitCreated()).isFalse();
        assertThat(unchanged.commitId()).isEqualTo(second.commitId());
        assertThat(git.getCommitCount("draft")).isEqualTo(3);
        try (var walk = new org.eclipse.jgit.revwalk.RevWalk(git.getGitRepository())) {
            var commit = walk.parseCommit(org.eclipse.jgit.lib.ObjectId.fromString(second.commitId()));
            assertThat(commit.getFullMessage()).contains("Semantic-Revision: 101", "Operations-After: 100", "Operations-Through: 101", "Rationale:");
        }
    }

    @Test void archivedBriefKeepsItsBindingEditionAfterAnotherEditionIsAssigned() throws Exception {
        var objective = new SemanticCommand(new SetArchitectureBrief(Map.of("objective", "Model a public registry")));
        var preview = service.preview(alice, command(objective));
        assertThat(preview.change().changedIds()).contains("source:architecture-brief");
        execute(objective);
        var binding = Map.of("identifier", "Registry architecture decision", "edition", "A", "section", "2",
                "role", "binding", "scope", "architecture", "rule", "exclude-relation-v1", "relation", "DEPENDS_ON");
        execute(new SemanticCommand(new SetArchitectureReference("registry-decision", binding)));
        var checkpoint = service.checkpoint(alice, new CreateCheckpointCommand(service.read(alice, null).context(), metadata()));
        execute(new SemanticCommand(new SetArchitectureReference("registry-decision", Map.of(
                "identifier", "Registry architecture decision", "edition", "B", "section", "3",
                "role", "guidance", "scope", "architecture"))));
        var reopened = new ArchitectureEditorService(fixture.repositories, fixture.journal, new ArchitectureCheckpointWriter());
        var dsl = new com.taxonomy.dsl.command.ArchitectureDslCommands();
        var archived = com.taxonomy.dsl.planning.ArchitectureBrief.read(dsl.model(reopened.read(alice, checkpoint.commitId()).dsl()));
        var current = com.taxonomy.dsl.planning.ArchitectureBrief.read(dsl.model(reopened.read(alice, null, 3L).dsl()));
        assertThat(archived.references().getFirst().values()).containsEntry("edition", "A").containsEntry("section", "2");
        assertThat(archived.excludedRelationTypes()).containsExactly("DEPENDS_ON");
        assertThat(current.references().getFirst().values()).containsEntry("edition", "B").containsEntry("role", "guidance");
        assertThat(current.excludedRelationTypes()).isEmpty();
        assertThat(archived.references().getFirst().sourceId()).isEqualTo(current.references().getFirst().sourceId());
        assertThat(archived.references().getFirst().sourceVersionId()).isNotEqualTo(current.references().getFirst().sourceVersionId());

        var pinned = new com.taxonomy.dsl.model.CatalogueDefinition("registry-A", false,
                List.of(new com.taxonomy.dsl.model.CatalogueDefinition.Root("Public registers", "PR", "PublicRegister")),
                List.of(new com.taxonomy.dsl.model.CatalogueDefinition.Direction("PR", "DEPENDS_ON", "PR"),
                        new com.taxonomy.dsl.model.CatalogueDefinition.Direction("PR", "USES", "PR")));
        var projection = new ArchitectureEditorProjection(new com.taxonomy.export.LayeredDiagramLayoutService(), model -> pinned);
        var historicalView = projection.project(reopened.read(alice, checkpoint.commitId()), false);
        var currentView = projection.project(reopened.read(alice, null, 3L), true);
        assertThat(historicalView.schema().elementTypes()).contains("PublicRegister").doesNotContain("CoreService");
        assertThat(historicalView.schema().properties().get("type").values()).isEqualTo(historicalView.schema().elementTypes());
        assertThat(historicalView.schema().relationTypes()).containsExactly("USES");
        assertThat(currentView.schema().relationTypes()).containsExactly("DEPENDS_ON", "USES");
    }

    @Test void previewDoesNotEvenInitializeJournalAndRetryNeverAppendsTwice() throws Exception {
        Command command = command(update("Changed"));
        service.preview(alice, command);
        assertThat(fixture.journal.read(alice)).isNull();
        Accepted accepted = service.execute(alice, command);
        assertThat(service.execute(alice, command).replayed()).isTrue();
        assertThat(fixture.journal.read(alice).operations()).hasSize(1);
        assertThat(accepted.operationId()).isEqualTo(command.metadata().commandId());
        assertThat(service.read(alice, null).dsl()).startsWith("// source before editor");
        assertCode(() -> service.execute(alice, new Command(command.context(), command.metadata(), update("Different"))), "COMMAND_ID_REUSED");
        assertThatThrownBy(() -> service.execute(alice, new Command(command.context(), metadata(), update("Stale"))))
                .isInstanceOf(EditorJournal.RevisionConflict.class);
    }

    @Test void evidenceCommandFingerprintsRemainCompatibleAndBindTheCompleteSource() throws Exception {
        var context = service.read(alice, null).context();
        var metadata = new Metadata("00000000-0000-0000-0000-000000000001",
                "00000000-0000-0000-0000-000000000002", "00000000-0000-0000-0000-000000000003", "Evidence review");
        var command = new Command(context, metadata, new SemanticCommand(new StoreExchangeEvidence(
                "evidence-1", "reqif-1.2", "1.2", "a".repeat(64), "Grüße 日本語\nEvidence")));
        service.execute(alice, command);
        // Persisted by the previous length-prefixed fingerprint implementation.
        assertThat(fixture.journal.operation(alice, metadata.commandId()).fingerprint())
                .isEqualTo("392033381b06433ccbe4d43089bbd735398c7548e1ac92acd73747d66caf5e5d");
        assertThat(service.execute(alice, command).replayed()).isTrue();
        var altered = new Command(context, metadata, new SemanticCommand(new StoreExchangeEvidence(
                "evidence-1", "reqif-1.2", "1.2", "a".repeat(64), "Different source with the same declared fingerprint")));
        assertCode(() -> service.execute(alice, altered), "COMMAND_ID_REUSED");
        assertThat(fixture.journal.read(alice).operations()).hasSize(1);
    }

    @Test void acceptedFocusProvenanceSurvivesWireDispatchCheckpointAndOperationUndoRedo() throws Exception {
        execute(new SemanticCommand(new CreateArchitectureElement("arch-child", "Component", Map.of("title", "Child"))));
        var resolver = mock(com.taxonomy.workspace.service.WorkspaceResolver.class);
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(alice);
        var controller = new ArchitectureEditorController(service,
                new ArchitectureEditorProjection(new com.taxonomy.export.LayeredDiagramLayoutService()), resolver);
        var properties = new LinkedHashMap<String, String>();
        properties.put("provenance", "architecture-focus");
        properties.put("x-focus-rationale", "Rationale " + "r".repeat(1500));
        properties.put("x-focus-evidence", "[{\"elementId\":\"arch-existing\",\"quote\":\"Original\"}]");
        properties.put("x-focus-revision", "1");
        properties.put("x-focus-method", "LOCAL_CANDIDATES");
        properties.put("x-focus-source-hash", "a".repeat(64));
        var request = new ArchitectureEditorController.WireCommand(service.read(alice, null).context(), metadata(),
                "CREATE_RELATION", null, null, properties, "arch-existing", "CONTAINS", "arch-child", "accepted", null, null);
        var accepted = controller.execute(request, "\"workspace-revision-1\"", null).getBody();
        String retained = service.read(alice, null).dsl();
        var relation = new com.taxonomy.dsl.command.ArchitectureDslCommands().model(retained).getRelations().getFirst();
        assertThat(relation.getStatus()).isEqualTo("accepted");
        assertThat(relation.getProvenance()).isEqualTo("architecture-focus");
        assertThat(relation.getExtensions()).containsAllEntriesOf(properties.entrySet().stream()
                .filter(entry -> entry.getKey().startsWith("x-")).collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
        assertThat(controller.execute(request, "\"workspace-revision-1\"", null).getBody().replayed()).isTrue();
        var changed = new LinkedHashMap<>(properties);
        changed.put("x-focus-rationale", "A different design hypothesis");
        var retry = new ArchitectureEditorController.WireCommand(request.context(), request.metadata(),
                "CREATE_RELATION", null, null, changed, "arch-existing", "CONTAINS", "arch-child", "accepted", null, null);
        assertCode(() -> controller.execute(retry, "\"workspace-revision-1\"", null), "COMMAND_ID_REUSED");
        assertThat(fixture.journal.read(alice).operations()).hasSize(2);
        var checkpoint = service.checkpoint(alice, new CreateCheckpointCommand(service.read(alice, null).context(), metadata()));
        assertThat(fixture.repositories.resolveRepository(alice).getDslAtCommit(checkpoint.commitId())).isEqualTo(retained);
        var undo = execute(new UndoArchitectureCommand(UUID.fromString(accepted.operationId())));
        assertThat(service.read(alice, null).dsl()).doesNotContain("relation arch-existing CONTAINS arch-child", "x-focus-rationale");
        execute(new RedoArchitectureCommand(UUID.fromString(undo.operationId())));
        var restarted = new ArchitectureEditorService(fixture.repositories, fixture.journal, new ArchitectureCheckpointWriter());
        assertThat(restarted.read(alice, null).dsl()).isEqualTo(retained);
    }

    @Test void relationWithoutFocusPropertiesKeepsItsExistingJournalFingerprint() throws Exception {
        execute(new SemanticCommand(new CreateArchitectureElement("arch-child", "Component", Map.of("title", "Child"))));
        var metadata = new Metadata("00000000-0000-0000-0000-000000000001",
                "00000000-0000-0000-0000-000000000002", "00000000-0000-0000-0000-000000000003", "Focus relation review");
        var request = new Command(service.read(alice, null).context(), metadata,
                new SemanticCommand(new CreateArchitectureRelation(new RelationKey("arch-existing", "CONTAINS", "arch-child"), "accepted")));
        service.execute(alice, request);
        // Literal SHA-256 of the prior length-prefixed journal payload; empty properties append no fields.
        assertThat(fixture.journal.operation(alice, metadata.commandId()).fingerprint())
                .isEqualTo("cdc28a1aa5433097c3726a568f89a4f3635740fb1aebef9296768ec0f447279f");
        assertThat(service.execute(alice, request).replayed()).isTrue();
    }

    @Test void reviewedRelationshipsCreateOneOperationAndRejectAPartiallyInvalidSelection() throws Exception {
        for (String id : List.of("first", "second")) {
            execute(new SemanticCommand(new CreateArchitectureElement(id, "Component", Map.of("title", id))));
        }
        var resolver = mock(com.taxonomy.workspace.service.WorkspaceResolver.class);
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(alice);
        var controller = new ArchitectureEditorController(service,
                new ArchitectureEditorProjection(new com.taxonomy.export.LayeredDiagramLayoutService()), resolver);
        var beginning = service.read(alice, null);
        var audit = metadata();
        var idMatch = "\"workspace-revision-2\"";
        var first = new ArchitectureEditorController.RelationCreation("arch-existing", "CONTAINS", "first",
                Map.of("provenance", "architecture-focus", "x-focus-evidence", "First evidence"));
        var second = new ArchitectureEditorController.RelationCreation("arch-existing", "CONTAINS", "second",
                Map.of("provenance", "architecture-focus", "x-focus-evidence", "Second evidence"));
        var missing = new ArchitectureEditorController.RelationCreation("arch-existing", "CONTAINS", "missing", Map.of());
        var invalid = new ArchitectureEditorController.WireCommand(beginning.context(), audit, "CREATE_RELATIONS",
                null, null, Map.of(), null, null, null, null, null, null, List.of(), Set.of(), null, List.of(first, missing));
        assertThatThrownBy(() -> controller.execute(invalid, idMatch, null)).isInstanceOf(CommandProblem.class);
        assertThat(service.read(alice, null).dsl()).isEqualTo(beginning.dsl());
        assertThat(service.read(alice, null).context().revision()).isEqualTo(2);

        var valid = new ArchitectureEditorController.WireCommand(beginning.context(), audit, "CREATE_RELATIONS",
                null, null, Map.of(), null, null, null, null, null, null, List.of(), Set.of(), null, List.of(first, second));
        var changes = controller.preview(valid, idMatch, null).getBody().change().changedIds();
        assertThat(changes).containsExactlyInAnyOrder("relation:arch-existing CONTAINS first", "relation:arch-existing CONTAINS second");
        assertThat(service.read(alice, null).dsl()).isEqualTo(beginning.dsl());
        var accepted = controller.execute(valid, idMatch, null).getBody();
        assertThat(accepted.context().revision()).isEqualTo(3);
        assertThat(service.read(alice, null).dsl()).contains("First evidence", "Second evidence");
        assertThat(controller.execute(valid, idMatch, null).getBody().replayed()).isTrue();
        assertThat(fixture.journal.read(alice).operations()).hasSize(3);
        execute(new UndoArchitectureCommand(UUID.fromString(accepted.operationId())));
        assertThat(service.read(alice, null).dsl()).doesNotContain("First evidence", "Second evidence", "relation arch-existing CONTAINS");
    }

    @Test void historyAndNormalEditsDoNotLoadHistoricalBodiesButInversesLoadTheirExactTarget() throws Exception {
        execute(update("History target"));
        execute(new SemanticCommand(new CreateArchitectureElement("arch-other", "Component", Map.of("title", "Unrelated"))));
        var statistics = fixture.factory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        String operationEntity = com.taxonomy.editor.persistence.EditorOperation.class.getName();
        assertThat(service.read(alice, null).history()).hasSize(2);
        assertThat(service.read(alice, null, 0L).dsl()).isEqualTo(SEED);
        assertThat(service.read(alice, null, 1L).dsl()).contains("History target").doesNotContain("arch-other");
        var changed = execute(update("Latest change"));
        // Operation bodies may be megabytes each. A history scan or ordinary edit must load none.
        assertThat(statistics.getEntityStatistics(operationEntity).getLoadCount()).isZero();
        var inverse = command(new UndoArchitectureCommand(UUID.fromString(changed.operationId())));
        service.preview(alice, inverse);
        assertThat(statistics.getEntityStatistics(operationEntity).getLoadCount()).isEqualTo(1);
        service.execute(alice, inverse);
        assertThat(statistics.getEntityStatistics(operationEntity).getLoadCount()).isEqualTo(2);
        assertThat(service.read(alice, null).dsl()).contains("History target", "Unrelated").doesNotContain("Latest change");
    }

    @Test void twoIndependentWritersCannotBothAcceptTheSameSemanticRevisionIncludingInitialization() throws Exception {
        var secondService = new ArchitectureEditorService(fixture.repositories,
                new EditorJournal(fixture.factory, new org.springframework.orm.jpa.JpaTransactionManager(fixture.factory)), new ArchitectureCheckpointWriter());
        Command first = command(update("First"));
        Command second = command(update("Second"));
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().factory());
        try {
            var one = pool.submit(() -> attempt(service, first, start));
            var two = pool.submit(() -> attempt(secondService, second, start));
            start.countDown();
            assertThat(List.of(one.get(30, TimeUnit.SECONDS), two.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("accepted", "stale");
        } finally {
            pool.shutdownNow();
        }
        assertThat(fixture.journal.read(alice).operations()).hasSize(1);
    }

    private String attempt(ArchitectureEditorService writer, Command command, CountDownLatch start) throws Exception {
        start.await();
        try { writer.execute(alice, command); return "accepted"; }
        catch (EditorJournal.RevisionConflict expected) { return "stale"; }
    }

    @Test void inverseTargetsOperationsAndConflictsWithLaterIntersectingChanges() throws Exception {
        var first = execute(update("Personal"));
        execute(new SemanticCommand(new CreateArchitectureElement("arch-other", "Component", Map.of("title", "Unrelated"))));
        var undo = execute(new UndoArchitectureCommand(UUID.fromString(first.operationId())));
        assertThat(service.read(alice, null).dsl()).contains("Original", "Unrelated");
        execute(new RedoArchitectureCommand(UUID.fromString(undo.operationId())));
        assertThat(service.read(alice, null).dsl()).contains("Personal", "Unrelated");
        var target = execute(update("Target"));
        execute(update("Later"));
        assertCode(() -> service.preview(alice, command(new UndoArchitectureCommand(UUID.fromString(target.operationId())))), "UNDO_CONFLICT");
    }

    @Test void laterRelationTouchesEndpointAndBlocksUndoWithoutTraversingGit() throws Exception {
        execute(new SemanticCommand(new CreateArchitectureElement("arch-child", "Component", Map.of("title", "Child"))));
        var changed = execute(update("Referenced"));
        execute(new SemanticCommand(new CreateArchitectureRelation(new RelationKey("arch-existing", "CONTAINS", "arch-child"), "proposed")));
        assertCode(() -> service.preview(alice, command(new UndoArchitectureCommand(UUID.fromString(changed.operationId())))), "UNDO_CONFLICT");
        assertThat(fixture.repositories.resolveRepository(alice).getCommitCount("draft")).isEqualTo(1);
    }

    @Test void actorAndContextIsolationAndReadOnlyPermissionsSurviveNewStorageBoundary() throws Exception {
        var accepted = execute(update("Private"));
        RepositoryContext bob = RepositoryContext.workspace("repo-a", "workspace-a1", "draft", "bob");
        var read = service.read(bob, null);
        assertThat(read.history()).isEmpty();
        assertThat(read.historyTargets().undo()).isNull();
        assertThat(read.historyTargets().redo()).isNull();
        assertCode(() -> service.preview(bob, new Command(read.context(), metadata(), new UndoArchitectureCommand(UUID.fromString(accepted.operationId())))), "NOT_FOUND");
        RepositoryContext other = RepositoryContext.workspace("repo-a", "workspace-a2", "draft", "alice");
        assertThat(service.read(other, null).history()).isEmpty();
        assertThat(service.read(other, null).dsl()).isEmpty();
        assertCode(() -> service.execute(other, command(update("Forged"))), "CONTEXT_CHANGED");
        RepositoryContext central = RepositoryContext.centralRead("repo-a", "draft", "alice");
        assertCode(() -> service.execute(central, new Command(Context.of(central, null), metadata(), update("Forbidden"))), "READ_ONLY");
    }

    @Test void checkpointRecoversAfterGitSucceededAndApplicationDiedBeforeDatabaseCompletion() throws Exception {
        execute(update("Crash durable"));
        var writer = spy(new ArchitectureCheckpointWriter());
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new java.io.IOException("Process died after Git ref update");
        }).when(writer).write(any(), anyString(), anyString(), any());
        var interrupted = new ArchitectureEditorService(fixture.repositories, fixture.journal, writer);
        var request = new CreateCheckpointCommand(service.read(alice, null).context(), metadata());
        assertThatThrownBy(() -> interrupted.checkpoint(alice, request)).isInstanceOf(java.io.IOException.class);
        assertThat(fixture.journal.read(alice).state().pendingCheckpoint()).isEqualTo(request.metadata().commandId());
        assertCode(() -> execute(update("Blocked while recovery pending")), "CHECKPOINT_PENDING");
        var recovered = service.resumeCheckpoint(alice);
        assertThat(recovered.commitCreated()).isTrue();
        assertThat(fixture.repositories.resolveRepository(alice).getCommitCount("draft")).isEqualTo(2);
        assertThat(fixture.journal.read(alice).operations()).hasSize(1);
        assertThat(fixture.journal.read(alice).state().pendingCheckpoint()).isNull();
        assertThat(service.checkpoint(alice, request).commitId()).isEqualTo(recovered.commitId());
    }

    @Test void versionBranchCompareRestoreAndBothProjectionSourcesRetainTheirMeaning() throws Exception {
        var git = fixture.repositories.resolveRepository(alice);
        String initial = git.getHeadCommit("draft");
        execute(update("Branch snapshot"));
        service.version(alice, "Create architecture baseline", () -> git.createBranch("baseline", "draft"));
        assertThat(git.getDslAtHead("baseline")).contains("Branch snapshot");
        String version = git.getHeadCommit("draft");
        execute(update("Uncheckpointed"));
        var projector = new ArchitectureEditorProjection(new com.taxonomy.export.LayeredDiagramLayoutService());
        assertThat(projector.project(service.read(alice, null), true).model().getElements().getFirst().getTitle()).isEqualTo("Uncheckpointed");
        assertThat(projector.project(service.read(alice, version), true).model().getElements().getFirst().getTitle()).isEqualTo("Branch snapshot");
        assertThat(projector.project(service.read(alice, null), true).searchIndex()).extracting(ArchitectureEditorProjection.SearchEntry::text)
                .anyMatch(text -> text.contains("uncheckpointed"));
        assertThat(projector.project(service.read(alice, version), true).searchIndex()).extracting(ArchitectureEditorProjection.SearchEntry::text)
                .noneMatch(text -> text.contains("uncheckpointed")).anyMatch(text -> text.contains("branch snapshot"));
        assertThat(service.rebuild(alice, service.read(alice, null).context())).isEqualTo("READY");
        service.version(alice, "Restore architecture as new version", () -> {
            try { return git.restore(initial, "draft"); }
            catch (Exception e) { throw new java.io.IOException(e); }
        });
        assertThat(service.read(alice, null).dsl()).isEqualTo(SEED);
        assertThat(service.read(alice, null).history().getFirst().kind()).isEqualTo("VERSION_IMPORT");
        assertThat(git.getHeadCommit("draft")).isNotEqualTo(initial);
        assertThat(git.textDiff(initial, version)).contains("Branch snapshot");
        assertThat(service.read(alice, version).history()).isEmpty();
        assertThat(service.read(alice, null).versions()).hasSize(4);
        var versionLink = fixture.journal.checkpoints(alice).stream().filter(c -> c.origin().equals("VERSION_ACTION")).findFirst().orElseThrow();
        assertThat(versionLink.commitId()).isEqualTo(git.getHeadCommit("draft"));
        assertThat(versionLink.revision()).isEqualTo(service.read(alice, null).context().revision());
        assertThat(versionLink.dsl()).isEqualTo(SEED);
        assertThat(versionLink.actor()).isEqualTo("alice");
    }

    @RepeatedTest(20) void concurrentRetriesOfTheSameCheckpointCompleteOneIntentAndOneCommit() throws Exception {
        execute(update("Concurrent checkpoint"));
        var start = new CountDownLatch(2);
        var concurrent = new ArchitectureEditorService(fixture.repositories, fixture.journal, checkpointWriter(start));
        var other = new ArchitectureEditorService(fixture.repositories, fixture.journal, checkpointWriter(start));
        var request = new CreateCheckpointCommand(service.read(alice, null).context(), metadata());
        // ExecutorService.close waits indefinitely for a deadlocked task after get's
        // timeout. Daemon workers and explicit cancellation let CI report the failure.
        var pool = Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().factory());
        try {
            var first = pool.submit(() -> concurrent.checkpoint(alice, request));
            var second = pool.submit(() -> other.checkpoint(alice, request));
            assertThat(first.get(30, TimeUnit.SECONDS).commitId()).isEqualTo(second.get(30, TimeUnit.SECONDS).commitId());
        } finally {
            pool.shutdownNow();
        }
        assertThat(fixture.journal.read(alice).state().pendingCheckpoint()).isNull();
        assertThat(fixture.repositories.resolveRepository(alice).getCommitCount("draft")).isEqualTo(2);
        assertThat(service.checkpoint(alice, request).replayed()).isTrue();
    }

    private static ArchitectureCheckpointWriter checkpointWriter(CountDownLatch start) {
        return new ArchitectureCheckpointWriter() {
            @Override public Result write(com.taxonomy.workspace.storage.DslGitRepository repository, String scope, String branch,
                                          EditorJournal.Checkpoint request) throws java.io.IOException {
                start.countDown();
                try { if (!start.await(20, TimeUnit.SECONDS)) throw new java.io.IOException("Checkpoint peer did not start"); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new java.io.IOException(interrupted); }
                return super.write(repository, scope, branch, request);
            }
        };
    }

    @Test void movedGitHeadRejectsCheckpointIntentAndReleasesItsReservation() throws Exception {
        execute(update("Durable uncheckpointed edit"));
        var concurrent = new ArchitectureCheckpointWriter() {
            @Override public Result write(com.taxonomy.workspace.storage.DslGitRepository repository, String scope, String branch,
                                          EditorJournal.Checkpoint request) throws java.io.IOException {
                repository.commitDsl(branch, SEED, "alice", "Independent version write");
                return super.write(repository, scope, branch, request);
            }
        };
        var editor = new ArchitectureEditorService(fixture.repositories, fixture.journal, concurrent);
        var request = new CreateCheckpointCommand(service.read(alice, null).context(), metadata());
        assertCode(() -> editor.checkpoint(alice, request), "CHECKPOINT_CONFLICT");
        assertThat(fixture.journal.read(alice).state().pendingCheckpoint()).isNull();
        assertCode(() -> service.checkpoint(alice, request), "CHECKPOINT_CONFLICT");
        assertThat(service.read(alice, null).dsl()).contains("Durable uncheckpointed edit");
    }

    @Test void transactionFailureLeavesNeitherOperationNorWorkspaceResidue() throws Exception {
        var state = new EditorJournal.State(SEED, 0, fixture.repositories.resolveRepository(alice).getHeadCommit("draft"), 0, null);
        assertThatThrownBy(() -> fixture.journal.locked(alice, state, session -> {
            session.expect(0);
            session.append(metadata(), "alice", "TestOperation", null, "f".repeat(64), "", List.of("element:arch-existing"));
            throw new IllegalStateException("Failure before durable transaction completion");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(fixture.journal.read(alice)).isNull();
        assertThat(fixture.repositories.resolveRepository(alice).getDslAtHead("draft")).isEqualTo(SEED);
    }

    @Test void preparedPublicationCannotOverwriteAnEditAcceptedAfterPreparation() throws Exception {
        var git = fixture.repositories.resolveRepository(alice);
        String expected = git.getHeadCommit("draft");
        String operation = UUID.randomUUID().toString();
        String candidate = git.prepareDslCommit(operation, "draft", expected, null, SEED.replace("Original", "Prepared"),
                "alice", "Frozen publication", null);
        execute(update("Later uncheckpointed edit"));
        var before = service.read(alice, null);
        assertThatThrownBy(() -> service.applyPreparedVersion(alice, expected, candidate, "Publish prepared version",
                () -> git.publishPreparedDslCommit(operation, "draft", expected, candidate)))
                .isInstanceOf(com.taxonomy.workspace.service.BranchHeadConflictException.class);
        assertThat(git.getHeadCommit("draft")).isEqualTo(expected);
        assertThat(service.read(alice, null).context().revision()).isEqualTo(before.context().revision());
        assertThat(service.read(alice, null).dsl()).contains("Later uncheckpointed edit");
    }

    @Test void preparedPublicationImportsTheExactVersionOnceAfterAnInterruptedGitAcknowledgement() throws Exception {
        var git = fixture.repositories.resolveRepository(alice);
        execute(update("Checkpoint before publication"));
        String expected = service.checkpoint(alice, new CreateCheckpointCommand(service.read(alice, null).context(), metadata())).commitId();
        String operation = UUID.randomUUID().toString();
        String candidate = git.prepareDslCommit(operation, "draft", expected, null, SEED.replace("Original", "Published"),
                "alice", "Frozen publication", null);
        assertThatThrownBy(() -> service.applyPreparedVersion(alice, expected, candidate, "Publish prepared version", () -> {
            git.publishPreparedDslCommit(operation, "draft", expected, candidate);
            throw new java.io.IOException("Process interrupted after branch update");
        })).isInstanceOf(java.io.IOException.class);
        var restarted = new ArchitectureEditorService(fixture.repositories, fixture.journal, new ArchitectureCheckpointWriter());
        for (int i = 0; i < 2; i++) {
            assertThat(restarted.applyPreparedVersion(alice, expected, candidate, "Publish prepared version",
                    () -> git.publishPreparedDslCommit(operation, "draft", expected, candidate))).isEqualTo(candidate);
        }
        assertThat(restarted.read(alice, null).dsl()).contains("Published");
        assertThat(restarted.read(alice, null).history()).filteredOn(entry -> entry.kind().equals("VERSION_IMPORT")).hasSize(1);
        assertThat(git.getCommitCount("draft")).isEqualTo(3);
    }

    @Test void preparedPublicationJoinsOuterRollbackAndRecoversWithoutLosingLaterEdits() throws Exception {
        var git = fixture.repositories.resolveRepository(alice);
        execute(update("Checkpoint before publication"));
        String expected = service.checkpoint(alice, new CreateCheckpointCommand(service.read(alice, null).context(), metadata())).commitId();
        String operation = UUID.randomUUID().toString();
        String candidate = git.prepareDslCommit(operation, "draft", expected, null, SEED.replace("Original", "Published"),
                "alice", "Frozen publication", null);
        var before = fixture.journal.read(alice);
        var checkpointsBefore = fixture.journal.checkpoints(alice);
        var transaction = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.orm.jpa.JpaTransactionManager(fixture.factory));

        assertThatThrownBy(() -> transaction.execute(status -> {
            try {
                assertThat(service.applyPreparedVersion(alice, expected, candidate, "Publish prepared version",
                        () -> git.publishPreparedDslCommit(operation, "draft", expected, candidate))).isEqualTo(candidate);
            } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
            // The Git effect is durable, but the publication phase has not acknowledged its database work.
            throw new IllegalStateException("Publication acknowledgement lost after editor import");
        })).isInstanceOf(IllegalStateException.class).hasMessage("Publication acknowledgement lost after editor import");

        assertThat(git.getHeadCommit("draft")).isEqualTo(candidate);
        assertThat(fixture.journal.read(alice)).isEqualTo(before);
        assertThat(fixture.journal.checkpoints(alice)).isEqualTo(checkpointsBefore);

        var restarted = new ArchitectureEditorService(fixture.repositories, fixture.journal, new ArchitectureCheckpointWriter());
        java.util.function.Function<org.springframework.transaction.TransactionStatus, String> retry = status -> {
            try {
                return restarted.applyPreparedVersion(alice, expected, candidate, "Publish prepared version",
                        () -> git.publishPreparedDslCommit(operation, "draft", expected, candidate));
            } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
        };
        assertThat(transaction.execute(retry::apply)).isEqualTo(candidate);
        assertThat(restarted.read(alice, null).dsl()).contains("Published");

        restarted.execute(alice, new Command(restarted.read(alice, null).context(), metadata(), update("Later accepted edit")));
        var later = fixture.journal.read(alice);
        assertThat(transaction.execute(retry::apply)).isEqualTo(candidate);
        assertThat(fixture.journal.read(alice)).isEqualTo(later);
        assertThat(restarted.read(alice, null).dsl()).contains("Later accepted edit");
        assertThat(restarted.read(alice, null).history()).filteredOn(entry -> entry.kind().equals("VERSION_IMPORT")).hasSize(1);
        assertThat(git.getCommitCount("draft")).isEqualTo(3);
    }

    @Test void failedVersionCompletionRequiresRecoveryAndNeverOverwritesUncheckpointedEdits() throws Exception {
        var git = fixture.repositories.resolveRepository(alice);
        execute(update("Checkpointed edit"));
        assertThatThrownBy(() -> service.version(alice, "Restore interrupted version", () -> {
            git.commitDsl("draft", SEED, "alice", "Explicit version restore");
            throw new java.io.IOException("Process stopped after version write");
        })).isInstanceOf(java.io.IOException.class);
        assertThat(service.read(alice, null).projectionState()).isEqualTo("VERSION_CHANGED");
        assertCode(() -> execute(update("Must reconcile first")), "VERSION_CHANGED");
        service.reconcileVersion(alice);
        assertThat(service.read(alice, null).dsl()).isEqualTo(SEED);
        assertThat(service.read(alice, null).history().getFirst().kind()).isEqualTo("VERSION_IMPORT");
        execute(update("Keep this uncheckpointed"));
        git.commitDsl("draft", SEED, "alice", "Independent external version");
        assertCode(() -> service.reconcileVersion(alice), "VERSION_CHANGED");
        assertThat(service.read(alice, null).dsl()).contains("Keep this uncheckpointed");
    }

    @Test void exactCheckpointProofSamplesGitAfterJoinedLockFollowingVersionRollback() throws Exception {
        execute(update("Checkpoint C"));
        var checkpoint = service.checkpoint(alice, new CreateCheckpointCommand(service.read(alice, null).context(), metadata()));
        var expected = checkpoint.context();
        var beforeJoinedLock = new CountDownLatch(1);
        var versionRolledBack = new CountDownLatch(1);
        var journalProbe = spy(fixture.journal);
        doAnswer(invocation -> {
            // Delay only entry to the real joined boundary, without fabricating state or owning its row lock.
            beforeJoinedLock.countDown();
            assertThat(versionRolledBack.await(10, TimeUnit.SECONDS)).isTrue();
            return invocation.callRealMethod();
        }).when(journalProbe).joinedLocked(any(), any(), any());
        var proof = new ArchitectureEditorService(fixture.repositories, journalProbe, new ArchitectureCheckpointWriter());
        var transaction = new org.springframework.transaction.support.TransactionTemplate(new org.springframework.orm.jpa.JpaTransactionManager(fixture.factory));
        var executor = Executors.newSingleThreadExecutor();
        var checked = executor.submit(() -> transaction.execute(status -> {
            try { return proof.integrationCheckpointMatches(alice, expected); }
            catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
        }));
        try {
            assertThat(beforeJoinedLock.await(10, TimeUnit.SECONDS)).isTrue();
            var git = fixture.repositories.resolveRepository(alice);
            assertThatThrownBy(() -> service.version(alice, "Interrupted concurrent version", () -> {
                git.commitDsl("draft", SEED, "alice", "Git D before ORM rollback");
                throw new java.io.IOException("Rollback after real Git write");
            })).isInstanceOf(java.io.IOException.class);
            var persisted = fixture.journal.read(alice).state();
            assertThat(persisted.pendingCheckpoint()).isNull();
            assertThat(persisted.checkpointCommit()).isEqualTo(checkpoint.commitId());
            assertThat(git.getHeadCommit("draft")).isNotEqualTo(checkpoint.commitId());
            versionRolledBack.countDown();
            assertThat(checked.get(10, TimeUnit.SECONDS)).isFalse();
        } finally {
            versionRolledBack.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private ArchitectureEditorService editorWithoutGitHistory() throws Exception {
        var git = spy(fixture.repositories.resolveRepository(alice));
        doThrow(new AssertionError("Source read enumerated Git version history")).when(git).getDslHistory(anyString());
        var repositories = spy(fixture.repositories);
        doReturn(git).when(repositories).resolveRepository(alice);
        return new ArchitectureEditorService(repositories, fixture.journal, new ArchitectureCheckpointWriter());
    }

    private Accepted execute(Operation operation) throws Exception { return service.execute(alice, command(operation)); }
    private Command command(Operation operation) throws Exception { return new Command(service.read(alice, null).context(), metadata(), operation); }
    static Metadata metadata() { String id = UUID.randomUUID().toString(); return new Metadata(id, id, id, "Architecture decision"); }
    private static Operation update(String title) { return new SemanticCommand(new UpdateArchitectureElement("arch-existing", null, Map.of("title", title))); }
    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, String code) {
        assertThatThrownBy(action).isInstanceOfSatisfying(CommandProblem.class, error -> assertThat(error.code()).isEqualTo(code));
    }
}
