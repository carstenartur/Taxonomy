package com.taxonomy.export;

import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.dto.RelationSearchModel.Edge;
import com.taxonomy.visio.VisioConnect;
import com.taxonomy.visio.VisioDocument;
import com.taxonomy.visio.VisioLoss;
import com.taxonomy.visio.VisioProperty;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native Shape Data layouts for the Visio handoff profile's scoped evidence fields. */
final class VisioScopedEvidence {
    private VisioScopedEvidence() { }

    static void add(Map<String, VisioProperty> properties, List<Edge> scopes) {
        for (int i = 0; i < scopes.size(); i++) {
            String prefix = prefix(i);
            fields(scopes.get(i)).forEach((name, value) -> {
                String key = prefix + name;
                // Validate the literal itself, before JSON escaping can turn a control into printable text.
                VisioPackageValidator.validateXmlText(value, key);
                putNew(properties, key, VisioProperty.text(value));
            });
        }
    }

    /** Evidence pages and excerpts consume the original field rows before this final native layout step. */
    static void compactOverflow(VisioDocument document, List<DiagramEdge> edges) {
        var overflow = new HashSet<String>();
        for (var page : document.getPages()) {
            for (var connector : page.getConnects()) {
                var properties = connector.getProperties();
                var id = properties.get("taxonomy.id");
                if (properties.size() > VisioPackageValidator.MAX_PROPERTIES && id != null) overflow.add(id.value());
            }
        }
        if (overflow.isEmpty()) return;
        var layouts = new HashMap<String, List<PackedScope>>();
        for (var edge : edges) {
            if (!overflow.contains(edge.id()) || edge.metadata() == null || edge.metadata().requirementEvidence().isEmpty()) continue;
            var scopes = edge.metadata().requirementEvidence();
            var records = new ArrayList<PackedScope>();
            for (int i = 0; i < scopes.size(); i++) {
                var fields = fields(scopes.get(i));
                var json = VisioHandoffProfile.json(fields);
                // A legal long scalar can still fit flat when packing other scopes frees enough rows.
                if (json.length() <= VisioPackageValidator.MAX_TEXT_LENGTH) {
                    var prefix = prefix(i);
                    records.add(new PackedScope(prefix + "Record", VisioProperty.text(json),
                            fields.keySet().stream().map(name -> prefix + name).toList()));
                }
            }
            layouts.put(edge.id(), records);
            document.getLosses().add(new VisioLoss("relationship", edge.id(), "scopedEvidence", "MAPPED",
                    "Dense native Shape Data retains scoped fields as literal JSON objects in indexed taxonomy.evidenceNRecord rows. "
                            + "Individually oversized records retain their scalar rows."));
        }
        for (var page : document.getPages()) {
            for (VisioConnect connector : page.getConnects()) {
                var properties = connector.getProperties();
                var id = properties.get("taxonomy.id");
                if (id == null) continue;
                var records = layouts.get(id.value());
                if (records == null) continue;
                for (var record : records) {
                    putNew(properties, record.key(), record.value());
                    record.flatKeys().forEach(properties::remove);
                }
                if (properties.size() > VisioPackageValidator.MAX_PROPERTIES) {
                    throw new IllegalArgumentException("Complete scoped Visio evidence exceeds the "
                            + VisioPackageValidator.MAX_PROPERTIES + "-property capacity for relationship " + id.value());
                }
            }
        }
    }

    private record PackedScope(String key, VisioProperty value, List<String> flatKeys) { }

    private static void putNew(Map<String, VisioProperty> properties, String key, VisioProperty value) {
        if (properties.putIfAbsent(key, value) != null)
            throw new IllegalArgumentException("Visio scoped evidence property collision: " + key);
    }

    private static String prefix(int index) { return "taxonomy.evidence" + (index + 1); }

    private static Map<String, String> fields(Edge scope) {
        var values = new LinkedHashMap<String, String>();
        values.put("sourceId", scope.sourceId());
        values.put("targetId", scope.targetId());
        values.put("type", scope.type());
        values.put("direction", scope.direction().name());
        values.put("contribution", scope.contribution().text());
        values.put("quote", scope.contribution().quote());
        values.put("condition", scope.contribution().condition());
        putOptional(values, "gapPredecessorKey", scope.contribution().gapPredecessorKey());
        var h = scope.contribution().handoff();
        if (h != null) {
            values.put("goal", h.goalQuote());
            values.put("actor", h.actorQuote());
            values.put("object", h.objectQuote());
            values.put("inputState", h.inputState());
            values.put("outputState", h.outputState());
            values.put("position", h.position().name());
            if (h.transfer() != null) {
                boolean outgoing = h.transfer() == com.taxonomy.dto.RelationSearchModel.Direction.OUTGOING;
                values.put("operationalFrom", outgoing ? scope.contribution().source().id() : h.peerId());
                values.put("operationalTo", outgoing ? h.peerId() : scope.contribution().source().id());
                values.put("handoffPeer", h.peerId());
                values.put("handoffType", h.type());
                values.put("handoffDirection", h.direction().name());
                values.put("transfer", h.transfer().name());
            }
            if (h.branch() != null) {
                values.put("proposition", h.branch().propositionQuote());
                values.put("holds", h.branch().holds().toString());
                values.put("branchCondition", h.branch().conditionQuote());
            }
        }
        var decision = scope.evidence();
        if (decision != null) {
            if (!decision.preparedEvidence().isEmpty()) values.put("preparedEvidence", VisioHandoffProfile.json(decision.preparedEvidence()));
            if (decision.handoffConfirmed() != null) values.put("handoffConfirmed", decision.handoffConfirmed().toString());
            values.put("outcome", String.valueOf(decision.outcome()));
            values.put("necessity", String.valueOf(decision.necessity()));
            putOptional(values, "decisionContribution", decision.contribution());
            putOptional(values, "decisionQuote", decision.quote());
            putOptional(values, "decisionCondition", decision.condition());
            putOptional(values, "alternativeGroup", decision.alternativeGroup());
            putOptional(values, "rationale", decision.rationale());
            putOptional(values, "question", decision.question());
            if (decision.questionOwner() != null) values.put("questionOwner", decision.questionOwner().name());
        }
        return values;
    }

    private static void putOptional(Map<String, String> values, String name, String value) {
        if (value != null) values.put(name, value);
    }
}
