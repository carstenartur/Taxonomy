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

    private static void assertOpen(RequirementEvidenceRegister inventory) {
        assertEquals(1, inventory.getWorkflowSteps().size());
        var step = inventory.getWorkflowSteps().getFirst();
        assertEquals(RequirementDuty.State.OPEN, step.modelState());
        assertTrue(step.witnesses().isEmpty());
    }

    private RequirementEvidenceRegister register(String source, String role, String actor, String object, String output) {
        String quote = source.substring(0, source.length() - 1);
        var claim = new RequirementNodeAssessment(quote, List.of(RequirementNodeAssessment.SubjectKind.PROCESS),
                List.of(RequirementNodeAssessment.RequirementKind.FUNCTIONAL), RequirementNodeAssessment.ContributionType.PROVIDES,
                RequirementNodeAssessment.EvidenceStatus.SUPPORTED, RequirementNodeAssessment.EvidenceBasis.EXPLICIT,
                RequirementNodeAssessment.Necessity.REQUIRED, RequirementNodeAssessment.Scope.DELIVERY, "", "checked", "", null,
                new RequirementDuty.Claim(quote, RequirementDuty.Kind.FUNCTION, actor, object, "", "Show the end state"));
        var start = new Node("start", "r", "start", "", false);
        var middle = new Node("middle", "r", "middle", "", false);
        var end = new Node("end", "r", "end", "", false);
        var edges = List.of(edge(quote, actor, object, start, middle, Handoff.Position.START, "requested", "prepared"),
                edge(quote, actor, object, middle, end, Handoff.Position.END, "prepared", output));
        var sources = edges.stream().map(e -> new SourceAssessment(e.contribution().source(),
                List.of(e.contribution()), "Transfer", "")).toList();
        var report = new RelationSearchReport(1, StableIdentityHash.sha256(source), "test", sources,
                new Result(edges, List.of(), List.of(), 0, 0, 0), 3, 3, 1, List.of(), "");
        var inventory = RequirementEvidenceRegister.freeze(source, Map.of("start", List.of(claim)), report, "");
        assertTrue(inventory.duties().stream().anyMatch(d -> d.state() == RequirementDuty.State.DESIGN_SUPPORTED));
        var span = new SourceSpan(0, source.length(), source);
        var fragment = new ArchitectureFragmentMatch(Set.of("reportSubmission", "documentedAward").contains(role) ? "PROCUREMENT_AWARD" : "BACKGROUND_JOB",
                ArchitectureFragmentMatch.VERSION, ArchitectureFragmentMatch.Status.SUGGESTED,
                List.of(new ArchitectureFragmentMatch.Role("artifact", false, ArchitectureFragmentMatch.Finding.PRESENT, span),
                        new ArchitectureFragmentMatch.Role(role, false, ArchitectureFragmentMatch.Finding.PRESENT, span, "artifact")),
                List.of(new ArchitectureFragmentMatch.Binding("start", "d0c17a51-57f5-4a7c-876f-295082714f65", "artifact")), List.of());
        var result = new RequirementEvidenceRegister(inventory.version(), inventory.sourceSha256(), inventory.passages(), inventory.witnesses(),
                inventory.stopReason(), inventory.duties(), List.of(), List.of(fragment));
        result.requireSource(source);
        return result;
    }

    private Edge edge(String quote, String actor, String object, Node from, Node to, Handoff.Position position, String input, String output) {
        var handoff = new Handoff(quote, actor, object, input, output, to.id(), "PRODUCES", Direction.OUTGOING, Direction.OUTGOING, position);
        var decision = new Decision(to.id(), Outcome.VERIFIED, "Transform", quote, Necessity.REQUIRED, "", "", "Checked", "")
                .withHandoffConfirmation(true);
        return new Edge(new Contribution(from, "Transfer", quote, "", handoff), to, "PRODUCES", Direction.OUTGOING, decision);
    }
}
