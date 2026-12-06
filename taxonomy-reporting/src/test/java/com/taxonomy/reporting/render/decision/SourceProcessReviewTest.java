package com.taxonomy.reporting.render.decision;

import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.dto.SourceProcessReview;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class SourceProcessReviewTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void explicitStockroomBranchesKeepTheirSeparateRecipientsWithoutInventingAnImplementation() {
        String original = "Ein Paket 📦 ist eingetroffen. Die Werkstatt sendet dem Lager den Prüfschein. "
                + "Wenn die Ware fehlt, schickt das Lager die Fehlmeldung an die Disposition. "
                + "Andernfalls schickt das Lager der Kommissionierung den Auftrag.";
        var register = RequirementEvidenceRegister.freeze(original, Map.of(), null, "");
        var review = register.getSourceProcessReview();
        assertThat(review.sourceSha256()).isEqualTo(register.sourceSha256());
        assertThat(review.clauses()).extracting(SourceProcessReview.Clause::kind).containsExactly(
                SourceProcessReview.Kind.TRANSFER, SourceProcessReview.Kind.CONDITION, SourceProcessReview.Kind.OTHERWISE);
        var first = review.clauses().get(0);
        assertThat(first.transfer().sender().text(original)).isEqualTo("Die Werkstatt");
        assertThat(first.transfer().recipient().text(original)).isEqualTo("dem Lager");
        assertThat(first.transfer().object().text(original)).isEqualTo("den Prüfschein");
        var guarded = review.clauses().get(1);
        assertThat(guarded.condition().text(original)).isEqualTo("Wenn die Ware fehlt");
        assertThat(guarded.transfer().recipient().text(original)).isEqualTo("die Disposition");
        assertThat(guarded.transfer().object().text(original)).isEqualTo("die Fehlmeldung");
        var alternative = review.clauses().getLast();
        assertThat(alternative.alternativeTo()).isEqualTo(guarded.span().start());
        assertThat(alternative.transfer().sender().text(original)).isEqualTo("das Lager");
        assertThat(alternative.transfer().recipient().text(original)).isEqualTo("der Kommissionierung");
        assertThat(alternative.transfer().object().text(original)).isEqualTo("den Auftrag");
        assertThat(register.witnesses()).isEmpty();
        assertThat(register.getOutcomeTrace().outcomes()).isEmpty();
        var historical = new RequirementEvidenceRegister(6, register.sourceSha256(), register.passages(),
                List.of(), "", register.duties());
        assertThat(JSON.readTree(JSON.writeValueAsBytes(historical)).has("sourceProcessReview")).isFalse();
        assertThat(historical.getOutcomeTrace()).isEqualTo(register.getOutcomeTrace());
        var saved = JSON.readValue(JSON.writeValueAsBytes(register), RequirementEvidenceRegister.class);
        assertThat(saved.getSourceProcessReview()).isEqualTo(review);
    }

    @Test
    void negativesPossibilitiesUnknownEndpointsAndNonAdjacentAlternativesRemainOpen() {
        for (String source : List.of("Die Werkstatt sendet dem Lager den Prüfschein nicht.",
                "Die Werkstatt kann den Prüfschein an das Lager senden.", "Die Werkstatt malt den Namen an die Wand.",
                "The lab may send the report to the clerk.", "The lab sends the report.", "Sends the report to the clerk.")) {
            assertThat(RequirementEvidenceRegister.freeze(source, Map.of(), null, "").getSourceProcessReview()).as(source).isNull();
        }
        String source = "If the address is valid, the registry sends the notice to the requester. "
                + "The office changes its opening hours. Otherwise the registry returns the form to the clerk.";
        var clauses = RequirementEvidenceRegister.freeze(source, Map.of(), null, "").getSourceProcessReview().clauses();
        assertThat(clauses).hasSize(2);
        assertThat(clauses.getFirst().transfer().recipient().text(source)).isEqualTo("the requester");
        assertThat(clauses.getLast().alternativeTo()).isNull();
        var complex = RequirementEvidenceRegister.freeze(
                "If the clerk knows if the room is ready, the clerk sends the permit to the tenant. Otherwise the tenant waits.",
                Map.of(), null, "").getSourceProcessReview().clauses();
        assertThat(complex.getFirst().action()).isNull();
        assertThat(complex.getLast().alternativeTo()).isNull();
    }

    @Test
    void longRequirementsRetainLateFindingsAndDiscloseAnyUnexaminedSentences() {
        String source = "This is contextual information. ".repeat(550)
                + "A".repeat(4500) + ". The clerk sends the notice to the tenant.";
        var review = RequirementEvidenceRegister.freeze(source, Map.of(), null, "").getSourceProcessReview();
        assertThat(review.clauses()).hasSize(1);
        assertThat(review.clauses().getFirst().transfer().recipient().text(source)).isEqualTo("the tenant");
        assertThat(review.unexaminedSentences()).isOne();
        var limited = RequirementEvidenceRegister.freeze("The clerk sends the notice to the tenant. ".repeat(131),
                Map.of(), null, "").getSourceProcessReview();
        assertThat(limited.clauses()).hasSize(128);
        assertThat(limited.unexaminedSentences()).isEqualTo(3);
    }
}
