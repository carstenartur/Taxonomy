package com.taxonomy.catalog.relations;

import com.taxonomy.catalog.provenance.CatalogueSourceJournal.*;
import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.catalog.service.EmbeddingRuntimeInformation;
import com.taxonomy.catalog.service.CatalogueOverlayService.*;
import com.taxonomy.catalog.snapshot.*;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.PreparedRelationGraph.Evidence;
import com.taxonomy.dto.PreparedRelationGraph.Hypothesis;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore.Decision;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.concurrent.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CatalogueRelationPreparationStoreTest {
    static final CatalogueDefinition.Spec SPEC = new CatalogueDefinition.Spec("fixture", false, List.of(
            new CatalogueDefinition.Root("Process", "BP", "Process"), new CatalogueDefinition.Root("Product", "IP", "Product"),
            new CatalogueDefinition.Root("Other", "CR", "Service")), List.of(new CatalogueDefinition.Direction("BP", "PRODUCES", "IP")));
    static final String REVISION = UUID.randomUUID().toString();

    @Test void descriptionsFindTheAllowedTargetBeforeApplyingCap() {
        var roots = roots(REVISION, "weather");
        var selector = new CatalogueRelationCandidates();
        var plan = selector.select(roots, Set.of("BP"), 1);
        assertThat(plan).hasSize(1);
        var pair = plan.getFirst();
        assertThat(pair.sourceCode()).isEqualTo("BP-1");
        assertThat(pair.targetCode()).isEqualTo("IP-1");
        assertThat(pair.allowedTypes()).containsExactly("PRODUCES");
        assertThat(selector.select(roots.reversed(), Set.of("BP"), 1)).isEqualTo(plan);
        assertThat(selector.select(roots(UUID.randomUUID().toString(), "weather"), Set.of("BP"), 1)).isEqualTo(plan);
        assertThat(selector.select(roots(REVISION, "new weather context"), Set.of("BP"), 1)).isNotEqualTo(plan);
    }

    @Test void availableLocalVectorsCanOfferAnAllowedPairWithoutSharedWords() throws Exception {
        var roots = roots(REVISION, "weather").stream().map(root -> {
            String title = switch (root.rootCode()) { case "BP" -> "Forecasting"; case "IP" -> "Bulletin"; default -> "Signals"; };
            return new RootCatalogueSnapshot(root.schemaVersion(), root.source(), root.rootCode(),
                    List.of(node(root.rootCode(), root.rootCode(), null, root.rootCode(), null, null),
                            node(root.rootCode(), root.rootCode()+"-1", root.rootCode(), title, null, null)),
                    root.overlayMetadata(), root.catalogueProvenance(), null, SPEC);
        }).toList();
        assertThat(new CatalogueRelationCandidates().select(roots, Set.of("BP"), 1)).isEmpty();
        var encoder = mock(LocalEmbeddingService.class);
        var artifact = new EmbeddingRuntimeInformation.LoadedArtifact(null, null, null, null, null, "fixture-encoder");
        when(encoder.runtimeInformation()).thenReturn(new EmbeddingRuntimeInformation(EmbeddingRuntimeInformation.State.READY, null, artifact));
        when(encoder.embedDocument(anyString())).thenReturn(new float[]{1f, 0f});
        var plan = new CatalogueRelationCandidates(encoder).select(roots, Set.of("BP"), 1);
        assertThat(plan).singleElement().satisfies(pair -> {
            assertThat(pair.targetCode()).isEqualTo("IP-1");
            assertThat(pair.allowedTypes()).containsExactly("PRODUCES");
        });
    }

    @Test void negativeAndContradictoryFindingsRequireRetainedEvidence() {
        var source = node("BP", "BP-1", "BP", "Dispatch", "Requires approval", "Benötigt keine Freigabe");
        var target = node("IP", "IP-1", "IP", "Report", "Manual summary", "Manueller Bericht");
        var nodes = Map.of(source.code(), source, target.code(), target);
        var pair = new CatalogueRelationCandidates.Pair(source.code(), target.code(), List.of("PRODUCES"), "fixture");
        var en = new Evidence(source.code(), "descriptionEn", "Requires approval");
        var de = new Evidence(source.code(), "descriptionDe", "keine Freigabe");
        var other = new Evidence(target.code(), "descriptionEn", "Manual summary");
        for (var evidence : List.of(List.<Evidence>of(), List.of(en), List.of(en, en))) {
            assertThatThrownBy(() -> CatalogueRelationValidator.validate(pair, nodes,
                    new Decision(source.code(), target.code(), "SOURCE_CONFLICT", null, evidence, List.of(), "Contradictory sources")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("two distinct");
        }
        for (var evidence : List.of(List.<Evidence>of(), List.of(en), List.of(en, de))) {
            assertThatThrownBy(() -> CatalogueRelationValidator.validate(pair, nodes,
                    new Decision(source.code(), target.code(), "UNSUPPORTED", null, evidence, List.of(), "Endpoint mismatch")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("both endpoints");
        }
        CatalogueRelationValidator.validate(pair, nodes, new Decision(source.code(), target.code(), "SOURCE_CONFLICT", null,
                List.of(en, de), List.of(), "The German field contradicts the English approval condition"));
        CatalogueRelationValidator.validate(pair, nodes, new Decision(source.code(), target.code(), "UNSUPPORTED", null,
                List.of(en, other), List.of(), "Manual report does not support this link"));
        CatalogueRelationValidator.validate(pair, nodes, new Decision(source.code(), target.code(), "INSUFFICIENT_EVIDENCE",
                null, List.of(), List.of(), "No documented production relationship"));
    }

    @Test void checkpointsAreValidatedAtomicAndResumableAcrossStoreInstances() {
        try (var factory = new Configuration().setProperty("hibernate.connection.url", "jdbc:hsqldb:mem:prep-" + UUID.randomUUID())
                .setProperty("hibernate.connection.username", "sa").setProperty("hibernate.hbm2ddl.auto", "create-drop")
                .addAnnotatedClass(CataloguePreparationRecord.class).addAnnotatedClass(CataloguePairRecord.class).buildSessionFactory()) {
            var manager = new JpaTransactionManager(factory);
            var store = new CatalogueRelationPreparationStore(factory, manager, new ObjectMapper(), new CatalogueRelationCandidates());
            var roots = roots(REVISION, "weather");
            var prep = store.create(roots, Set.of("BP"), 2, "local", "model", "policy");
            assertThat(prep.totalPairs()).isEqualTo(2);
            var claimed = store.claim(prep.id(), roots, 1).orElseThrow();
            assertThat(store.claim(prep.id(), roots, 1)).isEmpty();
            var pair = claimed.pairs().getFirst();
            var targetQuote = new Evidence(pair.targetCode(), "descriptionDe", "Wetter");
            var evidence = List.of(new Evidence(pair.sourceCode(), "descriptionEn", "weather"), targetQuote);
            var invented = new Decision(pair.sourceCode(), pair.targetCode(), "SUPPORTED", "PRODUCES",
                    List.of(new Evidence(pair.sourceCode(), "descriptionEn", "invented"), targetQuote), List.of(), "test");
            assertThatThrownBy(() -> store.checkpoint(prep.id(), claimed.token(), roots, List.of(invented)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("quote");
            var illegal = new Decision(pair.sourceCode(), pair.targetCode(), "SUPPORTED", "CONSUMES", evidence, List.of(), "test");
            assertThatThrownBy(() -> store.checkpoint(prep.id(), claimed.token(), roots, List.of(illegal)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("direction");
            var supported = new Decision(pair.sourceCode(), pair.targetCode(), "SUPPORTED", "PRODUCES", evidence, List.of("during forecast"), "test");
            var partial = store.checkpoint(prep.id(), claimed.token(), roots, List.of(supported));
            assertThat(store.checkpoint(prep.id(), claimed.token(), roots, List.of(supported))).isEqualTo(partial);
            var graph = store.readCurrent(roots.subList(0, 1)).orElseThrow();
            assertThat(graph.complete()).isFalse();
            assertThat(graph.hypotheses()).singleElement().satisfies(h -> {
                assertThat(h.evidence()).isEqualTo(evidence);
                assertThat(h.conditions()).containsExactly("during forecast");
            });
            var reopened = new CatalogueRelationPreparationStore(factory, manager, new ObjectMapper(), new CatalogueRelationCandidates());
            var narrower = reopened.create(roots, Set.of("CR"), 1, "local", "model", "policy");
            assertThat(narrower.totalPairs()).isZero();
            assertThat(reopened.readGraph(narrower.id(), roots).orElseThrow().complete()).isTrue();
            var unfinishedUnion = reopened.readCurrent(roots, Set.of(pair.sourceCode())).orElseThrow();
            assertThat(unfinishedUnion.hypotheses()).containsExactlyElementsOf(graph.hypotheses());
            assertThat(unfinishedUnion.complete()).isFalse();
            var next = reopened.claim(prep.id(), roots, 1).orElseThrow();
            reopened.fail(prep.id(), next.token(), "provider unavailable");
            assertThat(reopened.read(prep.id()).completedPairs()).isOne();
            var retried = reopened.claim(prep.id(), roots, 1).orElseThrow();
            assertThat(retried.pairs()).isEqualTo(next.pairs());
            var negative = new Decision(retried.pairs().getFirst().sourceCode(), retried.pairs().getFirst().targetCode(),
                    "INSUFFICIENT_EVIDENCE", null, List.of(), List.of(), "No documented output");
            var done = reopened.checkpoint(prep.id(), retried.token(), roots, List.of(negative));
            assertThat(done.status()).isEqualTo("COMPLETE");
            assertThat(done.logicalRequests()).isEqualTo(3);
            assertThat(done.outcomeCounts()).containsEntry("INSUFFICIENT_EVIDENCE", 1).containsEntry("SUPPORTED", 1);
            var combined = reopened.readCurrent(roots, Set.of(pair.sourceCode())).orElseThrow();
            assertThat(combined.complete()).isTrue();
            assertThat(combined.preparationId()).isEqualTo(narrower.id());
            assertThat(combined.hypotheses()).containsExactlyElementsOf(graph.hypotheses());
            assertThat(reopened.find(prep.id(), roots, graph.hypotheses().getFirst().id())).isPresent();
            assertThat(reopened.outcomes(prep.id(), "INSUFFICIENT_EVIDENCE", 0, 20)).containsExactly(negative);
            var staleInput = new Snapshot(REVISION, Instant.EPOCH, new InputReference(Use.APPLIED, "b".repeat(64), 15),
                    roots.getFirst().catalogueProvenance().overlay(), roots.getFirst().catalogueProvenance().relations());
            var first = roots.getFirst();
            assertThat(reopened.readGraph(prep.id(), List.of(new RootCatalogueSnapshot(first.schemaVersion(), first.source(), first.rootCode(),
                    first.nodes(), first.overlayMetadata(), staleInput, null, SPEC)))).isEmpty();
            var newSpec = new CatalogueDefinition.Spec("changed-definition", false, SPEC.roots(), SPEC.directions());
            assertThat(reopened.readGraph(prep.id(), List.of(new RootCatalogueSnapshot(first.schemaVersion(), first.source(), first.rootCode(),
                    first.nodes(), first.overlayMetadata(), first.catalogueProvenance(), null, newSpec)))).isEmpty();
            var newRoots = roots(UUID.randomUUID().toString(), "weather");
            assertThat(reopened.readCurrent(newRoots)).isEmpty();
            var reused = reopened.create(newRoots, Set.of("BP"), 2, "local", "model", "policy");
            assertThat(reused.reusedPairs()).isEqualTo(2);
            assertThat(reused.logicalRequests()).isZero();
            assertThat(reopened.create(newRoots, Set.of("BP"), 2, "local", "other-model", "policy").reusedPairs()).isZero();
            assertThat(reopened.readGraph(reused.id(), newRoots).orElseThrow().hypotheses().getFirst().catalogueRevision())
                    .isEqualTo(newRoots.getFirst().catalogueProvenance().id());
        }
    }

    @Test void packagedEvidenceIsAvailableBeforePreparationAndPreservesPerPairDecisionsAndOrigins() {
        var roots = roots(REVISION, "weather");
        var packageId = UUID.randomUUID().toString();
        var nodes = RelationCatalogue.nodes(roots);
        var edges = List.of("IP-1", "IP-2").stream().map(target -> new Hypothesis(
                RelationCatalogue.hash(target), "BP-1", nodes.get("BP-1").uuid(), target, nodes.get(target).uuid(),
                "PRODUCES", List.of(new Evidence("BP-1", "descriptionEn", "weather"), new Evidence(target, "descriptionDe", "Wetter")),
                List.of("during forecast"), "packaged rationale", packageId, REVISION, PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE,
                "package version", new PreparedRelationGraph.English("Example", List.of("during forecast")))).toList();
        var definition = RelationCatalogue.of(roots).definitionFingerprint();
        var packaged = new PreparedRelationGraph(packageId, REVISION, definition, PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE,
                "package version", false, edges);
        try (var bundle = mockStatic(BundledCatalogueRelations.class);
             var factory = factory("jdbc:hsqldb:mem:bundle-" + UUID.randomUUID(), "create-drop")) {
            var indexed = new BundledCatalogueRelations.IndexedGraph(packaged);
            bundle.when(() -> BundledCatalogueRelations.read(eq(roots), any(), any())).thenAnswer(invocation ->
                    indexed.select(invocation.getArgument(1), invocation.getArgument(2)));
            bundle.when(() -> BundledCatalogueRelations.owns(packageId)).thenReturn(true);
            var json = new ObjectMapper();
            var store = new CatalogueRelationPreparationStore(factory, new JpaTransactionManager(factory), json, new CatalogueRelationCandidates());

            assertThat(store.latest()).isEmpty();
            assertThat(store.readCurrent(roots)).contains(packaged);
            assertThat(store.readCurrent(roots, Set.of("IP-1")).orElseThrow().hypotheses()).containsExactly(edges.getFirst());
            assertThat(store.readCurrent(roots, Set.of("CR-1"))).isEmpty();
            assertThat(store.readGraph(packageId, roots)).contains(packaged);
            assertThat(store.find(packageId, roots, edges.getLast().id())).contains(edges.getLast());
            assertThat(store.find(packageId, roots, "unknown")).isEmpty();

            bundle.when(() -> BundledCatalogueRelations.read(roots)).thenReturn(Optional.of(packaged));
            var skipped = store.create(roots, Set.of("BP"), 2, "custom", "configured model", "local policy", true);
            assertThat(skipped.skippedPublishedPairs()).isEqualTo(2);
            assertThat(skipped.totalPairs()).isZero();
            assertThat(skipped.status()).isEqualTo("COMPLETE");
            assertThat(skipped.logicalRequests()).isZero();
            assertThat(store.claim(skipped.id(), roots, 2)).isEmpty();
            assertThat(store.create(roots, Set.of("BP"), 2, "custom", "configured model", "local policy", true))
                    .isEqualTo(skipped);
            var preparation = store.create(roots, Set.of("BP"), 2, "custom", "configured model", "local policy");
            assertThat(preparation.id()).isNotEqualTo(skipped.id());
            assertThat(preparation.skippedPublishedPairs()).isZero();
            var legacy = (tools.jackson.databind.node.ObjectNode) json.valueToTree(preparation);
            legacy.remove("skippedPublishedPairs");
            legacy.remove("skippedInsufficientPairs");
            assertThat(json.treeToValue(legacy, CatalogueRelationPreparationStore.Preparation.class)).isEqualTo(preparation);
            assertThat(store.readCurrent(roots).orElseThrow().hypotheses()).containsExactlyElementsOf(edges);
            var batch = store.claim(preparation.id(), roots, 1).orElseThrow();
            var pair = batch.pairs().getFirst();
            var matching = edges.stream().filter(h -> h.targetCode().equals(pair.targetCode())).findFirst().orElseThrow();
            var other = edges.stream().filter(h -> !h.equals(matching)).findFirst().orElseThrow();
            store.checkpoint(preparation.id(), batch.token(), roots, List.of(new Decision(pair.sourceCode(), pair.targetCode(),
                    "SUPPORTED", "PRODUCES", matching.evidence(), List.of("local condition"), "local rationale")));

            var mixed = store.readCurrent(roots, Set.of("BP-1")).orElseThrow();
            assertThat(mixed.hypotheses()).hasSize(2).contains(other).doesNotContain(matching);
            var local = mixed.hypotheses().getFirst();
            assertThat(local.preparationId()).isEqualTo(preparation.id());
            assertThat(local.conditions()).containsExactly("local condition");
            assertThat(store.find(local.preparationId(), roots, local.id())).contains(local);
            assertThat(store.find(packageId, roots, local.id())).isEmpty();
            assertThat(store.find(local.preparationId(), roots, other.id())).isEmpty();
            assertThat(store.find(other.preparationId(), roots, other.id())).contains(other);
            assertThat(store.readGraph(local.preparationId(), roots).orElseThrow().hypotheses()).containsExactly(local);
            var frozen = new PreparedRelationGraph.Focus(mixed.preparationId(), mixed.catalogueRevision(), mixed.complete(), mixed.hypotheses());
            var payload = json.writeValueAsBytes(frozen);
            assertThat(json.writeValueAsString(local)).doesNotContain("\"english\"");

            var pending = store.claim(preparation.id(), roots, 1).orElseThrow();
            store.checkpoint(preparation.id(), pending.token(), roots, List.of(new Decision(other.sourceCode(), other.targetCode(),
                    "UNSUPPORTED", null, other.evidence(), List.of(), "local review rejected the pair")));
            assertThat(store.readCurrent(roots).orElseThrow().hypotheses()).containsExactly(local);
            assertThat(store.find(packageId, roots, matching.id())).isEmpty();
            assertThat(store.find(packageId, roots, other.id())).isEmpty();
            assertThat(json.readValue(payload, PreparedRelationGraph.Focus.class)).isEqualTo(frozen);
            var differentModel = new Hypothesis(local.id(), local.sourceCode(), local.sourceUuid(), local.targetCode(), local.targetUuid(),
                    local.relationType(), local.evidence(), local.conditions(), local.rationale(), local.preparationId(), REVISION,
                    "other local model", local.policyFingerprint());
            assertThatThrownBy(() -> new PreparedRelationGraph.Focus(preparation.id(), REVISION, false, List.of(other, local, differentModel)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("incompatible");
        }
    }

    @Test void editorialReviewsSkipOnlyTheOptedInDirectionAndManualReviewRestoresTheWholePlan() throws Exception {
        var roots = BundledCatalogueRelationsTest.capture(true);
        var nodes = RelationCatalogue.nodes(roots);
        var reviewed = new CatalogueRelationPreparationStore.DirectedPair("BP-1016", "CR-1054");
        var reverse = new CatalogueRelationPreparationStore.DirectedPair("CR-1054", "BP-1016");
        assertThat(BundledCatalogueReview.read(nodes).orElseThrow().insufficient()).contains(reviewed).doesNotContain(reverse);
        var excluded = new CatalogueRelationCandidates.Pair(reviewed.source(), reviewed.target(), List.of("USES"), "accounting-service");
        var retained = new CatalogueRelationCandidates.Pair(reverse.source(), reverse.target(), List.of("SUPPORTS"), "service-accounting");
        var published = new CatalogueRelationCandidates.Pair("BP-1987", "IP-1959", List.of("PRODUCES"), "improvement-plan");
        var planner = mock(CatalogueRelationCandidates.class);
        when(planner.retrievalIdentity()).thenReturn("lexical");
        when(planner.select(eq(roots), anySet(), eq(2), eq("lexical"))).thenReturn(List.of(excluded, retained, published));
        var selectedRoots = Set.of("BP", "CR");
        try (var factory = factory("jdbc:hsqldb:mem:editorial-review-" + UUID.randomUUID(), "create-drop")) {
            var store = new CatalogueRelationPreparationStore(factory, new JpaTransactionManager(factory), new ObjectMapper(), planner);
            var filtered = store.create(roots, selectedRoots, 2, "custom", "model", "policy", true, true);
            assertThat(filtered.skippedPublishedPairs()).isOne();
            assertThat(filtered.skippedInsufficientPairs()).isOne();
            assertThat(filtered.totalPairs()).isOne();
            assertThat(filtered.logicalRequests()).isZero();
            assertThat(store.claim(filtered.id(), roots, 3).orElseThrow().pairs()).containsExactly(retained);

            var editorialOnly = store.create(roots, selectedRoots, 2, "custom", "model", "policy", false, true);
            assertThat(store.claim(editorialOnly.id(), roots, 3).orElseThrow().pairs()).containsExactly(retained, published);
            var previousApi = store.create(roots, selectedRoots, 2, "custom", "model", "policy", true);
            assertThat(previousApi.skippedInsufficientPairs()).isZero();
            assertThat(store.claim(previousApi.id(), roots, 3).orElseThrow().pairs()).containsExactly(excluded, retained);
            var full = store.create(roots, selectedRoots, 2, "custom", "model", "policy", false, false);
            assertThat(full).isEqualTo(store.create(roots, selectedRoots, 2, "custom", "model", "policy"));
            assertThat(store.claim(full.id(), roots, 3).orElseThrow().pairs()).containsExactly(excluded, retained, published);
        }
        // A missing reviewed endpoint invalidates the ledger before it can suppress a row.
        nodes.remove(reviewed.source());
        assertThat(BundledCatalogueReview.read(nodes)).isEmpty();
    }

    @Test void negativeLookupReadsOnlyTheTwoSeededPairsOutOfFourLocalDecisions() {
        var roots = roots(REVISION, "weather").stream().map(root -> {
            if (!root.rootCode().equals("BP")) return root;
            var nodes = new ArrayList<>(root.nodes());
            nodes.add(node("BP", "BP-2", "BP", "Second process", "weather data", "Wetter"));
            return new RootCatalogueSnapshot(root.schemaVersion(), root.source(), "BP", nodes, root.overlayMetadata(),
                    root.catalogueProvenance(), null, SPEC);
        }).toList();
        try (var bundle = mockStatic(BundledCatalogueRelations.class);
             var factory = factory("jdbc:hsqldb:mem:exact-pairs-" + UUID.randomUUID(), "create-drop")) {
            var store = new CatalogueRelationPreparationStore(factory, new JpaTransactionManager(factory),
                    new ObjectMapper(), new CatalogueRelationCandidates());
            var preparation = store.create(roots, Set.of("BP"), 2, "custom", "model", "policy");
            var batch = store.claim(preparation.id(), roots, 4).orElseThrow();
            assertThat(batch.pairs()).hasSize(4);
            var seeds = new ArrayList<Hypothesis>();
            var decisions = new ArrayList<Decision>();
            var nodes = RelationCatalogue.nodes(roots);
            for (var pair : batch.pairs()) {
                var source = nodes.get(pair.sourceCode());
                var target = nodes.get(pair.targetCode());
                var evidence = List.of(new Evidence(source.code(), "descriptionDe", "Wetter"),
                        new Evidence(target.code(), "descriptionDe", "Wetter"));
                decisions.add(new Decision(source.code(), target.code(), "UNSUPPORTED", null, evidence,
                        List.of(), "Weather alone does not establish production."));
                if (source.code().substring(3).equals(target.code().substring(3))) {
                    seeds.add(new Hypothesis(pair.fingerprint(), source.code(), source.uuid(), target.code(), target.uuid(),
                            "PRODUCES", evidence, List.of(), "Packaged fixture", "package", REVISION,
                            PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE, "package policy"));
                }
            }
            assertThat(seeds).hasSize(2);
            store.checkpoint(preparation.id(), batch.token(), roots, decisions);
            var packaged = new PreparedRelationGraph("package", REVISION, preparation.definitionFingerprint(),
                    PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE, "package policy", false, seeds);
            bundle.when(() -> BundledCatalogueRelations.read(roots, null, null)).thenReturn(Optional.of(packaged));
            var stats = factory.getStatistics();
            stats.setStatisticsEnabled(true);
            stats.clear();
            assertThat(store.readCurrent(roots).orElseThrow().hypotheses()).isEmpty();
            // No negative evidence blobs hydrated. Only the two requested directed tuples cross the SQL boundary.
            assertThat(stats.getEntityStatistics(CataloguePairRecord.class.getName()).getLoadCount()).isZero();
            assertThat(Arrays.stream(stats.getQueries()).filter(q -> q.contains("r.outcome is not null"))
                    .mapToLong(q -> stats.getQueryStatistics(q).getExecutionRowCount()).sum()).isEqualTo(2);
        }
    }

    @Test void expiredWorkerCannotPublishAfterRestartAndConcurrentClaim(@TempDir Path directory) throws Exception {
        String url = "jdbc:hsqldb:file:" + directory.resolve("prep") + ";shutdown=true;hsqldb.tx=mvcc";
        var roots = roots(REVISION, "weather");
        String id;
        CatalogueRelationPreparationStore.ClaimedBatch abandoned;
        try (var factory = factory(url, "create")) {
            var store = new CatalogueRelationPreparationStore(factory, new JpaTransactionManager(factory),
                    new ObjectMapper(), new CatalogueRelationCandidates());
            id = store.create(roots, Set.of("BP"), 1, "local", "model", "policy").id();
            abandoned = store.claim(id, roots, 1).orElseThrow();
        }
        try (var factory = factory(url, "validate"); var pool = Executors.newFixedThreadPool(2)) {
            var tx = new JpaTransactionManager(factory);
            var store = new CatalogueRelationPreparationStore(factory, tx, new ObjectMapper(), new CatalogueRelationCandidates());
            assertThat(store.claim(id, roots, 1)).isEmpty();
            var em = org.springframework.orm.jpa.SharedEntityManagerCreator.createSharedEntityManager(factory);
            new TransactionTemplate(tx).executeWithoutResult(status ->
                    em.createNativeQuery("update catalogue_rel_preparation set lease_until=0 where id=:id")
                            .setParameter("id", id).executeUpdate());
            var gate = new CyclicBarrier(2);
            Callable<Optional<CatalogueRelationPreparationStore.ClaimedBatch>> worker = () -> {
                gate.await(10, TimeUnit.SECONDS);
                return store.claim(id, roots, 1);
            };
            var results = new ArrayList<CatalogueRelationPreparationStore.ClaimedBatch>();
            for (var task : pool.invokeAll(List.of(worker,worker))) task.get().ifPresent(results::add);
            assertThat(results).hasSize(1);
            var replacement = results.getFirst();
            assertThat(replacement.pairs()).isEqualTo(abandoned.pairs());
            assertThat(replacement.token()).isNotEqualTo(abandoned.token());
            var pair = replacement.pairs().getFirst();
            var conflict = new Decision(pair.sourceCode(), pair.targetCode(), "SOURCE_CONFLICT", null, List.of(
                    new Evidence(pair.sourceCode(), "descriptionEn", "weather"),
                    new Evidence(pair.targetCode(), "descriptionDe", "Wetter")), List.of(), "Fixture source discrepancy");
            assertThatThrownBy(() -> store.checkpoint(id, abandoned.token(), roots, List.of(conflict)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("claim");
            assertThat(store.checkpoint(id, replacement.token(), roots, List.of(conflict)).logicalRequests()).isEqualTo(2);
            assertThat(store.outcomes(id, "SOURCE_CONFLICT", 0, 1)).containsExactly(conflict);
        }
    }

    private static org.hibernate.SessionFactory factory(String url, String ddl) {
        return new Configuration().setProperty("hibernate.connection.url", url).setProperty("hibernate.connection.username", "sa")
                .setProperty("hibernate.hbm2ddl.auto", ddl).addAnnotatedClass(CataloguePreparationRecord.class)
                .addAnnotatedClass(CataloguePairRecord.class).buildSessionFactory();
    }

    private static List<RootCatalogueSnapshot> roots(String revision, String text) {
        var none = new InputReference(Use.NOT_USED, null, 0);
        var generation = new Snapshot(revision, Instant.EPOCH, new InputReference(Use.APPLIED, "a".repeat(64), 15), none, none);
        return SPEC.roots().stream().map(root -> {
            String code = root.code();
            var nodes = new ArrayList<RootCatalogueSnapshot.Node>();
            nodes.add(node(code, code, null, code, "category", null));
            nodes.add(node(code, code+"-1", code, code+" one", text + (code.equals("BP") ? " data collection" : " data"), "Wetter"));
            if (code.equals("IP")) nodes.add(node(code, "IP-2", code, "Bulletin", "weather", "Wetter"));
            return new RootCatalogueSnapshot(3, new CatalogueSourceIdentity("fixture", null, "catalogue", revision), code, nodes,
                    new OverlayMetadata(false, null, null, null, null, 0), generation, null, SPEC);
        }).toList();
    }

    private static RootCatalogueSnapshot.Node node(String root, String code, String parent, String name, String en, String de) {
        return new RootCatalogueSnapshot.Node(null, code, UUID.nameUUIDFromBytes(code.getBytes()).toString(), name, null,
                en, de, parent, root, parent == null ? 0 : 1, null, null, null, null, null, null,
                new NodeMetadata("CATEGORY", List.of(), 1, false, null), false);
    }
}
