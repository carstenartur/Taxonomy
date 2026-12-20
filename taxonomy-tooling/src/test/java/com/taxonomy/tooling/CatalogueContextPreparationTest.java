package com.taxonomy.tooling;

import static com.taxonomy.tooling.CatalogueOverlayProposalGenerator.sha256;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CatalogueContextPreparationTest {
    private static final String WORKBOOK = "C3_Taxonomy_Catalogue_25AUG2025.xlsx";
    private static final String PACK = "catalogue-search-context-v1.json";
    private static final String QUOTE = "share messages immediately";
    private static final String DRAFT = """
            {"code":"UA-1","quote":"share messages immediately",
             "english":{"aliases":["chat"],"usage":["chat online"],"distinction":"Live text messages"},
             "german":{"aliases":["Sofortnachrichten"],"usage":["Nachrichten austauschen"],"distinction":"Textnachrichten in Echtzeit"},
             "exclusions":["without chat","kein Chat"]}""";
    @TempDir Path temp;
    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private Map<String, String> env = Map.of();
    private Path work;

    @BeforeEach void createFixture() throws Exception {
        work = temp.resolve("batch");
        Path english = temp.resolve(WORKBOOK);
        Path bilingual = temp.resolve("bilingual").resolve(WORKBOOK);
        for (Path destination : List.of(english, bilingual)) {
            String description = "Users " + QUOTE + (destination.equals(english) ? "." : ". Deutsche Ausgabe.");
            CatalogueOverlayProposalGeneratorTest.writeWorkbook(destination, List.of(
                    List.of("UA-1", "00000000-0000-4000-8000-000000000001", "Messaging", description,
                            "UA", "", "", "omitted publication field", "", "", "approved", ""),
                    List.of("UA-2", "00000000-0000-4000-8000-000000000002", "Transfer", "Transfer documents.",
                            "UA", "", "", "", "", "", "approved", "")));
        }
        Files.writeString(temp.resolve(PACK), FlatJson.pretty(Map.of("source", "test",
                "workbookSha256", List.of(sha256(english), sha256(bilingual)), "entries", List.of())), UTF_8);
    }

    @Test void verifiesShippedContextAgainstBothWorkbookEditions() {
        var path = Path.of("..", "taxonomy-knowledge", "src", "main", "resources", "data").toAbsolutePath();
        assertThat(run("check", path.toString())).isZero();
        assertThat(output.toString(UTF_8)).contains("against both workbooks");
    }

    @Test void reviewHintsAreOptionalBilingualAndDistinctFromAssertionsAndExclusions() throws Exception {
        var entry = FlatJson.parseUtf8Object(DRAFT.getBytes(UTF_8));
        entry.remove("quote");
        entry.put("uuid", "00000000-0000-4000-8000-000000000001");
        entry.put("title", "Messaging");
        var pack = FlatJson.parseUtf8Object(Files.readAllBytes(temp.resolve(PACK)));
        pack.put("entries", List.of(entry));
        entry.put("reviewHints", Map.of("english", List.of("team discussion"), "german", List.of("Teambesprechung")));
        Files.writeString(temp.resolve(PACK), FlatJson.pretty(pack), UTF_8);
        assertThat(run("check", ".")).as("valid bilingual hint").isZero();
        for (var hints : List.of(Map.of("english", List.of("team discussion")),
                Map.of("english", List.of("Chat"), "german", List.of("Teambesprechung")),
                Map.of("english", List.of("discussion"), "german", List.of("kein Chat")))) {
            entry.put("reviewHints", hints);
            Files.writeString(temp.resolve(PACK), FlatJson.pretty(pack), UTF_8);
            assertThat(run("check", ".")).as(hints.toString()).isOne();
        }
    }

    @Test void stagesOnlyApprovedBytesWithAnIndependentReviewLedger() throws Exception {
        String original = Files.readString(temp.resolve(PACK));
        assertThat(run("plan", ".", "batch", "fixture", "UA-1,UA-2")).isZero();
        Path reply = work.resolve("UA-1.response.json");
        String completion = completion(DRAFT);
        Files.writeString(reply, completion, UTF_8);
        assertThat(run("review", ".", "batch")).isZero();
        String review = output.toString(UTF_8);
        assertThat(review).contains(QUOTE, "UA-2\tPENDING");
        String approval = "UA-1\t" + review.split("\t")[1] + "\tReviewer\n";
        assertThat(run("stage", ".", "batch")).isOne();
        Files.writeString(work.resolve("approved.tsv"), approval, UTF_8);
        Files.writeString(reply, completion.replace("online", "today"), UTF_8);
        assertThat(run("stage", ".", "batch")).isOne();
        Path staged = work.resolve("staged-" + PACK);
        assertThat(staged).doesNotExist();
        Files.writeString(reply, completion, UTF_8);
        assertThat(run("stage", ".", "batch")).isZero();
        assertThat(Files.readString(staged)).contains("UA-1", "Messaging", "Sofortnachrichten", "kein Chat")
                .doesNotContain("UA-2", "quote", "Reviewer");
        assertThat(Files.readString(work.resolve("editorial-review.json"))).contains(sha256(staged), sha256(reply), QUOTE, "Reviewer");
        assertThat(Files.readString(temp.resolve(PACK))).isEqualTo(original);
    }

    @Test void rejectsFabricatedEvidenceIdentityDriftAmbiguousOutputAndIncompleteResponses() throws Exception {
        assertThat(run("plan", ".", "batch", "fixture", "UA-1,UA-1")).isOne();
        assertThat(run("plan", ".", "batch", "fixture", "UA-1")).isZero();
        String valid = completion(DRAFT);
        for (String invalid : List.of(valid.replace(QUOTE, "unsupported source"),
                valid.replace("UA-1", "UA-2"), valid.replace("fixture", "other-model"),
                valid.replace("stop", "length"), valid.replace("kein Chat", "Chat"),
                valid.replace("kein Chat", "Chat-online"), valid.replace("kein Chat", "... Chat"),
                valid.replace("Sofortnachrichten", "<img>"), valid.replace("exclusions", "unknown"))) {
            Files.writeString(work.resolve("UA-1.response.json"), invalid, UTF_8);
            assertThat(run("review", ".", "batch")).isOne();
            assertThat(output.toString(UTF_8)).contains("UA-1\tINVALID");
        }
        Files.writeString(work.resolve("UA-1.request.json"), "{\"extra\":\"unreviewed\"}", UTF_8);
        assertThat(run("review", ".", "batch")).isOne();
        assertThat(output.toString(UTF_8)).contains("Request has changed");
        Files.copy(temp.resolve(WORKBOOK), temp.resolve("bilingual").resolve(WORKBOOK), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        assertThat(run("check", ".")).isOne();
    }

    @Test void refusesImplicitOrInsecureEndpoints() {
        assertThat(run("plan", ".", "batch", "fixture", "UA-1")).isZero();
        assertThat(run("generate", ".", "batch", "1")).isOne();
        env = Map.of("TAXONOMY_CONTEXT_COMPLETIONS_URL", "http://example.invalid/v1/chat/completions");
        assertThat(run("generate", ".", "batch", "1")).isOne();
        assertThat(output.toString(UTF_8)).contains("HTTPS");
        assertThat(work.resolve("UA-1.response.json")).doesNotExist();
    }

    @Test void boundsExplicitModelCallsAndResumesWithoutResendingCompletedNodes() throws Exception {
        var requests = new ConcurrentLinkedQueue<String>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 2);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.add(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
                byte[] body = completion(DRAFT).getBytes(UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            env = Map.of("TAXONOMY_CONTEXT_COMPLETIONS_URL", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions");
            assertThat(run("plan", ".", "batch", "fixture", "UA-1,UA-2")).isZero();
            assertThat(run("generate", ".", "batch", "17")).isOne();
            assertThat(requests).isEmpty();
            assertThat(run("generate", ".", "batch", "1")).isZero();
            assertThat(requests).hasSize(1);
            assertThat(run("generate", ".", "batch", "1")).isZero();
            assertThat(run("generate", ".", "batch", "1")).isZero();
            assertThat(new ArrayList<>(requests)).containsExactly(Files.readString(work.resolve("UA-1.request.json")),
                    Files.readString(work.resolve("UA-2.request.json")));
            assertThat(requests).allSatisfy(request -> assertThat(request).contains("\"max_tokens\": 768")
                    .doesNotContain("omitted publication field"));
            assertThat(work.resolve("staged-" + PACK)).doesNotExist();
        } finally {
            server.stop(0);
        }
    }

    private static String completion(String draft) {
        return FlatJson.pretty(Map.of("model", "fixture", "choices", List.of(Map.of("finish_reason", "stop",
                "message", Map.of("role", "assistant", "content", draft)))));
    }

    private int run(String... args) {
        output.reset();
        try (var stream = new PrintStream(output, true, UTF_8)) {
            var command = new ArrayList<>(List.of(args));
            command.addFirst("prepare-catalogue-context");
            return TaxonomyTooling.run(command.toArray(String[]::new), env, temp, stream, stream);
        }
    }
}
