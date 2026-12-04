package com.taxonomy.portfolio.service;

import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.springframework.stereotype.Service;

import java.util.*;

/** Independent passage interpretations with a fresh context review for each requested requirement version. */
@Service
public class PortfolioPassageDutyReview {
    private static final int MAX_PASSAGES = 64;
    private static final int MAX_SOURCE_LENGTH = 24000;
    private static final int MAX_PASSAGE_LENGTH = 1024;
    private static final int MAX_CACHED_PASSAGES = 256;
    private static final String POLICY = "portfolio-passage-duty-v1";
    public enum Reading {
        FUNCTION("A user or system must perform an action and deliver a result.", "Eine Stelle muss eine Handlung ausführen und ein Ergebnis liefern."),
        PROHIBITION("An action must never occur, including unauthorized access or duplicate effects.", "Eine Handlung ist verboten, auch bei fehlender Berechtigung oder Wiederholung."),
        QUALITY("A measurable time, availability, reliability or capacity target must be met.", "Eine messbare Frist, Verfügbarkeit, Zuverlässigkeit oder Kapazität muss erreicht werden."),
        CONSTRAINT("A condition, exception or prerequisite limits when an obligation applies.", "Eine Bedingung, Ausnahme oder Voraussetzung schränkt die Geltung einer Pflicht ein."),
        BACKGROUND("This passage provides background, an example or an explanation.", "Diese Passage liefert Hintergrund, ein Beispiel oder eine Erläuterung.");
        final List<String> examples;
        Reading(String english, String german) { examples = List.of(english, german); }
    }

    public record Row(int passage, SourceSpan span, String change, Reading first, Reading second,
                      boolean reused, List<Integer> relatedChanges) {}
    public record Impact(String dutyId, String quote, String previousState, List<Integer> historicalWitnesses,
                         List<Integer> sourcePassages, String review) {}
    public record Result(Long sourceVersionId, Long targetVersionId, String sourceSha256, String targetSha256,
                         String policy, String inferenceIdentity, String status, boolean wholeSourceChanged,
                         int evaluatedPassages, int reusedPassages, List<Row> rows, List<Impact> priorDuties) {}
    private record Scope(String actor, String workspace, long project, long requirement, String modelBinding,
                         String inferenceIdentity) {}
    private record Key(Scope scope, String text) {}
    private record Interpretation(float[] vector, Reading first, Reading second) {}
    private record Anchors(String identity, List<float[]> vectors) {}

    private final PortfolioVersionComparisonService versions;
    private final LocalEmbeddingService embedding;
    private final PortfolioJsonCodec json;
    private final Map<Key, Interpretation> cache = new LinkedHashMap<>(32, .75f, true);
    private Anchors reference;

    PortfolioPassageDutyReview(PortfolioVersionComparisonService versions, LocalEmbeddingService embedding, PortfolioJsonCodec json) {
        this.versions = versions;
        this.embedding = embedding;
        this.json = json;
    }

    public Result review(long projectId, long requirementId, PortfolioVersionComparisonService.Request request,
            String actor, WorkspaceContext workspace) {
        var input = versions.dutyInput(projectId, requirementId, request, actor, workspace);
        var result = classify(projectId, requirementId, request, actor, input);
        if (!input.equals(versions.dutyInput(projectId, requirementId, request, actor, workspace)))
            throw PortfolioException.conflict("REVIEW_CONTEXT_CHANGED");
        return result;
    }

    private Result classify(long project, long requirement, PortfolioVersionComparisonService.Request request,
            String actor, PortfolioVersionComparisonService.DutyInput input) {
        boolean changed = !input.source().equals(input.target());
        var baseline = new Result(request.sourceVersionId(), request.targetVersionId(), StableIdentityHash.sha256(input.source()),
                StableIdentityHash.sha256(input.target()), POLICY, null, "FULL_REVIEW_REQUIRED", changed, 0, 0, List.of(), List.of());
        if (input.source().length() > MAX_SOURCE_LENGTH || input.target().length() > MAX_SOURCE_LENGTH)
            return status(baseline, "SOURCE_LIMIT", List.of());
        var delta = VersionPassageComparison.compare(input.source(), input.target(), input.originalEvidence());
        var impacts = impacts(input, delta, changed);
        if (delta.target().size() > MAX_PASSAGES || delta.previous().size() > MAX_PASSAGES
                || delta.target().stream().anyMatch(row -> row.span().exactText().length() > MAX_PASSAGE_LENGTH))
            return status(baseline, "SOURCE_LIMIT", impacts);
        if (!canReviewPassages(input.model()))
            return status(baseline, "MODEL_BINDING_UNRESOLVED", impacts);
        if (!embedding.isAvailable()) return status(baseline, "MODEL_UNAVAILABLE", impacts);
        try {
            String identity = embedding.embeddingIndexKey();
            if (identity == null || !identity.matches("[a-f0-9]{64}")) return status(baseline, "MODEL_UNAVAILABLE", impacts);
            var scope = new Scope(actor, input.scopeKey(), project, requirement, StableIdentityHash.sha256(json.write(input.model())), identity);
            var anchors = anchors(identity);
            var all = new LinkedHashMap<Integer, Interpretation>();
            var staged = new LinkedHashMap<Key, Interpretation>();
            var hits = new HashSet<Integer>();
            var occurrences = new HashMap<String, Integer>();
            for (var row : delta.target()) occurrences.merge(row.span().exactText(), 1, Integer::sum);
            for (var row : delta.target()) {
                String text = row.span().exactText();
                if (text.isBlank()) continue;
                var key = new Key(scope, text);
                boolean unique = occurrences.get(text) == 1;
                Interpretation reading = unique && row.match() == VersionPassageComparison.Match.UNCHANGED
                        && row.counterpartOccurrences() == 1 ? cached(key) : null;
                if (reading == null) {
                    reading = interpret(vector(embedding.embedQuery(text)), anchors);
                    if (unique) staged.put(key, reading);
                } else hits.add(row.index());
                all.put(row.index(), reading);
            }
            if (!identity.equals(embedding.embeddingIndexKey())) return status(baseline, "MODEL_CHANGED", impacts);
            remember(staged);
            var rows = new ArrayList<Row>();
            for (var row : delta.target()) {
                var reading = all.get(row.index());
                if (reading == null) continue;
                record Related(int passage, double similarity) {}
                var changes = delta.target().stream().filter(other -> other.index() != row.index()
                                && other.match() != VersionPassageComparison.Match.UNCHANGED && all.containsKey(other.index()))
                        .map(other -> new Related(other.index(), cosine(reading.vector(), all.get(other.index()).vector())))
                        .sorted(Comparator.comparingDouble(Related::similarity).reversed().thenComparingInt(Related::passage))
                        .limit(3).map(Related::passage).toList();
                rows.add(new Row(row.index(), row.span(), row.match().name(), reading.first(), reading.second(),
                        hits.contains(row.index()), changes));
            }
            // Changed passages and ambiguous quotes get the first review positions. The exact original
            // occurrence index remains available even when the presentation order changes.
            rows.sort(Comparator.comparing(row -> "UNCHANGED".equals(row.change())));
            return new Result(request.sourceVersionId(), request.targetVersionId(), baseline.sourceSha256(),
                    baseline.targetSha256(), POLICY, identity, "CANDIDATES", changed, rows.size() - hits.size(),
                    hits.size(), List.copyOf(rows), impacts);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return status(baseline, "MODEL_UNAVAILABLE", impacts);
        } catch (Exception | LinkageError unavailable) {
            return status(baseline, "MODEL_UNAVAILABLE", impacts);
        }
    }

    private static Result status(Result base, String state, List<Impact> impacts) {
        return new Result(base.sourceVersionId(), base.targetVersionId(), base.sourceSha256(), base.targetSha256(),
                POLICY, null, state, base.wholeSourceChanged(), 0, 0, List.of(), impacts);
    }

    private static List<Impact> impacts(PortfolioVersionComparisonService.DutyInput input,
            VersionPassageComparison delta, boolean changed) {
        var register = input.originalEvidence();
        if (register == null) return List.of();
        var results = new ArrayList<Impact>();
        for (var duty : register.duties()) {
            var positions = new TreeSet<Integer>();
            for (var row : delta.previous()) {
                var span = row.span();
                if (span.start() < duty.span().end() && duty.span().start() < span.end()) positions.add(row.index());
            }
            boolean unknown = false;
            for (int index : duty.witnessIndices()) {
                var witness = register.witnesses().get(index);
                var location = witness.location().passage();
                if (location == null) unknown = true; else positions.add(location);
                for (var condition : witness.catalogueConditions()) {
                    var dependency = condition.location().passage();
                    if (dependency == null) unknown = true; else positions.add(dependency);
                }
            }
            for (var literal : List.of(duty.actor(), duty.object(), duty.condition())) {
                if (literal.isEmpty()) continue;
                int first = input.source().indexOf(literal);
                if (first < 0 || first != input.source().lastIndexOf(literal)) { unknown = true; continue; }
                for (var row : delta.previous()) if (first < row.span().end() && row.span().start() < first + literal.length())
                    positions.add(row.index());
            }
            boolean direct = positions.stream().anyMatch(index -> delta.previous().get(index).match() != VersionPassageComparison.Match.UNCHANGED);
            String action = !changed ? "SOURCE_ONLY" : direct ? "SOURCE_DEPENDENCY_CHANGED"
                    : unknown ? "SOURCE_DEPENDENCY_AMBIGUOUS" : "RECHECK_WHOLE_SOURCE";
            results.add(new Impact(duty.id(), duty.span().exactText(), duty.state().name(), duty.witnessIndices(),
                    List.copyOf(positions), action));
        }
        return List.copyOf(results);
    }

    private static boolean canReviewPassages(AnalysisModelBinding model) {
        if (model == null) return false;
        if (model.state() == AnalysisModelBinding.State.RESOLVED) return true;
        // A local reading uses the passage and pinned model. An explicitly unassigned brief is a distinct cache scope.
        return model.state() == AnalysisModelBinding.State.BRIEF_UNASSIGNED && model.briefVersion() == null
                && model.commit() != null && model.catalogueRevision() != null && model.catalogueDefinitionVersion() != null
                && !model.rootCodes().isEmpty() && model.profileProblem() == null;
    }

    private synchronized Interpretation cached(Key key) { return cache.get(key); }

    private synchronized void remember(Map<Key, Interpretation> staged) {
        staged.forEach(cache::put);
        while (cache.size() > MAX_CACHED_PASSAGES) cache.remove(cache.keySet().iterator().next());
    }

    private Anchors anchors(String identity) throws Exception {
        synchronized (this) { if (reference != null && reference.identity().equals(identity)) return reference; }
        var vectors = new ArrayList<float[]>();
        for (var kind : Reading.values()) for (String example : kind.examples) vectors.add(vector(embedding.embedDocument(example)));
        if (!identity.equals(embedding.embeddingIndexKey())) throw new IllegalStateException("Embedding identity changed");
        var built = new Anchors(identity, List.copyOf(vectors));
        synchronized (this) { reference = built; }
        return built;
    }

    private static Interpretation interpret(float[] vector, Anchors anchors) {
        var scores = new EnumMap<Reading, Double>(Reading.class);
        int index = 0;
        for (var kind : Reading.values()) {
            double best = -Double.MAX_VALUE;
            for (int i = 0; i < kind.examples.size(); i++) best = Math.max(best, cosine(vector, anchors.vectors().get(index++)));
            scores.put(kind, best);
        }
        var ranked = Arrays.stream(Reading.values()).sorted(Comparator.comparingDouble((Reading kind) -> scores.get(kind)).reversed()).toList();
        return new Interpretation(vector, ranked.get(0), ranked.get(1));
    }

    private static float[] vector(float[] raw) {
        if (raw == null || raw.length != 384) throw new IllegalArgumentException("Invalid embedding");
        double sum = 0;
        for (float value : raw) sum += (double)value * value;
        if (!Double.isFinite(sum) || sum <= 0) throw new IllegalArgumentException("Invalid embedding");
        var normalized = raw.clone();
        double norm = Math.sqrt(sum);
        for (int i = 0; i < normalized.length; i++) normalized[i] = (float)(normalized[i] / norm);
        return normalized;
    }

    private static double cosine(float[] left, float[] right) {
        double sum = 0;
        for (int i = 0; i < left.length; i++) sum += (double)left[i] * right[i];
        return sum;
    }
}
