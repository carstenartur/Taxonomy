package com.taxonomy.relations.service;

import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.catalog.service.EmbeddingModelIdentity;
import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.catalog.snapshot.*;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.model.RelationType;
import com.taxonomy.workspace.service.DerivedProjection;
import com.taxonomy.workspace.service.RepositoryContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.parallel.Isolated
class BranchGraphVectorBuildTest {
    @Test void buildsBothFieldsFromTheSameFrozenBranchAndReopensThePublishedBytes() throws Exception {
        var previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            verifyBuild();
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test void journalBuildSuspendsTheLeaseTransactionAndReauthorizesInsidePublication(@TempDir Path directory)
            throws Exception {
        try (var db = BranchGraphVectorPersistenceTest.open(directory, "create")) {
            var fixture = fixture(db.store);
            var context = fixture.context();
            String commit = fixture.source().commit();
            db.checkpoint(context);
            var vectors = (BranchGraphVectors) db.application.getAutowireCapableBeanFactory()
                    .initializeBean(fixture.vectors(), "branchGraphVectors");
            var projection = new RelationDerivedProjection(mock(RelationProjectionOperationsService.class),
                    fixture.authority(), db.store, vectors, JsonMapper.builder().build());
            var kind = DerivedProjection.Kind.VECTOR_BUILD;
            var input = projection.capture(context, kind, commit);
            var publication = new AtomicReference<Object>();

            var result = db.transaction(() -> {
                var lease = TransactionSynchronizationManager.getResource(db.factory);
                assertThat(lease).isNotNull();
                var built = projection.apply(context, kind, commit, input, "build", () ->
                        publication.set(TransactionSynchronizationManager.getResource(db.factory)));
                assertThat(publication.get()).isNotNull().isNotSameAs(lease);
                assertThat(TransactionSynchronizationManager.getResource(db.factory)).isSameAs(lease);
                return built;
            });
            assertThat(db.store.read(context, fixture.source()).id()).isEqualTo(result.generation());
            assertThat(result.relations()).isOne();
            verify(fixture.authority()).verifyPublication(context, fixture.source());

            var next = projection.capture(context, kind, commit);
            assertThatThrownBy(() -> db.transaction(() -> projection.apply(context, kind, commit, next,
                    "denied", () -> { throw new AccessDeniedException("revoked"); })))
                    .isInstanceOf(AccessDeniedException.class);
            assertThat(db.store.status(context, fixture.source()).state()).isEqualTo(BranchGraphVectorStore.State.FAILED);
        }
    }

    private record Fixture(RepositoryContext context, BranchGraphVectorSource source, BranchGraphVectorAuthority authority,
                           BranchGraphVectors vectors, String modelIdentity, List<String> submitted) {}

    private Fixture fixture(BranchGraphVectorStore store) throws Exception {
        var context = RepositoryContext.workspace("repository", "copy", "draft", "actor");
        String commit = "1".repeat(40);
        var selection = new CatalogueSourceIdentity(context.repositoryId(), context.workspaceId(), context.branch(), commit);
        var model = new EmbeddingModelIdentity("a".repeat(64), "b".repeat(64), Map.of(), "query: ", EmbeddingModelIdentity.INFERENCE_VERSION);
        var edge = new RelationProjectionReadService.RelationIdentity("CP", RelationType.COMMUNICATES_WITH, "IP");
        var definition = CatalogueDefinition.standard();
        String revision = "00000000-0000-0000-0000-000000000001";
        var source = BranchGraphVectorSource.from(context, commit, revision, "c".repeat(64), model.indexKey(), Set.of(edge));
        var json = JsonMapper.builder().build();
        String modelIdentity = json.writeValueAsString(model);
        var authority = mock(BranchGraphVectorAuthority.class);
        when(authority.capture(context)).thenReturn(new BranchGraphVectorAuthority.Capture(source, definition, Set.of(edge), modelIdentity));
        var relations = mock(RelationProjectionReadService.class);
        when(relations.readIdentitySnapshot(context)).thenReturn(new RelationProjectionReadService.IdentitySnapshot(
                RelationProjectionReadService.ReadModel.PROJECTION, RelationBranchProjectionReadinessService.ReadinessState.READY, commit, Set.of(edge)));
        var embeddings = mock(LocalEmbeddingService.class);
        when(embeddings.embeddingIdentity()).thenReturn(model);
        var submitted = new ArrayList<String>();
        when(embeddings.embedDocument(anyString())).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            submitted.add(call.getArgument(0)); return BranchGraphVectorSearchTest.vector();
        });
        var official = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.NOT_RETAINED, null, 0);
        var overlay = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.NOT_USED, null, 0);
        var edition = new CatalogueSourceJournal.Snapshot(revision, Instant.EPOCH, official, overlay, official);
        var snapshots = mock(CatalogueSnapshotService.class);
        var roots = new ArrayList<RootCatalogueSnapshot>();
        for (var root : definition.rootCodes()) {
            var node = new TaxonomyNode();
            node.setCode(root); node.setTaxonomyRoot(root); node.setNameEn("Frozen " + root); node.setLevel(0);
            var metadata = new CatalogueOverlayService.NodeMetadata("CATEGORY", List.of(), 1, false, null);
            roots.add(new RootCatalogueSnapshot(RootCatalogueSnapshot.SCHEMA_VERSION, selection, root,
                    List.of(RootCatalogueSnapshot.Node.capture(node, metadata, false)),
                    new CatalogueOverlayService.OverlayMetadata(false,"frozen","fixture","v1","digest",1), edition));
        }
        when(snapshots.captureRoots(selection, definition.rootCodes())).thenReturn(roots);
        var vectors = new BranchGraphVectors(store, authority, snapshots, new FrozenCatalogueEmbeddingService(relations, embeddings), embeddings, json);
        return new Fixture(context, source, authority, vectors, modelIdentity, submitted);
    }

    private void verifyBuild() throws Exception {
        var store = mock(BranchGraphVectorStore.class);
        var fixture = fixture(store);
        var context = fixture.context();
        var source = fixture.source();
        String commit = source.commit();
        String modelIdentity = fixture.modelIdentity();
        var authority = fixture.authority();
        var vectors = fixture.vectors();
        var submitted = fixture.submitted();
        int rootCount = CatalogueDefinition.standard().rootCodes().size();
        when(store.begin(context, source, modelIdentity)).thenReturn("generation");
        var retained = new AtomicReference<BranchGraphVectorIndex.Archive>();
        doAnswer(call -> {
            call.getArgument(4, Runnable.class).run();
            retained.set(call.getArgument(3));
            return null;
        }).when(store).publish(eq(context),eq(source),eq("generation"),any(),any());
        when(store.status(context, source)).thenReturn(new BranchGraphVectorStore.Status(BranchGraphVectorStore.State.READY,
                "generation", commit, source.modelKey(), rootCount, 1));
        when(store.read(context,source)).thenAnswer(call -> new BranchGraphVectorStore.Generation("generation", retained.get()));
        assertThat(vectors.rebuild(context,commit).state()).isEqualTo("READY");
        assertThat(retained.get().nodeCount()).isEqualTo(rootCount);
        assertThat(retained.get().relationCount()).isOne();
        assertThat(submitted).hasSize(rootCount + 1).contains("Frozen CP communicates with Frozen IP");
        assertThat(submitted).anyMatch(text -> text.contains("Outgoing: communicates with Frozen IP"));
        assertThat(submitted).anyMatch(text -> text.contains("Incoming: communicates with Frozen CP"));
        verify(authority).verifyPublication(context,source);
        when(store.beginCaptured(context,source,modelIdentity,"generation","old")).thenReturn("generation");
        assertThat(vectors.rebuild(context,commit,source.key(),"old","generation",() -> {}))
                .isEqualTo(new BranchGraphVectors.Status("READY","generation",commit,source.modelKey(),rootCount,1));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> vectors.rebuild(context,commit,"changed-source","old","generation",() -> {}))
                .isInstanceOf(BranchGraphVectorStore.GenerationChanged.class);
        var ready = new BranchGraphVectorStore.Status(BranchGraphVectorStore.State.READY,
                "generation",commit,source.modelKey(),rootCount,1);
        var building = new BranchGraphVectorStore.Status(BranchGraphVectorStore.State.BUILDING,
                "generation",commit,source.modelKey(),0,0);
        when(store.status(context,source)).thenReturn(building, ready, ready);
        var checked = new java.util.concurrent.atomic.AtomicBoolean();
        assertThat(vectors.rebuild(context,commit,source.key(),"old","generation",() -> checked.set(true)).generation())
                .isEqualTo("generation");
        assertThat(checked.get()).isTrue();
        var changedGeneration = new BranchGraphVectorStore.Status(BranchGraphVectorStore.State.READY,
                "other",commit,source.modelKey(),rootCount,1);
        when(store.status(context,source)).thenReturn(ready, changedGeneration, changedGeneration);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> vectors.rebuild(context,commit,source.key(),"old","generation",() -> {}))
                .isInstanceOf(BranchGraphVectorStore.GenerationChanged.class);
        when(store.status(context,source)).thenReturn(ready);

        var changed = new RelationProjectionOperationsService.RebuildHeadConflictException(commit, "c".repeat(40));
        org.mockito.Mockito.doThrow(changed).when(authority).verifyPublication(context, source);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> vectors.rebuild(context, commit)).isSameAs(changed);
        verify(store).fail(context, "generation");
    }
}
