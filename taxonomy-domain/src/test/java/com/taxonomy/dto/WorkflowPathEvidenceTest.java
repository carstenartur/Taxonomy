package com.taxonomy.dto;

import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.identity.StableIdentityHash;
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
                index == 0 ? "requested" : outputs.get(index - 1), outputs.get(index), branch)).toList();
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

    private Edge edge(String quote, String actor, String object, Node from, Node to, Handoff.Position position, String input, String output, Handoff.Branch branch) {
        var handoff = new Handoff(quote, actor, object, input, output, to.id(), "PRODUCES", Direction.OUTGOING, Direction.OUTGOING, position, branch);
        var decision = new Decision(to.id(), Outcome.VERIFIED, "Transform", quote, Necessity.REQUIRED, "", "", "Checked", "")
                .withHandoffConfirmation(true);
        return new Edge(new Contribution(from, "Transfer", quote, branch == null ? "" : branch.conditionQuote(), handoff), to, "PRODUCES", Direction.OUTGOING, decision);
    }
}
