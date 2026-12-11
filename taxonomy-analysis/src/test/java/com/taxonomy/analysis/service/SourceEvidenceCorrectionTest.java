package com.taxonomy.analysis.service;

import com.taxonomy.analysis.assessment.AssessmentSourceSpans;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.RequirementNodeAssessment;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Real wire decoding: a source correction must account for each rejected duty, not merely its row count. */
class SourceEvidenceCorrectionTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String STORAGE = "Das Amt muss die Akte speichern.";
    private static final String RELEASE = "Das Amt muss die Akte freigeben.";
    private static final String SOURCE = STORAGE + " " + RELEASE;
    private static final String CODE = "CP-1";

    @Test void duplicateStorageCannotReplaceTheRejectedReleaseDuty() {
        var storage = claim(STORAGE, "Das Amt");
        var duplicate = new LinkedHashMap<>(storage);
        duplicate.put("rationale", "A second explanation of the same storage function.");
        var requests = new AtomicInteger();

        var failure = assertThrows(IllegalArgumentException.class, () -> correct(
                response(storage, claim(RELEASE, "The authority")), response(storage, duplicate), requests));

        assertTrue(failure.getMessage().contains("rejected assessment"));
        assertEquals(1, requests.get(), "Only one corrective provider request is admitted");
    }

    @Test void theActualReleaseDutyCanBeRepairedWithoutLosingStorage() throws Exception {
        var storage = claim(STORAGE, "Das Amt");
        var requests = new AtomicInteger();
        var result = correct(response(storage, claim(RELEASE, "The authority")),
                response(storage, claim(RELEASE, "Das Amt")), requests);

        assertEquals(List.of(STORAGE, RELEASE), result.nodeAssessments().get(CODE).stream()
                .map(assessment -> assessment.duty().quote()).toList());
        assertEquals("Das Amt", result.nodeAssessments().get(CODE).getLast().duty().actor());
        assertEquals(1, requests.get());
    }

    @Test void anOpenAssessmentMustIdentifyTheRejectedReleasePassage() throws Exception {
        var storage = claim(STORAGE, "Das Amt");
        for (String status : List.of("UNRESOLVED", "NOT_APPLICABLE")) {
            var requests = new AtomicInteger();
            var result = correct(response(storage, claim(RELEASE, "The authority")),
                    response(storage, disposition(RELEASE, status)), requests);

            var release = result.nodeAssessments().get(CODE).getLast();
            assertEquals(RELEASE, release.requirementQuote());
            assertEquals(RequirementNodeAssessment.EvidenceStatus.valueOf(status), release.evidenceStatus());
            assertNull(release.duty());
            assertEquals(1, requests.get());
        }
    }

    @Test void anOpenStorageAssessmentCannotStandInForTheRejectedRelease() {
        var storage = claim(STORAGE, "Das Amt");
        var requests = new AtomicInteger();

        assertThrows(IllegalArgumentException.class, () -> correct(
                response(storage, claim(RELEASE, "The authority")),
                response(storage, disposition(STORAGE, "UNRESOLVED")), requests));
        assertEquals(1, requests.get());
    }

    @Test void oneReleaseRepairCannotAccountForTwoRejectedClaims() {
        var first = claim(RELEASE, "The authority");
        var second = claim(RELEASE, "The department");
        var requests = new AtomicInteger();

        assertThrows(IllegalArgumentException.class, () -> correct(response(first, second),
                response(claim(RELEASE, "Das Amt"), claim(STORAGE, "Das Amt")), requests));
        assertEquals(1, requests.get());
    }

    @Test void selectedReleaseQuoteSurvivesAFieldErrorWithoutBeingReattributed() throws Exception {
        var selected = claim(RELEASE, "The authority");
        var duty = new LinkedHashMap<String, Object>();
        duty.put("sourceId", AssessmentSourceSpans.offer(SOURCE).selectionId());
        duty.put("kind", "FUNCTION");
        duty.put("quote", "S2");
        duty.put("actor", "The authority");
        duty.put("object", "[11,12]");
        duty.put("condition", null);
        duty.put("requiredEvidence", "Verify: " + RELEASE);
        selected.put("duty", duty);
        var requests = new AtomicInteger();

        assertThrows(IllegalArgumentException.class, () -> correct(response(selected),
                response(claim(STORAGE, "Das Amt")), requests));
        var result = correct(response(selected), response(disposition(RELEASE, "UNRESOLVED")), requests);
        assertEquals(RELEASE, result.nodeAssessments().get(CODE).getFirst().requirementQuote());
        assertEquals(2, requests.get(), "Each independent attempt gets at most one correction");
    }

    @Test void repairingOneSelectedFieldMustPreserveOtherValidFieldSelections() throws Exception {
        var rejected = claim(RELEASE, "The authority");
        var duty = new LinkedHashMap<String, Object>();
        duty.put("sourceId", AssessmentSourceSpans.offer(SOURCE).selectionId());
        duty.put("kind", "FUNCTION"); duty.put("quote", "S2");
        duty.put("actor", "The authority"); duty.put("object", List.of(11, 12));
        duty.put("condition", null); duty.put("requiredEvidence", "Verify: " + RELEASE);
        rejected.put("duty", duty);
        var dropped = claim(RELEASE, "Das Amt");
        @SuppressWarnings("unchecked")
        var incompleteDuty = new LinkedHashMap<>((Map<String, Object>) dropped.get("duty"));
        incompleteDuty.put("object", ""); dropped.put("duty", incompleteDuty);
        var requests = new AtomicInteger();

        assertThrows(IllegalArgumentException.class, () -> correct(response(rejected), response(dropped), requests));
        var result = correct(response(rejected), response(claim(RELEASE, "Das Amt")), requests);
        assertEquals("die Akte", result.nodeAssessments().get(CODE).getFirst().duty().object());
        assertEquals(2, requests.get());
    }

    @Test void repeatedFieldWordingMustKeepTheSelectedOccurrence() throws Exception {
        String source = "Das Amt muss die Akte neben die Akte legen.";
        var assessment = claim(source, "The authority");
        assessment.put("requirementQuote", source);
        var selected = new LinkedHashMap<String, Object>();
        selected.put("sourceId", AssessmentSourceSpans.offer(source).selectionId());
        selected.put("kind", "FUNCTION"); selected.put("quote", "S1");
        selected.put("actor", "The authority"); selected.put("object", "[7,8]");
        selected.put("condition", null); selected.put("requiredEvidence", "Verify the selected object.");
        assessment.put("duty", selected);
        var repaired = new LinkedHashMap<>(assessment);
        var correctedDuty = new LinkedHashMap<>(selected);
        correctedDuty.put("actor", "[1,2]"); correctedDuty.put("object", "[4,5]");
        repaired.put("duty", correctedDuty);
        var requests = new AtomicInteger();

        assertThrows(IllegalArgumentException.class, () -> correct(source, response(assessment), response(repaired), requests));
        correctedDuty.put("object", "[7,8]");
        var result = correct(source, response(assessment), response(repaired), requests);
        assertEquals(source.lastIndexOf("die Akte"), result.nodeAssessments().get(CODE).getFirst().duty().selection().objectStart());
        assertEquals(2, requests.get());
    }

    @Test void aSharedBroadQuoteNeedsTheRejectedCriterionForAnAttributableOpenAssessment() throws Exception {
        var storage = claim(STORAGE, "Das Amt");
        var release = claim(RELEASE, "The authority");
        for (var assessment : List.of(storage, release)) {
            @SuppressWarnings("unchecked")
            var duty = new LinkedHashMap<>((Map<String, Object>) assessment.get("duty"));
            duty.put("quote", SOURCE);
            assessment.put("duty", duty);
        }
        var open = disposition(SOURCE, "UNRESOLVED");
        var requests = new AtomicInteger();
        assertThrows(IllegalArgumentException.class, () -> correct(response(storage, release),
                response(storage, open), requests));

        open.put("rationale", "Still unresolved for this rejected claim. Verify: " + RELEASE);
        var result = correct(response(storage, release), response(storage, open), requests);
        assertEquals(2, result.nodeAssessments().get(CODE).size());
        assertTrue(result.nodeAssessments().get(CODE).getLast().rationale().contains("Verify: " + RELEASE));
        assertEquals(2, requests.get());
    }

    @Test void aForeignSelectionCannotBeReboundToAnOtherwiseValidSourceQuote() {
        var rejected = claim(RELEASE, "The authority");
        var duty = new LinkedHashMap<String, Object>();
        duty.put("sourceId", "0".repeat(64));
        duty.put("quote", "S2");
        duty.put("kind", "FUNCTION");
        duty.put("actor", null); duty.put("object", null); duty.put("condition", null);
        duty.put("requiredEvidence", "Verify: " + RELEASE);
        rejected.put("duty", duty);
        var requests = new AtomicInteger();

        assertThrows(IllegalArgumentException.class, () -> correct(response(rejected),
                response(disposition(RELEASE, "UNRESOLVED")), requests));
        assertEquals(1, requests.get());
    }

    @Test void quoteAccessRetainsTheExistingSourceAndSentenceBounds() {
        var offer = AssessmentSourceSpans.offer(SOURCE);
        var quote = offer.selectedQuote(offer.selectionId(), "[8,14]");
        assertEquals(RELEASE, quote.exactText());
        assertEquals(SOURCE.indexOf(RELEASE), quote.start());
        assertThrows(IllegalArgumentException.class, () -> offer.selectedQuote("foreign", "S2"));
        assertThrows(IllegalArgumentException.class, () -> offer.selectedQuote(offer.selectionId(), "[6,10]"));
        assertThrows(IllegalArgumentException.class, () -> offer.selectedQuote(offer.selectionId(), "[8,15]"));
    }

    private static LlmService.ScoreParseResult correct(String original, String corrected, AtomicInteger requests)
            throws Exception {
        return correct(SOURCE, original, corrected, requests);
    }

    private static LlmService.ScoreParseResult correct(String source, String original, String corrected, AtomicInteger requests)
            throws Exception {
        var node = new TaxonomyNode();
        node.setCode(CODE); node.setTaxonomyRoot("CP"); node.setParentCode("CP"); node.setNameEn("Record handling");
        var parser = new LlmResponseParser(JSON);
        return SourceEvidenceCorrection.decode(new LlmCallDetail(), original,
                new SourceEvidenceCorrection.Context("Original prompt", source, List.of(CODE)), prompt -> {
                    requests.incrementAndGet();
                    return corrected;
                }, raw -> parser.parseScoreParseResult(raw, List.of(node), 100,
                        ScoreAssessmentKind.CHILD_BUDGET, source));
    }

    @SafeVarargs
    private static String response(Map<String, Object>... claims) {
        return JSON.writeValueAsString(Map.of(CODE, Map.of("score", 100, "reason", "Candidate contribution",
                "assessments", List.of(claims))));
    }

    private static Map<String, Object> disposition(String quote, String status) {
        var assessment = claim(quote, "Das Amt");
        assessment.put("requirementQuote", quote);
        assessment.put("duty", null);
        assessment.put("evidenceStatus", status);
        assessment.put("rationale", "The contribution of this specific source duty needs review.");
        if (status.equals("UNRESOLVED")) {
            assessment.put("question", "Which component provides this source duty?");
            assessment.put("questionOwner", "ARCHITECTURE");
        }
        return assessment;
    }

    private static Map<String, Object> claim(String dutyQuote, String actor) {
        return new LinkedHashMap<>(Map.ofEntries(
                Map.entry("requirementQuote", SOURCE), Map.entry("subjectKinds", List.of("PROCESS")),
                Map.entry("requirementKinds", List.of("FUNCTIONAL")), Map.entry("contributionType", "DIRECT_SUBJECT"),
                Map.entry("evidenceStatus", "SUPPORTED"), Map.entry("evidenceBasis", "EXPLICIT"),
                Map.entry("necessity", "REQUIRED"), Map.entry("scope", "DELIVERY"), Map.entry("condition", ""),
                Map.entry("rationale", "The source requires this function."), Map.entry("question", ""),
                Map.entry("duty", Map.of("quote", dutyQuote, "kind", "FUNCTION", "actor", actor,
                        "object", "die Akte", "condition", "", "requiredEvidence", "Verify: " + dutyQuote))));
    }
}
