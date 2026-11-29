package com.taxonomy.analysis.service;

import com.taxonomy.analysis.usecase.PartialArchitectureProjection;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.dto.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static com.taxonomy.dto.RequirementNodeAssessment.*;
import static org.assertj.core.api.Assertions.assertThat;

class SiblingAssessmentReviewsTest {
    private static final String FIRST = "IP-1412", SECOND = "IP-1918";
    private static final String REASON = "The portal separates public information and decisions.";
    private static final String QUOTE = "The portal shows the decision.";
    private static final Map<String, Double> SCORES = Map.of(FIRST, 25d, SECOND, 25d);
    private static final Map<String, String> REASONS = Map.of(FIRST, REASON, SECOND, REASON);
    private static final Map<String, List<RequirementNodeAssessment>> CLAIMS =
            Map.of(FIRST, List.of(claim("Same passage interpretation")), SECOND, List.of(claim("Same passage interpretation")));

    @Test
    void onePositiveCompletionRequiresDistinctionButPreservesScoresPassagesAndIndependentEvidence() {
        var first = node(FIRST, "IP", "Informs about a crisis.");
        var second = node(SECOND, "IP", "Confirms a travel order.");
        var reviews = review(List.of(first, second), SCORES, REASONS, CLAIMS);
        assertThat(reviews).containsExactly(new SiblingAssessmentReview("IP", List.of(FIRST, SECOND)));
        var result = new AnalysisResult(SCORES, List.of(dto(first), dto(second)));
        result.setNodeAssessments(CLAIMS);
        result.setReasons(REASONS);
        result.setAnalysisLanguage(AnalysisLanguage.GERMAN);
        result.setSiblingAssessmentReviews(reviews);

        var mapper = new ObjectMapper();
        var restored = mapper.readValue(mapper.writeValueAsString(result), AnalysisResult.class);
        var view = PartialArchitectureProjection.complete(restored, null, 5);
        assertThat(view.getIncludedElements()).isEmpty();
        assertThat(view.getAnchors()).isEmpty();
        assertThat(view.getNotes()).anySatisfy(note -> assertThat(note).contains(FIRST, SECOND, "fachlich nicht voneinander abgegrenzt", "Prüfen Sie"));
        assertThat(restored.getScores()).isEqualTo(SCORES);
        assertThat(restored.getNodeAssessments()).isEqualTo(CLAIMS);
        assertThat(restored.getReasons()).isEqualTo(REASONS);

        var endpoint = new RequirementElementView();
        endpoint.setNodeCode(FIRST);
        endpoint.setOrigin(NodeOrigin.REQUIREMENT_EVIDENCE);
        view.getIncludedElements().add(endpoint);
        PartialArchitectureProjection.complete(restored, view, 5);
        assertThat(view.getIncludedElements()).containsExactly(endpoint);
        assertThat(view.getAnchors()).isEmpty();

        restored.setReasons(Map.of(FIRST, "Separately verified reason", SECOND, REASON));
        var reassessed = PartialArchitectureProjection.complete(restored, null, 5);
        assertThat(reassessed.getAnchors()).extracting(RequirementAnchor::getNodeCode).containsExactlyInAnyOrder(FIRST, SECOND);
        assertThat(reassessed.getNotes()).noneMatch(line -> line.contains("fachlich nicht voneinander abgegrenzt"));
    }

    @Test
    void sameSourceAloneAndIndependentCompletionsDoNotCreateReviews() {
        var nodes = List.of(node(FIRST, "IP", "Public information."), node(SECOND, "IP", "Travel confirmation."));
        assertThat(review(nodes, SCORES, Map.of(FIRST, REASON, SECOND, "Travel is different."), CLAIMS)).isEmpty();
        assertThat(review(nodes, SCORES, REASONS,
                Map.of(FIRST, CLAIMS.get(FIRST), SECOND, List.of(claim("A different interpretation."))))).isEmpty();
        assertThat(review(nodes, Map.of(FIRST, 25d, SECOND, 0d), REASONS, CLAIMS)).isEmpty();
        assertThat(review(List.of(nodes.getFirst()), SCORES, REASONS, CLAIMS)).isEmpty();
        assertThat(review(List.of(nodes.getLast()), SCORES, REASONS, CLAIMS)).isEmpty();
    }

    @Test
    void requiresDifferentDefinitionsUnderTheSameActualParent() {
        var first = node(FIRST, "IP", "Public information.");
        assertThat(review(List.of(first, node(SECOND, "OTHER", "Travel order.")), SCORES, REASONS, CLAIMS)).isEmpty();
        assertThat(review(List.of(first, node(SECOND, "IP", "  Public   INFORMATION. ")), SCORES, REASONS, CLAIMS)).isEmpty();
        assertThat(review(List.of(first, node(SECOND, "IP", null)), SCORES, REASONS, CLAIMS)).isEmpty();
    }

    @Test
    void comparesGermanFallbackDefinitionsOnlyWithOtherGermanDefinitions() {
        var german = node(FIRST, "IP", null);
        german.setDescriptionDe("Öffentliche Warnung");
        var other = node(SECOND, "IP", "  ");
        other.setDescriptionDe("Meldebestätigung");
        assertThat(review(List.of(german, other), SCORES, REASONS, CLAIMS))
                .containsExactly(new SiblingAssessmentReview("IP", List.of(FIRST, SECOND)));
        other.setDescriptionEn("Confirmation of receipt");
        assertThat(review(List.of(german, other), SCORES, REASONS, CLAIMS)).isEmpty();
    }

    private static List<SiblingAssessmentReview> review(List<TaxonomyNode> nodes, Map<String, Double> scores,
            Map<String, String> reasons, Map<String, List<RequirementNodeAssessment>> assessments) {
        var parsed = new LlmService.ScoreParseResult(scores, reasons, null, Map.of(), assessments);
        return parsed.siblingReviews(nodes);
    }

    private static RequirementNodeAssessment claim(String rationale) {
        return new RequirementNodeAssessment(QUOTE, List.of(SubjectKind.INFORMATION), List.of(RequirementKind.FUNCTIONAL),
                ContributionType.SUPPORTS, EvidenceStatus.SUPPORTED, EvidenceBasis.EXPLICIT, Necessity.REQUIRED,
                Scope.DELIVERY, "", rationale, "");
    }

    private static TaxonomyNode node(String code, String parent, String description) {
        var node = new TaxonomyNode();
        node.setCode(code);
        node.setParentCode(parent);
        node.setNameEn("Same name");
        node.setDescriptionEn(description);
        return node;
    }

    private static TaxonomyNodeDto dto(TaxonomyNode node) {
        var dto = new TaxonomyNodeDto();
        dto.setCode(node.getCode());
        dto.setParentCode(node.getParentCode());
        dto.setTaxonomyRoot("IP");
        dto.setNameEn(node.getNameEn());
        dto.setLevel(2);
        return dto;
    }
}
