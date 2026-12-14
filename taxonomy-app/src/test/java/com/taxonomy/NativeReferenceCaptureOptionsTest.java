package com.taxonomy;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class NativeReferenceCaptureOptionsTest {
    @Test
    void captureRecognizesSourceBoundDesignWithoutCatalogueNodes() {
        String original = "A receiver checks the serial number.";
        var design = new com.taxonomy.dto.FunctionalDesign(com.taxonomy.identity.StableIdentityHash.sha256(original),
                com.taxonomy.dto.FunctionalDesign.Status.PARTIAL, List.of(), List.of(),
                List.of("Which receiver is responsible?"), List.of());
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        var analysis = mapper.createObjectNode();
        assertThat(NativeReferencePortfolioSessionTest.hasSourceBoundDesign(analysis, original)).isFalse();
        analysis.set("functionalDesign", mapper.valueToTree(design));
        assertThat(NativeReferencePortfolioSessionTest.hasSourceBoundDesign(analysis, original)).isTrue();
        assertThat(NativeReferencePortfolioSessionTest.hasSourceBoundDesign(analysis, original + " A changed requirement.")).isFalse();
    }

    @Test
    void versionCountAndSliceCountCanBeSelectedIndependently() {
        assertThat(NativeReferencePortfolioSessionTest.sliceLimit(null, true)).isOne();
        assertThat(NativeReferencePortfolioSessionTest.sliceLimit(null, false)).isEqualTo(4);
        assertThat(NativeReferencePortfolioSessionTest.sliceLimit("4", true)).isEqualTo(4);
        assertThat(NativeReferencePortfolioSessionTest.sliceLimit("8", true)).isEqualTo(8);
        assertThat(NativeReferencePortfolioSessionTest.sliceLimit("1", false)).isOne();
        for (String invalid : List.of("", "0", "-1", "100000", "unlimited")) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> NativeReferencePortfolioSessionTest.sliceLimit(invalid, true));
        }
    }

    @Test
    void ordinaryAndCandidateCapturesUseSeparateNativeAdmissionRequests() {
        var ordinary = NativeReferencePortfolioSessionTest.analysisRequest(21, false, false);
        assertThat(ordinary).containsEntry("maxArchitectureNodes", 50)
                .containsEntry("requirementVersionId", 21L)
                .doesNotContainKeys("model", "candidateReview");

        var candidate = NativeReferencePortfolioSessionTest.analysisRequest(21, true, false);
        assertThat(candidate).containsEntry("candidateReview", true)
                .containsEntry("maxArchitectureNodes", 48)
                .containsEntry("requirementVersionId", 21L)
                .containsEntry("model", Map.of("scope", Map.of("taxonomyRoots", List.of("BP", "IP", "UA"),
                        "mode", "FULL", "architectureFragments", false)));
        assertThat(candidate.get("idempotencyKey")).isNotEqualTo(ordinary.get("idempotencyKey"));
    }
    @Test
    void fragmentOptionKeepsTheSelectedAnalysisAndRoots() {
        var candidate = NativeReferencePortfolioSessionTest.analysisRequest(21, true, true);
        assertThat(candidate).containsEntry("candidateReview", true).containsEntry("model",
                Map.of("scope", Map.of("taxonomyRoots", List.of("BP", "IP", "UA"),
                        "mode", "FULL", "architectureFragments", true)));
        var ordinary = NativeReferencePortfolioSessionTest.analysisRequest(21, false, true);
        assertThat(ordinary).doesNotContainKey("candidateReview").containsEntry("model",
                Map.of("scope", Map.of("taxonomyRoots", List.of(),
                        "mode", "FULL", "architectureFragments", true)));
    }

    @Test
    void explicitSourcePilotRootsReachTheJobWithOrWithoutFragmentReview() {
        for (boolean fragments : List.of(true, false)) {
            var requested = NativeReferencePortfolioSessionTest.analysisRequest(21, true, fragments, "CR, BR");
            assertThat(requested).containsEntry("model", Map.of("scope", Map.of(
                    "taxonomyRoots", List.of("CR", "BR"), "mode", "FULL", "architectureFragments", fragments)));
        }
        for (String invalid : List.of("CR,CR", "CR,", " ", "UNKNOWN"))
            assertThatIllegalArgumentException().isThrownBy(() ->
                    NativeReferencePortfolioSessionTest.analysisRequest(21, true, true, invalid));
    }

    @Test
    void selectedArchitecturePinsReachNativeAdmissionWithoutCreatingOrganizationInput() {
        String commit = "a".repeat(40);
        var pinned = NativeReferencePortfolioSessionTest.analysisRequest(21, true, true, "UA,CR", commit, 7L);
        assertThat(pinned).containsEntry("model", Map.of("scope", Map.of("taxonomyRoots", List.of("UA", "CR"),
                "mode", "FULL", "architectureFragments", true), "expectedCommit", commit, "expectedSemanticRevision", 7L));
        var revisionOnly = NativeReferencePortfolioSessionTest.analysisRequest(21, false, false, null, null, 0L);
        assertThat(revisionOnly).containsEntry("model", Map.of("scope", Map.of("taxonomyRoots", List.of(),
                "mode", "FULL", "architectureFragments", false), "expectedSemanticRevision", 0L));
        for (String invalid : List.of("", "HEAD", "A".repeat(40), "a".repeat(39)))
            assertThatIllegalArgumentException().isThrownBy(() ->
                    NativeReferencePortfolioSessionTest.analysisRequest(21, true, true, "UA,CR", invalid, null));
        assertThatIllegalArgumentException().isThrownBy(() ->
                NativeReferencePortfolioSessionTest.analysisRequest(21, true, true, "UA,CR", commit, -1L));
    }

}
