package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.RequirementAnchor;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementRelationshipView;
import com.taxonomy.dto.RequirementNodeAssessment;
import static com.taxonomy.dto.RequirementNodeAssessment.*;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.TaxonomyNodeDto;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PartialArchitectureProjectionAnchorTest {
    @Test
    void oneAcceptedDirectAssessmentCreatesAnAnchorFromEffectiveEvidence() {
        var result = assessment(Map.of("IP-1018", 70d), List.of(familyTree()));

        var view = PartialArchitectureProjection.complete(result, null, 10);

        assertThat(view.getIncludedElements()).extracting(RequirementElementView::getNodeCode)
                .containsExactly("IP-1018");
        assertThat(view.getIncludedElements().getFirst().isAnchor()).isTrue();
        assertThat(view.getAnchors()).singleElement().satisfies(anchor -> {
            assertThat(anchor.getNodeCode()).isEqualTo("IP-1018");
            assertThat(anchor.getDirectScore()).isEqualTo(70);
        });
        assertThat(view.getTotalAnchors()).isEqualTo(1);
    }

    @Test
    void aConditionalProposalDoesNotDisplaceAnIndependentDirectAssessmentUnderTheViewLimit() {
        var result = assessment(Map.of("IP-1018", 70d), List.of(familyTree()));
        var conditional = new RequirementElementView();
        conditional.setNodeCode("IP-1021");
        conditional.setTaxonomySheet("IP");
        conditional.setOrigin(NodeOrigin.CONDITIONAL_CONTRIBUTION);
        var evidence = new RequirementArchitectureView();
        evidence.setIncludedElements(List.of(conditional));

        var view = PartialArchitectureProjection.complete(result, evidence, 1);

        assertThat(view.getIncludedElements()).extracting(RequirementElementView::getNodeCode).containsExactly("IP-1018");
        assertThat(view.getAnchors()).extracting(RequirementAnchor::getNodeCode).containsExactly("IP-1018");
        assertThat(view.getNotes()).anyMatch(note -> note.startsWith("NODE_LIMIT"));
    }

    @Test
    void directRelevanceOnTheSameCodePreservesTheQuotedPendingConditionAcrossRepeatedProjection() {
        var result = assessment(Map.of("IP-1018", 70d), List.of(familyTree()));
        var conditional = new RequirementElementView();
        conditional.setNodeCode("IP-1018");
        conditional.setTaxonomySheet("IP");
        conditional.setTitle("Report");
        conditional.setOrigin(NodeOrigin.CONDITIONAL_CONTRIBUTION);
        String reason = "The source says 'provide a report' when a review takes place.";
        conditional.setPresenceReason(reason);
        conditional.setIncludedBecause(reason);
        var evidence = new RequirementArchitectureView();
        evidence.setIncludedElements(List.of(conditional));

        var projected = PartialArchitectureProjection.complete(result, evidence, 1);
        var reopened = PartialArchitectureProjection.complete(result, projected, 1);

        assertThat(reopened.getIncludedElements()).singleElement().satisfies(node -> {
            assertThat(node.getOrigin()).isEqualTo(NodeOrigin.CONDITIONAL_CONTRIBUTION);
            assertThat(node.getPresenceReason()).isEqualTo(reason);
            assertThat(node.getIncludedBecause()).isEqualTo(reason);
            assertThat(node.getScoreDetail().effectiveRelevance()).isEqualTo(70);
            assertThat(node.getDirectLlmScore()).isEqualTo(70);
            assertThat(node.recordedRelevance()).isEqualTo(0.7);
            assertThat(node.isAnchor()).isFalse();
            assertThat(node.isSelectedForImpact()).isFalse();
        });
        assertThat(reopened.getAnchors()).isEmpty();
        assertThat(reopened.getIncludedRelationships()).isEmpty();
    }

    @Test
    void multipleDirectAssessmentsAreIdempotentAndKeepVerifiedRelationships() {
        var tree = productTree();
        var result = assessment(Map.of("IP-1065", 80d, "IP-1011", 70d), List.of(tree));
        var view = new RequirementArchitectureView();
        var verified = new RequirementRelationshipView();
        verified.setSourceCode("IP-1065");
        verified.setTargetCode("IP-1011");
        verified.setRelationType("SUPPORTS");
        verified.setOrigin(RelationOrigin.LLM_SUPPORTED);
        view.getIncludedRelationships().add(verified);

        PartialArchitectureProjection.complete(result, view, 10);
        PartialArchitectureProjection.complete(result, view, 10);

        assertThat(view.getIncludedElements()).extracting(RequirementElementView::getNodeCode)
                .containsExactlyInAnyOrder("IP-1065", "IP-1011");
        assertThat(view.getIncludedElements()).allMatch(RequirementElementView::isAnchor);
        assertThat(view.getAnchors()).extracting(RequirementAnchor::getNodeCode)
                .containsExactlyInAnyOrder("IP-1065", "IP-1011");
        assertThat(view.getAnchors()).filteredOn(anchor -> anchor.getNodeCode().equals("IP-1011"))
                .singleElement().satisfies(anchor -> {
                    assertThat(anchor.getDirectScore()).isEqualTo(56);
                    assertThat(anchor.getReason()).contains("raw score 70%", "effective relevance 56%");
                });
        assertThat(view.getTotalAnchors()).isEqualTo(2);
        assertThat(view.getIncludedElements()).filteredOn(element -> element.getNodeCode().equals("IP-1011"))
                .singleElement().satisfies(element -> {
                    assertThat(element.getScoreDetail().isProductSuitability()).isTrue();
                    assertThat(element.getDirectLlmScore()).isEqualTo(70);
                    assertThat(element.getRelevance()).isEqualTo(0.56);
                    assertThat(element.getScoreDetail().effectiveRelevance()).isEqualTo(56);
                });
        assertThat(view.getIncludedRelationships()).containsExactly(verified);
        assertThat(view.getTotalRelationships()).isEqualTo(1);
        assertThat(view.getIncludedElements()).filteredOn(element -> element.getNodeCode().equals("IP-1011"))
                .singleElement().satisfies(element -> assertThat(element.getParentNodeCode()).isEqualTo("IP-1065"));
    }

    @Test
    void preservesExistingValidAnchorWithoutDuplicatingItOnRepeatedCompletion() {
        var result = assessment(Map.of("IP-1018", 70d), List.of(familyTree()));
        var view = new RequirementArchitectureView();
        var element = new RequirementElementView();
        element.setNodeCode("IP-1018");
        element.setOrigin(NodeOrigin.DIRECT_SCORED);
        element.setAnchor(true);
        view.getIncludedElements().add(element);
        var existing = new RequirementAnchor("IP-1018", 70, "existing accepted assessment");
        view.getAnchors().add(existing);

        PartialArchitectureProjection.complete(result, view, 10);
        PartialArchitectureProjection.complete(result, view, 10);

        assertThat(view.getAnchors()).containsExactly(existing);
        assertThat(view.getTotalAnchors()).isEqualTo(1);
        assertThat(view.getIncludedElements()).singleElement().isSameAs(element);
    }

    @Test
    void excludesContainerZeroUnassessedAndOverLimitNodesFromAnchors() {
        var root = node("IP", null, "IP", 0, "Information Products");
        root.getChildren().add(node("IP-1018", "IP", "IP", 1, "Asset State Reports"));
        root.getChildren().add(node("IP-1021", "IP", "IP", 1, "Capability Reports"));
        var result = assessment(Map.of("IP", 100d, "IP-1018", 80d, "IP-1021", 0d, "IP-9999", 95d), List.of(root));

        var view = PartialArchitectureProjection.complete(result, null, 1);

        assertThat(view.getIncludedElements()).extracting(RequirementElementView::getNodeCode)
                .containsExactly("IP-1018");
        assertThat(view.getAnchors()).extracting(RequirementAnchor::getNodeCode).containsExactly("IP-1018");
        assertThat(view.getTotalAnchors()).isEqualTo(1);
        assertThat(view.getIncludedElements()).noneMatch(element -> element.getNodeCode().equals("IP-1021")
                || element.getNodeCode().equals("IP-9999") || element.getNodeCode().equals("IP"));
    }

    @Test
    void retainedGenericAutomaticEdgeAndAreaWrapperDoNotCountAsConcreteArchitecture() {
        var area = node("BP", null, "BP", 0, "Business Processes");
        var wrapper = node("BP-1000", "BP", "BP", 1, "Business Processes");
        var enable = node("BP-1327", "BP-1000", "BP", 2, "Enable");
        var process = node("BP-1351", "BP-1327", "BP", 3, "Education, Training, Exercises and Evaluation");
        area.getChildren().add(wrapper);
        wrapper.getChildren().add(enable);
        enable.getChildren().add(process);
        var service = node("CI-1151", "CI-1047", "CI", 4, "Education and Individual Training Services");
        var result = assessment(Map.of("BP-1000", 100d, "CI-1151", 80d, "BP-1351", 70d), List.of(area, service));
        var view = new RequirementArchitectureView();
        var generic = new RequirementRelationshipView();
        generic.setSourceCode("CI-1151");
        generic.setTargetCode("BP-1000");
        generic.setRelationType("SUPPORTS");
        generic.setOrigin(RelationOrigin.LLM_SUPPORTED);
        view.getIncludedRelationships().add(generic);

        PartialArchitectureProjection.complete(result, view, 10);

        assertThat(view.getIncludedRelationships()).isEmpty();
        assertThat(view.getAnchors()).extracting(RequirementAnchor::getNodeCode)
                .containsExactly("CI-1151", "BP-1351");
        assertThat(view.getNotes()).anyMatch(note -> note.startsWith("GENERIC_RELATION_CONTEXT:"));
        assertThat(result.getScores()).containsEntry("BP-1000", 100d);
    }

    @Test
    void retainsOriginalCatalogueTitlesForBothNewAndExistingEvidenceElements() {
        var source = node("BP-1016", "BP", "BP", 2, "Accounting");
        source.setNameDe("Rechnungswesen");
        var other = node("BP-1017", "BP", "BP", 2, "Acquire Data");
        other.setNameDe("Daten beschaffen");
        var existing = new RequirementElementView();
        existing.setNodeCode(other.getCode());
        existing.setTaxonomySheet("BP");
        existing.setTitle("My revised title");
        existing.setHierarchyPath("BP > BP-1017");
        var view = new RequirementArchitectureView();
        view.getIncludedElements().add(existing);
        var result = assessment(Map.of(source.getCode(), 90d, other.getCode(), 89d), List.of(source, other));
        PartialArchitectureProjection.complete(result, view, 10);
        assertThat(view.getIncludedElements()).extracting(element -> element.displayTitle(true))
                .containsExactlyInAnyOrder("Rechnungswesen", "My revised title");
        assertThat(existing.getCatalogueTitles().de()).isEqualTo("Daten beschaffen");
        assertThat(view.getIncludedElements()).extracting(RequirementElementView::getTitle)
                .containsExactlyInAnyOrder("Accounting", "My revised title");
    }

    @Test
    void unresolvedRoleRemainsScoredAndBothOriginalQuestionsRemainAvailable() {
        var code = "BR-1220";
        var result = assessment(Map.of(code, 45d), List.of(node(code, "BR", "BR", 1, "Capability Sustainment Manager")));
        var first = claim(EvidenceStatus.UNRESOLVED, Necessity.OPTIONAL, Scope.EXISTING_ENVIRONMENT, "", "Who decides?");
        var second = claim(EvidenceStatus.UNRESOLVED, Necessity.OPTIONAL, Scope.EXISTING_ENVIRONMENT, "", "When is the decision shown?");
        result.setNodeAssessments(Map.of(code, List.of(first, second)));

        var direct = new RequirementElementView();
        direct.setNodeCode(code);
        direct.setOrigin(NodeOrigin.DIRECT_SCORED);
        direct.setAnchor(true);
        direct.setSelectedForImpact(true);
        var view = new RequirementArchitectureView();
        view.getIncludedElements().add(direct);
        view.getAnchors().add(new RequirementAnchor(code, 45, "Previously selected by score"));

        PartialArchitectureProjection.complete(result, view, 1);

        assertThat(view.getIncludedElements()).isEmpty();
        assertThat(view.getAnchors()).isEmpty();
        assertThat(PartialArchitectureProjection.directArchitectureScores(result)).isEmpty();
        assertThat(result.getScores()).containsEntry(code, 45d);
        assertThat(result.getNodeAssessments().get(code)).extracting(RequirementNodeAssessment::question)
                .containsExactly("Who decides?", "When is the decision shown?");
    }

    @Test
    void optionsAndConflictsRemainInEvidenceAndNeverConsumeTheDirectAnchorBudget() {
        var codes = List.of("BR-1", "BR-2", "BR-3", "BR-4", "BR-5", "BR-6", "BR-7");
        var result = assessment(Map.of("BR-1", 99d, "BR-2", 98d, "BR-3", 97d, "BR-4", 96d,
                "BR-5", 95d, "BR-6", 94d, "BR-7", 40d),
                codes.stream().map(code -> node(code, "BR", "BR", 1, code)).toList());
        var supported = claim(EvidenceStatus.SUPPORTED, Necessity.REQUIRED, Scope.DELIVERY, "", "");
        var conflict = claim(EvidenceStatus.CONFLICT, Necessity.REQUIRED, Scope.DELIVERY, "", "");
        result.setNodeAssessments(Map.of("BR-1", List.of(conflict),
                "BR-2", List.of(claim(EvidenceStatus.SUPPORTED, Necessity.OPTIONAL, Scope.DELIVERY, "if selected", "")),
                "BR-3", List.of(claim(EvidenceStatus.SUPPORTED, Necessity.ALTERNATIVE, Scope.DELIVERY, "if selected", "")),
                "BR-4", List.of(claim(EvidenceStatus.OUT_OF_SCOPE, Necessity.REQUIRED, Scope.EXCLUDED, "", "")),
                "BR-5", List.of(claim(EvidenceStatus.NOT_APPLICABLE, Necessity.CONTEXT, Scope.UNSPECIFIED, "", "")),
                "BR-6", List.of(claim(EvidenceStatus.SUPPORTED, Necessity.REQUIRED, Scope.EXCLUDED, "", "")),
                "BR-7", List.of(conflict, supported)));

        var view = PartialArchitectureProjection.complete(result, null, 1);

        assertThat(view.getAnchors()).extracting(RequirementAnchor::getNodeCode).containsExactly("BR-7");
        assertThat(result.getNodeAssessments()).hasSize(7);
        assertThat(result.getScores()).hasSize(7);
        assertThat(view.getIncludedElements().getFirst().isSelectedForImpact()).isTrue();
    }

    @Test
    void independentlyEvidencedSourceAndRelationRemainWithoutAScoreAnchor() {
        var result = assessment(Map.of("IP-1018", 90d, "IP-1021", 60d), List.of(familyTree()));
        var unresolved = claim(EvidenceStatus.UNRESOLVED, Necessity.OPTIONAL, Scope.EXISTING_ENVIRONMENT, "", "Who supplies it?");
        result.setNodeAssessments(Map.of("IP-1018", List.of(unresolved), "IP-1021", List.of(unresolved)));
        var view = new RequirementArchitectureView();
        for (String code : List.of("IP-1018", "IP-1021")) {
            var element = new RequirementElementView();
            element.setNodeCode(code);
            element.setOrigin(code.equals("IP-1018") ? NodeOrigin.REQUIREMENT_EVIDENCE : NodeOrigin.RELATION_EVIDENCE);
            view.getIncludedElements().add(element);
        }
        var edge = new RequirementRelationshipView();
        edge.setSourceCode("IP-1018");
        edge.setTargetCode("IP-1021");
        edge.setOrigin(RelationOrigin.LLM_SUPPORTED);
        view.getIncludedRelationships().add(edge);

        PartialArchitectureProjection.complete(result, view, 10);

        assertThat(view.getIncludedElements()).hasSize(2);
        assertThat(view.getIncludedRelationships()).containsExactly(edge);
        assertThat(view.getAnchors()).isEmpty();
    }

    private static RequirementNodeAssessment claim(EvidenceStatus status, Necessity necessity, Scope scope,
                                                    String condition, String question) {
        return new RequirementNodeAssessment("Source passage", List.of(SubjectKind.ROLE), List.of(RequirementKind.FUNCTIONAL),
                ContributionType.SUPPORTS, status, EvidenceBasis.EXPLICIT, necessity, scope, condition, "Rationale", question);
    }

    private static AnalysisResult assessment(Map<String, Double> scores, List<TaxonomyNodeDto> tree) {
        var result = new AnalysisResult(scores, tree);
        result.setStatus("PARTIAL");
        return result;
    }

    private static TaxonomyNodeDto familyTree() {
        var root = node("IP", null, "IP", 0, "Information Products");
        root.getChildren().add(node("IP-1018", "IP", "IP", 1, "Asset State Reports"));
        root.getChildren().add(node("IP-1021", "IP", "IP", 1, "Capability Reports"));
        return root;
    }

    private static TaxonomyNodeDto productTree() {
        var root = node("IP", null, "IP", 0, "Information Products");
        var parent = node("IP-1065", "IP", "IP", 1, "Product category");
        parent.getChildren().add(node("IP-1011", "IP-1065", "IP", 2, "Target Controls"));
        root.getChildren().add(parent);
        return root;
    }

    private static TaxonomyNodeDto node(String code, String parent, String root, int level, String name) {
        var node = new TaxonomyNodeDto();
        node.setCode(code);
        node.setParentCode(parent);
        node.setTaxonomyRoot(root);
        node.setLevel(level);
        node.setNameEn(name);
        if (code.equals("IP-1011")) node.setAnalysisRole("PRODUCT");
        if (code.equals("IP-1018") || code.equals("IP-1021")) node.setAnalysisRole("PRODUCT_FAMILY");
        return node;
    }
}
