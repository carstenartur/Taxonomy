package com.taxonomy.analysis.relations;

import com.taxonomy.dto.RelationSearchModel.*;
import java.util.*;

/** Give different independently evidenced sources a turn before widening existing routes.
 * Only permutes complete intents. Packet membership and replay keys stay unchanged. */
final class RelationCoverageOrder {
    private RelationCoverageOrder() { }

    static final int FIRST_ROUND = 8;
    static final int LIMIT = 3 * FIRST_ROUND;
    private record Span(int start, int end) {
        boolean overlaps(Span other) { return start < other.end && other.start < end; }
    }
    private record Lead(Intent intent, boolean shared, boolean scoped, int partners) { }

    static List<Intent> prioritize(String original, List<Intent> baseline,
                                   List<SourceAssessment> sources, Set<String> scoped) {
        int prefix = FIRST_ROUND;
        if (baseline.size() <= prefix) return baseline;
        var spans = new HashMap<String, Span>();
        var evidence = new HashMap<String, List<Span>>();
        for (var assessment : sources) for (var part : assessment.contributions()) {
            String quote = part.quote();
            int start = original.indexOf(quote);
            if (start < 0 || quote.isBlank() || original.indexOf(quote, start + 1) >= 0) continue;
            var span = new Span(start, start + quote.length());
            spans.put(quote, span);
            evidence.computeIfAbsent(part.source().id(), ignored -> new ArrayList<>()).add(span);
        }
        var turns = new HashMap<String, Integer>();
        var result = new ArrayList<>(baseline.subList(0, prefix));
        for (var intent : result) turns.merge(source(intent), 1, Integer::sum);
        var leads = new ArrayList<Lead>();
        for (var intent : baseline.subList(prefix, baseline.size())) {
            Span span = spans.get(intent.contribution().quote());
            if (span == null) continue;
            boolean shared = false;
            int partners = 0;
            for (var target : intent.roots()) {
                var references = evidence.get(target.id());
                if (references == null) continue;
                partners++;
                if (references.stream().anyMatch(span::overlaps)) shared = true;
            }
            if (partners > 0) leads.add(new Lead(intent, shared, scoped.contains(source(intent)), partners));
        }
        // Stable ties retain the existing order including catalogue hypotheses. Shared wording
        // is only a scheduling signal, never proof that two functions exchange the same object.
        Comparator<Lead> next = Comparator.comparing((Lead l) -> !l.shared())
                .thenComparingInt(l -> turns.getOrDefault(source(l.intent()), 0))
                .thenComparing(l -> !l.scoped())
                .thenComparing(l -> l.intent().direction() != Direction.OUTGOING)
                .thenComparing(Comparator.comparingInt(Lead::partners).reversed());
        var promoted = new HashSet<Intent>();
        while (!leads.isEmpty() && result.size() < LIMIT) {
            var lead = Collections.min(leads, next);
            leads.remove(lead);
            result.add(lead.intent());
            promoted.add(lead.intent());
            turns.merge(source(lead.intent()), 1, Integer::sum);
        }
        for (var intent : baseline.subList(prefix, baseline.size()))
            if (!promoted.remove(intent)) result.add(intent);
        return List.copyOf(result);
    }

    private static String source(Intent intent) { return intent.contribution().source().id(); }
}
