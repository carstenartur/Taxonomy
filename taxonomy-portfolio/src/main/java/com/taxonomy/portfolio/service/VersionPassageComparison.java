package com.taxonomy.portfolio.service;

import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Text locations only. A matching occurrence never transfers a whole-source model judgment. */
public record VersionPassageComparison(List<Row> previous, List<Row> target) {
    public enum Match { UNCHANGED, AMBIGUOUS, CHANGED }
    public record Row(int index, String id, SourceSpan span, Match match, Integer counterpart,
                      int counterpartOccurrences, Integer historicalWitnesses) { }

    static VersionPassageComparison compare(String oldText, String newText, RequirementEvidenceRegister register) {
        if (register != null) register.requireSource(oldText);
        var previous = SourceSpan.passages(oldText);
        var target = SourceSpan.passages(newText);
        int[] counts = register == null ? null : new int[previous.size()];
        if (register != null) register.witnesses().forEach(w -> {
            if (w.location().passage() != null) counts[w.location().passage()]++;
        });
        var oldPositions = positions(previous);
        var newPositions = positions(target);
        boolean identical = oldText.equals(newText);
        return new VersionPassageComparison(rows(previous, oldText, oldPositions, newPositions, identical, counts),
                rows(target, newText, newPositions, oldPositions, identical, null));
    }
    private static Map<String, List<Integer>> positions(List<SourceSpan> spans) {
        Map<String, List<Integer>> positions = new HashMap<>();
        for (int i = 0; i < spans.size(); i++)
            positions.computeIfAbsent(spans.get(i).exactText(), key -> new ArrayList<>()).add(i);
        return positions;
    }
    private static List<Row> rows(List<SourceSpan> spans, String source, Map<String, List<Integer>> positions,
            Map<String, List<Integer>> others, boolean identical, int[] witnesses) {
        var result = new ArrayList<Row>(spans.size());
        String digest = StableIdentityHash.sha256(source);
        for (int i = 0; i < spans.size(); i++) {
            var span = spans.get(i);
            var hits = others.getOrDefault(span.exactText(), List.of());
            boolean certain = identical || hits.size() == 1 && positions.get(span.exactText()).size() == 1;
            var match = certain ? Match.UNCHANGED : hits.isEmpty() ? Match.CHANGED : Match.AMBIGUOUS;
            Integer counterpart = certain ? Integer.valueOf(identical ? i : hits.getFirst()) : null;
            result.add(new Row(i, RequirementEvidenceRegister.passageId(digest, span), span, match, counterpart,
                    hits.size(), witnesses == null ? null : witnesses[i]));
        }
        return List.copyOf(result);
    }
}
