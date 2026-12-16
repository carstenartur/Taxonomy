package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static com.taxonomy.analysis.relations.RequirementRelationSearchContract.*;
import static com.taxonomy.dto.RelationSearchModel.*;
import static org.assertj.core.api.Assertions.assertThat;

class CandidateRelationReviewTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Node PROCESS_ROOT = new Node("BP", "BP", "Business processes", "Catalogue category", true);
    private static final Node PEER = new Node("second-process", "BP", "Inspect evidence", "A second process", false);
    private static final Node OTHER = new Node("other-record", "IP", "Another record", "Independent record", false);
    private static final Node FOREIGN = new Node("unselected", "CR", "Unselected target", "Out of scope", false);

    @Test
    void localAndFrozenCandidateReviewOfferOnlyEndpointDecisionsAndStillVerifyMatches() {
        var templates = RelationSearchProtocol.Templates.current(Map.of());
        var options = new RequirementRelationSearch.Options(OPTIONS.limits(), 16, 16_000, null, null, templates);
        var codes = List.of(SOURCE.id(), TARGET.id(), OTHER.id());
        var roots = Set.of("BP", "IP");
        var engine = engine(prompt -> {
            var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
            if (input.has("nodes")) return candidateAnswer(prompt);
            String schema = JSON.writeValueAsString(RelationSearchProtocol.completionOptions(prompt, 1024).schema());
            assertThat(schema).doesNotContain("DESCEND");
            boolean verify = input.path("phase").asString().equals("VERIFY");
            if (verify) {
                assertThat(input.has("canDescend")).isFalse();
                assertThat(schema).contains("VERIFIED").doesNotContain("MATCH");
            } else {
                assertThat(input.required("canDescend").asBoolean()).isFalse();
                assertThat(prompt).doesNotContain("DESCEND:");
                assertThat(schema).contains("MATCH", "REJECT", "UNRESOLVED").doesNotContain("VERIFIED");
            }
            var decisions = new ArrayList<Decision>();
            for (var node : input.required("candidates")) {
                String id = node.required("id").asString();
                boolean matches = id.equals(TARGET.id()) && input.required("type").asString().equals("CONSUMES");
                decisions.add(matches ? new Decision(id, verify ? Outcome.VERIFIED : Outcome.MATCH,
                        "Read evidence", READ, Necessity.REQUIRED, "", "", "Required input", "")
                        : new Decision(id, Outcome.REJECT, "", "", null, "", "", "Different function", ""));
            }
            return JSON.writeValueAsString(Map.of("decisions", decisions));
        });
        var local = engine.searchCandidates(READ, codes, roots, options, true, Set.of());
        var plan = prepare(engine, codes, roots, true, options);
        var frozen = JSON.readValue(JSON.writeValueAsString(plan), RelationSearchDistribution.Plan.class);
        for (var report : List.of(local, execute(engine, frozen))) {
            assertThat(report.result().edges()).extracting(Edge::targetId).containsExactly(TARGET.id());
            assertThat(report.result().trace()).extracting(Trace::outcome).contains(Outcome.MATCH, Outcome.VERIFIED);
        }
    }

    @Test
    void noDescentForConditionedOrOrdinaryCandidatesAndOnlyTheInvalidDecisionIsRetried() {
        var query = new Query(READ, new Contribution(SOURCE, "Inspect evidence", READ, ""), "CONSUMES",
                Direction.OUTGOING, Phase.NAVIGATE, List.of(TARGET, OTHER), null);
        var sent = new ArrayList<String>();
        var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
            sent.add(prompt);
            return JSON.writeValueAsString(Map.of("decisions", ids.stream().map(id -> new Decision(id,
                    id.equals(TARGET.id()) ? Outcome.DESCEND : Outcome.REJECT, "", "", null, "", "", "Review", "")).toList()));
        }, "test", (step, ids) -> {}, 16_000, RelationSearchProtocol.Templates.current(Map.of()), focus());
        int previousSize = protocol.decisionRequestCharacters(query);
        protocol.useCandidateReview(true);
        int bound = protocol.decisionRequestCharacters(query);
        assertThat(bound).isLessThanOrEqualTo(previousSize);
        var result = protocol.evaluateRecovering(query);
        assertThat(sent).hasSize(2);
        assertThat(RelationSearchProtocol.requestCharacters(sent.getFirst())).isEqualTo(bound);
        for (var prompt : sent) {
            String schema = JSON.writeValueAsString(RelationSearchProtocol.completionOptions(prompt, 1024).schema());
            assertThat(schema).contains("applicability", "MATCH", "REJECT", "UNRESOLVED").doesNotContain("DESCEND");
        }
        assertThat(sent.getLast()).contains("validationErrors").doesNotContain(OTHER.id());
        assertThat(result).extracting(Decision::outcome).containsExactly(Outcome.UNRESOLVED, Outcome.REJECT);
        assertThat(result.getFirst().question()).startsWith("TECHNICAL_ASSESSMENT_FAILURE:");
    }

    @Test
    void historicalPolicyCustomTemplatesAndOrdinaryTreeSearchKeepTheirNavigationContract() {
        var current = RelationSearchProtocol.Templates.current(Map.of());
        var previous = current.withoutClosedCandidateReview();
        var custom = RelationSearchProtocol.Templates.current(Map.of("relation-navigate", "Author-defined navigation"));
        var service = new RequirementRelationSearchService(null, null, null, null);
        ReflectionTestUtils.setField(service, "promptTemplates", new PromptTemplateService());
        assertThat(JSON.valueToTree(previous).has("closedCandidateReview")).isFalse();
        assertThat(service.recoveryPolicyFingerprint(previous)).isNotEqualTo(service.recoveryPolicyFingerprint(current));
        assertThat(service.captureRelationTemplates(AnalysisCheckpointSession.digest(service.recoveryPolicyFingerprint(previous))))
                .isEqualTo(previous);
        for (var policy : List.of(previous, custom, current)) {
            var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
                assertThat(prompt).doesNotContain("canDescend");
                if (policy == custom) assertThat(prompt).contains("Author-defined navigation");
                assertThat(JSON.writeValueAsString(RelationSearchProtocol.completionOptions(prompt, 1024).schema()))
                        .contains("DESCEND");
                return JSON.writeValueAsString(Map.of("decisions", List.of(new Decision(TARGET.id(), Outcome.DESCEND,
                        "", "", null, "", "", "Refine the category", ""))));
            }, "test", (step, ids) -> {}, 16_000, policy);
            protocol.useCandidateReview(policy != current);
            var query = new Query(READ, new Contribution(SOURCE, "Inspect evidence", READ, ""), "CONSUMES",
                    Direction.OUTGOING, Phase.NAVIGATE, List.of(TARGET), null);
            assertThat(protocol.evaluate(query)).extracting(Decision::outcome).containsExactly(Outcome.DESCEND);
        }
    }

    @Test
    void fullyRejectedCandidatesCanUseUnspentTargetCallsInBothExecutionModes() {
        var options = new RequirementRelationSearch.Options(new Limits(4, 8, 1, 16), 16);
        var codes = List.of(SOURCE.id(), TARGET.id(), PEER.id(), OTHER.id());
        var roots = Set.of("BP", "IP");
        var engine = engine(prompt -> {
            var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
            String id = input.required("nodes").get(0).required("id").asString();
            return JSON.writeValueAsString(Map.of("selections", List.of(Map.of("nodeId", id,
                    "outcome", "REJECT", "contributions", List.of(), "rationale", "Different task", "question", ""))));
        });
        var local = engine.searchCandidates(READ, codes, roots, options, true, Set.of());
        var distributed = engine.prepareCandidates("rejected", READ, codes, roots, List.of("candidate-snapshot"), options, true, Set.of());
        assertThat(local.sources()).hasSize(4);
        assertThat(local.totalCalls()).isEqualTo(4);
        assertThat(local.result().edges()).isEmpty();
        assertThat(distributed.sources()).isEqualTo(local.sources());
        assertThat(distributed.sourceCalls()).isEqualTo(4);
        assertThat(distributed.items()).isEmpty();
    }

    @Test
    void aSmallRelationBudgetHonoursTheExactPassageRankingOnlyOnNewAdmissions() {
        String original = "The clerk releases the bulletin. A separate team inspects the park.";
        var spans = CandidateRetrievalPlan.sourceSpans(original, CandidateRetrievalPlan.RANKED_TARGET_POLICY);
        var rare = new Node("z-feed", "IP", "Published bulletin", "Released publication", false);
        var first = new Node("a-record", "IP", "Inspection record", "Previous inspection", false);
        var alternatives = List.of(first, rare);
        var queries = List.of(new CandidateRetrievalPlan.Query(spans.getFirst(), "CATALOGUE_LEXICAL", List.of(rare.id())),
                new CandidateRetrievalPlan.Query(spans.getLast(), "CATALOGUE_LEXICAL", List.of(first.id())));
        var contribution = new Contribution(SOURCE, "Release the bulletin", "releases the bulletin", "");
        for (String policy : List.of(CandidateRetrievalPlan.SHARED_CONTEXT_POLICY, CandidateRetrievalPlan.RANKED_TARGET_POLICY, CandidateRetrievalPlan.COMPACT_TARGET_POLICY,
                CandidateRetrievalPlan.ADJACENT_TARGET_POLICY)) {
            var plan = new CandidateRetrievalPlan(policy, com.taxonomy.identity.StableIdentityHash.sha256(original),
                    spans.size(), List.of(), queries);
            var engine = new RelationSearchEngine(node -> List.of(), q -> RelationSearchContract.decisions(q, Outcome.REJECT),
                    () -> {}, new RelationSearchEngine.Observer() {}, false, 16_000, q -> 1, null, plan);
            var result = engine.search(original, List.of(new Intent(contribution, "PRODUCES", Direction.OUTGOING,
                    alternatives)), new Limits(1, 1, 1, 8));
            assertThat(result.calls()).isOne();
            assertThat(result.trace()).extracting(Trace::targetId)
                    .containsExactly(plan.ranksTargets() ? rare.id() : first.id());
            assertThat(result.edges()).isEmpty();
            assertThat(CandidateCohort.isReviewPolicy(CandidateCohort.reviewPolicy(plan))).isTrue();
        }
        var newPlan = new CandidateRetrievalPlan(CandidateRetrievalPlan.RANKED_TARGET_POLICY,
                com.taxonomy.identity.StableIdentityHash.sha256(original), spans.size(), List.of(), queries);
        assertThat(CandidateDutyReview.targets(original, "the", alternatives, newPlan)).containsExactly(first, rare);
        assertThat(CandidateDutyReview.targets(original, "absent wording", alternatives, newPlan)).containsExactly(first, rare);
    }

    @Test
    void anExactHandoffAcrossTwoPassagesUsesBothRankingsAndStillRequiresIndependentVerification() {
        String original = "The depot issues a dispatch slip. The recipient signs the slip. The archivist orders folders.";
        String quote = "issues a dispatch slip. The recipient signs";
        var spans = CandidateRetrievalPlan.sourceSpans(original, CandidateRetrievalPlan.ADJACENT_TARGET_POLICY);
        var dispatch = new Node("dispatch", "IP", "Dispatch slip", "", false);
        var receipt = new Node("receipt", "IP", "Signed receipt", "", false);
        var folder = new Node("folder", "IP", "Archive folder", "", false);
        var offered = List.of(folder, receipt, dispatch);
        var queries = List.of(new CandidateRetrievalPlan.Query(spans.get(0), "CATALOGUE_LEXICAL", List.of(dispatch.id())),
                new CandidateRetrievalPlan.Query(spans.get(1), "CATALOGUE_LEXICAL", List.of(receipt.id())),
                new CandidateRetrievalPlan.Query(spans.get(2), "CATALOGUE_LEXICAL", List.of(folder.id())));
        var digest = com.taxonomy.identity.StableIdentityHash.sha256(original);
        var plan = new CandidateRetrievalPlan(CandidateRetrievalPlan.ADJACENT_TARGET_POLICY, digest, spans.size(), List.of(), queries);
        plan.requireSource(original);
        var contribution = new Contribution(SOURCE, "Document receipt", quote, "");
        assertThat(CandidateDutyReview.targets(original, quote, offered, plan)).containsExactly(receipt, dispatch, folder);
        assertThat(CandidateDutyReview.targets(original, "slip.", offered, plan)).isEqualTo(offered);
        assertThat(CandidateDutyReview.targets(original, ". The recipient", offered, plan)).isEqualTo(offered);
        assertThat(CandidateDutyReview.targets(original, original, offered, plan)).isEqualTo(offered);
        var old = new CandidateRetrievalPlan(CandidateRetrievalPlan.COMPACT_TARGET_POLICY, digest, spans.size(), List.of(), queries);
        assertThat(CandidateDutyReview.targets(original, quote, offered, old)).isEqualTo(offered);
        var sampled = new CandidateRetrievalPlan(CandidateRetrievalPlan.ADJACENT_TARGET_POLICY, digest, spans.size() + 1, List.of(), queries);
        assertThat(CandidateDutyReview.targets(original, quote, offered, sampled)).isEqualTo(offered);

        var engine = new RelationSearchEngine(node -> List.of(), q -> {
            assertThat(q.candidates()).containsExactly(receipt);
            if (q.phase() == Phase.VERIFY) return RelationSearchContract.decisions(q, Outcome.REJECT);
            return List.of(new Decision(receipt.id(), Outcome.MATCH, "Document receipt", quote, Necessity.REQUIRED,
                    "", "", "Possible receipt document", ""));
        }, () -> {}, new RelationSearchEngine.Observer() {}, false, 16_000, q -> 1, null, plan);
        var result = engine.search(original, List.of(new Intent(contribution, "PRODUCES", Direction.OUTGOING, offered)),
                new Limits(2, 1, 1, 8));
        assertThat(result.calls()).isEqualTo(2);
        assertThat(result.trace()).extracting(Trace::outcome).containsExactly(Outcome.MATCH, Outcome.REJECT);
        assertThat(result.edges()).isEmpty();
    }

    @Test
    void frozenDutyReviewNarrowsOnlyOfferedNodesAndKeepsTheExistingWireBudget() {
        String original = "If a seal fails, the clerk must block release. The office can search the register.";
        var spans = com.taxonomy.dto.CandidateRetrievalPlan.sourceSpans(original, com.taxonomy.dto.CandidateRetrievalPlan.DUTY_POLICY);
        var plan = new com.taxonomy.dto.CandidateRetrievalPlan(com.taxonomy.dto.CandidateRetrievalPlan.DUTY_POLICY,
                com.taxonomy.identity.StableIdentityHash.sha256(original), 2, List.of(SOURCE.id(), TARGET.id()), List.of(
                new com.taxonomy.dto.CandidateRetrievalPlan.Query(spans.getFirst(), "CATALOGUE_LEXICAL", List.of(SOURCE.id())),
                new com.taxonomy.dto.CandidateRetrievalPlan.Query(spans.getLast(), "CATALOGUE_LEXICAL", List.of(TARGET.id()))),
                Map.of(SOURCE.id(), "Catalogue scope for the clerk."));
        var batch = List.of(SOURCE);
        String base = RelationSearchProtocol.sourcePrompt(original, batch, Map.of());
        String guided = CandidateDutyReview.prompt(base, CandidateDutyReview.focus(original, batch, plan), 120_000);
        var payload = JSON.readTree(guided.substring(guided.lastIndexOf("INPUT\n") + 6));
        assertThat(payload.path("original").asString()).isEqualTo(original);
        var focus = payload.path("reviewFocus");
        assertThat(focus.has(TARGET.id())).isFalse();
        assertThat(focus.path(SOURCE.id()).path("inspectWording").get(0).asString()).isEqualTo(spans.getFirst().exactText());
        assertThat(focus.path(SOURCE.id()).path("catalogueScope").asString()).contains("clerk");
        assertThat(CandidateDutyReview.prompt(base, CandidateDutyReview.focus(original, batch, plan), RelationSearchProtocol.requestCharacters(base))).isEqualTo(base);
        assertThat(CandidateDutyReview.prompt(base, CandidateDutyReview.focus(original, batch, null), 120_000)).isEqualTo(base);
        var options = OPTIONS.withSourceRetrieval(plan);
        var restored = JSON.readValue(JSON.writeValueAsString(options), RequirementRelationSearch.Options.class);
        assertThat(restored.dutyReview()).isEqualTo(plan);
        assertThat(RequirementRelationSearch.reportPolicy(restored)).isEqualTo(com.taxonomy.dto.CandidateCohort.DUTY_REVIEW_POLICY);
    }

    @Test
    void sharedCatalogueProseLeavesRoomForAnIndependentlyReviewableGuardedTransfer() {
        String original = "A clerk records the dispatch. If a package is recalled, the receiver must obtain a notice.";
        String common = "Source hierarchy context (ancestors, not additional candidates):\n"
                + "  BP: Dispatch catalogue — complete shared text\n".repeat(66);
        // Even delimiter-like words inside the node's own description must survive unchanged.
        String firstOwn = "A dispatch record.\nSource hierarchy context (ancestors, not additional candidates):\nOwn prose.\n";
        String assessed = "Assessed source hierarchy (relation-source-context-v1; ancestor IDs and names are context):\n";
        var first = new Node("BP-1", "BP", "Recall dispatch", firstOwn + common + "  BP-A: Returns\n", false, firstOwn + assessed);
        var second = new Node("BP-2", "BP", "Record dispatch", "Custody record.\n" + common + "  BP-B: Dispatch\n", false, "Custody record.\n" + assessed);
        var batch = List.of(first, second);
        var nodes = new ArrayList<>(batch);
        for (int i = 0; i < 40; i++) nodes.add(new Node("IP-" + i, "IP", "An admitted product " + i, "", false));
        var routes = new RelationTargetRoutes(nodes, List.of(PROCESS_ROOT, ROOT), new RelationCompatibilityMatrix(), true, null);
        var spans = CandidateRetrievalPlan.sourceSpans(original, CandidateRetrievalPlan.DUTY_POLICY);
        var queries = List.of(new CandidateRetrievalPlan.Query(spans.getFirst(), "CATALOGUE_LEXICAL", List.of(second.id())),
                new CandidateRetrievalPlan.Query(spans.getLast(), "CATALOGUE_LEXICAL", List.of("IP-39", first.id(), "not-admitted")));
        int budget = 14500;
        for (String policy : List.of(CandidateRetrievalPlan.DUTY_POLICY, CandidateRetrievalPlan.SHARED_CONTEXT_POLICY,
                CandidateRetrievalPlan.RANKED_TARGET_POLICY, CandidateRetrievalPlan.COMPACT_TARGET_POLICY,
                CandidateRetrievalPlan.ADJACENT_TARGET_POLICY)) {
            var observed = new ArrayList<String>();
            var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
                observed.add(prompt);
                return JSON.writeValueAsString(Map.of("selections", ids.stream().map(id -> Map.of("nodeId", id,
                        "outcome", "REJECT", "contributions", List.of(), "rationale", "No relationship established.", "question", "")).toList()));
            }, "test", (step, ids) -> {}, budget, RelationSearchProtocol.Templates.current(Map.of()));
            var plan = new CandidateRetrievalPlan(policy, com.taxonomy.identity.StableIdentityHash.sha256(original), 2,
                    List.of(first.id()), queries, Map.of(first.id(), "Dispatch role only."));
            protocol.offerFlowPeers(nodes, routes, Set.of());
            protocol.useDutyReview(plan);
            var assessedNodes = protocol.contributions(original, batch);
            assertThat(assessedNodes).allMatch(assessment -> assessment.contributions().isEmpty());
            assertThat(observed).hasSize(1);
            String sent = observed.getFirst();
            assertThat(RelationSearchProtocol.requestCharacters(sent)).isLessThanOrEqualTo(budget);
            var input = JSON.readTree(sent.substring(sent.lastIndexOf("INPUT\n") + 6));
            assertThat(input.path("original").asString()).isEqualTo(original);
            var saved = JSON.readValue(JSON.writeValueAsString(OPTIONS.withSourceRetrieval(plan)), RequirementRelationSearch.Options.class);
            assertThat(saved.dutyReview()).isEqualTo(plan);
            assertThat(RequirementRelationSearch.reportPolicy(saved)).isEqualTo(CandidateCohort.reviewPolicy(plan));
            if (CandidateRetrievalPlan.DUTY_POLICY.equals(policy)) {
                assertThat(input.has("sharedAncestorContext")).isFalse();
                assertThat(input.has("flowPeers")).isFalse();
                assertThat(input.path("nodes").get(0).path("description").asString()).isEqualTo(first.description());
            } else {
                assertThat(input.path("flowPeers").get(0).path("id").asString()).isEqualTo("IP-39");
                assertThat(input.path("flowPeers").toString()).doesNotContain("not-admitted");
                assertThat(input.path("reviewFocus").path(first.id()).path("inspectWording").toString()).contains("package is recalled");
                for (int i = 0; i < batch.size(); i++) {
                    var node = input.path("nodes").get(i);
                    assertThat(node.path("description").asString() + input.path("sharedAncestorContext").asString()
                            + node.path("remainingAncestorContext").asString()).isEqualTo(batch.get(i).description());
                }
            }
        }
    }

    @Test
    void onlyNewOversizedSingletonsUseCompleteEndpointDescriptionsAndSharedApplicability() {
        String text = ("Keep all protected records and retain their conditions. ".repeat(45)
                + "Read the observed record, unless access is refused. ").repeat(2);
        String own = TARGET.description() + " Maß, Sperre und Überprüfung.";
        String ancestry = "IP: Information products";
        var target = new Node(TARGET.id(), TARGET.root(), TARGET.name(),
                own + "\nSource hierarchy context (ancestors, not additional candidates):\n  " + ancestry + " - "
                        + "General context unrelated to the requested effect. ".repeat(180),
                false, own + "\nAssessed source hierarchy (relation-source-context-v1; ancestor IDs and names are context, not additional candidates):\n  " + ancestry);
        var contribution = new Contribution(SOURCE, "Read", "Read the observed record, unless access is refused.", "unless access is refused");
        var plan = new CandidateRetrievalPlan(CandidateRetrievalPlan.ADJACENT_TARGET_POLICY,
                com.taxonomy.identity.StableIdentityHash.sha256(text), 0, List.of(), List.of());
        var templates = RelationSearchProtocol.Templates.current(Map.of());
        var proposal = new Decision(target.id(), Outcome.MATCH, contribution.text(), contribution.quote(),
                Necessity.REQUIRED, contribution.condition(), "", "The record is the input.", "");
        for (var phase : List.of(Phase.NAVIGATE, Phase.VERIFY)) {
            var query = new Query(text, contribution, "CONSUMES", Direction.OUTGOING, phase,
                    List.of(target), phase == Phase.VERIFY ? proposal : null);
            var sent = new ArrayList<String>();
            var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
                sent.add(prompt);
                return "{\"decisions\":[{\"targetId\":\"" + target.id() + "\",\"outcome\":\"REJECT\","
                        + "\"rationale\":\"Other scope\",\"question\":\"\",\"questionOwner\":null}]}";
            }, "local", (step, ids) -> {}, 16_000, templates, focus());
            protocol.useDutyReview(plan.withCompletePreparedRoutes());
            assertThat(protocol.decisionRequestCharacters(query)).isGreaterThan(16_000);
            protocol.useDutyReview(plan.withBoundedTargetPackets());
            assertThat(protocol.decisionRequestCharacters(query)).isLessThanOrEqualTo(16_000);
            protocol.evaluateRecovering(query);
            var wire = sent.getFirst();
            var input = JSON.readTree(wire.substring(wire.lastIndexOf("INPUT\n") + 6));
            assertThat(input.path("original").asString()).isEqualTo(text);
            assertThat(input.path("contribution").path("condition").asString()).isEqualTo(contribution.condition());
            assertThat(input.path("candidates").get(0).path("description").asString()).isEqualTo(target.assessedSourceDescription());
            assertThat(input.path("preparedCatalogueHypotheses").get(0).path("conditions").get(0).asString()).isEqualTo("requires prior consent");
            var schema = JSON.valueToTree(RelationSearchProtocol.completionOptions(wire, 1024).schema());
            assertThat(schema.path("$defs").has("applicability")).isTrue();
            assertThat(schema.toString()).contains("#/$defs/applicability");
        }
    }

    @Test
    void targetPacketsKeepAllEvidenceAtTheWireBoundaryForBothPhases() {
        String original = "The clerk reads the verified record.";
        var contribution = new Contribution(SOURCE, "Read the record", original, "");
        var target = new Node("IP-8", "IP", "Signed record", "Vollständige Beschreibung. ".repeat(200), false);
        var proposal = new Decision(target.id(), Outcome.MATCH, contribution.text(), original, Necessity.REQUIRED,
                "", "", "The record serves as input.", "");
        var templates = RelationSearchProtocol.Templates.current(Map.of());
        var plan = new CandidateRetrievalPlan(CandidateRetrievalPlan.SHARED_CONTEXT_POLICY,
                com.taxonomy.identity.StableIdentityHash.sha256(original), 1, List.of(), List.of(
                new CandidateRetrievalPlan.Query(CandidateRetrievalPlan.sourceSpans(original, CandidateRetrievalPlan.SHARED_CONTEXT_POLICY)
                        .getFirst(), "CATALOGUE_LEXICAL", List.of(target.id()))));
        for (Phase phase : List.of(Phase.NAVIGATE, Phase.VERIFY)) {
            var query = new Query(original, contribution, "CONSUMES", Direction.OUTGOING, phase, List.of(target),
                    phase == Phase.VERIFY ? proposal : null);
            var legacy = new RelationSearchProtocol((step, ids, prompt) -> "{}", "test", (step, ids) -> {}, 16_000, templates);
            int budget = legacy.decisionRequestCharacters(query) - 1;
            var prompts = new ArrayList<String>();
            var packet = new RelationSearchProtocol((step, ids, prompt) -> {
                prompts.add(prompt);
                return """
                        {"decisions":[{"targetId":"IP-8","outcome":"REJECT","contribution":"","requirementQuote":"",
                        "necessity":null,"condition":"","alternativeGroup":"","rationale":"No matching use","question":""}]}
                        """;
            }, "test", (step, ids) -> {}, budget, templates);
            packet.useDutyReview(plan);
            assertThat(packet.evaluateRecovering(query)).extracting(Decision::outcome).containsExactly(Outcome.REJECT);
            assertThat(prompts).hasSize(1);
            String sent = prompts.getFirst();
            assertThat(RelationSearchProtocol.requestCharacters(sent)).isEqualTo(packet.decisionRequestCharacters(query))
                    .isLessThanOrEqualTo(budget);
            var input = JSON.readTree(sent.substring(sent.lastIndexOf("INPUT\n") + 6));
            assertThat(input.path("original").asString()).isEqualTo(original);
            assertThat(input.path("candidates").get(0).path("description").asString()).isEqualTo(target.description());
            assertThat(input.path("proposal").isNull()).isEqualTo(phase == Phase.NAVIGATE);
        }
        var tooSmall = new RelationSearchProtocol((step, ids, prompt) -> {
            throw new AssertionError("An oversized singleton must never reach the provider");
        }, "test", (step, ids) -> {}, 1000, templates);
        tooSmall.useDutyReview(plan);
        var engine = new RelationSearchEngine(node -> List.of(), tooSmall::evaluateRecovering, () -> {});
        var result = engine.search(original, List.of(new Intent(contribution, "CONSUMES", Direction.OUTGOING, List.of(target))),
                new Limits(8, 4, 2, 16));
        assertThat(result.edges()).isEmpty();
        assertThat(result.unfinished()).extracting(Unfinished::reason).containsExactly("PROMPT_BUDGET");
    }

    @Test
    void passageSchedulingSurvivesDistributionAndCannotReplaceAnOlderAdmittedPolicy() {
        var prompts = new ArrayList<String>();
        var engine = engine(prompts);
        var codes = List.of(SOURCE.id(), TARGET.id());
        var roots = Set.of("BP", "IP");
        var legacy = prepare(engine, codes, roots, true, OPTIONS);
        assertThat(JSON.writeValueAsString(legacy.options())).doesNotContain("passageSchedule");
        var current = prepare(engine, codes, roots, true, OPTIONS.withSourcePassages());
        current = JSON.readValue(JSON.writeValueAsString(current), RelationSearchDistribution.Plan.class);
        assertThat(current.options().passageSchedule()).isEqualTo(RequirementRelationSearch.PASSAGE_SCHEDULE);
        var plan = new com.taxonomy.dto.CandidateRetrievalPlan(com.taxonomy.dto.CandidateRetrievalPlan.POLICY,
                com.taxonomy.identity.StableIdentityHash.sha256(READ), 1, codes,
                List.of(new com.taxonomy.dto.CandidateRetrievalPlan.Query(
                        com.taxonomy.reformulation.Statement.SourceSpan.passages(READ).getFirst(), "CATALOGUE_LEXICAL", codes)));
        var cohort = new com.taxonomy.dto.CandidateCohort("catalogue", "CATALOGUE_LEXICAL", codes, Set.of(), null, Set.of(), plan);
        RelationSearchDistribution.validateCandidatePlan(current, cohort, com.taxonomy.dto.AnalysisScope.full());
        var frozen = current;
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> RelationSearchDistribution.validateCandidatePlan(legacy,
                cohort, com.taxonomy.dto.AnalysisScope.full())).isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> RelationSearchDistribution.validateCandidatePlan(frozen,
                new com.taxonomy.dto.CandidateCohort("catalogue", "CATALOGUE_LEXICAL", codes), com.taxonomy.dto.AnalysisScope.full()))
                .isInstanceOf(IllegalArgumentException.class);
        var original = execute(engine, legacy);
        var revised = execute(engine, frozen);
        assertThat(revised.policy()).isEqualTo(cohort.reviewPolicy());
        assertThat(original.policy()).isEqualTo(com.taxonomy.dto.CandidateCohort.REVIEW_POLICY);
        assertThat(revised.result().edges()).containsExactlyInAnyOrderElementsOf(original.result().edges());
        assertThat(revised.totalCalls()).isEqualTo(original.totalCalls());
    }

    @Test
    void sourceOnlyReviewGroundsTheDeepCandidateWithoutSearchingTargets() {
        var prompts = new ArrayList<String>();
        var plan = prepare(engine(prompts), List.of(SOURCE.id()), Set.of("BP"), false, OPTIONS);
        var report = RelationSearchDistribution.combine(plan, List.of());

        assertThat(report.policy()).isEqualTo("candidate-review-v1");
        assertThat(report.sources()).singleElement().satisfies(source -> {
            assertThat(source.node()).isEqualTo(SOURCE);
            assertThat(source.contributions()).extracting(Contribution::quote).containsExactly(READ);
        });
        assertThat(report.result().edges()).isEmpty();
        assertThat(report.isSearchExhausted()).isTrue();
        assertThat(plan.items()).isEmpty();
        assertThat(prompts).hasSize(1);
    }

    @Test
    void distributedReviewVerifiesConcreteCounterpartsWithoutWalkingTheirAncestors() {
        var prompts = new ArrayList<String>();
        var engine = engine(prompts);
        var plan = prepare(engine, List.of(SOURCE.id(), TARGET.id()), Set.of("BP", "IP"), true, OPTIONS);
        plan = JSON.readValue(JSON.writeValueAsString(plan), RelationSearchDistribution.Plan.class);
        var effects = new ArrayList<RelationSearchDistribution.WorkResult>();
        for (var grants = RelationSearchDistribution.ready(plan, effects); !grants.isEmpty();
             grants = RelationSearchDistribution.ready(plan, effects)) {
            for (var grant : grants) effects.add(engine.evaluate(READ, plan, grant));
        }
        var report = RelationSearchDistribution.combine(plan, effects);

        assertThat(report.policy()).isEqualTo("candidate-review-v1");
        assertThat(report.result().edges()).extracting(Edge::targetId).containsExactly("evidence");
        assertThat(report.result().trace()).extracting(Trace::targetId).containsOnly("evidence");
        assertThat(prompts).noneMatch(prompt -> prompt.contains("Unselected target"));
    }

    @Test
    void frozenTypedHintsReduceCallsAndReachOnlyTheirOfferedCounterpart() {
        var observed = new ArrayList<String>();
        var engine = engine(observed);
        var codes = List.of(SOURCE.id(), TARGET.id(), OTHER.id());
        var roots = Set.of("BP", "IP");
        var singletons = new RequirementRelationSearch.Options(new Limits(30, 8, 1, 128), 16);
        var baseline = prepare(engine, codes, roots, true, singletons);
        var baselineReport = execute(engine, baseline);
        observed.clear();
        var focus = focus(List.of());
        var plan = prepare(engine, codes, roots, true, singletons.withFocus(focus));
        assertThat(plan.items()).extracting(RelationSearchDistribution.Item::type).contains("CONSUMES", "PRODUCES");
        assertThat(plan.items().getFirst().type()).isEqualTo("CONSUMES");
        var replay = JSON.readValue(JSON.writeValueAsString(plan), RelationSearchDistribution.Plan.class);
        var cohort = new com.taxonomy.dto.CandidateCohort("catalogue", "CATALOGUE_LEXICAL", codes, Set.of(), focus);
        RelationSearchDistribution.validateCandidatePlan(replay, cohort, com.taxonomy.dto.AnalysisScope.full());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> RelationSearchDistribution.validateCandidatePlan(replay,
                new com.taxonomy.dto.CandidateCohort("catalogue", "CATALOGUE_LEXICAL", codes), com.taxonomy.dto.AnalysisScope.full()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(observed).noneMatch(p -> p.contains("input for the process"));
        var report = execute(engine, replay);
        assertThat(report.result().edges()).extracting(Edge::targetId).containsExactly(TARGET.id());
        assertThat(report.result().edges().getFirst().evidence().withPreparedEvidence(List.of()))
                .isEqualTo(baselineReport.result().edges().getFirst().evidence());
        assertThat(report.result().edges().getFirst().evidence().preparedEvidence()).singleElement()
                .satisfies(origin -> assertThat(origin.hypothesis()).isEqualTo(focus.hypotheses().getFirst()));
        assertThat(report.totalCalls()).isLessThan(baselineReport.totalCalls());
        System.out.printf("Candidate fixture logical requests: direct=%d prepared=%d verified=%d%n",
                baselineReport.totalCalls(), report.totalCalls(), report.result().edges().size());
        assertThat(report.isSearchExhausted()).isFalse();
        assertThat(report.progress().unresolvedSearches()).isPositive();
        assertThat(report.warnings()).anyMatch(warning -> warning.contains(OTHER.id()));
        assertThat(observed).filteredOn(p -> p.contains("input for the process"))
                .allMatch(p -> p.contains(READ) && !p.contains(OTHER.id())).hasSize(2);
        assertThat(report.result().edges().getFirst().evidence().quote()).isEqualTo(READ);
    }

    @Test
    void incomingDirectionSelectsOnlyItsCanonicalSourceAndUncoveredTypesRetainTheCohort() {
        var sources = List.of(TARGET, SOURCE, PEER, OTHER);
        var matrix = new RelationCompatibilityMatrix();
        var choices = new RelationTargetRoutes(sources, List.of(PROCESS_ROOT, ROOT), matrix, true, focus());
        var incoming = choices.from(TARGET.id()).stream().filter(r -> r.type().equals("CONSUMES")
                && r.direction() == Direction.INCOMING && r.root().equals("BP")).findFirst().orElseThrow();
        assertThat(incoming.targets()).containsExactly(SOURCE);
        assertThat(incoming.omitted()).containsExactly(PEER.id());
        var otherType = choices.from(TARGET.id()).stream().filter(r -> r.type().equals("PRODUCES")
                && r.direction() == Direction.INCOMING && r.root().equals("BP")).findFirst().orElseThrow();
        assertThat(otherType.targets()).containsExactly(SOURCE, PEER);
        assertThat(otherType.focused()).isFalse();
        var uncoveredSource = choices.from(PEER.id()).stream().filter(r -> r.type().equals("CONSUMES")
                && r.direction() == Direction.OUTGOING && r.root().equals("IP")).findFirst().orElseThrow();
        assertThat(uncoveredSource.targets()).containsExactly(TARGET, OTHER);
    }

    @Test
    void replayOutsideTheAdmissionThreadPreservesProfileRestrictedProgress() {
        var model = new com.taxonomy.dto.AnalysisModelBinding(com.taxonomy.dto.AnalysisModelBinding.State.RESOLVED,
                "repo", "workspace", "draft", "a".repeat(40), 1L, "GIT_CHECKPOINT", "b".repeat(64), "catalogue",
                "standard-v1", Set.of("BP", "IP"), com.taxonomy.dto.AnalysisScope.full(), "brief", Map.of(), List.of(),
                Set.of("CONSUMES", "PRODUCES"), null);
        RelationSearchDistribution.Plan plan;
        try (var profile = com.taxonomy.relations.service.AdmittedRelationRules.open(model)) {
            plan = prepare(engine(new ArrayList<>()), List.of(SOURCE.id(), TARGET.id()), Set.of("BP", "IP"), true, OPTIONS);
        }
        assertThat(plan.items()).isEmpty();
        var frozen = JSON.readValue(JSON.writeValueAsString(plan), RelationSearchDistribution.Plan.class);
        var report = RelationSearchDistribution.combine(frozen, List.of());
        assertThat(report.progress().totalSearches()).isZero();
        assertThat(report.isSearchExhausted()).isTrue();
    }

    @Test
    void directFallbackAndFrozenWorkersCannotRecreateARejectedTypedPair() {
        var rejected = new com.taxonomy.dto.CandidateCohort.RejectedRelation(SOURCE.id(), TARGET.id(), "CONSUMES");
        var codes = List.of(SOURCE.id(), TARGET.id(), OTHER.id());
        var roots = Set.of("BP", "IP");
        var options = OPTIONS.withCandidateRelations(null, Set.of(rejected));
        var prompts = new ArrayList<String>();
        var engine = engine(prompts);
        var plan = prepare(engine, codes, roots, true, options);
        var frozen = JSON.readValue(JSON.writeValueAsString(plan), RelationSearchDistribution.Plan.class);
        var cohort = new com.taxonomy.dto.CandidateCohort("revision", "CATALOGUE_LEXICAL", codes, Set.of(), null, Set.of(rejected));
        RelationSearchDistribution.validateCandidatePlan(frozen, cohort, com.taxonomy.dto.AnalysisScope.full());
        var report = execute(engine, frozen);
        assertThat(report.result().edges()).isEmpty();
        assertThat(report.result().trace()).anyMatch(t -> t.type().equals("CONSUMES") && t.targetId().equals(OTHER.id()));
        assertThat(report.result().trace()).noneMatch(t -> t.type().equals("CONSUMES") && t.targetId().equals(TARGET.id()));
        assertThat(report.result().trace()).anyMatch(t -> t.type().equals("PRODUCES") && t.targetId().equals(TARGET.id()));
    }

    @Test
    void missingConsentInTheRequirementCannotProduceAnUnqualifiedVerifiedEdge() {
        var engine = engine(new ArrayList<>());
        var plan = prepare(engine, List.of(SOURCE.id(), TARGET.id()), Set.of("BP", "IP"), true, OPTIONS.withFocus(focus()));
        var report = execute(engine, plan);
        assertThat(report.result().edges()).isEmpty();
        assertThat(report.result().unfinished()).anyMatch(work -> work.question().contains("requires prior consent"));
        assertThat(report.isSearchExhausted()).isFalse();
    }

    private static final String CONSENT = "The process reads evidence only with prior consent.";

    private static final String GRANTED = "Prior consent has been granted. The process reads evidence.";

    @Test
    void projectedRequiredRelationshipRetainsTheFrozenOriginAndVerifiedCondition() {
        var report = consentReport("GRANTED");
        var ctx = new com.taxonomy.architecture.pipeline.ArchitectureViewContext(Map.of(), GRANTED, 10, List.of());
        com.taxonomy.architecture.pipeline.EvidenceRelationProjection.apply(ctx, report);
        assertThat(ctx.getRelationships()).singleElement().satisfies(relation -> {
            assertThat(relation.getRequirementEvidence()).containsExactlyElementsOf(report.result().edges());
            assertThat(relation.getPresenceReason()).contains("requires prior consent", "SATISFIED", "Prior consent has been granted");
            assertThat(relation.getRequirementEvidence().getFirst().evidence().necessity()).isEqualTo(Necessity.REQUIRED);
        });
    }

    @Test
    void historicalDecisionsWithoutPreparedEvidenceKeepTheirOriginalWireForm() {
        String original = """
                {"targetId":"record","outcome":"VERIFIED","contribution":"evidence","quote":"evidence",
                 "necessity":"REQUIRED","condition":"","alternativeGroup":"","rationale":"Verified","question":""}
                """;
        var decision = JSON.readValue(original, Decision.class);
        assertThat(decision.preparedEvidence()).isEmpty();
        assertThat(JSON.readTree(JSON.writeValueAsString(decision))).isEqualTo(JSON.readTree(original));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"LONG", "COMPACT"})
    void verificationRetainsTheFrozenOriginAndGroundsItsConditionInTheOriginal(String verification) {
        var report = consentReport(verification);
        var saved = JSON.readValue(JSON.writeValueAsString(report), RelationSearchReport.class);
        assertThat(saved.isSearchExhausted()).isTrue();
        var edge = saved.result().edges().getFirst();
        var evidence = edge.evidence();
        assertThat(evidence.necessity()).isEqualTo(Necessity.OPTIONAL);
        assertThat(evidence.condition()).isEqualTo("subject to the user's approval");
        assertThat(evidence.preparedEvidence()).singleElement().satisfies(origin -> {
            assertThat(origin.hypothesis()).isEqualTo(focus().hypotheses().getFirst());
            assertThat(origin.applicability()).containsExactly(new ConditionAssessment(0, Applicability.SATISFIED,
                    "only with prior consent", "The verification checks the stated consent prerequisite"));
        });
        assertThat(com.taxonomy.dto.RequirementRelationshipView.projectedEvidenceSummary(edge, false))
                .contains("requires prior consent", "only with prior consent", "subject to the user's approval", "prep", "SATISFIED");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"OMITTED", "CHANGED_QUOTE", "INVENTED", "OPEN", "CONTRADICTED", "FOREIGN"})
    void compactVerificationCannotIgnoreOrReplaceTheNavigationConditionResolution(String verification) {
        var report = consentReport(verification);
        assertThat(report.result().edges()).isEmpty();
        assertThat(report.isSearchExhausted()).isFalse();
        assertThat(report.result().unfinished()).isNotEmpty();
    }

    private static RelationSearchReport consentReport(String verification) {
        boolean granted = verification.equals("GRANTED");
        String original = granted ? GRANTED : CONSENT;
        var engine = engine(prompt -> {
            var question = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
            var answer = (tools.jackson.databind.node.ObjectNode) JSON.readTree(candidateAnswer(prompt));
            if (!question.has("preparedCatalogueHypotheses")) return JSON.writeValueAsString(answer);
            assertThat(question.path("preparedCatalogueHypotheses").get(0).path("hypothesisId").asString()).isEqualTo("h");
            boolean verify = question.path("phase").asString().equals("VERIFY");
            var decision = (tools.jackson.databind.node.ObjectNode) answer.path("decisions").get(0);
            decision.put("necessity", granted ? "REQUIRED" : "OPTIONAL");
            decision.put("condition", granted ? "" : "subject to the user's approval");
            if (verify && !verification.equals("LONG")) {
                decision.removeAll();
                decision.put("targetId", TARGET.id()).put("outcome", "VERIFIED").put("question", "").put("rationale", "Verified");
            }
            if (!verify || !verification.equals("OMITTED")) {
                String quote = verify && verification.equals("CHANGED_QUOTE") ? "prior consent" : "only with prior consent";
                if (granted) quote = "Prior consent has been granted";
                if (verify && verification.equals("INVENTED")) quote = "permission has already been granted";
                String disposition = verify && Set.of("OPEN", "CONTRADICTED").contains(verification) ? verification : "SATISFIED";
                decision.set("applicability", JSON.valueToTree(List.of(Map.of("hypothesisId",
                        verify && verification.equals("FOREIGN") ? "another-hypothesis" : "h", "conditionIndex", 0,
                        "disposition", disposition, "requirementQuote", quote, "rationale", verify
                                ? "The verification checks the stated consent prerequisite" : "The requirement makes consent necessary"))));
            }
            return JSON.writeValueAsString(answer);
        });
        var plan = engine.prepareCandidates("consent", original, List.of(SOURCE.id(), TARGET.id()), Set.of("BP", "IP"),
                List.of("frozen-source"), OPTIONS.withFocus(focus()), true, Set.of());
        var frozen = JSON.readValue(JSON.writeValueAsString(plan), RelationSearchDistribution.Plan.class);
        return execute(engine, frozen, original);
    }

    @Test
    void catalogueEvidenceCannotReplaceAnOriginalQuoteOrChangeTheVerifiedClaim() {
        var codes = List.of(SOURCE.id(), TARGET.id());
        for (boolean changeVerification : List.of(false, true)) {
            var requests = new ArrayList<String>();
            var engine = engine(prompt -> {
                requests.add(prompt);
                String response = candidateAnswer(prompt);
                if (!prompt.contains("preparedCatalogueHypotheses")) return response;
                var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
                if (changeVerification && input.get("phase").asString().equals("VERIFY"))
                    return response.replace("evidence record access", "new relation claim");
                if (!changeVerification && input.get("phase").asString().equals("NAVIGATE"))
                    return response.replace(READ, TARGET.description());
                return response;
            });
            var baseline = prepare(engine, codes, Set.of("BP", "IP"), true, OPTIONS.withFocus(focus(List.of())));
            var report = execute(engine, baseline);
            assertThat(report.result().edges()).isEmpty();
            assertThat(report.isSearchExhausted()).isFalse();
            assertThat(requests).anyMatch(prompt -> prompt.contains("preparedCatalogueHypotheses"));
        }
    }

    private static PreparedRelationGraph.Focus focus() { return focus(List.of("requires prior consent")); }

    private static PreparedRelationGraph.Focus focus(List<String> conditions) {
        var hypothesis = new PreparedRelationGraph.Hypothesis("h", SOURCE.id(), null, TARGET.id(), null, "CONSUMES",
                List.of(new PreparedRelationGraph.Evidence(SOURCE.id(), "descriptionEn", SOURCE.description()),
                        new PreparedRelationGraph.Evidence(TARGET.id(), "descriptionEn", TARGET.description())),
                conditions, "input for the process", "prep", "catalogue", "model", "policy");
        return new PreparedRelationGraph.Focus("prep", "catalogue", false, List.of(hypothesis));
    }

    private static RelationSearchReport execute(RequirementRelationSearch engine, RelationSearchDistribution.Plan plan) {
        return execute(engine, plan, READ);
    }

    private static RelationSearchReport execute(RequirementRelationSearch engine, RelationSearchDistribution.Plan plan, String original) {
        var effects = new ArrayList<RelationSearchDistribution.WorkResult>();
        for (var grants = RelationSearchDistribution.ready(plan, effects); !grants.isEmpty();
             grants = RelationSearchDistribution.ready(plan, effects)) {
            for (var grant : grants) effects.add(engine.evaluate(original, plan, grant));
        }
        return RelationSearchDistribution.combine(plan, effects);
    }

    @Test
    void sourceBudgetRetainsUnattemptedCandidatesInTheReport() {
        var plan = prepare(engine(new ArrayList<>()), List.of(SOURCE.id(), TARGET.id()), Set.of("BP", "IP"),
                false, new RequirementRelationSearch.Options(new Limits(10, 8, 10, 128), 1));
        var report = RelationSearchDistribution.combine(plan, List.of());

        assertThat(report.progress().totalSources()).isEqualTo(2);
        assertThat(report.progress().assessedSources()).isEqualTo(1);
        assertThat(report.isSearchExhausted()).isFalse();
    }

    @Test
    void rejectsForeignAndEmptyCohortsWithoutMakingAProviderCall() {
        var prompts = new ArrayList<String>();
        var foreign = prepare(engine(prompts), List.of(FOREIGN.id()), Set.of("BP"), false, OPTIONS);
        var empty = prepare(engine(prompts), List.of(), Set.of("BP"), false, OPTIONS);

        assertThat(RelationSearchDistribution.combine(foreign, List.of()).isSearchExhausted()).isFalse();
        assertThat(RelationSearchDistribution.combine(empty, List.of()).isSearchExhausted()).isFalse();
        assertThat(prompts).isEmpty();
    }

    @Test
    void anInventedRequirementQuoteLeavesTheCandidateUnassessed() {
        var plan = prepare(engine(prompt -> answer(prompt).replace(READ, "Invented source evidence.")),
                List.of(SOURCE.id()), Set.of("BP"), false, OPTIONS);
        var report = RelationSearchDistribution.combine(plan, List.of());

        assertThat(report.sources()).isEmpty();
        assertThat(report.progress().assessedSources()).isZero();
        assertThat(report.isSearchExhausted()).isFalse();
    }

    @Test
    void anAcceptedCandidateReviewReplaysWithNoProviderRequest() {
        var first = prepare(engine(new ArrayList<>()), List.of(SOURCE.id()), Set.of("BP"), false, OPTIONS);
        var accepted = RelationSearchDistribution.combine(first, List.of());
        try (var ignored = new AnalysisCheckpointSession(new AnalysisCheckpointSession.Store() {
            @Override public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question question) {
                throw new AssertionError("A fully accepted candidate batch should not ask the provider again");
            }
            @Override public void finish(AnalysisCheckpointSession.Question question, String state, com.taxonomy.dto.LlmCallDetail detail) {
                throw new AssertionError("A replay should not replace accepted evidence");
            }
            @Override public void checkActive() { }
            @Override public RelationSearchReport previousRelations() { return accepted; }
        })) {
            var replay = prepare(engine(new ArrayList<>()), List.of(SOURCE.id()), Set.of("BP"), false, OPTIONS);
            var report = RelationSearchDistribution.combine(replay, List.of(), accepted);
            assertThat(report.sources()).isEqualTo(accepted.sources());
            assertThat(replay.sourceCalls()).isZero();
        }
    }

    @Test
    void relationsExtensionAsksOnlyTheUnresolvedCandidateFromAPartiallyAcceptedBatch() {
        var first = prepare(engine(prompt -> JSON.writeValueAsString(Map.of("selections", List.of(
                Map.of("nodeId", SOURCE.id(), "outcome", "EXPLICIT", "rationale", "Retained decision", "question", "",
                        "contributions", List.of(Map.of("text", "Original accepted contribution",
                                "requirementQuote", READ, "condition", ""))),
                Map.of("nodeId", PEER.id(), "outcome", "UNRESOLVED", "contributions", List.of(),
                        "rationale", "More context needed", "question", "Which process is required?"))))),
                List.of(SOURCE.id(), PEER.id()), Set.of("BP"), false, OPTIONS);
        var accepted = RelationSearchDistribution.combine(first, List.of());
        var requests = new ArrayList<List<String>>();
        try (var ignored = new AnalysisCheckpointSession(new AnalysisCheckpointSession.Store() {
            @Override public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question question) {
                requests.add(question.nodes());
                return new AnalysisCheckpointSession.Checkpoint(question, "ATTEMPT", null);
            }
            @Override public void finish(AnalysisCheckpointSession.Question question, String state, com.taxonomy.dto.LlmCallDetail detail) { }
            @Override public void checkActive() { }
            @Override public RelationSearchReport previousRelations() { return accepted; }
        })) {
            var engine = engine(new ArrayList<>());
            var next = engine.prepareCandidates("candidate-extension", READ, List.of(SOURCE.id(), PEER.id()), Set.of("BP"),
                    List.of("frozen-root-result"), OPTIONS, true, Set.of(SOURCE.id()));
            var report = RelationSearchDistribution.combine(next, List.of(), accepted);

            assertThat(requests).containsExactly(List.of(PEER.id()));
            assertThat(report.sources()).hasSize(2);
            assertThat(report.sources().getFirst()).isEqualTo(accepted.sources().getFirst());
            assertThat(report.sources().getLast().question()).isEmpty();
        }
    }

    private static RelationSearchDistribution.Plan prepare(RequirementRelationSearch engine, List<String> candidates,
            Set<String> roots, boolean targets, RequirementRelationSearch.Options options) {
        return engine.prepareCandidates("candidate-review", READ, candidates, roots,
                List.of("frozen-root-result"), options, targets, Set.of());
    }

    private static RequirementRelationSearch engine(List<String> prompts) {
        return engine(prompt -> {
            prompts.add(prompt);
            return candidateAnswer(prompt);
        });
    }

    private static String candidateAnswer(String prompt) {
        var input = (tools.jackson.databind.node.ObjectNode) JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
        if (input.has("nodes") && input.get("nodes").get(0).get("root").asString().equals("IP")) {
            var rejected = new ArrayList<Map<String, Object>>();
            for (var node : input.get("nodes")) rejected.add(Map.of("nodeId", node.get("id").asString(),
                    "outcome", "REJECT", "contributions", List.of(), "rationale", "Not an independent source", "question", ""));
            return JSON.writeValueAsString(Map.of("selections", rejected));
        }
        if (input.has("candidates") && input.get("candidates").size() == 1
                && input.get("candidates").get(0).get("id").asString().equals(OTHER.id())) {
            return JSON.writeValueAsString(Map.of("decisions", List.of(new Decision(OTHER.id(), Outcome.REJECT,
                    "", "", null, "", "", "Different record", ""))));
        }
        input.remove("preparedCatalogueHypotheses");
        input.remove("proposedCatalogueApplicability");
        return answer("INPUT\n" + JSON.writeValueAsString(input));
    }

    private static RequirementRelationSearch engine(Function<String, String> response) {
        var nodes = Map.of(SOURCE.id(), SOURCE, TARGET.id(), TARGET, PEER.id(), PEER, FOREIGN.id(), FOREIGN, OTHER.id(), OTHER);
        var catalogue = new RequirementRelationSearch.InputCatalogue() {
            @Override public Node find(String code) { return nodes.get(code); }
            @Override public List<Node> roots() { return List.of(PROCESS_ROOT, ROOT); }
            @Override public List<Node> children(Node node) {
                throw new AssertionError("Candidate review should not walk the catalogue hierarchy");
            }
        };
        return new RequirementRelationSearch(catalogue, new RelationCompatibilityMatrix(), response, () -> { });
    }
}
