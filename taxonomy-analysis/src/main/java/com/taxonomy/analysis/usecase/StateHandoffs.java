package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.FunctionalDesign.*;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.*;
import java.util.regex.Pattern;

/** Deterministic completion of a missing connector, never a source of new steps or states. */
final class StateHandoffs {
    private static final Pattern ALTERNATIVE = Pattern.compile(
            "(?iu)\\b(?:oder|or|sonst|otherwise|alternativ|alternatively|nicht|not|weder|neither|unless|falls|wenn|if)\\b");
    private static final Pattern TEMPORAL = Pattern.compile("(?iuU)\\b(?:before|after|bevor|nachdem)\\b");
    static final Pattern SEQUENCE = Pattern.compile(
            "(?iuU)\\b(?:danach|dann|anschließend|anschliessend|then|afterwards|subsequently)\\b");

    private StateHandoffs() { }

    record Key(SourceSpan passage, String object, String state) { }
    record Inference(List<Transfer> transfers, Set<SourceSpan> unresolved) { }

    static List<Transfer> infer(Collection<Step> steps, Collection<Transfer> known, Set<SourceSpan> unresolved) {
        return review(steps, known, unresolved).transfers();
    }

    static Inference review(Collection<Step> steps, Collection<Transfer> known, Set<SourceSpan> unresolved) {
        var outputs = new LinkedHashMap<Key,List<Step>>();
        var inputs = new HashMap<Key,List<Step>>();
        var excluded = new HashSet<>(unresolved);
        var outgoing = new HashSet<String>();
        var incoming = new HashSet<String>();
        for (var edge : known) {
            outgoing.add(edge.fromStep());
            incoming.add(edge.toStep());
        }
        for (var step : steps) {
            if (step.kind() != RequirementDuty.Kind.FUNCTION || !step.condition().isBlank()) {
                excluded.add(step.source());
                continue;
            }
            if (step.object().isBlank()) continue;
            outputs.computeIfAbsent(new Key(step.source(),step.object(),step.outputState()), k -> new ArrayList<>()).add(step);
            inputs.computeIfAbsent(new Key(step.source(),step.object(),step.inputState()), k -> new ArrayList<>()).add(step);
        }
        var result = new ArrayList<Transfer>();
        var ambiguous = new LinkedHashSet<SourceSpan>();
        for (var entry : outputs.entrySet()) {
            var key = entry.getKey();
            var receivers = inputs.get(key);
            if (entry.getValue().size() != 1 || receivers == null || receivers.size() != 1
                    || excluded.contains(key.passage()) || key.state().isBlank()
                    || ALTERNATIVE.matcher(key.passage().exactText()).find()) continue;
            Step from = entry.getValue().getFirst(), to = receivers.getFirst();
            if (from.derivation() == null || to.derivation() == null
                    || from.derivation().origin() != Origin.MODEL || to.derivation().origin() != Origin.MODEL
                    || from.id().equals(to.id()) || outgoing.contains(from.id()) || incoming.contains(to.id())
                    || from.action().equals(to.action()) || from.inputState().equals(key.state())
                    || to.outputState().equals(key.state()) || cycle(from.id(), to.id(), known, result)) continue;
            // Equal state labels cannot establish whether a qualified clause places receipt before or after approval.
            // Supplied handoffs have already been excluded above; only a missing inferred connector stays open.
            if (TEMPORAL.matcher(key.passage().exactText()).find() || SEQUENCE.matcher(key.passage().exactText()).find()) {
                ambiguous.add(key.passage());
                continue;
            }
            // Equal model labels cannot identify which of several original objects or contexts was meant.
            var occurrences = Pattern.compile("(?iuU)(?<!\\p{L})" + Pattern.quote(key.object()) + "(?!\\p{L})")
                    .matcher(key.passage().exactText());
            if (!occurrences.find() || occurrences.find()) {
                ambiguous.add(key.passage());
                continue;
            }
            var edge = new Transfer(from.id(), to.id(), key.object(), key.state(), key.passage(), "",
                    new Derivation(Origin.STATE_MATCH));
            if (edge.connects(from, to)) result.add(edge);
        }
        return new Inference(List.copyOf(result), Collections.unmodifiableSet(ambiguous));
    }

    private static boolean cycle(String from, String to, Collection<Transfer> known, List<Transfer> inferred) {
        var queue = new ArrayDeque<String>();
        var visited = new HashSet<String>();
        queue.add(to);
        while (!queue.isEmpty()) {
            String id = queue.removeFirst();
            if (id.equals(from)) return true;
            if (visited.add(id)) {
                for (var group : List.of(known, inferred))
                    for (var link : group) if (link.fromStep().equals(id)) queue.add(link.toStep());
            }
        }
        return false;
    }
}
