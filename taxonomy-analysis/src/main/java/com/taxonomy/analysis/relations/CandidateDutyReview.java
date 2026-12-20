package com.taxonomy.analysis.relations;

import com.taxonomy.dto.ArchitectureFragmentMatch;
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
                .sorted(Comparator.comparing((CandidateRetrievalPlan.Query q) ->
                                plan.prioritizesGroundedPairs() ? !q.corroboratedCodes().contains(node.id())
                                        : plan.reviewsSourceQuotes() && !SourceQuoteReview.corroborated(plan, node.id(), q))
                        .thenComparingInt(q -> q.codes().indexOf(node.id())))
                .limit(2).toList();
    }

    /** Rank admitted possible counterparts by their best place in the same passage's search results. */
    static List<Node> peers(String original, List<Node> sources, List<Node> eligible, CandidateRetrievalPlan plan) {
        var ranks = new java.util.HashMap<String, Integer>();
        for (var node : sources) for (var query : leads(original, node, plan)) {
            var codes = query.codes();
            for (int i = 0; i < codes.size(); i++) ranks.merge(codes.get(i), i, Math::min);
        }
        // A bounded directory must still offer the admitted counterpart of a role being reviewed.
        // These IDs are only a priority inside the caller's existing legal routes.
        var boundPeers = new java.util.HashSet<String>();
        if (plan.prioritizesWorkflowReview()) {
            var sourceCodes = sources.stream().map(Node::id).collect(java.util.stream.Collectors.toSet());
            for (var fragment : plan.architectureFragments()) {
                if (fragment.status() != ArchitectureFragmentMatch.Status.SUGGESTED) continue;
                var owned = fragment.candidates().stream().filter(binding -> sourceCodes.contains(binding.code()))
                        .map(ArchitectureFragmentMatch.Binding::role).toList();
                if (fragment.roles().stream().anyMatch(role -> reviewsOperation(original, owned, role)))
                    fragment.candidates().forEach(binding -> boundPeers.add(binding.code()));
            }
        }
        return eligible.stream().sorted(Comparator.comparing((Node node) -> !boundPeers.contains(node.id()))
                .thenComparingInt(node -> ranks.getOrDefault(node.id(), Integer.MAX_VALUE))).toList();
    }

    /** Preserve the source operations owned by this candidate when its full retrieval context does not fit. */
    static Map<String, Object> workflowFocus(String original, List<Node> nodes, CandidateRetrievalPlan plan) {
        if (plan == null || !plan.prioritizesWorkflowReview()) return Map.of();
        var focus = new LinkedHashMap<String, Object>();
        for (Node node : nodes) {
            var operations = new LinkedHashMap<String, String>();
            for (var fragment : plan.architectureFragments()) {
                if (fragment.status() != ArchitectureFragmentMatch.Status.SUGGESTED) continue;
                var boundRoles = fragment.candidates().stream().filter(binding -> binding.code().equals(node.id()))
                        .map(ArchitectureFragmentMatch.Binding::role).toList();
                for (var role : fragment.roles()) {
                    if (reviewsOperation(original, boundRoles, role)) {
                        operations.put(fragment.id() + "/" + role.id(), role.evidence().exactText());
                    }
                }
            }
            if (!operations.isEmpty()) focus.put(node.id(), Map.of("sourceOperationsToReview", operations));
        }
        return focus;
    }

    private static boolean reviewsOperation(String original, List<String> boundRoles, ArchitectureFragmentMatch.Role role) {
        return role.reviewRole() != null && role.finding() == ArchitectureFragmentMatch.Finding.PRESENT
                && (boundRoles.contains(role.reviewRole()) || boundRoles.contains(role.id())) && role.evidence().matches(original);
    }

    /** Rank offered targets using the source wording quoted by this contribution. */
    static List<Node> targets(String original, String quote, List<Node> candidates, CandidateRetrievalPlan plan) {
        return targets(original, quote, candidates, plan, targetCues(plan));
    }

    static java.util.Set<String> targetCues(CandidateRetrievalPlan plan) {
        return plan != null && plan.prioritizesGroundedPairs() ? corroborated(plan.queries()) : java.util.Set.of();
    }

    static List<Node> targets(String original, String quote, List<Node> candidates, CandidateRetrievalPlan plan,
                              java.util.Set<String> other) {
        int start = original.indexOf(quote);
        if (candidates.size() < 2 || start < 0 || original.indexOf(quote, start + 1) >= 0) return candidates;
        int end = start + quote.length();
        var queries = plan.queries();
        for (int index = 0; index < queries.size(); index++) {
            var query = queries.get(index);
            var span = query.span();
            if (start < span.start() || start >= span.end()) continue;
            var matched = List.of(query);
            if (end > span.end()) {
                // A sampled plan may omit the intervening duty. Require two actual, adjacent passages.
                if (!plan.ranksAdjacentPassages() || plan.totalPassages() != queries.size() || index + 1 >= queries.size())
                    return candidates;
                var next = queries.get(index + 1);
                if (end <= next.span().start() || end > next.span().end()
                        || !hasWording(original, start, span.end()) || !hasWording(original, next.span().start(), end))
                    return candidates;
                matched = List.of(query, next);
            }
            var ranks = new java.util.HashMap<String, Integer>();
            for (var passage : matched) {
                var codes = passage.codes();
                for (int i = 0; i < codes.size(); i++) ranks.merge(codes.get(i), i, Math::min);
            }
            // The stable sort preserves cohort order at equal ranks and retains every unranked candidate.
            Comparator<Node> order = Comparator.comparingInt(n -> ranks.getOrDefault(n.id(), Integer.MAX_VALUE));
            if (plan.prioritizesGroundedPairs()) {
                var local = corroborated(matched);
                order = Comparator.comparingInt((Node n) -> local.contains(n.id()) ? 0 : other.contains(n.id()) ? 1 : 2)
                        .thenComparing(order);
            }
            return candidates.stream().sorted(order).toList();
        }
        return candidates;
    }

    private static java.util.Set<String> corroborated(List<CandidateRetrievalPlan.Query> queries) {
        var result = new java.util.HashSet<String>();
        for (var query : queries) result.addAll(query.corroboratedCodes());
        return result;
    }

    private static boolean hasWording(String original, int start, int end) {
        return original.substring(start, end).codePoints().anyMatch(Character::isLetterOrDigit);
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
                var offeredRoles = fragment.candidates().stream().filter(b -> b.code().equals(node.id()))
                        .map(ArchitectureFragmentMatch.Binding::role).toList();
                for (var role : fragment.roles()) {
                    if ((role.reviewRole() == null || offeredRoles.contains(role.id()) || offeredRoles.contains(role.reviewRole()))
                            && role.evidence() != null && role.evidence().matches(original))
                        wordingByRole.put(role.id(), role.evidence().exactText());
                }
                patterns.put(fragment.id(), wordingByRole);
            }
            if (!patterns.isEmpty()) detail.put("unverifiedFragmentRolesToCheckAgainstOriginal", patterns);
            if (!detail.isEmpty()) focus.put(node.id(), detail);
        }
        return focus;
    }

    private static final String REFERENCE_INSTRUCTIONS = """
            The publication notes below are unverified design hypotheses. Check applicability against the original
            requirement and the admitted candidate. A publication or review question cannot supply a project quote,
            mandatory function, connector, or direction. Leave a decision open if the project text cannot settle it.
            """;
    private record ReferenceLead(String fragment, String candidate, String role, String publication, String edition,
                                 String locator, String statement) {}

    /** Add at most two role-local publication statements and one question using only spare wire capacity. */
    static String withReferences(String base, String original, List<Node> nodes, CandidateRetrievalPlan plan, int budget) {
        if (plan == null || plan.architectureFragments().isEmpty()) return base;
        var offered = nodes.stream().map(Node::id).collect(java.util.stream.Collectors.toSet());
        var leads = new java.util.ArrayList<ReferenceLead>(2);
        String openQuestion = null;
        String result = base;
        for (var fragment : plan.architectureFragments()) {
            if (fragment.status() != ArchitectureFragmentMatch.Status.SUGGESTED || fragment.references().isEmpty()) continue;
            for (var reference : fragment.references()) {
                var candidate = fragment.candidates().stream().filter(b -> offered.contains(b.code()) && b.role().equals(reference.role()))
                        .findFirst();
                if (candidate.isEmpty() || fragment.roles().stream().noneMatch(role -> role.id().equals(reference.role())
                        && role.finding() == ArchitectureFragmentMatch.Finding.PRESENT && role.evidence().matches(original))) continue;
                var lead = new ReferenceLead(fragment.id(), candidate.get().code(), reference.role(), reference.title(),
                        reference.edition(), reference.locator(), reference.statementEn());
                leads.add(lead);
                String question = openQuestion == null ? fragment.questions().getFirst().en() : openQuestion;
                String proposed = addReferences(base, leads, question);
                if (RelationSearchProtocol.requestCharacters(proposed) > budget) {
                    leads.removeLast();
                    continue;
                }
                result = proposed;
                openQuestion = question;
                if (leads.size() == 2) return result;
            }
        }
        return result;
    }

    private static String addReferences(String base, List<ReferenceLead> leads, String question) {
        int marker = base.lastIndexOf("INPUT\n");
        var input = (tools.jackson.databind.node.ObjectNode) JSON.readTree(base.substring(marker + 6));
        input.set("publicationHypotheses", JSON.valueToTree(leads));
        input.put("publicationReviewQuestion", question);
        return base.substring(0, marker) + REFERENCE_INSTRUCTIONS + "INPUT\n" + JSON.writeValueAsString(input);
    }

    private static String guidance(Map<String, Object> focus) {
        if (focus.values().stream().anyMatch(value -> value instanceof Map<?, ?> fields
                && fields.containsKey("sourceOperationsToReview"))) {
            return "Review each named source operation independently. For a supported handoff, preserve the unique source "
                    + "clause, responsible actor, same object and condition. Distinguish the prerequisite state from the "
                    + "result it permits. Trace a guarded return to its actual recipient. If no offered route accounts "
                    + "for a step, keep it open. The role and its name are search hints only.\n";
        }
        return GUIDANCE;
    }

    static int focusBytes(Map<String, Object> focus) {
        return focus.isEmpty() ? 0 : (guidance(focus) + ",\"reviewFocus\":" + JSON.writeValueAsString(focus))
                .getBytes(StandardCharsets.UTF_8).length;
    }

    static String prompt(String base, Map<String, Object> focus, int budget) {
        if (focus.isEmpty()) return base;
        int marker = base.lastIndexOf("INPUT\n");
        var input = (tools.jackson.databind.node.ObjectNode) JSON.readTree(base.substring(marker + 6));
        input.set("reviewFocus", JSON.valueToTree(focus));
        var guided = base.substring(0, marker) + guidance(focus) + "INPUT\n" + JSON.writeValueAsString(input);
        // Keep already admitted source batches, peers and verification work under the same wire limit.
        return RelationSearchProtocol.requestCharacters(guided) <= budget ? guided : base;
    }
}
