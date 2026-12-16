package com.taxonomy.dsl.model;

import com.taxonomy.dsl.ast.DocumentAst;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Reasons from a single TaxDSL document. These never create or admit a relationship. */
public final class RelationRationales {
    private RelationRationales() { }

    public record Edge(String source, String type, String target) {
        public Edge {
            type = type.toUpperCase(Locale.ROOT);
        }
    }

    /** Explicit x-rationale wins. Otherwise retain all distinct, unambiguously attached summaries in order. */
    public static Map<Edge, String> from(DocumentAst document) {
        Map<Edge, String> result = new HashMap<>();
        Map<Edge, Set<String>> summaries = new HashMap<>();
        Set<Edge> declared = new java.util.HashSet<>();
        Set<Edge> ambiguous = new java.util.HashSet<>();
        for (var block : document.getBlocks()) {
            var ids = block.getHeaderTokens();
            if ("relation".equals(block.getKind()) && ids.size() == 3) {
                var key = new Edge(ids.getFirst(), ids.get(1), ids.getLast());
                if (!declared.add(key)) ambiguous.add(key);
                String reason = block.getExtensions().get("x-rationale");
                if (reason != null && !reason.isBlank()) result.put(key, reason.strip());
            } else if ("evidence".equals(block.getKind()) && block.propertyValues("for-relation").size() == 1
                    && block.propertyValues("summary").size() == 1) {
                String[] ref = block.property("for-relation").strip().split("\\s+");
                String summary = block.property("summary").strip();
                if (ref.length == 3 && !summary.isEmpty()) {
                    summaries.computeIfAbsent(new Edge(ref[0], ref[1], ref[2]), ignored -> new LinkedHashSet<>())
                            .add(summary);
                }
            }
        }
        summaries.forEach((key, texts) -> {
            if (declared.contains(key)) result.putIfAbsent(key, String.join("\n", texts));
        });
        ambiguous.forEach(result::remove);
        return Map.copyOf(result);
    }
}
