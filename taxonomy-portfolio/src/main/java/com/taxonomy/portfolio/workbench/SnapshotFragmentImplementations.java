package com.taxonomy.portfolio.workbench;

import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.PreferredFragment;
import com.taxonomy.export.AnalysisDiagramSource;
import com.taxonomy.identity.StableIdentityHash;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Fragment-level choices attached as metadata to the visible C3 candidates of the frozen analysis. */
final class SnapshotFragmentImplementations {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private SnapshotFragmentImplementations() {}

    static Map<String, List<PreferredFragment>> select(DiagramModel graph, AnalysisDiagramSource analysis, String requirement, String repositoryId) {
        if (graph == null || graph.nodes() == null || requirement == null || repositoryId == null || analysis == null
                || analysis.fragmentPreferences().isEmpty() || analysis.requirementEvidence() == null) return Map.of();
        var evidence = analysis.requirementEvidence();
        if (!evidence.sourceSha256().equals(StableIdentityHash.sha256(requirement))) return Map.of();
        Map<String, String> visible = new HashMap<>();
        for (var node : graph.nodes()) {
            if (!node.container() && node.catalogueUuid() != null) visible.put(node.id(), node.catalogueUuid());
        }
        if (visible.isEmpty()) return Map.of();
        Map<String, List<PreferredFragment>> selected = new TreeMap<>();
        for (var fragment : evidence.select(visible.keySet()).architectureFragments()) {
            var use = fragment.localImplementation();
            if (use == null || !repositoryId.equals(use.repositoryId()) || fragment.status() != ArchitectureFragmentMatch.Status.SUGGESTED
                    || !use.equals(analysis.fragmentPreferences().get(fragment.id()))) continue;
            if (fragment.candidates().stream().anyMatch(candidate ->
                    !candidate.uuid().equalsIgnoreCase(visible.get(candidate.code())))) continue;
            var entry = new PreferredFragment(fragment.id(), fragment.version(), use);
            for (var candidate : fragment.candidates()) {
                var rows = selected.computeIfAbsent(candidate.code(), ignored -> new ArrayList<>());
                if (!rows.contains(entry)) rows.add(entry);
            }
        }
        selected.replaceAll((code, rows) -> List.copyOf(rows));
        return Collections.unmodifiableMap(selected);
    }

    static String property(List<PreferredFragment> entries) {
        return entries == null || entries.isEmpty() ? null : JSON.writeValueAsString(entries);
    }
}
