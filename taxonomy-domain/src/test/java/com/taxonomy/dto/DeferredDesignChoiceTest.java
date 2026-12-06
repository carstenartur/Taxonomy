package com.taxonomy.dto;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DeferredDesignChoiceTest {
    @Test
    void retainsAChoiceInTheTraceWithExactUtf16OffsetsAndKeepsBothAdjacentDutiesSearchable() {
        String first = "The registry checks the seal 🗂. ";
        String decision = "The export format for the register is not yet specified.";
        String last = "Accepted items must be recorded.";
        String original = first + decision + " " + last;
        assertEquals(first + last, DeferredDesignChoice.catalogueWording(original));
        var trace = RequirementEvidenceRegister.freeze(original, Map.of(), null, "").getOutcomeTrace();
        assertEquals(List.of(new RequirementOutcomeTrace.SourceDecision(first.length(), first.length() + decision.length(), decision)),
                trace.sourceDecisions());
    }

    @Test
    void distinguishAnOpenPhysicalChannelFromAnOpenChoiceOfCommunicationChannelInTheReport() {
        String first = "Der Kanal zum Hafen ist noch offen. Die Rechnung ist noch offen. ";
        for (String decision : List.of("Der Kommunikationskanal bleibt offen.",
                "Der Übertragungskanal zur Buchhaltung ist noch offen.",
                "Der Datenkanal ist noch offen.", "Der Informationskanal ist noch offen.")) {
            var trace = RequirementEvidenceRegister.freeze(first + decision, Map.of(), null, "").getOutcomeTrace();
            assertEquals(List.of(new RequirementOutcomeTrace.SourceDecision(first.length(), first.length() + decision.length(), decision)),
                    trace.sourceDecisions(), decision);
        }
    }

    @Test
    void retainsObligationsPhysicalStateAndMixedOrConditionalDecisions() {
        for (String wording : List.of(
                "Das Dateiformat muss nach der Prüfung festgelegt werden.",
                "Das Dateiformat ist noch offen, aber der Bericht muss alle Beträge enthalten.",
                "Die Tür zum Magazin ist noch offen.",
                "Das Dateiformat ist PDF.",
                "Wenn der Ausschuss dies verlangt, wird das Dateiformat später gewählt.",
                "Der Kanal zum Hafen ist noch offen.",
                "Die Rechnung ist noch offen.",
                "Wie erhält die Buchhaltung die Meldung?",
                "Der Übertragungsweg zur Buchhaltung ist noch offen, aber die Meldung muss eindeutig bleiben.",
                "Die Buchhaltung muss den Übertragungsweg zum Lager festlegen.",
                "Wer den Übertragungsweg festlegt, ist noch offen.",
                "The committee must choose the export format later.",
                "The notification channel remains open.",
                "Publish the access decision later.",
                "The valve must remain open.",
                "The data format is open source.")) {
            assertEquals(wording, DeferredDesignChoice.catalogueWording(wording), wording);
        }
    }
}
