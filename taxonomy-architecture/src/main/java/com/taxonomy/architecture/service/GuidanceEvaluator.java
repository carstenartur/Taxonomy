package com.taxonomy.architecture.service;

import com.taxonomy.dto.ArchitectureGuidance.Finding;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Structural checks over a graph whose adapter has already filtered out proposals. */
public final class GuidanceEvaluator {
    private GuidanceEvaluator() {}

    public record Rule(String id, String title, int page, String section, List<String> required,
                       List<String> relations, List<String> optional, boolean manual,
                       List<Constraint> every, List<String> acyclic) {
        public Rule {
            required = List.copyOf(required);
            relations = List.copyOf(relations);
            optional = optional == null ? List.of() : List.copyOf(optional);
            every = every == null ? List.of() : List.copyOf(every);
            acyclic = acyclic == null ? List.of() : List.copyOf(acyclic);
        }
    }

    /** The instance under test may be the first, last (default), or either endpoint. */
    public record Constraint(String type, List<String> paths, String position) {
        public Constraint {
            paths = List.copyOf(paths);
            if (paths.isEmpty() || position != null && !Set.of("first", "last", "either").contains(position)) {
                throw new IllegalArgumentException("Invalid path constraint for " + type);
            }
        }
    }

    public record Edge(String source, String type, String target) {}

    /** A null vocabulary means unrestricted. An empty verb declares a standalone supported type. */
    public record Graph(String scope, Map<String, String> types, List<Edge> edges,
                        List<Edge> vocabulary, boolean complete) {
        public Graph {
            types = Collections.unmodifiableMap(new LinkedHashMap<>(types));
            edges = List.copyOf(edges);
            vocabulary = vocabulary == null ? null : List.copyOf(vocabulary);
            types.forEach((id, type) -> {
                if (id == null || id.isBlank() || type == null || type.isBlank()) {
                    throw new IllegalArgumentException("Missing node id or type");
                }
            });
            for (Edge edge : edges) {
                if (!types.containsKey(edge.source()) || !types.containsKey(edge.target())
                        || edge.type() == null || edge.type().isBlank()) {
                    throw new IllegalArgumentException("Invalid edge " + edge);
                }
            }
        }
    }

    public static List<Finding> evaluate(List<Rule> rules, Graph graph) {
        var instances = new Network(graph.types(), graph.edges(), false);
        var vocabulary = graph.vocabulary() == null ? null : Network.vocabulary(graph.vocabulary());
        var findings = new ArrayList<Finding>();
        var seen = new HashSet<String>();
        for (Rule rule : rules) {
            if (seen.add(rule.id())) {
                findings.add(inspect(rule, graph, instances, vocabulary));
            }
        }
        return List.copyOf(findings);
    }

    private static Finding inspect(Rule rule, Graph graph, Network instances, Network vocabulary) {
        var missing = new ArrayList<String>();
        var unmapped = new LinkedHashSet<String>();
        var witnesses = new ArrayList<String>();
        for (String required : rule.required()) {
            if (!instances.supports(required)) missing.add(required);
            if (vocabulary != null && !vocabulary.supports(required)) unmapped.add(required);
        }
        for (String pattern : rule.relations()) {
            var paths = instances.walk(pattern, false);
            if (paths.isEmpty()) {
                missing.add(pattern);
            } else {
                witnesses.add(pattern + " · " + paths.firstEntry().getValue().describe());
            }
            if (vocabulary != null && !vocabulary.supports(pattern)) unmapped.add(pattern);
        }
        for (Constraint constraint : rule.every()) {
            String options = String.join(" | ", constraint.paths());
            if (vocabulary != null && constraint.paths().stream().noneMatch(vocabulary::supports)) {
                unmapped.add(options);
            }
            Set<String> covered = instances.covered(constraint);
            graph.types().forEach((id, type) -> {
                if (type.equals(constraint.type()) && !covered.contains(id)) {
                    missing.add(id + " · " + options);
                }
            });
        }
        for (String verb : rule.acyclic()) {
            if (cyclic(graph.edges(), verb)) missing.add("cycle · " + verb);
        }
        boolean uncertain = !unmapped.isEmpty() || !graph.complete() && !missing.isEmpty();
        String status = rule.manual() ? "MANUAL" : uncertain ? "INCONCLUSIVE"
                : missing.isEmpty() ? "OBSERVED" : "GAPS";
        // In an inconclusive finding retain the unresolved checks without repeating adapter limits.
        // Consumers must check status before interpreting missing entries as confirmed gaps.
        if (uncertain) missing.removeIf(unmapped::contains);
        return new Finding(rule.id(), rule.title(), rule.section(), rule.page(), graph.scope(), status,
                List.copyOf(missing), List.copyOf(unmapped), List.copyOf(witnesses));
    }

    private record Step(String id, Step previous) {
        String describe() {
            var ids = new ArrayDeque<String>();
            for (Step step = this; step != null; step = step.previous()) ids.addFirst(step.id());
            return String.join(" → ", ids);
        }
    }

    /** Use the same typed path semantics on concrete instances and on adapter capabilities. */
    private record Network(Map<String, String> types, List<Edge> edges, boolean abstractTypes) {
        static Network vocabulary(List<Edge> declarations) {
            var types = new LinkedHashMap<String, String>();
            var edges = new ArrayList<Edge>();
            for (Edge edge : declarations) {
                types.put(edge.source(), edge.source());
                types.put(edge.target(), edge.target());
                if (!edge.type().isEmpty()) edges.add(edge);
            }
            return new Network(types, edges, true);
        }

        boolean supports(String pattern) {
            if (pattern.indexOf(' ') < 0) {
                var alternatives = choices(pattern);
                return types.values().stream().anyMatch(alternatives::contains);
            }
            return !walk(pattern, false).isEmpty();
        }

        Set<String> covered(Constraint constraint) {
            var found = new HashSet<String>();
            for (String path : constraint.paths()) {
                if (!"first".equals(constraint.position())) found.addAll(walk(path, false).keySet());
                if ("first".equals(constraint.position()) || "either".equals(constraint.position())) {
                    found.addAll(walk(path, true).keySet());
                }
            }
            return found;
        }

        // Retain one path per reachable endpoint per step, in edge order. A reverse pass
        // recovers every eligible start even when many paths converge on a single node.
        LinkedHashMap<String, Step> walk(String pattern, boolean reverse) {
            String[] parts = pattern.split(" ", -1);
            if (parts.length % 2 == 0) throw new IllegalArgumentException("Invalid path " + pattern);
            int start = reverse ? parts.length - 1 : 0;
            int delta = reverse ? -1 : 1;
            var initial = choices(parts[start]);
            var frontier = new LinkedHashMap<String, Step>();
            for (var entry : types.entrySet()) {
                if (initial.contains(entry.getValue())) {
                    frontier.put(entry.getKey(), new Step(entry.getKey(), null));
                }
            }
            for (int i = start + delta; i >= 0 && i < parts.length; i += 2 * delta) {
                var verbs = choices(parts[i]);
                var destinations = choices(parts[i + delta]);
                if (frontier.isEmpty()) break;
                var next = new LinkedHashMap<String, Step>();
                for (Edge edge : edges) {
                    if (!verbs.contains(edge.type())) continue;
                    String from = reverse ? edge.target() : edge.source();
                    String to = reverse ? edge.source() : edge.target();
                    if (!abstractTypes && from.equals(to)) continue;
                    Step prior = frontier.get(from);
                    if (prior != null && destinations.contains(types.get(to)) && !next.containsKey(to)) {
                        next.put(to, new Step(to, prior));
                    }
                }
                frontier = next;
            }
            return frontier;
        }

        private static List<String> choices(String token) {
            var alternatives = List.of(token.split("/", -1));
            if (alternatives.contains("")) throw new IllegalArgumentException("Invalid token " + token);
            return alternatives;
        }
    }

    // Topological elimination avoids recursion on deep hierarchies. Self-edges are cycles.
    private static boolean cyclic(List<Edge> edges, String verb) {
        var incoming = new HashMap<String, Integer>();
        var targets = new HashMap<String, List<String>>();
        for (Edge edge : edges) {
            if (!verb.equals(edge.type())) continue;
            targets.computeIfAbsent(edge.source(), key -> new ArrayList<>()).add(edge.target());
            incoming.putIfAbsent(edge.source(), 0);
            incoming.merge(edge.target(), 1, Integer::sum);
        }
        var open = new ArrayDeque<String>();
        incoming.forEach((id, count) -> {
            if (count == 0) open.add(id);
        });
        while (!open.isEmpty()) {
            String source = open.removeFirst();
            incoming.remove(source);
            for (String target : targets.getOrDefault(source, List.of())) {
                if (incoming.merge(target, -1, Integer::sum) == 0) open.add(target);
            }
        }
        return !incoming.isEmpty();
    }
}
