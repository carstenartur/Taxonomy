package com.taxonomy.portfolio.service;

import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.RelationOrigin;

import java.util.HashSet;
import java.util.Objects;
import java.util.function.Supplier;

/** Validate against the original selection, independently of the current catalogue or workspace. */
public final class FragmentProposalScope {
    private FragmentProposalScope() {}

    public static void validate(AnalysisResult analysis, Supplier<String> originalText) {
        var view = analysis == null ? null : analysis.getArchitectureView();
        if (view == null) return;
        var scope = AnalysisScope.orDefault(analysis.getAnalysisScope());
        var selected = new HashSet<String>();
        if (view.getIncludedElements() != null) {
            for (var element : view.getIncludedElements()) {
                var code = element.getNodeCode();
                var root = element.getTaxonomySheet();
                boolean admitted = code != null && !code.isBlank() && root != null && !root.isBlank() && scope.selects(root);
                if (element.getOrigin() == NodeOrigin.FRAGMENT_PROPOSAL) {
                    if (!scope.architectureFragments() || !scope.includesRelations() || !admitted) {
                        throw PortfolioException.validation("Fragment proposal is outside the recorded taxonomy selection");
                    }
                    var proposal = element.getFragmentProposal();
                    String text = originalText.get();
                    if (text == null || proposal == null || proposal.hypothesis() != null
                            || !proposal.evidence().matches(text) || element.getScoreDetail() != null) {
                        throw PortfolioException.validation("Fragment role does not match the recorded requirement");
                    }
                }
                if (admitted) selected.add(code);
            }
        }
        if (view.getIncludedRelationships() == null) return;
        for (var relation : view.getIncludedRelationships()) {
            if (relation.getOrigin() != RelationOrigin.FRAGMENT_PROPOSAL) continue;
            if (!scope.architectureFragments() || !scope.includesRelations()
                    || !selected.contains(relation.getSourceCode()) || !selected.contains(relation.getTargetCode())) {
                throw PortfolioException.validation("Fragment relationship is outside the recorded analysis scope");
            }
            var proposal = relation.getFragmentProposal();
            var hypothesis = proposal == null ? null : proposal.hypothesis();
            String text = originalText.get();
            if (text == null || hypothesis == null || !proposal.evidence().matches(text) || !proposal.targetEvidence().matches(text)
                    || !Objects.equals(hypothesis.sourceCode(), relation.getSourceCode())
                    || !Objects.equals(hypothesis.targetCode(), relation.getTargetCode())
                    || !Objects.equals(hypothesis.relationType(), relation.getRelationType())
                    || relation.getRelationId() != null || !relation.getRequirementEvidence().isEmpty()
                    || relation.getRecordedConfidence() != null) {
                throw PortfolioException.validation("Fragment dependency does not match the recorded requirement and hypothesis");
            }
        }
    }
}
