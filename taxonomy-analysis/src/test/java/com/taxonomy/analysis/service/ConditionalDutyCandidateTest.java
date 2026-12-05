package com.taxonomy.analysis.service;

import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementEvidenceRegister;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConditionalDutyCandidateTest {
    private static List<RequirementDuty> candidates(String original) {
        var register = RequirementEvidenceRegister.freeze(original, Map.of(), null, "");
        register.requireSource(original);
        return register.duties();
    }

    @Test void retainsBothSidesOfABusinessThresholdAndTheChangedStateWithoutDesignEvidence() {
        var sentences = List.of("For batches up to four items the clerk can release the shipment.",
                "For batches above four items a supervisor must approve shipment.",
                "Changing the batch invalidates its approval.",
                "Only after approval may the clerk dispatch it.");
        String original = String.join(" ", sentences);
        var duties = candidates(original);
        assertEquals(sentences, duties.stream().map(duty -> duty.span().exactText()).toList());
        for (var duty : duties) {
            assertEquals(RequirementDuty.Origin.SOURCE_CANDIDATE, duty.origin());
            assertEquals(RequirementDuty.Kind.CONSTRAINT, duty.kind());
            assertEquals(RequirementDuty.State.OPEN, duty.state());
            assertTrue(duty.witnessIndices().isEmpty());
        }
    }

    @Test void keepsOpenDesignQuestionsAndQualityTargetsDistinctFromBranchRules() {
        String text = "Ob ab vier Einträgen eine Rückfrage erfolgen muss, ist noch offen. "
                + "Ist eine Frist von 30 Tagen vorgesehen? At most 200 ms.";
        var duties = candidates(text);
        assertEquals(1, duties.size());
        assertEquals("At most 200 ms.", duties.getFirst().span().exactText());
        assertEquals(RequirementDuty.Kind.QUALITY, duties.getFirst().kind());
    }

    @Test void keepsExplicitPermissionsAndDoesNotInferThemFromPredictions() {
        var permissions = List.of("Mit Genehmigung darf der Hausdienst eine Kopie anfordern.",
                "Extern dürfen Beschäftigte die Zusammenfassung abrufen.",
                "The clerk is permitted to request a copy.");
        String text = String.join(" ", permissions) + " Without cooling the motor may stop. "
                + "Vermutlich dürfte sich der Vorgang verzögern.";
        var duties = candidates(text);
        assertEquals(permissions, duties.stream().map(duty -> duty.span().exactText()).toList());
        assertTrue(duties.stream().allMatch(duty -> duty.kind() == RequirementDuty.Kind.CONSTRAINT
                && duty.origin() == RequirementDuty.Origin.SOURCE_CANDIDATE && duty.state() == RequirementDuty.State.OPEN));
    }

    @Test void retainsTheWholeConditionalAndDoesNotTurnAnOfferIntoAuthorization() {
        String original = "Wird ein Platz frei, erhält die nächste Person eine Einladung. "
                + "Die Einladung allein erzeugt keine Mitgliedschaft.";
        var duties = candidates(original);
        assertEquals(List.of("Wird ein Platz frei, erhält die nächste Person eine Einladung.",
                "Die Einladung allein erzeugt keine Mitgliedschaft."), duties.stream().map(duty -> duty.span().exactText()).toList());
        assertTrue(duties.stream().allMatch(duty -> duty.state() == RequirementDuty.State.OPEN));
    }
}
