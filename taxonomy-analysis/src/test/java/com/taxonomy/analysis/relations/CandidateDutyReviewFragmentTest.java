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
}
