package com.taxonomy.portfolio.reformulation;

import com.taxonomy.diagram.*;
import com.taxonomy.dto.*;
import com.taxonomy.export.DiagramPresentation;
import com.taxonomy.export.reformulation.FrozenReformulationArchitecture;
import com.taxonomy.portfolio.dto.PortfolioDtos.*;
import com.taxonomy.portfolio.model.PortfolioTypes.MappingOrigin;
import com.taxonomy.portfolio.service.PortfolioJsonCodec;
import com.taxonomy.reformulation.ReformulationBaseline;
import org.springframework.stereotype.Component;

import java.util.*;

/** Decode and validate ONLY the baseline's captured bytes, never a live catalogue or snapshot. */
@Component
final class FrozenReformulationArchitectureAssembler {
    private final PortfolioJsonCodec json;
    FrozenReformulationArchitectureAssembler(PortfolioJsonCodec json) { this.json = json; }

    FrozenReformulationArchitecture assemble(ReformulationBaseline baseline) {
        var frozen = baseline.frozenContext();
        SnapshotDetail detail = required(frozen, "snapshotDetail", SnapshotDetail.class);
        AnalysisResult payload = json.read(baseline.snapshotPayload(), AnalysisResult.class);
        TaxonomyNodeDto[] catalogue = required(frozen, "catalogue", TaxonomyNodeDto[].class);
        ElementMappingView[] elements = required(frozen, "elementMappings", ElementMappingView[].class);
        RelationMappingView[] relations = required(frozen, "relationMappings", RelationMappingView[].class);
        RequirementVersionView version = required(frozen, "sourceVersion", RequirementVersionView.class);
        ProjectView project = required(frozen, "project", ProjectView.class);
        var summary = detail.summary();
        var scope = baseline.scope();
        check(matchesSnapshotSource(baseline, summary), "Snapshot source identity disagrees with the baseline");
        check(Objects.equals(version.id(), baseline.sourceVersionId())
                && summary.requirementVersionNumber() == version.versionNumber()
                && Objects.equals(version.text(), baseline.originalText())
                && Objects.equals(version.contentHash(), baseline.originalTextHash())
                && Objects.equals(project.id(), scope.projectId())
                && Objects.equals(project.workspaceId(), scope.workspaceId()), "Frozen source/project disagrees with the baseline");
        check(payload != null && detail.analysis() != null && Objects.equals(json.write(payload), json.write(detail.analysis())),
                "Snapshot payload disagrees with frozen snapshot detail");
        check(Objects.equals(summary.workspaceId(), scope.workspaceId()),
                "Frozen snapshot workspace disagrees with the baseline");
        var viewContext = payload.getViewContext();
        if (viewContext != null) {
            check(Objects.equals(summary.branchName(), viewContext.basedOnBranch())
                    && Objects.equals(summary.commitSha(), viewContext.basedOnCommit()),
                    "Frozen analysis branch/commit disagrees with the snapshot summary");
        }
        check(Objects.equals(json.write(elements), json.write(detail.elementMappings()))
                && Objects.equals(json.write(relations), json.write(detail.relationMappings()))
                && Objects.equals(json.write(catalogue), json.write(detail.analysis().getTree() == null ? List.of() : detail.analysis().getTree())),
                "Frozen catalogue or mappings disagree with snapshot detail");

        var retainedRows = CatalogueSourceUuids.retainedRows(Arrays.asList(catalogue));
        var sourceUuids = new HashMap<>(retainedRows.uuids());
        var declaredUuids = new HashMap<String, String>();
        var names = new HashMap<String, TaxonomyNodeDto>();
        for (var root : catalogue) index(root, names);
        var view = payload.getArchitectureView();
        boolean candidate = payload.hasCandidateReview() || view != null && view.hasCandidateReview();
        var unscoredElements = new HashSet<String>();
        var proposals = new HashMap<String, DiagramNode.FragmentProposal>();
        var assignments = new HashMap<String, TaxonomyResponsibilityLookup.Assignment>();
        if (view != null && view.getIncludedElements() != null) {
            for (var element : view.getIncludedElements()) {
                if (element.getOrigin() == NodeOrigin.FRAGMENT_PROPOSAL) {
                    proposals.put(element.getNodeCode(), new DiagramNode.FragmentProposal(
                            element.getIncludedBecause(), element.getPresenceReason()));
                }
                if (element.getScoreDetail() == null && com.taxonomy.dto.NodeOrigin.isRequirementEvidence(element.getOrigin()))
                    unscoredElements.add(element.getNodeCode());
                String explicit = element.claimedCatalogueUuid();
                declaredUuids.put(element.getNodeCode(), explicit);
                if (explicit != null && !explicit.equals(sourceUuids.get(element.getNodeCode()))) sourceUuids.remove(element.getNodeCode());
                if (element.getResponsibility() != null) assignments.putIfAbsent(element.getNodeCode(), element.getResponsibility());
            }
        }
        var nodes = new ArrayList<DiagramNode>();
        var nodeIds = new HashSet<String>();
        var elementDetails = new ArrayList<String>();
        for (var element : elements) {
            check(element.id() != null && element.id() > 0 && baseline.snapshotId().equals(element.snapshotId())
                    && present(element.nodeCode()) && nodeIds.add(element.nodeCode()) && names.containsKey(element.nodeCode()),
                    "Invalid frozen element mapping");
            var node = names.get(element.nodeCode());
            var label = baseline.language().equals("de") ? node.getNameDe() : node.getNameEn();
            if (!present(label)) label = present(element.nodeTitle()) ? element.nodeTitle() : element.nodeCode();
            var proposal = proposals.get(element.nodeCode());
            if (proposal == null && element.mappingOrigin() == MappingOrigin.FRAGMENT_PROPOSAL)
                proposal = new DiagramNode.FragmentProposal(null, element.presenceReason());
            if (proposal != null) label = DiagramPresentation.fragmentProposalTitle(label, baseline.language().equals("de"));
            String parent = node.getParentCode();
            nodes.add(new DiagramNode(element.nodeCode(), label,
                    Objects.toString(element.taxonomyRoot(), "Unknown"), proposal == null ? element.relevance() : 0,
                    proposal == null && element.directScore() > 0, 0, node.getLevel(), element.selectedForImpact(),
                    parent, false, assignments.get(element.nodeCode()),
                    candidate || proposal != null || unscoredElements.contains(element.nodeCode())
                            ? new DiagramNode.MissingMeasurements(true, false) : null,
                    sourceUuids.get(element.nodeCode()),
                    retainedRows.origin(element.nodeCode(), element.taxonomyRoot(), declaredUuids.get(element.nodeCode()),
                            com.taxonomy.dto.CatalogueElementOrigin.revision(payload.getModelBinding())),
                    CatalogueTerm.from(retainedRows.row(element.nodeCode(), element.taxonomyRoot(), declaredUuids.get(element.nodeCode()))),
                    proposal));
            elementDetails.add(element.nodeCode() + " — " + label + " · " + Objects.toString(element.presenceReason(), "")
                    + " · " + Objects.toString(baseline.language().equals("de") ? node.getDescriptionDe() : node.getDescriptionEn(), "")
                    + " · " + element.reviewStatus());
        }
        // The saved analysis view can contain directed relations even when no mapping row was indexed.
        // Its identity remains distinct; every occurrence is retained, including parallel edges.
        var edges = new ArrayList<DiagramEdge>();
        var edgeIds = new HashSet<String>();
        var relationDetails = new ArrayList<String>();
        record Direction(String source, String target, String type, boolean fragment) {}
        var saved = view == null || view.getIncludedRelationships() == null
                ? List.<RequirementRelationshipView>of() : view.getIncludedRelationships();
        // Consume only one saved occurrence per indexed mapping. Preserve direction, provenance
        // and original ordinals even when parallel edges have different explanations.
        var pending = new HashMap<Direction, ArrayDeque<Integer>>();
        var matched = new BitSet();
        for (int i = 0; i < saved.size(); i++) {
            var relation = saved.get(i);
            var key = new Direction(relation.getSourceCode(), relation.getTargetCode(), relation.getRelationType(),
                    relation.getOrigin() == RelationOrigin.FRAGMENT_PROPOSAL);
            pending.computeIfAbsent(key, ignored -> new ArrayDeque<>()).add(i);
        }
        for (var relation : relations) {
            check(relation.id() != null && relation.id() > 0 && baseline.snapshotId().equals(relation.snapshotId()),
                    "Invalid frozen relation mapping identity");
            var key = new Direction(relation.sourceCode(), relation.targetCode(), relation.relationType(),
                    RelationOrigin.FRAGMENT_PROPOSAL.name().equals(relation.relationOrigin()));
            var occurrences = pending.get(key);
            Integer index = occurrences == null ? null : occurrences.poll();
            if (index != null) matched.set(index);
            addEdge(edges, edgeIds, nodeIds, "edge-" + relation.id(), relation.sourceCode(), relation.targetCode(),
                    relation.relationType(), relation.relevance(), relation.relationCategory(), candidate,
                    key.fragment(), relation.presenceReason(), index == null ? null : saved.get(index));
            relationDetails.add("edge-" + relation.id() + " · " + relation.sourceCode() + " → " + relation.targetCode()
                    + " · " + relation.relationType() + " · " + Objects.toString(relation.presenceReason(), "")
                    + " · " + relation.reviewStatus());
        }
        for (int i = 0; i < saved.size(); i++) {
            var relation = saved.get(i);
            String id = "view-" + (i + 1);
            boolean fragment = relation.getOrigin() == RelationOrigin.FRAGMENT_PROPOSAL;
            String explanation = fragment
                    ? java.util.stream.Stream.of(relation.getPresenceReason(), relation.getDerivationReason(), relation.getIncludedBecause())
                        .filter(FrozenReformulationArchitectureAssembler::present).distinct().collect(java.util.stream.Collectors.joining(" · "))
                    : Objects.toString(relation.getPresenceReason(), "");
            if (matched.get(i)) {
                relationDetails.add(id + " · matching saved mapping projection · " + explanation);
                continue;
            }
            addEdge(edges, edgeIds, nodeIds, id, relation.getSourceCode(), relation.getTargetCode(),
                    relation.getRelationType(), relation.getPropagatedRelevance(), relation.getRelationCategory(), candidate,
                    fragment, relation.getPresenceReason(), relation);
            relationDetails.add(id + " · " + relation.getSourceCode() + " → " + relation.getTargetCode()
                    + " · " + relation.getRelationType() + " · " + explanation);
        }
        var gaps = new ArrayList<String>();
        if (detail.gapAnalysis() != null) {
            var gap = detail.gapAnalysis();
            gap.getJudgments().forEach(g -> gaps.add("Obligation: " + g.ruleId() + " · " + g.sourceNodeCode()
                    + " · " + g.status() + " · " + g.description()));
            gaps.addAll(gap.getNotes());
        }
        var warnings = new ArrayList<String>();
        warnings.addAll(payload.getWarnings());
        warnings.addAll(payload.getScoreSemanticsWarnings());
        if (payload.getErrorMessage() != null) warnings.add(payload.getErrorMessage());
        if (summary.errorMessage() != null) warnings.add(summary.errorMessage());
        var identity = new TreeMap<String, String>();
        identity.put("Snapshot", baseline.snapshotId());
        identity.put("Repository", scope.repositoryId());
        identity.put("Workspace", Objects.toString(scope.workspaceId(), "—"));
        identity.put("Offer workspace branch", scope.branch());
        identity.put("Snapshot branch", Objects.toString(summary.branchName(), "—"));
        identity.put("Analysis based-on branch", payload.getViewContext() == null ? "—" : Objects.toString(payload.getViewContext().basedOnBranch(), "—"));
        identity.put("Analysis based-on commit", payload.getViewContext() == null ? "—" : Objects.toString(payload.getViewContext().basedOnCommit(), "—"));
        identity.put("Includes provisional relations", viewContext == null ? "Unknown" : Boolean.toString(viewContext.includesProvisionalRelations()));
        identity.put("Projection stale", viewContext == null ? "Unknown" : Boolean.toString(viewContext.projectionStale()));
        identity.put("Index stale", viewContext == null ? "Unknown" : Boolean.toString(viewContext.indexStale()));
        identity.put("Provider / model", Objects.toString(summary.provider(), "—") + " / " + Objects.toString(summary.modelName(), "—"));
        identity.put("Status", Objects.toString(summary.status(), "—"));
        return new FrozenReformulationArchitecture(new DiagramModel("Frozen architecture · " + baseline.snapshotId(),
                nodes, edges, new DiagramLayout("LR", true)), identity, gaps, warnings,
                detail.gapAnalysis() != null, elementDetails, relationDetails,
                new FrozenReformulationArchitecture.SourceIdentity(scope.projectId(), scope.requirementId(),
                        version.id(), version.versionNumber(), summary.taxonomyFingerprint(),
                        summary.provider(), summary.modelName()));
    }

    static boolean matchesSnapshotSource(ReformulationBaseline baseline, SnapshotSummary summary) {
        var scope = baseline.scope();
        return summary != null && Objects.equals(summary.id(), baseline.snapshotId())
                && Objects.equals(summary.projectId(), scope.projectId())
                && Objects.equals(summary.requirementId(), scope.requirementId())
                && Objects.equals(summary.requirementVersionId(), baseline.sourceVersionId());
    }

    private <T> T required(Map<String, String> frozen, String key, Class<T> type) {
        check(present(frozen.get(key)), "Missing frozen " + key);
        T value = json.read(frozen.get(key), type);
        check(value != null, "Missing frozen " + key);
        return value;
    }
    private static void index(TaxonomyNodeDto node, Map<String, TaxonomyNodeDto> names) {
        check(node != null && present(node.getCode()) && names.putIfAbsent(node.getCode(), node) == null,
                "Duplicate or invalid frozen catalogue node");
        if (node.getChildren() != null) node.getChildren().forEach(child -> index(child, names));
    }
    private static void addEdge(List<DiagramEdge> edges, Set<String> ids, Set<String> nodes, String id,
            String source, String target, String type, double relevance, String category, boolean unscored,
            boolean fragment, String presenceReason, RequirementRelationshipView saved) {
        check(ids.add(id) && present(source) && present(target) && nodes.contains(source) && nodes.contains(target)
                && present(type), "Invalid directed frozen relation " + id);
        var metadata = fragment
                ? new DiagramRelationMetadata(null, RelationOrigin.FRAGMENT_PROPOSAL, null,
                        saved == null ? null : saved.getIncludedBecause(), saved == null ? null : saved.getDerivationReason(),
                        saved != null && present(saved.getPresenceReason()) ? saved.getPresenceReason() : presenceReason,
                        null, List.of(), true, saved == null ? null : saved.getFragmentProposal())
                : unscored ? DiagramRelationMetadata.unscored() : null;
        edges.add(new DiagramEdge(id, source, target, type, fragment ? 0.0 : relevance, category, metadata));
    }
    private static boolean present(String value) { return value != null && !value.isBlank(); }
    private static void check(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }
}
