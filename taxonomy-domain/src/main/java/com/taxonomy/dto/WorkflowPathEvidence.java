package com.taxonomy.dto;

import com.taxonomy.dto.ArchitectureFragmentMatch.Role;
import com.taxonomy.dto.RequirementEvidenceRegister.Witness;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.List;
import java.util.regex.Pattern;

/** Joins a source step to a verified transfer by participant, object and final business state. */
final class WorkflowPathEvidence {
    private WorkflowPathEvidence() {}

    private static final String AUTHORITY = "(?:director|manager|authority|management|leitung|amtsleitung|vergabestelle|direktion)";
    private static final String PANEL = "(?:(?:evaluation |review |assessment )?(?:panel|committee|board)|"
            + "(?:bewertungs|wertungs|vergabe|auswahl)?(?:gremium|ausschuss|kommission))";
    private static final String REPORT = "(?:(?:evaluation |assessment )?report|(?:bewertungs|wertungs|prüf)?bericht)";
    private static final String DECISION = "(?:(?:contract )?award decision|(?:zuschlags|vergabe)?entscheidung|zuschlag)";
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
    private static final Criterion AWARD = new Criterion(APPROVER, DECISION,
            ARTICLE + DECISION + " (?:is |ist )?(?:signed|documented|recorded|unterzeichnet|dokumentiert|erteilt|bestätigt)"
            + "|(?:signed|documented|recorded) (?:contract )?award decision");
    private static final Criterion RETURN = new Criterion(APPROVER, REPORT,
            ARTICLE + REPORT + " returned to " + COMMITTEE + " for (?:revision|reassessment)"
            + "|" + ARTICLE + REPORT + " zur (?:überarbeitung|nachbearbeitung|neubewertung) an " + COMMITTEE + " zurückgegeben");
    private static final Criterion RECEIPT = new Criterion(ARTICLE + "(?:user|caller|client|benutzer|benutzerin|antragsteller)", JOB_ID,
            ARTICLE + JOB_ID + " (?:received by|delivered to) (?:the )?(?:user|caller|client)"
            + "|(?:der |die )?(?:benutzer|benutzerin|antragsteller) hat (?:die )?" + JOB_ID + " erhalten");
    private static final Pattern AUTHORITY_NAME = pattern("\\b" + AUTHORITY + "\\b");
    private static final Pattern PANEL_NAME = pattern("\\b" + PANEL + "\\b");
    private static final Pattern USER_NAME = pattern("\\b(?:user|caller|client|benutzer|benutzerin|antragsteller)\\b");
    private static final Pattern SIGNATURE_REQUIRED = pattern(".*\\b(?:signs|unterzeichnet)\\b.*");
    private static final Pattern SIGNED = pattern(".*\\b(?:signed|unterzeichnet)\\b.*");
    private static final Pattern AWARD_GRANTED = pattern(".*\\b(?:erteilt|bewirkt)\\b.*");
    private static final Pattern GRANTED = pattern("(?:der )?zuschlag (?:ist )?erteilt");
    private static final Pattern REJECTION = pattern(".*\\b(?:rejects|rejected|ablehnung|lehnt)\\b.*");

    static RequirementDuty find(Role role, List<RequirementDuty> duties, List<Witness> witnesses, int version) {
        Criterion criterion = switch (role.id()) {
            case "reportSubmission" -> SUBMISSION;
            case "documentedAward" -> AWARD;
            case "returnForRevision" -> RETURN;
            case "jobReceipt" -> RECEIPT;
            // Availability, access restrictions and recovery guarantees require evidence beyond a transfer path.
            default -> null;
        };
        if (criterion == null) return null;
        var matches = duties.stream().filter(duty -> duty.origin() == RequirementDuty.Origin.MODEL
                && sameClause(role.evidence(), duty.span())
                && (duty.state() == RequirementDuty.State.DESIGN_SUPPORTED || duty.state() == RequirementDuty.State.CONDITIONAL)
                && role.evidence().exactText().contains(duty.actor()) && criterion.actor().matcher(duty.actor()).matches()
                && role.evidence().exactText().contains(duty.object()) && criterion.object().matcher(duty.object()).matches()
                && DutyInventory.provesPath(duty, duty.witnessIndices(), witnesses, version))
                .filter(duty -> {
                    var end = witnesses.get(duty.witnessIndices().getLast()).confirmedHandoff();
                    if (!criterion.result().matcher(end.outputState()).matches()) return false;
                    String source = role.evidence().exactText();
                    if (criterion == AWARD) return (!SIGNATURE_REQUIRED.matcher(source).matches() || SIGNED.matcher(end.outputState()).matches())
                            && (!AWARD_GRANTED.matcher(source).matches() || GRANTED.matcher(end.outputState()).matches());
                    var receiver = (criterion == SUBMISSION ? AUTHORITY_NAME : criterion == RECEIPT ? USER_NAME : PANEL_NAME)
                            .matcher(end.outputState());
                    if (!receiver.find() || !source.toLowerCase(java.util.Locale.ROOT)
                            .contains(receiver.group().toLowerCase(java.util.Locale.ROOT))) return false;
                    if (criterion != RETURN) return true;
                    var branch = end.branch();
                    return branch != null && branch.holds() && role.evidence().exactText().contains(branch.conditionQuote())
                            && REJECTION.matcher(branch.propositionQuote()).matches();
                }).toList();
        return matches.size() == 1 ? matches.getFirst() : null;
    }

    private static boolean sameClause(SourceSpan source, SourceSpan duty) {
        if (source.equals(duty)) return true;
        return source.start() == duty.start() && source.end() == duty.end() + 1
                && ".!;".indexOf(source.exactText().charAt(source.exactText().length() - 1)) >= 0
                && source.exactText().startsWith(duty.exactText());
    }
}
