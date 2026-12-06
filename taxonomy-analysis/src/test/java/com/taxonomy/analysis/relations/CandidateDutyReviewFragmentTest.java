package com.taxonomy.analysis.relations;

import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.ArchitectureFragmentMatch.*;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class CandidateDutyReviewFragmentTest {
    @Test void onlyActiveFrozenRolesReachTheReviewPromptForTheAdmittedCandidate() {
        String text = "Die Stelle prüft den Antrag vor der Entscheidung.";
        String code = "CR-1065";
        var node = new Node(code, "CR", "Workflow Services", "", false);
        var span = new SourceSpan(0, text.length(), text);
        var roles = List.of(new Role("review", true, Finding.PRESENT,span));
        var bindings = List.of(new Binding(code,"9a740413-5005-459b-9100-7e7cc08fa41d","review"));
        String base = RelationSearchProtocol.sourcePrompt(text,List.of(node),Map.of());
        for (var status : List.of(Status.SUGGESTED,Status.INCOMPLETE,Status.EXCLUDED)) {
            var match = new ArchitectureFragmentMatch("APPLICATION_DECISION",ArchitectureFragmentMatch.VERSION,status,
                    roles,bindings,List.of());
            var plan = new CandidateRetrievalPlan(CandidateRetrievalPlan.SHARED_CONTEXT_POLICY,StableIdentityHash.sha256(text),
                    1,List.of(),List.of(new CandidateRetrievalPlan.Query(span,"CATALOGUE_LEXICAL", List.of())),Map.of(),List.of(match));
            var focus = CandidateDutyReview.focus(text,List.of(node),plan);
            String prompt = CandidateDutyReview.prompt(base,focus,100000);
            if (status == Status.SUGGESTED) {
                assertThat(prompt).contains(code,"APPLICATION_DECISION","review",text);
                assertThat(CandidateDutyReview.prompt(base,focus,50)).isEqualTo(base);
            } else assertThat(prompt).isEqualTo(base);
            assertThat(CandidateDutyReview.focus(text,List.of(new Node("other","CR","other","",false)),plan)).isEmpty();
        }
    }

    @Test void independentReviewCanConsultOnlyTheAdmittedRoleAndKeepsTheOriginalBatchWithinBudget() {
        String original = "Archive the files with metadata.";
        var span = new SourceSpan(0, original.length(), original);
        var role = new Role("archive", true, Finding.PRESENT, span);
        var binding = new Binding("CR-1004", "9a740413-5005-459b-9100-7e7cc08fa41d", "archive", "approved");
        var node = new Node(binding.code(), "CR", "Archiving Services", "", false);
        var ref = new Reference("archive", "Review source", "Edition 1", "Section 4", "https://example.org/review",
                "Die Stelle verwaltet archivierte Unterlagen.", "The role manages deposited records.");
        var question = new LocalizedText("Wer übernimmt?", "Who takes custody?");
        var uncaptured = new Reference("handover", "Review source", "Edition 1", "Section 7", "https://example.org/review",
                "Der Empfänger prüft die Übergabe.", "The recipient validates the transfer.");
        var match = new ArchitectureFragmentMatch("ARCHIVE_TRANSFER", ArchitectureFragmentMatch.VERSION, Status.SUGGESTED,
                List.of(role, new Role("handover", false, Finding.MISSING, null)), List.of(binding), List.of(),
                List.of(ref, uncaptured), List.of(question), List.of(question));
        var plan = new CandidateRetrievalPlan(CandidateRetrievalPlan.SHARED_CONTEXT_POLICY, StableIdentityHash.sha256(original),
                1, List.of(binding.code()), List.of(new CandidateRetrievalPlan.Query(span, "CATALOGUE_LEXICAL", List.of(binding.code()))),
                Map.of(), List.of(match));
        String base = RelationSearchProtocol.sourcePrompt(original, List.of(node), Map.of());
        String guided = CandidateDutyReview.withReferences(base, original, List.of(node), plan, 100000);
        assertThat(guided).contains("unverified design hypotheses", ref.statementEn(), ref.locator(), question.en(), original)
                .doesNotContain(uncaptured.statementEn(), uncaptured.locator());
        assertThat(CandidateDutyReview.withReferences(base, original, List.of(node), plan,
                RelationSearchProtocol.requestCharacters(guided) - 1)).isEqualTo(base);
        assertThat(CandidateDutyReview.withReferences(base, "Foreign source", List.of(node), plan, 100000)).isEqualTo(base);
        assertThat(CandidateDutyReview.withReferences(base, original, List.of(new Node("unrelated","CR","other","",false)),
                plan, 100000)).isEqualTo(base);
    }
}
