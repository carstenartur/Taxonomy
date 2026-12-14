package com.taxonomy.analysis.relations;

import com.taxonomy.dto.RelationSearchModel.Node;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Transmits an exact shared ancestor prefix once for a batch of catalogue nodes. */
final class SourceHierarchyPrompt {
    private SourceHierarchyPrompt() {}

    static void share(Map<String, Object> input, String field, List<Node> nodes, Function<Node, Map<String, Object>> describe) {
        if (nodes.size() < 2) return;
        var ownLengths = new int[nodes.size()];
        String common = null;
        for (int i = 0; i < nodes.size(); i++) {
            Node node = nodes.get(i);
            int start = ownDescriptionLength(node);
            if (start < 0) return;
            ownLengths[i] = start;
            String path = node.description().substring(start);
            common = common == null ? path : common.substring(0, commonLength(common, path));
        }
        // Split only at complete lines. Short common headings would cost more to reference than to repeat.
        int sharedLength = common.lastIndexOf('\n') + 1;
        if (sharedLength < 256) return;
        var descriptions = new ArrayList<Map<String, Object>>(nodes.size());
        for (int i = 0; i < nodes.size(); i++) {
            var node = nodes.get(i);
            var description = describe.apply(node);
            description.put("description", node.description().substring(0, ownLengths[i]));
            description.put("remainingAncestorContext", node.description().substring(ownLengths[i] + sharedLength));
            descriptions.add(description);
        }
        input.put("sharedAncestorContext", common.substring(0, sharedLength));
        input.put(field, descriptions);
    }

    /** Both catalogue views must begin with the same complete endpoint prose. Check their actual
     * divergence so words resembling a hierarchy marker in the endpoint text remain intact. */
    static int ownDescriptionLength(Node node) {
        if (node.assessedSourceDescription() == null) return -1;
        int start = commonLength(node.description(), node.assessedSourceDescription());
        return node.description().startsWith("Source hierarchy context (ancestors, not additional candidates):\n", start)
                && node.assessedSourceDescription().startsWith("Assessed source hierarchy (relation-source-context-v1;", start) ? start : -1;
    }

    private static int commonLength(String left, String right) {
        int limit = Math.min(left.length(), right.length());
        int i = 0;
        while (i < limit && left.charAt(i) == right.charAt(i)) i++;
        return i;
    }
}
