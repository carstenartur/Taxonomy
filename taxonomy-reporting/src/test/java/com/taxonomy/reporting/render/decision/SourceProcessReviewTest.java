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
    void locationsNestedConditionsAndModifiersDoNotAnchorAnOtherwiseBranch() {
        String location = "Bei der Eingangsstelle liegt der Antrag, den die Sachbearbeitung prüft. "
                + "Andernfalls wird der Antrag zurückgegeben.";
        var local = RequirementEvidenceRegister.freeze(location, Map.of(), null, "").getSourceProcessReview().clauses();
        assertThat(local).hasSize(1);
        assertThat(local.getFirst().alternativeTo()).isNull();
        for (String source : List.of("When the office knows when the letter arrived, the clerk returns the form to the sender. ",
                "If the office opens once the key arrives, the clerk returns the form to the sender. ",
                "Wenn die Stelle öffnet sobald der Schlüssel eintrifft, sendet die Stelle dem Lager das Protokoll. ")) {
            var nested = RequirementEvidenceRegister.freeze(source + "Otherwise the office waits.", Map.of(), null, "")
                    .getSourceProcessReview().clauses();
            assertThat(nested.getFirst().action()).isNull();
            assertThat(nested.getLast().alternativeTo()).isNull();
        }
        String simple = "If the form is complete, the clerk records it. ";
        var nestedElse = RequirementEvidenceRegister.freeze(simple + "Otherwise if the office agrees, the clerk waits.",
                Map.of(), null, "").getSourceProcessReview().clauses();
        assertThat(nestedElse).hasSize(2);
        assertThat(nestedElse.getLast().alternativeTo()).isNull();
        var repeated = RequirementEvidenceRegister.freeze(simple + "Otherwise the office waits. Otherwise the clerk waits.",
                Map.of(), null, "").getSourceProcessReview().clauses();
        assertThat(repeated).hasSize(3);
        assertThat(repeated.get(1).alternativeTo()).isEqualTo(0);
        assertThat(repeated.getLast().alternativeTo()).isNull();
        var modifier = RequirementEvidenceRegister.freeze(simple + "Otherwise valid permits remain effective.",
                Map.of(), null, "").getSourceProcessReview().clauses();
        assertThat(modifier).hasSize(1);
        assertThat(RequirementEvidenceRegister.freeze("Bei weniger als fünf Anträgen wartet die Stelle.", Map.of(), null, "")
                .getSourceProcessReview().clauses().getFirst().kind()).isEqualTo(SourceProcessReview.Kind.CONDITION);
    }

    @Test
    void aConditionWithinTheActionLeavesTheNextOtherwiseUnbound() {
        for (String original : List.of(
                "If the form is complete, the clerk publishes it when the review ends. Otherwise the clerk waits.",
                "If the form is complete, the clerk publishes it once the review ends. Otherwise the clerk waits.",
                "Wenn der Antrag vorliegt, veröffentlicht die Stelle ihn, sobald die Prüfung endet. Andernfalls wartet die Stelle.",
                "Wenn der Antrag vorliegt, veröffentlicht die Stelle ihn sobald die Prüfung endet. Andernfalls wartet die Stelle.")) {
            var clauses = RequirementEvidenceRegister.freeze(original, Map.of(), null, "").getSourceProcessReview().clauses();
            assertThat(clauses).as(original).extracting(SourceProcessReview.Clause::kind)
                    .containsExactly(SourceProcessReview.Kind.CONDITION, SourceProcessReview.Kind.OTHERWISE);
            assertThat(clauses.getFirst().condition()).as(original).isNull();
            assertThat(clauses.getFirst().action()).as(original).isNull();
            assertThat(clauses.getLast().alternativeTo()).as(original).isNull();
        }
    }

    @Test
    void anUnambiguousLeadingTimeConditionStillAnchorsTheNextOtherwise() {
        for (String original : List.of(
                "When the form arrives, the clerk records it. Otherwise the clerk waits.",
                "Once the form arrives, the clerk records it. Otherwise the clerk waits.",
                "Sobald der Antrag eintrifft, erfasst ihn die Stelle. Andernfalls wartet die Stelle.")) {
            var clauses = RequirementEvidenceRegister.freeze(original, Map.of(), null, "").getSourceProcessReview().clauses();
            assertThat(clauses).as(original).extracting(SourceProcessReview.Clause::kind)
                    .containsExactly(SourceProcessReview.Kind.CONDITION, SourceProcessReview.Kind.OTHERWISE);
            assertThat(clauses.getFirst().condition().text(original)).isEqualTo(original.substring(0, original.indexOf(',')));
            assertThat(clauses.getLast().alternativeTo()).as(original).isEqualTo(clauses.getFirst().span().start());
        }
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
