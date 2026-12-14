package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.*;
import com.taxonomy.dto.ArchitectureFragmentMatch.*;
import com.taxonomy.dto.PreparedRelationGraph.*;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

class FragmentArchitectureProjectionTest {
    private static final String ORIGINAL = "Exchange short messages";
    private static final SourceSpan SPAN = new SourceSpan(0, ORIGINAL.length(), ORIGINAL);
    private static final String METHOD = "CATALOGUE_LEXICAL";
    private static final String EDITION = "revision";
    private static final AnalysisScope FULL = new AnalysisScope(Set.of("UA", "CR"), AnalysisMode.FULL, true);
    private static final Binding APP = new Binding("UA-1277", "770ce939-c2e6-4998-a3de-98f3a83bab8c", "messaging", "approved");
    private static final Binding SERVICE = new Binding("CR-1060", "7f396230-1bf4-440e-a00b-47ff51080e70", "messaging", "approved");
    private static final Binding OTHER = new Binding("CR-1007", "4fc72a6e-1d3f-4f4e-9e53-aa4a53888a3a", "access", "approved");
    private static final List<Binding> PINS = List.of(OTHER, APP, SERVICE);
    private static final List<String> CODES = PINS.stream().map(Binding::code).toList();

    private static ArchitectureFragmentMatch fragment(String version, Status status, List<Binding> bindings) {
        return new ArchitectureFragmentMatch("PROTECTED_COLLABORATION", version, status,
                List.of(new Role("messaging", true, Finding.PRESENT, SPAN),
                        new Role("access", false, Finding.PRESENT, SPAN)), bindings, List.of());
    }

    private static Hypothesis hypothesis(String origin, String uuid) {
        return new Hypothesis("hint", APP.code(), uuid, SERVICE.code(), SERVICE.uuid(), "USES",
                List.of(new Evidence(APP.code(), "name", "Messaging"), new Evidence(SERVICE.code(), "name", "Messaging service")),
                List.of("Bei Echtzeitbedarf"), "Nachrichtendienst", "prepared", EDITION, origin, "policy",
                new English("Messaging service", List.of("If real-time communication is needed")));
    }

    private static final Hypothesis PREPARED = hypothesis(PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE, APP.uuid());
    private static final ArchitectureFragmentMatch SUGGESTION = fragment(ArchitectureFragmentMatch.VERSION, Status.SUGGESTED, PINS);

    private static AnalyzeRequirementCommand command(AnalysisScope scope, int limit, List<ArchitectureFragmentMatch> matches,
                                                      Hypothesis hint, Set<String> excluded) {
        var model = new AnalysisModelBinding(AnalysisModelBinding.State.BRIEF_UNASSIGNED, "repo", "workspace",
                "main", "a".repeat(40), 1L, "source", "b".repeat(64), EDITION, "v1", FULL.taxonomyRoots(),
                scope, null, Map.of(), List.of(), excluded, null);
        var plan = new CandidateRetrievalPlan(CandidateRetrievalPlan.DUTY_POLICY, StableIdentityHash.sha256(ORIGINAL),
                1, CODES, List.of(new CandidateRetrievalPlan.Query(SPAN, METHOD, CODES)), Map.of(), matches);
        var cohort = new CandidateCohort(EDITION, METHOD, CODES, Set.of(),
                hint == null ? null : new Focus("prepared", EDITION, true, List.of(hint)), Set.of(), plan);
        return new AnalyzeRequirementCommand(ORIGINAL, true, limit, "CUSTOM", "user", null, null, scope, null,
                null, null, null, AnalysisLanguage.ENGLISH, model, cohort);
    }

    private static AnalyzeRequirementCommand command(int limit) {
        return command(FULL, limit, List.of(SUGGESTION), PREPARED, Set.of());
    }

    private static TaxonomyNodeDto node(Binding pin) {
        var node = new TaxonomyNodeDto();
        node.setCode(pin.code()); node.setLevel(2); node.setTaxonomyRoot(pin.code().substring(0, 2));
        node.setUuid(pin.uuid()); node.setNameEn(pin.role());
        return node;
    }

    private static AnalysisResult result() {
        return new AnalysisResult(Map.of(), PINS.stream().map(FragmentArchitectureProjectionTest::node).toList());
    }

    private static RequirementArchitectureView project(AnalyzeRequirementCommand cmd) {
        return PartialArchitectureProjection.project(result(), cmd, ignored -> null);
    }

    @Test void capturesBothRolesAndTheUnverifiedPrerequisiteWithoutInventingAnAssessment() {
        var result = result();
        var view = PartialArchitectureProjection.project(result, command(0), ignored -> null);
        assertThat(view.getTotalElements()).isEqualTo(3);
        assertThat(view.getAnchors()).isEmpty();
        assertThat(result.getScores()).isEmpty();
        assertThat(view.getIncludedElements()).allSatisfy(element -> {
            assertThat(element.getOrigin()).isEqualTo(NodeOrigin.FRAGMENT_PROPOSAL);
            assertThat(element.getCatalogueUuid()).isNotBlank();
            assertThat(element.getFragmentProposal().evidence()).isEqualTo(SPAN);
            assertThat(element.isSelectedForImpact()).isFalse();
            assertThat(element.isAnchor()).isFalse();
            assertThat(element.recordedRelevance()).isNull();
        });
        var mapper = JsonMapper.builder().build();
        var copy = mapper.readValue(mapper.writeValueAsString(view), RequirementArchitectureView.class);
        assertThat(copy.getIncludedRelationships()).singleElement().satisfies(edge -> {
            assertThat(edge.getOrigin()).isEqualTo(RelationOrigin.FRAGMENT_PROPOSAL);
            assertThat(edge.getSourceCode()).isEqualTo(APP.code());
            assertThat(edge.getTargetCode()).isEqualTo(SERVICE.code());
            assertThat(edge.getRequirementEvidence()).isEmpty();
            assertThat(edge.getRecordedConfidence()).isNull();
            assertThat(edge.getIncludedBecause()).contains("If real-time", "Messaging service");
            assertThat(edge.getFragmentProposal().hypothesis()).isEqualTo(PREPARED);
            assertThat(edge.getFragmentProposal().targetEvidence()).isEqualTo(SPAN);
        });
        assertThat(project(command(3).withAnalysisLanguage(AnalysisLanguage.GERMAN))
                .getIncludedRelationships().getFirst().getIncludedBecause()).contains("Bei Echtzeitbedarf", "Nachrichtendienst");
        var repeated = PartialArchitectureProjection.project(result, command(3), ignored -> copy);
        assertThat(repeated.getTotalElements()).isEqualTo(3);
        assertThat(repeated.getTotalRelationships()).isOne();
    }

    @Test void budgetFavorsCompletePairsAndKeepsExistingEvidence() {
        var pair = project(command(2));
        assertThat(pair.getIncludedElements()).extracting(RequirementElementView::getNodeCode)
                .containsExactly(APP.code(), SERVICE.code());
        assertThat(pair.getTotalRelationships()).isOne();
        assertThat(pair.getNotes()).anyMatch(s -> s.startsWith("NODE_LIMIT:"));
        assertThat(project(command(1)).getIncludedRelationships()).isEmpty();
        var prior = pair.getIncludedElements().getFirst();
        prior.setOrigin(NodeOrigin.REQUIREMENT_EVIDENCE); prior.setFragmentProposal(null);
        var original = new RequirementArchitectureView(); original.setIncludedElements(List.of(prior));
        var view = PartialArchitectureProjection.project(result(), command(2), ignored -> original);
        assertThat(view.getIncludedElements().getFirst()).isSameAs(prior);
        assertThat(view.getTotalRelationships()).isOne();
        prior.setCatalogueUuid(OTHER.uuid());
        original.setIncludedRelationships(List.of());
        assertThat(PartialArchitectureProjection.project(result(), command(2), ignored -> original)
                .getIncludedRelationships()).isEmpty();
    }

    @Test void respectsSelectionVersionScopeAndFragmentDecision() {
        for (var scope : List.of(new AnalysisScope(Set.of(), AnalysisMode.FULL, false),
                new AnalysisScope(Set.of(), AnalysisMode.TAXONOMIES_ONLY, true))) {
            assertThat(project(command(scope, 3, List.of(SUGGESTION), PREPARED, Set.of())).getIncludedElements()).isEmpty();
        }
        assertThat(project(command(0).withCandidateCohort(null)).getIncludedElements()).isEmpty();
        var narrow = new AnalysisScope(Set.of("UA"), AnalysisMode.FULL, true);
        var view = project(command(narrow, 3, List.of(SUGGESTION), PREPARED, Set.of()));
        assertThat(view.getIncludedElements()).extracting(RequirementElementView::getNodeCode).containsExactly(APP.code());
        assertThat(view.getIncludedRelationships()).isEmpty();
        for (var f : List.of(fragment("c3-fragments-v5", Status.SUGGESTED, PINS),
                fragment(ArchitectureFragmentMatch.VERSION, Status.INCOMPLETE, PINS),
                fragment(ArchitectureFragmentMatch.VERSION, Status.EXCLUDED, PINS),
                fragment(ArchitectureFragmentMatch.VERSION, Status.PROFILE_SUPPRESSED, PINS))) {
            assertThat(project(command(FULL, 3, List.of(f), PREPARED, Set.of())).getIncludedElements()).isEmpty();
        }
    }

    @Test void rejectsStaleAndUnapprovedRowsAndLocalVetoes() {
        var result = result();
        result.getTree().getLast().setUuid(OTHER.uuid());
        var graph = PartialArchitectureProjection.project(result, command(3), ignored -> null);
        assertThat(graph.getIncludedElements()).extracting(RequirementElementView::getNodeCode).containsExactly(APP.code());
        assertThat(graph.getIncludedRelationships()).isEmpty();
        var unapproved = new Binding(APP.code(), APP.uuid(), APP.role(), "draft");
        var match = fragment(ArchitectureFragmentMatch.VERSION, Status.SUGGESTED, List.of(unapproved, SERVICE));
        assertThat(project(command(FULL, 3, List.of(match), PREPARED, Set.of())).getTotalElements()).isOne();
        assertThatThrownBy(() -> new CandidateCohort(EDITION, METHOD, CODES, Set.of(),
                new Focus("prepared", EDITION, true, List.of(PREPARED)),
                Set.of(new CandidateCohort.RejectedRelation(APP.code(), SERVICE.code(), "USES"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void neverJoinsSeparateFragmentsOrGuessesDependencies() {
        var left = fragment(ArchitectureFragmentMatch.VERSION, Status.SUGGESTED, List.of(APP));
        var right = new ArchitectureFragmentMatch("CONTINUITY_ACCESS", ArchitectureFragmentMatch.VERSION, Status.SUGGESTED,
                left.roles(), List.of(SERVICE), List.of());
        for (var cmd : List.of(command(FULL, 3, List.of(left, right), PREPARED, Set.of()),
                command(FULL, 3, List.of(SUGGESTION), null, Set.of()),
                command(FULL, 3, List.of(SUGGESTION), PREPARED, Set.of("USES")),
                command(FULL, 3, List.of(SUGGESTION), hypothesis("generated", APP.uuid()), Set.of()),
                command(FULL, 3, List.of(SUGGESTION), hypothesis(PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE, OTHER.uuid()), Set.of()))) {
            var view = project(cmd);
            assertThat(view.getTotalElements()).isGreaterThanOrEqualTo(2);
            assertThat(view.getIncludedRelationships()).isEmpty();
        }
    }
}
