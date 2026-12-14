package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.*;
import com.taxonomy.analysis.service.AnalysisStoppedException.Reason;
import java.util.*;
import java.util.function.Function;

/**
 * Bounded, local-only projection of accepted assessments from the result's own catalogue snapshot.
 * Complements an evidence view using admitted data only. Local design options remain separate
 * from verified edges. No live catalogue data or provider calls are needed.
 */
public final class PartialArchitectureProjection {
    private static final int MAX_SNAPSHOT_NODES = 100_000;
    private static final int MAX_PATH_DEPTH = 256;
    private PartialArchitectureProjection() { }

    public static RequirementArchitectureView complete(AnalysisResult result, RequirementArchitectureView view, int maxNodes) {
        return complete(result, view, maxNodes, null, null);
    }

    /** Supply retained navigation-only identities before the evidence projection selects its nodes. */
    public static RequirementArchitectureView completeEvidence(AnalysisResult result,
            Function<Set<String>, RequirementArchitectureView> evidenceProjection, int maxNodes) {
        return complete(result, null, maxNodes, Objects.requireNonNull(evidenceProjection), null);
    }

    /** New analyses may carry a versioned set of fragment options alongside the assessed graph. */
    public static RequirementArchitectureView project(AnalysisResult result, AnalyzeRequirementCommand command,
            Function<Set<String>, RequirementArchitectureView> projection) {
        // Cancellation and memory pressure retain existing evidence without materializing new options.
        boolean retainOnly = Reason.CANCELLED.matches(result.getErrorMessage())
                || Reason.MEMORY_PRESSURE.matches(result.getErrorMessage());
        return complete(result, null, command.maxArchitectureNodes(), Objects.requireNonNull(projection),
                retainOnly ? null : command);
    }

    /** Legacy callers may only seed the graph from scores that are compatible with retained passage evidence. */
    static Map<String, Double> directArchitectureScores(AnalysisResult result) {
        return DirectArchitectureAnchors.filterScores(result.getScores(), result.getNodeAssessments(),
                result.activeSiblingAssessmentReviews());
    }

    private static RequirementArchitectureView complete(AnalysisResult result, RequirementArchitectureView view, int maxNodes,
            Function<Set<String>, RequirementArchitectureView> evidenceProjection, AnalyzeRequirementCommand command) {
        Objects.requireNonNull(result);
        var index = new LinkedHashMap<String, TaxonomyNodeDto>();
        var ambiguous = new HashSet<String>();
        var visited = Collections.newSetFromMap(new IdentityHashMap<TaxonomyNodeDto, Boolean>());
        var pending = new ArrayDeque<TaxonomyNodeDto>();
        boolean truncated = false;
        if (result.getTree() != null) for (var root : result.getTree()) {
            if (pending.size() >= MAX_SNAPSHOT_NODES) { truncated = true; break; }
            if (root != null) pending.addLast(root);
        }
        int inspected = 0;
        while (!pending.isEmpty() && inspected++ < MAX_SNAPSHOT_NODES) {
            var node = pending.removeFirst();
            if (!visited.add(node)) continue;
            String code = node.getCode();
            if (code != null && !code.isBlank() && index.putIfAbsent(code, node) != null) ambiguous.add(code);
            if (node.getChildren() != null) for (var child : node.getChildren()) {
                if (pending.size() >= MAX_SNAPSHOT_NODES) { truncated = true; break; }
                if (child != null) pending.addLast(child);
            }
        }
        ambiguous.forEach(index::remove);
        var navigationContext = new HashSet<String>();
        index.values().stream().filter(node -> node.architectureNavigationOnly(index.get(node.getParentCode())))
                .forEach(node -> navigationContext.add(node.getCode()));
        if (evidenceProjection != null) {
            view = evidenceProjection.apply(navigationContext);
        }
        if (view == null) view = new RequirementArchitectureView();
        var notes = new LinkedHashSet<>(view.getNotes() == null ? List.<String>of() : view.getNotes());
        for (var review : result.activeSiblingAssessmentReviews())
            notes.add(review.message(result.getAnalysisLanguage() == AnalysisLanguage.GERMAN));
        if (truncated || !pending.isEmpty() || !ambiguous.isEmpty()) notes.add("CATALOGUE_PROJECTION_LIMIT: only unambiguous retained catalogue nodes are shown.");

        var relationships = new ArrayList<>(view.getIncludedRelationships() == null
                ? List.<RequirementRelationshipView>of() : view.getIncludedRelationships());
        int before = relationships.size();
        var discardedEndpoints = new HashSet<String>();
        relationships.removeIf(relation -> {
            if (relation.getOrigin() != RelationOrigin.LLM_SUPPORTED
                    || !navigationContext.contains(relation.getSourceCode()) && !navigationContext.contains(relation.getTargetCode())) return false;
            discardedEndpoints.add(relation.getSourceCode());
            discardedEndpoints.add(relation.getTargetCode());
            return true;
        });
        if (relationships.size() < before) notes.add("GENERIC_RELATION_CONTEXT: " + (before - relationships.size())
                + " automatic relationships used a taxonomy container. See retained analysis evidence for context.");
        var retainedEndpoints = new HashSet<String>();
        relationships.forEach(relation -> {
            retainedEndpoints.add(relation.getSourceCode());
            retainedEndpoints.add(relation.getTargetCode());
        });
        // Independent source and relation evidence can retain a node even when its score cannot anchor it.
        var unsupportedDirect = DirectArchitectureAnchors.excludedCodes(result.getNodeAssessments(),
                result.activeSiblingAssessmentReviews());
        var elements = new ArrayList<>(view.getIncludedElements() == null ? List.<RequirementElementView>of() : view.getIncludedElements());
        elements.removeIf(element -> !retainedEndpoints.contains(element.getNodeCode())
                && (navigationContext.contains(element.getNodeCode())
                || discardedEndpoints.contains(element.getNodeCode()) && element.getOrigin() == NodeOrigin.RELATION_EVIDENCE
                || element.getOrigin() == NodeOrigin.DIRECT_SCORED && unsupportedDirect.contains(element.getNodeCode())));
        for (var element : elements) if (navigationContext.contains(element.getNodeCode())
                || element.getOrigin() == NodeOrigin.DIRECT_SCORED && unsupportedDirect.contains(element.getNodeCode())) {
            element.setAnchor(false);
            element.setSelectedForImpact(false);
        }
        // A tentative source must not take the last place of an independently supported direct assessment.
        var conditional = new LinkedHashMap<String, RequirementElementView>();
        for (var element : elements) {
            if (element.getOrigin() == NodeOrigin.CONDITIONAL_CONTRIBUTION) conditional.put(element.getNodeCode(), element);
        }
        elements.removeIf(e -> e.getOrigin() == NodeOrigin.CONDITIONAL_CONTRIBUTION);
        var included = new HashSet<String>();
        elements.forEach(element -> included.add(element.getNodeCode()));
        // Typed score interpretation belongs to AnalysisResult, not to rendering.
        var details = result.getScoreDetails();
        var ranked = result.getScores().entrySet().stream()
                .filter(entry -> !unsupportedDirect.contains(entry.getKey()))
                .filter(entry -> entry.getValue() != null && entry.getValue() > 0 && entry.getValue() <= 100)
                .filter(entry -> details.get(entry.getKey()) != null
                        && details.get(entry.getKey()).effectiveRelevance() == entry.getValue())
                .filter(entry -> index.containsKey(entry.getKey()) && !navigationContext.contains(entry.getKey()))
                .sorted(Map.Entry.<String, Double>comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey()))
                .toList();
        int limit = maxNodes > 0 ? maxNodes : MAX_SNAPSHOT_NODES;
        int added = 0;
        for (var entry : ranked) {
            if (included.contains(entry.getKey())) continue;
            if (elements.size() >= limit) { notes.add("NODE_LIMIT: complete assessments remain in the analysis result."); break; }
            var node = index.get(entry.getKey());
            var detail = details.get(node.getCode());
            // Relevance is independent of applicability. Preserve a same-code proposal's
            // quotation, condition and pending status when attaching its measured score.
            var element = conditional.remove(node.getCode());
            if (element == null) {
                element = new RequirementElementView();
                element.setNodeCode(node.getCode());
                element.setTitle(node.getNameEn() == null || node.getNameEn().isBlank() ? node.getCode() : node.getNameEn());
                element.setTaxonomySheet(node.getTaxonomyRoot());
                element.setOrigin(NodeOrigin.DIRECT_SCORED);
                element.setAnchor(true);
                element.setPresenceReason("Directly assessed relevance; this alone does not establish a relationship or required implementation.");
                element.setIncludedBecause(element.getPresenceReason());
                element.setSelectedForImpact(true);
                added++;
            }
            element.setScoreDetail(detail);
            element.setDirectLlmScore(detail.rawScore());
            element.setRelevance(detail.effectiveRelevance() / 100.0);
            elements.add(element);
            included.add(node.getCode());
        }
        for (var proposal : conditional.values()) {
            if (elements.size() >= limit) {
                notes.add("NODE_LIMIT: complete assessments remain in the analysis result.");
                break;
            }
            elements.add(proposal);
            included.add(proposal.getNodeCode());
        }
        var uuids = truncated || !pending.isEmpty() ? Map.<String, String>of()
                : CatalogueSourceUuids.fromTree(result.getTree());
        if (command != null && !uuids.isEmpty()) {
            FragmentArchitectureProjection.append(command, index, navigationContext, uuids, elements, relationships, notes);
            elements.forEach(element -> included.add(element.getNodeCode()));
        }
        // Containment is the retained hierarchy, not a generated architectural relationship.
        for (var element : elements) {
            var node = index.get(element.getNodeCode());
            if (node != null && Objects.equals(node.getTaxonomyRoot(), element.getTaxonomySheet())) {
                element.retainCatalogueTitles(node.getNameEn(), node.getNameDe());
                String recorded = uuids.get(node.getCode());
                element.reconcileCatalogueUuid(recorded);
            }
            boolean parentRemoved = navigationContext.contains(element.getParentNodeCode())
                    && !included.contains(element.getParentNodeCode());
            if (node == null || element.getHierarchyPath() != null && !parentRemoved) continue;
            var path = new LinkedList<String>(); var seen = new HashSet<String>();
            String parent = null;
            while (node != null && path.size() < MAX_PATH_DEPTH && seen.add(node.getCode())) {
                path.addFirst(node.getCode());
                var ancestor = index.get(node.getParentCode());
                if (ancestor == null || !Objects.equals(ancestor.getTaxonomyRoot(), node.getTaxonomyRoot())) break;
                if (path.size() >= MAX_PATH_DEPTH) {
                    // The unvisited ancestry may close a cycle beyond this bounded scan.
                    // Retain the assessed element, but never certify incomplete containment.
                    parent = null;
                    notes.add("HIERARCHY_PROJECTION_LIMIT: ancestry could not be fully checked; affected nodes are shown without containment.");
                    break;
                }
                if (parent == null && included.contains(ancestor.getCode()) && !seen.contains(ancestor.getCode())) parent = ancestor.getCode();
                node = ancestor;
            }
            element.setHierarchyPath(String.join(" > ", path)); element.setTaxonomyDepth(Math.max(0, path.size() - 1));
            // A cyclic path is not valid containment, even if its nodes are independently assessed.
            if (node != null && index.get(node.getParentCode()) != null && seen.contains(node.getParentCode())) parent = null;
            element.setParentNodeCode(parent);
        }
        if (added > 0) notes.add("DIRECT_ASSESSMENT_ONLY: additional nodes retain their assessed relevance; no relationship is inferred from a missing answer.");
        if (elements.isEmpty()) notes.add("NO_ASSESSED_ARCHITECTURE: no usable assessed catalogue elements are available yet.");
        else notes.removeIf(note -> note.startsWith("NO_ASSESSED_ARCHITECTURE:"));
        var elementsByCode = new HashMap<String, RequirementElementView>();
        elements.forEach(element -> elementsByCode.putIfAbsent(element.getNodeCode(), element));
        var anchors = new LinkedHashMap<String, RequirementAnchor>();
        if (view.getAnchors() != null) for (var anchor : view.getAnchors()) {
            if (anchor == null || anchor.getNodeCode() == null || anchors.containsKey(anchor.getNodeCode())) continue;
            var element = elementsByCode.get(anchor.getNodeCode());
            var node = index.get(anchor.getNodeCode());
            if (element != null && element.isAnchor() && node != null && !navigationContext.contains(node.getCode())) {
                anchors.put(anchor.getNodeCode(), anchor);
            }
        }
        for (var element : elements) {
            if (element.getOrigin() != NodeOrigin.DIRECT_SCORED || !element.isAnchor()) continue;
            var detail = element.getScoreDetail();
            if (detail == null || anchors.containsKey(element.getNodeCode())) continue;
            String kind = detail.kind().name().toLowerCase(Locale.ROOT).replace('_', ' ');
            anchors.put(element.getNodeCode(), new RequirementAnchor(element.getNodeCode(),
                    detail.effectiveRelevance(), "Direct " + kind + " assessment; raw score "
                    + AnalysisPercentages.display(detail.rawScore()) + ", effective relevance "
                    + AnalysisPercentages.display(detail.effectiveRelevance()) + "."));
        }
        view.setIncludedElements(elements); view.setTotalElements(elements.size());
        view.setIncludedRelationships(relationships); view.setTotalRelationships(relationships.size());
        view.setAnchors(new ArrayList<>(anchors.values()));
        view.setTotalAnchors(view.getAnchors().size());
        view.setNotes(new ArrayList<>(notes)); view.setRelationSearchReport(result.getRelationSearchReport());
        view.setAnalysisCoverage(result.getAnalysisCoverage()); view.setAnalysisStatus(result.getStatus());
        return view;
    }

}
