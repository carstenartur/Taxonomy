package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

class CandidateRetrievalPlanTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test void oldCohortBytesAndMissingProvenanceRemainCompatible() {
        String old = "{\"catalogueRevision\":\"catalogue\",\"method\":\"CATALOGUE_LEXICAL\",\"codes\":[\"z-first\",\"a-second\"]}";
        var cohort = JSON.readValue(old, CandidateCohort.class);
        assertThat(cohort.retrievalPlan()).isNull();
        assertThat(cohort.codes()).containsExactly("z-first", "a-second");
        assertThat(JSON.writeValueAsString(cohort)).isEqualTo(old);
        assertThatCode(() -> cohort.requireSource("Any historical source")).doesNotThrowAnyException();
    }

    @Test void frozenQueriesKeepUnicodeOffsetsRepeatedOccurrencesAndExactSourceIdentity() {
        String original = "Ein Dienst für 🧭. Ein Dienst für 🧭. ";
        var plan = plan(original, List.of("entry"));
        var cohort = new CandidateCohort("catalogue", "CATALOGUE_LEXICAL", List.of("entry"), Set.of(), null, Set.of(), plan);
        var restored = JSON.readValue(JSON.writeValueAsString(cohort), CandidateCohort.class);
        assertThat(restored).isEqualTo(cohort);
        restored.requireSource(original);
        assertThat(restored.retrievalPlan().queries()).hasSize(2);
        assertThatThrownBy(() -> restored.requireSource(original.stripTrailing())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> restored.requireSource(original.replace("Ein", "Kein"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void aForeignCandidateCannotBeSmuggledIntoFrozenRetrievalEvidence() {
        var plan = plan("One requirement.", List.of("foreign"));
        assertThatThrownBy(() -> new CandidateCohort("catalogue", "CATALOGUE_LEXICAL", List.of("entry"),
                Set.of(), null, Set.of(), plan)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void aCommandRejectsReusingTheSameCohortForChangedSourceText() {
        var binding = new com.taxonomy.dto.AnalysisModelBinding(com.taxonomy.dto.AnalysisModelBinding.State.RESOLVED,
                "repo", "workspace", "draft", "a".repeat(40), null, "source", "b".repeat(64), "catalogue", "definition",
                Set.of("BP"), com.taxonomy.dto.AnalysisScope.full(), "brief", java.util.Map.of(), List.of(), Set.of(), null);
        var cohort = new CandidateCohort("catalogue", "CATALOGUE_LEXICAL", List.of("entry"), Set.of(), null, Set.of(),
                plan("The user can read records.", List.of("entry")));
        var original = new AnalyzeRequirementCommand("The user can read records.", true, 16, "MOCK", "actor", null)
                .withModelBinding(binding).withCandidateCohort(cohort);
        assertThat(original.candidateCohort()).isSameAs(cohort);
        assertThatThrownBy(() -> new AnalyzeRequirementCommand("The user can read only owned records.", true, 16,
                "MOCK", "actor", null).withModelBinding(binding).withCandidateCohort(cohort))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("another original");
    }

    @Test void aMatchingHashDoesNotAuthorizeAnInventedPassageOrAnIncompleteQueryPlan() {
        String original = "First sentence. Second sentence.";
        var incomplete = new CandidateRetrievalPlan(CandidateRetrievalPlan.POLICY, StableIdentityHash.sha256(original),
                2, List.of(), List.of(new CandidateRetrievalPlan.Query(new SourceSpan(0, 5, "First"), "CATALOGUE_LEXICAL", List.of())));
        assertThatThrownBy(() -> incomplete.requireSource(original)).isInstanceOf(IllegalArgumentException.class);
        var changed = new CandidateRetrievalPlan(CandidateRetrievalPlan.POLICY, StableIdentityHash.sha256(original),
                2, List.of(), List.of(new CandidateRetrievalPlan.Query(new SourceSpan(0, 5, "First"), "CATALOGUE_LEXICAL", List.of()),
                new CandidateRetrievalPlan.Query(SourceSpan.passages(original).getLast(), "CATALOGUE_LEXICAL", List.of())));
        assertThatThrownBy(() -> changed.requireSource(original)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void dutyRetrievalKeepsExceptionAndConsequenceInOneQueryAndCanReopenBothPolicies() {
        String original = "If a seal fails, the clerk must block release. The office can search the register.";
        var old = plan(original, List.of("entry"));
        var spans = CandidateRetrievalPlan.sourceSpans(original, CandidateRetrievalPlan.DUTY_POLICY);
        assertThat(spans).hasSize(2);
        assertThat(spans.getFirst().exactText()).isEqualTo("If a seal fails, the clerk must block release.");
        var queries = spans.stream().map(span -> new CandidateRetrievalPlan.Query(span, "CATALOGUE_LEXICAL", List.of("entry"))).toList();
        var current = new CandidateRetrievalPlan(CandidateRetrievalPlan.DUTY_POLICY, StableIdentityHash.sha256(original),
                spans.size(), List.of("entry"), queries, java.util.Map.of("entry", "Scope of the catalogue entry."));
        var restored = JSON.readValue(JSON.writeValueAsString(current), CandidateRetrievalPlan.class);
        restored.requireSource(original);
        restored.requireCohort(List.of("entry"));
        old.requireSource(original);
        assertThat(old.queries()).hasSize(3);
        assertThatThrownBy(() -> restored.requireCohort(List.of("foreign"))).isInstanceOf(IllegalArgumentException.class);
    }

    private static CandidateRetrievalPlan plan(String original, List<String> codes) {
        var spans = SourceSpan.passages(original).stream().filter(span -> !span.exactText().isBlank()).toList();
        return new CandidateRetrievalPlan(CandidateRetrievalPlan.POLICY, StableIdentityHash.sha256(original), spans.size(), codes,
                spans.stream().map(span -> new CandidateRetrievalPlan.Query(span, "CATALOGUE_LEXICAL", codes)).toList());
    }
}
