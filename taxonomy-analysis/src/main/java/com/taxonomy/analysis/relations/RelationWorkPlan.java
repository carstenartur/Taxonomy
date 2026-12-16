package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.service.AnalysisRunControl;
import com.taxonomy.dto.RelationSearchProgress;
import com.taxonomy.dto.RelationSearchProgress.*;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import com.taxonomy.dsl.model.CatalogueDefinition;
import java.util.*;
import static com.taxonomy.dto.RelationSearchModel.*;

/** One scalar plan for the entire run, including work outside the current execution budget. */
final class RelationWorkPlan implements RelationSearchEngine.Observer {
    private record Pair(String source, String root) { }
    private static final class Counts {
        int total, completed, unresolved;
    }
    private static final class Work {
        final Counts counts;
        int expected, finished;
        boolean partialCandidateSet, previouslyCompleted;
        State state = State.PENDING;
        Work(Counts counts) { this.counts = counts; }
    }
    private final Map<Pair, Work> work = new LinkedHashMap<>();
    private final Map<String, List<Work>> workBySource = new HashMap<>();
    private final Map<String, Counts> countsByRoot = new LinkedHashMap<>();
    private final Set<String> assessedSources = new HashSet<>();
    private final Set<String> unresolvedSources = new HashSet<>();
    private final Map<String, String> sourceRoots = new LinkedHashMap<>();
    private final Set<Intent> finished = new HashSet<>();
    private final Set<Contribution> previousGaps = new HashSet<>();
    private final Set<Edge> verified = new HashSet<>();
    private final int sources, maximum;
    private final boolean publish;
    private final LiveCandidateReview review;
    private int calls, completed, unresolved;
    private Step step = Step.SOURCES;
    private Current current;
    private java.util.function.Supplier<com.taxonomy.dto.RelationSearchBudget> budget;

    RelationWorkPlan(List<Node> sources, List<Node> roots, CatalogueDefinition rules, int maximum) {
        this(sources, roots, rules, maximum, true);
    }
    RelationWorkPlan(List<Node> sources, List<Node> roots, CatalogueDefinition rules, int maximum, boolean publish) {
        this(sources, roots, rules, maximum, publish, false);
    }
    RelationWorkPlan(List<Node> sources, List<Node> roots, CatalogueDefinition rules, int maximum,
            boolean publish, boolean candidateReview) {
        this(sources, new RelationTargetRoutes(sources, roots, new RelationCompatibilityMatrix(rules), candidateReview, null),
                maximum, publish);
    }

    RelationWorkPlan(List<Node> sources, RelationTargetRoutes routes, int maximum, boolean publish) {
        this(sources, routes, maximum, publish, null);
    }

    RelationWorkPlan(List<Node> sources, RelationTargetRoutes routes, int maximum, boolean publish, String reviewPolicy) {
        review = publish && reviewPolicy != null ? new LiveCandidateReview(reviewPolicy) : null;
        this.sources = sources.size(); this.maximum = maximum; this.publish = publish;
        sources.forEach(source -> sourceRoots.put(source.id(), source.root()));
        for (Node source : sources) {
            Map<String, Boolean> partial = new HashMap<>();
            for (var route : routes.from(source.id()))
                partial.merge(route.root(), !route.omitted().isEmpty(), Boolean::logicalOr);
            for (var root : routes.rootOrder()) {
                if (!partial.containsKey(root)) continue;
                Counts counts = countsByRoot.computeIfAbsent(root, unused -> new Counts());
                Work value = new Work(counts);
                value.partialCandidateSet = partial.get(root);
                work.put(new Pair(source.id(), root), value);
                workBySource.computeIfAbsent(source.id(), unused -> new ArrayList<>()).add(value);
                counts.total++;
            }
        }
        publish();
    }
    void restore(com.taxonomy.dto.RelationSearchReport previous) {
        if (previous == null) return;
        previous.sources().forEach(source -> {
            assessedSources.add(source.node().id());
            for (var part : source.contributions()) if (part.gapPredecessorKey() != null) previousGaps.add(part);
            if (!source.question().isBlank()) unresolvedSources.add(source.node().id());
        });
        verified.addAll(previous.result().edges());
        if (review != null) review.retain(previous);
        for (Task task : previous.tasks()) {
            Work value = work.get(new Pair(task.sourceId(), task.targetRoot()));
            if (value != null && (task.state() == State.COMPLETED || task.state() == State.UNRESOLVED)) {
                value.previouslyCompleted = task.state() == State.COMPLETED;
                state(value, task.state());
            }
        }
        publish();
    }
    void retainUnresolved(List<Task> previous, Set<String> retainedLegacySources) {
        for (Task task : previous) if (task.state() == State.UNRESOLVED && retainedLegacySources.contains(task.sourceId())) {
            Work value = work.get(new Pair(task.sourceId(), task.targetRoot()));
            if (value != null) state(value, State.UNRESOLVED);
        }
    }
    void replayUnresolved(List<Task> previous, List<Unfinished> previousFailures, List<Intent> replayed) {
        for (Task task : previous) {
            if (task.state() != State.UNRESOLVED) continue;
            Work value = work.get(new Pair(task.sourceId(), task.targetRoot()));
            if (value == null) continue;
            List<Unfinished> failures = previousFailures.stream()
                    .filter(failure -> failure.sourceId().equals(task.sourceId())
                            && task.targetRoot().equals(failure.targetRoot()))
                    .toList();
            if (!failures.isEmpty() && failures.stream().allMatch(failure -> replayed.stream()
                    .anyMatch(intent -> matches(failure, task, intent)))) state(value, State.PENDING);
        }
    }
    private static boolean matches(Unfinished failure, Task task, Intent intent) {
        return failure.contributionKey() != null && failure.targetRoot().equals(task.targetRoot())
                && failure.sourceId().equals(intent.contribution().source().id())
                && failure.type().equals(intent.type()) && failure.direction() == intent.direction()
                && failure.contributionKey().equals(RelationSearchEngine.contributionKey(
                        intent.contribution(), intent.type(), intent.direction()))
                && intent.roots().stream().anyMatch(root -> root.root().equals(task.targetRoot()));
    }
    void sourceBatch(List<String> ids) {
        step = Step.SOURCES;
        current = new Current(String.join(", ", ids), "", "", null, 0, ids);
        publish();
    }
    void assessed(SourceAssessment source) {
        if (review != null) review.assessed(source);
        assessedSources.add(source.node().id());
        if (source.question().isBlank()) unresolvedSources.remove(source.node().id());
        else unresolvedSources.add(source.node().id());
        if (source.contributions().isEmpty()) {
            for (Work value : workBySource.getOrDefault(source.node().id(), List.of())) {
                state(value, source.question().isBlank() ? State.COMPLETED : State.UNRESOLVED);
            }
        }
        publish();
    }
    void expect(List<Intent> intents) {
        boolean reopened = false;
        for (Intent intent : new LinkedHashSet<>(intents)) for (String root : intentRoots(intent)) {
            var part = intent.contribution();
            Work value = work.get(new Pair(part.source().id(), root));
            if (value == null) continue;
            value.expected++;
            if (value.state == State.COMPLETED && part.gapPredecessorKey() != null
                    && !previouslyCompleted(value, part)) {
                state(value, State.PENDING);
                reopened = true;
            }
        }
        if (reopened) publish();
    }
    boolean previouslyCompleted(Intent intent, String root) {
        var part = intent.contribution();
        var value = work.get(new Pair(part.source().id(), root));
        return value != null && previouslyCompleted(value, part);
    }
    private boolean previouslyCompleted(Work value, Contribution part) {
        return value.previouslyCompleted && (part.gapPredecessorKey() == null || previousGaps.contains(part));
    }
    void calls(int count) { calls = count; publish(); }
    void budget(java.util.function.Supplier<com.taxonomy.dto.RelationSearchBudget> value) { budget = value; publish(); }
    @Override public void started(Query query, int depth) {
        step = query.phase() == Phase.VERIFY ? Step.VERIFY : Step.NAVIGATE;
        boolean handoff = !query.contribution().source().container()
                && query.candidates().size() == 1 && !query.candidates().getFirst().container()
                && FunctionalHandoffProtocol.offered(query);
        current = new Current(query.contribution().source().id(), query.candidates().getFirst().root(),
                query.type(), query.direction(), depth, query.candidates().stream().map(Node::id).toList(),
                handoff ? Boolean.TRUE : null);
        Work value = work.get(new Pair(current.sourceId(), current.targetRoot()));
        if (value != null && (value.state == State.PENDING || value.state == State.UNRESOLVED && value.finished == 0))
            state(value, State.RUNNING);
        publish();
    }
    @Override public void finished(Intent intent, boolean complete) {
        if (!finished.add(intent)) return;
        for (String root : intentRoots(intent)) {
            Work value = work.get(new Pair(intent.contribution().source().id(), root));
            if (value == null) continue;
            value.finished++;
            if (!complete && value.state != State.COMPLETED) state(value, State.UNRESOLVED);
            else if (value.state != State.UNRESOLVED && value.finished == value.expected)
                state(value, value.partialCandidateSet ? State.UNRESOLVED : State.COMPLETED);
        }
        publish();
    }
    private static List<String> intentRoots(Intent intent) {
        return intent.roots().stream().map(Node::root).distinct().toList();
    }
    @Override public void verified(Edge edge) {
        if (verified.add(edge) && review != null) review.verified(edge);
        publish();
    }
    void finish(boolean exhausted) {
        step = exhausted ? Step.FINISHED : Step.PAUSED; current = null;
        work.values().stream().filter(w -> w.state == State.RUNNING).forEach(w -> state(w, State.PENDING));
        publish();
    }
    List<Task> tasks() {
        return work.entrySet().stream().map(e -> new Task(e.getKey().source(), e.getKey().root(), e.getValue().state)).toList();
    }
    RelationSearchProgress snapshot() {
        List<Taxonomy> taxonomies = countsByRoot.entrySet().stream().map(e -> {
            Counts counts = e.getValue();
            return new Taxonomy(e.getKey(), counts.total, counts.completed, counts.unresolved,
                    counts.total - counts.completed - counts.unresolved);
        }).toList();
        Map<String, int[]> sourceCounts = new LinkedHashMap<>();
        sourceRoots.forEach((id, root) -> {
            int[] count = sourceCounts.computeIfAbsent(root, unused -> new int[3]); count[0]++;
            List<Work> tasks = workBySource.getOrDefault(id, List.of());
            if (unresolvedSources.contains(id) || tasks.stream().anyMatch(task -> task.state == State.UNRESOLVED)) count[2]++;
            else if (assessedSources.contains(id) && tasks.stream().allMatch(task -> task.state == State.COMPLETED)) count[1]++;
        });
        var sourceTaxonomies = sourceCounts.entrySet().stream().map(entry -> new SourceTaxonomy(entry.getKey(),
                entry.getValue()[0], entry.getValue()[1], entry.getValue()[2])).toList();
        return new RelationSearchProgress(sources, assessedSources.size(), work.size(), completed, unresolved,
                work.size() - completed - unresolved, calls, maximum, verified.size(), step, current, taxonomies, sourceTaxonomies,
                budget == null ? null : budget.get());
    }
    private void state(Work value, State next) {
        if (value.state == next) return;
        if (value.state == State.COMPLETED) { completed--; value.counts.completed--; }
        if (value.state == State.UNRESOLVED) { unresolved--; value.counts.unresolved--; }
        value.state = next;
        if (next == State.COMPLETED) { completed++; value.counts.completed++; }
        if (next == State.UNRESOLVED) { unresolved++; value.counts.unresolved++; }
    }
    private void publish() {
        // Keep the live subset out of the authoritative report returned by snapshot().
        if (publish) AnalysisRunControl.relations(review == null ? snapshot() : snapshot().withReview(review.snapshot()));
    }
}
