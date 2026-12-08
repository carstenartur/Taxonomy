package com.taxonomy.dto;

import com.taxonomy.dto.ArchitectureFragmentMatch.Role;
import com.taxonomy.dto.RequirementEvidenceRegister.Witness;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

/** Joins a source step to a verified transfer by participant, object and final business state. */
final class WorkflowPathEvidence {
    private WorkflowPathEvidence() {}

    private static final String AUTHORITY = "(?:director|manager|authority|management|leitung|amtsleitung|vergabestelle|direktion)";
    private static final String PANEL = "(?:(?:evaluation |review |assessment )?(?:panel|committee|board)|"
            + "(?:bewertungs|wertungs|vergabe|auswahl)?(?:gremium|ausschuss|kommission))";
    private static final String REPORT = "(?:(?:evaluation |assessment )?report|(?:bewertungs|wertungs|prüf)?bericht)";
    private static final String SIGNABLE_DECISION = "(?:(?:contract )?award decision|(?:zuschlags|vergabe)?entscheidung)";
    private static final String DECISION = "(?:" + SIGNABLE_DECISION + "|zuschlag)";
    private static final String JOB_ID = "(?:(?:job|request) (?:identifier|id)|auftragskennung|vorgangsnummer)";
    private static final String ARTICLE = "(?:(?:the|a|an|an die|der|die|dem|den|das|ein|eine) )?";
    private static final String APPROVER = ARTICLE + "(?:(?:responsible|authorized|authorised|procurement|zuständigen?|befugten?) )?" + AUTHORITY;
    private static final String COMMITTEE = ARTICLE + PANEL;
    private record Criterion(Pattern actor, Pattern object, Pattern result) {
        Criterion(String actor, String object, String result) {
            this(pattern(actor), pattern(ARTICLE + "(?:unique |eindeutige )?" + object), pattern(result));
        }
    }
    private static Pattern pattern(String wording) { return Pattern.compile("(?iuU)(?:" + wording + ")"); }
    private static final Criterion SUBMISSION = new Criterion(COMMITTEE, REPORT,
            ARTICLE + REPORT + " (?:submitted|forwarded|delivered|sent) to " + APPROVER
            + "|" + ARTICLE + REPORT + " (?:an )?" + APPROVER + " (?:vorgelegt|zugestellt|übermittelt|weitergeleitet)");
    private static final Pattern REPORT_RECEIVED = pattern(SUBMISSION.result().pattern()
            + "|" + APPROVER + " liegt (?:genau )?(?:derselbe|dieser|der) " + REPORT
            + "(?: mit der (?:begründeten )?(?:zuschlags)?empfehlung)?(?: zur entscheidung)? vor"
            + "(?:\\. (?:ein|der) zuschlag steht (?:noch )?aus)?"
            + "|" + APPROVER + " has received (?:the|that|this) " + REPORT);
    private static final Criterion RETURN = new Criterion(APPROVER, REPORT,
            ARTICLE + REPORT + " returned to " + COMMITTEE + " for (?:revision|reassessment)"
            + "|" + ARTICLE + REPORT + " zur (?:überarbeitung|nachbearbeitung|neubewertung) an " + COMMITTEE + " zurückgegeben");
    private static final Criterion RECEIPT = new Criterion(ARTICLE + "(?:user|caller|client|benutzer|benutzerin|antragsteller)", JOB_ID,
            ARTICLE + JOB_ID + " (?:received by|delivered to) (?:the )?(?:user|caller|client)"
            + "|(?:der |die )?(?:benutzer|benutzerin|antragsteller) hat (?:die )?" + JOB_ID + " erhalten");
    private static final Pattern AUTHORITY_NAME = pattern("\\b" + AUTHORITY + "\\b");
    private static final Pattern REPORT_NAME = pattern("\\b" + REPORT + "\\b");
    private static final Pattern EXPLICIT_RETURN_SENDER = pattern(",\\s*(?<sender>" + APPROVER + ") returns\\b");
    private static final Pattern PANEL_NAME = pattern("\\b" + PANEL + "\\b");
    private static final Pattern USER_NAME = pattern("\\b(?:user|caller|client|benutzer|benutzerin|antragsteller)\\b");
    private static final Pattern SIGNATURE_REQUIRED = pattern("\\b(?:signs|signed|unterzeichnet(?:e[nrms]?)?)\\b");
    private static final Pattern SIGNED_DECISION = pattern(ARTICLE + SIGNABLE_DECISION + " (?:is |ist )?(?:signed|unterzeichnet)"
            + "|" + ARTICLE + "(?:signed|unterzeichnet(?:e[nrms]?)?) " + SIGNABLE_DECISION);
    private static final String RECORD = "(?:documented|recorded|written|dokumentiert|schriftlich)";
    private static final Pattern RECORD_REQUIRED = pattern("\\b(?:documents?|records?|written|documented|recorded|(?:schriftlich|dokumentiert)(?:e[nrms]?)?)\\b");
    private static final Pattern RECORDED_DECISION = pattern(ARTICLE + SIGNABLE_DECISION + " (?:is |ist )?" + RECORD
            + "|" + ARTICLE + "(?:recorded|documented|written|(?:schriftlich|dokumentiert)(?:e[nrms]?)?) " + SIGNABLE_DECISION);
    private static final Pattern RECORDED_AND_SIGNED = pattern(ARTICLE + SIGNABLE_DECISION
            + " (?:is |ist )?(?:" + RECORD + " (?:and signed|und unterzeichnet)|(?:signed and|unterzeichnet und) " + RECORD + ")");
    private static final Pattern GRANT_REQUIRED = pattern("\\b(?:(?:erteilt|bewirkt)\\s+den\\s+zuschlag|awards? (?:the |a )?contract|contract (?:is )?awarded)\\b");
    private static final Pattern CONFIRM_REQUIRED = pattern("\\bbestätigt\\s+den\\s+zuschlag\\b");
    private static final Pattern GRANTED = pattern("(?:der )?zuschlag (?:ist )?erteilt|(?:the )?contract (?:is )?awarded");
    private static final Pattern CONFIRMED = pattern("(?:der )?zuschlag (?:ist )?bestätigt");
    private static final Criterion AWARD = new Criterion(APPROVER, DECISION, SIGNED_DECISION.pattern() + "|"
            + RECORDED_DECISION.pattern() + "|" + RECORDED_AND_SIGNED.pattern() + "|" + GRANTED.pattern() + "|" + CONFIRMED.pattern());
    private static final Pattern REJECTION = pattern("\\b(?:rejects|rejected|rejection|ablehnung|lehnt\\b.+\\bab)\\b");
    private static final Pattern NEGATED_GUARD = pattern("\\b(?:not|never|without|nicht|kein(?:e[nmrs]?)?|ohne)\\b");

    record Match(RequirementDuty.State state, List<Integer> witnessIndices, List<Integer> prerequisites) {
        Match(RequirementDuty.State state, List<Integer> witnesses) { this(state, witnesses, List.of()); }
        Match { witnessIndices = List.copyOf(witnessIndices); prerequisites = List.copyOf(prerequisites); }
    }

    static Match find(ArchitectureFragmentMatch fragment, Role role, List<RequirementDuty> duties, List<Witness> witnesses, int version) {
        Criterion criterion = switch (role.id()) {
            case "reportSubmission" -> SUBMISSION;
            case "documentedAward" -> AWARD;
            case "returnForRevision" -> RETURN;
            case "jobReceipt" -> RECEIPT;
            // Availability, access restrictions and recovery guarantees require evidence beyond a transfer path.
            default -> null;
        };
        if (criterion == null) return null;
        var scoped = duties.stream().filter(duty -> duty.origin() == RequirementDuty.Origin.MODEL
                && sameClause(role.evidence(), duty.span())
                && role.evidence().exactText().contains(duty.actor()) && criterion.actor().matcher(duty.actor()).matches()
                && role.evidence().exactText().contains(duty.object()) && criterion.object().matcher(duty.object()).matches()).toList();
        // A contradiction is source evidence in its own right; a successful transfer is not required to retain it.
        var conflicts = scoped.stream().filter(duty -> duty.state() == RequirementDuty.State.CONFLICT).toList();
        if (!conflicts.isEmpty()) return new Match(RequirementDuty.State.CONFLICT,
                conflicts.stream().flatMap(duty -> duty.witnessIndices().stream()).distinct().sorted().toList());
        // A bound procurement fragment identifies both processes and the actual report. Free-text
        // duties alone cannot discharge a submission to a different process or for a different product.
        if (criterion == SUBMISSION && fragment.roles().stream().anyMatch(r -> r.id().equals("evaluation"))) {
            return checkedSubmission(fragment, role, witnesses, duties);
        }
        var matches = scoped.stream().filter(duty ->
                (duty.state() == RequirementDuty.State.DESIGN_SUPPORTED || duty.state() == RequirementDuty.State.CONDITIONAL)
                && DutyInventory.provesPath(duty, duty.witnessIndices(), witnesses, version))
                .filter(duty -> {
                    var end = witnesses.get(duty.witnessIndices().getLast()).confirmedHandoff();
                    String source = role.evidence().exactText();
                    if (!criterion.result().matcher(end.outputState()).matches()) return false;
                    if (criterion == AWARD) return provesDecisionEffect(source, duty, witnesses, fragment.roles().stream()
                            .anyMatch(r -> r.id().equals("returnForRevision") && r.reviewRole() != null));
                    var receiver = (criterion == SUBMISSION ? AUTHORITY_NAME : criterion == RECEIPT ? USER_NAME : PANEL_NAME)
                            .matcher(end.outputState());
                    if (!receiver.find() || !source.toLowerCase(java.util.Locale.ROOT)
                            .contains(receiver.group().toLowerCase(java.util.Locale.ROOT))) return false;
                    if (criterion != RETURN) return true;
                    if (!returnSenderMatches(source, duty.actor())) return false;
                    var branch = end.branch();
                    // A report that already exists cannot be returned by producing it again.
                    // For CONSUMES, information travels from the product to the consuming process.
                    if (duty.witnessIndices().stream().map(i -> witnesses.get(i).confirmedHandoff())
                            .anyMatch(h -> "PRODUCES".equals(h.type())
                                    || "CONSUMES".equals(h.type()) && h.transfer() == h.direction())) return false;
                    return branch != null && branch.holds() && source.contains(branch.conditionQuote())
                            && branch.conditionQuote().contains(branch.propositionQuote())
                            && AUTHORITY_NAME.matcher(branch.conditionQuote()).find()
                            && !NEGATED_GUARD.matcher(branch.conditionQuote()).find()
                            && REJECTION.matcher(branch.propositionQuote()).find()
                            && returnsSubmittedReport(fragment, duty, witnesses, duties);
                }).toList();
        return matches.size() == 1 ? new Match(matches.getFirst().state(), matches.getFirst().witnessIndices()) : null;
    }

    // Verifiers at opposite ends of one catalogue edge may report the very same operational transition.
    private record SubmissionTransfer(String actor, String object, FunctionalFlowReview.Step step) {}

    private static Match checkedSubmission(ArchitectureFragmentMatch fragment, Role role, List<Witness> witnesses,
                                           List<RequirementDuty> duties) {
        String panel = binding(fragment, "evaluation"), report = binding(fragment, "report"), authority = binding(fragment, "award");
        if (panel == null || report == null || authority == null || panel.equals(authority)) return null;
        if (duties.stream().anyMatch(d -> sameClause(role.evidence(), d.span()) && d.state() == RequirementDuty.State.CONFLICT))
            return null;
        var span = role.evidence();
        String source = span.exactText();
        var starts = new LinkedHashMap<SubmissionTransfer, Integer>();
        var ends = new LinkedHashMap<SubmissionTransfer, Integer>();
        for (int i = 0; i < witnesses.size(); i++) {
            var witness = witnesses.get(i);
            var location = witness.location();
            if (location.start() == null || location.end() == null
                    || !sameClause(span, location.start(), location.end(), witness.quote())) continue;
            if (witness.state() == RequirementEvidenceRegister.State.CONFLICT) return null;
            var h = witness.confirmedHandoff();
            if (h == null || witness.state() != RequirementEvidenceRegister.State.SUPPORTED
                    || !sameClauseText(source, h.goalQuote())
                    || !source.contains(h.objectQuote())
                    || !SUBMISSION.object().matcher(h.objectQuote()).matches() || !SUBMISSION.actor().matcher(h.actorQuote()).matches()
                    || !panelActor(fragment, role, h.actorQuote())) continue;
            var step = FunctionalFlowReview.step(witness.nodeCode(), h, FunctionalFlowReview.State.CHECKED, "");
            var transfer = new SubmissionTransfer(h.actorQuote(), h.objectQuote(), step);
            if (h.position() == RelationSearchModel.Handoff.Position.START && "PRODUCES".equals(h.type())
                    && panel.equals(step.catalogueSourceId()) && report.equals(step.catalogueTargetId())
                    && panel.equals(step.sourceId()) && report.equals(step.targetId())) starts.putIfAbsent(transfer, i);
            if (h.position() == RelationSearchModel.Handoff.Position.END && "CONSUMES".equals(h.type())
                    && authority.equals(step.catalogueSourceId()) && report.equals(step.catalogueTargetId())
                    && report.equals(step.sourceId()) && authority.equals(step.targetId())) ends.putIfAbsent(transfer, i);
        }
        if (starts.size() != 1 || ends.size() != 1) return null;
        var start = starts.firstEntry();
        var end = ends.firstEntry();
        String delivered = end.getKey().step().outputState();
        var receiver = AUTHORITY_NAME.matcher(delivered);
        if (!REPORT_RECEIVED.matcher(delivered.strip().replaceFirst("\\.$", "")).matches() || !receiver.find()
                || !consistentReportNames(List.of(source, start.getKey().object(), start.getKey().step().outputState(), delivered))
                || !source.toLowerCase(java.util.Locale.ROOT).contains(receiver.group().toLowerCase(java.util.Locale.ROOT))) return null;
        if (!start.getKey().actor().equals(end.getKey().actor()) || !start.getKey().object().equals(end.getKey().object())
                || !start.getKey().step().outputState().equals(end.getKey().step().inputState())) return null;
        return new Match(RequirementDuty.State.DESIGN_SUPPORTED, List.of(start.getValue(), end.getValue()));
    }

    /** Two substantive operational transitions can occur inside one catalogue function or hand off an existing item.
     * Keep the confirmed submission as prerequisite evidence and the separately reviewed proposal as the design evidence. */
    static Match operational(ProcurementWorkflowDesign design, ArchitectureFragmentMatch fragment, Role role,
                             List<RequirementDuty> duties, List<Witness> witnesses) {
        if (design == null || !design.context().equals(ProcurementWorkflowDesign.scope(design.context().sourceSha256(), fragment)))
            return null;
        boolean award = "documentedAward".equals(role.id());
        if (!award && !"returnForRevision".equals(role.id())) return null;
        var finding = award ? design.review().decision() : design.review().revision();
        if (finding.verdict() == ProcurementWorkflowDesign.Verdict.OPEN) return null;
        // Never let a design proposal override contrary requirements evidence or an optional execution of this same return.
        for (int i = 0; i < witnesses.size(); i++) {
            var w = witnesses.get(i);
            if (w.location().start() == null || w.location().end() == null
                    || !sameClause(role.evidence(), w.location().start(), w.location().end(), w.quote())) continue;
            boolean optionalReturn = !award && w.kind() == RequirementEvidenceRegister.Kind.VERIFIED_RELATION
                    && "CONSUMES".equals(w.relationType()) && "OPTIONAL".equals(w.necessity())
                    && !w.condition().isEmpty() && w.condition().equals(design.proposal().revision().conditionQuote())
                    && ((w.nodeCode().equals(design.context().panel()) && w.counterparts().contains(design.context().report()))
                    || (w.nodeCode().equals(design.context().report()) && w.counterparts().contains(design.context().panel())));
            if (w.state() == RequirementEvidenceRegister.State.CONFLICT || optionalReturn)
                return new Match(RequirementDuty.State.CONFLICT, List.of(i));
        }
        if (finding.verdict() == ProcurementWorkflowDesign.Verdict.CONFLICT)
            return new Match(RequirementDuty.State.CONFLICT, List.of());
        var submission = fragment.roles().stream().filter(r -> r.id().equals("reportSubmission")).findFirst().orElseThrow();
        var evidence = checkedSubmission(fragment, submission, witnesses, duties);
        if (evidence == null) return null;
        var path = award ? design.proposal().decision() : design.proposal().revision();
        String source = role.evidence().exactText();
        if (!path.mandatoryWhenApplicable() || path.steps().size() != 2 || !literal(source, path.actorQuote())
                || !APPROVER_PATTERN.matcher(path.actorQuote()).matches() || !literal(source, path.objectQuote())) return null;
        var first = path.steps().getFirst();
        var second = path.steps().getLast();
        var c = design.context();
        if (award) {
            if (!path.recipientQuote().isEmpty() || !awardGuard(path, c.revision().exactText())
                    || !first.fromCode().equals(c.authority()) || !first.toCode().equals(c.authority())
                    || !second.fromCode().equals(c.authority()) || !second.toCode().equals(c.authority())
                    || first.input() != ProcurementWorkflowDesign.State.SUBMITTED_REPORT_AT_AUTHORITY
                    || first.output() != second.input()) return null;
            var sentence = match(DECISION_EFFECT, source);
            if (sentence == null || !literal(sentence.group("authority"), path.actorQuote())
                    || !literal(sentence.group("decision"), path.objectQuote())
                    || !literal(path.objectQuote(), sentence.group("decisionHead"))
                    || !(path.objectQuote().endsWith(sentence.group("decisionHead"))
                            || sentence.group("decision").endsWith(path.objectQuote()))) return null;
            var form = SIGNATURE_REQUIRED.matcher(sentence.group("form")).find()
                    ? ProcurementWorkflowDesign.State.DECISION_TO_AWARD_SIGNED : ProcurementWorkflowDesign.State.DECISION_TO_AWARD_RECORDED;
            var effect = CONFIRM_REQUIRED.matcher(sentence.group("effect")).find()
                    ? ProcurementWorkflowDesign.State.AWARD_CONFIRMED : ProcurementWorkflowDesign.State.AWARD_GRANTED;
            return first.output() == form && second.output() == effect
                    ? new Match(RequirementDuty.State.DESIGN_SUPPORTED, List.of(), evidence.witnessIndices()) : null;
        }
        var clause = match(RETURN_EFFECT, source);
        if (clause == null || !RETURN.object().matcher(path.objectQuote()).matches()
                || !literal(clause.group("object"), path.objectQuote()) || !literal(clause.group("guard"), path.actorQuote())
                || !returnSenderMatches(source, path.actorQuote())
                || !literal(clause.group("recipient"), path.recipientQuote()) || !PANEL_NAME.matcher(path.recipientQuote()).find()
                || !Boolean.TRUE.equals(path.conditionHolds()) || !clause.group("guard").equals(path.conditionQuote())) return null;
        // Dispatch can be modelled through the report or directly to the panel with receipt inside that function.
        String dispatchedTo = first.toCode();
        if (!first.fromCode().equals(c.authority()) || !second.toCode().equals(c.panel())
                || !dispatchedTo.equals(second.fromCode())
                || !(dispatchedTo.equals(c.report()) || dispatchedTo.equals(c.panel()))
                || first.input() != ProcurementWorkflowDesign.State.REJECTED_REPORT_AT_AUTHORITY
                || first.output() != ProcurementWorkflowDesign.State.RETURN_DISPATCHED || first.output() != second.input()
                || second.output() != ProcurementWorkflowDesign.State.SAME_REPORT_AT_PANEL_FOR_REVISION) return null;
        var receipt = checkedReturnReceipt(c, path, evidence, witnesses);
        return receipt == null ? null : new Match(RequirementDuty.State.CONDITIONAL, List.of(receipt), evidence.witnessIndices());
    }

    /** The proposed dispatch needs separate evidence that this panel can actually receive the returned report. */
    private static Integer checkedReturnReceipt(ProcurementWorkflowDesign.Context context, ProcurementWorkflowDesign.Path path,
                                               Match submission, List<Witness> witnesses) {
        var receipts = new LinkedHashMap<SubmissionTransfer, Integer>();
        for (int i = 0; i < witnesses.size(); i++) {
            var w = witnesses.get(i);
            var h = w.confirmedHandoff();
            if (h == null || w.state() != RequirementEvidenceRegister.State.CONDITIONAL || !"REQUIRED".equals(w.necessity())
                    || w.location().start() == null || w.location().end() == null
                    || !sameClause(context.revision(), w.location().start(), w.location().end(), w.quote())
                    || !sameClauseText(context.revision().exactText(), h.goalQuote()) || !"CONSUMES".equals(h.type())
                    || h.position() != RelationSearchModel.Handoff.Position.END || h.branch() == null || !h.branch().holds()
                    || !path.conditionQuote().equals(h.branch().conditionQuote()) || !w.condition().equals(path.conditionQuote())
                    || !h.branch().conditionQuote().contains(h.branch().propositionQuote())
                    || !REJECTION.matcher(h.branch().propositionQuote()).find()) continue;
            var step = FunctionalFlowReview.step(w.nodeCode(), h, FunctionalFlowReview.State.CONDITIONAL, w.condition());
            if (!context.panel().equals(step.catalogueSourceId()) || !context.report().equals(step.catalogueTargetId())
                    || !context.report().equals(step.sourceId()) || !context.panel().equals(step.targetId())) continue;
            var actor = AUTHORITY_NAME.matcher(h.actorQuote());
            var object = RETURN.object().matcher(h.objectQuote());
            var recipient = PANEL_NAME.matcher(h.outputState());
            if (!actor.find() || !literal(path.actorQuote(), actor.group()) || !object.matches()
                    || !sameSubmittedReport(submission, witnesses, List.of(context.revision().exactText(),
                            path.objectQuote(), h.objectQuote(), h.inputState(), h.outputState()))
                    || !literal(context.revision().exactText(), h.objectQuote()) || !RETURN.result().matcher(h.outputState()).matches()
                    || !recipient.find() || !path.recipientQuote().toLowerCase(java.util.Locale.ROOT)
                    .contains(recipient.group().toLowerCase(java.util.Locale.ROOT))) return null;
            receipts.putIfAbsent(new SubmissionTransfer(h.actorQuote(), h.objectQuote(), step), i);
        }
        return receipts.size() == 1 ? receipts.firstEntry().getValue() : null;
    }

    private static boolean awardGuard(ProcurementWorkflowDesign.Path path, String rejection) {
        if (path.conditionQuote().isEmpty()) return path.conditionHolds() == null;
        var clause = match(RETURN_EFFECT, rejection);
        if (clause == null || !Boolean.FALSE.equals(path.conditionHolds()) || !clause.group("guard").equals(path.conditionQuote())) return false;
        var decidingAuthority = AUTHORITY_NAME.matcher(path.actorQuote());
        var rejectingAuthority = AUTHORITY_NAME.matcher(clause.group("guard"));
        return decidingAuthority.find() && rejectingAuthority.find() && decidingAuthority.group().equalsIgnoreCase(rejectingAuthority.group());
    }

    private static final Pattern APPROVER_PATTERN = pattern(APPROVER);
    private static final List<Pattern> DECISION_EFFECT = List.of(pattern("(?:erst |nur )?(?<decision>(?:die )?(?<form>dokumentierte|schriftliche|unterzeichnete) "
            + "(?<decisionHead>entscheidung) (?<authority>(?:der |die |dem )?(?:(?:zuständigen?|befugten?) )?" + AUTHORITY
            + ")) (?<effect>(?:erteilt|bewirkt|bestätigt) den zuschlag)[.!]?"),
            pattern("(?<authority>" + APPROVER + ") (?<form>records|documents|signs) (?<decision>" + ARTICLE
                    + "(?:contract )?(?<decisionHead>award decision)) and (?<effect>awards (?:the |a )?contract)[.!]?"));
    private static final List<Pattern> RETURN_EFFECT = List.of(pattern("(?<guard>lehnt (?:der |die |dem )?(?:(?:zuständigen?|befugten?) )?" + AUTHORITY
            + " (?:den bericht|die empfehlung) ab),? geht (?<object>(?:der |dieser )" + REPORT
            + ") zur (?:überarbeitung|nachbearbeitung|neubewertung) (?:zurück )?an (?<recipient>" + COMMITTEE + ")(?: zurück)?[.!]?"),
            pattern("(?<guard>(?:if|when) " + APPROVER + " rejects (?:the |its )?(?:recommendation|report)), "
                    + "(?:it|" + APPROVER + ") returns (?<object>" + ARTICLE + REPORT + ") to (?<recipient>" + COMMITTEE + ") for revision[.!]?"));
    private static java.util.regex.Matcher match(List<Pattern> patterns, String source) {
        for (var pattern : patterns) {
            var candidate = pattern.matcher(source);
            if (candidate.matches()) return candidate;
        }
        return null;
    }
    private static boolean literal(String text, String quote) {
        if (quote.isBlank()) return false;
        for (int start = text.indexOf(quote); start >= 0; start = text.indexOf(quote, start + 1)) {
            int end = start + quote.length();
            if ((start == 0 || !letterOrNumber(text.codePointBefore(start)))
                    && (end == text.length() || !letterOrNumber(text.codePointAt(end)))) return true;
        }
        return false;
    }

    private static boolean letterOrNumber(int codePoint) {
        int type = Character.getType(codePoint);
        return Character.isLetterOrDigit(codePoint) || type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER;
    }

    private static boolean returnSenderMatches(String source, String actorQuote) {
        var sender = EXPLICIT_RETURN_SENDER.matcher(source);
        if (!sender.find()) return true;
        var namedSender = AUTHORITY_NAME.matcher(sender.group("sender"));
        var actor = AUTHORITY_NAME.matcher(actorQuote);
        return namedSender.find() && actor.find() && namedSender.group().equalsIgnoreCase(actor.group());
    }

    /** A generic report reference may refer back to the submitted item. Distinct explicit names require other identity evidence. */
    private static boolean consistentReportNames(List<String> references) {
        String specific = null;
        for (var reference : references) {
            var names = REPORT_NAME.matcher(reference);
            while (names.find()) {
                String name = names.group();
                if (name.equalsIgnoreCase("report") || name.equalsIgnoreCase("Bericht")) continue;
                if (specific != null && !specific.equalsIgnoreCase(name)) return false;
                specific = name;
            }
        }
        return true;
    }

    private static boolean sameSubmittedReport(Match submission, List<Witness> witnesses, List<String> returned) {
        var references = new ArrayList<>(returned);
        for (int index : submission.witnessIndices()) {
            var transfer = witnesses.get(index).confirmedHandoff();
            references.add(transfer.goalQuote());
            references.add(transfer.objectQuote());
            references.add(transfer.outputState());
        }
        return consistentReportNames(references);
    }

    private static boolean returnsSubmittedReport(ArchitectureFragmentMatch fragment, RequirementDuty duty,
                                                  List<Witness> witnesses, List<RequirementDuty> duties) {
        var submission = fragment.roles().stream().filter(r -> r.id().equals("reportSubmission") && r.reviewRole() != null)
                .findFirst().orElse(null);
        if (submission == null) return true; // No earlier submission is specified in this fragment.
        var submitted = checkedSubmission(fragment, submission, witnesses, duties);
        if (submitted == null) return false;
        String authority = binding(fragment, "award"), report = binding(fragment, "report"), panel = binding(fragment, "evaluation");
        var steps = duty.witnessIndices().stream().map(witnesses::get)
                .map(w -> FunctionalFlowReview.step(w.nodeCode(), w.confirmedHandoff(), FunctionalFlowReview.State.CONDITIONAL, w.condition()))
                .toList();
        var returned = new ArrayList<>(List.of(duty.span().exactText(), duty.object()));
        for (var step : steps) {
            returned.add(step.inputState());
            returned.add(step.outputState());
        }
        return sameSubmittedReport(submitted, witnesses, returned)
                && authority.equals(steps.getFirst().sourceId()) && panel.equals(steps.getLast().targetId())
                && steps.stream().anyMatch(step -> report.equals(step.targetId()) || report.equals(step.sourceId()));
    }

    private static String binding(ArchitectureFragmentMatch fragment, String role) {
        var codes = fragment.candidates().stream().filter(b -> b.role().equals(role))
                .map(ArchitectureFragmentMatch.Binding::code).distinct().toList();
        return codes.size() == 1 ? codes.getFirst() : null;
    }

    private static boolean panelActor(ArchitectureFragmentMatch fragment, Role submission, String actor) {
        if (submission.evidence().exactText().contains(actor)) return true;
        if (!submission.evidence().exactText().matches("(?isu)^(?:es|it)\\s+.*")) return false;
        return fragment.roles().stream().filter(r -> r.id().equals("evaluation")
                && r.finding() == ArchitectureFragmentMatch.Finding.PRESENT).map(Role::evidence)
                .anyMatch(span -> span.end() <= submission.evidence().start() && submission.evidence().start() - span.end() <= 1
                        && span.exactText().contains(actor));
    }

    private static final String POSITIVE_DECISION = ARTICLE + "(?:positive (?:zuschlags|vergabe)?entscheidung|"
            + "entscheidung (?:für den zuschlag|zur zuschlagserteilung)|(?:affirmative|positive|favo(?:u)?rable) (?:contract )?award decision|decision to award(?: the contract)?)";
    private static final Pattern POSITIVE_RECORD = pattern(POSITIVE_DECISION + " (?:is |ist )?" + RECORD);
    private static final Pattern POSITIVE_SIGNATURE = pattern(POSITIVE_DECISION + " (?:is |ist )?(?:signed|unterzeichnet)");
    private static final Pattern POSITIVE_BOTH = pattern(POSITIVE_DECISION + " (?:is |ist )?(?:" + RECORD
            + " (?:and signed|und unterzeichnet)|(?:signed and|unterzeichnet und) " + RECORD + ")");

    private static boolean provesDecisionEffect(String source, RequirementDuty duty, List<Witness> witnesses, boolean rejectionAlternative) {
        boolean needsSignature = SIGNATURE_REQUIRED.matcher(source).find();
        boolean needsRecord = RECORD_REQUIRED.matcher(source).find();
        if (!needsRecord && !needsSignature) return false;
        boolean grant = GRANT_REQUIRED.matcher(source).find(), confirm = CONFIRM_REQUIRED.matcher(source).find();
        if (grant && confirm) return false;
        String previous = "";
        for (int index : duty.witnessIndices()) {
            var handoff = witnesses.get(index).confirmedHandoff();
            if (rejectionAlternative && handoff.branch() != null && handoff.branch().holds()
                    && REJECTION.matcher(handoff.branch().propositionQuote()).find()) return false;
            String state = handoff.outputState();
            if ((GRANTED.matcher(state).matches() || CONFIRMED.matcher(state).matches())
                    && !decisionState(previous, needsSignature, needsRecord, rejectionAlternative)) return false;
            previous = state;
        }
        if (grant) return GRANTED.matcher(previous).matches();
        if (confirm) return CONFIRMED.matcher(previous).matches();
        return decisionState(previous, needsSignature, needsRecord, false);
    }

    private static boolean decisionState(String state, boolean needsSignature, boolean needsRecord, boolean positiveRequired) {
        if (POSITIVE_BOTH.matcher(state).matches()) return true;
        if (!positiveRequired && RECORDED_AND_SIGNED.matcher(state).matches()) return true;
        if (needsSignature && needsRecord) return false;
        boolean positive = needsSignature ? POSITIVE_SIGNATURE.matcher(state).matches() : needsRecord && POSITIVE_RECORD.matcher(state).matches();
        if (positiveRequired || positive) return positive;
        return needsSignature ? SIGNED_DECISION.matcher(state).matches()
                : needsRecord && RECORDED_DECISION.matcher(state).matches();
    }

    private static boolean sameClause(SourceSpan source, SourceSpan duty) {
        return sameClause(source, duty.start(), duty.end(), duty.exactText());
    }

    private static boolean sameClause(SourceSpan source, int start, int end, String text) {
        return source.start() == start && end - start == text.length() && sameClauseText(source.exactText(), text);
    }

    private static boolean sameClauseText(String source, String quote) {
        return source.equals(quote) || source.length() == quote.length() + 1
                && ".!;".indexOf(source.charAt(source.length() - 1)) >= 0 && source.startsWith(quote);
    }
}
