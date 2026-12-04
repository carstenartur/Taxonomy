package com.taxonomy.analysis.relations;

import com.taxonomy.dto.RelationSearchModel.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class PassageRelationSchedulingTest {
    @Test void aLessVisitedPassageWinsTheNextTurnWithoutTakingAnotherSourcesTurn() {
        String original = "Common requirement. Rare requirement.";
        var a = contribution("source-a", "a", "Common requirement.");
        var b = contribution("source-b", "b", "Common requirement.");
        var rare = contribution("source-b", "rare", "Rare requirement.");
        var input = List.of(intent(a), intent(b), intent(rare));
        assertThat(RelationIntentOrder.fair(input)).containsExactlyElementsOf(input);
        assertThat(RelationIntentOrder.fair(input, original)).containsExactly(intent(a), intent(rare), intent(b));
        assertThat(RelationIntentOrder.fair(input, original)).containsExactlyInAnyOrderElementsOf(input);
    }

    @Test void repeatedOrCrossPassageQuotesDoNotAcquireAnArbitraryPassageIdentity() {
        String original = "Repeat. Repeat. Last.";
        var repeated = contribution("a", "a", "Repeat.");
        var crossing = contribution("b", "b", "Repeat. Last.");
        var last = contribution("b", "last", "Last.");
        var input = List.of(intent(repeated), intent(crossing), intent(last));
        assertThat(RelationIntentOrder.fair(input, original)).containsExactly(intent(repeated), intent(last), intent(crossing));
        assertThat(RelationIntentOrder.fair(input, original)).containsExactlyElementsOf(RelationIntentOrder.fair(input, original));
    }

    @Test void onePassageAndUnattributableQuotesPreserveTheHistoricalFairOrder() {
        var a = contribution("a", "a", "missing");
        var b = contribution("b", "b", "absent");
        var input = List.of(intent(a), intent(b));
        assertThat(RelationIntentOrder.fair(input, "The original.")).isEqualTo(RelationIntentOrder.fair(input));
    }

    private static Contribution contribution(String source, String text, String quote) {
        return new Contribution(new Node(source, "BP", source, "", false), text, quote, "");
    }
    private static Intent intent(Contribution contribution) {
        return new Intent(contribution, "CONSUMES", Direction.OUTGOING,
                List.of(new Node("record", "IP", "Record", "", false)));
    }
}
