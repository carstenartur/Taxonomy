package com.taxonomy.dsl.requirements;

import com.taxonomy.dsl.command.ArchitectureSemanticPatch;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RequirementImpactPathsTest {
    private static final String ID = "PROJECT__REQ-1";
    private static final String TEXT = "Exchange messages during a 72-hour primary identity outage.";
    private static final String MODEL = RequirementRealizationTest.source(TEXT, 1) + """
            element chat type Application {
              title: "Chat";
            }
            element backup type Application {
              title: "Backup";
            }
            element auth type CoreService {
              title: "Emergency identity";
            }
            mapping PROJECT__REQ-1 -> recorder {
              source: "review";
            }
            relation chat SUPPORTS recorder {
              status: accepted;
            }
            relation backup SUPPORTS recorder {
              status: accepted;
            }
            relation chat USES auth {
              status: accepted;
            }
            relation backup USES auth {
              status: accepted;
            }
            """;

    private static List<RequirementImpactPaths.Candidate> paths(String model) {
        var result = RequirementImpactPaths.discover(ArchitectureSemanticPatch.index(model));
        assertThat(result.truncated()).isFalse();
        return result.candidates().stream().filter(c -> "auth".equals(c.elementId())).toList();
    }

    @Test void onlyExplicitlyReviewedPathsBindTheDecisionEvenWhenAlternativesSurvive() {
        var candidates = paths(MODEL);
        assertThat(candidates).hasSize(2);
        assertThat(RequirementRealization.evaluate(MODEL, ID).state()).isEqualTo(RequirementRealization.State.OPEN);
        var chosen = candidates.stream().filter(c -> c.dependencyIds().contains("relation:chat USES auth"))
                .findFirst().orElseThrow();
        assertThat(chosen.dependencyIds()).containsExactly("mapping:PROJECT__REQ-1 -> recorder",
                "relation:chat SUPPORTS recorder", "relation:chat USES auth");
        var selected = new ArrayList<>(chosen.dependencyIds());
        selected.addAll(List.of("element:recorder", "element:chat", "element:auth"));
        var reviewed = RequirementRealization.record(MODEL, ID, new RequirementRealization.Review(1,
                RequirementRealization.textHash(TEXT), "COMPLETE", "REVIEW", "reviewer", Instant.EPOCH,
                "Reviewed chat path", selected));
        var index = ArchitectureSemanticPatch.index(reviewed);
        var changed = ArchitectureSemanticPatch.replace(reviewed, index.get("relation:chat USES auth"), null);
        assertThat(paths(changed)).hasSize(1);
        var assessment = RequirementRealization.evaluate(changed, ID);
        assertThat(assessment.state()).isEqualTo(RequirementRealization.State.REVIEW_REQUIRED);
        assertThat(assessment.changedDependencies()).containsExactly("relation:chat USES auth");
        var unrelated = ArchitectureSemanticPatch.replace(reviewed, index.get("relation:backup USES auth"), null);
        assertThat(RequirementRealization.evaluate(unrelated, ID).state()).isEqualTo(RequirementRealization.State.COMPLETE);
    }

    @Test void rejectsReverseInferenceAndLabelsUnacceptedRelations() {
        assertThat(paths(MODEL.replace("chat USES auth", "auth USES chat"))).hasSize(1);
        assertThat(paths(MODEL.replace("SUPPORTS", "RELATED_TO"))).isEmpty();
        assertThat(paths(MODEL.replace("status: accepted", "status: proposed")))
                .hasSize(2).allMatch(RequirementImpactPaths.Candidate::includesUnacceptedRelation);
        assertThat(paths(MODEL.replace("source: \"review\";", "x-origin: \"FRAGMENT_PROPOSAL\";"))).isEmpty();
    }
}
