package com.taxonomy.analysis.catalogue;

import com.sun.net.httpserver.HttpServer;
import com.taxonomy.analysis.service.AiPromptBudgetPolicy;
import com.taxonomy.analysis.service.AiTargetCatalogService;
import com.taxonomy.analysis.service.LlmGatewayRegistry;
import com.taxonomy.analysis.service.LlmProvider;
import com.taxonomy.analysis.service.LlmProviderConfig;
import com.taxonomy.analysis.service.LlmResponseParser;
import com.taxonomy.analysis.service.LlmService;
import com.taxonomy.analysis.service.OpenAiCompatibleGateway;
import com.taxonomy.catalog.relations.CataloguePairRecord;
import com.taxonomy.catalog.relations.CataloguePreparationRecord;
import com.taxonomy.catalog.relations.CatalogueRelationCandidates;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore.Decision;
import com.taxonomy.dto.PreparedRelationGraph.Evidence;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/** Uses a local Chat Completions HTTP server and a durable HSQL store; model output is a fixture. */
class CatalogueRelationPreparationHttpTest {
    private static final String ROUTE = "/api/admin/catalogue-relations/preparations";
    private static final String LEGACY_EVIDENCE_POLICY = "b951e8e1a2503409b52cb75e34710ec5ba3b3c040e14a32b5bc9d0fe407954e7";
    private static final String START = """
            {"sourceRoots":["UA"],"perSource":1,"provider":"CUSTOM_OPENAI"}
            """;
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void olderHttpBodiesKeepReviewedPairsAndOnlyAnExplicitFlagSkipsThem() throws Exception {
        var useCase = mock(PrepareCatalogueRelationsUseCase.class);
        var mvc = standaloneSetup(new CatalogueRelationPreparationApiController(useCase)).build();
        mvc.perform(post(ROUTE).contentType("application/json").content(START)).andExpect(status().isOk());
        verify(useCase).start(Set.of("UA"), 1, "CUSTOM_OPENAI", false, false);
        mvc.perform(post(ROUTE).contentType("application/json").content("""
                {"skipPublished":true}
                """)).andExpect(status().isOk());
        verify(useCase).start(null, null, null, true, false);
        mvc.perform(post(ROUTE).contentType("application/json").content("""
                {"skipInsufficientEvidence":true}
                """)).andExpect(status().isOk());
        verify(useCase).start(null, null, null, false, true);
    }

    @Test
    void failedHttpResponseResumesAndAnUnchangedPairReusesItsEvidenceAcrossRevisions() throws Exception {
        var requests = new CopyOnWriteArrayList<JsonNode>();
        var nextReply = new AtomicReference<>(CatalogueRelationProtocolTest.VALID + "{}");
        var roots = new AtomicReference<>(CatalogueRelationProtocolTest.snapshots(CatalogueRelationProtocolTest.REVISION));
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.add(json.readTree(exchange.getRequestBody().readAllBytes()));
                byte[] reply = json.writeValueAsBytes(Map.of("choices", List.of(Map.of("finish_reason", "stop",
                        "message", Map.of("content", nextReply.get())))));
                exchange.sendResponseHeaders(200, reply.length);
                exchange.getResponseBody().write(reply);
            }
        });
        server.start();
        try (var factory = database()) {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions";
            var config = new LlmProviderConfig(null);
            ReflectionTestUtils.setField(config, "customLlmUrl", url);
            ReflectionTestUtils.setField(config, "customLlmModel", "audit-fixture");
            var gateway = new OpenAiCompatibleGateway(LlmProvider.CUSTOM_OPENAI, url, "audit-fixture", 0,
                    new RestTemplate(), json, new LlmResponseParser(json), (key, fallback) -> 0, null, null);
            var registry = mock(LlmGatewayRegistry.class);
            when(registry.getGatewayById(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(gateway);
            var llm = new LlmService(config, registry, json, null, null, null, null);
            var snapshots = mock(CatalogueSnapshotService.class);
            when(snapshots.captureCatalogueOnly()).thenAnswer(ignored -> roots.get());
            var first = controller(factory, snapshots, llm, config);
            first.perform(get(ROUTE)).andExpect(status().isNoContent());

            var pending = start(first);
            String id = pending.path("id").stringValue();
            assertThat(pending.path("totalPairs").intValue()).isOne();
            assertThat(requests).isEmpty();
            var failed = advance(first, id);
            assertThat(failed.path("status").stringValue()).isEqualTo("FAILED");
            assertThat(failed.path("lastError").stringValue()).isEqualTo("INVALID_PROVIDER_RESPONSE");
            assertThat(failed.path("completedPairs").intValue()).isZero();
            assertThat(failed.path("logicalRequests").intValue()).isOne();

            var restarted = controller(factory, snapshots, llm, config);
            ReflectionTestUtils.setField(config, "customLlmModel", "changed-provider-model");
            restarted.perform(post(ROUTE + "/{id}/advance", id)).andExpect(status().isConflict());
            assertThat(requests).hasSize(1);
            ReflectionTestUtils.setField(config, "customLlmModel", "audit-fixture");
            assertThat(body(restarted.perform(get(ROUTE)).andExpect(status().isOk()).andReturn().getResponse()
                    .getContentAsString(StandardCharsets.UTF_8)).path("id").stringValue()).isEqualTo(id);
            nextReply.set(CatalogueRelationProtocolTest.VALID);
            var completed = advance(restarted, id);
            assertThat(completed.path("status").stringValue()).isEqualTo("COMPLETE");
            assertThat(completed.path("outcomeCounts").path("SUPPORTED").intValue()).isOne();
            assertThat(completed.path("logicalRequests").intValue()).isEqualTo(2);
            assertThat(advance(restarted, id)).isEqualTo(completed);

            var newRevision = UUID.randomUUID().toString();
            roots.set(CatalogueRelationProtocolTest.snapshots(newRevision));
            var reused = start(restarted);
            assertThat(reused.path("id").stringValue()).isNotEqualTo(id);
            assertThat(reused.path("catalogueRevision").stringValue()).isEqualTo(newRevision);
            assertThat(reused.path("status").stringValue()).isEqualTo("COMPLETE");
            assertThat(reused.path("reusedPairs").intValue()).isOne();
            assertThat(reused.path("logicalRequests").intValue()).isZero();
            assertThat(advance(restarted, reused.path("id").stringValue())).isEqualTo(reused);
            assertThat(requests).hasSize(2);

            var wire = requests.getFirst();
            assertThat(wire.path("model").stringValue()).isEqualTo("audit-fixture");
            assertThat(wire.path("max_tokens").intValue()).isEqualTo(768);
            var schema = wire.path("response_format").path("json_schema");
            assertThat(schema.path("strict").booleanValue()).isTrue();
            assertThat(schema.path("name").stringValue()).isEqualTo("prepared_catalogue_relations_v2");
            assertThat(wire.path("messages").path(0).path("content").stringValue())
                    .contains("queries the audit log", "stellt Audit-Protokolle bereit")
                    .doesNotContain("tenant-secret", "branch-secret", "commit-secret");
            var store = store(factory);
            assertThat(store.readGraph(reused.path("id").stringValue(), roots.get()).orElseThrow().hypotheses())
                    .singleElement().satisfies(hypothesis -> {
                        assertThat(hypothesis.conditions()).containsExactly("Only when audit logging is enabled");
                        assertThat(hypothesis.evidence()).hasSize(2);
                    });

            var changed = CatalogueRelationProtocolTest.snapshots(UUID.randomUUID().toString(),
                    "queries the audit log in verification mode");
            roots.set(changed);
            seedLegacyUnsupportedDecision(factory, store, changed, reused.path("modelFingerprint").stringValue());
            var currentPolicy = start(restarted);
            assertThat(currentPolicy.path("policyFingerprint").stringValue()).isNotEqualTo(LEGACY_EVIDENCE_POLICY);
            assertThat(currentPolicy.path("status").stringValue()).isEqualTo("READY");
            assertThat(currentPolicy.path("reusedPairs").intValue()).isZero();
            assertThat(requests).hasSize(2);

            ReflectionTestUtils.setField(config, "customLlmContextWindowTokens", 4097);
            var exceedsBudget = start(restarted);
            String oversizedPreparation = exceedsBudget.path("id").stringValue();
            var response = restarted.perform(post(ROUTE + "/{id}/advance", oversizedPreparation))
                    .andExpect(status().is(422)).andReturn().getResponse();
            assertThat(body(response.getContentAsString(StandardCharsets.UTF_8)).path("code").stringValue())
                    .isEqualTo("CATALOGUE_PAIR_PROMPT_TOO_LARGE");
            assertThat(store.read(oversizedPreparation).logicalRequests()).isZero();
            assertThat(requests).hasSize(2);
        } finally {
            server.stop(0);
        }
    }

    private void seedLegacyUnsupportedDecision(SessionFactory factory, CatalogueRelationPreparationStore store,
                                               List<RootCatalogueSnapshot> captured, String modelFingerprint) {
        var legacy = store.create(captured, Set.of("UA"), 1, "CUSTOM_OPENAI", modelFingerprint, LEGACY_EVIDENCE_POLICY);
        var batch = store.claim(legacy.id(), captured, 1).orElseThrow();
        var grounded = new Decision("UA-1", "CR-1", "UNSUPPORTED", null, List.of(
                new Evidence("UA-1", "descriptionEn", "queries the audit log"),
                new Evidence("CR-1", "descriptionDe", "stellt Audit-Protokolle bereit")), List.of(), "Legacy decision");
        assertThat(store.checkpoint(legacy.id(), batch.token(), captured, List.of(grounded)).status()).isEqualTo("COMPLETE");
        // Version 1 allowed a completed UNSUPPORTED decision with evidence from just one endpoint.
        var weakDecision = new Decision("UA-1", "CR-1", grounded.outcome(), null,
                grounded.evidence().subList(0, 1), List.of(), grounded.rationale());
        factory.inTransaction(session -> assertThat(session.createNativeMutationQuery("""
                update catalogue_rel_pair set decision_payload=:legacy where preparation_id=:id
                """).setParameter("legacy", json.writeValueAsBytes(weakDecision)).setParameter("id", legacy.id())
                .executeUpdate()).isOne());
    }

    private JsonNode start(MockMvc mvc) throws Exception {
        return body(mvc.perform(post(ROUTE).contentType("application/json").content(START))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode advance(MockMvc mvc, String id) throws Exception {
        return body(mvc.perform(post(ROUTE + "/{id}/advance", id)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode body(String body) { return json.readTree(body); }

    private SessionFactory database() {
        return new Configuration().setProperty("hibernate.connection.url", "jdbc:hsqldb:mem:catalogue-http-" + UUID.randomUUID())
                .setProperty("hibernate.connection.username", "sa").setProperty("hibernate.hbm2ddl.auto", "create-drop")
                .addAnnotatedClass(CataloguePreparationRecord.class).addAnnotatedClass(CataloguePairRecord.class).buildSessionFactory();
    }

    private CatalogueRelationPreparationStore store(SessionFactory factory) {
        return new CatalogueRelationPreparationStore(factory, new JpaTransactionManager(factory), json, new CatalogueRelationCandidates());
    }

    private MockMvc controller(SessionFactory factory, CatalogueSnapshotService snapshots, LlmService llm, LlmProviderConfig config) {
        var targets = new AiTargetCatalogService(config);
        var useCase = new PrepareCatalogueRelationsUseCase(snapshots, store(factory), new CatalogueRelationProtocol(json),
                llm, config, targets, new AiPromptBudgetPolicy(targets));
        return standaloneSetup(new CatalogueRelationPreparationApiController(useCase)).build();
    }
}
