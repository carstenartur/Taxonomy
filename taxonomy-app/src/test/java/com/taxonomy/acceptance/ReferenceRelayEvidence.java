package com.taxonomy.acceptance;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Counts recorded HTTP requests, including unsuccessful outcomes, independently of application journal counters. */
final class ReferenceRelayEvidence {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private ReferenceRelayEvidence() {}

    static void attach(ObjectNode evaluation, Path series, Path spool, Path sourceFile) throws IOException {
        String source = Files.readString(sourceFile, StandardCharsets.UTF_8);
        String digest = ReferenceBudgetEvaluation.digest(source.getBytes(StandardCharsets.UTF_8));
        if (source.isBlank()) throw new IllegalArgumentException("Original requirement required");
        String escaped = JSON.writeValueAsString(source);
        String embedded = escaped.substring(1, escaped.length() - 1);
        var records = new ArrayList<Receipt>();
        var receipted = new java.util.HashSet<String>();
        try (var files = Files.list(spool.resolve("receipts"))) {
            for (Path receiptFile : files.filter(path -> path.toString().endsWith(".json")).toList()) {
                JsonNode receipt = JSON.readTree(receiptFile.toFile());
                String id = UUID.fromString(receipt.required("requestId").asString()).toString();
                receipted.add(id + ".json");
                if (!receiptFile.getFileName().toString().equals(id + ".json")
                        || !receipt.path("provenance").asString("").equals("assistant-relay"))
                    throw new IllegalArgumentException("Relay receipt identity mismatch");
                byte[] bytes = verified(spool.resolve("requests/" + id + ".json"), receipt.required("requestSha256").asString());
                JsonNode request = JSON.readTree(bytes);
                String model = receipt.required("model").asString();
                if (!model.equals(request.required("model").asString())) throw new IllegalArgumentException("Provider model mismatch");
                boolean contains = request.required("messages").valueStream().map(message -> message.required("content").asString())
                        .anyMatch(text -> text.contains(source) || text.contains(embedded));
                boolean delivered = receipt.required("outcome").asString().equals("delivered");
                boolean fresh = false;
                if (delivered) {
                    verified(spool.resolve("delivered/" + id + ".json"), receipt.required("deliveredSha256").asString());
                    if (receipt.has("freshForRequestId")) {
                        JsonNode reply = JSON.readTree(verified(spool.resolve("responses/" + id + ".json"),
                                receipt.required("responseSha256").asString()));
                        if (!id.equals(receipt.required("freshForRequestId").asString())
                                || !id.equals(reply.required("freshForRequestId").asString()))
                            throw new IllegalArgumentException("Fresh response binding mismatch");
                        fresh = true;
                    }
                }
                Instant start = Instant.parse(receipt.required("startedAt").asString());
                Instant end = Instant.parse(receipt.required("finishedAt").asString());
                if (end.isBefore(start)) throw new IllegalArgumentException("Inverted relay interval");
                records.add(new Receipt(model,start,end,contains,delivered,fresh));
            }
        }
        var pending = new java.util.HashMap<String, Integer>();
        try (var files = Files.list(spool.resolve("requests"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".json")).toList()) {
                if (!receipted.contains(file.getFileName().toString())) {
                    String model = JSON.readTree(file.toFile()).required("model").asString();
                    pending.merge(model, 1, Integer::sum);
                }
            }
        }
        records.sort(Comparator.comparing(Receipt::start));
        for (JsonNode raw : evaluation.required("observations")) {
            var row=(ObjectNode)raw;
            if (!digest.equals(row.required("sourceSha256").asString())) throw new IllegalArgumentException("Wrong original for relay binding");
            var observation=JSON.readTree(series.resolve(row.required("attempt").asString()).resolve("observation.json").toFile());
            var start=Instant.parse(observation.required("start").asString());
            var end=Instant.parse(observation.required("at").asString());
            var measured = measure(records, row.required("model").asString(), start, end);
            int incomplete = pending.getOrDefault(row.required("model").asString(), 0);
            measured.put("requestsWithoutTerminalReceiptForModel", incomplete);
            if (incomplete > 0) measured.putNull("freshModelCalls");
            row.set("relay", measured);
            for (JsonNode milestone : evaluation.path("firstObservedBenchmarkPaths")) {
                if (milestone.isObject() && row.required("snapshotId").equals(milestone.required("snapshotId")))
                    ((ObjectNode) milestone).set("freshModelCalls", measured.required("freshModelCalls"));
            }
        }
    }

    record Receipt(String model, Instant start, Instant end, boolean containsSource, boolean delivered, boolean fresh) {}

    static ObjectNode measure(List<Receipt> ordered, String model, Instant start, Instant end) {
        int bound=0, successes=0,other=0, fresh=0, partial=0;
        long unionNanos=0;
        Instant through=start;
        for (var r : ordered) {
            if (!r.model().equals(model) || r.start().isAfter(end) || r.end().isBefore(start)) continue;
            if (!r.containsSource()) {other++; continue;}
            Instant left=r.start().isBefore(start) ? start : r.start();
            Instant right=r.end().isAfter(end) ? end : r.end();
            if (!r.start().isBefore(start) && !r.end().isAfter(end)) {
                bound++;
                if (r.delivered()) successes++;
                if (r.fresh() && r.delivered()) fresh++;
            } else {
                partial++;
            }
            if (right.isAfter(through)) {
                unionNanos+=Duration.between(left.isAfter(through) ? left : through,right).toNanos();
                through=right;
            }
        }
        var result = JSON.createObjectNode().put("completedRequestsContainingExactSource",bound)
                .put("deliveredRequestsContainingExactSource",successes)
                .put("otherReceiptsOverlappingWindow",other)
                .put("sourceBoundRelayWaitMs",Duration.ofNanos(unionNanos).toMillis())
                .put("attestedFreshDeliveries",fresh).put("unclassifiedDeliveries",successes-fresh)
                .put("sourceBoundRequestsAcrossWindowBoundary",partial);
        // A missing attestation, failed delivery, unrelated request or in-flight request leaves the full count unknown.
        if (bound > 0 && bound == fresh && other == 0 && partial == 0) result.put("freshModelCalls",fresh);
        else result.putNull("freshModelCalls");
        return result;
    }

    private static byte[] verified(Path file,String digest) throws IOException {
        byte[] bytes=Files.readAllBytes(file);
        if (!ReferenceBudgetEvaluation.digest(bytes).equals(digest)) throw new IllegalArgumentException("Relay receipt hash mismatch");
        return bytes;
    }
}
