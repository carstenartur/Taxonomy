package com.taxonomy.acceptance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReferenceBudgetEvaluationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SOURCE = "a".repeat(64);
    @TempDir Path temp;

    @Test
    void compareOnlyIndependentExecutionsOfTheSameInputScopeAndBudget() {
        var baseline = JSON.createObjectNode().put("oracleSha256", "oracle").put("caseId", "FIBF-001");
        var baselineRow = baseline.putArray("observations").addObject()
                .put("snapshotId", "before").put("sourceSha256", SOURCE).put("provider", "CUSTOM_OPENAI")
                .put("model", "same").put("taxonomyFingerprint", "C3").put("callsPerSlice", 8).put("maxTotalCalls", 8);
        baselineRow.putObject("analysisScope").putArray("taxonomyRoots").add("IP");
        baseline.putObject("submittedAnalysisSettings").put("maxArchitectureNodes", 48);
        var candidate = baseline.deepCopy();
        var candidateRow = (ObjectNode) candidate.at("/observations/0");
        assertThatThrownBy(() -> ReferenceBudgetCampaignTest.compare(baseline, candidate))
                .hasMessageContaining("independently executed");
        candidateRow.put("snapshotId", "after");
        assertThat(ReferenceBudgetCampaignTest.compare(baseline, candidate).required("candidate")).isEqualTo(candidate);
        ((ObjectNode) candidate.required("submittedAnalysisSettings")).put("maxArchitectureNodes", 12);
        assertThatThrownBy(() -> ReferenceBudgetCampaignTest.compare(baseline, candidate))
                .hasMessageContaining("Submitted native analysis settings");
        ((ObjectNode) candidate.required("submittedAnalysisSettings")).put("maxArchitectureNodes", 48);
        candidateRow.put("maxTotalCalls", 16);
        assertThatThrownBy(() -> ReferenceBudgetCampaignTest.compare(baseline, candidate))
                .hasMessageContaining("maxTotalCalls");
        candidateRow.put("maxTotalCalls", 8).put("sourceSha256", "b".repeat(64));
        assertThatThrownBy(() -> ReferenceBudgetCampaignTest.compare(baseline, candidate))
                .hasMessageContaining("sourceSha256");
    }

    @Test
    void preserveUnavailableCheckpointsAndOnlyCountIndependentBoundFindings() throws Exception {
        Path oracle = oracle();
        slice(1,16,"one");
        byte[] second = slice(2,32,"two");
        review(second, oracle);
        var result = ReferenceBudgetEvaluation.evaluate(temp, oracle);
        assertThat(result.at("/observations/0/functionalReview").isNull()).isTrue();
        assertThat(result.at("/observations/1/functionalReview/PATH/SUPPORTED").asInt()).isOne();
        assertThat(result.at("/observations/1/functionalReview/DUTY/MISSING").asInt()).isOne();
        assertThat(result.at("/observations/1/functionalReview/humanCorrectionSeconds").isNull()).isTrue();
        assertThat(result.at("/observations/1/functionalReview/openCriteria/0").asString()).isEqualTo("D1");
        assertThat(result.at("/observations/1/relationCallsThisCycle").asInt()).isEqualTo(16);
        assertThat(result.at("/firstObservedSupportedPath/relationCalls").asInt()).isEqualTo(32);
        assertThat(result.at("/firstObservedUsableDraft").isNull()).isTrue();
        assertThat(result.at("/unobservedRelationBudgets").toString()).isEqualTo("[64]");
    }

    @Test
    void pinTheOriginalVersionAndCheckTheDecisionInTheNativeTraceIndependentlyOfTheReviewer() throws Exception {
        Path file = oracle();
        var oracle = (ObjectNode) JSON.readTree(file.toFile());
        oracle.put("sourceSha256", SOURCE);
        var decision = oracle.putObject("expectedSourceDecision").put("start", 3).put("end", 7).put("quote", "How?");
        JSON.writeValue(file.toFile(), oracle);
        slice(1, 16, "one");
        assertThat(ReferenceBudgetEvaluation.evaluate(temp, file).at("/observations/0/expectedSourceDecisionRecorded").asBoolean()).isFalse();

        Path snapshotFile = temp.resolve("1/snapshot.json");
        var snapshot = (ObjectNode) JSON.readTree(snapshotFile.toFile());
        var trace = ((ObjectNode) snapshot.at("/analysis/requirementEvidence")).putObject("outcomeTrace");
        var observed = trace.putArray("sourceDecisions").addObject().put("start", 4).put("end", 8).put("quote", "How?");
        JSON.writeValue(snapshotFile.toFile(), snapshot);
        assertThat(ReferenceBudgetEvaluation.evaluate(temp, file).at("/observations/0/expectedSourceDecisionRecorded").asBoolean()).isFalse();
        observed.put("start", 3).put("end", 7);
        JSON.writeValue(snapshotFile.toFile(), snapshot);
        var row = ReferenceBudgetEvaluation.evaluate(temp, file).at("/observations/0");
        assertThat(row.path("expectedSourceDecisionRecorded").asBoolean()).isTrue();
        assertThat(row.path("functionalReview").isNull()).isTrue();

        decision.put("end", 8);
        JSON.writeValue(file.toFile(), oracle);
        assertThatThrownBy(() -> ReferenceBudgetEvaluation.evaluate(temp, file)).hasMessageContaining("UTF-16");
        decision.put("end", 7);
        oracle.put("sourceSha256", "b".repeat(64));
        JSON.writeValue(file.toFile(), oracle);
        assertThatThrownBy(() -> ReferenceBudgetEvaluation.evaluate(temp, file)).hasMessageContaining("different source revision");
    }

    @Test
    void preserveAContradictedRuleSeparatelyFromAMissingOne() throws Exception {
        Path file = oracle();
        var snapshot = (ObjectNode) JSON.readTree(slice(2, 16, "two"));
        ((ObjectNode) snapshot.at("/analysis/relationSearchReport/functionalFlows/0"))
                .put("goalQuote", "A repeated delivery triggers another credit.");
        var second = JSON.writeValueAsBytes(snapshot);
        Files.write(temp.resolve("2/snapshot.json"), second);
        var judgments = review(second, file);
        ((ObjectNode) judgments.at("/criteria/0")).put("verdict", "CONTRADICTED")
                .put("rationale", "The recorded flow calls for a second credit on duplicate delivery.");
        ((ObjectNode) judgments.at("/criteria/1")).put("verdict", "UNASSESSED")
                .put("rationale", "The reviewer only inspected the duplicate case.");
        JSON.writeValue(temp.resolve("2/independent-review.json").toFile(), judgments);
        var review = ReferenceBudgetEvaluation.evaluate(temp, file).at("/observations/0/functionalReview");
        assertThat(review.at("/DUTY/CONTRADICTED").asInt()).isOne();
        assertThat(review.at("/DUTY/MISSING").asInt()).isZero();
        assertThat(review.at("/openCriteria/0").asString()).isEqualTo("D1");
    }

    @Test
    void rejectMismatchedBudgetDifferentSourceAndReviewThatDropsAnObligation() throws Exception {
        Path oracle = oracle();
        slice(1,16,"one");
        var bytes = slice(2,32,"two");
        Path file = temp.resolve("2/observation.json");
        var observation = (ObjectNode) JSON.readTree(file.toFile());
        JSON.writeValue(file.toFile(), observation.put("relationCalls", 64));
        assertThatThrownBy(() -> ReferenceBudgetEvaluation.evaluate(temp,oracle)).hasMessageContaining("budget");
        JSON.writeValue(file.toFile(), observation.put("relationCalls", 32).put("sourceSha256", "b".repeat(64)));
        assertThatThrownBy(() -> ReferenceBudgetEvaluation.evaluate(temp,oracle)).hasMessageContaining("source");
        JSON.writeValue(file.toFile(), observation.put("sourceSha256", SOURCE));
        ObjectNode review = review(bytes,oracle);
        review.withArray("criteria").remove(0);
        JSON.writeValue(temp.resolve("2/independent-review.json").toFile(), review);
        assertThatThrownBy(() -> ReferenceBudgetEvaluation.evaluate(temp,oracle)).hasMessageContaining("every criterion");
    }

    @Test
    void rejectAnInconsistentCycleEvenWhenTheCumulativeTotalMatches() throws Exception {
        Path oracle = oracle();
        slice(1, 16, "one");
        slice(2, 32, "two");
        Path file = temp.resolve("2/snapshot.json");
        var snapshot = (ObjectNode) JSON.readTree(file.toFile());
        ((ObjectNode) snapshot.at("/analysis/relationSearchReport/budget")).put("newCalls", 15);
        JSON.writeValue(file.toFile(), snapshot);
        assertThatThrownBy(() -> ReferenceBudgetEvaluation.evaluate(temp, oracle)).hasMessageContaining("budget");
    }

    @Test
    void rejectAnotherCaseOracleAndMixedNativeJob() throws Exception {
        Path oracle = oracle();
        slice(1, 16, "first");
        var definition = (ObjectNode) JSON.readTree(oracle.toFile());
        JSON.writeValue(oracle.toFile(), definition.put("caseId", "other-case"));
        assertThatThrownBy(() -> ReferenceBudgetEvaluation.evaluate(temp, oracle))
                .hasMessageContaining("oracle is for a different requirement");
        JSON.writeValue(oracle.toFile(), definition.put("caseId", "R"));
        var job = JSON.createObjectNode().put("id", "job").put("projectId", 2).put("provider", "CUSTOM_OPENAI");
        job.putArray("items").addObject().put("snapshotId", "different")
                .put("requirementId", 3).put("requirementVersionId", 4).put("requirementKey", "R");
        Path jobFile = temp.resolve("1/job.json");
        JSON.writeValue(jobFile.toFile(), job);
        assertThatThrownBy(() -> ReferenceBudgetEvaluation.evaluate(temp, oracle))
                .hasMessageContaining("must reference this saved snapshot");
        ((ObjectNode) job.at("/items/0")).put("snapshotId", "first");
        JSON.writeValue(jobFile.toFile(), job);
        assertThat(ReferenceBudgetEvaluation.evaluate(temp, oracle).at("/observations/0/jobSha256").asString())
                .isEqualTo(ReferenceBudgetEvaluation.digest(Files.readAllBytes(jobFile)));
    }

    @Test
    void relayWaitClipsOverlapOnceAndCountsOnlyCompletedSourceBoundRequests() {
        var start = java.time.Instant.EPOCH;
        var receipts = List.of(
                new ReferenceRelayEvidence.Receipt("A", start.minusSeconds(1), start.plusSeconds(3), true, true, true),
                new ReferenceRelayEvidence.Receipt("A", start.plusSeconds(1), start.plusSeconds(4), true, false, false),
                new ReferenceRelayEvidence.Receipt("A", start.plusSeconds(2), start.plusSeconds(3), false, true, false),
                new ReferenceRelayEvidence.Receipt("B", start.plusSeconds(3), start.plusSeconds(5), true, true, true),
                new ReferenceRelayEvidence.Receipt("A", start.plusSeconds(5), start.plusSeconds(11), true, true, true));
        var measured = ReferenceRelayEvidence.measure(receipts, "A", start, start.plusSeconds(10));
        assertThat(measured.path("sourceBoundRelayWaitMs").asLong()).isEqualTo(9000);
        assertThat(measured.path("completedRequestsContainingExactSource").asInt()).isEqualTo(1);
        assertThat(measured.path("deliveredRequestsContainingExactSource").asInt()).isZero();
        assertThat(measured.path("otherReceiptsOverlappingWindow").asInt()).isOne();
    }

    @Test
    void measureTheTwoDeclaredPathsSeparatelyIncludingAnUnattainedOutcome() throws Exception {
        Path file = oracle();
        var oracle = (ObjectNode) JSON.readTree(file.toFile());
        oracle.withArray("criteria").addObject().put("id", "E1").put("kind", "PATH");
        oracle.putObject("benchmarkPaths").put("main", "P1").put("exception", "E1");
        JSON.writeValue(file.toFile(), oracle);
        slice(1, 16, "one");
        byte[] second = slice(2, 32, "two");
        var judgments = review(second, file);
        judgments.withArray("criteria").addObject().put("id", "E1").put("verdict", "PARTIAL")
                .put("rationale", "Missing the final handoff").putArray("pointers").add("/analysis");
        JSON.writeValue(temp.resolve("2/independent-review.json").toFile(), judgments);
        var result = ReferenceBudgetEvaluation.evaluate(temp, file);
        assertThat(result.at("/firstObservedBenchmarkPaths/main/elapsedMs").asLong()).isEqualTo(40_000);
        assertThat(result.at("/firstObservedBenchmarkPaths/main/relationCalls").asLong()).isEqualTo(32);
        assertThat(result.at("/firstObservedBenchmarkPaths/main/freshModelCalls").isNull()).isTrue();
        assertThat(result.at("/firstObservedBenchmarkPaths/exception").isNull()).isTrue();
        assertThat(result.at("/observations/1/functionalReview/benchmarkPathVerdicts/exception").asString()).isEqualTo("PARTIAL");
        assertThat(result.at("/observations/1/functionalReview/requiredPathCoverage/recall").asDouble()).isEqualTo(0.5);
        oracle.withObject("benchmarkPaths").put("exception", "P1");
        JSON.writeValue(file.toFile(), oracle);
        assertThatThrownBy(() -> ReferenceBudgetEvaluation.evaluate(temp, file)).hasMessageContaining("distinct PATH");
    }

    @Test
    void onlyAnEntirelyAttestedWindowHasAnExactFreshCallCount() {
        var start = java.time.Instant.EPOCH;
        var end = start.plusSeconds(5);
        var confirmed = new ReferenceRelayEvidence.Receipt("A",start,end,true,true,true);
        var unknown = new ReferenceRelayEvidence.Receipt("A",start,end,true,true,false);
        assertThat(ReferenceRelayEvidence.measure(List.of(confirmed), "A",start,end).path("freshModelCalls").asInt()).isOne();
        var mixed = ReferenceRelayEvidence.measure(List.of(confirmed, unknown), "A",start,end);
        assertThat(mixed.path("freshModelCalls").isNull()).isTrue();
        assertThat(mixed.path("attestedFreshDeliveries").asInt()).isOne();
        assertThat(mixed.path("unclassifiedDeliveries").asInt()).isOne();
    }

    @Test
    void joinTheBoundDeliveryCountToTheFirstNamedSnapshotAndKeepIncompleteSpoolsUnknown() throws Exception {
        Path spool = Files.createDirectory(temp.resolve("spool"));
        for (String folder : List.of("requests", "receipts", "responses", "delivered")) Files.createDirectory(spool.resolve(folder));
        Path source = temp.resolve("source.txt");
        Files.writeString(source, "Return the recorded state.");
        String id = java.util.UUID.randomUUID().toString();
        var request = JSON.createObjectNode().put("model","test");
        request.putArray("messages").addObject().put("content", Files.readString(source));
        byte[] input = JSON.writeValueAsBytes(request);
        byte[] reply = JSON.writeValueAsBytes(Map.of("content","answer","freshForRequestId",id));
        byte[] delivery = JSON.writeValueAsBytes(Map.of("id","chatcmpl-" + id));
        Files.write(spool.resolve("requests/" + id + ".json"), input);
        Files.write(spool.resolve("responses/" + id + ".json"), reply);
        Files.write(spool.resolve("delivered/" + id + ".json"), delivery);
        var receipt = JSON.createObjectNode().put("requestId",id).put("freshForRequestId",id)
                .put("model","test").put("provenance","assistant-relay").put("outcome","delivered")
                .put("startedAt","2026-11-30T10:00:01Z").put("finishedAt","2026-11-30T10:00:02Z")
                .put("requestSha256",ReferenceBudgetEvaluation.digest(input))
                .put("responseSha256",ReferenceBudgetEvaluation.digest(reply))
                .put("deliveredSha256",ReferenceBudgetEvaluation.digest(delivery));
        JSON.writeValue(spool.resolve("receipts/" + id + ".json").toFile(),receipt);
        slice(1,16,"one");
        var evaluation = JSON.createObjectNode();
        evaluation.putArray("observations").addObject().put("attempt","1").put("snapshotId","one")
                .put("model","test").put("sourceSha256",ReferenceBudgetEvaluation.digest(Files.readAllBytes(source)));
        var paths = evaluation.putObject("firstObservedBenchmarkPaths");
        paths.putObject("main").put("snapshotId","one");
        paths.putNull("exception");
        ReferenceRelayEvidence.attach(evaluation,temp,spool,source);
        assertThat(evaluation.at("/firstObservedBenchmarkPaths/main/freshModelCalls").asInt()).isOne();
        Files.write(spool.resolve("requests/" + java.util.UUID.randomUUID() + ".json"), input);
        ReferenceRelayEvidence.attach(evaluation,temp,spool,source);
        assertThat(evaluation.at("/firstObservedBenchmarkPaths/main/freshModelCalls").isNull()).isTrue();
        assertThat(evaluation.at("/observations/0/relay/attestedFreshDeliveries").asInt()).isOne();
        assertThat(evaluation.at("/observations/0/relay/requestsWithoutTerminalReceiptForModel").asInt()).isOne();
    }

    private Path oracle() throws Exception {
        Path oracle=temp.resolve("oracle.json");
        JSON.writeValue(oracle.toFile(), Map.of("criteria",List.of(
                Map.of("id","P1","kind","PATH","description","Same-object delivery"),
                Map.of("id","D1","kind","DUTY","description","Duplicate does not change the balance"))));
        return oracle;
    }

    private byte[] slice(int i, int calls,String id) throws Exception {
        Path dir=Files.createDirectory(temp.resolve(Integer.toString(i)));
        var snapshot=JSON.createObjectNode();
        snapshot.putObject("summary").put("id",id).put("status","PARTIAL").put("projectId",2)
                .put("requirementId",3).put("requirementKey","R").put("requirementVersionId",4)
                .put("jobId","job").put("provider","CUSTOM_OPENAI").put("modelName","test")
                .put("taxonomyFingerprint","catalogue").put("promptFingerprint","prompt");
        var analysis=snapshot.putObject("analysis");
        analysis.putObject("requirementEvidence").put("sourceSha256",SOURCE);
        var report=analysis.putObject("relationSearchReport").put("originalSha256",SOURCE).put("totalCalls",16);
        report.putObject("budget").put("spentCalls",calls).put("newCalls",16);
        report.putArray("functionalFlows").addObject().put("goalQuote","Delivery");
        byte[] bytes=JSON.writeValueAsBytes(snapshot);Files.write(dir.resolve("snapshot.json"),bytes);
        JSON.writeValue(dir.resolve("observation.json").toFile(),Map.of("snapshotId",id,"caseId","R",
                "versionId",4,"sourceSha256",SOURCE,"relationCalls",calls,"start","2026-11-30T10:00:00Z",
                "at","2026-11-30T10:01:00Z","seconds",i*20));
        return bytes;
    }

    private ObjectNode review(byte[] second,Path oracle) throws Exception {
        var review=JSON.createObjectNode().put("snapshotId","two")
                .put("snapshotSha256",ReferenceBudgetEvaluation.digest(second))
                .put("oracleSha256",ReferenceBudgetEvaluation.digest(Files.readAllBytes(oracle)))
                .put("reviewer","independent fixture reviewer").put("usableDraft",false)
                .put("usabilityRationale","The required duplicate-handling design remains open.");
        var criteria=review.putArray("criteria");
        criteria.addObject().put("id","D1").put("verdict","MISSING").put("rationale","The recorded flow has no duplicate-handling step.")
                .putArray("pointers").add("/analysis/relationSearchReport/functionalFlows");
        criteria.addObject().put("id","P1").put("verdict","SUPPORTED").put("rationale","The same object is handed to its recipient.")
                .putArray("pointers").add("/analysis/relationSearchReport/functionalFlows/0");
        JSON.writeValue(temp.resolve("2/independent-review.json").toFile(),review);
        return review;
    }
}
