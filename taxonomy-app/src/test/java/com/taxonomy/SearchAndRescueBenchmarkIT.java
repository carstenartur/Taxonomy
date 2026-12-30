package com.taxonomy;

import com.taxonomy.analysis.service.AnalysisMemoryGuard;
import com.taxonomy.analysis.service.AnalysisRunControl;
import com.taxonomy.analysis.service.AnalysisStoppedException;
import com.taxonomy.analysis.service.LlmTransportMeter;
import com.taxonomy.analysis.usecase.AnalyzeRequirementCommand;
import com.taxonomy.analysis.usecase.FunctionalDesignAnalysis;
import com.taxonomy.catalog.definition.BundledCatalogue;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reporting.api.document.ArchitectureInventory;
import com.taxonomy.reporting.render.document.ArchitectureInventoryTable;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * One fresh JVM per observation. Both revisions use lexical preview, the source-bound
 * functional proposal and the product spreadsheet renderer. No project is persisted.
 * The external driver owns resource limits and scoring. This test never reads the oracle.
 */
@Tag("real-llm")
@EnabledIfEnvironmentVariable(named = "SAR_MODEL_MODE", matches = "off|live")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "taxonomy.admin-password=" + ScenarioArchitectureAcceptanceTest.PASSWORD,
        "taxonomy.security.require-password-change=false", "taxonomy.analysis.transport.mode=local",
        "taxonomy.catalogue.resource=" + BundledCatalogue.BILINGUAL_RESOURCE,
        "embedding.enabled=false", "embedding.allow-download=false",
        "llm.mock=false", "llm.replay=false", "llm.record=false", "custom.llm.api.key=",
        "custom.llm.structured-output-enabled=true", "taxonomy.llm.timeout-seconds=300"})
class SearchAndRescueBenchmarkIT {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort int port;
    @Autowired FunctionalDesignAnalysis functional;

    private static boolean live() {
        return "live".equals(System.getenv("SAR_MODEL_MODE"));
    }

    private static String required(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing " + key);
        return value;
    }

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("llm.provider", () -> live() ? "CUSTOM_OPENAI" : "LOCAL_ONNX");
        if (!live()) return;
        // One disposable, local response per live arm. Never replay or upload prompt/response bodies.
        properties.add("llm.record", () -> "true");
        properties.add("llm.recordings.dir", () -> Path.of(required("SAR_INPUT")).resolveSibling("responses").toString());
        var endpoint = URI.create(required("CUSTOM_LLM_URL"));
        if (!"http".equals(endpoint.getScheme()) || endpoint.getPort() <= 0
                || !List.of("127.0.0.1", "localhost").contains(endpoint.getHost())
                || endpoint.getUserInfo() != null || endpoint.getQuery() != null || endpoint.getFragment() != null
                || !"/v1/chat/completions".equals(endpoint.getPath()))
            throw new IllegalArgumentException("Expected a loopback Chat Completions endpoint");
        properties.add("custom.llm.api.key", () -> "");
        properties.add("custom.llm.url", endpoint::toString);
        properties.add("custom.llm.model", () -> required("CUSTOM_LLM_MODEL"));
    }

    private static AnalysisRunControl observe(Map<String, Object> metadata, String original) {
        var guard = new AnalysisMemoryGuard(new AnalysisMemoryGuard.Policy(90, 98, 1048576L, 60000L, 600000L),
                AnalysisMemoryGuard::heapSample, System::currentTimeMillis);
        return AnalysisRunControl.worker(new AnalysisRunControl.Observer() {
            @Override public void phase(String phase, String node) { }
            @Override public long started(String provider, String node) { return 1; }
            @Override public void completed(long id, LlmCallDetail detail, long duration) {
                String error = detail.getError();
                metadata.put("validation", error == null ? "OK" : error.split(":", 2)[0]);
                metadata.put("stepDiagnostics", inspectSteps(original, detail.getRawResponse()));
            }
            @Override public void failed(long id, String failure, long duration) {
                metadata.put("failureClass", failure);
            }
            @Override public void stopped(AnalysisStoppedException.Reason reason) {
                metadata.put("stopped", reason.name());
            }
        }, () -> false, guard);
    }

    // Independent counts can overlap. Never rewrite a provider field or supply it to the scorer.
    private static Map<String, Integer> inspectSteps(String original, String response) {
        var counts = new LinkedHashMap<String, Integer>();
        var spans = FunctionalDesign.passages(original, java.util.Locale.GERMAN);
        var ids = new java.util.HashSet<String>();
        JsonNode answer;
        try {
            answer = JSON.readTree(response);
        } catch (RuntimeException invalid) {
            return Map.of("invalidJson", 1);
        }
        if (answer == null || !answer.path("steps").isArray()) return Map.of("missingSteps", 1);
        for (var entry : answer.path("steps")) {
            int index = entry.path("passage").asInt(0) - 1;
            if (index < 0 || index >= spans.size()) {
                counts.merge("invalidPassage", 1, Integer::sum);
                continue;
            }
            String span = spans.get(index).exactText();
            String id = entry.path("id").asString("").strip();
            if (!id.matches("S[1-9][0-9]*")) counts.merge("invalidId", 1, Integer::sum);
            if (!ids.add(id)) counts.merge("duplicateId", 1, Integer::sum);
            if (entry.path("action").asString("").isBlank()) counts.merge("blankAction", 1, Integer::sum);
            try {
                com.taxonomy.dto.RequirementDuty.Kind.valueOf(entry.path("kind").asString("").strip());
            } catch (IllegalArgumentException unknown) {
                counts.merge("invalidKind", 1, Integer::sum);
            }
            for (String key : List.of("actor", "object", "condition")) {
                if (!span.contains(entry.path(key).asString("").strip())) counts.merge("unanchored_" + key, 1, Integer::sum);
            }
        }
        return counts;
    }

    @Test
    void collectOneFunctionalProposalAndItsExport() throws Exception {
        String original = Files.readString(Path.of(required("SAR_INPUT")));
        assertThat(original).isNotBlank();
        Path out = Files.createDirectories(Path.of(required("SAR_OUTPUT")));
        try (var files = Files.list(out)) { assertThat(files.toList()).isEmpty(); }
        int callLimit = live() ? Integer.parseInt(System.getenv().getOrDefault("SAR_CALL_LIMIT", "1")) : 0;
        long tokenLimit = live() ? Long.parseLong(System.getenv().getOrDefault("SAR_TOKEN_LIMIT", "8192")) : 0;

        var preview = preview(original, out);
        var result = new AnalysisResult();
        result.setAnalysisLanguage(AnalysisLanguage.GERMAN);
        if (preview.hasNonNull("functionalPreview")) {
            var seed = JSON.treeToValue(preview.get("functionalPreview"), FunctionalDesign.class);
            assertThat(seed.matches(original)).isTrue();
            result.setFunctionalDesign(seed);
        }
        var command = new AnalyzeRequirementCommand(original, true, 50, live() ? "CUSTOM_OPENAI" : null, "admin", null)
                .withAnalysisLanguage(AnalysisLanguage.GERMAN);
        var calls = new ArrayList<LlmTransportMeter.Observation>();
        var diagnostics = new LinkedHashMap<String,Object>();
        diagnostics.put("seedSteps", result.getFunctionalDesign() == null ? 0 : result.getFunctionalDesign().steps().size());
        try (var control = observe(diagnostics, original);
             var observer = LlmTransportMeter.open(calls::add);
             var allowance = LlmTransportMeter.limitInferenceCalls(callLimit)) {
            if (live()) {
                functional.complete(command, result);
                var draft = result.getFunctionalDesign();
                diagnostics.put("stepsAfterCompletion", draft.steps().size());
                diagnostics.put("modelSteps", draft.steps().stream().filter(s -> s.derivation() != null
                        && "MODEL".equals(s.derivation().key())).count());
                diagnostics.put("transfersAfterCompletion", draft.transfers().size());
                diagnostics.put("openQuestions", draft.gaps().size());
                diagnostics.put("unassessedBeforeRetention", draft.unassessedSources().size());
            }
            result.freezeRequirementEvidence(original);
            functional.retain(command, result);
        }
        Files.write(out.resolve("usage.json"), JSON.writeValueAsBytes(calls), CREATE_NEW);
        assertThat(calls.isEmpty()).as("Live runs require fresh provider responses").isEqualTo(!live());
        long tokens = 0;
        for (var call : calls) {
            assertThat(call.provider()).isEqualTo("CUSTOM_OPENAI");
            assertThat(call.source()).isEqualTo(LlmTransportMeter.Source.HTTP);
            assertThat(call.outcome()).isEqualTo(LlmTransportMeter.Outcome.RESPONSE);
            assertThat(call.usage().invalid()).isFalse();
            assertThat(call.usage().totalTokens()).isNotNull().isPositive();
            tokens = Math.addExact(tokens, call.usage().totalTokens());
            diagnostics.put("promptTokens", call.usage().inputTokens());
            diagnostics.put("completionTokens", call.usage().outputTokens());
        }
        assertThat(tokens).isLessThanOrEqualTo(tokenLimit);

        Path captured = Files.write(out.resolve("analysis.json"), JSON.writeValueAsBytes(result), CREATE_NEW);
        var reopened = JSON.readValue(captured.toFile(), AnalysisResult.class);
        var design = reopened.getFunctionalDesign();
        assertThat(design.matches(original)).isTrue();
        var inventory = new ArchitectureInventory(new DiagramModel("Functional design", List.of(), List.of(), null),
                Map.of(), Map.of(), Map.of(), false, reopened.getRequirementEvidence(), original, design);
        var bytes = new ArchitectureInventoryTable(true).render(ReportRenderContext.ofPayload(inventory)).bytes();
        Path workbook = Files.write(out.resolve("inventory.xlsx"), bytes, CREATE_NEW);
        var graph = graph(original, design);
        diagnostics.put("retainedByOrigin", design.steps().stream().collect(java.util.stream.Collectors.groupingBy(
                step -> step.derivation() == null ? "UNKNOWN" : step.derivation().key(), java.util.stream.Collectors.counting())));
        var exported = readWorkbook(original, workbook);

        var sample = new LinkedHashMap<String,Object>();
        sample.put("scope", "LEXICAL_PREVIEW_AND_FUNCTIONAL_PROPOSAL");
        sample.put("method", preview.required("method").asString());
        sample.put("catalogueRevision", preview.required("catalogueRevision").asString());
        try (var source = SearchAndRescueBenchmarkIT.class.getResourceAsStream("/" + BundledCatalogue.BILINGUAL_PATH)) {
            sample.put("catalogueSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.readAllBytes())));
        }
        sample.put("sourceSha256", design.sourceSha256());
        sample.put("previewNodes", preview.required("nodes").size());
        sample.put("previewRelationships", preview.required("relationships").size());
        sample.put("status", design.status());
        sample.put("unassessedPassages", design.unassessedSources().size());
        sample.put("model", live() ? required("CUSTOM_LLM_MODEL") : null);
        sample.put("calls", calls.size());
        sample.put("tokens", tokens);
        sample.put("diagnostics", diagnostics);
        sample.put("retainedSteps", design.steps().size());
        sample.put("retainedTransfers", design.transfers().size());
        sample.put("graph", graph);
        sample.put("exportGraph", exported);
        sample.put("exportMatches", graph.equals(exported));
        Files.write(out.resolve("result.json"), JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(sample), CREATE_NEW);
        assertThat(exported).as("The reopened inventory must preserve the proposed graph").isEqualTo(graph);
    }

    private JsonNode preview(String original, Path out) throws Exception {
        var cookies = new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);
        var http = HttpClient.newBuilder().cookieHandler(cookies).connectTimeout(Duration.ofSeconds(10)).build();
        var session = new ScenarioHttpSession(http, cookies, JSON, "admin", ScenarioArchitectureAcceptanceTest.PASSWORD);
        var request = session.request(port, "POST", "/api/analysis/preview")
                .header("Content-Type", "application/json").header("Accept-Language", "de")
                .timeout(Duration.ofMinutes(2)).POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(
                        Map.of("businessText", original, "taxonomyRoots", List.of(), "architectureFragments", true)))).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        Files.write(out.resolve("preview.json"), response.body(), CREATE_NEW);
        assertThat(response.statusCode()).as("POST /api/analysis/preview").isEqualTo(200);
        var preview = JSON.readTree(response.body());
        assertThat(preview.required("method").asString()).isEqualTo("CATALOGUE_LEXICAL");
        return preview;
    }

    private record Node(String id, String type, String label, int line) {}
    private record Edge(String source, String type, String target, int line) {}
    private record Graph(List<Node> nodes, List<Edge> edges) {}

    /** Read explicit controls and scoped roles from emitted fields only. Neither ordering nor
     * transfers imply control. The same reader also compiles against the pre-sequence product. */
    private static final class Projection {
        private final Map<String, Node> nodes = new LinkedHashMap<>();
        private final List<Edge> edges = new ArrayList<>();
        private final String text;

        Projection(String text) { this.text = text; }

        int line(int start) {
            return 1 + (int) text.substring(0, start).chars().filter(c -> c == '\n').count();
        }

        void step(String id, String actor, String role, String action, int start, String origin, String follows) {
            int line = line(start);
            if (nodes.putIfAbsent(id, new Node(id, "activity", action, line)) != null)
                throw new IllegalArgumentException("Duplicate step " + id);
            String owner = "actor/" + actor;
            if (!actor.isBlank()) nodes.putIfAbsent(owner, new Node(owner, "node", actor, line));
            if (!role.isBlank()) {
                boolean held = "EXPLICIT".equals(origin) && !actor.isBlank();
                String key = "role/" + (held ? actor + "/" : "") + role;
                if (nodes.putIfAbsent(key, new Node(key, "role", role, line)) == null && held)
                    edges.add(new Edge(owner, "holds", key, line));
                if (held) owner = key;
            }
            if (!actor.isBlank()) edges.add(new Edge(owner, "performs", id, line));
            if (!follows.isBlank()) {
                assertThat(origin).isEqualTo("EXPLICIT");
                edges.add(new Edge(follows, "control", id, line));
            }
        }

        void transfer(String from, String to, int start) {
            if (nodes.containsKey(from) && nodes.containsKey(to))
                edges.add(new Edge(from, "dataTransfer", to, line(start)));
        }

        Graph finish() { return new Graph(List.copyOf(nodes.values()), List.copyOf(edges)); }
    }

    private static Graph graph(String original, FunctionalDesign design) {
        var projection = new Projection(original);
        for (var step : design.steps()) {
            if (step.kind().name().equals("FUNCTION") && step.condition().isBlank())
                projection.step(step.id(), step.actor(), step.role(), step.action(), step.source().start(),
                        step.derivation() == null ? "" : step.derivation().key(),
                        JSON.valueToTree(step).path("follows").asString(""));
        }
        for (var link : design.transfers()) projection.transfer(link.fromStep(), link.toStep(), link.source().start());
        return projection.finish();
    }

    /** Reopen the recipient file independently. The graph above is never a fallback for missing rows. */
    private static Graph readWorkbook(String original, Path path) throws Exception {
        var projection = new Projection(original);
        String digest = StableIdentityHash.sha256(original);
        try (var input = Files.newInputStream(path); var book = new XSSFWorkbook(input)) {
            var sheet = book.getSheet("Functional design");
            var header = sheet.getRow(0);
            var formatter = new org.apache.poi.ss.usermodel.DataFormatter(java.util.Locale.ROOT);
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                var row = sheet.getRow(i);
                var fields = new LinkedHashMap<String,String>();
                for (var key : header) {
                    var column = key.getStringCellValue();
                    if (column.equals("part") || column.equals("logical_row")) continue;
                    fields.put(column, formatter.formatCellValue(row.getCell(key.getColumnIndex())));
                }
                assertThat(fields.get("source_sha256")).isEqualTo(digest);
                String kind = fields.get("row_kind");
                if (!kind.equals("functional_step") && !kind.equals("functional_transfer")) continue;
                int start = Integer.parseInt(fields.get("start_utf16"));
                int end = Integer.parseInt(fields.get("end_utf16_exclusive"));
                assertThat(fields.get("source_quote")).isEqualTo(original.substring(start, end));
                if (kind.equals("functional_transfer")) {
                    projection.transfer(fields.get("from_step"), fields.get("to_step"), start);
                } else if (fields.get("kind").equals("FUNCTION") && fields.get("condition").isBlank()) {
                    projection.step(fields.get("id"), fields.get("actor"), fields.get("role"), fields.get("action"), start,
                            fields.get("proposal_origin"), fields.get("from_step"));
                }
            }
        }
        return projection.finish();
    }
}
