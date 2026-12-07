package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.relations.RelationSearchProtocol;
import com.taxonomy.analysis.relations.RequirementRelationSearchService;
import com.taxonomy.analysis.service.PromptTemplateService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortfolioFingerprintServiceTest {

    private static final String EMPTY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    private static final RelationSearchProtocol.Templates BEFORE_HANDOFFS =
            new RelationSearchProtocol.Templates(null, null, null, true, true, true);

    @Test
    void nullContentUsesTheCanonicalEmptyPayloadFingerprint() {
        PortfolioFingerprintService service =
                new PortfolioFingerprintService(null, null);

        assertEquals(EMPTY_SHA256, service.contentFingerprint(null));
        assertEquals(service.contentFingerprint(""), service.contentFingerprint(null));
    }

    @Test
    void portfolioPromptFingerprintBindsShippedRelationInstructions() {
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        var service = new PortfolioFingerprintService(null, templates);
        // Without overrides the old portfolio fingerprint used the same content as the scoring fingerprint.
        String previousInput = templates.analysisFingerprintTemplates(false).entrySet().stream()
                .map(entry -> entry.getKey() + '\u001f' + entry.getValue() + "\n")
                .collect(Collectors.joining());

        assertNotEquals(service.contentFingerprint(previousInput), service.promptFingerprint(),
                "Older snapshot identities did not include the shipped relation policy");
    }

    @Test
    void defaultPortfolioSnapshotsRecordTheHandoffPolicyChangeWithoutChangingHistoricalRecovery() {
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        var fingerprints = new PortfolioFingerprintService(null, templates);
        var relations = relationService(templates);
        var current = relations.captureRelationTemplates();
        String currentPolicy = templates.analysisFingerprintTemplates(true).get("relation-prompt-policy");

        assertEquals(Boolean.TRUE, current.functionalHandoffs());
        assertTrue(currentPolicy.contains("/functional-handoffs-v3="));
        assertEquals(RelationSearchProtocol.promptPolicyFingerprint(current), currentPolicy);
        assertEquals(RelationSearchProtocol.promptPolicyFingerprint(), currentPolicy);
        assertNotEquals(beforeHandoffsFingerprint(templates, fingerprints), fingerprints.promptFingerprint(),
                "SnapshotDiff must identify changed prompts for fresh handoff-enabled analyses");

        var beforeResultSideSearch = new RelationSearchProtocol.Templates(current.sources(), current.navigate(), current.verify(),
                current.questionOwnership(), current.conditionalRootNavigation(), current.compactInstructions(), true, true);
        assertTrue(currentPolicy.contains("/result-side-search-v2="));
        assertFalse(currentPolicy.contains("/result-side-search-v1="));
        assertFalse(RelationSearchProtocol.promptPolicyFingerprint(beforeResultSideSearch).contains("/result-side-search-"));
        assertEquals(beforeResultSideSearch, relations.captureRelationTemplates(
                AnalysisCheckpointSession.digest(relations.recoveryPolicyFingerprint(beforeResultSideSearch))));

        var priorHandoffs = new RelationSearchProtocol.Templates(current.sources(), current.navigate(), current.verify(),
                current.questionOwnership(), current.conditionalRootNavigation(), current.compactInstructions(), true);
        assertTrue(currentPolicy.contains("/handoff-branches-v1="));
        assertFalse(RelationSearchProtocol.promptPolicyFingerprint(priorHandoffs).contains("/handoff-branches-v1="));
        assertEquals(priorHandoffs, relations.captureRelationTemplates(
                AnalysisCheckpointSession.digest(relations.recoveryPolicyFingerprint(priorHandoffs))));

        var previous = new RelationSearchProtocol.Templates(current.sources(), current.navigate(), current.verify(),
                current.questionOwnership(), current.conditionalRootNavigation(), current.compactInstructions());
        String saved = AnalysisCheckpointSession.digest(relations.recoveryPolicyFingerprint(previous));
        assertEquals(previous, relations.captureRelationTemplates(saved),
                "A historical worker must still reconstruct its original instructions");
    }

    @Test
    void authoredRelationsKeepTheirPreviousPortfolioIdentityAndScoringRemainsIndependent() {
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        var fingerprints = new PortfolioFingerprintService(null, templates);
        var relations = relationService(templates);
        var scoring = templates.analysisFingerprintTemplates(false);

        for (String phase : List.of("relation-sources", "relation-navigate", "relation-verify")) {
            String authored = "Preserve the operator's " + phase + " instructions.";
            templates.setTemplate(phase, authored);
            var current = relations.captureRelationTemplates();
            String policy = templates.analysisFingerprintTemplates(true).get("relation-prompt-policy");
            assertNull(current.functionalHandoffs());
            assertEquals(RelationSearchProtocol.promptPolicyFingerprint(current), policy);
            assertEquals(RelationSearchProtocol.promptPolicyFingerprint(BEFORE_HANDOFFS), policy);
            assertEquals(beforeHandoffsFingerprint(templates, fingerprints), fingerprints.promptFingerprint(),
                    "Existing authored prompts must retain their pre-handoff snapshot identity");
            assertEquals(scoring, templates.analysisFingerprintTemplates(false));

            String saved = fingerprints.promptFingerprint();
            templates.setTemplate(phase, authored + " Apply the revised operator policy.");
            assertNotEquals(saved, fingerprints.promptFingerprint());
            assertEquals(scoring, templates.analysisFingerprintTemplates(false));
            templates.resetTemplate(phase);
        }
    }

    private static RequirementRelationSearchService relationService(PromptTemplateService templates) {
        var relations = new RequirementRelationSearchService(null, null, null, null);
        ReflectionTestUtils.setField(relations, "promptTemplates", templates);
        return relations;
    }

    /** Reconstruct the public portfolio identity before handoff guidance was introduced. */
    private static String beforeHandoffsFingerprint(PromptTemplateService templates, PortfolioFingerprintService service) {
        var former = new TreeMap<>(templates.analysisFingerprintTemplates(true));
        former.put("relation-prompt-policy", RelationSearchProtocol.promptPolicyFingerprint(BEFORE_HANDOFFS));
        return service.contentFingerprint(former.entrySet().stream()
                .map(entry -> entry.getKey() + '\u001f' + entry.getValue() + "\n")
                .collect(Collectors.joining()));
    }
}
