package com.taxonomy.analysis.service;

import com.taxonomy.dto.RootAssessment.Status;
import com.taxonomy.analysis.assessment.AssessmentSourceSpans;

import java.text.BreakIterator;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.taxonomy.dto.QuestionOwner;

import static com.taxonomy.dto.RequirementNodeAssessment.*;

/** Constrains the generated decision shape without supplying any application scores. */
final class AssessmentCompletion {
    static final String ROOT_SCHEMA = "root_assessment_v10";
    static final String CHILD_SCHEMA = "child_assessments_v10";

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
        schema.put("$defs", passageDefinitions(source));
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
        var definitions = passageDefinitions(source);
        definitions.put("assessment", object(assessment));
        schema.put("$defs", definitions);
        return new LlmCompletionOptions(CHILD_SCHEMA, schema, maxOutputTokens);
    }

    private static Map<String, Object> decision(Status status, Map<String, ?> score, Map<String, ?> question) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("status", Map.of("type", "string", "enum", List.of(status.name())));
        fields.put("score", score);
        fields.put("reason", Map.of("type", "string", "minLength", 1, "maxLength", 2000));
        fields.put("question", question);
        fields.put("questionOwner", questionOwner(status == Status.UNRESOLVED));
        fields.put("assessments", passages());
        return object(fields);
    }

    private static Map<String, Object> passages() {
        return Map.of("type", "array", "maxItems", MAX_PER_NODE, "items", Map.of("$ref", "#/$defs/passage"));
    }

    private static Map<String, Object> passageDefinitions(String source) {
        var definitions = new LinkedHashMap<String, Object>();
        var offer = AssessmentSourceSpans.offer(source);
        definitions.put("requirementQuote", quoteSchema(source, true));
        definitions.put("quotedEvidence", quoteSchema(source, false));
        var duty = new LinkedHashMap<String, Object>();
        duty.put("kind", enumeration(com.taxonomy.dto.RequirementDuty.Kind.class));
        duty.put("quote", text(1, MAX_QUOTE_LENGTH));
        for (String field : List.of("actor", "object", "condition")) duty.put(field, text(0, MAX_CONDITION_LENGTH));
        duty.put("requiredEvidence", text(1, MAX_CONDITION_LENGTH));
        var dutyChoices = new java.util.ArrayList<Map<String, ?>>();
        dutyChoices.add(object(duty));
        if (offer != null) {
            var selected = new LinkedHashMap<>(duty);
            selected.put("sourceId", Map.of("type", "string", "enum", List.of(offer.selectionId())));
            selected.put("quote", Map.of("anyOf", List.of(
                    Map.of("type", "string", "enum", offer.sentenceLabels()),
                    Map.of("type", "string", "pattern", "^\\[[1-9][0-9]{0,2},[1-9][0-9]{0,2}\\]$"))));
            definitions.put("sourceRange", Map.of("anyOf", List.of(text(1, MAX_CONDITION_LENGTH), Map.of("type", "null"))));
            for (String field : List.of("actor", "object", "condition")) selected.put(field, ref("sourceRange"));
            dutyChoices.add(object(selected));
        }
        dutyChoices.add(Map.of("type", "null"));
        definitions.put("duty", Map.of("anyOf", dutyChoices));
        definitions.put("subjectKinds", kinds(SubjectKind.class));
        definitions.put("requirementKinds", kinds(RequirementKind.class));
        definitions.put("contributionType", enumeration(ContributionType.class));
        definitions.put("supportedContribution", values(Arrays.stream(ContributionType.values())
                .filter(type -> type != ContributionType.UNDETERMINED).toList()));
        definitions.put("scope", enumeration(Scope.class));
        definitions.put("rationale", text(1, MAX_RATIONALE_LENGTH));

        var supported = List.of(EvidenceStatus.SUPPORTED);
        var conditional = List.of(Necessity.OPTIONAL, Necessity.ALTERNATIVE);
        var otherNecessities = Arrays.stream(Necessity.values()).filter(value -> !conditional.contains(value)).toList();
        var sourced = List.of(EvidenceBasis.EXPLICIT, EvidenceBasis.INFERRED);
        var allNecessities = List.of(Necessity.values());
        var alternatives = new java.util.ArrayList<Map<String, Object>>();
        alternatives.add(passageVariant(supported, sourced, otherNecessities));
        alternatives.add(passageVariant(supported, sourced, conditional));
        alternatives.add(passageVariant(List.of(EvidenceStatus.CONFLICT), List.of(EvidenceBasis.values()), allNecessities));
        var noExplicitBasis = List.of(EvidenceBasis.INFERRED, EvidenceBasis.UNSPECIFIED);
        for (var statuses : List.of(List.of(EvidenceStatus.UNRESOLVED),
                List.of(EvidenceStatus.NOT_APPLICABLE, EvidenceStatus.OUT_OF_SCOPE))) {
            alternatives.add(passageVariant(statuses, List.of(EvidenceBasis.EXPLICIT), allNecessities));
            alternatives.add(passageVariant(statuses, noExplicitBasis, allNecessities));
        }
        definitions.put("passage", Map.of("anyOf", alternatives));
        return definitions;
    }

    /** Complete, disjoint strict objects express the existing passage rules without conditional schema operators. */
    private static Map<String, Object> passageVariant(List<EvidenceStatus> statuses, List<EvidenceBasis> bases,
            List<Necessity> necessities) {
        boolean supported = statuses.contains(EvidenceStatus.SUPPORTED);
        boolean needsQuote = supported || statuses.contains(EvidenceStatus.CONFLICT) || bases.equals(List.of(EvidenceBasis.EXPLICIT));
        boolean needsCondition = supported && necessities.contains(Necessity.OPTIONAL);
        var fields = new LinkedHashMap<String, Object>();
        fields.put("requirementQuote", ref(needsQuote ? "quotedEvidence" : "requirementQuote"));
        fields.put("duty", ref("duty"));
        fields.put("evidenceStatus", values(statuses));
        fields.put("evidenceBasis", values(bases));
        fields.put("necessity", values(necessities));
        fields.put("subjectKinds", ref("subjectKinds"));
        fields.put("requirementKinds", ref("requirementKinds"));
        fields.put("contributionType", ref(supported ? "supportedContribution" : "contributionType"));
        fields.put("scope", ref("scope"));
        // The domain additionally rejects whitespace-only answers and checks quotes against the original.
        fields.put("condition", text(needsCondition ? 1 : 0, MAX_CONDITION_LENGTH));
        fields.put("rationale", ref("rationale"));
        fields.put("question", statuses.contains(EvidenceStatus.UNRESOLVED)
                ? text(1, MAX_QUESTION_LENGTH) : Map.of("type", "string", "enum", List.of("")));
        fields.put("questionOwner", questionOwner(statuses.contains(EvidenceStatus.UNRESOLVED)));
        return object(fields);
    }

    static Map<String, Object> questionOwner(boolean unresolved) {
        return unresolved ? enumeration(QuestionOwner.class) : Map.of("type", "null");
    }

    private static Map<String, Object> ref(String field) {
        return Map.of("$ref", "#/$defs/" + field);
    }

    private static Map<String, Object> values(List<? extends Enum<?>> choices) {
        return Map.of("type", "string", "enum", choices.stream().map(Enum::name).toList());
    }

    /** Offer complete, verbatim source passages in one request; keep long documents outside the grammar. */
    private static Map<String, Object> quoteSchema(String source, boolean allowEmpty) {
        if (source == null || source.isBlank() || source.length() > MAX_ENUMERATED_SOURCE_LENGTH) {
            return text(allowEmpty ? 0 : 1, MAX_QUOTE_LENGTH);
        }
        var quotes = new LinkedHashSet<String>();
        var sentences = BreakIterator.getSentenceInstance(Locale.ROOT);
        sentences.setText(source);
        int start = sentences.first();
        for (int end = sentences.next(); end != BreakIterator.DONE; end = sentences.next()) {
            String sentence = source.substring(start, end).strip();
            if (!sentence.isEmpty()) quotes.add(sentence);
            if (quotes.size() > MAX_ENUMERATED_SENTENCES) return text(allowEmpty ? 0 : 1, MAX_QUOTE_LENGTH);
            start = end;
        }
        // Keep context across sentence boundaries, e.g. a qualification that refers to the previous sentence.
        quotes.add(source.strip());
        if (allowEmpty) quotes.add(""); // Permitted only for assessments that do not need a source quote.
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
