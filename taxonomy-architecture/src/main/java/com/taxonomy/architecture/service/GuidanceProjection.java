package com.taxonomy.architecture.service;

import com.taxonomy.architecture.service.GuidanceEvaluator.Edge;
import com.taxonomy.architecture.service.GuidanceEvaluator.Graph;
import com.taxonomy.dto.ArchitectureGuidance;
import com.taxonomy.dto.ArchitectureGuidance.Trace;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RelationSearchModel;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementRelationshipView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Keeps selected catalogue evidence and a proposed business design in different graphs. */
final class GuidanceProjection {
    static final String VERSION = "structural-v2";

    private GuidanceProjection() {}

    static boolean eligible(RequirementArchitectureView view) {
        return view != null && !view.hasCandidateReview() && !"ERROR".equals(view.getAnalysisStatus())
                && view.getIncludedElements() != null && !view.getIncludedElements().isEmpty()
                && view.getIncludedRelationships() != null;
    }

    static ArchitectureGuidance evaluate(GuidanceProfile profile, String catalogue,
            RequirementArchitectureView view, FunctionalDesign design) {
        if (!eligible(view)) return null;
        var traces = new ArrayList<Trace>();
        var graph = analysis(profile, view, traces);
        if (graph == null) return null;
        var findings = new ArrayList<>(GuidanceEvaluator.evaluate(profile.rules(), graph));
        var suggestions = new LinkedHashSet<String>();
        suggest(profile, graph, suggestions);
        var sequence = profile.sequence();
        var designRules = profile.rules().stream().filter(r -> r.id().equals(sequence.get("view"))).toList();
        if (design != null && design.matches(view.getOriginalRequirementText()) && !designRules.isEmpty()) {
            var proposal = functions(design, sequence, traces, suggestions);
            findings.addAll(GuidanceEvaluator.evaluate(designRules, proposal));
            suggest(profile, proposal, suggestions);
        } else {
            design = null;
        }
        var references = profile.references().stream()
                .filter(ref -> "guidance".equals(ref.status()) || graph.types().containsKey(ref.owner())).toList();
        return new ArchitectureGuidance(profile.id(), profile.edition(), profile.digest(), catalogue,
                ArchitectureGuidance.fingerprint(view, design), VERSION, profile.publications(),
                findings, traces, List.copyOf(suggestions), references);
    }

    private static Graph analysis(GuidanceProfile p, RequirementArchitectureView view, List<Trace> traces) {
        var roots = new LinkedHashMap<String,String>();
        var types = new LinkedHashMap<String,String>();
        var edges = new ArrayList<Edge>();
        var vocabulary = new ArrayList<Edge>();
        p.types().values().forEach(type -> vocabulary.add(new Edge(type, "", type)));
        p.relations().forEach((key, verb) -> {
            String[] parts = key.split(" ");
            vocabulary.add(new Edge(p.types().get(parts[0]), verb, p.types().get(parts[2])));
        });
        boolean complete = "SUCCESS".equals(view.getAnalysisStatus())
                && (view.getAnalysisCoverage() == null || !view.getAnalysisCoverage().hasOpenEvaluations())
                && (view.getRelationSearchReport() == null || view.getRelationSearchReport().isSearchExhausted())
                && view.getIncludedElements().size() >= view.getTotalElements()
                && view.getIncludedRelationships().size() >= view.getTotalRelationships();
        for (var node : view.getIncludedElements()) {
            if (node == null || blank(node.getNodeCode())) return null;
            String id = node.getNodeCode();
            String root = id.split("-", 2)[0];
            if (roots.putIfAbsent(id, root) != null) return null;
            String sheet = node.getTaxonomySheet();
            var process = p.processes().get(id);
            if (!p.types().containsKey(root) || !blank(sheet) && !root.equals(p.sheets().getOrDefault(sheet, sheet))
                    || process != null && !process.matches(node)
                    || node.getUnresolvedCatalogueUuid() != null || node.getFragmentProposal() != null
                    || node.getOrigin() == NodeOrigin.FRAGMENT_PROPOSAL
                    || node.getOrigin() == NodeOrigin.CONDITIONAL_CONTRIBUTION) {
                complete = false;
                continue;
            }
            types.put(id, p.types().get(root));
        }
        for (var rel : view.getIncludedRelationships()) {
            if (rel == null) return null;
            String source = rel.getSourceCode(), target = rel.getTargetCode(), type = rel.getRelationType();
            if (blank(source) || blank(target) || blank(type)) return null;
            String verb = p.relations().get(roots.get(source) + " " + type + " " + roots.get(target));
            String basis = evidence(rel);
            boolean usable = verb != null && basis != null && types.containsKey(source) && types.containsKey(target);
            if (usable) edges.add(new Edge(source, verb, target));
            else complete = false;
            traces.add(new Trace(source, type, target, Objects.toString(rel.getOrigin(), "UNKNOWN"),
                    usable ? "OBSERVED" : basis == null ? "EXCLUDED" : "UNMAPPED",
                    usable ? basis + " · " + verb : basis == null ? "NO_UNCONDITIONAL_EVIDENCE" : basis));
        }
        return new Graph("ANALYSIS", types, edges, vocabulary, complete);
    }

    private static String evidence(RequirementRelationshipView rel) {
        if (rel.getFragmentProposal() != null) return null;
        if (rel.getOrigin() == RelationOrigin.TAXONOMY_SEED) return "CATALOGUE";
        if (rel.getOrigin() != RelationOrigin.LLM_SUPPORTED) return null;
        for (var edge : rel.getRequirementEvidence()) {
            var c = edge.contribution();
            var d = edge.evidence();
            if (c == null || c.source() == null || c.source().container() || edge.target() == null
                    || edge.target().container() || edge.direction() == null || d == null
                    || d.outcome() != RelationSearchModel.Outcome.VERIFIED
                    || d.necessity() != RelationSearchModel.Necessity.REQUIRED
                    || !d.preparedEvidence().stream().allMatch(item -> item.applicability().isEmpty())
                    || !blank(d.alternativeGroup()) || !blank(d.condition()) || !blank(c.condition())
                    || !Objects.equals(d.targetId(), edge.target().id())
                    || !Objects.equals(edge.type(), rel.getRelationType())
                    || !Objects.equals(edge.sourceId(), rel.getSourceCode())
                    || !Objects.equals(edge.targetId(), rel.getTargetCode())) continue;
            if (c.handoff() == null || edge.unconditionalHandoff()) return "REQUIREMENT";
        }
        return null;
    }

    private static Graph functions(FunctionalDesign design, Map<String,String> s,
            List<Trace> traces, Set<String> suggestions) {
        var types = new LinkedHashMap<String,String>();
        var edges = new ArrayList<Edge>();
        var vocabulary = List.of(
                new Edge(s.get("actor"), s.get("responsibility"), s.get("activity")),
                new Edge(s.get("actor"), s.get("holder"), s.get("role")),
                new Edge(s.get("role"), s.get("responsibility"), s.get("activity")),
                new Edge(s.get("activity"), s.get("order"), s.get("activity")));
        for (var step : design.steps()) {
            if (step.pattern() || step.kind() != RequirementDuty.Kind.FUNCTION || !blank(step.condition())) continue;
            types.put(step.id(), s.get("activity"));
            String origin = origin(step.derivation(), suggestions);
            if (!blank(step.actor())) {
                String actor = "actor/" + step.actor();
                types.put(actor, s.get("actor"));
                String owner = actor;
                if (step.explicit() && !blank(step.role())) {
                    owner = "role/" + step.actor() + "/" + step.role();
                    if (types.putIfAbsent(owner, s.get("role")) == null)
                        proposed(edges, traces, actor, s.get("holder"), owner, origin);
                }
                proposed(edges, traces, owner, s.get("responsibility"), step.id(), origin);
            }
            if (!step.explicit() && !blank(step.role())) traces.add(new Trace(step.role(), s.get("responsibility"),
                    step.id(), origin, "UNCONFIRMED_ROLE", "FUNCTIONAL_DESIGN"));
            if (step.follows() != null)
                proposed(edges, traces, step.follows(), s.get("order"), step.id(), origin);
        }
        for (var transfer : design.transfers()) {
            if (!types.containsKey(transfer.fromStep()) || !types.containsKey(transfer.toStep())) continue;
            traces.add(new Trace(transfer.fromStep(), "dataTransfer", transfer.toStep(),
                    origin(transfer.derivation(), suggestions), "PROPOSED", "FUNCTIONAL_DESIGN"));
        }
        // Neither the order of statements nor an object transfer entails a control-flow edge.
        return new Graph("FUNCTIONAL_DESIGN", types, edges, vocabulary, false);
    }

    private static void proposed(List<Edge> edges, List<Trace> traces, String source, String relation,
            String target, String origin) {
        edges.add(new Edge(source, relation, target));
        traces.add(new Trace(source, relation, target, origin, "PROPOSED", "FUNCTIONAL_DESIGN"));
    }

    private static String origin(FunctionalDesign.Derivation d, Set<String> suggestions) {
        if (d == null) return "UNKNOWN";
        if (d.fragment() != null) suggestions.add(d.key());
        return d.key();
    }

    /** Require distinct participants for repeated slots. A match never installs a building block. */
    private static void suggest(GuidanceProfile profile, Graph graph, Set<String> result) {
        for (var fragment : profile.fragments()) {
            var available = new ArrayList<>(graph.types().values());
            if (fragment.slots().stream().allMatch(type -> available.remove(type))) result.add(fragment.id());
        }
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }
}
