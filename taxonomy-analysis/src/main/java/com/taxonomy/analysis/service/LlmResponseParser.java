package com.taxonomy.analysis.service;

import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.StreamReadFeature;
import com.taxonomy.analysis.assessment.ChildAssessmentContract;
import com.taxonomy.analysis.assessment.RequirementAssessmentContract;
import com.taxonomy.dto.RequirementNodeAssessment;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.DeserializationFeature;
import java.math.BigDecimal;
import com.taxonomy.dto.TaxonomyDiscrepancy;
import com.taxonomy.dto.RootAssessment;
import com.taxonomy.dto.QuestionOwner;
import com.taxonomy.catalog.model.TaxonomyNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.BiFunction;

/**
 * Parses LLM API responses (Gemini and OpenAI-compatible) and extracts structured
 * score/reason data. Also provides decimal-preserving score normalization.
 *
 * <p>This class is stateless and does not depend on Spring — it can be unit-tested
 * without a running application context.</p>
 */
public class LlmResponseParser {

    private static final Logger log = LoggerFactory.getLogger(LlmResponseParser.class);

    private static final Set<String> SCORE_FIELDS = Set.of("score", "reason", "assessments");
    private static final Set<String> ROOT_FIELDS = Set.of("status", "score", "reason", "question");

    private final ObjectMapper objectMapper;

    public LlmResponseParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    // ── Response text extraction ──────────────────────────────────────────────

    /**
     * Extracts the raw LLM text from a Gemini API JSON response body, or {@code null}.
     */
    public String extractGeminiText(String responseBody) {
        try {
            Map<String, Object> responseMap = objectMapper.readValue(responseBody,
                    new TypeReference<>() {});
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> candidates =
                    (List<Map<String, Object>>) responseMap.get("candidates");
            if (candidates == null || candidates.isEmpty()) return null;
            @SuppressWarnings("unchecked")
            Map<String, Object> content =
                    (Map<String, Object>) candidates.get(0).get("content");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> parts =
                    (List<Map<String, Object>>) content.get("parts");
            if (parts == null || parts.isEmpty()) return null;
            return (String) parts.get(0).get("text");
        } catch (Exception e) {
            log.debug("Failed to extract text from Gemini response", e);
            return null;
        }
    }

    /**
     * Extracts the raw LLM text from an OpenAI-compatible API JSON response body, or {@code null}.
     */
    public String extractOpenAiText(String responseBody) {
        try {
            Map<String, Object> responseMap = objectMapper.readValue(responseBody,
                    new TypeReference<>() {});
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> choices =
                    (List<Map<String, Object>>) responseMap.get("choices");
            if (choices == null || choices.isEmpty()) return null;
            @SuppressWarnings("unchecked")
            Map<String, Object> message =
                    (Map<String, Object>) choices.get(0).get("message");
            String text = message == null ? null : (String) message.get("content");
            Object finishReason = choices.get(0).get("finish_reason");
            if (finishReason != null && !"stop".equals(finishReason)
                    && !"".equals(finishReason)) {
                throw new LlmIncompleteResponseException(text,
                        finishReason instanceof String reason ? reason : "incomplete");
            }
            return text;
        } catch (LlmIncompleteResponseException incomplete) {
            throw incomplete;
        } catch (Exception e) {
            log.debug("Failed to extract text from OpenAI-compatible response", e);
            return null;
        }
    }

    // ── Score parsing ─────────────────────────────────────────────────────────

    /**
     * Parses a Gemini response body into scores, falling back to zero scores on failure.
     */
    public Map<String, Double> parseGeminiResponse(String responseBody,
                                                     List<TaxonomyNode> nodes, double parentScore) {
        String text = extractGeminiText(responseBody);
        if (text == null) {
            log.error("Failed to parse Gemini response: {}", responseBody);
            return zeroScores(nodes);
        }
        try {
            return parseScoreParseResult(text, nodes, parentScore).scores();
        } catch (Exception e) {
            log.error("Failed to parse scores from Gemini response: {}", responseBody, e);
            return zeroScores(nodes);
        }
    }

    /**
     * Parses an OpenAI-compatible response body into scores, falling back to zero scores on failure.
     */
    public Map<String, Double> parseOpenAiResponse(String responseBody,
                                                     List<TaxonomyNode> nodes, double parentScore) {
        String text = extractOpenAiText(responseBody);
        if (text == null) {
            log.error("Failed to parse OpenAI-compatible response: {}", responseBody);
            return zeroScores(nodes);
        }
        try {
            return parseScoreParseResult(text, nodes, parentScore).scores();
        } catch (Exception e) {
            log.error("Failed to parse scores from OpenAI-compatible response: {}", responseBody, e);
            return zeroScores(nodes);
        }
    }

    /**
     * Parses both scores and reasons from LLM response text.
     * Supports two formats (backward-compatible):
     * <ul>
     *   <li>Old format: {@code {"C1": 80, "C2": 0}} — numeric percentage values, no reasons</li>
     *   <li>New format: {@code {"C1": {"score": 80, "reason": "..."}, "C2": {"score": 0, "reason": "..."}}}
     * </ul>
     * <p>All offered IDs require explicit valid scores. Missing, foreign or malformed
     * decisions invalidate the batch before normalization; absence is not negative evidence.
     * <p>The LLM is asked to distribute exactly {@code parentScore} across child categories.
     * If the raw sum already matches, scores are passed through without normalization.
     * If the raw sum differs, scores are normalized as a fallback.
     * If the raw sum <em>exceeds</em> the parent score, a {@link TaxonomyDiscrepancy} is
     * recorded — this signals that the LLM considers the children collectively more relevant
     * than the parent budget allows, which is a useful taxonomy inconsistency indicator.
     */
    public LlmService.ScoreParseResult parseScoreParseResult(String text,
                                                              List<TaxonomyNode> nodes,
                                                              double parentScore) throws Exception {
        return parseScoreParseResult(text, nodes, parentScore, ScoreAssessmentKind.CHILD_BUDGET);
    }

    public LlmService.ScoreParseResult parseScoreParseResult(String text,
                                                              List<TaxonomyNode> nodes,
                                                              double parentScore,
                                                              ScoreAssessmentKind kind) throws Exception {
        return parseScoreParseResult(text, nodes, parentScore, kind, null);
    }

    public LlmService.ScoreParseResult parseScoreParseResult(String text, List<TaxonomyNode> nodes,
            double parentScore, ScoreAssessmentKind kind, String originalRequirement) throws Exception {
        Objects.requireNonNull(kind);
        com.taxonomy.dto.AnalysisPercentages.require(parentScore);
        if (kind == ScoreAssessmentKind.ROOT_RELEVANCE && (nodes.size() != 1
                || !nodes.getFirst().getCode().equals(nodes.getFirst().getTaxonomyRoot()))) {
            throw new IllegalArgumentException("Independent root relevance requires one taxonomy root");
        }
        Map<String, Object> raw = parseChildAssessment(text,
                nodes.stream().map(TaxonomyNode::getCode).toList(), (code, value) -> value);

        if (kind == ScoreAssessmentKind.ROOT_RELEVANCE) {
            String code = nodes.getFirst().getCode();
            Object value = raw.get(code);
            if (value instanceof Map<?, ?> object && object.containsKey("status"))
                return typedRootAssessment(code, object, originalRequirement);
        }

        Map<String, Double> scores = new LinkedHashMap<>();
        Map<String, String> reasons = new LinkedHashMap<>();
        Map<String, List<RequirementNodeAssessment>> assessments = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String code = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Map<?, ?> object)
                readNodeAssessments(code, object, originalRequirement, assessments);
            Object scoreValue = value instanceof Map<?, ?> object ? object.get("score") : value;
            if (!(scoreValue instanceof Number number)) {
                throw new IllegalArgumentException("Category response for " + code
                        + " requires an explicit finite numeric percentage between 0 and 100");
            }
            final double score;
            try {
                // Validate the original decimal token before conversion to JSON numeric storage.
                score = com.taxonomy.dto.AnalysisPercentages.require(number);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("Category response for " + code
                        + " requires a finite numeric percentage between 0 and 100 (decimals allowed)", invalid);
            }
            if (score < 0 || score > 100) {
                throw new IllegalArgumentException("Category response for " + code
                        + " requires an explicit finite numeric percentage between 0 and 100");
            }
            scores.put(code, score);
            if (value instanceof Map<?, ?> object && object.get("reason") instanceof String reason
                    && !reason.isBlank()) {
                reasons.put(code, reason);
            }
        }

        if (kind == ScoreAssessmentKind.ROOT_RELEVANCE) {
            return new LlmService.ScoreParseResult(scores, reasons, null, Map.of(), assessments);
        }

        BigDecimal decimalSum = scores.values().stream().map(BigDecimal::valueOf)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        double rawSum = decimalSum.doubleValue();

        // Detect discrepancy: raw child sum exceeds parent budget
        TaxonomyDiscrepancy discrepancy = null;
        if (decimalSum.compareTo(BigDecimal.valueOf(parentScore)) > 0) {
            String parentCode = deriveParentCode(nodes);
            discrepancy = new TaxonomyDiscrepancy(parentCode, parentScore, rawSum);
            log.warn("Discrepancy detected: children of '{}' sum to {} but parent score is {}",
                    parentCode, rawSum, parentScore);
        }

        // Only normalize if sum doesn't match parent (fallback); trust the LLM otherwise
        Map<String, Double> finalScores;
        if (decimalSum.compareTo(BigDecimal.valueOf(parentScore)) == 0) {
            finalScores = scores;
        } else {
            finalScores = normalizeToParent(scores, parentScore);
        }

        log.info("LLM Scores parsed (target {}, raw sum {}): {}", parentScore, rawSum, finalScores);
        return new LlmService.ScoreParseResult(finalScores, reasons, discrepancy, Map.of(), assessments);
    }

    private LlmService.ScoreParseResult typedRootAssessment(String code, Map<?, ?> object, String originalRequirement) {
        var fields = new HashSet<>(object.keySet());
        fields.remove("assessments");
        boolean hasOwner = fields.remove("questionOwner");
        if (!fields.equals(ROOT_FIELDS)
                || !(object.get("status") instanceof String status)
                || !(object.get("reason") instanceof String reason)
                || !(object.get("question") instanceof String question))
            throw new IllegalArgumentException("A typed root assessment requires status, score, reason and question");
        Object value = object.get("score");
        if (value != null && !(value instanceof Number))
            throw new IllegalArgumentException("A root assessment score must be a JSON number or null when unresolved");
        Double score = value == null ? null : com.taxonomy.dto.AnalysisPercentages.require((Number) value);
        var decision = RootAssessment.Status.valueOf(status);
        var owner = hasOwner ? QuestionOwner.fromWire(object.get("questionOwner"), decision == RootAssessment.Status.UNRESOLVED) : null;
        var assessment = new RootAssessment(decision, score, reason, question, owner);
        var nodeAssessments = RequirementAssessmentContract.decode(object, originalRequirement);
        return new LlmService.ScoreParseResult(assessment.unresolved() ? Map.of() : Map.of(code, score),
                Map.of(code, assessment.reason()), null, Map.of(code, assessment), Map.of(code, nodeAssessments));
    }

    /**
     * Parses independent concrete-product suitability scores. Unlike hierarchical category
     * scoring, values are never normalized to the parent score. The response must contain
     * exactly the requested product codes; scores below {@code minimumScore} are retained as
     * explicit zeroes so downstream selection and coverage-gap detection use one contract.
     */
    public LlmService.ScoreParseResult parseIndependentScoreParseResult(
            String text, List<TaxonomyNode> nodes, int minimumScore) throws Exception {
        return parseIndependentScoreParseResult(text, nodes, minimumScore, null);
    }

    public LlmService.ScoreParseResult parseIndependentScoreParseResult(
            String text, List<TaxonomyNode> nodes, int minimumScore, String originalRequirement) throws Exception {
        Map<String, Object> raw = parseChildAssessment(text,
                nodes.stream().map(TaxonomyNode::getCode).toList(), (code, value) -> value);

        int threshold = Math.max(0, Math.min(100, minimumScore));
        Map<String, Double> scores = new LinkedHashMap<>();
        Map<String, String> reasons = new LinkedHashMap<>();
        Map<String, List<RequirementNodeAssessment>> assessments = new LinkedHashMap<>();
        for (TaxonomyNode node : nodes) {
            Object value = raw.get(node.getCode());
            if (!(value instanceof Map<?, ?> object)) {
                throw new IllegalArgumentException(
                        "Independent product response for " + node.getCode()
                                + " must be an object containing score and reason");
            }
            readNodeAssessments(node.getCode(), object, originalRequirement, assessments);
            Object scoreValue = object.get("score");
            if (!(scoreValue instanceof Number number)) {
                throw new IllegalArgumentException(
                        "Independent product response for " + node.getCode()
                                + " has no numeric score");
            }
            Object reasonValue = object.get("reason");
            if (!(reasonValue instanceof String reason) || reason.isBlank()) {
                throw new IllegalArgumentException(
                        "Independent product response for " + node.getCode()
                                + " has no non-blank reason");
            }
            final double score;
            try {
                score = com.taxonomy.dto.AnalysisPercentages.require(number);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("Independent product response for " + node.getCode()
                        + " requires a finite numeric percentage between 0 and 100 (decimals allowed)", invalid);
            }
            if (score < 0 || score > 100) {
                throw new IllegalArgumentException("Independent product response for " + node.getCode()
                        + " requires an explicit finite numeric percentage between 0 and 100");
            }
            scores.put(node.getCode(), score >= threshold ? score : 0);
            reasons.put(node.getCode(), reason);
        }
        log.info("Independent product scores parsed (threshold {}): {}", threshold, scores);
        return new LlmService.ScoreParseResult(scores, reasons, null, Map.of(), assessments);
    }

    private static void readNodeAssessments(String code, Map<?, ?> node, String originalRequirement,
            Map<String, List<RequirementNodeAssessment>> assessments) {
        if (!SCORE_FIELDS.containsAll(node.keySet()))
            throw new IllegalArgumentException("Unsupported field in node response for " + code);
        var values = RequirementAssessmentContract.decode(node, originalRequirement);
        if (!values.isEmpty()) assessments.put(code, values);
    }

    // ── Score normalization ───────────────────────────────────────────────────

    /**
     * Normalizes a set of scores proportionally so that their sum equals {@code target}.
     * Retains fractional percentages; explicit zero weights remain zero.
     */
    public Map<String, Double> normalizeToParent(Map<String, ? extends Number> scores, double target) {
        return com.taxonomy.dto.AnalysisPercentages.normalize(scores, target);
    }

    /**
     * Normalizes a set of scores proportionally so that their sum equals 100.
     */
    public Map<String, Double> normalizeToHundred(Map<String, ? extends Number> scores) {
        return normalizeToParent(scores, 100);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Shared structured child evaluation boundary. The policy interprets values; the
     * common contract rejects missing/unknown IDs before any child is interpreted.
     * This is used by category relevance, independent product suitability and relation
     * assessment. Each caller retains its own semantics after complete identity validation.
     */
    public <T> Map<String, T> parseChildAssessment(String text, List<String> candidateIds,
                                                 BiFunction<String, Object, T> policy) {
        return ChildAssessmentContract.decode(candidateIds, readScoreObject(text), policy);
    }

    private Map<String, Object> readScoreObject(String text) {
        String jsonText = extractJson(text);
        if (!jsonText.startsWith("{")) {
            throw new IllegalArgumentException("Expected a JSON object for a child assessment, but the LLM "
                    + "returned empty or non-JSON text. Inspect the raw response in the LLM communication log.");
        }
        var reader = objectMapper.readerFor(new TypeReference<Map<String, Object>>() {})
                .with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        try {
            return reader.readValue(jsonText);
        } catch (StreamReadException malformed) {
            String completed = completeOuterObject(jsonText);
            if (completed != null) {
                try {
                    Map<String, Object> recovered = reader.readValue(completed);
                    log.warn("Completed a missing outer JSON object delimiter in an LLM assessment; "
                            + "raw response and candidate/value validation are unchanged");
                    return recovered;
                } catch (StreamReadException stillMalformed) {
                    // Keep the original diagnostic. Never complete values or nested containers.
                }
            }
            var location = malformed.getLocation();
            String position = location != null && location.getLineNr() > 0 && location.getColumnNr() > 0
                    ? " at line " + location.getLineNr() + ", column " + location.getColumnNr()
                            + " of the extracted JSON"
                    : " (position unavailable)";
            throw new IllegalArgumentException("Invalid JSON in LLM response" + position
                    + ". The response could not be evaluated. Inspect the raw response in the LLM communication log.",
                    malformed);
        }
    }

    /**
     * Only the outer envelope may be completed, after an already closed child object.
     * The same strict reader must accept the entire result with exactly one added brace;
     * the caller still validates every expected child and value. A bare number, unfinished
     * reason, missing child delimiter or trailing comma is never guessed. A final standalone
     * Markdown fence is presentation, while the original response remains untouched.
     */
    private static String completeOuterObject(String jsonText) {
        String candidate = jsonText.stripTrailing();
        int lastLine = candidate.lastIndexOf('\n');
        if (lastLine >= 0 && candidate.substring(lastLine + 1).strip().equals("```")) {
            candidate = candidate.substring(0, lastLine).stripTrailing();
        }
        return candidate.endsWith("}") ? candidate + "}" : null;
    }

    /**
     * Locates the first outer JSON container in plain text or a Markdown code block.
     * Complete bracketed prose such as {@code [IP]} is skipped when it is not JSON.
     * Actual arrays remain arrays so the score parser rejects a non-object root.
     * Respect strings and escapes: brackets and code fences inside a reason are
     * data, not delimiters. An incomplete outer container is returned intact for
     * rejection, never replaced by a seemingly valid inner object.
     */
    public String extractJson(String text) {
        String stripped = text == null ? "" : text.trim();
        int start = -1;
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int i = 0; i < stripped.length(); i++) {
            char character = stripped.charAt(i);
            if (start < 0) {
                if (character != '{' && character != '[') continue;
                start = i;
            }
            if (quoted) {
                if (escaped) escaped = false;
                else if (character == '\\') escaped = true;
                else if (character == '"') quoted = false;
            } else if (character == '"') {
                quoted = true;
            } else if (character == '{' || character == '[') {
                depth++;
            } else if ((character == '}' || character == ']') && --depth == 0) {
                String candidate = stripped.substring(start, i + 1);
                if (stripped.charAt(start) == '[') {
                    try {
                        objectMapper.readTree(candidate);
                    } catch (StreamReadException notJson) {
                        // Skip the whole prose span, never salvage an object inside it.
                        // Other failures, including configured read limits, must propagate.
                        start = -1;
                        continue;
                    }
                }
                return candidate;
            }
        }
        return start < 0 ? stripped : stripped.substring(start);
    }

    /**
     * Returns a map of zero scores for all given nodes.
     */
    public Map<String, Double> zeroScores(List<TaxonomyNode> nodes) {
        Map<String, Double> zeros = new HashMap<>();
        for (TaxonomyNode n : nodes) zeros.put(n.getCode(), 0d);
        return zeros;
    }

    /**
     * Derives the parent code from a batch of sibling nodes.
     */
    String deriveParentCode(List<TaxonomyNode> nodes) {
        if (nodes.isEmpty()) return "unknown";
        String parentCode = nodes.get(0).getParentCode();
        if (parentCode != null && !parentCode.isBlank()) return parentCode;
        String root = nodes.get(0).getTaxonomyRoot();
        return root != null ? root : "unknown";
    }
}
