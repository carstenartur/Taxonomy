package com.taxonomy.analysis.relations;

import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.RelationSearchModel.*;
import java.util.*;

/** A bounded first round for pairs of independently supported contributions.
 * Only reorders legal work. Neither catalogue cues nor source votes can confirm an edge. */
final class GroundedRelationOrder {
    private GroundedRelationOrder() { }

    private record Lane(String sourceRoot, String type, String targetRoot) { }
    private record Lead(Intent intent, Lane lane, boolean local, int partners) { }

    static List<Intent> prioritize(String original, List<Intent> baseline, Set<Intent> prepared,
                                   List<SourceAssessment> sources, CandidateRetrievalPlan plan) {
        if (plan == null || !plan.prioritizesGroundedPairs()) return baseline;
        // A function may be named once and described by a later sentence. Use the complete
        // admitted wording for retrieval, and the actual quoted passage for co-occurrence.
        var cues = CandidateDutyReview.targetCues(plan);
        var grounded = new HashSet<String>();
        var byQuote = new HashMap<String, Integer>();
        var byPassage = new HashMap<Integer, Set<String>>();
        for (var source : sources) for (var part : source.contributions()) {
            int index = byQuote.computeIfAbsent(part.quote(), quote -> passage(original, quote, plan));
            if (index >= 0 && cues.contains(source.node().id())) {
                grounded.add(source.node().id());
                byPassage.computeIfAbsent(index, unused -> new HashSet<>()).add(source.node().id());
            }
        }
        if (grounded.size() < 2) return baseline;
        var leads = new ArrayList<Lead>();
        for (Intent intent : baseline) {
            var source = intent.contribution().source();
            var local = byPassage.getOrDefault(byQuote.get(intent.contribution().quote()), Set.of());
            // The reverse exploration remains in the normal queue. Start with the canonical
            // direction so that several compatible partners can share one navigation packet.
            if (intent.direction() != Direction.OUTGOING || !local.contains(source.id()))
                continue;
            int partners = 0;
            boolean shared = false;
            for (Node target : intent.roots()) if (grounded.contains(target.id())) {
                partners++;
                if (local.contains(target.id())) shared = true;
            }
            if (partners > 0) leads.add(new Lead(intent,
                    new Lane(source.root(), intent.type(), intent.roots().getFirst().root()), shared, partners));
        }
        if (leads.isEmpty()) return baseline;
        // A shared, unambiguous passage wins. Stable ties keep the original coverage ordering.
        leads.sort(Comparator.comparing(Lead::local).thenComparingInt(Lead::partners).reversed());
        var lanes = new HashSet<Lane>();
        var front = new LinkedHashSet<Intent>();
        // Allow one prepared route to open the round. A catalogue with many hypotheses
        // must not use the whole budget before independent cross-root leads get a turn.
        baseline.stream().filter(prepared::contains).findFirst().ifPresent(front::add);
        for (var lead : leads) if (lanes.add(lead.lane())) {
            front.add(lead.intent());
            if (front.size() == FIRST_ROUND) break;
        }
        var result = new ArrayList<Intent>(baseline.size());
        result.addAll(front);
        for (var intent : baseline) if (!front.contains(intent)) result.add(intent);
        return List.copyOf(result);
    }

    static final int FIRST_ROUND = 8;

    private static int passage(String original, String quote, CandidateRetrievalPlan plan) {
        int start = original.indexOf(quote);
        if (start < 0 || original.indexOf(quote, start + 1) >= 0) return -1;
        for (int i = 0; i < plan.queries().size(); i++) {
            var query = plan.queries().get(i);
            if (start >= query.span().start() && start + quote.length() <= query.span().end())
                return i;
        }
        return -1;
    }
}
