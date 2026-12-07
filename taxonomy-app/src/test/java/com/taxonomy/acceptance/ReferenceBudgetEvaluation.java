package com.taxonomy.acceptance;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Evaluates immutable portfolio snapshots for one model, requirement and version in a reference campaign. */
final class ReferenceBudgetEvaluation {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<Integer> BUDGETS = List.of(16, 32, 64);
    private static final Set<String> VERDICTS = Set.of("SUPPORTED", "PARTIAL", "MISSING", "CONTRADICTED", "UNASSESSED");
    private ReferenceBudgetEvaluation() {}

    static ObjectNode evaluate(Path series, Path oracle) throws IOException {
        byte[] oracleBytes = Files.readAllBytes(oracle);
        JsonNode oracleContent = JSON.readTree(oracleBytes);
        String oracleHash = digest(oracleBytes);
        JsonNode expected = oracleContent.required("criteria");
        require(expected.isArray() && !expected.isEmpty(), "Define independent criteria before reviewing the snapshots");
        var expectedIds = new LinkedHashMap<String, String>();
        expected.forEach(c -> {
            String kind = text(c, "kind");
            require(Set.of("DUTY", "PATH").contains(kind) && expectedIds.put(text(c, "id"), kind) == null,
                    "Declare each duty/path criterion once");
        });
        var result = JSON.createObjectNode().put("oracleSha256", oracleHash);
        Path submitted = series.resolve("analysis-request.json");
        if (Files.isRegularFile(submitted)) {
            var request = JSON.readTree(submitted.toFile());
            var settings = result.putObject("submittedAnalysisSettings");
            for (String key : List.of("provider", "analysisLanguage", "maxArchitectureNodes", "candidateReview", "model")) {
                if (request.has(key)) settings.set(key, request.required(key));
            }
        }
        String expectedSource = oracleContent.has("sourceSha256") ? text(oracleContent, "sourceSha256") : null;
        if (expectedSource != null) require(expectedSource.matches("[0-9a-f]{64}"), "Invalid oracle source SHA-256");
        JsonNode decision = oracleContent.path("expectedSourceDecision");
        if (!decision.isMissingNode()) {
            require(expectedSource != null && number(decision, "end") - number(decision, "start") == text(decision, "quote").length(),
                    "A source decision must be bound to the original text and its UTF-16 range");
        }
        var selectedPaths = benchmarkPaths(oracleContent, expectedIds);
        if (!selectedPaths.isEmpty()) result.set("benchmarkPaths", oracleContent.required("benchmarkPaths"));
        var firstByPath = result.putObject("firstObservedBenchmarkPaths");
        selectedPaths.keySet().forEach(firstByPath::putNull);
        var rows = result.putArray("observations");
        var matched = new HashSet<Integer>();
        var snapshots = new HashSet<String>();
        long lastCalls = -1;
        long lastElapsed = -1;
        String seriesIdentity = null;
        String seriesStart = null;
        try (var paths = Files.list(series)) {
            List<Path> slices = paths.filter(Files::isDirectory)
                    .filter(p -> p.getFileName().toString().matches("[1-9][0-9]{0,4}"))
                    .sorted(java.util.Comparator.comparingInt(p -> Integer.parseInt(p.getFileName().toString()))).toList();
            require(!slices.isEmpty(), "The series has no observed native snapshots");
            for (Path slice : slices) {
                byte[] bytes = Files.readAllBytes(slice.resolve("snapshot.json"));
                JsonNode snapshot = JSON.readTree(bytes);
                JsonNode observation = JSON.readTree(slice.resolve("observation.json").toFile());
                JsonNode summary = snapshot.required("summary");
                JsonNode analysis = snapshot.required("analysis");
                JsonNode report = analysis.path("relationSearchReport");
                String id = text(summary, "id");
                String source = text(observation, "sourceSha256");
                require(expectedSource == null || expectedSource.equals(source), "Independent oracle is for a different source revision");
                String caseId = text(summary, "requirementKey");
                if (oracleContent.has("caseId")) {
                    require(caseId.equals(text(oracleContent, "caseId")), "Independent oracle is for a different requirement");
                }
                result.put("caseId", caseId);
                require(source.matches("[0-9a-f]{64}") && snapshots.add(id) && id.equals(text(observation, "snapshotId")),
                        "A checkpoint must identify its unique native snapshot and original source");
                require(caseId.equals(text(observation, "caseId"))
                        && number(summary, "requirementVersionId") == number(observation, "versionId")
                        && source.equals(text(analysis.required("requirementEvidence"), "sourceSha256")),
                        "Checkpoint source or requirement revision mismatch");
                String identity = JSON.writeValueAsString(List.of(text(summary,"requirementKey"), number(summary,"projectId"),
                        number(summary,"requirementId"), number(summary,"requirementVersionId"), text(summary,"jobId"), source,
                        text(summary,"provider"), text(summary,"modelName"), text(summary,"taxonomyFingerprint"), text(summary,"promptFingerprint")));
                require(seriesIdentity == null || seriesIdentity.equals(identity), "Cannot combine another job, input, model or catalogue");
                seriesIdentity = identity;
                String start = text(observation, "start");
                require(seriesStart == null || seriesStart.equals(start), "Inconsistent cumulative measurement origin");
                seriesStart = start;
                Instant at = Instant.parse(text(observation, "at"));
                require(!at.isBefore(Instant.parse(start)), "Observation precedes admission");
                var seconds = observation.required("seconds");
                require(seconds.isNumber() && seconds.asDouble() >= 0 && Double.isFinite(seconds.asDouble()), "Invalid elapsed time");
                long elapsed = Math.round(seconds.asDouble() * 1000);
                require(elapsed >= lastElapsed, "Cumulative elapsed time regressed");
                lastElapsed = elapsed;
                var row = rows.addObject().put("attempt", slice.getFileName().toString()).put("snapshotId", id).put("snapshotSha256", digest(bytes))
                        .put("elapsedToObservedSnapshotMs", elapsed).put("technicalStatus", text(summary, "status"));
                row.put("model", text(summary, "modelName"));
                row.put("provider", text(summary, "provider"));
                row.put("taxonomyFingerprint", text(summary, "taxonomyFingerprint"));
                row.put("promptFingerprint", text(summary, "promptFingerprint"));
                if (analysis.has("analysisScope")) row.set("analysisScope", analysis.get("analysisScope"));
                row.put("sourceSha256", source);
                if (!decision.isMissingNode()) {
                    var recorded = analysis.at("/requirementEvidence/outcomeTrace/sourceDecisions");
                    row.put("expectedSourceDecisionRecorded", recorded.isArray() && recorded.valueStream().anyMatch(value ->
                            decision.path("quote").equals(value.path("quote")) && decision.path("start").equals(value.path("start"))
                                    && decision.path("end").equals(value.path("end"))));
                }
                Path jobFile = slice.resolve("job.json");
                if (Files.isRegularFile(jobFile)) {
                    byte[] jobBytes = Files.readAllBytes(jobFile);
                    verifyJob(JSON.readTree(jobBytes), summary);
                    row.put("jobSha256", digest(jobBytes));
                }
                JsonNode stopReason = report.path("stopReason");
                if (stopReason.isString()) row.put("relationStopReason", stopReason.asString());
                if (report.isObject()) {
                    require(source.equals(text(report,"originalSha256")), "Search report belongs to a different source");
                    JsonNode budget = report.required("budget");
                    if (budget.has("maxTotalCalls")) row.put("maxTotalCalls", number(budget, "maxTotalCalls"));
                    if (budget.has("callsPerSlice")) row.put("callsPerSlice", number(budget, "callsPerSlice"));
                    long calls = number(budget, "spentCalls");
                    long cycleCalls = number(report, "totalCalls");
                    require(cycleCalls <= calls && calls - cycleCalls >= lastCalls
                                    && (!budget.has("newCalls") || number(budget, "newCalls") == cycleCalls)
                                    && calls == number(observation, "relationCalls")
                                    && (!observation.has("relationCallsThisCycle")
                                        || number(observation, "relationCallsThisCycle") == cycleCalls),
                            "Relation budget does not match its observation");
                    row.put("relationCalls", calls).put("relationCallsThisCycle", cycleCalls);
                    if (calls <= Integer.MAX_VALUE && BUDGETS.contains((int) calls)) matched.add((int) calls);
                    lastCalls = calls;
                } else {
                    require(lastCalls < 0 && observation.path("relationCalls").isNull(), "Unmeasured search count must be explicit");
                    row.putNull("relationCalls").putNull("relationCallsThisCycle");
                }
                optionalCount(row, "journalAttemptedCalls", analysis.path("recovery"), "attemptedCalls");
                optionalCount(row, "journalCompletedCalls", analysis.path("recovery"), "completedCalls");
                row.putNull("functionalReview");
                Path reviewFile = slice.resolve("independent-review.json");
                if (Files.isRegularFile(reviewFile)) {
                    JsonNode review = JSON.readTree(reviewFile.toFile());
                    ObjectNode counts = verifyReview(snapshot, review, expectedIds, oracleHash, row);
                    row.set("functionalReview", counts);
                    recordPathMilestones(row, review, counts, selectedPaths, firstByPath);
                    if (counts.at("/PATH/SUPPORTED").asInt() > 0 && !result.has("firstObservedSupportedPath")) {
                        var first = result.putObject("firstObservedSupportedPath");
                        first.put("snapshotId", id).put("elapsedMs", elapsed);
                        first.set("relationCalls", row.required("relationCalls"));
                    }
                    if (review.path("usableDraft").asBoolean() && !result.has("firstObservedUsableDraft")) {
                        var first = result.putObject("firstObservedUsableDraft");
                        first.put("snapshotId", id).put("elapsedMs", elapsed);
                        first.set("relationCalls", row.required("relationCalls"));
                    }
                }
            }
        }
        if (!result.has("firstObservedSupportedPath")) result.putNull("firstObservedSupportedPath");
        if (!result.has("firstObservedUsableDraft")) result.putNull("firstObservedUsableDraft");
        ArrayNode missing = result.putArray("unobservedRelationBudgets");
        BUDGETS.stream().filter(b -> !matched.contains(b)).forEach(b -> missing.add(b.intValue()));
        return result;
    }

    private static Map<String, String> benchmarkPaths(JsonNode oracle, Map<String, String> criteria) {
        if (!oracle.has("benchmarkPaths")) return Map.of();
        JsonNode targets = oracle.required("benchmarkPaths");
        require(targets.isObject() && targets.size() == 2, "Define one main path and one exception or repetition path");
        var ids = new LinkedHashMap<String, String>();
        for (String role : List.of("main", "exception")) {
            String criterion = text(targets, role);
            require("PATH".equals(criteria.get(criterion)) && !ids.containsValue(criterion),
                    "Benchmark paths must identify distinct PATH criteria in this oracle");
            ids.put(role, criterion);
        }
        return ids;
    }

    private static void recordPathMilestones(ObjectNode row, JsonNode review, ObjectNode counts,
                                             Map<String, String> targets, ObjectNode firstByPath) {
        if (targets.isEmpty()) return;
        var findings = new LinkedHashMap<String, String>();
        for (JsonNode finding : review.required("criteria")) findings.put(text(finding, "id"), text(finding, "verdict"));
        var verdicts = counts.putObject("benchmarkPathVerdicts");
        var coverage = counts.putObject("requiredPathCoverage");
        long supported = targets.values().stream().filter(id -> "SUPPORTED".equals(findings.get(id))).count();
        coverage.put("supported", supported).put("required", targets.size());
        if (targets.values().stream().anyMatch(id -> "UNASSESSED".equals(findings.get(id)))) {
            coverage.putNull("recall");
        } else {
            coverage.put("recall", (double) supported / targets.size());
        }
        targets.forEach((role, criterion) -> {
            String verdict = findings.get(criterion);
            verdicts.put(role, verdict);
            if ("SUPPORTED".equals(verdict) && firstByPath.required(role).isNull()) {
                var first = firstByPath.putObject(role).put("criterionId", criterion);
                first.set("snapshotId", row.required("snapshotId"));
                first.set("elapsedMs", row.required("elapsedToObservedSnapshotMs"));
                first.set("relationCalls", row.required("relationCalls"));
                first.putNull("freshModelCalls");
            }
        });
    }

    private static void verifyJob(JsonNode job, JsonNode summary) {
        require(text(job, "id").equals(text(summary, "jobId"))
                        && number(job, "projectId") == number(summary, "projectId")
                        && text(job, "provider").equals(text(summary, "provider")),
                "Native job identity mismatch");
        String snapshotId = text(summary, "id");
        var matching = job.required("items").valueStream()
                .filter(item -> snapshotId.equals(item.path("snapshotId").asString(""))).toList();
        require(matching.size() == 1, "Native job must reference this saved snapshot once");
        JsonNode item = matching.getFirst();
        require(number(item, "requirementId") == number(summary, "requirementId")
                        && number(item, "requirementVersionId") == number(summary, "requirementVersionId")
                        && text(item, "requirementKey").equals(text(summary, "requirementKey")),
                "Snapshot belongs to a different native job item");
    }

    private static ObjectNode verifyReview(JsonNode snapshot, JsonNode review, Map<String, String> expectedIds,
                                         String oracleHash, JsonNode row) {
        require(text(review,"snapshotSha256").equals(row.path("snapshotSha256").asString())
                && text(review,"snapshotId").equals(row.path("snapshotId").asString())
                && text(review,"oracleSha256").equals(oracleHash), "Independent review is for a different artifact or oracle");
        String reviewer = text(review,"reviewer");
        var criteria = review.required("criteria");
        require(criteria.isArray(), "Expected criterion judgments");
        var seen = new HashSet<String>();
        var counts = JSON.createObjectNode().put("reviewer", reviewer);
        for (String kind : List.of("DUTY", "PATH")) {
            var byKind = counts.putObject(kind);
            VERDICTS.stream().sorted().forEach(v -> byKind.put(v, 0));
        }
        var openIds = counts.putArray("openCriteria");
        for (JsonNode finding : criteria) {
            String id = text(finding,"id"), verdict = text(finding,"verdict");
            require(seen.add(id) && expectedIds.containsKey(id) && VERDICTS.contains(verdict), "Unknown/duplicate criterion or verdict");
            text(finding, "rationale");
            JsonNode pointers = finding.required("pointers");
            require(pointers.isArray() && (verdict.equals("UNASSESSED") || !pointers.isEmpty()),
                    "An assessed criterion needs pointers to the reviewed native evidence");
            for (var pointer : pointers) {
                require(pointer.isString() && pointer.asString().startsWith("/") && !snapshot.at(pointer.asString()).isMissingNode(),
                        "Evidence pointer does not resolve in the native snapshot");
            }
            var byKind = (ObjectNode) counts.required(expectedIds.get(id));
            byKind.put(verdict, byKind.path(verdict).asInt() + 1);
            if (!verdict.equals("SUPPORTED")) openIds.add(id);
        }
        require(seen.equals(expectedIds.keySet()), "The review must account for every criterion in the independent oracle");
        require(review.path("usableDraft").isBoolean(), "Record an explicit reviewer decision on usefulness");
        text(review,"usabilityRationale");
        if (review.path("usableDraft").asBoolean()) require(counts.at("/DUTY/SUPPORTED").asInt() + counts.at("/PATH/SUPPORTED").asInt() > 0,
                "A usable draft must have independently supported design evidence");
        optionalCount(counts, "humanCorrectionSeconds", review, "humanCorrectionSeconds");
        optionalCount(counts, "assistantCorrectionSeconds", review, "assistantCorrectionSeconds");
        optionalCount(counts, "unsupportedAdditions", review, "unsupportedAdditions");
        return counts;
    }

    private static void optionalCount(ObjectNode output, String name, JsonNode input, String key) {
        if (input.path(key).isMissingNode() || input.path(key).isNull()) output.putNull(name);
        else output.put(name, number(input, key));
    }
    private static long number(JsonNode n, String key) {
        var value=n.required(key);
        require(value.isIntegralNumber() && value.canConvertToLong() && value.asLong()>=0,"Missing or invalid " + key);
        return value.asLong();
    }
    private static String text(JsonNode n, String key) {
        var value=n.required(key);
        require(value.isString() && !value.asString().isBlank(), "Missing or invalid " + key);
        return value.asString();
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
    static String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
