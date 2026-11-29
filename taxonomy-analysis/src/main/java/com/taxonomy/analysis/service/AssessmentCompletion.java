package com.taxonomy.analysis.service;

import com.taxonomy.dto.RootAssessment.Status;

import java.text.BreakIterator;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.taxonomy.dto.RequirementNodeAssessment.*;

/** Constrains the generated decision shape without supplying any application scores. */
final class AssessmentCompletion {
    static final String ROOT_SCHEMA = "root_assessment_v3";
    static final String CHILD_SCHEMA = "child_assessments_v3";

    private static final int MAX_ENUMERATED_SOURCE_LENGTH = 1024;
    private static final int MAX_ENUMERATED_SENTENCES = 12;

    private AssessmentCompletion() { }

    static LlmCompletionOptions forRoot(String code, String source, int maxOutputTokens) {
        var emptyQuestion = Map.of("type", "string", "enum", List.of(""));
        var alternatives = List.of(
                decision(Status.RELEVANT, Map.of("type", "number", "exclusiveMinimum", 0, "maximum", 100), emptyQuestion),
                decision(Status.IRRELEVANT, Map.of("type", "number", "enum", List.of(0)), emptyQuestion),
                decision(Status.UNRESOLVED, Map.of("type", "null"), Map.of("type", "string", "minLength", 1, "maxLength", 1000)));
        var schema = new LinkedHashMap<>(object(Map.of(code, Map.of("anyOf", alternatives))));
        schema.put("$defs", Map.of("passage", passage(source)));
        return new LlmCompletionOptions(ROOT_SCHEMA, schema, maxOutputTokens);
    }

    static LlmCompletionOptions forChildren(List<String> nodeCodes, String source, int maxOutputTokens) {
        var assessment = new LinkedHashMap<String, Object>();
        assessment.put("score", Map.of("type", "number", "minimum", 0, "maximum", 100));
        assessment.put("reason", Map.of("type", "string", "minLength", 1));
        assessment.put("assessments", passages());
        var properties = new LinkedHashMap<String, Object>();
        for (var code : nodeCodes) {
            properties.put(code, Map.of("$ref", "#/$defs/assessment"));
        }
        var schema = new LinkedHashMap<>(object(properties));
        schema.put("$defs", Map.of("assessment", object(assessment), "passage", passage(source)));
        return new LlmCompletionOptions(CHILD_SCHEMA, schema, maxOutputTokens);
    }

    private static Map<String, Object> decision(Status status, Map<String, ?> score, Map<String, ?> question) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("status", Map.of("type", "string", "enum", List.of(status.name())));
        fields.put("score", score);
        fields.put("reason", Map.of("type", "string", "minLength", 1, "maxLength", 2000));
        fields.put("question", question);
        fields.put("assessments", passages());
        return object(fields);
    }

    private static Map<String, Object> passages() {
        return Map.of("type", "array", "maxItems", MAX_PER_NODE, "items", Map.of("$ref", "#/$defs/passage"));
    }

    private static Map<String, Object> passage(String source) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("requirementQuote", quoteSchema(source));
        fields.put("subjectKinds", kinds(SubjectKind.class));
        fields.put("requirementKinds", kinds(RequirementKind.class));
        fields.put("contributionType", enumeration(ContributionType.class));
        fields.put("evidenceStatus", enumeration(EvidenceStatus.class));
        fields.put("evidenceBasis", enumeration(EvidenceBasis.class));
        fields.put("necessity", enumeration(Necessity.class));
        fields.put("scope", enumeration(Scope.class));
        fields.put("condition", text(0, MAX_CONDITION_LENGTH));
        fields.put("rationale", text(1, MAX_RATIONALE_LENGTH));
        fields.put("question", text(0, MAX_QUESTION_LENGTH));
        return object(fields);
    }

    /** Offer complete, verbatim source passages in one request; keep long documents outside the grammar. */
    private static Map<String, Object> quoteSchema(String source) {
        if (source == null || source.isBlank() || source.length() > MAX_ENUMERATED_SOURCE_LENGTH) {
            return text(0, MAX_QUOTE_LENGTH);
        }
        var quotes = new LinkedHashSet<String>();
        var sentences = BreakIterator.getSentenceInstance(Locale.ROOT);
        sentences.setText(source);
        int start = sentences.first();
        for (int end = sentences.next(); end != BreakIterator.DONE; end = sentences.next()) {
            String sentence = source.substring(start, end).strip();
            if (!sentence.isEmpty()) quotes.add(sentence);
            if (quotes.size() > MAX_ENUMERATED_SENTENCES) return text(0, MAX_QUOTE_LENGTH);
            start = end;
        }
        // Keep context across sentence boundaries, e.g. a qualification that refers to the previous sentence.
        quotes.add(source.strip());
        quotes.add(""); // Permitted only for assessments that do not need a source quote.
        return Map.of("type", "string", "enum", List.copyOf(quotes));
    }

    private static Map<String, Object> text(int minimum, int maximum) {
        return Map.of("type", "string", "minLength", minimum, "maxLength", maximum);
    }

    private static Map<String, Object> kinds(Class<? extends Enum<?>> type) {
        return Map.of("type", "array", "minItems", 1, "maxItems", type.getEnumConstants().length, "items", enumeration(type));
    }

    private static Map<String, Object> enumeration(Class<? extends Enum<?>> type) {
        return Map.of("type", "string", "enum", Arrays.stream(type.getEnumConstants()).map(Enum::name).toList());
    }

    private static Map<String, Object> object(Map<String, ?> fields) {
        return Map.of("type", "object", "properties", fields,
                "required", List.copyOf(fields.keySet()), "additionalProperties", false);
    }
}
