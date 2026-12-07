package com.taxonomy.dto;

import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.dto.ProcurementWorkflowDesign.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkflowPathEvidenceTest {
    @Test void sameOccurrenceAndConnectedPathStillRequireTheRightActionObjectAndParticipant() {
        String source = "The panel submits the report to the director.";
        var covered = register(source, "reportSubmission", "panel", "report", "report submitted to the director");
        assertEquals(1, covered.getWorkflowSteps().size());
        var step = covered.getWorkflowSteps().getFirst();
        assertEquals(RequirementDuty.State.DESIGN_SUPPORTED, step.modelState());
        assertEquals(2, step.witnesses().size());
        assertOpen(covered.select(Set.of("start", "middle")));
        assertOpen(register(source, "reportSubmission", "director", "report", "report submitted to the director"));
        assertOpen(register(source, "reportSubmission", "panel", "director", "report submitted to the director"));
        assertOpen(register(source, "reportSubmission", "panel", "report", "report prepared"));
        assertOpen(register(source, "reportSubmission", "panel", "report", "report submitted to the manager"));
        String award = "The director signs the award decision.";
        assertOpen(register(award, "documentedAward", "director", "award decision", "award decision recorded"));
        assertEquals(RequirementDuty.State.DESIGN_SUPPORTED,
                register(award, "documentedAward", "director", "award decision", "award decision signed")
                        .getWorkflowSteps().getFirst().modelState());
        String compound = "Das Gremium begründet seine Zuschlagsempfehlung in einem Bewertungsbericht und legt ihn der Leitung vor.";
        assertOpen(register(compound, "reportSubmission", "Gremium", "Bewertungsbericht", "Bericht begründet"));
        var submitted = register(compound, "reportSubmission", "Gremium", "Bewertungsbericht", "Bewertungsbericht der Leitung vorgelegt");
        assertEquals(RequirementDuty.State.DESIGN_SUPPORTED, submitted.getWorkflowSteps().getFirst().modelState());
    }

    @Test void transferOfAJobCannotProveRestartRetentionOrAUniqueBusinessEffect() {
        String source = "The job must survive a restart.";
        assertOpen(register(source, "restartRetention", "job", "restart", "job recovered"));
        assertOpen(register(source, "singleResult", "job", "restart", "job recovered"));
    }

    @Test void signedDecisionMustBeEstablishedBeforeTheAwardIsGranted() {
        String source = "Die unterzeichnete Entscheidung der Leitung bewirkt den Zuschlag.";
        assertOpen(register(source, "documentedAward", "Leitung", "Entscheidung", "Zuschlag erteilt"));
        assertOpen(register(source, "documentedAward", "Leitung", "Entscheidung",
                "Bericht unterzeichnet", "Zuschlag erteilt", RequirementNodeAssessment.EvidenceStatus.SUPPORTED));
        var signed = register(source, "documentedAward", "Leitung", "Entscheidung",
                "Entscheidung unterzeichnet", "Zuschlag erteilt", RequirementNodeAssessment.EvidenceStatus.SUPPORTED);
        assertEquals(RequirementDuty.State.DESIGN_SUPPORTED, signed.getWorkflowSteps().getFirst().modelState());
        assertEquals(2, signed.getWorkflowSteps().getFirst().witnesses().size());
        assertOpen(signed.select(Set.of("middle", "end")));
        assertOpen(register(source, "documentedAward", "Leitung", "Entscheidung",
                "Zuschlag erteilt", "Entscheidung unterzeichnet", RequirementNodeAssessment.EvidenceStatus.SUPPORTED));
        assertOpen(register(source, "documentedAward", "Leitung", "Entscheidung",
                List.of("Zuschlag erteilt", "Entscheidung unterzeichnet", "Zuschlag erteilt"),
                RequirementNodeAssessment.EvidenceStatus.SUPPORTED));
    }

    @Test void grantingTheContractConsumesTheRecordedDecisionOfTheAuthority() {
        String german = "Erst die dokumentierte Entscheidung der Leitung erteilt den Zuschlag.";
        String english = "The director's recorded award decision awards the contract.";
        assertOpen(register(german, "documentedAward", "Leitung", "Entscheidung", "Zuschlag erteilt"));
        assertOpen(register(german, "documentedAward", "Leitung", "Entscheidung", List.of("Bericht dokumentiert", "Zuschlag erteilt"),
                RequirementNodeAssessment.EvidenceStatus.SUPPORTED));
        assertOpen(register(german, "documentedAward", "Leitung", "Entscheidung",
                List.of("Entscheidung dokumentiert", "Entscheidung zurückgezogen", "Zuschlag erteilt"),
                RequirementNodeAssessment.EvidenceStatus.SUPPORTED));
        assertOpen(register(english, "documentedAward", "director", "award decision", "award decision recorded"));
        var germanAward = register(german, "documentedAward", "Leitung", "Entscheidung",
                List.of("Entscheidung dokumentiert", "Zuschlag erteilt"), RequirementNodeAssessment.EvidenceStatus.SUPPORTED);
        assertEquals(RequirementDuty.State.DESIGN_SUPPORTED, germanAward.getWorkflowSteps().getFirst().modelState());
        var englishAward = register(english, "documentedAward", "director", "award decision",
                List.of("award decision recorded", "contract awarded"), RequirementNodeAssessment.EvidenceStatus.SUPPORTED);
        assertEquals(RequirementDuty.State.DESIGN_SUPPORTED, englishAward.getWorkflowSteps().getFirst().modelState());
        assertOpen(germanAward.select(Set.of("middle", "end")));
    }

    @Test void writtenSignedAndRecordedDecisionsMustProduceTheSpecificRequestedAwardEffect() {
        for (String verb : List.of("erteilt", "bewirkt", "bestätigt")) {
            for (String form : List.of("schriftliche", "dokumentierte", "unterzeichnete")) {
                String goal = "Erst die " + form + " Entscheidung der Leitung " + verb + " den Zuschlag.";
                String decision = switch (form) {
                    case "schriftliche" -> "Entscheidung schriftlich";
                    case "unterzeichnete" -> "Entscheidung unterzeichnet";
                    default -> "Entscheidung dokumentiert";
                };
                String effect = verb.equals("bestätigt") ? "Zuschlag bestätigt" : "Zuschlag erteilt";
                assertEquals(RequirementDuty.State.DESIGN_SUPPORTED, register(goal, "documentedAward", "Leitung", "Entscheidung",
                        decision, effect, RequirementNodeAssessment.EvidenceStatus.SUPPORTED).getWorkflowSteps().getFirst().modelState());
                assertOpen(register(goal, "documentedAward", "Leitung", "Entscheidung", "Entscheidung mündlich", effect,
                        RequirementNodeAssessment.EvidenceStatus.SUPPORTED));
                assertOpen(register(goal, "documentedAward", "Leitung", "Entscheidung", decision));
                assertOpen(register(goal, "documentedAward", "Leitung", "Entscheidung", decision,
                        verb.equals("bestätigt") ? "Zuschlag erteilt" : "Zuschlag bestätigt", RequirementNodeAssessment.EvidenceStatus.SUPPORTED));
            }
        }
        assertOpen(register("Die Entscheidung der Leitung erteilt den Zuschlag.", "documentedAward", "Leitung", "Entscheidung",
                "Empfehlung vorbereitet", "Zuschlag erteilt", RequirementNodeAssessment.EvidenceStatus.SUPPORTED));
        assertOpen(register("Die Leitung unterzeichnet die Zuschlagsentscheidung.", "documentedAward", "Leitung", "Zuschlagsentscheidung",
                "Entscheidung schriftlich"));
        assertEquals(RequirementDuty.State.DESIGN_SUPPORTED,
                register("Die Leitung dokumentiert die Zuschlagsentscheidung.", "documentedAward", "Leitung", "Zuschlagsentscheidung",
                        "Zuschlagsentscheidung dokumentiert").getWorkflowSteps().getFirst().modelState());
    }

    @Test void onlyTheConfirmedRejectionBranchCanReturnTheReportToTheNamedCommittee() {
        String source = "Lehnt die Leitung die Empfehlung ab, geht der Bericht zur Überarbeitung an das Gremium zurück.";
        String condition = "Lehnt die Leitung die Empfehlung ab";
        var outputs = List.of("Bericht zur Überarbeitung freigegeben", "Bericht zur Überarbeitung an das Gremium zurückgegeben");
        var supported = register(source, "returnForRevision", "Leitung", "Bericht", outputs,
                RequirementNodeAssessment.EvidenceStatus.SUPPORTED, new Handoff.Branch(condition, true, condition));
        var step = supported.getWorkflowSteps().getFirst();
        assertEquals(RequirementDuty.State.CONDITIONAL, step.modelState());
        assertEquals(2, step.witnesses().size());
        assertOpen(supported.select(Set.of("middle", "end")));
        assertOpen(register(source, "returnForRevision", "Leitung", "Bericht", outputs,
                RequirementNodeAssessment.EvidenceStatus.SUPPORTED, new Handoff.Branch(condition, false, condition)));
        assertOpen(register(source, "returnForRevision", "Leitung", "Bericht", outputs,
                RequirementNodeAssessment.EvidenceStatus.SUPPORTED, new Handoff.Branch(condition, true, "das Gremium")));
        assertOpen(register(source, "returnForRevision", "Leitung", "Bericht",
                List.of("Bericht zur Überarbeitung freigegeben", "Bericht zur Überarbeitung an den Ausschuss zurückgegeben"),
                RequirementNodeAssessment.EvidenceStatus.SUPPORTED, new Handoff.Branch(condition, true, condition)));
    }

    @Test void returningAnExistingReportCannotBeProvedByProducingItOrByReversingConsumption() {
        String source = "Lehnt die Leitung die Empfehlung ab, geht der Bericht zur Überarbeitung an das Gremium zurück.";
        String guard = "Lehnt die Leitung die Empfehlung ab";
        var states = List.of("Bericht zur Überarbeitung freigegeben", "Bericht zur Überarbeitung an das Gremium zurückgegeben");
        for (String type : List.of("PRODUCES", "CONSUMES")) {
            assertOpen(register(source, "returnForRevision", "Leitung", "Bericht", states,
                    RequirementNodeAssessment.EvidenceStatus.SUPPORTED, new Handoff.Branch(guard, true, guard),
                    type, Direction.OUTGOING));
        }
    }

    @Test void aPronounSubmissionNeedsTheSameVerifiedReportAndTheCorrectBoundEndpoints() {
        String antecedent = "Das Gremium bewertet die Angebote.";
        String quote = "Es legt den Bewertungsbericht der zuständigen Leitung vor.";
        String source = antecedent + " " + quote;
        var panel = new Node("panel", "BP", "Evaluation", "", false);
        var report = new Node("report", "IP", "Assessment report", "", false);
        var authority = new Node("authority", "BP", "Award", "", false);
        var receiving = edge(quote, "Das Gremium", "Bewertungsbericht", report, authority, Handoff.Position.END,
                "Bericht fertig", "Der zuständigen Leitung liegt dieser Bewertungsbericht vor.", null, "CONSUMES", Direction.INCOMING);
        var making = edge(quote, "Das Gremium", "Bewertungsbericht", panel, report, Handoff.Position.START,
                "Angebote bewertet", "Bericht fertig", null, "PRODUCES", Direction.OUTGOING);
        var evaluation = new SourceSpan(0, antecedent.length(), antecedent);
        var submission = new SourceSpan(antecedent.length() + 1, source.length(), quote);
        var roles = List.of(new ArchitectureFragmentMatch.Role("evaluation", true, ArchitectureFragmentMatch.Finding.PRESENT, evaluation),
                new ArchitectureFragmentMatch.Role("report", true, ArchitectureFragmentMatch.Finding.PRESENT, submission),
                new ArchitectureFragmentMatch.Role("award", true, ArchitectureFragmentMatch.Finding.PRESENT, submission),
                new ArchitectureFragmentMatch.Role("reportSubmission", false, ArchitectureFragmentMatch.Finding.PRESENT, submission, "report"));
        String uuid = "d0c17a51-57f5-4a7c-876f-295082714f65";
        var fragment = new ArchitectureFragmentMatch("PROCUREMENT_AWARD", ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.SUGGESTED, roles,
                List.of(new ArchitectureFragmentMatch.Binding("panel", uuid, "evaluation"),
                        new ArchitectureFragmentMatch.Binding("report", uuid, "report"),
                        new ArchitectureFragmentMatch.Binding("authority", uuid, "award")), List.of());
        var supported = fragmentRegister(source, fragment, List.of(making, receiving));
        assertEquals(RequirementDuty.State.DESIGN_SUPPORTED, supported.getWorkflowSteps().getFirst().modelState());
        assertEquals(2, supported.getWorkflowSteps().getFirst().witnesses().size());
        assertOpen(supported.select(Set.of("report", "authority")));
        var wrongDirection = edge(quote, "Das Gremium", "Bewertungsbericht", report, authority, Handoff.Position.END,
                "Bericht fertig", receiving.contribution().handoff().outputState(), null, "CONSUMES", Direction.OUTGOING);
        assertOpen(fragmentRegister(source, fragment, List.of(making, wrongDirection)));
        var changedReport = edge(quote, "Das Gremium", "Bewertungsbericht", report, authority, Handoff.Position.END,
                "Anderer Bericht fertig", receiving.contribution().handoff().outputState(), null, "CONSUMES", Direction.INCOMING);
        assertOpen(fragmentRegister(source, fragment, List.of(making, changedReport)));
        var wrongReceiver = edge(quote, "Das Gremium", "Bewertungsbericht", report, authority, Handoff.Position.END,
                "Bericht fertig", "Der Direktion liegt dieser Bewertungsbericht vor.", null, "CONSUMES", Direction.INCOMING);
        assertOpen(fragmentRegister(source, fragment, List.of(making, wrongReceiver)));
        String receipt = "Der zuständigen Leitung liegt derselbe Bericht zur Entscheidung vor. Ein Zuschlag steht noch aus.";
        var forward = edge(quote, "Das Gremium", "Bewertungsbericht", report, authority, Handoff.Position.END,
                "Bericht fertig", receipt, null, "CONSUMES", Direction.INCOMING);
        var reverseHandoff = new Handoff(quote, "Das Gremium", "Bewertungsbericht", "Bericht fertig", receipt,
                report.id(), "CONSUMES", Direction.OUTGOING, Direction.INCOMING, Handoff.Position.END);
        var reverse = new Edge(new Contribution(authority, "Receives report", quote, "", reverseHandoff), report, "CONSUMES",
                Direction.OUTGOING, new Decision(report.id(), Outcome.VERIFIED, "Receive", quote, Necessity.REQUIRED,
                "", "", "Checked", "").withHandoffConfirmation(true));
        var mirrored = fragmentRegister(source, fragment, List.of(making, forward, reverse));
        assertEquals(RequirementDuty.State.DESIGN_SUPPORTED, mirrored.getWorkflowSteps().getFirst().modelState());
        assertEquals(2, mirrored.getWorkflowSteps().getFirst().witnesses().size());
        assertOpen(fragmentRegister(source, fragment, List.of(making, forward, changedReport)));
        var revoked = edge(quote, "Das Gremium", "Bewertungsbericht", report, authority, Handoff.Position.END,
                "Bericht fertig", receipt + " Die Zustellung wurde widerrufen.", null, "CONSUMES", Direction.INCOMING);
        assertOpen(fragmentRegister(source, fragment, List.of(making, revoked)));
        assertOpen(fragmentRegister(source, fragment, List.of(making, forward, revoked)));
        String withoutPeriod = quote.substring(0, quote.length() - 1);
        var shortStart = edge(withoutPeriod, "Das Gremium", "Bewertungsbericht", panel, report, Handoff.Position.START,
                "Angebote bewertet", "Bericht fertig", null, "PRODUCES", Direction.OUTGOING);
        var shortEnd = edge(withoutPeriod, "Das Gremium", "Bewertungsbericht", report, authority, Handoff.Position.END,
                "Bericht fertig", receiving.contribution().handoff().outputState(), null, "CONSUMES", Direction.INCOMING);
        assertEquals(RequirementDuty.State.DESIGN_SUPPORTED,
                fragmentRegister(source, fragment, List.of(shortStart, shortEnd)).getWorkflowSteps().getFirst().modelState());
        var contradiction = new RequirementNodeAssessment(withoutPeriod, List.of(RequirementNodeAssessment.SubjectKind.PROCESS),
                List.of(RequirementNodeAssessment.RequirementKind.FUNCTIONAL), RequirementNodeAssessment.ContributionType.PROVIDES,
                RequirementNodeAssessment.EvidenceStatus.CONFLICT, RequirementNodeAssessment.EvidenceBasis.EXPLICIT,
                RequirementNodeAssessment.Necessity.REQUIRED, RequirementNodeAssessment.Scope.DELIVERY, "", "Widerspruch", "", null);
        assertOpen(fragmentRegister(source, fragment, List.of(making, receiving), Map.of("authority", List.of(contradiction))));
        var shorter = edge(withoutPeriod.substring(0, withoutPeriod.length() - 4), "Das Gremium", "Bewertungsbericht",
                report, authority, Handoff.Position.END, "Bericht fertig", receiving.contribution().handoff().outputState(),
                null, "CONSUMES", Direction.INCOMING);
        assertOpen(fragmentRegister(source, fragment, List.of(making, shorter)));
        assertOpen(fragmentRegister(source, fragment, List.of(receiving)));
    }

    @Test void guardedReturnOfAPreviouslySubmittedReportRequiresItsOriginalRecipientObjectAndSender() {
        String give = "Das Gremium legt den Bericht der Leitung vor.";
        String sendBack = "Lehnt die Leitung die Empfehlung ab, geht der Bericht zur Überarbeitung an das Gremium zurück.";
        String condition = "Lehnt die Leitung die Empfehlung ab";
        String source = give + " " + sendBack;
        var first = new SourceSpan(0, give.length(), give);
        var second = new SourceSpan(give.length() + 1, source.length(), sendBack);
        String uuid = "d0c17a51-57f5-4a7c-876f-295082714f65";
        var fragment = new ArchitectureFragmentMatch("PROCUREMENT_AWARD", ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.SUGGESTED,
                List.of(new ArchitectureFragmentMatch.Role("evaluation", true, ArchitectureFragmentMatch.Finding.PRESENT, first),
                        new ArchitectureFragmentMatch.Role("report", true, ArchitectureFragmentMatch.Finding.PRESENT, first),
                        new ArchitectureFragmentMatch.Role("award", true, ArchitectureFragmentMatch.Finding.PRESENT, first),
                        new ArchitectureFragmentMatch.Role("reportSubmission", false, ArchitectureFragmentMatch.Finding.PRESENT, first, "report"),
                        new ArchitectureFragmentMatch.Role("returnForRevision", false, ArchitectureFragmentMatch.Finding.PRESENT, second, "evaluation")),
                List.of(new ArchitectureFragmentMatch.Binding("P", uuid, "evaluation"), new ArchitectureFragmentMatch.Binding("R", uuid, "report"),
                        new ArchitectureFragmentMatch.Binding("A", uuid, "award")), List.of());
        var panel = new Node("P", "BP", "Evaluation", "", false);
        var report = new Node("R", "IP", "Report", "", false);
        var authority = new Node("A", "BP", "Award", "", false);
        var branch = new Handoff.Branch(condition, true, condition);
        var create = edge(give, "Das Gremium", "Bericht", panel, report, Handoff.Position.START,
                "Angebote bewertet", "Bericht fertig", null, "PRODUCES", Direction.OUTGOING);
        var receive = edge(give, "Das Gremium", "Bericht", report, authority, Handoff.Position.END,
                "Bericht fertig", "Bericht der Leitung vorgelegt", null, "CONSUMES", Direction.INCOMING);
        var duty = new RequirementDuty.Claim(sendBack, RequirementDuty.Kind.FUNCTION, "Leitung", "Bericht", condition, "Rückgabe belegen");
        var claim = new RequirementNodeAssessment(sendBack, List.of(RequirementNodeAssessment.SubjectKind.PROCESS),
                List.of(RequirementNodeAssessment.RequirementKind.FUNCTIONAL), RequirementNodeAssessment.ContributionType.PROVIDES,
                RequirementNodeAssessment.EvidenceStatus.SUPPORTED, RequirementNodeAssessment.EvidenceBasis.EXPLICIT,
                RequirementNodeAssessment.Necessity.REQUIRED, RequirementNodeAssessment.Scope.DELIVERY, "", "Geprüft", "", null, duty);
        for (var carriedReport : List.of(report, new Node("other", "IP", "Other report", "", false))) {
            var depart = edge(sendBack, "Leitung", "Bericht", authority, carriedReport, Handoff.Position.START,
                    "Leitung hat Empfehlung abgelehnt", "Bericht auf dem Rückweg", branch, "COMMUNICATES_WITH", Direction.OUTGOING);
            var arrive = edge(sendBack, "Leitung", "Bericht", carriedReport, panel, Handoff.Position.END,
                    "Bericht auf dem Rückweg", "Bericht zur Überarbeitung an das Gremium zurückgegeben", branch, "CONSUMES", Direction.INCOMING);
            var reviewed = fragmentRegister(source, fragment, List.of(create, receive, depart, arrive), Map.of("A", List.of(claim)));
            assertEquals(RequirementDuty.State.DESIGN_SUPPORTED, reviewed.getWorkflowSteps().getFirst().modelState());
            assertEquals(carriedReport == report ? RequirementDuty.State.CONDITIONAL : RequirementDuty.State.OPEN,
                    reviewed.getWorkflowSteps().getLast().modelState());
            assertEquals(RequirementDuty.State.OPEN, reviewed.select(Set.of("A", "R")).getWorkflowSteps().getLast().modelState());
        }
    }

    @Test void independentlyReviewedOperationalStepsRetainTheCataloguePrerequisiteAndTheirOwnIdentity() {
        var base = operationalBase();
        var c = ProcurementWorkflowDesign.scope(base.sourceSha256(), base.architectureFragments().getFirst());
        var participants = List.of(new Participant("A","BP","Award","Decides award"), new Participant("R","IP","Report","Stores evaluation"),
                new Participant("P","BP","Panel","Evaluates offers"));
        var approved = new Finding(Verdict.SUPPORTED, "The two effects follow from the source and the responsible functions.");
        var decision = new Path("Leitung", "Entscheidung", "", "", null, true, List.of(
                new Transition("A", "A", State.SUBMITTED_REPORT_AT_AUTHORITY, State.DECISION_RECORDED),
                new Transition("A", "A", State.DECISION_RECORDED, State.AWARD_GRANTED)));
        var condition = "Lehnt die Leitung die Empfehlung ab";
        var revision = new Path("Leitung", "Bericht", "Gremium", condition, true, true, List.of(
                new Transition("A", "R", State.REJECTED_REPORT_AT_AUTHORITY, State.RETURN_DISPATCHED),
                new Transition("R", "P", State.RETURN_DISPATCHED, State.SAME_REPORT_AT_PANEL_FOR_REVISION)));
        var proposal = new Proposal(decision, revision, "Authority keeps the existing report and owns the decision.");
        var review = new Review(approved, approved, ProcurementWorkflowDesign.proposalId(c, participants, proposal));
        var design = new ProcurementWorkflowDesign(c, participants, proposal, review);
        var included = operationalRegister(base, base.witnesses(), design);
        included.requireSource(base.sourceText());
        assertEquals(List.of(RequirementDuty.State.DESIGN_SUPPORTED, RequirementDuty.State.DESIGN_SUPPORTED,
                RequirementDuty.State.CONDITIONAL), included.getWorkflowSteps().stream().map(RequirementEvidenceRegister.WorkflowStep::modelState).toList());
        assertEquals(review.proposalId(), included.getWorkflowSteps().get(1).operationalReviewId());
        assertEquals(List.of(), included.getWorkflowSteps().get(1).witnesses());
        assertEquals(included.getWorkflowSteps().getFirst().witnesses(), included.getWorkflowSteps().get(1).prerequisiteWitnesses());
        assertEquals(2, included.witnesses().stream().filter(w -> w.kind() == RequirementEvidenceRegister.Kind.VERIFIED_RELATION).count());
        assertNull(included.select(Set.of("P","A")).operationalDesign());
        assertEquals(RequirementDuty.State.OPEN, included.select(Set.of("P","A")).getWorkflowSteps().getLast().modelState());
        assertEquals(RequirementDuty.State.OPEN, operationalRegister(base, List.of(), design).getWorkflowSteps().get(1).modelState());

        var optional = new RequirementEvidenceRegister.Witness(RequirementEvidenceRegister.Kind.VERIFIED_RELATION,
                "P", List.of("R"), "CONSUMES", Direction.OUTGOING, c.revision().exactText(),
                new RequirementEvidenceRegister.Location(RequirementEvidenceRegister.Attribution.MULTIPLE_PASSAGES, null,
                        c.revision().start(), c.revision().end()), RequirementEvidenceRegister.State.CONDITIONAL,
                "OPTIONAL", null, condition, "Reception remains optional even on rejection", "", null, List.of());
        var contradictory = new java.util.ArrayList<>(base.witnesses()); contradictory.add(optional);
        assertEquals(RequirementDuty.State.CONFLICT, operationalRegister(base, contradictory, design).getWorkflowSteps().getLast().modelState());
        for (var broken : List.of(new Path("Leitung","Bericht","Gremium",condition,false,true,revision.steps()),
                new Path("Leitung","Bericht","Gremium",condition,true,false,revision.steps()),
                new Path("Leitung","Bericht","Leitung",condition,true,true,revision.steps()),
                new Path("Leitung","Bericht","Gremium",condition,true,true,List.of(revision.steps().getLast())),
                new Path("Leitung","Bericht","Gremium",condition,true,true,List.of(new Transition("A","P",
                        State.REJECTED_REPORT_AT_AUTHORITY,State.RETURN_DISPATCHED),revision.steps().getLast())))) {
            var changed = new Proposal(decision, broken, proposal.rationale());
            assertThrows(IllegalArgumentException.class, () -> new ProcurementWorkflowDesign(c, participants, changed, review));
            var recomputed = new ProcurementWorkflowDesign(c, participants, changed,
                    new Review(approved, approved, ProcurementWorkflowDesign.proposalId(c, participants, changed)));
            assertEquals(RequirementDuty.State.OPEN, operationalRegister(base, base.witnesses(), recomputed)
                    .getWorkflowSteps().getLast().modelState());
        }
        for (var broken : List.of(new Path("Leitung","Entscheidung","","",null,true,List.of(decision.steps().getLast())),
                new Path("Leitung","Entscheidung","","",null,true,List.of(decision.steps().getFirst(),
                        new Transition("A","A", State.DECISION_RECORDED, State.AWARD_CONFIRMED))),
                new Path("Leitung","Entscheidung","","",null,true,List.of(decision.steps().getFirst(),
                        new Transition("P","P",State.DECISION_RECORDED,State.AWARD_GRANTED))))) {
            var changed = new Proposal(broken, revision, proposal.rationale());
            var recomputed = new ProcurementWorkflowDesign(c, participants, changed, new Review(approved, approved, ProcurementWorkflowDesign.proposalId(c, participants, changed)));
            assertEquals(RequirementDuty.State.OPEN, operationalRegister(base, base.witnesses(), recomputed).getWorkflowSteps().get(1).modelState());
        }
        var unverified = new ProcurementWorkflowDesign(c, participants, proposal, new Review(new Finding(Verdict.OPEN, "No corroboration"), approved, review.proposalId()));
        assertEquals(RequirementDuty.State.OPEN, operationalRegister(base, base.witnesses(), unverified).getWorkflowSteps().get(1).modelState());
        assertThrows(IllegalArgumentException.class, () -> included.requireSource(base.sourceText() + " Rejected."));
    }

    private RequirementEvidenceRegister operationalRegister(RequirementEvidenceRegister original, List<RequirementEvidenceRegister.Witness> witnesses,
                                                            ProcurementWorkflowDesign design) {
        return new RequirementEvidenceRegister(original.version(), original.sourceSha256(), original.passages(), witnesses,
                original.stopReason(), original.duties(), List.of(), original.architectureFragments(), design);
    }

    private RequirementEvidenceRegister operationalBase() {
        String submission = "Das Gremium legt den Bericht der Leitung vor.";
        String decision = "Erst die dokumentierte Entscheidung der Leitung erteilt den Zuschlag.";
        String revision = "Lehnt die Leitung die Empfehlung ab, geht der Bericht zur Überarbeitung an das Gremium zurück.";
        String source = String.join(" ", submission, decision, revision);
        var roles = new java.util.ArrayList<ArchitectureFragmentMatch.Role>();
        for (var entry : Map.of("evaluation", submission, "report", submission, "award", decision).entrySet()) {
            int start = source.indexOf(entry.getValue());
            roles.add(new ArchitectureFragmentMatch.Role(entry.getKey(), true, ArchitectureFragmentMatch.Finding.PRESENT,
                    new SourceSpan(start, start + entry.getValue().length(), entry.getValue())));
        }
        var names = List.of("reportSubmission", "documentedAward", "returnForRevision");
        var owners = List.of("report","award","evaluation");
        var clauses = List.of(submission,decision,revision);
        for (int i = 0; i < names.size(); i++) {
            var text = clauses.get(i); int start = source.indexOf(text);
            roles.add(new ArchitectureFragmentMatch.Role(names.get(i), false, ArchitectureFragmentMatch.Finding.PRESENT,
                    new SourceSpan(start, start + text.length(), text), owners.get(i)));
        }
        String uuid = "d0c17a51-57f5-4a7c-876f-295082714f65";
        var fragment = new ArchitectureFragmentMatch("PROCUREMENT_AWARD", ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.SUGGESTED, roles, List.of(new ArchitectureFragmentMatch.Binding("P",uuid,"evaluation"),
                new ArchitectureFragmentMatch.Binding("R",uuid,"report"),new ArchitectureFragmentMatch.Binding("A",uuid,"award")), List.of());
        var panel = new Node("P", "BP", "Evaluation", "", false);
        var report = new Node("R", "IP", "Report", "", false);
        var authority = new Node("A", "BP", "Award", "", false);
        return fragmentRegister(source, fragment, List.of(edge(submission,"Das Gremium","Bericht",panel,report,Handoff.Position.START,
                "Angebote bewertet","Bericht fertig",null,"PRODUCES",Direction.OUTGOING),
                edge(submission,"Das Gremium","Bericht",report,authority,Handoff.Position.END,"Bericht fertig",
                        "Bericht der Leitung vorgelegt",null,"CONSUMES",Direction.INCOMING)));
    }

    private RequirementEvidenceRegister fragmentRegister(String original, ArchitectureFragmentMatch fragment, List<Edge> edges) {
        return fragmentRegister(original, fragment, edges, Map.of());
    }

    private RequirementEvidenceRegister fragmentRegister(String original, ArchitectureFragmentMatch fragment, List<Edge> edges,
                                                         Map<String, List<RequirementNodeAssessment>> assessments) {
        var sources = edges.stream().map(e -> new SourceAssessment(e.contribution().source(),
                List.of(e.contribution()), "Review", "")).toList();
        var review = new RelationSearchReport(1, StableIdentityHash.sha256(original), "test", sources,
                new Result(edges, List.of(), List.of(), 0, 0, 0), 2, 2, 1, List.of(), "");
        var inventory = RequirementEvidenceRegister.freeze(original, assessments, review, "");
        var result = new RequirementEvidenceRegister(inventory.version(), inventory.sourceSha256(), inventory.passages(),
                inventory.witnesses(), inventory.stopReason(), inventory.duties(), List.of(), List.of(fragment));
        result.requireSource(original);
        return result;
    }

    @Test void signatureRequirementSurvivesALineBreakInTheSource() {
        String source = "Die unterzeichnete Entscheidung\n der Leitung bewirkt den Zuschlag.";
        assertOpen(register(source, "documentedAward", "Leitung", "Entscheidung", "Zuschlag erteilt"));
    }

    @Test void awardCannotConsumeADecisionWhoseSignedStateWasLost() {
        String source = "Die unterzeichnete Entscheidung der Leitung bewirkt den Zuschlag.";
        assertOpen(register(source, "documentedAward", "Leitung", "Entscheidung",
                List.of("Entscheidung unterzeichnet", "Entscheidung nicht unterzeichnet", "Zuschlag erteilt"),
                RequirementNodeAssessment.EvidenceStatus.SUPPORTED));
    }

    @Test void sameClauseContradictionRemainsAConflictWithoutAProvenTransfer() {
        String source = "The panel submits the report to the director.";
        var inventory = register(source, "reportSubmission", "panel", "report", "prepared", "report prepared",
                RequirementNodeAssessment.EvidenceStatus.CONFLICT);
        var duty = inventory.duties().stream().filter(d -> d.state() == RequirementDuty.State.CONFLICT).findFirst().orElseThrow();
        var step = inventory.getWorkflowSteps().getFirst();
        assertEquals(RequirementDuty.State.CONFLICT, step.modelState());
        assertEquals(duty.witnessIndices(), step.witnesses());
        assertTrue(step.witnesses().stream().allMatch(i -> inventory.witnesses().get(i).state() == RequirementEvidenceRegister.State.CONFLICT));
        assertEquals(RequirementDuty.State.CONFLICT, inventory.select(Set.of("start")).getWorkflowSteps().getFirst().modelState());
        assertOpen(register(source, "reportSubmission", "director", "report", "prepared", "report prepared",
                RequirementNodeAssessment.EvidenceStatus.CONFLICT));
    }

    private static void assertOpen(RequirementEvidenceRegister inventory) {
        assertEquals(1, inventory.getWorkflowSteps().size());
        var step = inventory.getWorkflowSteps().getFirst();
        assertEquals(RequirementDuty.State.OPEN, step.modelState());
        assertTrue(step.witnesses().isEmpty());
    }

    private RequirementEvidenceRegister register(String source, String role, String actor, String object, String output) {
        return register(source, role, actor, object, "prepared", output, RequirementNodeAssessment.EvidenceStatus.SUPPORTED);
    }

    private RequirementEvidenceRegister register(String source, String role, String actor, String object,
            String intermediate, String output, RequirementNodeAssessment.EvidenceStatus status) {
        return register(source, role, actor, object, List.of(intermediate, output), status);
    }

    private RequirementEvidenceRegister register(String source, String role, String actor, String object,
            List<String> outputs, RequirementNodeAssessment.EvidenceStatus status) {
        return register(source, role, actor, object, outputs, status, null);
    }

    private RequirementEvidenceRegister register(String source, String role, String actor, String object,
            List<String> outputs, RequirementNodeAssessment.EvidenceStatus status, Handoff.Branch branch) {
        return register(source, role, actor, object, outputs, status, branch, "COMMUNICATES_WITH", Direction.OUTGOING);
    }

    private RequirementEvidenceRegister register(String source, String role, String actor, String object,
            List<String> outputs, RequirementNodeAssessment.EvidenceStatus status, Handoff.Branch branch,
            String type, Direction direction) {
        String quote = source.substring(0, source.length() - 1);
        var claim = new RequirementNodeAssessment(quote, List.of(RequirementNodeAssessment.SubjectKind.PROCESS),
                List.of(RequirementNodeAssessment.RequirementKind.FUNCTIONAL), RequirementNodeAssessment.ContributionType.PROVIDES,
                status, RequirementNodeAssessment.EvidenceBasis.EXPLICIT,
                RequirementNodeAssessment.Necessity.REQUIRED, RequirementNodeAssessment.Scope.DELIVERY, "", "checked", "", null,
                new RequirementDuty.Claim(quote, RequirementDuty.Kind.FUNCTION, actor, object, branch == null ? "" : branch.conditionQuote(), "Show the end state"));
        var nodes = java.util.stream.IntStream.rangeClosed(0, outputs.size()).mapToObj(index -> {
            String id = index == 0 ? "start" : index == outputs.size() ? "end" : index == 1 ? "middle" : "step-" + index;
            return new Node(id, "r", id, "", false);
        }).toList();
        var edges = java.util.stream.IntStream.range(0, outputs.size()).mapToObj(index -> edge(quote, actor, object,
                nodes.get(index), nodes.get(index + 1), index == 0 ? Handoff.Position.START
                        : index == outputs.size() - 1 ? Handoff.Position.END : Handoff.Position.INTERMEDIATE,
                index == 0 ? "requested" : outputs.get(index - 1), outputs.get(index), branch, type, direction)).toList();
        var sources = edges.stream().map(e -> new SourceAssessment(e.contribution().source(),
                List.of(e.contribution()), "Transfer", "")).toList();
        var report = new RelationSearchReport(1, StableIdentityHash.sha256(source), "test", sources,
                new Result(edges, List.of(), List.of(), 0, 0, 0), nodes.size(), nodes.size(), 1, List.of(), "");
        var inventory = RequirementEvidenceRegister.freeze(source, Map.of("start", List.of(claim)), report, "");
        assertTrue(inventory.duties().stream().anyMatch(d -> d.state() == (status == RequirementNodeAssessment.EvidenceStatus.CONFLICT
                ? RequirementDuty.State.CONFLICT : branch == null ? RequirementDuty.State.DESIGN_SUPPORTED : RequirementDuty.State.CONDITIONAL)));
        var span = new SourceSpan(0, source.length(), source);
        var fragment = new ArchitectureFragmentMatch(Set.of("reportSubmission", "documentedAward", "returnForRevision").contains(role) ? "PROCUREMENT_AWARD" : "BACKGROUND_JOB",
                ArchitectureFragmentMatch.VERSION, ArchitectureFragmentMatch.Status.SUGGESTED,
                List.of(new ArchitectureFragmentMatch.Role("artifact", false, ArchitectureFragmentMatch.Finding.PRESENT, span),
                        new ArchitectureFragmentMatch.Role(role, false, ArchitectureFragmentMatch.Finding.PRESENT, span, "artifact")),
                List.of(new ArchitectureFragmentMatch.Binding("start", "d0c17a51-57f5-4a7c-876f-295082714f65", "artifact")), List.of());
        var result = new RequirementEvidenceRegister(inventory.version(), inventory.sourceSha256(), inventory.passages(), inventory.witnesses(),
                inventory.stopReason(), inventory.duties(), List.of(), List.of(fragment));
        result.requireSource(source);
        return result;
    }

    private Edge edge(String quote, String actor, String object, Node from, Node to, Handoff.Position position, String input, String output, Handoff.Branch branch, String type, Direction direction) {
        var handoff = new Handoff(quote, actor, object, input, output, to.id(), type, direction, Direction.OUTGOING, position, branch);
        var decision = new Decision(to.id(), Outcome.VERIFIED, "Transform", quote, Necessity.REQUIRED, "", "", "Checked", "")
                .withHandoffConfirmation(true);
        return new Edge(new Contribution(from, "Transfer", quote, branch == null ? "" : branch.conditionQuote(), handoff), to, type, direction, decision);
    }
}
