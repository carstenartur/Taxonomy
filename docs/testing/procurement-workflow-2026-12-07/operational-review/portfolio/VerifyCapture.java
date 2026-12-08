import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipFile;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Offline verification of extracted native portfolio captures. Run with Java 25 and Jackson 3. */
class VerifyCapture {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String REPLAY = "exact-request-recorded-replay";
    private static final Pattern FILENAME = Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.json");

    private static void check(boolean condition, String description) {
        if (!condition) throw new IllegalStateException(description);
    }

    private static void equal(Object actual, Object expected, String description) {
        check(Objects.equals(actual, expected), description);
    }

    private static String sha(byte[] bytes) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static JsonNode read(Path file) throws IOException {
        return JSON.readTree(Files.readAllBytes(file));
    }

    private static String string(JsonNode node, String key) {
        return node.required(key).stringValue();
    }

    // Object member order is immaterial. Only a JSON Schema's textual 'required' array is a set.
    private static Object canonical(JsonNode node, boolean inFormat, boolean sortRequired) {
        if (node.isObject()) {
            var sorted = new TreeMap<String, Object>();
            for (var field : node.properties()) {
                String key = field.getKey();
                sorted.put(key, canonical(field.getValue(), inFormat, inFormat && key.equals("required")));
            }
            return sorted;
        }
        if (node.isArray()) {
            var values = new ArrayList<Object>();
            boolean textual = true;
            for (JsonNode item : node) {
                textual &= item.isString();
                values.add(canonical(item, inFormat, false));
            }
            if (sortRequired && textual) values.sort(Comparator.comparing(Object::toString));
            return values;
        }
        return node.isString() ? node.stringValue() : node;
    }

    private static byte[] canonicalRequest(JsonNode request) {
        var sorted = new TreeMap<String, Object>();
        for (var field : request.properties()) {
            sorted.put(field.getKey(), canonical(field.getValue(), field.getKey().equals("response_format"), false));
        }
        return JSON.writeValueAsBytes(sorted);
    }

    private static Set<String> names(Path directory) throws IOException {
        var names = new TreeSet<String>();
        try (var files = Files.list(directory)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                if (name.endsWith(".json")) {
                    check(Files.isRegularFile(file) && FILENAME.matcher(name).matches(), "Unexpected file: " + file);
                    names.add(name);
                }
            }
        }
        return names;
    }

    record Capture(Path root, Set<String> requests, Map<String, JsonNode> matches) {
        static Capture load(Path root) throws IOException {
            Path spool = root.resolve("spool");
            var requests = names(spool.resolve("requests"));
            for (String other : List.of("responses", "receipts", "delivered")) {
                equal(requests, names(spool.resolve(other)), "Missing or extra " + other + " in " + root);
            }
            var matches = new HashMap<String, JsonNode>();
            var priorNames = new HashSet<String>();
            Path index = root.resolve("matches.jsonl");
            if (Files.exists(index)) {
                for (String line : Files.readAllLines(index)) {
                    JsonNode pair = JSON.readTree(line);
                    String name = string(pair, "request");
                    String prior = string(pair, "originalRequest");
                    check(requests.contains(name) && FILENAME.matcher(prior).matches(), "Invalid replay mapping: " + name);
                    check(matches.put(name, pair) == null && priorNames.add(prior), "Repeated replay mapping: " + name);
                }
            }
            return new Capture(root, requests, matches);
        }

        Exchange exchange(String name) throws Exception {
            Path spool = root.resolve("spool");
            var receipt = read(spool.resolve("receipts").resolve(name));
            equal(string(receipt, "requestId") + ".json", name, "Receipt request ID: " + name);
            equal(string(receipt, "outcome"), "delivered", "Incomplete exchange: " + name);
            var request = checkedFile(spool, "requests", name, receipt, "requestSha256");
            var response = checkedFile(spool, "responses", name, receipt, "responseSha256");
            var delivered = checkedFile(spool, "delivered", name, receipt, "deliveredSha256");
            equal(string(response, "content"), string(delivered.at("/choices/0/message"), "content"), "Delivered content: " + name);
            equal(string(response, "responder"), string(receipt, "responder"), "Response attribution: " + name);
            return new Exchange(request, response, receipt);
        }

        private static JsonNode checkedFile(Path spool, String directory, String name, JsonNode receipt, String digest)
                throws Exception {
            Path file = spool.resolve(directory).resolve(name);
            byte[] bytes = Files.readAllBytes(file);
            equal(sha(bytes), string(receipt, digest), "Receipt checksum mismatch: " + file);
            return JSON.readTree(bytes);
        }
    }

    record Exchange(JsonNode request, JsonNode response, JsonNode receipt) {}

    // Earlier archives are ordered newest to oldest. A replay must terminate in an actual fresh receipt.
    static Exchange verifyChain(List<Capture> captures, int generation, String name) throws Exception {
        Capture current = captures.get(generation);
        Exchange now = current.exchange(name);
        JsonNode pair = current.matches().get(name);
        boolean replay = REPLAY.equals(string(now.receipt(), "responder"));
        equal(replay, pair != null, "Replay attribution or mapping missing: " + name);
        if (!replay) {
            equal(string(now.receipt(), "freshForRequestId") + ".json", name, "Fresh receipt request ID: " + name);
            equal(now.response().required("freshForRequestId"), now.receipt().required("freshForRequestId"),
                    "Fresh response request ID: " + name);
            return now;
        }
        check(!now.receipt().has("freshForRequestId") && !now.response().has("freshForRequestId"), "Replay marked fresh: " + name);
        String prior = string(pair, "originalRequest");
        int ancestor = generation + 1;
        while (ancestor < captures.size() && !captures.get(ancestor).requests().contains(prior)) ancestor++;
        check(ancestor < captures.size(), "Missing original exchange: " + prior);
        Exchange old = verifyChain(captures, ancestor, prior);
        equal(now.response().required("content"), old.response().required("content"), "Replay response mismatch: " + name);
        equal(string(pair, "currentRequestSha256"), string(now.receipt(), "requestSha256"), "Current raw request: " + name);
        equal(string(pair, "originalRequestSha256"), string(old.receipt(), "requestSha256"), "Original raw request: " + prior);
        byte[] normalized = canonicalRequest(now.request());
        check(Arrays.equals(normalized, canonicalRequest(old.request())), "Replay request mismatch: " + name);
        equal(sha(normalized), string(pair, "semanticRequestSha256"), "Canonical request checksum: " + name);
        return now;
    }

    static Map<String, String> verifyExports(Path directory, String snapshotId) throws Exception {
        var files = new TreeMap<String, String>();
        try (var entries = Files.list(directory)) {
            for (Path file : entries.toList()) files.put(file.getFileName().toString(), sha(Files.readAllBytes(file)));
        }
        equal(files.size(), 12, "Expected twelve report exports in " + directory);
        verifyZip(directory.resolve("architecture.archimate.zip"), "model.archimate.xml", "/xmlSha256", snapshotId);
        verifyZip(directory.resolve("architecture.visio.zip"), "diagram.vsdx", "/artifact/sha256", snapshotId);
        return files;
    }

    private static void verifyZip(Path file, String payload, String hashPointer, String snapshotId) throws Exception {
        try (var archive = new ZipFile(file.toFile())) {
            var digests = new HashMap<String, String>();
            JsonNode manifest = null;
            for (var entry : archive.stream().toList()) {
                if (entry.isDirectory()) continue;
                byte[] bytes;
                try (var stream = archive.getInputStream(entry)) { bytes = stream.readAllBytes(); }
                var crc = new CRC32();
                crc.update(bytes);
                equal(crc.getValue(), entry.getCrc(), "ZIP entry CRC: " + entry.getName());
                equal((long) bytes.length, entry.getSize(), "ZIP entry length: " + entry.getName());
                check(digests.put(entry.getName(), sha(bytes)) == null, "Duplicate ZIP member: " + entry.getName());
                if (entry.getName().equals("manifest.json")) manifest = JSON.readTree(bytes);
            }
            check(manifest != null, "Missing ZIP manifest: " + file);
            equal(digests.get(payload), manifest.requiredAt(hashPointer).stringValue(), "Manifest payload checksum: " + file);
            JsonNode authority = manifest.has("provenance") ? manifest.required("provenance") : manifest.requiredAt("/handoff/authority");
            equal(authority.requiredAt("/taxonomy.snapshotId/value").stringValue(), snapshotId, "Manifest snapshot: " + file);
        }
    }

    static Map<String, Object> inspect(List<Capture> captures, Path source) throws Exception {
        Capture current = captures.getFirst();
        var modes = new TreeMap<String, Integer>();
        var schemas = new TreeMap<String, Integer>();
        var fresh = new TreeMap<String, Integer>();
        for (String name : current.requests()) {
            Exchange exchange = verifyChain(captures, 0, name);
            String responder = string(exchange.receipt(), "responder");
            boolean replay = responder.equals(REPLAY);
            modes.merge(replay ? "replay" : "fresh", 1, Integer::sum);
            schemas.merge(exchange.request().requiredAt("/response_format/json_schema/name").stringValue(), 1, Integer::sum);
            if (!replay) fresh.merge(responder, 1, Integer::sum);
        }
        String sourceText = Files.readString(source);
        String sourceDigest = sha(Files.readAllBytes(source));
        Path version = current.root().resolve("PROC-001/V1");
        List<Path> slices;
        try (var files = Files.list(version)) {
            slices = files.filter(p -> p.getFileName().toString().matches("[0-9]+"))
                    .sorted(Comparator.comparingInt(p -> Integer.parseInt(p.getFileName().toString()))).toList();
        }
        check(!slices.isEmpty(), "No snapshot slices: " + version);
        var series = new ArrayList<Map<String, Object>>();
        JsonNode evidence = null;
        String id = null;
        for (Path slice : slices) {
            byte[] bytes = Files.readAllBytes(slice.resolve("snapshot.json"));
            var snapshot = JSON.readTree(bytes);
            var summary = snapshot.required("summary");
            var analysis = snapshot.required("analysis");
            evidence = analysis.required("requirementEvidence");
            id = string(summary, "id");
            equal(string(evidence, "sourceSha256"), sourceDigest, "Original source checksum: " + slice);
            equal(string(summary, "provider"), "CUSTOM_OPENAI", "Snapshot provider: " + id);
            equal(string(summary, "modelName"), "assistant-path-review", "Snapshot model: " + id);
            var steps = evidence.required("workflowSteps");
            check(steps.isArray(), "Invalid workflow steps: " + id);
            for (var step : steps) {
                var span = step.required("source");
                String quote = sourceText.substring(span.required("start").intValue(), span.required("end").intValue());
                equal(quote, string(span, "exactText"), "Source span: " + string(step, "role"));
            }
            series.add(Map.of("id", id, "status", string(summary, "status"), "sha256", sha(bytes),
                    "relationCalls", read(slice.resolve("observation.json")).required("relationCalls"),
                    "catalogueEdges", analysis.requiredAt("/architectureView/totalRelationships"), "workflowSteps", steps));
        }
        Path exports = version.resolve("exports");
        var report = read(exports.resolve("report.json"));
        equal(evidence, report.required("requirementEvidence"), "Final report workflow evidence");
        equal(evidence, report.requiredAt("/architecture/requirementEvidence"), "Architecture workflow evidence");
        equal(id, report.requiredAt("/architecture/evidence/snapshotId").stringValue(), "Final report snapshot");
        return Map.of("calls", current.requests().size(), "responseTypes", modes, "schemas", schemas,
                "freshResponders", fresh, "snapshots", series, "exports", verifyExports(exports, id));
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) throw new IllegalArgumentException("Usage: VerifyCapture CURRENT ORIGINAL SOURCE [--expect MANIFEST] [OLDER_ARCHIVES...]");
        var captures = new ArrayList<Capture>();
        captures.add(Capture.load(Path.of(args[0])));
        captures.add(Capture.load(Path.of(args[1])));
        int next = 3;
        Path expected = null;
        if (next < args.length && args[next].equals("--expect")) {
            if (++next == args.length) throw new IllegalArgumentException("--expect requires a manifest file");
            expected = Path.of(args[next++]);
        }
        while (next < args.length) captures.add(Capture.load(Path.of(args[next++])));
        JsonNode result = JSON.valueToTree(inspect(captures, Path.of(args[2])));
        if (expected != null) {
            JsonNode manifest = read(expected);
            for (var field : result.properties()) {
                equal(field.getValue(), manifest.required(field.getKey()), "Audit manifest mismatch: " + field.getKey());
            }
        }
        System.out.println(JSON.writerWithDefaultPrettyPrinter().writeValueAsString(result));
    }
}
