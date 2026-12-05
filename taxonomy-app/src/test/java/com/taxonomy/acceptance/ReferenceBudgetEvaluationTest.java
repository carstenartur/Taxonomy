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
                new ReferenceRelayEvidence.Receipt("A", start.minusSeconds(1), start.plusSeconds(3), true, true),
                new ReferenceRelayEvidence.Receipt("A", start.plusSeconds(1), start.plusSeconds(4), true, false),
                new ReferenceRelayEvidence.Receipt("A", start.plusSeconds(2), start.plusSeconds(3), false, true),
                new ReferenceRelayEvidence.Receipt("B", start.plusSeconds(3), start.plusSeconds(5), true, true),
                new ReferenceRelayEvidence.Receipt("A", start.plusSeconds(5), start.plusSeconds(11), true, true));
        var measured = ReferenceRelayEvidence.measure(receipts, "A", start, start.plusSeconds(10));
        assertThat(measured.path("sourceBoundRelayWaitMs").asLong()).isEqualTo(9000);
        assertThat(measured.path("completedRequestsContainingExactSource").asInt()).isEqualTo(1);
        assertThat(measured.path("deliveredRequestsContainingExactSource").asInt()).isZero();
        assertThat(measured.path("otherReceiptsOverlappingWindow").asInt()).isOne();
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
