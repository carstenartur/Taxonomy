package com.taxonomy.analysis.recovery;

import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.List;
import java.util.Locale;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Verifies a retained local functional question against its exact source packet and accepted typed answer. */
final class FunctionalClarificationEvidence {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private FunctionalClarificationEvidence() { }

    static boolean matches(String key, String inputHash, String provider, String prompt, LlmCallDetail answer,
            FunctionalDesign design, String original, AnalysisLanguage language) {
        if (design == null || !design.matches(original) || design.clarifications().isEmpty()
                || prompt == null || !prompt.startsWith("functional_design_v1: ") || answer == null
                || answer.getRawResponse() == null || answer.getError() == null
                || !answer.getError().startsWith("FUNCTIONAL_DESIGN_UNRESOLVED:")
                || answer.getScores() != null && !answer.getScores().isEmpty()
                || answer.getReasons() != null && !answer.getReasons().isEmpty()
                || !answer.getNodeAssessments().isEmpty() || !answer.getSiblingAssessmentReviews().isEmpty()
                || !answer.getRootAssessments().isEmpty() || !answer.getAssessedProductScores().isEmpty()
                || answer.getDiscrepancy() != null) return false;
        var offered = packet(new AnalysisCheckpointSession.Question(key, inputHash, provider, List.of(), prompt), original, language);
        if (offered.isEmpty()) return false;
        try {
            var reply = JSON.readTree(answer.getRawResponse());
            var locale = language == AnalysisLanguage.GERMAN ? Locale.GERMAN : Locale.ENGLISH;
            if (!reply.isObject() || !reply.path("steps").isArray()
                    || !reply.path("transfers").isArray() || !reply.path("gaps").isArray()) return false;
            var passages = FunctionalDesign.passages(original, locale);
            for (var gap : reply.path("gaps")) {
                if (!gap.path("passage").isIntegralNumber() || !gap.path("question").isString()) continue;
                int number = gap.path("passage").asInt();
                String question = gap.path("question").asString().strip();
                if (number > 0 && number <= passages.size() && offered.contains(passages.get(number - 1))
                        && !question.isEmpty() && question.length() <= 800
                        && design.clarifications().contains(new FunctionalDesign.Clarification(passages.get(number - 1), question))) return true;
            }
            return false;
        } catch (RuntimeException malformed) {
            return false;
        }
    }

    /** READY is durable retry authority; validate its complete bounded packet before planning it again. */
    static List<SourceSpan> packet(AnalysisCheckpointSession.Question question, String original,
            AnalysisLanguage language) {
        String prompt = question.prompt();
        if (original == null || prompt == null || !prompt.startsWith("functional_design_v1: ")
                || !question.nodes().isEmpty() || question.key() == null || !question.key().matches("F[a-f0-9]{63}")) return List.of();
        var expected = AnalysisCheckpointSession.evidenceQuestion("FUNCTIONAL_DESIGN", question.provider(), List.of(), prompt);
        if (!expected.key().equals(question.key()) || !expected.inputHash().equals(question.inputHash())) return List.of();
        int boundary = prompt.indexOf("\nINPUT\n");
        if (boundary < 0) return List.of();
        try {
            var input = JSON.readTree(prompt.substring(boundary + 7));
            var locale = language == AnalysisLanguage.GERMAN ? Locale.GERMAN : Locale.ENGLISH;
            if (!input.isObject() || !input.path("sourceSha256").isString()
                    || !StableIdentityHash.sha256(original).equals(input.path("sourceSha256").asString())
                    || !input.path("language").isString() || !locale.getLanguage().equals(input.path("language").asString())
                    || !input.path("passages").isObject() || input.path("passages").isEmpty() || input.path("passages").size() > 6) return List.of();
            var passages = FunctionalDesign.passages(original, locale);
            var offered = new java.util.TreeMap<Integer, SourceSpan>();
            for (var entry : input.path("passages").properties()) {
                if (!entry.getKey().matches("[1-9][0-9]{0,4}") || !entry.getValue().isString()) return List.of();
                int number = Integer.parseInt(entry.getKey());
                if (number > passages.size() || !passages.get(number - 1).exactText().equals(entry.getValue().asString())) return List.of();
                offered.put(number, passages.get(number - 1));
            }
            return offered.lastKey() - offered.firstKey() + 1 == offered.size() ? List.copyOf(offered.values()) : List.of();
        } catch (RuntimeException malformed) { return List.of(); }
    }
}
