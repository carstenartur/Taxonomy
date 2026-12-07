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
    /** Same proposal fields and independent checks, with room for the concrete counterparts on smaller requests. */
    static final String BOUNDED_BRANCH_EXTRACT = """
            An optional handoff proposes one step toward a required operation; use null if unsupported.
            Choose unique verbatim original goalQuote, actorQuote and objectQuote. Keep the same actor and business
            object across steps. Give separate requested effects distinct goals. Trace failure, permission, restart
            and repetition with their actual effects. Permission alone is not delivery.
            Describe precise inputState/outputState with identity and failure conditions. For a true continuation
            at the same node reuse its predecessor's exact anchors and outputState as inputState. Prior proposals
            supply vocabulary only. Mark START, INTERMEDIATE or END within the operation.
            Choose a plausible peerId only from flowPeers. flowRoutes lists type:direction:peer taxonomy per source
            taxonomy. type/direction describe the catalogue edge, transfer the operational direction relative to
            the assessed node. If unmapped use empty peerId/type and null directions.
            For one fixed Boolean decision, branch.propositionQuote uniquely quotes the SAME source decision on
            both branches; holds gives its polarity. conditionQuote uniquely quotes the complete original guard
            and equals the contribution condition. A later state change is a different decision. For unconditional,
            ambiguous, multiple or unquoted guards use branch=null and retain all conditions in text.
            """;
    static final String GAP_SEARCH = """
            Search backwards from the result actually required by the original text. The reachedBoundary and any
            neededBoundary are search leads only. Which concrete catalogue function takes the SAME object in the
            reached state, and transfers it to the result side? If one step is supported, identify its exact
            goalQuote, actorQuote and objectQuote and reuse the precise boundary state. Describe an END only if this
            step delivers the requested outcome. An INTERMEDIATE step must identify the actual next state and node.
            Do not equate a role, access permission or similar name with delivery or assume that a retry succeeded.
            If no offered node can make this transfer, return REJECT or UNRESOLVED. Preserve all conditions.
            """;

    static final String BEFORE_SEARCH = """
            The proposed completion has no matching preceding transfer. requiredBeforeBoundary describes the exact
            object state needed at its input, not evidence that the object already arrived. Work backwards from
            that boundary using only the original requirement and the offered catalogue functions. Propose one
            earlier transfer whose output reaches that exact endpoint and state with the same goalQuote, actorQuote
            and objectQuote. Select START only if this step begins the required operation; otherwise INTERMEDIATE.
            Preserve the original guards and object identity. A role assignment, matching label or permission alone
            cannot deliver the object. If a concrete earlier transfer cannot be supported, REJECT or leave UNRESOLVED.
            This is a new proposal and will require separate navigation and independent verification.
            """;

    static final String CHECK = """
            For the named peer, independently examine the proposed functional handoff against the original and both
            catalogue descriptions. Check the same actor, object identity, state change, operational direction and
            conditions separately from the catalogue direction. A supporting permission, generic connection or similar
            wording alone does not accomplish the transfer. Explain gaps in the rationale. At VERIFY also return
            handoffConfirmed, true only if the verified edge actually accounts for this precise operational step.
            """;

    static final String BRANCH_EXTRACT = """
            Review required failure, permission, restart and repeated-delivery outcomes when present in the original.
            Give a distinct goalQuote to a separately requested effect. Trace the same object's actual response.
            For a guarded step, branch may identify ONE fixed Boolean decision of this operation. Use three fields:
            propositionQuote uniquely quotes the same original decision in both branches; holds states its polarity;
            conditionQuote uniquely quotes this branch's entire original condition and equals the contribution condition.
            Repeat the same propositionQuote across matching and opposite branches. A changing state at another point
            in time is not the same fixed decision. For multiple, ambiguous or unquoted conditions, use branch=null
            and preserve the full condition as text. Unconditional steps also have branch=null.
            """;
    static final String BRANCH_CHECK = """
            Confirm a proposed branch only if its original proposition is the same fixed decision for the operation,
            its polarity matches the complete quoted condition, and the described transition respects that outcome.
            A failed check, missing permission or repeated delivery needs the specified effect on the same object.
            Retain any additional verifier condition. Use handoffConfirmed=false when the branch is unsupported.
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

    static Map<String, Object> schema(JsonNode peers, boolean branches) {
        var fields = new LinkedHashMap<String, Object>();
        for (String key : List.of("goalQuote", "actorQuote", "objectQuote", "inputState", "outputState"))
            fields.put(key, Map.of("type", "string", "minLength", 1, "maxLength", 600));
        if (branches) {
            var quote = Map.of("type", "string", "minLength", 1, "maxLength", 400);
            var branchFields = Map.of("propositionQuote", quote, "holds", Map.of("type", "boolean"), "conditionQuote", quote);
            fields.put("branch", Map.of("anyOf", List.of(Map.of("type", "object", "properties", branchFields,
                    "required", List.of("propositionQuote", "holds", "conditionQuote"), "additionalProperties", false),
                    Map.of("type", "null"))));
        }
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
        return parse(value, original, source, peers, false);
    }
    static Handoff parse(JsonNode value, String original, Node source, List<Peer> peers, boolean branches) {
        if (value == null || value.isNull()) return null;
        try {
            var fields = new java.util.HashSet<>(Set.of("goalQuote","actorQuote","objectQuote","inputState","outputState",
                    "peerId","type","direction","transfer","position"));
            if (branches && value.has("branch")) fields.add("branch");
            if (!value.propertyNames().equals(fields)) throw new IllegalArgumentException();
            Handoff.Branch branch = null;
            if (value.hasNonNull("branch")) {
                var input = value.path("branch");
                if (!input.propertyNames().equals(Set.of("propositionQuote", "holds", "conditionQuote"))
                        || !input.path("holds").isBoolean()) throw new IllegalArgumentException();
                branch = new Handoff.Branch(field(input, "propositionQuote"), input.path("holds").asBoolean(),
                        field(input, "conditionQuote"));
            }
            var handoff = new Handoff(field(value, "goalQuote"), field(value, "actorQuote"), field(value, "objectQuote"),
                    field(value, "inputState"), field(value, "outputState"), field(value, "peerId"),
                    field(value, "type"), direction(value, "direction"), direction(value, "transfer"),
                    Handoff.Position.valueOf(field(value, "position")), branch);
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
