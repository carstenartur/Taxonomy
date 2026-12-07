package com.taxonomy.editor;

import com.taxonomy.dsl.command.ArchitectureBuildingBlocks;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;
import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.editor.ArchitectureCommandPort.*;
import com.taxonomy.workspace.service.RepositoryContext;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class BuildingBlockEditorJournalTest {
    private EditorPersistenceFixture fixture;
    private ArchitectureEditorService service;
    private final RepositoryContext context = RepositoryContext.workspace("consumer", "working-copy", "draft", "alice");
    private static final String TARGET = "element archive type System {\n title: \"Local archive\";\n}\n";

    @BeforeEach void setUp() throws Exception {
        fixture = new EditorPersistenceFixture("jdbc:hsqldb:mem:block-editor-" + UUID.randomUUID());
        service = fixture.service;
        fixture.repositories.resolveRepository(context).commitDsl("draft", TARGET, "alice", "Initial design");
    }
    @AfterEach void close() { fixture.close(); }

    @Test void publicationHasOneDurableRevisionAndBindsTheExactDefinitionOnRetry() throws Exception {
        var definition = new Definition("archive", "1", "Archive", "", List.of("archive"), List.of(), Set.of());
        var request = new Command(service.read(context, null).context(), metadata(), new SemanticCommand(new PublishBuildingBlock(definition)));
        assertThat(service.preview(context, request).change().changedIds()).hasSize(1);
        assertThat(fixture.journal.read(context)).isNull();
        var accepted = service.execute(context, request);
        assertThat(accepted.context().revision()).isEqualTo(1);
        var restarted = new ArchitectureEditorService(fixture.repositories, fixture.journal, new ArchitectureCheckpointWriter());
        assertThat(restarted.execute(context, request).replayed()).isTrue();
        var altered = new Definition("archive", "2", "Archive", "", List.of("archive"), List.of(), Set.of());
        assertReused(() -> restarted.execute(context, new Command(request.context(), request.metadata(),
                new SemanticCommand(new PublishBuildingBlock(altered)))));
        var checkpoint = restarted.checkpoint(context, new CreateCheckpointCommand(restarted.read(context, null).context(), metadata()));
        assertThat(ArchitectureBuildingBlocks.publications(fixture.repositories.resolveRepository(context).getDslAtCommit(checkpoint.commitId())))
                .extracting(Published::version).containsExactly("1");
    }

    @Test void graphInstallBindsSourceAndInterfacesAcrossRestartUndoAndRedo() throws Exception {
        String source = TARGET + "element handler type Component {\n title: \"Transfer handler\";\n}\n"
                + "relation archive CONTAINS handler {\n status: accepted;\n}\n";
        var definition = new Definition("transfer", "1", "Transfer", "", List.of("archive", "handler"),
                List.of(new RelationKey("archive", "CONTAINS", "handler")), Set.of("archive"));
        String published = new ArchitectureDslCommands().apply(source, new PublishBuildingBlock(definition)).dsl();
        var publication = ArchitectureBuildingBlocks.publication(published, "transfer", "1");
        var pin = new SourcePin("publisher", "released", "a".repeat(40), "transfer", "1", publication.digest());
        var install = new AdoptBuildingBlock("transfer", pin, publication, Map.of("archive", "archive"), null);
        var request = new Command(service.read(context, null).context(), metadata(), new SemanticCommand(install));
        var accepted = service.execute(context, request);
        var restarted = new ArchitectureEditorService(fixture.repositories, fixture.journal, new ArchitectureCheckpointWriter());
        assertThat(restarted.execute(context, request).replayed()).isTrue();
        var otherPin = new SourcePin("publisher", "released", "b".repeat(40), "transfer", "1", publication.digest());
        assertReused(() -> restarted.execute(context, new Command(request.context(), request.metadata(), new SemanticCommand(
                new AdoptBuildingBlock("transfer", otherPin, publication, install.interfaceBindings(), null)))));
        assertReused(() -> restarted.execute(context, new Command(request.context(), request.metadata(), new SemanticCommand(
                new AdoptBuildingBlock("transfer", pin, publication, Map.of("archive", "different"), null)))));
        var undo = restarted.execute(context, new Command(restarted.read(context, null).context(), metadata(),
                new UndoArchitectureCommand(UUID.fromString(accepted.operationId()))));
        assertThat(restarted.read(context, null).dsl()).isEqualTo(TARGET);
        restarted.execute(context, new Command(restarted.read(context, null).context(), metadata(),
                new RedoArchitectureCommand(UUID.fromString(undo.operationId()))));
        assertThat(ArchitectureBuildingBlocks.installations(restarted.read(context, null).dsl())).singleElement()
                .extracting(Installation::source).isEqualTo(pin);
        // A readable legacy installation may lack contracts; a valid retry also proves the contract survived replay.
        assertThat(new ArchitectureDslCommands().apply(restarted.read(context, null).dsl(), install).changes()).isEmpty();
    }

    private static Metadata metadata() {
        return new Metadata(UUID.randomUUID().toString(), UUID.randomUUID().toString(), UUID.randomUUID().toString(), "Reviewed building block");
    }
    private static void assertReused(org.assertj.core.api.ThrowableAssert.ThrowingCallable operation) {
        assertThatThrownBy(operation).isInstanceOfSatisfying(ArchitectureDslCommands.CommandProblem.class,
                problem -> assertThat(problem.code()).isEqualTo("COMMAND_ID_REUSED"));
    }
}
