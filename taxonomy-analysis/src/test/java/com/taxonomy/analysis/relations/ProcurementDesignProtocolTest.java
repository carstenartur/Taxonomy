package com.taxonomy.analysis.relations;

import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.ProcurementWorkflowDesign;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

class ProcurementDesignProtocolTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String GIVE = "Das Gremium legt den Bericht der Leitung vor.";
    private static final String AWARD = "Erst die dokumentierte Entscheidung der Leitung erteilt den Zuschlag.";
    private static final String BACK = "Lehnt die Leitung die Empfehlung ab, geht der Bericht zur Überarbeitung an das Gremium zurück.";
    private static final String SOURCE = String.join(" ", GIVE, AWARD, BACK);
    private static final String UUID = "d0c17a51-57f5-4a7c-876f-295082714f65";
    private static final Node A = new Node("authority", "BP", "Award", "Scope of award authority", false);
    private static final Node R = new Node("report", "IP", "Report", "Existing report; no newly created document", false);
    private static final Node P = new Node("panel", "BP", "Select", "Evaluates tenders", false);
    private static SourceSpan span(String text) { int start = SOURCE.indexOf(text); return new SourceSpan(start,start+text.length(),text); }
    private static CandidateRetrievalPlan plan(String policy) {
        var roles = List.of(new ArchitectureFragmentMatch.Role("award",true,ArchitectureFragmentMatch.Finding.PRESENT,span(AWARD)),
                new ArchitectureFragmentMatch.Role("report",true,ArchitectureFragmentMatch.Finding.PRESENT,span(GIVE)),
                new ArchitectureFragmentMatch.Role("evaluation",true,ArchitectureFragmentMatch.Finding.PRESENT,span(GIVE)),
                new ArchitectureFragmentMatch.Role("reportSubmission",false,ArchitectureFragmentMatch.Finding.PRESENT,span(GIVE),"report"),
                new ArchitectureFragmentMatch.Role("documentedAward",false,ArchitectureFragmentMatch.Finding.PRESENT,span(AWARD),"award"),
                new ArchitectureFragmentMatch.Role("returnForRevision",false,ArchitectureFragmentMatch.Finding.PRESENT,span(BACK),"evaluation"));
        var fragment = new ArchitectureFragmentMatch("PROCUREMENT_AWARD",ArchitectureFragmentMatch.VERSION,ArchitectureFragmentMatch.Status.SUGGESTED,
                roles,List.of(new ArchitectureFragmentMatch.Binding(A.id(),UUID,"award"),new ArchitectureFragmentMatch.Binding(R.id(),UUID,"report"),
                new ArchitectureFragmentMatch.Binding(P.id(),UUID,"evaluation")),List.of());
        return new CandidateRetrievalPlan(policy, StableIdentityHash.sha256(SOURCE),0,List.of(),List.of(),Map.of(),List.of(fragment));
    }
    private static ArrayList<SourceAssessment> sources() {
        var nodes = new ArrayList<SourceAssessment>();
        for (var node : List.of(A,R,P)) nodes.add(new SourceAssessment(node,List.of(new Contribution(node,"Examined source",GIVE,"")),"Examined",""));
        return nodes;
    }
    @Test void savesTwoDistinctExchangesOnlyAfterAllScopedFunctionsHaveBeenAssessed() {
        var requests = new ArrayList<String>();
        var empty = new ProcurementWorkflowDesign.Path("","","","",null,false,List.of());
        var proposal = new ProcurementWorkflowDesign.Proposal(empty,empty,"No supported recurrent path");
        var open = Map.of("verdict","OPEN","rationale","The proposed path omits both transitions.");
        var protocol = new RelationSearchProtocol(prompt -> {
            requests.add(prompt);
            var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n")+6));
            assertThat(input.path("original").asString()).isEqualTo(SOURCE);
            assertThat(input.path("participants").size()).isEqualTo(3);
            assertThat(prompt).contains(A.description(),R.description(),P.description());
            assertThat(RelationSearchProtocol.completionOptions(prompt,1200).schemaName()).isEqualTo(
                    input.has("proposedDesign") ? "procurement_design_review_v1" : "procurement_design_v1");
            return input.has("proposedDesign") ? JSON.writeValueAsString(Map.of("decision",open,"revision",open)) : JSON.writeValueAsString(proposal);
        });
        var sources = sources();
        protocol.useDutyReview(plan(CandidateRetrievalPlan.WORKFLOW_REVIEW_POLICY));
        assertThat(protocol.reviewOperationalDesign(SOURCE,sources)).isFalse();
        protocol.useDutyReview(plan(CandidateRetrievalPlan.OPERATIONAL_REVIEW_POLICY));
        assertThat(protocol.reviewOperationalDesign(SOURCE,sources.subList(0,2))).isFalse();
        assertThat(requests).isEmpty();
        assertThat(protocol.reviewOperationalDesign(SOURCE,sources)).isTrue();
        assertThat(requests).hasSize(2);
        var design = sources.getFirst().operationalDesign();
        assertThat(design.proposal()).isEqualTo(proposal);
        assertThat(design.review().decision().verdict()).isEqualTo(ProcurementWorkflowDesign.Verdict.OPEN);
        assertThat(protocol.reviewOperationalDesign(SOURCE,sources)).isTrue();
        assertThat(requests).hasSize(2);
        assertThat(sources.get(1).operationalDesign()).isNull();
        assertThat(sources.get(2).operationalDesign()).isNull();
        var mapper = JsonMapper.builder().build();
        assertThat(mapper.readValue(mapper.writeValueAsBytes(sources.getFirst()), SourceAssessment.class)).isEqualTo(sources.getFirst());
    }

    @Test void changedDecisionSemanticsHaveTheirOwnWireSchemaAndCheckpointIdentity() {
        var empty = new ProcurementWorkflowDesign.Path("","","","",null,false,List.of());
        var proposed = new ProcurementWorkflowDesign.Proposal(empty,empty,"Evidence still missing");
        var open = Map.of("verdict","OPEN","rationale","Unresolved operational details");
        var sources = sources();
        var requests = new ArrayList<String>();
        var protocol = new RelationSearchProtocol(prompt -> {
            requests.add(prompt);
            return prompt.contains("\"proposedDesign\"") ? JSON.writeValueAsString(Map.of("decision",open,"revision",open))
                    : JSON.writeValueAsString(proposed);
        });
        protocol.useDutyReview(plan(CandidateRetrievalPlan.OPERATIONAL_REVIEW_POLICY));
        assertThat(protocol.reviewOperationalDesign(SOURCE,sources)).isTrue();
        var historical = sources.getFirst().operationalDesign();
        String old = JSON.writeValueAsString(historical);
        assertThat(old).doesNotContain("\"protocol\"");
        assertThat(JSON.readValue(old, ProcurementWorkflowDesign.class)).isEqualTo(historical);
        var oldSchema = RelationSearchProtocol.completionOptions(requests.getFirst(),1200);
        assertThat(oldSchema.schemaName()).isEqualTo("procurement_design_v1");
        assertThat(JSON.writeValueAsString(oldSchema.schema())).contains("DECISION_RECORDED").doesNotContain("DECISION_TO_AWARD_RECORDED");
        protocol.useDutyReview(plan(CandidateRetrievalPlan.DECISION_POLARITY_POLICY));
        assertThat(protocol.reviewOperationalDesign(SOURCE,sources)).isTrue();
        assertThat(requests).hasSize(4); // v1 reviews cannot authorize the updated exchange
        var newSchema = RelationSearchProtocol.completionOptions(requests.get(2),1200);
        assertThat(newSchema.schemaName()).isEqualTo("procurement_design_v2");
        assertThat(JSON.writeValueAsString(newSchema.schema())).contains("DECISION_TO_AWARD_RECORDED","DECISION_TO_REJECT_SIGNED");
        assertThat(RelationSearchProtocol.completionOptions(requests.getLast(),1200).schemaName()).isEqualTo("procurement_design_review_v2");
        assertThat(sources.getFirst().operationalDesign().review().proposalId()).isNotEqualTo(historical.review().proposalId());
    }

    @Test void malformedIndependentReviewCannotPublishEvenAnAlreadyParsedProposal() {
        var empty = new ProcurementWorkflowDesign.Path("","","","",null,false,List.of());
        var proposal = new ProcurementWorkflowDesign.Proposal(empty,empty,"An empty proposal due to missing evidence");
        var protocol = new RelationSearchProtocol(prompt -> prompt.contains("\"proposedDesign\"") ? "{\"approved\":true}" : JSON.writeValueAsString(proposal));
        protocol.useDutyReview(plan(CandidateRetrievalPlan.OPERATIONAL_REVIEW_POLICY));
        var sources = sources();
        assertThatThrownBy(() -> protocol.reviewOperationalDesign(SOURCE,sources)).isInstanceOf(RelationSearchEngine.InvalidResponseException.class);
        assertThat(sources).allMatch(source -> source.operationalDesign() == null);
    }
}
