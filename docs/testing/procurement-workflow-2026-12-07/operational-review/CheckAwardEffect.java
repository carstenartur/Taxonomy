import com.taxonomy.dto.ProcurementWorkflowDesign;
import com.taxonomy.dto.ProcurementWorkflowDesign.Path;
import com.taxonomy.dto.ProcurementWorkflowDesign.Proposal;
import com.taxonomy.dto.ProcurementWorkflowDesign.Review;
import com.taxonomy.dto.ProcurementWorkflowDesign.State;
import com.taxonomy.dto.ProcurementWorkflowDesign.Transition;
import com.taxonomy.dto.RequirementEvidenceRegister;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/** Retains the genuine source ledger and favourable review while challenging the meaning of the decision. */
public class CheckAwardEffect {
    public static void main(String[] args) throws Exception {
        var json = JsonMapper.builder().build();
        var snapshot = json.readTree(Files.readAllBytes(java.nio.file.Path.of(args[0])));
        var result = json.readTree(Files.readAllBytes(java.nio.file.Path.of(args[1])));
        var base = json.treeToValue(snapshot.at("/analysis/requirementEvidence"), RequirementEvidenceRegister.class);
        base.requireSource(Files.readString(java.nio.file.Path.of(args[2])));
        var recorded = json.treeToValue(result.required("operationalDesign"), ProcurementWorkflowDesign.class);
        var outcomes = new LinkedHashMap<String, String>();
        for (var intermediate : List.of(State.DECISION_TO_AWARD_RECORDED, State.DECISION_RECORDED,
                State.DECISION_TO_REJECT_RECORDED, State.DECISION_TO_AWARD_SIGNED)) {
            for (var effect : List.of(State.AWARD_GRANTED, State.AWARD_CONFIRMED)) {
                var decision = recorded.proposal().decision();
                var first = decision.steps().getFirst();
                var last = decision.steps().getLast();
                var transitions = List.of(new Transition(first.fromCode(), first.toCode(), first.input(), intermediate),
                        new Transition(last.fromCode(), last.toCode(), intermediate, effect));
                var altered = new Path(decision.actorQuote(), decision.objectQuote(), decision.recipientQuote(),
                        decision.conditionQuote(), decision.conditionHolds(), decision.mandatoryWhenApplicable(), transitions);
                var proposal = new Proposal(altered, recorded.proposal().revision(), recorded.proposal().rationale());
                var protocol = recorded.review().protocol();
                // Compute the correct identity even for the incorrect alternative to exercise the semantic gate.
                var id = ProcurementWorkflowDesign.proposalId(recorded.context(), recorded.participants(), proposal, protocol);
                var review = new Review(recorded.review().decision(), recorded.review().revision(), id, protocol);
                var design = new ProcurementWorkflowDesign(recorded.context(), recorded.participants(), proposal, review);
                var ledger = new RequirementEvidenceRegister(RequirementEvidenceRegister.CURRENT_VERSION, base.sourceSha256(),
                        base.passages(), base.witnesses(), base.stopReason(), base.duties(), base.externalHandoffs(),
                        base.architectureFragments(), design);
                String status = ledger.getWorkflowSteps().stream().filter(step -> step.role().equals("documentedAward"))
                        .findFirst().orElseThrow().modelState().name();
                outcomes.put(intermediate + " -> " + effect, status);
                boolean accepted = intermediate == State.DECISION_TO_AWARD_RECORDED && effect == State.AWARD_GRANTED;
                if (!status.equals(accepted ? "DESIGN_SUPPORTED" : "OPEN")) throw new AssertionError(outcomes);
            }
        }
        System.out.println(json.writerWithDefaultPrettyPrinter().writeValueAsString(outcomes));
    }
}
