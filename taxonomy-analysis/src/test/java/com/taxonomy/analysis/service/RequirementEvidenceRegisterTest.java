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

    @Test void manyUniqueWitnessesStillRejectShiftedOffsetsAndOverlappingOrCrossPassageClaims() {
        var quotes = java.util.stream.IntStream.range(0, 1000).mapToObj(i -> "Ä😀 step " + i + ".").toList();
        String source = String.join(" ", quotes) + " aaaaa.";
        var claims = new java.util.ArrayList<>(quotes.stream().map(q -> claim(q, EvidenceStatus.SUPPORTED, false)).toList());
        for (String q : List.of("aaa", "missing", "0. Ä😀 step 1."))
            claims.add(claim(q, EvidenceStatus.SUPPORTED, false));
        var register = RequirementEvidenceRegister.freeze(source, Map.of("BP", claims), null, "");
        register.requireSource(source);
        var witnesses = register.witnesses();
        for (int i = 0; i < quotes.size(); i++)
            assertThat(witnesses.get(i).location()).isEqualTo(new Location(Attribution.EXACT, i,
                    source.indexOf(quotes.get(i)), source.indexOf(quotes.get(i)) + quotes.get(i).length()));
        assertThat(witnesses.subList(1000, witnesses.size())).extracting(w -> w.location().attribution())
                .containsExactly(Attribution.REPEATED, Attribution.UNMATCHED, Attribution.MULTIPLE_PASSAGES);
        var mapper = new ObjectMapper();
        String falsified = mapper.writeValueAsString(register).replace("\"passage\":999", "\"passage\":998");
        assertThatThrownBy(() -> mapper.readValue(falsified, RequirementEvidenceRegister.class).requireSource(source))
                .isInstanceOf(IllegalArgumentException.class);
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

    @Test void selectedOpenBatchesRetainOnlyInScopeTargetsWithoutDroppingSourceOnlyWork() {
        var noQuote = new Location(Attribution.NO_QUOTE, null, null, null);
        var batches = List.of(List.of("a", "b"), List.<String>of(), List.of("b")).stream()
                .map(targets -> new RelationSearchModel.Unfinished("s", "enables", RelationSearchModel.Direction.OUTGOING,
                        targets, "budget", "Which target?", null, null, QuestionOwner.ARCHITECTURE)).toList();
        var report = new RelationSearchReport(1, StableIdentityHash.sha256(ORIGINAL), "frozen", List.of(),
                new RelationSearchModel.Result(List.of(), batches, List.of(), 0, 0, 0), 0, 0, 0, List.of(), "budget");
        var register = RequirementEvidenceRegister.freeze(ORIGINAL, Map.of(), report, null);
        var selected = register.select(Set.of("s", "a"));
        assertThat(selected.witnesses()).extracting(Witness::counterparts).containsExactly(List.of("a"), List.of());
        assertThat(selected.witnesses().getFirst()).isEqualTo(openBatch(List.of("a"), noQuote));
        assertThat(register.witnesses().getFirst().counterparts()).containsExactly("a", "b");
        assertThat(register.select(Set.of("a")).witnesses()).isEmpty();
    }

    private static Witness openBatch(List<String> targets, Location noQuote) {
        return new Witness(Kind.OPEN_RELATION, "s", targets, "enables", RelationSearchModel.Direction.OUTGOING,
                "", noQuote, State.UNRESOLVED, null, null, null, "budget", "Which target?", QuestionOwner.ARCHITECTURE, List.of());
    }

    @Test void verifiedImportsRequireTheRecordedQuoteRationaleAndClosedDecision() {
        var mapper = new ObjectMapper();
        var baseline = new Witness(Kind.VERIFIED_RELATION, "s", List.of("t"), "enables", RelationSearchModel.Direction.OUTGOING,
                FIRST, new Location(Attribution.EXACT, 0, 3, 3 + FIRST.length()), State.SUPPORTED, "REQUIRED", null, "",
                "Reviewed", "", null, List.of());
        var serialized = (tools.jackson.databind.node.ObjectNode) mapper.readTree(mapper.writeValueAsBytes(baseline));
        for (String key : List.of("quote", "interpretation")) {
            var broken = serialized.deepCopy();
            broken.remove(key);
            assertThatThrownBy(() -> mapper.treeToValue(broken, Witness.class)).as("missing %s", key).isInstanceOf(RuntimeException.class);
            broken.put(key, "  ");
            assertThatThrownBy(() -> mapper.treeToValue(broken, Witness.class)).as("blank %s", key).isInstanceOf(RuntimeException.class);
        }
        for (var update : Map.of("question", "Still open?", "questionOwner", "ARCHITECTURE").entrySet()) {
            var broken = serialized.deepCopy().put(update.getKey(), update.getValue());
            assertThatThrownBy(() -> mapper.treeToValue(broken, Witness.class)).isInstanceOf(RuntimeException.class);
        }
        for (String necessity : List.of("OPTIONAL", "ALTERNATIVE")) {
            var conditional = serialized.deepCopy().put("state", "CONDITIONAL").put("necessity", necessity);
            assertThatThrownBy(() -> mapper.treeToValue(conditional, Witness.class)).as(necessity).isInstanceOf(RuntimeException.class);
            conditional.put("condition", "Recorded condition or choice group");
            assertThat(mapper.treeToValue(conditional, Witness.class).necessity()).isEqualTo(necessity);
        }
    }

    @Test void historicRawEdgesRemainReadableWhileOnlySupportedVerifiedDecisionsEnterTheRegister() {
        var source = new RelationSearchModel.Node("s", "root", "Source", "", false);
        var target = new RelationSearchModel.Node("t", "root", "Target", "", false);
        var contribution = new RelationSearchModel.Contribution(source, "Role", FIRST, "Only in scope");
        var required = RelationSearchModel.Necessity.REQUIRED;
        var optional = RelationSearchModel.Necessity.OPTIONAL;
        var alternative = RelationSearchModel.Necessity.ALTERNATIVE;
        var decisions = List.of(decision(null, required, "", "", "Recorded", ""),
                decision(FIRST, required, "", "", null, ""), decision(FIRST, required, "", "", "Recorded", "Still open?"),
                decision("absent", required, "", "", "Recorded", ""), decision(FIRST, optional, "", "", "Recorded", ""),
                decision(FIRST, alternative, "Only if enabled", "", "Recorded", ""),
                decision(FIRST, optional, "If enabled", "", "Optional explanation", ""),
                decision(FIRST, alternative, "", "Option group", "Alternative explanation", ""));
        var edges = decisions.stream().map(d -> new RelationSearchModel.Edge(contribution, target, "enables",
                RelationSearchModel.Direction.OUTGOING, d)).toList();
        var report = new RelationSearchReport(1, StableIdentityHash.sha256(ORIGINAL), "frozen", List.of(),
                new RelationSearchModel.Result(edges, List.of(), List.of(), 0, 0, 0), 0, 0, 0, List.of(), "");
        var register = RequirementEvidenceRegister.freeze(ORIGINAL, Map.of(), report, null);
        assertThat(report.result().edges()).containsExactlyElementsOf(edges);
        assertThat(register.witnesses()).extracting(Witness::interpretation)
                .containsExactly("Optional explanation", "Alternative explanation");
        assertThat(register.witnesses()).allMatch(w -> w.state() == State.CONDITIONAL);
        register.requireSource(ORIGINAL);
    }

    private static RelationSearchModel.Decision decision(String quote, RelationSearchModel.Necessity necessity,
            String condition, String group, String rationale, String question) {
        return new RelationSearchModel.Decision("t", RelationSearchModel.Outcome.VERIFIED, "Role", quote, necessity,
                condition, group, rationale, question);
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
