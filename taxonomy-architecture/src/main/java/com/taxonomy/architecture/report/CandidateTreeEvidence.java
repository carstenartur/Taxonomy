package com.taxonomy.architecture.report;

import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Outcome;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reporting.api.document.DecisionTreeOverview.*;
import java.util.*;

/** Selected, source-bound facts for the decision report. Search traces never become positive findings. */
public record CandidateTreeEvidence(Integer admitted, Map<String, Finding> sources, List<Relation> relationships, boolean complete) {
    public CandidateTreeEvidence {
        sources = Collections.unmodifiableMap(new TreeMap<>(sources));
        relationships = List.copyOf(relationships);
    }

    public static CandidateTreeEvidence from(String requirement, Integer admitted, RelationSearchReport report) {
        if (admitted == null && report == null) return null;
        if (admitted != null && (admitted < 0 || admitted > CandidateCohort.MAX_CANDIDATES))
            throw new IllegalArgumentException("Invalid candidate cohort size");
        if (report == null) return new CandidateTreeEvidence(admitted, Map.of(), List.of(), false);
        if (!CandidateCohort.isReviewPolicy(report.policy()) || requirement == null
                || !StableIdentityHash.sha256(requirement).equals(report.originalSha256())
                || report.sources().size() > (admitted == null ? CandidateCohort.MAX_CANDIDATES : admitted))
            throw new IllegalArgumentException("Candidate review must belong to the supplied requirement and cohort");
        var sources = new TreeMap<String, Finding>();
        for (var source : report.sources()) {
            if (source.node() == null) throw new IllegalArgumentException("Missing reviewed source");
            String code = source.node().id();
            var parts = source.contributions().stream().map(part -> {
                if (!code.equals(part.source().id()) || !requirement.contains(part.quote()))
                    throw new IllegalArgumentException("Contribution does not belong to the source and requirement");
                return new Contribution(part.text(), part.quote(), part.condition());
            }).toList();
            State state;
            if (!parts.isEmpty())
                state = parts.stream().allMatch(part -> !part.condition().isBlank()) ? State.CONDITIONAL : State.SUPPORTED;
            else if (hasText(source.question())) state = State.QUESTIONED;
            else state = hasText(source.rationale()) ? State.NO_CONTRIBUTION : State.UNRESOLVED;
            if (sources.putIfAbsent(code, new Finding(state, null, source.rationale(), source.question(), parts, List.of())) != null)
                throw new IllegalArgumentException("Duplicate reviewed source " + code);
        }
        var edges = new LinkedHashSet<Relation>();
        for (var edge : report.result().edges()) {
            var decision = edge.evidence();
            if (decision == null || decision.outcome() != Outcome.VERIFIED) continue;
            if (edge.contribution() == null || edge.target() == null || edge.direction() == null || !hasText(edge.type())
                    || !edge.target().id().equals(decision.targetId()) || !hasText(decision.quote())
                    || !requirement.contains(decision.quote()))
                throw new IllegalArgumentException("Verified relationship does not belong to the source and requirement");
            var from = edge.contribution().source().id();
            var to = edge.target().id();
            var source = sources.get(from);
            if (source == null || source.contributions().stream().noneMatch(part -> part.quote().equals(edge.contribution().quote())
                    && part.text().equals(edge.contribution().text()) && part.condition().equals(edge.contribution().condition())))
                throw new IllegalArgumentException("Verified relationship has no reviewed contribution");
            boolean outgoing = edge.direction() == Direction.OUTGOING;
            edges.add(new Relation(outgoing ? from : to, edge.type(), outgoing ? to : from,
                    decision.quote(), decision.condition(), decision.necessity() == null ? null : decision.necessity().name(),
                    decision.rationale(), decision.alternativeGroup()));
        }
        var orderedEdges = edges.stream().sorted(Comparator.comparing(Relation::source)
                .thenComparing(Relation::type).thenComparing(Relation::target).thenComparing(Relation::quote)
                .thenComparing(Relation::condition, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(Relation::necessity, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(Relation::alternativeGroup, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(Relation::rationale, Comparator.nullsFirst(Comparator.naturalOrder()))).toList();
        return new CandidateTreeEvidence(admitted, sources, orderedEdges,
                admitted != null && sources.size() == admitted && report.isSearchExhausted());
    }

    private static boolean hasText(String value) { return value != null && !value.isBlank(); }

    public Map<String, Finding> findings(Set<String> selected) {
        var links = new HashMap<String, List<Relation>>();
        for (var edge : relationships) if (selected.contains(edge.source()) && selected.contains(edge.target())) {
            links.computeIfAbsent(edge.source(), ignored -> new ArrayList<>()).add(edge);
            links.computeIfAbsent(edge.target(), ignored -> new ArrayList<>()).add(edge);
        }
        var result = new HashMap<String, Finding>();
        sources.forEach((code, finding) -> {
            if (selected.contains(code))
                result.put(code, new Finding(finding.state(), null, finding.rationale(),
                        finding.question(), finding.contributions(), links.getOrDefault(code, List.of())));
        });
        links.forEach((code, edges) -> result.putIfAbsent(code, new Finding(State.RELATED, null, null, null, List.of(), edges)));
        return result;
    }

    public ReviewCounts counts(Set<String> selected, boolean allRoots) {
        var reviewed = sources.entrySet().stream().filter(entry -> selected.contains(entry.getKey())).map(Map.Entry::getValue).toList();
        return new ReviewCounts(allRoots ? admitted : null, reviewed.size(),
                (int) reviewed.stream().filter(source -> !source.contributions().isEmpty()).count(),
                reviewed.stream().mapToInt(source -> source.contributions().size()).sum());
    }
}
