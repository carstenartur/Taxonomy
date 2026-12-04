package com.taxonomy.analysis.relations;

import com.taxonomy.dto.RelationSearchModel.Contribution;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Handoff;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.dto.RelationSearchModel.Query;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Optional source-pass proposals; eligibility for a catalogue route is checked again before dispatch. */
final class FunctionalHandoffProtocol {
    private FunctionalHandoffProtocol() { }
    static final String EXTRACT = """
            A contribution may propose one functional handoff toward a requested outcome. Use handoff=null if none.
            From the original alone select a concrete end-to-end operation. goalQuote is its unique exact source passage;
            actorQuote and objectQuote identify the responsible actor and the SAME business object verbatim.
            Reuse these exact anchors across steps of that operation. Describe inputState and outputState precisely
            (including object identity and any relevant failure conditions), reuse a predecessor's result as the next input.
            If preceding proposals are provided, their anchors and boundary states are a shared vocabulary, not evidence.
            When your proposed operation really continues the same object at the same node, reuse the preceding
            outputState verbatim as inputState (and the same goal/actor/object anchors). Disagree when unwarranted.
            START, INTERMEDIATE, END describe the step within the operation. A permission alone never delivers the object.
            Choose a concrete peerId from flowPeers only if its catalogue function is a plausible counterpart.
            flowRoutes lists candidate catalogue directions by the assessed node's taxonomy (type:direction:peer taxonomy).
            type and direction describe the proposed catalogue edge relative to the assessed node; transfer separately
            describes the operational transfer relative to that node. If unmapped use empty peerId/type and null directions.
            Explanations and implementation choices are design proposals. Keep uncertainty, alternatives and constraints.
            """;
    static final String CHECK = """
            For the named peer, independently examine the proposed functional handoff against the original and both
            catalogue descriptions. Check the same actor, object identity, state change, operational direction and
            conditions separately from the catalogue direction. A supporting permission, generic connection or similar
            wording alone does not accomplish the transfer. Explain gaps in the rationale. At VERIFY also return
            handoffConfirmed, true only if the verified edge actually accounts for this precise operational step.
            """;

    record Peer(String id, String root, String name) {}
    static List<Peer> peers(List<Node> nodes) {
        var byRoot = new LinkedHashMap<String, java.util.ArrayDeque<Node>>();
        nodes.stream().filter(n -> !n.container()).forEach(n -> byRoot.computeIfAbsent(n.root(),
                unused -> new java.util.ArrayDeque<>()).add(n));
        var peers = new java.util.ArrayList<Peer>();
        while (!byRoot.isEmpty() && peers.size() < 32) {
            for (var queue : byRoot.values()) {
                var n = queue.remove();
                peers.add(new Peer(n.id(), n.root(), n.name()));
                if (peers.size() == 32) break;
            }
            byRoot.values().removeIf(java.util.ArrayDeque::isEmpty);
        }
        return List.copyOf(peers);
    }

    static Map<String, Object> schema(JsonNode peers) {
        var fields = new LinkedHashMap<String, Object>();
        for (String key : List.of("goalQuote", "actorQuote", "objectQuote", "inputState", "outputState"))
            fields.put(key, Map.of("type", "string", "minLength", 1, "maxLength", 600));
        var ids = new java.util.ArrayList<String>(); ids.add("");
        for (var peer : peers) ids.add(peer.path("id").asString());
        fields.put("peerId", Map.of("type", "string", "enum", ids));
        var types = new java.util.ArrayList<String>(); types.add("");
        for (var type : com.taxonomy.model.RelationType.values()) if (RelationDiscoveryPolicy.automatic(type)) types.add(type.name());
        fields.put("type", Map.of("type", "string", "enum", types));
        var direction = Map.of("anyOf", List.of(Map.of("type", "string", "enum", List.of("OUTGOING", "INCOMING")), Map.of("type", "null")));
        fields.put("direction", direction); fields.put("transfer", direction);
        fields.put("position", Map.of("type", "string", "enum", List.of("START", "INTERMEDIATE", "END")));
        return Map.of("anyOf", List.of(Map.of("type", "object", "properties", fields,
                "required", List.copyOf(fields.keySet()), "additionalProperties", false), Map.of("type", "null")));
    }

    static Handoff parse(JsonNode value, String original, Node source, List<Peer> peers) {
        if (value == null || value.isNull()) return null;
        try {
            if (!value.propertyNames().equals(Set.of("goalQuote","actorQuote","objectQuote","inputState","outputState",
                    "peerId","type","direction","transfer","position"))) throw new IllegalArgumentException();
            var handoff = new Handoff(field(value, "goalQuote"), field(value, "actorQuote"), field(value, "objectQuote"),
                    field(value, "inputState"), field(value, "outputState"), field(value, "peerId"),
                    field(value, "type"), direction(value, "direction"), direction(value, "transfer"),
                    Handoff.Position.valueOf(field(value, "position")));
            if (!handoff.groundedIn(original) || !handoff.peerId().isEmpty() && (source.id().equals(handoff.peerId())
                    || peers.stream().noneMatch(p -> p.id().equals(handoff.peerId()))
                    || !RelationDiscoveryPolicy.automatic(com.taxonomy.model.RelationType.valueOf(handoff.type()))))
                throw new IllegalArgumentException();
            return handoff;
        } catch (IllegalArgumentException invalid) {
            throw new RelationSearchEngine.InvalidResponseException("Functional handoff has invalid source, peer, route or state");
        }
    }

    private static String field(JsonNode value, String key) {
        var item = value.path(key);
        if (!item.isString() || item.asString().length() > 600) throw new IllegalArgumentException();
        return item.asString();
    }
    private static Direction direction(JsonNode value, String key) {
        return value.path(key).isNull() ? null : Direction.valueOf(field(value, key));
    }

    static boolean offered(Query query) {
        var handoff = query.contribution().handoff();
        return handoff != null && query.candidates().stream().anyMatch(n -> handoff.matches(n.id(), query.type(), query.direction()));
    }
}
