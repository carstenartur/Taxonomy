package com.taxonomy.composition.analysis;

import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.sun.net.httpserver.HttpServer;
import com.taxonomy.analysis.relations.*;
import com.taxonomy.analysis.service.*;
import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** The worker uses the real custom Chat Completions transport. The local provider validates the actual response_format. */
class PreparedRelationTransportSchemaTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ORIGINAL = "Prior consent has been granted. The process reads evidence.";
    private static final Node SOURCE = new Node("process", "BP", "Process", "reads", false);
    private static final Node RECORD = new Node("record", "IP", "Record", "consent", false);
    private static final Node OTHER = new Node("other", "IP", "Other record", "unrelated", false);
    private static final List<Node> NODES = List.of(SOURCE, RECORD, OTHER);

    @Test void validatesConditionedNavigationAndCompactVerificationAgainstTheirTransmittedSchemas() throws Exception {
        var schemaFailures = new CopyOnWriteArrayList<String>();
        var phases = new CopyOnWriteArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                var wire = JSON.readTree(exchange.getRequestBody().readAllBytes());
                var prompt = wire.path("messages").get(0).path("content").asString();
                var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
                var format = wire.at("/response_format/json_schema");
                var schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                        .getSchema(new ByteArrayInputStream(JSON.writeValueAsBytes(format.path("schema"))));
                var answer = JSON.writeValueAsString(answer(input));
                var failures = schema.validate(answer, InputFormat.JSON);
                var phase = format.path("name").asString() + "/" + input.path("type").asString("");
                phases.add(phase);
                if (!failures.isEmpty() || !format.path("strict").asBoolean()) {
                    schemaFailures.add(phase + " " + failures);
                    answer = "{}";
                }
                byte[] reply = JSON.writeValueAsBytes(Map.of("choices", List.of(Map.of("finish_reason", "stop",
                        "message", Map.of("content", answer)))));
                exchange.sendResponseHeaders(200, reply.length);
                exchange.getResponseBody().write(reply);
            }
        });
        server.start();
        try {
            var config = new LlmProviderConfig(null);
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions";
            ReflectionTestUtils.setField(config, "customLlmUrl", url);
            ReflectionTestUtils.setField(config, "customLlmModel", "strict-fixture");
            var gateway = new OpenAiCompatibleGateway(LlmProvider.CUSTOM_OPENAI, url, "strict-fixture", 0,
                    new RestTemplate(), JSON, new LlmResponseParser(JSON), (key, fallback) -> 0, null, null);
            var registry = mock(LlmGatewayRegistry.class);
            when(registry.getGatewayById(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(gateway);
            var llm = new LlmService(config, registry, JSON, null, null, null, null);
            var service = new RequirementRelationSearchService(null, new RelationCompatibilityMatrix(), llm, mock(AiPromptBudgetPolicy.class));
            try (var provider = config.withRequestProvider("CUSTOM_OPENAI")) {
                var focus = new PreparedRelationGraph.Focus("prep", "catalogue", true,
                        List.of(hypothesis(RECORD, List.of("requires prior consent")), hypothesis(OTHER, List.of())));
                var cohort = new CandidateCohort("catalogue", "CATALOGUE_LEXICAL", NODES.stream().map(Node::id).toList(), Set.of(), focus);
                var catalogue = new RequirementRelationSearch.InputCatalogue() {
                    public Node find(String code) { return NODES.stream().filter(n -> n.id().equals(code)).findFirst().orElse(null); }
                    public List<Node> roots() { return List.of(new Node("BP", "BP", "Processes", "", true),
                            new Node("IP", "IP", "Information", "", true)); }
                    public List<Node> children(Node ignored) { return List.of(); }
                };
                var plan = service.prepareCandidates("schema", ORIGINAL, cohort, Set.of("BP", "IP"), List.of("frozen"),
                        catalogue, true, null);
                plan = JSON.readValue(JSON.writeValueAsString(plan), RelationSearchDistribution.Plan.class);
                var effects = new ArrayList<RelationSearchDistribution.WorkResult>();
                for (var grants = RelationSearchDistribution.ready(plan, effects); !grants.isEmpty();
                     grants = RelationSearchDistribution.ready(plan, effects)) {
                    for (var work : grants) effects.add(service.evaluate(ORIGINAL, plan, work, catalogue));
                }
                assertThat(schemaFailures).isEmpty();
                assertThat(phases).contains("relation_sources/", "relation_navigate/CONSUMES", "relation_verify/CONSUMES",
                        "relation_navigate/PRODUCES");
                var report = RelationSearchDistribution.combine(plan, effects);
                assertThat(report.result().edges()).singleElement().satisfies(edge -> {
                    assertThat(edge.target()).isEqualTo(RECORD);
                    var origin = edge.evidence().preparedEvidence().getFirst();
                    assertThat(origin.hypothesis()).isEqualTo(focus.hypotheses().getFirst());
                    assertThat(origin.applicability().getFirst().requirementQuote()).isEqualTo("Prior consent has been granted");
                });
            }
        } finally { server.stop(0); }
    }

    @Test void incomingSchemaBindsOnlyTheCanonicalCounterpartAndRequiresEachConditionForAPositiveClaim() {
        var input = new LinkedHashMap<String, Object>();
        input.put("original", ORIGINAL);
        input.put("direction", "INCOMING");
        input.put("type", "CONSUMES");
        input.put("phase", "VERIFY");
        input.put("candidates", List.of(Map.of("id", SOURCE.id()), Map.of("id", OTHER.id())));
        input.put("preparedCatalogueHypotheses", List.of(Map.of("hypothesisId", "h", "sourceCode", SOURCE.id(),
                "targetCode", RECORD.id(), "conditions", List.of("requires consent", "requires an evidence input"))));
        var controls = RelationSearchProtocol.completionOptions("INPUT\n" + JSON.writeValueAsString(input), 512);
        var schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                .getSchema(new ByteArrayInputStream(JSON.writeValueAsBytes(controls.schema())));
        Map<String, Object> first = new LinkedHashMap<>(Map.of("targetId", SOURCE.id(), "outcome", "VERIFIED", "question", "",
                "rationale", "Supported"));
        var second = Map.of("targetId", OTHER.id(), "outcome", "REJECT", "question", "", "rationale", "Other record");
        var response = Map.of("decisions", List.of(first, second));
        assertThat(schema.validate(JSON.writeValueAsString(response), InputFormat.JSON)).isNotEmpty();
        var consent = Map.of("hypothesisId", "h", "conditionIndex", 0, "disposition", "SATISFIED",
                "requirementQuote", "Prior consent has been granted", "rationale", "Explicit");
        var review = new LinkedHashMap<String, Object>(consent);
        review.put("conditionIndex", 1);
        review.put("requirementQuote", "The process reads evidence.");
        first.put("applicability", List.of(consent, review));
        assertThat(schema.validate(JSON.writeValueAsString(response), InputFormat.JSON)).isEmpty();
        review.put("conditionIndex", 2);
        assertThat(schema.validate(JSON.writeValueAsString(response), InputFormat.JSON)).isNotEmpty();
        review.put("conditionIndex", 1);
        review.put("hypothesisId", "foreign");
        assertThat(schema.validate(JSON.writeValueAsString(response), InputFormat.JSON)).isNotEmpty();
        first.remove("applicability");
        first.put("outcome", "REJECT");
        assertThat(schema.validate(JSON.writeValueAsString(response), InputFormat.JSON)).isEmpty();

        input.remove("preparedCatalogueHypotheses");
        var legacy = RelationSearchProtocol.completionOptions("INPUT\n" + JSON.writeValueAsString(input), 512);
        var fields = JSON.valueToTree(legacy.schema()).at("/properties/decisions/items/properties");
        assertThat(fields.propertyNames()).containsExactlyInAnyOrder("targetId", "outcome", "rationale", "question");
        assertThat(JSON.valueToTree(legacy.schema()).at("/properties/decisions/items/additionalProperties").asBoolean()).isFalse();
    }

    private static PreparedRelationGraph.Hypothesis hypothesis(Node target, List<String> conditions) {
        return new PreparedRelationGraph.Hypothesis(target.id(), SOURCE.id(), null, target.id(), null, "CONSUMES",
                List.of(new PreparedRelationGraph.Evidence(SOURCE.id(), "descriptionEn", "reads"),
                        new PreparedRelationGraph.Evidence(target.id(), "descriptionEn", target.description())),
                conditions, "Uses input", "prep", "catalogue", PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE, "policy",
                null, List.of(new PreparedRelationGraph.Publication("guidance", "Case management", "2025", "https://example.org/manual",
                        "b".repeat(64), "§ 1")));
    }

    private static Map<String, Object> answer(JsonNode input) {
        var rows = new ArrayList<Map<String, Object>>();
        if (input.has("nodes")) {
            for (var node : input.path("nodes")) {
                String id = node.path("id").asString();
                boolean source = SOURCE.id().equals(id);
                rows.add(Map.of("nodeId", id, "outcome", source ? "EXPLICIT" : "REJECT", "rationale", "Assessed",
                        "question", "", "contributions", source ? List.of(Map.of("text", "read evidence",
                                "requirementQuote", ORIGINAL, "condition", "")) : List.of()));
            }
            return Map.of("selections", rows);
        }
        boolean verify = input.path("phase").asString().equals("VERIFY");
        for (var candidate : input.path("candidates")) {
            String id = candidate.path("id").asString();
            boolean positive = id.equals(RECORD.id()) && input.path("type").asString().equals("CONSUMES");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("targetId", id); row.put("outcome", positive ? (verify ? "VERIFIED" : "MATCH") : "REJECT");
            row.put("rationale", "Checked the requested input"); row.put("question", "");
            if (!verify) {
                row.put("contribution", positive ? "read the record" : ""); row.put("requirementQuote", positive ? ORIGINAL : "");
                row.put("necessity", positive ? "REQUIRED" : null); row.put("condition", ""); row.put("alternativeGroup", "");
            }
            if (positive) row.put("applicability", List.of(Map.of("hypothesisId", RECORD.id(), "conditionIndex", 0,
                    "disposition", "SATISFIED", "requirementQuote", "Prior consent has been granted", "rationale", "Consent is explicit")));
            rows.add(row);
        }
        return Map.of("decisions", rows);
    }
}
