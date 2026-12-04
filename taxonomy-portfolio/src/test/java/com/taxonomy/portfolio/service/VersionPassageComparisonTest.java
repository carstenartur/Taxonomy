package com.taxonomy.portfolio.service;

import com.taxonomy.dto.RequirementEvidenceRegister;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static com.taxonomy.portfolio.service.VersionPassageComparison.Match.*;

class VersionPassageComparisonTest {
    @Test void retainedPassageIdsAndExactOffsetsBelongToTheirOwnRevision() {
        String old = "Approve. File. File.";
        String changed = old + " Unless authorization is revoked.";
        var register = RequirementEvidenceRegister.freeze(old, Map.of(), null, "");
        var result = VersionPassageComparison.compare(old, changed, register);
        assertThat(result.previous()).extracting(VersionPassageComparison.Row::match).containsExactly(UNCHANGED, AMBIGUOUS, AMBIGUOUS);
        assertThat(result.target()).extracting(VersionPassageComparison.Row::match).containsExactly(UNCHANGED, AMBIGUOUS, AMBIGUOUS, CHANGED);
        assertThat(result.previous().getFirst().id()).isEqualTo(register.passages().getFirst().id())
                .isNotEqualTo(result.target().getFirst().id());
        assertThat(result.previous().get(1).counterpart()).isNull();
        assertThat(result.previous().get(1).counterpartOccurrences()).isEqualTo(2);
        var same = VersionPassageComparison.compare(old, old, null);
        assertThat(same.target()).extracting(VersionPassageComparison.Row::counterpart).containsExactly(0, 1, 2);
    }

    @Test void whitespaceUnicodeAndMissingHistoricalEvidenceRemainObservable() {
        var changed = VersionPassageComparison.compare("OK.\r\nÉ.", "OK.\nE\u0301.", null);
        assertThat(changed.previous()).extracting(VersionPassageComparison.Row::match).containsExactly(UNCHANGED, CHANGED);
        assertThat(changed.target().get(1).span().exactText()).isEqualTo("\nE\u0301.");
        assertThat(changed.previous().getFirst().historicalWitnesses()).isNull();
    }
}
