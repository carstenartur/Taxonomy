package com.taxonomy.analysis.relations;

import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.RelationReviewPreview;
import com.taxonomy.dto.RelationSearchReport;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.taxonomy.dto.RelationReviewPreview.*;
import static com.taxonomy.dto.RelationSearchModel.*;

/** Per-run, bounded presentation of validated findings. Omit whole entries, never shorten a quote. */
public final class LiveCandidateReview {
    private static final ObjectMapper JSON = new ObjectMapper();
    // Independent limits keep a large cohort of sources from crowding out all relationships.
    private static final int MAX_SECTION_BYTES = 32 * 1024;
    private final String policy;
    private final Map<String, Source> sources = new LinkedHashMap<>();
    private final List<Relationship> edges = new ArrayList<>();
    private int sourceBytes, edgeBytes;
    private boolean truncated;
    private RelationReviewPreview cached;

    LiveCandidateReview(String policy) { this.policy = policy; }

    /** In distributed runs only the coordinator's combined, admitted report can speak for all tasks. */
    public static RelationReviewPreview from(RelationSearchReport report) {
        if (report == null || !CandidateCohort.isReviewPolicy(report.policy())) return null;
        var review = new LiveCandidateReview(report.policy());
        review.retain(report);
        return review.snapshot();
    }

    void retain(RelationSearchReport previous) {
        if (!policy.equals(previous.policy())) return;
        previous.sources().forEach(this::assessed);
        previous.result().edges().forEach(this::verified);
    }

    private static Part part(Contribution part) {
        return new Part(new Endpoint(part.source().id()), part.text(), part.quote(), part.condition());
    }

    void assessed(SourceAssessment source) {
        var id = source.node().id();
        var item = new Source(new Endpoint(id), source.contributions().stream().map(LiveCandidateReview::part).toList(),
                source.rationale(), source.question());
        if (item.equals(sources.get(id))) return;
        cached = null;
        var previous = sources.remove(id);
        if (previous != null) sourceBytes -= JSON.writeValueAsBytes(previous).length + 1;
        int bytes = JSON.writeValueAsBytes(item).length + 1;
        if (bytes > MAX_SECTION_BYTES - sourceBytes) { truncated = true; return; }
        sources.put(id, item);
        sourceBytes += bytes;
    }

    void verified(Edge edge) {
        var proof = edge.evidence();
        if (proof == null || proof.outcome() != Outcome.VERIFIED || !edge.target().id().equals(proof.targetId())) return;
        var item = new Relationship(part(edge.contribution()), new Endpoint(edge.target().id()), edge.type(), edge.direction(),
                new Evidence(proof.targetId(), proof.outcome(), proof.contribution(), proof.quote(), proof.necessity(),
                        proof.condition(), proof.alternativeGroup(), proof.rationale(),
                        proof.preparedEvidence().stream().map(Guard::from).toList()));
        cached = null;
        int bytes = JSON.writeValueAsBytes(item).length + 1;
        if (bytes > MAX_SECTION_BYTES - edgeBytes) { truncated = true; return; }
        edges.add(item);
        edgeBytes += bytes;
    }

    RelationReviewPreview snapshot() {
        if (cached == null) cached = new RelationReviewPreview(policy, List.copyOf(sources.values()), new Findings(edges), truncated);
        return cached;
    }
}
