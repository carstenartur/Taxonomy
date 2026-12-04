package com.taxonomy.analysis.reformulation;

import com.taxonomy.reformulation.*;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** These wire projections preserve the domain records' component order for unsorted mappers. */
final class PromptDataProjection {
    private static final Set<String> NODE_KEYS = Set.of("project", "sourceVersion", "reformulationPromptVersion", "reformulationSchemaVersion");
    private static final Set<String> REVIEW_KEYS = Set.of("project", "sourceVersion", "reconcilePromptVersion", "reconcileSchemaVersion");

    private record Baseline(ReformulationBaseline.Scope scope, long sourceVersionId, String originalText,
            String originalTextHash, String snapshotId,
            // Legacy rendering retained the map property after removing its last archive-only key.
            @JsonInclude(JsonInclude.Include.ALWAYS) Map<String,String> frozenContext, String language,
            String algorithmVersion) {}
    private record Node(Baseline baseline, String nodeId, String parentId, String nodeDescription,
            List<Statement.SourceSpan> sourceAnchors, List<Statement> directContributions, List<NodeSynthesisResult> children,
            Map<String,String> boundaryEdges, List<DecisionAnswer> answers, List<DecisionQuestion> openDecisions,
            String preservationContract) {}
    private record Round(Baseline baseline, int round, List<Section> sections, List<Statement> statements,
            List<DecisionQuestion> questions, List<DecisionAnswer> answers, Map<String,String> boundaryEdges,
            Map<String,List<String>> sharedInformation, List<String> globalConstraintIds) {}

    private PromptDataProjection() {}

    private static Baseline baseline(ReformulationBaseline b, Set<String> keys) {
        var retained = new LinkedHashMap<String,String>();
        b.frozenContext().forEach((key, value) -> { if (keys.contains(key)) retained.put(key, value); });
        return new Baseline(b.scope(), b.sourceVersionId(), b.originalText(), b.originalTextHash(), b.snapshotId(),
                retained, b.language(), b.algorithmVersion());
    }

    static Object node(NodeSynthesisInput i) {
        return new Node(baseline(i.baseline(), NODE_KEYS), i.nodeId(), i.parentId(), i.nodeDescription(), i.sourceAnchors(),
                i.directContributions(), i.children(), i.boundaryEdges(), i.answers(), i.openDecisions(), i.preservationContract());
    }

    static Object round(ReconciliationInput i) {
        return new Round(baseline(i.baseline(), REVIEW_KEYS), i.round(), i.sections(), i.statements(), i.questions(),
                i.answers(), i.boundaryEdges(), i.sharedInformation(), i.globalConstraintIds());
    }
}
