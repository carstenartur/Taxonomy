package com.taxonomy.analysis.reformulation;

import com.taxonomy.analysis.service.LlmCompletionOptions;
import com.taxonomy.reformulation.NodeSynthesisInput;
import com.taxonomy.reformulation.ReconciliationInput;
import com.taxonomy.reformulation.ReformulationBaseline;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Consumer;

/** Frozen wire contract for providers that can constrain JSON before generation. */
final class ReformulationCompletion {
    static final String VERSION = "reformulation-structured-v4";
    static final String COMPACT_V3 = "reformulation-structured-v3";
    static final String COMPACT_V2 = "reformulation-structured-v2";
    private static final String PREVIOUS_VERSION = "reformulation-structured-v1";
    static final String NODE_INSTRUCTION = "Return one JSON object matching the supplied response format. "
            + "Copy the required preserved IDs. Do not repeat retained source contributions as new proposals. "
            + "For new questions encode optionMeanings as a list of {option, meaning} pairs. "
            + "Use empty arrays when no grounded proposal, question or finding is available.\n";
    private static final Map<String, Object> TEXT = Map.of("type", "string", "minLength", 1);
    private static final Map<String, Object> TEXTS = array(TEXT);
    private static final Map<String, Object> NULLABLE_TEXT = Map.of("type", List.of("string", "null"));
    private static final Map<String, Object> NULLABLE_NUMBER = Map.of("type", List.of("number", "null"));
    private static final Map<String, Object> SPANS = array(Map.of("$ref", "#/$defs/span"));
    private static final Map<String, Object> FINDINGS = array(Map.of("$ref", "#/$defs/finding"));

    private ReformulationCompletion() { }

    static boolean enabled(ReformulationBaseline baseline) {
        String version = baseline.frozenContext().get("reformulationCompletionVersion");
        return usesDirectQuestions(baseline) || COMPACT_V2.equals(version) || PREVIOUS_VERSION.equals(version);
    }

    static boolean usesDirectQuestions(ReformulationBaseline baseline) {
        String version = baseline.frozenContext().get("reformulationCompletionVersion");
        return VERSION.equals(version) || COMPACT_V3.equals(version);
    }

    static LlmCompletionOptions node(NodeSynthesisInput in, int maxTokens) {
        var statements = new TreeSet<String>();
        var questions = new TreeSet<String>();
        in.directContributions().forEach(s -> statements.add(s.id()));
        in.openDecisions().forEach(q -> questions.add(q.id()));
        for (var child : in.children()) {
            child.statementProposals().forEach(s -> statements.add(s.id()));
            statements.addAll(child.preservedStatementIds());
            child.questionProposals().forEach(q -> questions.add(q.id()));
            questions.addAll(child.preservedQuestionIds());
        }
        var statement = object(p -> {
            p.put("wording", TEXT);
            p.put("provenance", enumeration("MODEL_ADDITION", "ARCHITECTURE_HYPOTHESIS", "CATALOGUE_INSPIRATION", "ORIGINAL"));
            p.put("sourceSpans", SPANS);
            p.put("architectureLinks", TEXTS);
            p.put("questionDependencies", TEXTS);
            p.put("conditionalValidity", NULLABLE_TEXT);
        });
        var question = object(p -> {
            p.put("subject", TEXT);
            p.put("dimension", TEXT);
            p.put("scope", TEXT);
            p.put("wording", TEXT);
            p.put("rationale", TEXT);
            p.put("affectedStatementIds", TEXTS);
            p.put("sourceSpans", SPANS);
            p.put("nodeIds", TEXTS);
            p.put("edgeIds", TEXTS);
            p.put("answerSchema", answerSchema());
            p.put("prerequisites", TEXTS);
            p.put("consequences", TEXT);
        });
        var root = object(p -> {
            p.put("summary", TEXT);
            p.put("preservedStatementIds", preserved(statements));
            p.put("preservedQuestionIds", preserved(questions));
            p.put("statementProposals", array(statement));
            p.put("questionProposals", array(question));
            p.put("uncoveredSourceRefs", SPANS);
            p.put("conflictCandidates", FINDINGS);
        });
        root.put("$defs", definitions(enumeration("CONFLICT", "SEMANTIC_REVIEW", "STRUCTURAL_LOSS", "UNMAPPED_SOURCE")));
        return new LlmCompletionOptions("reformulation_node_v1", root, maxTokens);
    }

    static LlmCompletionOptions reconcile(ReconciliationInput in, int maxTokens) {
        var sections = in.sections().stream().map(s -> s.id()).sorted().toList();
        var questions = in.questions().stream().flatMap(q -> q.referenceIds().stream()).distinct().sorted().toList();
        var resolution = object(p -> {
            p.put("questionId", questions.isEmpty() ? TEXT : allowed(questions));
            p.put("values", TEXTS);
            p.put("rationale", TEXT);
            p.put("sourceSpans", SPANS);
        });
        var root = object(p -> {
            p.put("affectedSectionIds", sections.isEmpty() ? emptyArray(TEXT) : array(allowed(sections)));
            p.put("sourceResolutions", questions.isEmpty() ? emptyArray(resolution) : array(resolution));
            p.put("findings", FINDINGS);
        });
        root.put("$defs", definitions(enumeration("CONFLICT", "SEMANTIC_REVIEW")));
        return new LlmCompletionOptions("reformulation_reconcile_v1", root, maxTokens);
    }

    private static Map<String, Object> answerSchema() {
        var meaning = object(p -> {
            p.put("option", TEXT);
            p.put("meaning", enumeration("VALUE", "OTHER", "OPEN", "NOT_NEEDED"));
        });
        var condition = object(p -> {
            p.put("questionId", TEXT);
            p.put("anyOf", TEXTS);
        });
        return object(p -> {
            p.put("kind", enumeration("TEXT", "NUMBER", "BOOLEAN", "SINGLE_CHOICE", "MULTIPLE_CHOICE"));
            p.put("options", TEXTS);
            p.put("unit", NULLABLE_TEXT);
            p.put("minimum", NULLABLE_NUMBER);
            p.put("maximum", NULLABLE_NUMBER);
            p.put("optionMeanings", array(meaning));
            p.put("incompatibleOptions", array(TEXTS));
            p.put("applicability", array(condition));
        });
    }

    private static Map<String, Object> definitions(Map<String, Object> kinds) {
        var span = object(p -> {
            p.put("start", Map.of("type", "integer", "minimum", 0));
            p.put("end", Map.of("type", "integer", "minimum", 1));
            p.put("exactText", TEXT);
        });
        var finding = object(p -> {
            p.put("kind", kinds);
            p.put("code", TEXT);
            p.put("message", TEXT);
            p.put("statementIds", TEXTS);
            p.put("sourceSpans", SPANS);
        });
        return Map.of("span", span, "finding", finding);
    }

    private static Map<String, Object> preserved(Collection<String> ids) {
        // The domain owns these IDs. The model has no choice about retaining any of them.
        return ids.isEmpty() ? emptyArray(TEXT) : Map.of("type", "array", "items", allowed(ids),
                "minItems", ids.size(), "maxItems", ids.size());
    }

    private static Map<String, Object> enumeration(String... values) { return allowed(List.of(values)); }
    private static Map<String, Object> allowed(Collection<String> values) { return Map.of("type", "string", "enum", List.copyOf(values)); }
    private static Map<String, Object> array(Map<String, Object> items) { return Map.of("type", "array", "items", items); }
    private static Map<String, Object> emptyArray(Map<String, Object> items) { return Map.of("type", "array", "items", items, "maxItems", 0); }

    static Map<String, Object> object(Consumer<Map<String, Object>> define) {
        var fields = new LinkedHashMap<String, Object>();
        define.accept(fields);
        var schema = new LinkedHashMap<String, Object>();
        schema.put("type", "object");
        schema.put("properties", fields);
        schema.put("required", List.copyOf(fields.keySet()));
        schema.put("additionalProperties", false);
        return schema;
    }
}
