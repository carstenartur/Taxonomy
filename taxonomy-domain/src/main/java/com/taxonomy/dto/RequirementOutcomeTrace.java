package com.taxonomy.dto;

import com.taxonomy.identity.StableIdentityHash;

import java.text.BreakIterator;
import java.util.*;
import java.util.regex.Pattern;

/** Read-only summary of the model evidence admitted to one frozen register. All indices are zero-based. */
public record RequirementOutcomeTrace(int version, String sourceSha256, List<Outcome> outcomes, List<SourceDecision> sourceDecisions) {
    public enum State { CONNECTED, BRANCH_CONSISTENT, COMPATIBILITY_OPEN, CONFLICT, PARTIAL }
    public record Outcome(String id, String goal, String actor, String object, State state, List<Step> selectedPath,
                          List<Step> additionalSteps) {}
    public record Step(String id, int witnessIndex, Integer passageIndex, FunctionalFlowReview.Step transfer,
                       RelationSearchModel.Handoff.Branch guard) {}
    public record SourceDecision(int start, int end, String quote) {}
    private record Scope(String goal, String actor, String object) {}
    private static final Pattern EXPLICITLY_OPEN = Pattern.compile(
            "(?iu)\\b(?:ist (?:noch )?offen|bleibt (?:noch )?offen|steht (?:noch )?aus|remains? (?:open|undecided)|is (?:still )?undecided)[.!]?$");

    private static final Pattern OPEN_PROCUREMENT_LIMIT = Pattern.compile(
            "(?iU)(?:(?:die |eine? )?(?:(?:örtlich|lokal|geltend)(?:e|en) )?(?:wertgrenzen?|vergabeschwellen?) "
            + "(?:ist|sind|bleibt|bleiben) (?:noch )?(?:offen|ungeklärt|nicht festgelegt)"
            + "|(?:the )?(?:local |applicable )?(?:procurement thresholds?|approval limits?) "
            + "(?:is|are|remain|remains) (?:still )?(?:open|undecided|unspecified|undetermined))[.!]?");

    private static final Pattern DECISION_SUBJECT = Pattern.compile(
            "(?iU)\\b(?:zustellweg|übermittlungsweg|kommunikationsweg|(?:kommunikations|übermittlungs|"
            + "übertragungs|informations|daten|benachrichtigungs|zustell|versand|melde|veröffentlichungs)kanal|"
            + "entscheidung|festlegung|"
            + "priorisierung|auswahl|frage|zuständigkeit|versandart|delivery (?:method|channel)|"
            + "decision|choice|question|responsibility|priority)\\b");

    // An indirect question names a method even when its subject contains no word such as "channel".
    // Require an explicit deferral; the original passage remains available to catalogue search.
    private static final String OPEN_DE = "(?:noch\\s+)?(?:offen|ungeklärt|unentschieden|nicht\\s+(?:entschieden|festgelegt))";
    private static final String OPEN_EN = "(?:still\\s+)?(?:undecided|unresolved|unspecified|unclear|an\\s+open\\s+question)";
    private static final Pattern METHOD_THEN_DECISION = Pattern.compile(
            "(?iU)(?:wie\\s+[^\\s,;.!?]++\\s+[^,;.!?]++,\\s*(?:ist|bleibt)\\s+" + OPEN_DE
            + "|how\\s+[^,;.!?]+\\s(?:is|remains)\\s+" + OPEN_EN + ")[.!]?");
    private static final Pattern DECISION_THEN_METHOD = Pattern.compile(
            "(?iU)\\b(?:(?:ist|bleibt)\\s+" + OPEN_DE + "|^" + OPEN_DE + "\\s+(?:ist|bleibt)"
            + "|(?:hat|haben)\\s+(?:noch\\s+)?nicht\\s+(?:entschieden|festgelegt)|steht\\s+(?:noch\\s+)?nicht\\s+fest),\\s*wie\\s+[^,;:.!?]++[.!]?$"
            + "|\\b(?:(?:has|have)\\s+yet\\s+to\\s+(?:decide|determine|specify)|(?:has|have)\\s+not\\s+(?:yet\\s+)?(?:decided|determined|specified)"
            + "|(?:is|remains)\\s+" + OPEN_EN + ")\\s+how\\s+[^,;:.!?]++[.!]?$");
    private static final Pattern EXCLAMATIVE_HOW = Pattern.compile("(?iU)^how\\s+[\\p{L}-]++\\s+that\\b");

    static RequirementOutcomeTrace from(RequirementEvidenceRegister register) {
        var groups = new LinkedHashMap<Scope, List<Integer>>();
        for (int i = 0; i < register.witnesses().size(); i++) {
            var h = register.witnesses().get(i).confirmedHandoff();
            if (h != null) groups.computeIfAbsent(new Scope(h.goalQuote(), h.actorQuote(), h.objectQuote()), key -> new ArrayList<>()).add(i);
        }

        var outcomes = new ArrayList<Outcome>();
        groups.forEach((scope, indices) -> {
            var witnesses = indices.stream().map(register.witnesses()::get).toList();
            var review = FunctionalFlowReview.reviewWitnesses(witnesses);
            var state = !review.connectedPath().isEmpty() ? State.CONNECTED : review.conditionReview() == null
                    ? State.PARTIAL : State.valueOf(review.conditionReview().state().name());
            var route = state == State.CONNECTED ? review.connectedPath()
                    : state == State.BRANCH_CONSISTENT ? review.conditionalPath() : List.<Integer>of();
            var included = Set.copyOf(route);
            var outcomeId = identity("outcome-v1", register.sourceSha256(), scope.goal(), scope.actor(), scope.object());
            var steps = new ArrayList<Step>();
            var additional = new ArrayList<Step>();
            for (int i = 0; i < indices.size(); i++) {
                var w = witnesses.get(i);
                var h = w.confirmedHandoff();
                var guard = h.branch();
                var transfer = review.steps().get(i);
                var id = identity("outcome-step-v1", outcomeId, transfer.sourceId(), transfer.targetId(), w.nodeCode(),
                        w.direction().name(), w.relationType(), h.position().name(), h.inputState(), h.outputState(),
                        w.condition(), guard == null ? "" : guard.propositionQuote(), guard == null ? "" : guard.holds().toString(),
                        guard == null ? "" : guard.conditionQuote(), w.quote());
                var step = new Step(id, indices.get(i), w.location().passage(), transfer, guard);
                steps.add(step);
                if (!included.contains(i)) additional.add(step);
            }
            outcomes.add(new Outcome(outcomeId, scope.goal(), scope.actor(), scope.object(), state,
                    route.stream().map(steps::get).toList(), List.copyOf(additional)));
        });
        return new RequirementOutcomeTrace(1, register.sourceSha256(), List.copyOf(outcomes), sourceDecisions(register));
    }

    private static String identity(String... fields) {
        StringBuilder framed = new StringBuilder();
        for (String field : fields) framed.append(field.length()).append(':').append(field);
        return StableIdentityHash.sha256(framed.toString());
    }

    private static boolean explicitSourceDecision(String quote) {
        if (quote.isEmpty()) return false;
        if (quote.endsWith("?")) return true;
        if (DeferredDesignChoice.matches(quote) || DECISION_THEN_METHOD.matcher(quote).find()
                || EXPLICITLY_OPEN.matcher(quote).find() && DECISION_SUBJECT.matcher(quote).find()) return true;
        return !EXCLAMATIVE_HOW.matcher(quote).find()
                && (DutyInventory.isOpenQuestion(quote) || METHOD_THEN_DECISION.matcher(quote).matches());
    }

    /** Explicit questions or open decisions in the original remain source-level, even when a workflow is complete. */
    private static List<SourceDecision> sourceDecisions(RequirementEvidenceRegister register) {
        if (register.version() == 1) return List.of();
        String source = register.sourceText();
        var sentences = BreakIterator.getSentenceInstance(Locale.ROOT);
        sentences.setText(source);
        var decisions = new ArrayList<SourceDecision>();
        for (int start = sentences.first(), end = sentences.next(); end != BreakIterator.DONE; start = end, end = sentences.next()) {
            String sentence = source.substring(start, end);
            String quote = sentence.strip();
            if (explicitSourceDecision(quote) || register.version() >= 8 && OPEN_PROCUREMENT_LIMIT.matcher(quote).matches()) {
                int at = start + sentence.indexOf(quote);
                decisions.add(new SourceDecision(at, at + quote.length(), quote));
            }
        }
        return List.copyOf(decisions);
    }
}
