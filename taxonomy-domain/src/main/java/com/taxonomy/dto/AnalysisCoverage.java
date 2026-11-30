package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.*;

/** Own assessment and completeness of descendants are intentionally separate axes. */
public record AnalysisCoverage(Map<String, NodeAssessment> nodes, int assessedNodes,
                               int unknownNodes, int failedOrBlockedNodes) {
    public enum State { RELEVANT, NOT_RELEVANT, UNKNOWN }
    public enum Descendants { COMPLETE, PARTIAL, UNASSESSED }
    static final String CLARIFICATION = "CLARIFICATION:";

    /** A traversal finding before it is projected onto the scored catalogue tree. */
    public record Diagnostic(String reason, QuestionOwner questionOwner) {
        public Diagnostic(String reason) { this(reason, null); }
    }

    public record NodeAssessment(State state, Double score, Double effectiveRelevance,
                                 Descendants descendants, String reason,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) QuestionOwner questionOwner) {
        public NodeAssessment(State state, Number score, Number effectiveRelevance, Descendants descendants, String reason) {
            this(state, score == null ? null : AnalysisPercentages.require(score),
                    effectiveRelevance == null ? null : AnalysisPercentages.require(effectiveRelevance), descendants, reason, null);
        }
        public NodeAssessment(State state, Double score, Double effectiveRelevance, Descendants descendants, String reason) {
            this(state, score, effectiveRelevance, descendants, reason, null);
        }
        public NodeAssessment {
            if (state == null || descendants == null || (reason != null && reason.length() > 4096))
                throw new IllegalArgumentException("Invalid assessment state");
            if ((state == State.UNKNOWN && (score != null || effectiveRelevance != null))
                    || (state == State.RELEVANT && (score == null || score <= 0 || !AnalysisPercentages.valid(score)))
                    || (state == State.NOT_RELEVANT && (score == null || score != 0))
                    || (effectiveRelevance != null && !AnalysisPercentages.valid(effectiveRelevance)))
                throw new IllegalArgumentException("Assessment state and score disagree");
            if (questionOwner != null && (state != State.UNKNOWN || reason == null || !reason.startsWith(CLARIFICATION)))
                throw new IllegalArgumentException("Only a semantic coverage gap has a question owner");
        }
    }
    public AnalysisCoverage {
        if (nodes == null || nodes.size() > 25000 || nodes.entrySet().stream().anyMatch(e ->
                e.getKey() == null || e.getKey().isBlank() || e.getKey().length() > 256 || e.getValue() == null))
            throw new IllegalArgumentException("Invalid assessment coverage");
        int assessed = (int) nodes.values().stream().filter(n -> n.state() != State.UNKNOWN).count();
        int open = (int) nodes.values().stream().filter(n -> unresolved(n.reason())).count();
        if (assessedNodes != assessed || unknownNodes != nodes.size() - assessed || failedOrBlockedNodes != open)
            throw new IllegalArgumentException("Coverage counters do not match node evidence");
        nodes = Collections.unmodifiableMap(new LinkedHashMap<>(nodes));
    }
    private static boolean unresolved(String reason) {
        return reason != null && (reason.startsWith("FAILED:") || reason.startsWith("LEFT_OPEN:")
                || reason.startsWith(CLARIFICATION) || reason.startsWith("BLOCKED_BY:") || reason.startsWith("INTERRUPTED:"));
    }

    public boolean hasOpenEvaluations() { return failedOrBlockedNodes > 0; }

    /** A primary scoring gap that requires its own retry or decision, before downstream relation work. */
    public String assessmentProblem(AnalysisRecoveryView recovery, AnalysisLanguage language) {
        if (!hasOpenEvaluations()) return null;
        for (String prefix : List.of("FAILED:", "LEFT_OPEN:")) {
            var first = nodes.entrySet().stream().filter(e -> e.getValue().state() == State.UNKNOWN
                    && e.getValue().reason() != null && e.getValue().reason().startsWith(prefix))
                    .min(Map.Entry.comparingByKey());
            if (first.isEmpty()) continue;
            String code = first.get().getKey();
            String detail = first.get().getValue().reason().substring(prefix.length());
            if (recovery != null) {
                String key = detail;
                detail = recovery.openQuestions().stream().filter(q -> q.key().equals(key))
                        .map(AnalysisRecoveryView.OpenQuestion::error).filter(Objects::nonNull).findFirst().orElse(detail);
            }
            boolean german = language == AnalysisLanguage.GERMAN;
            String message = german ? "Für " + code + " liegt keine abgeschlossene Bewertung vor."
                    : "The assessment of " + code + " is incomplete.";
            if (detail.contains("PROMPT_BUDGET_EXCEEDED:")) {
                message += german ? " Die Modellanfrage überschreitet die zulässige Eingabegröße. Neben dem Anforderungstext"
                        + " zählen auch die Vorlage, Katalogdaten und das Antwortschema. Verringern Sie die für die Ausgabe"
                        + " reservierte Tokenzahl oder wählen Sie ein Modell mit größerem Kontextfenster. Starten Sie dann die Bewertung erneut."
                        : " The request exceeds the model’s input limit. The template, catalogue data and response schema"
                        + " count towards that limit along with the requirement text. Reduce the number of tokens reserved"
                        + " for output or choose a model with a larger context window, then retry the assessment.";
            } else if (detail.contains("quote must occur verbatim")) {
                message += german ? " Das vom Modell angegebene Belegzitat fehlt im ursprünglichen Anforderungstext."
                        : " The model's supporting quotation does not occur in the original requirement.";
            } else if (detail.contains("endpoint returned a server error")) {
                message += german ? " Der Modellserver meldete bei dieser Bewertung einen Fehler."
                        : " The model server returned an error for this assessment.";
            }
            if (nodes.values().stream().anyMatch(n -> ("BLOCKED_BY:" + code).equals(n.reason()))) {
                message += german ? " Davon abhängige Katalogelemente bleiben unbewertet."
                        : " Dependent catalogue elements remain unassessed.";
            }
            return message;
        }
        return null;
    }

    public static AnalysisCoverage derive(List<TaxonomyNodeDto> tree, Map<String, ? extends Number> raw,
                                         Map<String, ? extends Number> effective, Map<String, String> failed) {
        return derive(tree, raw, effective, failed, null);
    }

    /** A stopped traversal also leaves questions it never reached open, independently of provider failures. */
    public static AnalysisCoverage derive(List<TaxonomyNodeDto> tree, Map<String, ? extends Number> raw,
                                         Map<String, ? extends Number> effective, Map<String, String> failed,
                                         String interruption) {
        var diagnostics = new HashMap<String, Diagnostic>();
        failed.forEach((code, reason) -> diagnostics.put(code, new Diagnostic(reason)));
        return deriveWithDiagnostics(tree, raw, effective, diagnostics, interruption);
    }

    public static AnalysisCoverage deriveWithDiagnostics(List<TaxonomyNodeDto> tree, Map<String, ? extends Number> raw,
            Map<String, ? extends Number> effective, Map<String, Diagnostic> failed, String interruption) {
        if (interruption != null && !interruption.startsWith("INTERRUPTED:"))
            throw new IllegalArgumentException("An unfinished traversal requires an explicit interruption reason");
        Map<String, NodeAssessment> nodes = new TreeMap<>();
        var acceptedRaw = AnalysisScoreSemantics.normalizeScores(raw);
        var acceptedEffective = AnalysisScoreSemantics.normalizeScores(effective);
        for (TaxonomyNodeDto root : tree) visit(root, acceptedRaw, acceptedEffective, failed, null, false, interruption, nodes);
        int assessed = (int) nodes.values().stream().filter(n -> n.state() != State.UNKNOWN).count();
        int blocked = (int) nodes.values().stream().filter(n -> unresolved(n.reason())).count();
        return new AnalysisCoverage(nodes, assessed, nodes.size() - assessed, blocked);
    }
    private record Visited(boolean complete, boolean anyAssessed) { }
    private static Visited visit(TaxonomyNodeDto node, Map<String, Double> raw,
                                 Map<String, Double> effective, Map<String, Diagnostic> failed,
                                 String blockedBy, boolean pruned, String interruption, Map<String, NodeAssessment> out) {
        String code = node.getCode();
        if (out.containsKey(code)) throw new IllegalArgumentException("Duplicate catalogue node " + code);
        Double value = raw.get(code);
        Diagnostic diagnostic = failed.get(code);
        String ownFailure = diagnostic == null ? null : diagnostic.reason();
        String reason = value != null ? null : ownFailure != null ? ownFailure
                : blockedBy != null ? "BLOCKED_BY:" + blockedBy
                : pruned ? "NOT_VISITED_PARENT_EXCLUDED"
                : interruption != null ? interruption : "NOT_EVALUATED";
        State state = value == null ? State.UNKNOWN : value > 0 ? State.RELEVANT : State.NOT_RELEVANT;
        QuestionOwner owner = value == null && diagnostic != null ? diagnostic.questionOwner() : null;
        boolean allChildren = true, anyChildren = false;
        out.put(code, new NodeAssessment(state, value, effective.get(code), Descendants.UNASSESSED, reason, owner));
        for (TaxonomyNodeDto child : node.getChildren() == null ? List.<TaxonomyNodeDto>of() : node.getChildren()) {
            var visit = visit(child, raw, effective, failed,
                    ownFailure != null || (reason != null && reason.startsWith("INTERRUPTED:")) ? code : blockedBy,
                    pruned || (value != null && value == 0), interruption, out);
            allChildren &= visit.complete(); anyChildren |= visit.anyAssessed();
        }
        Descendants descendants = allChildren ? Descendants.COMPLETE
                : anyChildren ? Descendants.PARTIAL : Descendants.UNASSESSED;
        out.put(code, new NodeAssessment(state, value, effective.get(code), descendants, reason, owner));
        return new Visited((value != null || pruned) && ownFailure == null && blockedBy == null && allChildren,
                value != null || anyChildren);
    }
}
