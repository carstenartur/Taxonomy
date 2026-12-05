package com.taxonomy.analysis.relations;

import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.RelationSearchModel.Node;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import tools.jackson.databind.json.JsonMapper;

/** Bounded, source-local questions within the existing independent candidate review exchange. */
final class CandidateDutyReview {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String GUIDANCE = """
            For each node, check the indicated source wording in its full context. Keep the actor, condition and negation.
            A search hit or catalogue note supplies no obligation. Distinguish a required function from an optional tool.
            If the source cannot settle this, use the appropriate unresolved or unsupported outcome.
            """;

    private CandidateDutyReview() {}

    static List<CandidateRetrievalPlan.Query> leads(String original, Node node, CandidateRetrievalPlan plan) {
        return plan.queries().stream()
                .filter(q -> q.codes().contains(node.id()) && q.span().exactText().length() <= 256
                        && !q.span().exactText().equals(original))
                .sorted(Comparator.comparingInt(q -> q.codes().indexOf(node.id())))
                .limit(2).toList();
    }

    /** Rank admitted possible counterparts by their best place in the same passage's search results. */
    static List<Node> peers(String original, List<Node> sources, List<Node> eligible, CandidateRetrievalPlan plan) {
        var ranks = new java.util.HashMap<String, Integer>();
        for (var node : sources) for (var query : leads(original, node, plan)) {
            var codes = query.codes();
            for (int i = 0; i < codes.size(); i++) ranks.merge(codes.get(i), i, Math::min);
        }
        return eligible.stream().sorted(Comparator.comparingInt(n -> ranks.getOrDefault(n.id(), Integer.MAX_VALUE))).toList();
    }

    /** Only the exact source passage of this contribution can promote its admitted counterparts. */
    static List<Node> targets(String original, String quote, List<Node> candidates, CandidateRetrievalPlan plan) {
        int start = original.indexOf(quote);
        if (candidates.size() < 2 || start < 0 || original.indexOf(quote, start + 1) >= 0) return candidates;
        for (var query : plan.queries()) {
            if (start >= query.span().start() && start + quote.length() <= query.span().end()) {
                var ranks = new java.util.HashMap<String, Integer>();
                var codes = query.codes();
                for (int i = 0; i < codes.size(); i++) ranks.put(codes.get(i), i);
                // A stable sort retains original cohort rank for ties, including candidates from other passages.
                return candidates.stream().sorted(Comparator.comparingInt(n -> ranks.getOrDefault(n.id(), Integer.MAX_VALUE))).toList();
            }
        }
        return candidates;
    }

    static Map<String, Object> focus(String original, List<Node> nodes, CandidateRetrievalPlan plan) {
        if (plan == null) return Map.of();
        var focus = new LinkedHashMap<String, Object>();
        for (Node node : nodes) {
            var wording = leads(original, node, plan).stream().map(q -> q.span().exactText()).distinct().toList();
            var detail = new LinkedHashMap<String, Object>();
            if (!wording.isEmpty()) detail.put("inspectWording", wording);
            var note = plan.scopeNotes().get(node.id());
            if (note != null) detail.put("catalogueScope", note);
            var patterns = new LinkedHashMap<String,Object>();
            for (var fragment : plan.architectureFragments()) {
                if (fragment.status() != com.taxonomy.dto.ArchitectureFragmentMatch.Status.SUGGESTED
                        || fragment.candidates().stream().noneMatch(c -> c.code().equals(node.id()))) continue;
                var wordingByRole = new LinkedHashMap<String,String>();
                for (var role : fragment.roles()) {
                    if (role.evidence() != null && role.evidence().matches(original))
                        wordingByRole.put(role.id(), role.evidence().exactText());
                }
                patterns.put(fragment.id(), wordingByRole);
            }
            if (!patterns.isEmpty()) detail.put("unverifiedFragmentRolesToCheckAgainstOriginal", patterns);
            if (!detail.isEmpty()) focus.put(node.id(), detail);
        }
        return focus;
    }

    static int focusBytes(Map<String, Object> focus) {
        return focus.isEmpty() ? 0 : (GUIDANCE + ",\"reviewFocus\":" + JSON.writeValueAsString(focus))
                .getBytes(StandardCharsets.UTF_8).length;
    }

    static String prompt(String base, Map<String, Object> focus, int budget) {
        if (focus.isEmpty()) return base;
        int marker = base.lastIndexOf("INPUT\n");
        var input = (tools.jackson.databind.node.ObjectNode) JSON.readTree(base.substring(marker + 6));
        input.set("reviewFocus", JSON.valueToTree(focus));
        var guided = base.substring(0, marker) + GUIDANCE + "INPUT\n" + JSON.writeValueAsString(input);
        // Keep already admitted source batches, peers and verification work under the same wire limit.
        return RelationSearchProtocol.requestCharacters(guided) <= budget ? guided : base;
    }
}
