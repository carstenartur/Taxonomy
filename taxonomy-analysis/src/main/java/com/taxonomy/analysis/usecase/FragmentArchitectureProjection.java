package com.taxonomy.analysis.usecase;

import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.*;
import com.taxonomy.dto.ArchitectureFragmentMatch.Role;
import com.taxonomy.dto.PreparedRelationGraph.Hypothesis;
import com.taxonomy.relations.service.AdmittedRelationRules;
import java.util.*;

/** Project local options only. Never infer a connector from co-occurrence or a requirement score. */
final class FragmentArchitectureProjection {
    private FragmentArchitectureProjection() { }

    private record Option(ArchitectureFragmentMatch fragment, Role role, TaxonomyNodeDto node) {
        String code() { return node.getCode(); }
        String root() { return node.getTaxonomyRoot(); }
        FragmentProposal lineage(Option target, Hypothesis hypothesis) {
            return new FragmentProposal(fragment.id(), fragment.version(), role.id(), role.evidence(),
                    target == null ? null : target.role.id(), target == null ? null : target.role.evidence(), hypothesis);
        }
    }

    private record Arc(String source, String type, String target) { }

    // AnalyzeRequirementCommand checks the original text, exact spans, revision and admitted cohort.
    // CandidateCohort also rejects any prepared relationship vetoed by this project.
    static void append(AnalyzeRequirementCommand command, Map<String, TaxonomyNodeDto> index,
                       Set<String> navigation, Map<String, String> uuids, List<RequirementElementView> elements,
                       List<RequirementRelationshipView> relationships, Set<String> notes) {
        var cohort = command.candidateCohort();
        var scope = command.analysisScope();
        var model = command.modelBinding();
        if (!command.includeArchitectureView() || cohort == null || cohort.retrievalPlan() == null
                || !scope.includesRelations() || !CandidateAnalysisAdmission.usesFragments(scope, model)
                || !scope.equals(model.scope()) || model.state() != AnalysisModelBinding.State.RESOLVED
                && model.state() != AnalysisModelBinding.State.BRIEF_UNASSIGNED) return;

        int initialNodes = elements.size(), initialEdges = relationships.size();
        var present = new HashMap<String, RequirementElementView>();
        elements.forEach(e -> present.put(e.getNodeCode(), e));
        var existing = new HashSet<Arc>();
        relationships.forEach(e -> existing.add(new Arc(e.getSourceCode(), e.getRelationType(), e.getTargetCode())));
        var options = new LinkedHashMap<String, Option>();
        var chosen = new LinkedHashMap<String, Option>();
        int capacity = command.maxArchitectureNodes() > 0
                ? Math.max(0, command.maxArchitectureNodes() - initialNodes) : Integer.MAX_VALUE;
        boolean de = command.analysisLanguage() == AnalysisLanguage.GERMAN;
        for (var fragment : cohort.retrievalPlan().architectureFragments()) {
            if (!ArchitectureFragmentMatch.VERSION.equals(fragment.version())
                    || fragment.status() != ArchitectureFragmentMatch.Status.SUGGESTED
                    || fragment.roles().stream().anyMatch(r -> r.required()
                            && r.finding() != ArchitectureFragmentMatch.Finding.PRESENT)) continue;
            var local = new LinkedHashMap<String, Option>();
            for (var pin : fragment.candidates()) {
                var node = index.get(pin.code());
                if (node == null || navigation.contains(pin.code()) || !"approved".equals(pin.catalogueState())
                        || !pin.uuid().equalsIgnoreCase(uuids.get(pin.code())) || node.getTaxonomyRoot() == null
                        || !scope.selects(node.getTaxonomyRoot()) || !model.rootCodes().contains(node.getTaxonomyRoot())) continue;
                var retained = present.get(pin.code());
                if (retained != null && (!node.getTaxonomyRoot().equals(retained.getTaxonomySheet())
                        || retained.claimedCatalogueUuid() != null
                        && !pin.uuid().equalsIgnoreCase(retained.claimedCatalogueUuid()))) continue;
                fragment.roles().stream().filter(r -> r.id().equals(pin.role())
                        && r.finding() == ArchitectureFragmentMatch.Finding.PRESENT && r.evidence() != null)
                        .findFirst().ifPresent(r -> local.putIfAbsent(pin.code(), new Option(fragment, r, node)));
            }
            local.forEach((code, option) -> {
                if (!present.containsKey(code)) options.putIfAbsent(code, option);
            });
            if (cohort.preparedFocus() == null) continue;
            // Spend the remaining node budget on complete pairs first. Both roles must belong
            // to this same suggested fragment, even when other fragments share a node.
            for (var h : cohort.preparedFocus().hypotheses()) {
                var source = local.get(h.sourceCode());
                var target = local.get(h.targetCode());
                var arc = new Arc(h.sourceCode(), h.relationType(), h.targetCode());
                if (source == null || target == null || existing.contains(arc)
                        || !permitted(h, source, target, model, uuids)) continue;
                List<Option> additions = List.of(source, target).stream()
                        .filter(o -> !present.containsKey(o.code()) && !chosen.containsKey(o.code())).toList();
                if (additions.size() > capacity - chosen.size()) continue;
                additions.forEach(o -> chosen.put(o.code(), o));
                relationships.add(dependency(source, target, h, de));
                existing.add(arc);
            }
        }
        for (var option : options.values()) {
            if (chosen.size() == capacity) break;
            chosen.putIfAbsent(option.code(), option);
        }
        if (chosen.size() < options.size()) notes.add(de ? "NODE_LIMIT: Weitere Bausteine stehen in der Vorschau."
                : "NODE_LIMIT: Further options are available in the preview.");
        chosen.values().forEach(o -> elements.add(element(o, de)));
        if (initialNodes != elements.size() || initialEdges != relationships.size()) {
            notes.add(de ? "FRAGMENT_PROPOSALS: Bausteine und Abhängigkeiten sind unbestätigt. Voraussetzungen prüfen."
                    : "FRAGMENT_PROPOSALS: Proposed components and dependencies are unconfirmed. Verify prerequisites.");
        }
    }

    private static boolean permitted(Hypothesis h, Option source, Option target, AnalysisModelBinding model,
                                     Map<String, String> uuids) {
        return PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE.equals(h.modelFingerprint())
                && uuids.get(source.code()).equalsIgnoreCase(h.sourceUuid())
                && uuids.get(target.code()).equalsIgnoreCase(h.targetUuid())
                && h.id() != null && !h.id().isBlank() && h.rationale() != null && !h.rationale().isBlank()
                && !h.evidence().isEmpty() && h.relationType() != null && !source.code().equals(target.code())
                && !model.excludedRelationTypes().contains(h.relationType())
                && CatalogueDefinition.standard().allows(source.root(), h.relationType(), target.root())
                && AdmittedRelationRules.allowsArchitectureRelation(source.code(), source.root(), h.relationType(),
                        target.code(), target.root());
    }

    private static RequirementElementView element(Option o, boolean de) {
        var element = new RequirementElementView();
        element.setNodeCode(o.code());
        element.setTitle(o.node.getNameEn() == null || o.node.getNameEn().isBlank() ? o.code() : o.node.getNameEn());
        element.setTaxonomySheet(o.root());
        element.setOrigin(NodeOrigin.FRAGMENT_PROPOSAL);
        element.setFragmentProposal(o.lineage(null, null));
        element.setPresenceReason(de ? "Unbewerteter Bausteinvorschlag zur Prüfung" : "Unscored component option for review");
        element.setIncludedBecause(RequirementElementView.boundedReason(element.getPresenceReason()
                + " · " + o.fragment.id() + " / " + o.role.id() + " · “" + o.role.evidence().exactText().strip() + "”"));
        return element;
    }

    private static RequirementRelationshipView dependency(Option source, Option target, Hypothesis h, boolean de) {
        var edge = new RequirementRelationshipView();
        edge.setSourceCode(source.code());
        edge.setTargetCode(target.code());
        edge.setRelationType(h.relationType());
        edge.setOrigin(RelationOrigin.FRAGMENT_PROPOSAL);
        edge.setFragmentProposal(source.lineage(target, h));
        boolean translated = !de && h.english() != null;
        String rationale = translated ? h.english().rationale() : h.rationale();
        var conditions = translated ? h.english().conditions() : h.conditions();
        String review = de ? "Vorgeschlagene Abhängigkeit prüfen" : "Review proposed dependency";
        if (!conditions.isEmpty()) review += " · " + String.join(" · ", conditions);
        edge.setPresenceReason(RequirementElementView.boundedReason(review));
        edge.setDerivationReason(RequirementElementView.boundedReason(rationale));
        edge.setIncludedBecause(RequirementElementView.boundedReason(review + " · " + rationale));
        return edge;
    }
}
