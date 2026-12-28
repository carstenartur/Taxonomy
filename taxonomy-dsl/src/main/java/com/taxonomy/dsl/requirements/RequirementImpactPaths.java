package com.taxonomy.dsl.requirements;

import com.taxonomy.dsl.ast.BlockAst;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Read-only evidence candidates for the selected architecture. Follow a mapped
 * element to a service it USES, or back to an application that SUPPORTS it
 * and on to a service that application USES. Never infer control flow or approval.
 */
public final class RequirementImpactPaths {
    private static final int LIMIT = 2_000;

    private RequirementImpactPaths() {}

    public record Candidate(String requirementId, String elementId, List<String> dependencyIds,
                            boolean includesUnacceptedRelation) {
        public Candidate { dependencyIds = List.copyOf(dependencyIds); }
    }

    public record Result(List<Candidate> candidates, boolean truncated) {
        public Result { candidates = List.copyOf(candidates); }
    }

    private record Edge(String key, String next, boolean unaccepted) {}

    public static Result discover(Map<String, BlockAst> blocks) {
        return discover(blocks, null);
    }

    /** Apply the candidate limit to this requirement alone for a focused history comparison. */
    public static Result discover(Map<String, BlockAst> blocks, String requirementId) {
        var uses = new TreeMap<String, List<Edge>>();
        var providers = new TreeMap<String, List<Edge>>();
        var sorted = new TreeMap<>(blocks);
        sorted.forEach((key, block) -> {
            var tokens = block.getHeaderTokens();
            if (!"relation".equals(block.getKind()) || tokens.size() != 3) return;
            String from = tokens.getFirst(), to = tokens.getLast();
            if (from.equals(to) || !blocks.containsKey("element:" + from) || !blocks.containsKey("element:" + to)) return;
            boolean unaccepted = !block.propertyValues("status").equals(List.of("accepted"));
            switch (tokens.get(1)) {
                case "USES" -> uses.computeIfAbsent(from, ignored -> new ArrayList<>()).add(new Edge(key, to, unaccepted));
                case "SUPPORTS" -> providers.computeIfAbsent(to, ignored -> new ArrayList<>()).add(new Edge(key, from, unaccepted));
                default -> { /* No dependency inference for other relationship types. */ }
            }
        });
        var result = new ArrayList<Candidate>();
        for (var entry : sorted.entrySet()) {
            var mapping = entry.getValue();
            if (!"mapping".equals(mapping.getKind())) continue;
            var owner = RequirementRealization.mappingEvidenceOwner(mapping);
            if (owner.isEmpty() || !blocks.containsKey("requirement:" + owner.get())) continue;
            if (requirementId != null && !requirementId.equals(owner.get())) continue;
            String target = mapping.getHeaderTokens().getLast();
            if (!blocks.containsKey("element:" + target)) continue;
            var key = entry.getKey();
            String id = owner.get();
            if (result.size() == LIMIT) return new Result(result, true);
            result.add(new Candidate(id, target, List.of(key), false));
            for (var edge : uses.getOrDefault(target, List.of())) {
                if (result.size() == LIMIT) return new Result(result, true);
                result.add(new Candidate(id, edge.next(), List.of(key, edge.key()), edge.unaccepted()));
            }
            for (var app : providers.getOrDefault(target, List.of())) {
                if (result.size() == LIMIT) return new Result(result, true);
                result.add(new Candidate(id, app.next(), List.of(key, app.key()), app.unaccepted()));
                for (var edge : uses.getOrDefault(app.next(), List.of())) {
                    if (edge.next().equals(target)) continue;
                    if (result.size() == LIMIT) return new Result(result, true);
                    result.add(new Candidate(id, edge.next(), List.of(key, app.key(), edge.key()),
                            app.unaccepted() || edge.unaccepted()));
                }
            }
        }
        return new Result(result, false);
    }
}
