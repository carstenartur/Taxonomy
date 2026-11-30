package com.taxonomy.analysis.reformulation;

import com.taxonomy.analysis.service.LlmCompletionOptions;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.reformulation.*;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

import static com.taxonomy.analysis.reformulation.ReformulationCompletion.object;

/** A single fresh source-only section has no peers to reconcile. Review model additions
 * against the original and retain unanswered questions for their responsible human. */
final class CompactSourceReview {
    private static final String DEFAULT_PROMPT = ReconcilePromptBuilder.template();
    private static final String V3_PROMPT = PromptTemplateService.shippedTemplate(ReconcilePromptBuilder.V3_TEMPLATE_CODE);
    private final ReconciliationInput input;
    private final ObjectMapper json;
    private final Map<String, List<String>> statementRefs = new LinkedHashMap<>();
    private final Map<String, String> records = new LinkedHashMap<>();

    CompactSourceReview(ReconciliationInput input, ObjectMapper json) {
        this.input = input;
        this.json = json;
        for (var statement : input.statements()) {
            if (statement.provenance() == Statement.Provenance.ORIGINAL) continue;
            records.put(statement.id(), statement.wording());
            statementRefs.put(statement.id(), List.of(statement.id()));
        }
        for (var question : input.questions()) {
            records.put(question.id(), question.wording());
            statementRefs.put(question.id(), question.affectedStatementIds());
        }
    }

    static boolean applies(ReconciliationInput in) {
        var b = in.baseline();
        String defaultPrompt = ReconcilePromptBuilder.PROMPT_VERSION.equals(b.frozenContext().get("reconcilePromptVersion"))
                ? DEFAULT_PROMPT : V3_PROMPT;
        if (!ReformulationCompletion.VERSION.equals(b.frozenContext().get("reformulationCompletionVersion"))
                || !CompactSourceReformulation.usesDefaultTemplate(b) || !defaultPrompt.equals(b.frozenContext().get("reconcilePrompt"))
                || b.frozenContext().containsKey("inheritedDecisionContext") || b.frozenContext().containsKey("adoptedLineage")
                || b.originalText().length() > CompactSourceReformulation.MAX_SOURCE || in.round() != 1
                || in.sections().size() != 1 || !in.sections().getFirst().children().isEmpty()
                || !in.boundaryEdges().isEmpty() || !in.sharedInformation().isEmpty() || !in.answers().isEmpty()
                || in.globalConstraintIds().size() != 1 || in.statements().size() > 3 || in.questions().size() > 2) return false;
        String sourceId = in.globalConstraintIds().getFirst();
        var source = in.statements().stream().filter(s -> sourceId.equals(s.id())).findFirst().orElse(null);
        if (source == null || source.provenance() != Statement.Provenance.ORIGINAL || source.editingOrigin() != Statement.EditingOrigin.SOURCE
                || !source.wording().equals(b.originalText()) || source.sourceSpans().size() != 1
                || !source.sourceSpans().getFirst().exactText().equals(b.originalText())
                || !source.sourceSpans().getFirst().matches(b.originalText())) return false;
        if (in.statements().size() == 1 && in.questions().isEmpty()) return false;
        for (var s : in.statements()) {
            if (!"UNREVIEWED".equals(s.reviewState()) || !s.questionDependencies().isEmpty()
                    || !s.architectureLinks().isEmpty() || s.conditionalValidity() != null) return false;
            if (!s.id().equals(sourceId) && (s.provenance() != Statement.Provenance.MODEL_ADDITION
                    || s.editingOrigin() != Statement.EditingOrigin.MODEL || !s.sourceSpans().isEmpty())) return false;
        }
        return in.questions().stream().allMatch(q -> q.state() == DecisionQuestion.State.OPEN
                && "clarification".equals(q.key().dimension()) && q.key().scope().equals(in.sections().getFirst().id())
                && q.answerSchema().kind() == DecisionQuestion.AnswerSchema.Kind.TEXT && q.prerequisites().isEmpty()
                && q.sourceResolutions().isEmpty() && q.affectedStatementIds().equals(List.of(sourceId)));
    }

    String prompt(String error) {
        boolean german = "de".equals(input.baseline().language());
        String instruction = german
                ? "Prüfen Sie die offenen Fragen und ungeprüften Ergänzungen anhand des Originalauftrags. "
                + "Nennen Sie höchstens zwei konkrete Punkte, die die Fachseite prüfen sollte. "
                + "Achten Sie insbesondere auf angenommene Zuständigkeiten, Zeitvorgaben oder Fragen, deren Antwort bereits im Original steht. "
                + "Wählen Sie den zu prüfenden Eintrag anhand seiner ID. Liegt kein solcher Punkt vor, liefern Sie eine leere Liste. "
                + "Es gibt keine menschlichen Antworten und keine zweite Quelle. Aussagen im Entwurf sind keine Belege. "
                + "Antworten Sie in deutscher Sprache gemäß dem JSON-Schema."
                : "Review the open questions and unconfirmed additions against the original requirement. Identify up to two "
                + "concrete issues for the business owner, especially assumed responsibilities, timing or questions already answered "
                + "by the original. Select the record to review by its ID. Return an empty list if none. There are no human "
                + "answers or additional sources. Draft statements are not evidence. Respond in English using the JSON schema.";
        if (ReconcilePromptBuilder.PROMPT_VERSION.equals(input.baseline().frozenContext().get("reconcilePromptVersion"))) {
            instruction += CompactSourceReformulation.responsibilityGuidance(german) + (german
                    ? " Markieren Sie eine Frage zu einer delegierten Entscheidung anhand ihrer ID zur Architekturprüfung."
                    : " Flag a question about a delegated decision by its ID for architecture review.");
        }
        return instruction + input.baseline().frozenContext().getOrDefault("analysisLanguageContract", "")
                + "\nDATA\n" + json.writeValueAsString(Map.of("original", input.baseline().originalText(), "records", records))
                + (error == null ? "" : "\nVALIDATION_ERRORS: " + json.writeValueAsString(error));
    }

    LlmCompletionOptions options(int cap) {
        var item = object(p -> {
            p.put("recordId", Map.of("type", "string", "enum", List.copyOf(records.keySet())));
            p.put("observation", Map.of("type", "string", "minLength", 1, "maxLength", 240));
        });
        return new LlmCompletionOptions("reformulation_short_review_v1", object(p ->
                p.put("reviewNotes", Map.of("type", "array", "maxItems", 2, "items", item))), Math.min(cap, 512));
    }

    ReconciliationResult parse(String raw) {
        try {
            var document = json.reader().with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(raw);
            var notes = document.path("reviewNotes");
            if (!document.isObject() || document.size() != 1 || !notes.isArray() || notes.size() > 2)
                throw new IllegalArgumentException("Expected up to two reviewNotes");
            var findings = new LinkedHashSet<ValidationReport.Finding>();
            for (var note : notes) {
                var record = note.path("recordId");
                var observation = note.path("observation");
                if (!note.isObject() || note.size() != 2 || !record.isString() || !records.containsKey(record.asString())
                        || !observation.isString() || observation.asString().isBlank()
                        || observation.asString().codePointCount(0, observation.asString().length()) > 240)
                    throw new IllegalArgumentException("Expected a supplied recordId and short observation");
                String message = observation.asString();
                if (ReconcilePromptBuilder.PROMPT_VERSION.equals(input.baseline().frozenContext().get("reconcilePromptVersion")))
                    message = "[" + record.asString() + "] " + message;
                findings.add(new ValidationReport.Finding(ValidationReport.Kind.SEMANTIC_REVIEW, "MODEL_DRAFT_REVIEW",
                        message, statementRefs.get(record.asString()), List.of()));
            }
            return new ReconciliationResult(List.of(), Map.of(), List.copyOf(findings));
        } catch (IllegalArgumentException invalid) { throw invalid; }
        catch (RuntimeException invalid) { throw new IllegalArgumentException("Invalid review JSON", invalid); }
    }
}
