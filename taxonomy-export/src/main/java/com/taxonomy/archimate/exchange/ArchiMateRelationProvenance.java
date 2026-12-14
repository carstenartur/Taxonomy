package com.taxonomy.archimate.exchange;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.taxonomy.archimate.ArchiMateProperty;
import com.taxonomy.dto.QuestionOwner;
import com.taxonomy.diagram.DiagramRelationMetadata;
import com.taxonomy.dto.FragmentProposal;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.model.SeedType;

import java.math.BigDecimal;
import java.util.*;

/** Optional, typed Exchange properties retain recorded evidence without inventing review status.
 * Version 2 adds captured assessed-source context; legacy five-field nodes keep version 1 unchanged.
 */
public final class ArchiMateRelationProvenance {
    private static final String PREFIX = "taxonomy.provenance.";
    private static final JsonMapper JSON = new JsonMapper();
    private ArchiMateRelationProvenance() { }

    public static Map<String, ArchiMateProperty> write(DiagramRelationMetadata metadata) {
        if (metadata == null) return Map.of();
        var fields = new LinkedHashMap<String, ArchiMateProperty>();
        boolean assessedContext = metadata.requirementEvidence().stream().anyMatch(e ->
                e.contribution().source().assessedSourceDescription() != null || e.target().assessedSourceDescription() != null);
        boolean workflowEvidence = metadata.requirementEvidence().stream().anyMatch(e -> e.contribution().handoff() != null
                || e.evidence() != null && (e.evidence().questionOwner() != null || e.evidence().handoffConfirmed() != null
                || !e.evidence().preparedEvidence().isEmpty()));
        put(fields, "version", metadata.fragmentProposal() != null ? "4" : workflowEvidence ? "3" : assessedContext ? "2" : "1");
        if (metadata.fragmentProposal() != null) put(fields, "fragmentProposal", json(metadata.fragmentProposal()));
        if (metadata.relationId() != null)
            fields.put(PREFIX + "relationId", new ArchiMateProperty("number", metadata.relationId().toString()));
        put(fields, "origin", metadata.origin());
        if (metadata.confidence() != null) fields.put(PREFIX + "confidence", ArchiMateProperty.number(metadata.confidence()));
        put(fields, "includedBecause", metadata.includedBecause());
        put(fields, "derivationReason", metadata.derivationReason());
        put(fields, "presenceReason", metadata.presenceReason());
        put(fields, "seedType", metadata.seedType());
        fields.put(PREFIX + "evidenceCount", ArchiMateProperty.number(metadata.requirementEvidence().size()));
        for (int index = 0; index < metadata.requirementEvidence().size(); index++) {
            Edge evidence = metadata.requirementEvidence().get(index);
            String key = "evidence." + index + ".";
            node(fields, key + "contribution.source.", evidence.contribution().source());
            put(fields, key + "contribution.text", evidence.contribution().text());
            put(fields, key + "contribution.quote", evidence.contribution().quote());
            put(fields, key + "contribution.condition", evidence.contribution().condition());
            if (evidence.contribution().handoff() != null) put(fields, key + "contribution.handoff", json(evidence.contribution().handoff()));
            put(fields, key + "contribution.gapPredecessorKey", evidence.contribution().gapPredecessorKey());
            node(fields, key + "target.", evidence.target());
            put(fields, key + "type", evidence.type());
            put(fields, key + "direction", evidence.direction());
            fields.put(PREFIX + key + "hasDecision", ArchiMateProperty.flag(evidence.evidence() != null));
            Decision d = evidence.evidence();
            if (d != null) {
                put(fields, key + "decision.targetId", d.targetId());
                put(fields, key + "decision.outcome", d.outcome());
                put(fields, key + "decision.contribution", d.contribution());
                put(fields, key + "decision.quote", d.quote());
                put(fields, key + "decision.necessity", d.necessity());
                put(fields, key + "decision.condition", d.condition());
                put(fields, key + "decision.alternativeGroup", d.alternativeGroup());
                put(fields, key + "decision.rationale", d.rationale());
                put(fields, key + "decision.question", d.question());
                put(fields, key + "decision.questionOwner", d.questionOwner());
                if (d.handoffConfirmed() != null) fields.put(PREFIX + key + "decision.handoffConfirmed", ArchiMateProperty.flag(d.handoffConfirmed()));
                if (!d.preparedEvidence().isEmpty()) put(fields, key + "decision.preparedEvidence", json(d.preparedEvidence()));
            }
        }
        return fields;
    }

    public static DiagramRelationMetadata read(Map<String, ArchiMateProperty> properties) {
        return read(properties, false);
    }

    static DiagramRelationMetadata read(Map<String, ArchiMateProperty> properties, boolean unscored) {
        var f = new Fields(properties);
        if (f.values.isEmpty()) return unscored ? DiagramRelationMetadata.unscored() : null; // Legacy exchanges never asserted provenance.
        String version = f.required("version", "string");
        if (!Set.of("1", "2", "3", "4").contains(version)) throw new IllegalArgumentException("Unsupported relationship provenance version");
        boolean workflowEvidence = "3".equals(version) || "4".equals(version);
        FragmentProposal fragment = "4".equals(version)
                ? parsed(f.required("fragmentProposal", "string"), new TypeReference<FragmentProposal>() {}) : null;
        String relationId = f.optional("relationId", "number");
        Long id = relationId == null ? null : new BigDecimal(relationId).longValueExact();
        RelationOrigin origin = f.enumeration("origin", RelationOrigin.class);
        String confidenceValue = f.optional("confidence", "number");
        Double confidence = confidenceValue == null ? null : Double.valueOf(confidenceValue);
        if (confidence != null && !Double.isFinite(confidence)) throw new IllegalArgumentException("Non-finite relationship confidence");
        String included = f.optional("includedBecause", "string");
        String derivation = f.optional("derivationReason", "string");
        String presence = f.optional("presenceReason", "string");
        SeedType seed = f.enumeration("seedType", SeedType.class);
        int count = new BigDecimal(f.required("evidenceCount", "number")).intValueExact();
        // Each evidence item needs several properties; reject impossible counts before iteration/allocation.
        if (count < 0 || count > f.values.size()) throw new IllegalArgumentException("Invalid relationship evidence count");
        var evidence = new ArrayList<Edge>();
        for (int index = 0; index < count; index++) {
            String key = "evidence." + index + ".";
            var source = node(f, key + "contribution.source.", version);
            var contribution = new Contribution(source, f.required(key + "contribution.text", "string"),
                    f.required(key + "contribution.quote", "string"), f.required(key + "contribution.condition", "string"),
                    workflowEvidence ? parsed(f.optional(key + "contribution.handoff", "string"), new TypeReference<Handoff>() {}) : null,
                    workflowEvidence ? f.optional(key + "contribution.gapPredecessorKey", "string") : null);
            var target = node(f, key + "target.", version);
            String type = f.required(key + "type", "string");
            Direction direction = Direction.valueOf(f.required(key + "direction", "string"));
            Decision decision = null;
            if (Boolean.parseBoolean(f.required(key + "hasDecision", "boolean"))) {
                decision = new Decision(f.optional(key + "decision.targetId", "string"),
                        f.enumeration(key + "decision.outcome", Outcome.class),
                        f.optional(key + "decision.contribution", "string"), f.optional(key + "decision.quote", "string"),
                        f.enumeration(key + "decision.necessity", Necessity.class), f.optional(key + "decision.condition", "string"),
                        f.optional(key + "decision.alternativeGroup", "string"), f.optional(key + "decision.rationale", "string"),
                        f.optional(key + "decision.question", "string"), workflowEvidence
                                ? parsed(f.optional(key + "decision.preparedEvidence", "string"), new TypeReference<List<PreparedEvidence>>() {}) : null,
                        workflowEvidence ? f.enumeration(key + "decision.questionOwner", QuestionOwner.class) : null,
                        workflowEvidence ? f.flag(key + "decision.handoffConfirmed") : null);
            }
            evidence.add(new Edge(contribution, target, type, direction, decision));
        }
        if (!f.values.isEmpty()) throw new IllegalArgumentException("Unsupported relationship provenance fields: " + f.values.keySet());
        return new DiagramRelationMetadata(id, origin, confidence, included, derivation, presence, seed, evidence, unscored, fragment);
    }

    private static void node(Map<String, ArchiMateProperty> fields, String key, Node node) {
        put(fields, key + "id", node.id()); put(fields, key + "root", node.root());
        put(fields, key + "name", node.name()); put(fields, key + "description", node.description());
        fields.put(PREFIX + key + "container", ArchiMateProperty.flag(node.container()));
        put(fields, key + "assessedSourceDescription", node.assessedSourceDescription());
    }

    private static Node node(Fields fields, String key, String version) {
        return new Node(fields.required(key + "id", "string"), fields.required(key + "root", "string"),
                fields.required(key + "name", "string"), fields.required(key + "description", "string"),
                Boolean.parseBoolean(fields.required(key + "container", "boolean")),
                !"1".equals(version) ? fields.optional(key + "assessedSourceDescription", "string") : null);
    }

    private static String json(Object value) {
        try { return JSON.writeValueAsString(value); }
        catch (java.io.IOException ex) { throw new IllegalArgumentException("Cannot encode relationship evidence", ex); }
    }

    private static <T> T parsed(String json, TypeReference<T> type) {
        if (json == null) return null;
        try { return JSON.readerFor(type).with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(json); }
        catch (java.io.IOException ex) { throw new IllegalArgumentException("Invalid relationship evidence", ex); }
    }

    private static void put(Map<String, ArchiMateProperty> fields, String key, Object value) {
        if (value != null) fields.put(PREFIX + key, ArchiMateProperty.text(value instanceof Enum<?> e ? e.name() : value.toString()));
    }

    private static final class Fields {
        private final Map<String, ArchiMateProperty> values = new TreeMap<>();
        Fields(Map<String, ArchiMateProperty> properties) {
            properties.forEach((key, value) -> { if (key.startsWith(PREFIX)) values.put(key.substring(PREFIX.length()), value); });
        }
        String required(String key, String type) {
            String result = optional(key, type);
            if (result == null) throw new IllegalArgumentException("Missing relationship provenance property: " + key);
            return result;
        }
        String optional(String key, String type) {
            var value = values.remove(key);
            if (value == null) return null;
            if (!type.equals(value.type())) throw new IllegalArgumentException("Wrongly typed relationship provenance property: " + key);
            return value.value();
        }
        Boolean flag(String key) {
            String value = optional(key, "boolean");
            if (value == null) return null;
            if ("true".equals(value)) return true;
            if ("false".equals(value)) return false;
            throw new IllegalArgumentException("Invalid relationship evidence flag");
        }
        <T extends Enum<T>> T enumeration(String key, Class<T> type) {
            String value = optional(key, "string");
            return value == null ? null : Enum.valueOf(type, value);
        }
    }
}
