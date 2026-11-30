package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.service.AiPromptBudgetPolicy;
import com.taxonomy.analysis.service.LlmService;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;
import java.util.*;
import static com.taxonomy.dto.RelationSearchModel.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Compiles unchanged against the pre-fix production API for a meaningful RED run. */
class FreshRelationSchedulingRegressionTest {
    @Test void freshAdmissionReachesAnotherSourceAndTypeBeforeTheFirstSubtreeFinishes() {
        String original = "Two independent services read records and store results.";
        var sourceA = new Node("service-a", "CR", "First service", "Reads and stores records", false);
        var sourceB = new Node("service-b", "CR", "Second service", "Independently reads and stores records", false);
        var roots = List.of(new Node("CP", "CP", "Capabilities", "Capability categories", true),
                new Node("CR", "CR", "Services", "Service categories", true),
                new Node("IP", "IP", "Information", "Information categories", true));
        var catalogue = new RequirementRelationSearch.InputCatalogue() {
            public Node find(String id) { return id.equals(sourceA.id()) ? sourceA : id.equals(sourceB.id()) ? sourceB : null; }
            public List<Node> roots() { return roots; }
            public List<Node> children(Node n) {
                return List.of(new Node(n.id() + "-child", n.root(), "More specific category", "Specific descendants", true));
            }
        };
        var llm = mock(LlmService.class);
        when(llm.isMockMode()).thenReturn(true);
        var service = new RequirementRelationSearchService(null, new RelationCompatibilityMatrix(), llm,
                mock(AiPromptBudgetPolicy.class));
        RequirementRelationSearch.Options options = ReflectionTestUtils.invokeMethod(service, "executionOptions",
                new RelationSearchBudgetSettings.Snapshot(8, 8, false, 128, 4096), RelationSearchProtocol.Templates.DEFAULT);
        var json = JsonMapper.builder().build();
        var targetQuestions = new ArrayList<Query>();
        var search = new RequirementRelationSearch(catalogue, new RelationCompatibilityMatrix(), prompt -> {
            var input = json.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
            if (input.has("nodes")) {
                var selections = new ArrayList<Map<String, Object>>();
                for (var n : input.path("nodes")) selections.add(Map.of("nodeId", n.path("id").asString(), "outcome", "EXPLICIT",
                        "contributions", List.of(Map.of("text", "read records", "quote", original, "condition", ""),
                                Map.of("text", "store results", "quote", original, "condition", "")),
                        "rationale", "The original names both functions", "question", ""));
                return json.writeValueAsString(Map.of("selections", selections));
            }
            Query query = json.treeToValue(input, Query.class);
            targetQuestions.add(query);
            var decisions = query.candidates().stream().map(n -> new Decision(n.id(),
                    query.contribution().source().id().equals(sourceA.id()) ? Outcome.DESCEND : Outcome.REJECT,
                    "", "", null, "", "", "Fixture navigation decision", "")).toList();
            return json.writeValueAsString(Map.of("decisions", decisions));
        }, () -> {});
        var partial = search.search(original, Map.of(sourceA.id(), 90d, sourceB.id(), 80d), options);
        assertThat(partial.totalCalls()).isEqualTo(8);
        assertThat(partial.isSearchExhausted()).isFalse();
        assertThat(targetQuestions).as("An expensive first subtree must not hold every other source")
                .anyMatch(q -> q.contribution().source().id().equals(sourceB.id()));
        assertThat(targetQuestions.stream().map(Query::type).distinct().toList())
                .as("Fresh planning must serve another independent relation intent before exhausting the first type")
                .hasSizeGreaterThan(1);
        assertThat(partial.result().edges()).isEmpty();
    }
}
