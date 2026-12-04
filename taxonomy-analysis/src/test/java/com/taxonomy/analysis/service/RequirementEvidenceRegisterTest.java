package com.taxonomy.analysis.service;

import com.taxonomy.dto.*;

import com.taxonomy.identity.StableIdentityHash;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.taxonomy.dto.RequirementEvidenceRegister.*;
import static com.taxonomy.dto.RequirementNodeAssessment.*;
import static org.assertj.core.api.Assertions.*;

class RequirementEvidenceRegisterTest {
    private static final String ORIGINAL = "🙂 Do not exceed 2.5 ms.\r\nRepeat. Repeat.\r\nOptional <audit>.  ";
    private static final String FIRST = "Do not exceed 2.5 ms";
    private static RequirementNodeAssessment claim(String quote, EvidenceStatus status, boolean optional) {
        return new RequirementNodeAssessment(quote, List.of(SubjectKind.PROCESS), List.of(RequirementKind.QUALITY),
                ContributionType.CONSTRAINS, status, EvidenceBasis.EXPLICIT, optional ? Necessity.OPTIONAL : Necessity.REQUIRED,
                Scope.DELIVERY, optional ? "If enabled" : "", "Recorded interpretation",
                status == EvidenceStatus.UNRESOLVED ? "Who decides?" : "",
                status == EvidenceStatus.UNRESOLVED ? QuestionOwner.REQUIREMENT_AUTHOR : null);
    }

    @Test void exactOccurrencesRoundTripWithAllUnvisitedTextAndIndependentClaims() {
        var result = new AnalysisResult();
        result.setNodeAssessments(Map.of("BP", List.of(claim(FIRST, EvidenceStatus.SUPPORTED, false),
                claim(FIRST, EvidenceStatus.CONFLICT, false), claim("Repeat.", EvidenceStatus.UNRESOLVED, false),
                claim("ms.\r\nRepeat.", EvidenceStatus.CONFLICT, false),
                claim("Optional <audit>.", EvidenceStatus.SUPPORTED, true))));
        result.setStatus("PARTIAL");
        result.setErrorMessage("TIME_LIMIT");
        result.freezeRequirementEvidence(ORIGINAL);
        var r = result.getRequirementEvidence();
        assertThat(r.sourceSha256()).isEqualTo(StableIdentityHash.sha256(ORIGINAL));
        assertThat(r.passages()).hasSize(5).allMatch(p -> p.span().matches(ORIGINAL));
        assertThat(r.passages()).extracting(Passage::id).doesNotHaveDuplicates();
        assertThat(r.passages().getLast().span().exactText()).isEqualTo("  ");
        assertThat(r.witnesses()).extracting(w -> w.location().attribution())
                .containsExactly(Attribution.EXACT, Attribution.EXACT, Attribution.REPEATED, Attribution.MULTIPLE_PASSAGES, Attribution.EXACT);
        assertThat(r.witnesses().getFirst().location()).isEqualTo(new Location(Attribution.EXACT, 0, 3, 3 + FIRST.length()));
        assertThat(r.getOverview().withEvidence()).isEqualTo(2);
        assertThat(r.getOverview().unvisited()).isEqualTo(3);
        assertThat(r.getOverview().unattributable()).isEqualTo(2);
        assertThat(r.getOverview().passagesByState()).containsEntry(State.CONFLICT, 1).containsEntry(State.SUPPORTED, 1).containsEntry(State.CONDITIONAL, 1);
        assertThat(r.stopReason()).isEqualTo("TIME_LIMIT");
        var mapper = new ObjectMapper();
        var copy = mapper.readValue(mapper.writeValueAsString(result), AnalysisResult.class);
        assertThat(copy.getRequirementEvidence()).isEqualTo(r);
        r.requireSource(ORIGINAL);
        assertThatThrownBy(() -> r.requireSource(ORIGINAL.replace("\r\n", "\n"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> r.requireSource(ORIGINAL.replace("not ", ""))).isInstanceOf(IllegalArgumentException.class);
        assertThat(r.select(Set.of()).getOverview().unvisited()).isEqualTo(5);
        assertThat(RequirementEvidenceRegister.freeze(ORIGINAL, copy)).isEqualTo(r);
        var saved = new SavedAnalysis();
        saved.setRequirementEvidence(r);
        saved.setRequirement(ORIGINAL);
        mapper.readValue(mapper.writeValueAsString(saved), SavedAnalysis.class).validateNodeAssessments();
        assertThat(mapper.readValue("{\"scores\":{}}", SavedAnalysis.class).getRequirementEvidence()).isNull();
        assertThat(mapper.readValue("{\"scores\":{}}", AnalysisResult.class).getRequirementEvidence()).isNull();
        assertThat(RequirementEvidenceRegister.freeze("", new AnalysisResult()).getOverview().passages()).isZero();
    }

    @Test void boundsTheOverviewWithoutLosingUnmatchedOrRepeatedIssues() {
        var claims = List.of(claim(FIRST, EvidenceStatus.CONFLICT, false), claim("Different revision", EvidenceStatus.UNRESOLVED, false),
                claim("Repeat.", EvidenceStatus.UNRESOLVED, false), claim("Optional <audit>.", EvidenceStatus.UNRESOLVED, false));
        var r = RequirementEvidenceRegister.freeze(ORIGINAL, Map.of("BP", claims), null, "STOPPED");
        assertThat(r.witnesses()).hasSize(4);
        assertThat(r.witnesses().get(1).location().attribution()).isEqualTo(Attribution.UNMATCHED);
        assertThat(r.getOverview().priorities()).containsExactly(0, 3, 1);
        assertThat(r.getOverview().omittedIssues()).isOne();
        var mapper = new ObjectMapper();
        String shifted = mapper.writeValueAsString(r).replace("\"passage\":0", "\"passage\":1");
        assertThatThrownBy(() -> mapper.readValue(shifted, RequirementEvidenceRegister.class).requireSource(ORIGINAL))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void selectedJsonRetainsExactApplicableCatalogueConditionsWithTheirOriginalWitness() {
        var source = new RelationSearchModel.Node("source", "root", "Source", "", false);
        var target = new RelationSearchModel.Node("target", "root", "Target", "", false);
        var hypothesis = new PreparedRelationGraph.Hypothesis("origin-id", source.id(), null, target.id(), null,
                "enables", List.of(), List.of("Catalogue <condition>"), "Catalogue reason", "prep", null, null, null);
        var check = new RelationSearchModel.ConditionAssessment(0, RelationSearchModel.Applicability.SATISFIED,
                "Optional <audit>.", "Condition checked separately");
        var decision = new RelationSearchModel.Decision(target.id(), RelationSearchModel.Outcome.VERIFIED, "Link",
                FIRST, RelationSearchModel.Necessity.REQUIRED, "", "", "Reviewed", "",
                List.of(new RelationSearchModel.PreparedEvidence(hypothesis, List.of(check))));
        var edge = new RelationSearchModel.Edge(new RelationSearchModel.Contribution(source, "Role", FIRST, ""),
                target, "enables", RelationSearchModel.Direction.OUTGOING, decision);
        var report = new RelationSearchReport(1, StableIdentityHash.sha256(ORIGINAL), "frozen", List.of(),
                new RelationSearchModel.Result(List.of(edge), List.of(), List.of(), 0, 0, 0), 0, 0, 0, List.of(), "");
        var selected = RequirementEvidenceRegister.freeze(ORIGINAL, Map.of(), report, null).select(Set.of("source", "target"));
        assertThat(selected.getOverview().modelVerifiedWitnesses()).isOne();
        assertThat(selected.witnesses().getFirst().state()).isEqualTo(State.CONDITIONAL);
        var mapper = new ObjectMapper();
        var wire = mapper.readTree(mapper.writeValueAsBytes(selected));
        var recorded = wire.at("/witnesses/0/catalogueConditions/0");
        assertThat(recorded.path("hypothesisId").asText()).isEqualTo("origin-id");
        assertThat(recorded.path("condition").asText()).isEqualTo("Catalogue <condition>");
        assertThat(recorded.path("disposition").asText()).isEqualTo("SATISFIED");
        assertThat(recorded.path("requirementQuote").asText()).isEqualTo("Optional <audit>.");
        assertThat(recorded.at("/location/start").asInt()).isEqualTo(ORIGINAL.indexOf("Optional <audit>."));
        assertThat(recorded.path("rationale").asText()).isEqualTo(check.rationale());
        var imported = mapper.treeToValue(wire, RequirementEvidenceRegister.class);
        imported.requireSource(ORIGINAL);
        assertThat(imported).isEqualTo(selected);
        ((tools.jackson.databind.node.ObjectNode) recorded.path("location")).put("start", 0);
        assertThatThrownBy(() -> mapper.treeToValue(wire, RequirementEvidenceRegister.class).requireSource(ORIGINAL))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void joinsOnlyScopedModelWitnessesAndPreservesOpenArchitectureWork() {
        var source = new RelationSearchModel.Node("source", "root", "Source", "", false);
        var target = new RelationSearchModel.Node("target", "root", "Target", "", false);
        var c = new RelationSearchModel.Contribution(source, "Recorded role", FIRST, "");
        var other = new RelationSearchModel.Contribution(source, "Ambiguous role", "Repeat.", "");
        var decision = new RelationSearchModel.Decision(target.id(), RelationSearchModel.Outcome.VERIFIED, "Recorded link",
                "Optional <audit>.", RelationSearchModel.Necessity.OPTIONAL, "If enabled", "", "Separate verification", "");
        var edge = new RelationSearchModel.Edge(c, target, "type", RelationSearchModel.Direction.INCOMING, decision);
        var open = new RelationSearchModel.Unfinished(source.id(), "type", RelationSearchModel.Direction.OUTGOING,
                List.of(target.id()), "DEPTH_LIMIT", "");
        var relations = new RelationSearchModel.Result(List.of(edge), List.of(open), List.of(), 0, 0, 0);
        var sources = List.of(new RelationSearchModel.SourceAssessment(source, List.of(c, other), "", ""));
        for (String sha : List.of(StableIdentityHash.sha256(ORIGINAL), StableIdentityHash.sha256(ORIGINAL.strip()))) {
            var report = new RelationSearchReport(1, sha, "frozen", sources, relations, 0, 0, 0, List.of(), "CALL_LIMIT");
            var r = RequirementEvidenceRegister.freeze(ORIGINAL, Map.of(), report, null);
            if (sha.equals(r.sourceSha256())) {
                assertThat(r.getOverview().modelVerifiedWitnesses()).isOne();
                assertThat(r.getOverview().passagesByState()).containsEntry(State.CONDITIONAL, 1);
                assertThat(r.getOverview().withEvidence()).isEqualTo(2);
                assertThat(r.getOverview().priorities()).containsExactly(3);
                assertThat(r.witnesses().get(2).direction()).isEqualTo(RelationSearchModel.Direction.INCOMING);
                assertThat(r.select(Set.of("source")).witnesses()).extracting(Witness::kind).containsOnly(Kind.SOURCE_CONTRIBUTION);
            } else {
                assertThat(r.getOverview().withEvidence()).isZero();
                assertThat(r.getOverview().modelVerifiedWitnesses()).isZero();
                assertThat(r.witnesses()).allMatch(w -> w.location().attribution() == Attribution.OTHER_SOURCE);
            }
        }
    }
}
