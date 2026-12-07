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
    void recordsAnExplicitlyDeferredMethodWithItsOriginalOffsetsOnly() {
        String prefix = "Stillstand 🕑. ";
        for (String method : List.of("Wie das Saatgut verpackt wird, bleibt offen.",
                "How the concert programme will be printed remains undecided.",
                "How the samples are numbered remains open.",
                "How unfortunate that the delivery method remains undecided.",
                "Der Ausschuss hat noch nicht entschieden, wie die Eintrittskarten gedruckt werden.",
                "The art centre has yet to specify how catalogues are bound.",
                "Ungeklärt bleibt, wie das Saatgut gereinigt wird.",
                "It is an open question how the script will be selected.")) {
            String original = prefix + method + " Record the result.";
            var trace = RequirementEvidenceRegister.freeze(original, Map.of(), null, "").getOutcomeTrace();
            assertEquals(List.of(new RequirementOutcomeTrace.SourceDecision(prefix.length(), prefix.length() + method.length(), method)),
                    trace.sourceDecisions(), method);
            assertEquals(List.of(), trace.outcomes(), method);
            assertEquals(original, DeferredDesignChoice.catalogueWording(original), method);
        }
        for (String sentence : List.of("Wie das Saatgut verpackt wird, ist abschließend festgelegt.",
                "How the concert programme will be printed has already been decided.",
                "How nice that the garden remains open.", "Wie vereinbart, bleibt die Tür offen.",
                "Nicht ungeklärt ist, wie das Saatgut verpackt wird.",
                "It is no longer an open question how our script was selected.")) {
            var trace = RequirementEvidenceRegister.freeze(sentence, Map.of(), null, "").getOutcomeTrace();
            assertEquals(List.of(), trace.sourceDecisions(), sentence);
        }
    }

    @Test
    void reportsUnresolvedProcurementLimitsWithTheExactWording() {
        for (String decision : List.of("Die örtlichen Wertgrenzen bleiben offen.",
                "The local procurement thresholds remain unspecified.")) {
            String prefix = "Bewertungsbericht 📄. ";
            var trace = RequirementEvidenceRegister.freeze(prefix + decision, Map.of(), null, "").getOutcomeTrace();
            assertEquals(List.of(new RequirementOutcomeTrace.SourceDecision(prefix.length(), prefix.length() + decision.length(), decision)),
                    trace.sourceDecisions());
        }
        for (String settled : List.of("Die örtlichen Wertgrenzen bleiben gültig.",
                "The local procurement office remains open.", "Die Wertgrenzen bleiben offen, falls der Ausschuss zustimmt.")) {
            assertEquals(List.of(), RequirementEvidenceRegister.freeze(settled, Map.of(), null, "").getOutcomeTrace().sourceDecisions());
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
