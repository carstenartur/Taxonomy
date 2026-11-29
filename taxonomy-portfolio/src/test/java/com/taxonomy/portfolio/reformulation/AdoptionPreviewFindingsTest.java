package com.taxonomy.portfolio.reformulation;

import com.taxonomy.reformulation.Statement;
import com.taxonomy.reformulation.ValidationReport;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AdoptionPreviewFindingsTest {
    private Statement statement(String id, String text, String state) {
        return new Statement(id, text, List.of(), Statement.Provenance.MODEL_ADDITION,
                List.of(), List.of(), null, Statement.EditingOrigin.HUMAN, state);
    }
    private ValidationReport.Finding finding(ValidationReport.Kind kind, String code, String... ids) {
        return new ValidationReport.Finding(kind, code, "Retained message", List.of(ids), List.of());
    }
    @Test void anUnambiguouslyRejectedStatementMustAlsoBeAbsentFromTheFinalText() {
        var removed = ReformulationAdoptionService.rejectedOutsideText(List.of(
                statement("gone", "A separate unsupported responsibility.", "REJECTED"),
                statement("present", "The protocol guarantees 99.9 percent!", "REJECTED"),
                statement("active", "Another proposal.", "UNREVIEWED"),
                statement("duplicate", "First", "REJECTED"), statement("duplicate", "Second", "UNREVIEWED")),
                "Final text. THE protocol   guarantees 99.9 percent. The end.");
        assertThat(removed).containsExactly("gone");
        assertThat(ReformulationAdoptionService.historical(finding(ValidationReport.Kind.CONFLICT, "STATEMENT_TEXT_CONFLICT", "gone"), removed)).isTrue();
        assertThat(ReformulationAdoptionService.historical(finding(ValidationReport.Kind.CONFLICT, "STATEMENT_TEXT_CONFLICT", "present"), removed)).isFalse();
    }
    @Test void documentWideMixedUnknownAndBlockingFindingsRemainInForce() {
        var removed = Set.of("rejected-a", "rejected-b");
        for (String code : List.of("MODEL_DRAFT_REVIEW", "UNCONFIRMED_ADDITION")) {
            assertThat(ReformulationAdoptionService.historical(finding(ValidationReport.Kind.SEMANTIC_REVIEW, code, "rejected-a","rejected-b"), removed)).isTrue();
            assertThat(ReformulationAdoptionService.historical(finding(ValidationReport.Kind.SEMANTIC_REVIEW, code, "rejected-a","still-present"), removed)).isFalse();
            assertThat(ReformulationAdoptionService.historical(finding(ValidationReport.Kind.SEMANTIC_REVIEW, code), removed)).isFalse();
        }
        assertThat(ReformulationAdoptionService.historical(finding(ValidationReport.Kind.STRUCTURAL_LOSS,"STATEMENT_TEXT_CONFLICT","rejected-a"), removed)).isFalse();
        assertThat(ReformulationAdoptionService.historical(finding(ValidationReport.Kind.CONFLICT,"OTHER_CONFLICT","rejected-a"), removed)).isFalse();
        assertThat(ReformulationAdoptionService.historical(finding(ValidationReport.Kind.UNMAPPED_SOURCE,"ORIGINAL_REMAINDER","rejected-a"), removed)).isFalse();
    }
}
