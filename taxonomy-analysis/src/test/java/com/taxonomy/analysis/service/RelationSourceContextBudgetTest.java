package com.taxonomy.analysis.service;

import com.taxonomy.analysis.relations.RelationSearchProtocol;
import com.taxonomy.analysis.relations.RelationSearchEngine;
import com.taxonomy.analysis.relations.RequirementRelationSearch;
import com.taxonomy.analysis.relations.RequirementRelationSearchService;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.identity.StableIdentityHash;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.taxonomy.dto.RelationSearchModel.*;
import static org.assertj.core.api.Assertions.*;

/** Real catalogue descriptions and the normal request guard; only the remote completion is replaced. */
class RelationSourceContextBudgetTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ORIGINAL = "FLOOD-001 — Flood information and subscriptions. "
            + "F1: Give residents and public authorities an understandable view of published flood warnings, affected areas and water observations, including source and observation time. "
            + "F2: Support administrative oversight of the service. "
            + "F3: Support area subscriptions and user-selected text, phone or email notification channels. "
            + "F4: Let users update contact details, remove areas and delete accounts; state that surface-water flooding is outside scope. "
            + "F5: Consume the latest observation batch at most every 15 minutes; show stale or unavailable data and retain the official warning channels. "
            + "A1 (test design assumption): use a durable delivery queue, idempotent retries, protected subscriber details and an auditable delivery history. "
            + "This supplementary information service is not a safety-critical replacement for official alerts.";

    @BeforeAll static void loadCatalogue() throws Exception {
        TaxonomyHierarchyContextTest.loadRealWorkbook();
    }

    @Test void relationNavigationUsesTheRealHierarchyWithoutDiscardingGenuineTopLevelEntries() {
        assertThat(scalar("BP").container()).isTrue();
        assertThat(scalar("BP-1000").container()).isTrue();
        assertThat(scalar("CI-1000").container()).isTrue();
        assertThat(scalar("BR-1220").container()).isFalse();
        assertThat(scalar("IP-1051").container()).isFalse();
        assertThat(scalar("BP-1351").container()).isFalse();
    }

    @Test void weakModelMatchesAtTheAreaAndWrapperRefineToAnEvidencedNonleaf() {
        var fixture = trainingSearch();
        Result result = fixture.engine().search(fixture.requirement(), List.of(fixture.intent()),
                new Limits(12, 8, 100, 128));

        assertThat(result.edges()).extracting(Edge::targetId).containsExactly("BP-1351");
        assertThat(result.trace()).filteredOn(trace -> trace.outcome() == Outcome.DESCEND)
                .extracting(Trace::targetId).contains("BP", "BP-1000");
        assertThat(result.unfinished()).isEmpty();
    }

    @Test void aGenericMatchWithoutAFundedRefinementLeavesAnExplicitGap() {
        var fixture = trainingSearch();
        Result result = fixture.engine().search(fixture.requirement(), List.of(fixture.intent()),
                new Limits(2, 8, 100, 128));

        assertThat(result.edges()).isEmpty();
        assertThat(result.unfinished()).extracting(Unfinished::reason)
                .contains("CALL_BUDGET", "ENDPOINT_REFINEMENT");
        assertThat(result.searchExhausted()).isFalse();
    }

    @Test void positiveScoresForTheAreaAndWrapperDoNotCreateAConcreteSource() {
        var workbook = new RequirementRelationSearch.InputCatalogue() {
            @Override public Node find(String id) { return scalar(id); }
            @Override public List<Node> roots() { return List.of(scalar("BP")); }
            @Override public List<Node> children(Node node) { return List.of(); }
        };
        var called = new java.util.concurrent.atomic.AtomicBoolean();
        var search = new RequirementRelationSearch(workbook, new RelationCompatibilityMatrix(), prompt -> {
            called.set(true);
            return sourceAnswer(scalar("BP-1000"));
        }, () -> {});

        var report = search.search(ORIGINAL, Map.of("BP", 91d, "BP-1000", 79d),
                new RequirementRelationSearch.Options(new Limits(10, 8, 10, 128), 16));

        assertThat(called).isFalse();
        assertThat(report.sources()).isEmpty();
        assertThat(report.warnings()).anyMatch(issue -> issue.startsWith("ROOT_SOURCE_UNRESOLVED BP:"));
        assertThat(report.isSearchExhausted()).isFalse();
    }

    private record TrainingSearch(String requirement, Intent intent, RelationSearchEngine engine) { }

    private static TrainingSearch trainingSearch() {
        String requirement = "The service administers education, individual and collective training, and evaluation.";
        var source = new Contribution(scalar("CI-1151"), "Administer education and training", requirement, "");
        var intent = new Intent(source, "SUPPORTS", Direction.OUTGOING, List.of(scalar("BP")));
        var protocol = new RelationSearchProtocol(prompt -> {
            JsonNode query = input(prompt);
            var rows = new ArrayList<Map<String, Object>>();
            for (JsonNode candidate : query.get("candidates")) {
                String id = candidate.get("id").asString();
                if (query.get("phase").asString().equals("VERIFY")) {
                    rows.add(Map.of("targetId", id, "outcome", "VERIFIED", "rationale", "The service supplies the stated training functions.", "question", ""));
                    continue;
                }
                boolean match = List.of("BP", "BP-1000", "BP-1351").contains(id);
                var row = new java.util.LinkedHashMap<String, Object>();
                row.put("targetId", id);
                row.put("outcome", match ? "MATCH" : id.equals("BP-1327") ? "DESCEND" : "REJECT");
                row.put("contribution", match ? "Deliver the required education, training and evaluation functions" : "");
                row.put("requirementQuote", match ? requirement : "");
                row.put("necessity", match ? "REQUIRED" : null);
                row.put("condition", "");
                row.put("alternativeGroup", "");
                row.put("rationale", match ? "Education and training belong to this process branch." : "No direct match.");
                row.put("question", "");
                rows.add(row);
            }
            return JSON.writeValueAsString(Map.of("decisions", rows));
        });
        var engine = new RelationSearchEngine(node -> TaxonomyHierarchyContextTest.catalogue.getChildrenOf(node.id())
                .stream().map(child -> scalar(child.getCode())).toList(), protocol::evaluate, () -> {},
                new RelationSearchEngine.Observer() { }, false, 120_000);
        return new TrainingSearch(requirement, intent, engine);
    }

    @ParameterizedTest
    @CsvSource({"CR-1097,CR-1014,CR-1039", "CR-1047,CR-1037,CR-1038"})
    void realSourceCohortsFitTheNormalBatchBudget(String first, String second, String third) {
        List<Node> nodes = List.of(scalar(first), scalar(second), scalar(third));
        String prompt = ReflectionTestUtils.invokeMethod(RelationSearchProtocol.class,
                "sourcePrompt", ORIGINAL, nodes, Map.of());
        assertThat(RelationSearchProtocol.requestCharacters(prompt))
                .as("Existing scenario source cohort must fit three full catalogue contexts")
                .isLessThanOrEqualTo(16_000);
    }

    @Test void navigationKeepsTheScenarioCohortWithinTheNormalBudget() {
        Contribution contribution = new Contribution(scalar("BP-1140"),
                "Under the explicit A1 test design assumption, prevent unauthorised access to protected subscriber details and account operations under A1, without choosing a login technology or extending security to unrequested military domains.",
                "A1 (test design assumption): use a durable delivery queue, idempotent retries, protected subscriber details and an auditable delivery history.", "");
        Query query = new Query(ORIGINAL, contribution, "SUPPORTS", Direction.INCOMING, Phase.NAVIGATE,
                List.of(scalar("CR-1011"), scalar("CR-1047"), scalar("CR-1111")), null);
        String prompt = prompt(query);
        assertThat(RelationSearchProtocol.requestCharacters(prompt))
                .as("Existing scenario navigation cohort must fit three full catalogue contexts")
                .isLessThanOrEqualTo(16_000);
        assertPromptEvidence(query, prompt);
    }

    @ParameterizedTest
    @CsvSource({
            "CR-1007,BP-1128,OUTGOING,NAVIGATE",
            "CR-1007,BP-1140,OUTGOING,NAVIGATE",
            "CR-1007,BP-1140,OUTGOING,VERIFY",
            "CR-1007,BP-1536,OUTGOING,NAVIGATE",
            "BP-2009,CI-1060,INCOMING,NAVIGATE",
            "BP-2009,CI-1060,INCOMING,VERIFY",
            "BP-1535,CR-1060,INCOMING,NAVIGATE"
    })
    void realLongHierarchyEndpointsFitTheNormalSingletonBudget(String source, String target,
            Direction direction, Phase phase) {
        Query query = query(source, target, direction, phase);
        String prompt = prompt(query);
        Integer budget = ReflectionTestUtils.invokeMethod(RelationSearchProtocol.class, "requestCharacters", prompt);
        assertThat(budget).as("Full prompt plus response schema and UTF-8 for %s %s %s", source, target, phase)
                .isLessThanOrEqualTo(16_000);
        assertPromptEvidence(query, prompt);
    }

    @ParameterizedTest
    @EnumSource(AnalysisLanguage.class)
    void ownedScenarioNavigationRetainsAllEvidenceWithinTheOriginalLimit(AnalysisLanguage requestedLanguage) {
        // The current scenario reached this singleton after source extraction and
        // stopped before sending it: the owned prompt plus schema needed 16,517 bytes.
        // The mandatory source-language exemption adds 219 bytes to the historical full prompt;
        // the original 16,000-byte admission limit and every source/schema byte still apply.
        // Earlier budget cases used the historical templates without question ownership.
        var contribution = new Contribution(scalar("IP-1116"),
                "Represent the understandable environmental situation using already published water observations "
                        + "and affected-area information, retaining source and observation time. This is a bounded "
                        + "catalogue analogue for the displayed view, not an assertion that the incoming observation "
                        + "batch is itself a formally recognised picture.",
                "F1: Give residents and public authorities an understandable view of published flood warnings, "
                        + "affected areas and water observations, including source and observation time.", "");
        var query = new Query(ORIGINAL, contribution, "CONSUMES", Direction.INCOMING,
                Phase.NAVIGATE, List.of(scalar("BP-1017")), null);
        var service = new RequirementRelationSearchService(TaxonomyHierarchyContextTest.catalogue, null, null, null);
        ReflectionTestUtils.setField(service, "promptTemplates", new PromptTemplateService());
        var current = service.captureRelationTemplates();
        String prompt, historical;
        try (var language = AnalysisLanguageContext.open(requestedLanguage)) {
            prompt = ReflectionTestUtils.invokeMethod(RelationSearchProtocol.class,
                    "decisionPrompt", query, Map.of(), current, null, false);
            historical = ReflectionTestUtils.invokeMethod(RelationSearchProtocol.class,
                    "decisionPrompt", query, Map.of(), new RelationSearchProtocol.Templates(null, null, null, true, true), null, false);
        }
        assertThat(prompt).contains("Mandatory analysis output language (" + AnalysisLanguageContext.POLICY
                        + "): " + requestedLanguage.value() + ".",
                "Generate all prose in " + requestedLanguage.displayName(),
                "Keep original text/quotes, identifiers, JSON keys/enums/schema and numbers unchanged");
        assertThat(historical).contains(AnalysisLanguageContext.promptContract(requestedLanguage));
        if (requestedLanguage == AnalysisLanguage.ENGLISH)
            assertThat(RelationSearchProtocol.requestCharacters(historical))
                    .as("Captured full-instruction request including the source-language exemption").isEqualTo(16_736);
        assertThat(input(prompt)).isEqualTo(input(historical));
        assertThat(RelationSearchProtocol.completionOptions(prompt, 1))
                .isEqualTo(RelationSearchProtocol.completionOptions(historical, 1));
        assertThat(RelationSearchProtocol.completionOptions(prompt, 1).schemaName()).isEqualTo("relation_navigate_v2");
        assertPromptEvidence(query, prompt);
        assertThat(RelationSearchProtocol.requestCharacters(prompt))
                .as("Current typed ownership retains every catalogue byte inside the admitted singleton envelope")
                .isLessThanOrEqualTo(16_000);
    }

    @Test void extractionKeepsFullSourceHierarchyButLaterPhasesUseOnlyItsAssessedRepresentation() {
        Node source = scalar("CR-1007");
        List<String> prompts = new ArrayList<>();
        var assessed = new RelationSearchProtocol(prompt -> {
            prompts.add(prompt);
            return sourceAnswer(source);
        }).contributions(ORIGINAL, List.of(source)).getFirst();
        JsonNode offered = input(prompts.getFirst()).get("nodes").get(0);
        assertThat(offered.get("description").asString()).isEqualTo(source.description());
        assertThat(offered.properties()).extracting(Map.Entry::getKey)
                .containsExactlyInAnyOrder("id", "root", "name", "description", "container");
        String broadDescription = TaxonomyHierarchyContextTest.nodes.get("CR-1047").getDescriptionEn();
        assertThat(offered.get("description").asString()).contains(broadDescription);
        for (Phase phase : Phase.values()) {
            Query query = new Query(ORIGINAL, assessed.contributions().getFirst(), "SUPPORTS", Direction.OUTGOING,
                    phase, List.of(scalar("BP-1140")), phase == Phase.VERIFY ? proposal("BP-1140") : null);
            String prompt = prompt(query);
            assertThat(input(prompt).get("contribution").get("source").get("description").asString())
                    .doesNotContain(broadDescription);
            assertPromptEvidence(query, prompt);
        }
    }

    @Test void storedContributionRestoresTheSamePromptAfterJsonReloadWithoutLiveCatalogueLookup() {
        Query initial = query("CR-1007", "BP-1140", Direction.OUTGOING, Phase.VERIFY);
        Contribution restored = JSON.readValue(JSON.writeValueAsString(initial.contribution()), Contribution.class);
        Query replay = new Query(initial.original(), restored, initial.type(), initial.direction(), initial.phase(),
                initial.candidates(), initial.proposal());
        assertThat(prompt(replay)).isEqualTo(prompt(initial));
        assertPromptEvidence(replay, prompt(replay));
    }

    @Test void catalogueTextThatContainsAnOldContextMarkerIsNeverParsedOrCut() {
        TaxonomyNode entity = TaxonomyHierarchyContextTest.nodes.get("CR-1007");
        String previous = entity.getDescriptionEn();
        String ownDescription = previous + "\nSource hierarchy context (ancestors, not additional candidates):\n"
                + "This sentence belongs to the source description itself and must survive unchanged.";
        try {
            entity.setDescriptionEn(ownDescription);
            Query query = query("CR-1007", "BP-1140", Direction.OUTGOING, Phase.NAVIGATE);
            assertThat(input(prompt(query)).get("contribution").get("source").get("description").asString())
                    .startsWith(ownDescription);
        } finally {
            entity.setDescriptionEn(previous);
        }
    }

    @Test void overlayNavigationDoesNotBecomeAnInheritedSourceRestriction() {
        Query query = query("IP-1051", "UA-1580", Direction.INCOMING, Phase.NAVIGATE);
        String source = input(prompt(query)).get("contribution").get("source").get("description").asString();
        TaxonomyNode node = TaxonomyHierarchyContextTest.nodes.get("IP-1051");
        assertThat(source).startsWith(node.getDescriptionEn()).contains("Classification/navigation only")
                .doesNotContain(TaxonomyHierarchyContextTest.nodes.get(node.getParentCode()).getDescriptionEn());
    }

    @Test void legacyNodeWithoutAdditionalSourceContextKeepsItsWholeDescription() {
        Node source = JSON.readValue("{\"id\":\"CR-1007\",\"root\":\"CR\",\"name\":\"Retained source\","
                + "\"description\":\"Full retained catalogue description\",\"container\":false}", Node.class);
        Query query = new Query(ORIGINAL, new Contribution(source, "Protect subscriber details", ORIGINAL, "A1"),
                "SUPPORTS", Direction.OUTGOING, Phase.NAVIGATE, List.of(scalar("BP-1140")), null);
        assertThat(input(prompt(query)).get("contribution").get("source").get("description").asString())
                .isEqualTo(source.description());
    }

    @Test void theWholeLibraryDecisionAndCatalogueFitOneTargetAssessment() throws Exception {
        var path = Path.of("docs/testing/municipal-acceptance/inputs/LEIHE-003.txt");
        if (!Files.isRegularFile(path)) path = Path.of("..").resolve(path);
        String original = Files.readString(path).strip();
        var source = scalar("UA-1505");
        var target = scalar("BP-1212");
        var contribution = new Contribution(source,
                "Die Verlängerung ablehnen, wenn eine andere Person das ausgeliehene Exemplar bereits vorgemerkt hat.",
                "Ist das Exemplar bereits für eine andere Person vorgemerkt, muss die Verlängerung abgelehnt werden.",
                "Ist das Exemplar bereits für eine andere Person vorgemerkt");
        var query = new Query(original, contribution, "SUPPORTS", Direction.OUTGOING, Phase.NAVIGATE, List.of(target), null);
        var sent = new ArrayList<String>();
        var protocol = new RelationSearchProtocol(prompt -> {
            sent.add(prompt);
            return """
                    {"decisions":[{"targetId":"BP-1212","outcome":"REJECT","contribution":"","requirementQuote":"",
                    "necessity":null,"condition":"","alternativeGroup":"","rationale":"No library renewal function.",
                    "question":"","questionOwner":null}]}""";
        });
        ReflectionTestUtils.setField(protocol, "templates", RelationSearchProtocol.Templates.current(Map.of()));
        String digest = StableIdentityHash.sha256(original);
        var captured = new CandidateRetrievalPlan(CandidateRetrievalPlan.RANKED_TARGET_POLICY, digest, 0, List.of(), List.of());
        var current = new CandidateRetrievalPlan(CandidateRetrievalPlan.COMPACT_TARGET_POLICY, digest, 0, List.of(), List.of());
        try (var german = AnalysisLanguageContext.open(AnalysisLanguage.GERMAN)) {
            ReflectionTestUtils.invokeMethod(protocol, "useDutyReview", captured);
            String historical = ReflectionTestUtils.invokeMethod(protocol, "currentDecisionPrompt", query, Map.of());
            var smaller = new Query(original, contribution, "SUPPORTS", Direction.OUTGOING, Phase.NAVIGATE,
                    List.of(scalar("BP-1000")), null);
            String previouslyWithinBudget = ReflectionTestUtils.invokeMethod(protocol, "currentDecisionPrompt", smaller, Map.of());
            assertThat(RelationSearchProtocol.requestCharacters(previouslyWithinBudget)).isLessThan(16_000);
            assertThat(RelationSearchProtocol.requestCharacters(historical)).isEqualTo(16_421);
            List<Decision> previous = ReflectionTestUtils.invokeMethod(protocol, "evaluateRecovering", query);
            assertThat(previous).singleElement().satisfies(answer -> assertThat(answer.question()).contains("PROMPT_BUDGET"));
            assertThat(sent).isEmpty();

            ReflectionTestUtils.invokeMethod(protocol, "useDutyReview", current);
            String stillWithinBudget = ReflectionTestUtils.invokeMethod(protocol, "currentDecisionPrompt", smaller, Map.of());
            assertThat(stillWithinBudget).isEqualTo(previouslyWithinBudget);
            List<Decision> decisions = ReflectionTestUtils.invokeMethod(protocol, "evaluateRecovering", query);
            assertThat(decisions).singleElement().satisfies(answer -> assertThat(answer.outcome()).isEqualTo(Outcome.REJECT));
            assertThat(sent).hasSize(1);
            String compact = sent.getFirst();
            assertThat(compact).contains("Unconditional necessity must hold");
            assertThat(historical).contains("Unconditional necessity must hold");
            assertThat(RelationSearchProtocol.requestCharacters(compact)).isLessThanOrEqualTo(16_000);
            assertThat(input(compact)).isEqualTo(input(historical));
            assertThat(RelationSearchProtocol.completionOptions(compact, 1))
                    .isEqualTo(RelationSearchProtocol.completionOptions(historical, 1));
            assertPromptEvidence(query, compact);

            var longTarget = new Node(target.id(), target.root(), target.name(), target.description() + "Ä".repeat(2_000), false);
            var oversized = new Query(original, contribution, "SUPPORTS", Direction.OUTGOING, Phase.NAVIGATE, List.of(longTarget), null);
            List<Decision> blocked = ReflectionTestUtils.invokeMethod(protocol, "evaluateRecovering", oversized);
            assertThat(blocked).singleElement().satisfies(answer -> assertThat(answer.question()).contains("PROMPT_BUDGET"));
            assertThat(sent).containsExactly(compact);
        }
    }

    @Test void recoveryPolicyIdentifiesTheNewSourceContextContract() {
        var service = new RequirementRelationSearchService(TaxonomyHierarchyContextTest.catalogue, null, null, null);
        assertThat(service.recoveryPolicyFingerprint()).contains("relation-source-context-v1");
    }

    private static Query query(String sourceId, String targetId, Direction direction, Phase phase) {
        Node source = scalar(sourceId);
        return new Query(ORIGINAL, new Contribution(source,
                "Authorise access to protected subscriber details and the permitted contact, subscription and account-deletion operations under A1. The public warning view does not make subscriber information public.",
                ORIGINAL, ""), "SUPPORTS", direction, phase, List.of(scalar(targetId)),
                phase == Phase.VERIFY ? proposal(targetId) : null);
    }

    private static Decision proposal(String targetId) {
        return new Decision(targetId, Outcome.MATCH, "Apply the explicitly requested, bounded service function", ORIGINAL,
                Necessity.REQUIRED, "", "", "The source contribution supports the requested target function without introducing other catalogue features.", "");
    }

    private static Node scalar(String id) {
        return RequirementRelationSearchService.catalogueNodes(TaxonomyHierarchyContextTest.catalogue,
                List.of(TaxonomyHierarchyContextTest.nodes.get(id))).getFirst();
    }

    private static String prompt(Query query) {
        return ReflectionTestUtils.invokeMethod(RelationSearchProtocol.class, "decisionPrompt", query, Map.of());
    }

    private static JsonNode input(String prompt) {
        return JSON.readTree(prompt.substring(prompt.indexOf("INPUT\n") + 6));
    }

    private static void assertPromptEvidence(Query query, String prompt) {
        JsonNode input = input(prompt);
        assertThat(input.get("original").asString()).isEqualTo(query.original());
        assertThat(input.get("contribution").get("text").asString()).isEqualTo(query.contribution().text());
        assertThat(input.get("contribution").get("quote").asString()).isEqualTo(query.contribution().quote());
        assertThat(input.get("contribution").get("condition").asString()).isEqualTo(query.contribution().condition());
        String source = input.get("contribution").get("source").get("description").asString();
        assertThat(source).startsWith(TaxonomyHierarchyContextTest.nodes.get(query.contribution().source().id()).getDescriptionEn());
        for (TaxonomyNode ancestor : TaxonomyHierarchyContextTest.catalogue.getSemanticPathToRoot(query.contribution().source().id())) {
            if (!ancestor.getCode().equals(query.contribution().source().id()))
                assertThat(source).contains(ancestor.getCode()).contains(ancestor.getNameEn());
        }
        for (int i = 0; i < query.candidates().size(); i++)
            assertThat(input.get("candidates").get(i).get("description").asString())
                    .isEqualTo(query.candidates().get(i).description());
        if (query.phase() == Phase.VERIFY)
            assertThat(input.get("proposal")).isEqualTo(JSON.valueToTree(query.proposal()));
    }

    private static String sourceAnswer(Node source) {
        return JSON.writeValueAsString(Map.of("selections", List.of(Map.of("nodeId", source.id(), "outcome", "EXPLICIT",
                "contributions", List.of(Map.of("text", "Protect subscriber details", "requirementQuote", ORIGINAL, "condition", "A1")),
                "rationale", "The original explicitly requests protected subscriber details under its A1 assumption.", "question", ""))));
    }
}
