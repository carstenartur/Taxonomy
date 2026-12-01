package com.taxonomy.acceptance;

import com.taxonomy.analysis.relations.RelationSearchDistribution;
import com.taxonomy.analysis.relations.RelationSearchProtocol;
import com.taxonomy.analysis.relations.RequirementRelationSearch;
import com.taxonomy.analysis.relations.RequirementRelationSearchService;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.dto.QuestionOwner;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.taxonomy.dto.RelationSearchModel.*;

/** Executes the real JSON protocol against the authored scenario response corpus. */
public final class RelationScenarioPlaybackContract {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Node APPLICATION = new Node("UA-1580", "UA", "Hydrographic Applications", "", false);
    private static final Node ROOT = new Node("IP", "IP", "Information Products", "", true);
    private static final Node WRAPPER = new Node("IP-1000", "IP", "Information Products", "", true);
    private static final Node PICTURE = new Node("IP-1116", "IP", "Recognized Environmental Pictures", "", false);

    public static void main(String[] args) throws Exception {
        int passed = 0;
        List<String> failures = new ArrayList<>();
        for (var method : RelationScenarioPlaybackContract.class.getDeclaredMethods()) {
            if (!method.getName().startsWith("test")) { continue; }
            try { method.invoke(null); passed++; }
            catch (ReflectiveOperationException failure) { failures.add(method.getName() + ": " + failure.getCause()); }
        }
        failures.forEach(System.err::println);
        System.out.println("Scenario relation playback: " + passed + " passed, " + failures.size() + " failed");
        if (!failures.isEmpty()) { throw new AssertionError(failures.toString()); }
    }

    public static void testExtractsQuotedLeafContributionButNotItsAncestor() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        String original = original(playback);
        var selected = protocol(playback).contributions(original, List.of(APPLICATION,
                new Node("UA-1226", "UA", "Environmental Applications", "", false)));
        var leaf = selected.stream().filter(s -> s.node().id().equals(APPLICATION.id())).findFirst().orElseThrow();
        var ancestor = selected.stream().filter(s -> s.node().id().equals("UA-1226")).findFirst().orElseThrow();
        check(leaf.contributions().size() == 4,
                "Presentation, scope disclosure, freshness and the supplementary boundary retain distinct quoted contributions");
        check(leaf.contributions().getFirst().quote().startsWith("F1:"), "The public-reading contribution remains first");
        for (var contribution : leaf.contributions()) {
            check(original.contains(contribution.quote()) && !original.equals(contribution.quote()),
                    "Each local quote occurs in the unchanged original without claiming every unrelated clause");
        }
        check(ancestor.contributions().isEmpty() && ancestor.rationale().contains("does not request other analysis"),
                "The assessed environmental application heading adds no separate application");
    }

    public static void testNavigationOnlyUmbrellaCannotBeOfferedForSourceExtraction() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        expectFailure(() -> protocol(playback).contributions(original(playback),
                List.of(new Node("UA-1000", "UA", "User Applications", "", false))));
        check(playback.failures().equals(List.of("Navigation-only node offered as a source: UA-1000")),
                "The fixture rejects the umbrella even if the sender marks it as an ordinary node");
    }

    public static void testNavigationAndSeparateVerificationPreserveApplicationReadSemantics() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        var protocol = protocol(playback);
        String original = original(playback);
        var contribution = protocol.contributions(original, List.of(APPLICATION)).getFirst().contributions().getFirst();
        var root = protocol.evaluate(new Query(original, contribution, "CONSUMES", Direction.OUTGOING,
                Phase.NAVIGATE, List.of(ROOT), null)).getFirst();
        check(root.outcome() == Outcome.DESCEND, "A category is searched, never turned into an information endpoint");
        var proposal = protocol.evaluate(new Query(original, contribution, "CONSUMES", Direction.OUTGOING,
                Phase.NAVIGATE, List.of(PICTURE), null)).getFirst();
        check(proposal.outcome() == Outcome.MATCH && proposal.necessity() == Necessity.REQUIRED, "The application reads the picture");
        var checked = protocol.evaluate(new Query(original, contribution, "CONSUMES", Direction.OUTGOING,
                Phase.VERIFY, List.of(PICTURE), proposal)).getFirst();
        check(checked.outcome() == Outcome.VERIFIED, "The concrete claim must be verified in a separate call");
        check(checked.quote().equals(proposal.quote()) && checked.contribution().equals(proposal.contribution()), "Verification preserves the exact claim");
        // The real relation plan never offers an information product consuming an
        // application. An unauthored reversed prompt must fail, not invent an answer.
        expectFailure(() -> protocol.evaluate(new Query(original, contribution, "CONSUMES", Direction.INCOMING,
                Phase.NAVIGATE, List.of(PICTURE), null)));
        var write = protocol.evaluate(new Query(original, contribution, "PRODUCES", Direction.OUTGOING,
                Phase.NAVIGATE, List.of(PICTURE), null)).getFirst();
        check(write.outcome() == Outcome.REJECT, "Reading must not manufacture write access");
    }

    public static void testPairedNavigationLeavesEnoughCallsToVerifyThePicture() throws Exception {
        var historical = new RelationSearchProtocol.Templates(null, null, null, true, true);
        verifyPairedNavigation(historical);
        verifyPairedNavigation(currentTemplates());
    }

    private static void verifyPairedNavigation(RelationSearchProtocol.Templates templates) throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        var result = pictureWalk(playback, APPLICATION, "F1:", "CONSUMES", 5, templates);
        var reply = pairedReply(playback);
        check(reply.at("/rootDecision/targetId").asString().equals(ROOT.id())
                        && reply.at("/wrapperDecision/targetId").asString().equals(WRAPPER.id()),
                "The paired reply must put each candidate in its own decision slot");
        check(result.calls() == 5 && result.result().searchExhausted(),
                "The paired exchange leaves four calls for the remaining descent and independent verification");
        check(result.result().edges().size() == 1, "The exact budget still yields the authored read relationship");
        var edge = result.result().edges().getFirst();
        check(edge.sourceId().equals(APPLICATION.id()) && edge.targetId().equals(PICTURE.id())
                        && edge.type().equals("CONSUMES") && edge.evidence().outcome() == Outcome.VERIFIED,
                "A concrete endpoint and its separate verification survive the paired descent");
        check(reply.at("/rootDecision/questionOwner").isNull() && reply.at("/wrapperDecision/questionOwner").isNull(),
                "Settled paired decisions must carry explicit null ownership");
        var ordinarySchemas = Set.of("relation_sources_v2", "relation_navigate_v2", "relation_verify_v2");
        var exercised = new HashSet<String>();
        for (var call : playback.calls()) {
            var schema = RelationSearchProtocol.completionOptions(call.prompt(), 1).schemaName();
            if (!ordinarySchemas.contains(schema)) continue;
            exercised.add(schema);
            var rows = responseBody(call).path(schema.equals("relation_sources_v2") ? "selections" : "decisions");
            check(rows.isArray() && !rows.isEmpty(), "Expected provider reply rows for " + schema);
            for (var row : rows) check(row.path("questionOwner").isNull(), "Settled reply requires explicit null ownership for " + schema);
        }
        check(exercised.equals(ordinarySchemas), "The walk must exercise every ordinary current reply shape");
    }

    static RelationSearchProtocol.Templates currentTemplates() {
        var service = new RequirementRelationSearchService(null, null, null, null);
        ReflectionTestUtils.setField(service, "promptTemplates", new PromptTemplateService());
        return service.captureRelationTemplates();
    }

    public static void testCompactRelationRequestUsesTheExplicitlyAdoptedBaseline() throws Exception {
        var playback = new ScenarioLlmPlayback(ReformulationScenarioCorpus.flood());
        var adopted = original(playback) + "\n\nExplicitly adopted wording.";
        playback.registerAdoptedSource(adopted);
        var source = new Node("BP-1017", "BP", "Information Acquisition", "", false);
        String prompt = ReflectionTestUtils.invokeMethod(RelationSearchProtocol.class, "sourcePrompt",
                adopted, List.of(source), Map.of(), currentTemplates());
        var schema = RelationSearchProtocol.completionOptions(prompt, 4096).schemaName();
        check(prompt.startsWith("Relation ownership v2\n") && schema.equals("relation_sources_v2"),
                "The adopted source must exercise the current captured prompt and schema");

        playback.respond(prompt, schema);
        check(playback.failures().isEmpty() && playback.calls().size() == 1 && playback.prompts().equals(List.of(prompt)),
                "The adopted exchange must be accepted and visible in the parent evidence");
        var selection = responseBody(playback.calls().getFirst()).at("/selections/0");
        check(selection.path("nodeId").asString().equals(source.id()) && selection.path("outcome").asString().equals("EXPLICIT")
                        && selection.path("questionOwner").isNull(),
                "The adopted relation source must keep its authored and ownership-aware answer");
    }

    public static void testPairedRejectedRootDoesNotAssessTheWrapper() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        var result = pairedPictureWalk(playback, "PRODUCES", 1);
        var reply = pairedReply(playback);
        check(reply.at("/rootDecision/outcome").asString().equals("REJECT") && reply.path("wrapperDecision").isNull(),
                "Rejection of the write route must leave an explicit null wrapper slot");
        check(result.calls() == 1 && result.result().searchExhausted() && result.result().edges().isEmpty(),
                "The rejected root must finish the walk in one call without manufacturing a write relationship");
        JsonNode coverage = JSON.valueToTree(playback.relationCoverage());
        var assessed = coverage.at("/negativeAssessments/evaluatedScopes");
        check(assessed.size() == 1 && assessed.path("UA-1580@default:PRODUCES:OUTGOING:NAVIGATE:IP").asInt() == 1,
                "The negative assessment is counted once for the root and never for its unvisited wrapper");
    }

    public static void testAuthoredInputIdentityQuestionRetainsItsRequirementAuthor() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        var acquisition = new Node("BP-1017", "BP", "Information Acquisition", "", false);
        var result = pictureWalk(playback, acquisition, "F5:", "CONSUMES", 4);
        check(result.result().edges().isEmpty() && result.result().unfinished().size() == 1,
                "An unspecified upstream input identity stays open without a verified claim");
        var question = result.result().unfinished().getFirst();
        check(question.question().contains("F5 incoming observation batch")
                        && question.questionOwner() == QuestionOwner.REQUIREMENT_AUTHOR,
                "The real decoder must retain the authored external input identity question and its owner");
    }

    private static RelationSearchDistribution.WorkResult pairedPictureWalk(ScenarioLlmPlayback playback, String type,
                                                                            int targetCalls) {
        return pictureWalk(playback, APPLICATION, "F1:", type, targetCalls);
    }

    private static RelationSearchDistribution.WorkResult pictureWalk(ScenarioLlmPlayback playback, Node source,
                                                                      String quotePrefix, String type, int targetCalls) {
        return pictureWalk(playback, source, quotePrefix, type, targetCalls,
                new RelationSearchProtocol.Templates(null, null, null, true, true));
    }

    private static RelationSearchDistribution.WorkResult pictureWalk(ScenarioLlmPlayback playback, Node source,
            String quotePrefix, String type, int targetCalls, RelationSearchProtocol.Templates templates) {
        var original = original(playback);
        var awareness = new Node("IP-1005", "IP", "Situational Awareness Information Products", "", true);
        var pictures = new Node("IP-1102", "IP", "Recognized Pictures", "", true);
        var children = Map.of(ROOT, List.of(WRAPPER), WRAPPER, List.of(awareness),
                awareness, List.of(pictures), pictures, List.of(PICTURE));
        var catalogue = new RequirementRelationSearch.InputCatalogue() {
            public Node find(String id) { return source.id().equals(id) ? source : null; }
            public List<Node> roots() { return List.of(ROOT); }
            public List<Node> children(Node node) { return children.getOrDefault(node, List.of()); }
        };
        var search = new RequirementRelationSearch(catalogue, new RelationCompatibilityMatrix(),
                prompt -> JSON.readTree(playback.respond(prompt, RelationSearchProtocol.completionOptions(prompt, 4096).schemaName()))
                        .at("/choices/0/message/content").asString(), () -> { });
        var options = new RequirementRelationSearch.Options(new Limits(targetCalls + 1, 6, 8, 8), 1, 16_000, null,
                RequirementRelationSearch.BatchSchedule.FAIR_COHORTS_ORDERED_DESCENT, templates);
        var plan = search.prepare("flood-picture", original, Map.of(source.id(), 90), List.of("flood-source"), options, true);
        var item = plan.items().stream().filter(candidate -> candidate.type().equals(type) && candidate.direction() == Direction.OUTGOING
                && plan.sources().get(candidate.sourceIndex()).contributions().get(candidate.contributionIndex()).quote().startsWith(quotePrefix))
                .findFirst().orElseThrow();
        return search.evaluate(original, plan, new RelationSearchDistribution.Work(plan.preparationId(), item.ordinal(),
                item.targetRoot(), targetCalls, Math.min(item.maxQueries(), options.limits().maxWorkItems())));
    }

    private static JsonNode pairedReply(ScenarioLlmPlayback playback) {
        var paired = playback.calls().stream().filter(call -> RelationSearchProtocol.completionOptions(call.prompt(), 1)
                .schemaName().equals("relation_navigate_root_wrapper_v1")).toList();
        check(paired.size() == 1, "The worker must offer the virtual root and its wrapper in one exchange");
        return responseBody(paired.getFirst());
    }

    private static JsonNode responseBody(ScenarioLlmPlayback.Call call) {
        return JSON.readTree(JSON.readTree(call.response()).at("/choices/0/message/content").asString());
    }

    public static void testVerificationDoesNotBlindlyEchoAChangedProposal() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        var protocol = protocol(playback);
        String original = original(playback);
        var contribution = protocol.contributions(original, List.of(APPLICATION)).getFirst().contributions().getFirst();
        var proposal = protocol.evaluate(new Query(original, contribution, "CONSUMES", Direction.OUTGOING,
                Phase.NAVIGATE, List.of(PICTURE), null)).getFirst();
        var changed = new Decision(proposal.targetId(), Outcome.MATCH, "Invented unrelated obligation", proposal.quote(),
                proposal.necessity(), proposal.condition(), proposal.alternativeGroup(), proposal.rationale(), "");
        var result = protocol.evaluate(new Query(original, contribution, "CONSUMES", Direction.OUTGOING,
                Phase.VERIFY, List.of(PICTURE), changed)).getFirst();
        check(result.outcome() == Outcome.REJECT, "The corpus must recheck its authored claim, not echo any proposed text");
    }

    public static void testUnknownRequirementAndForeignCandidateFailClosed() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        expectFailure(() -> protocol(playback).contributions(original(playback) + " Changed meaning.", List.of(APPLICATION)));
        expectFailure(() -> protocol(playback).contributions(original(playback),
                List.of(new Node("FOREIGN", "UA", "Fabricated", "", false))));
        check(playback.failures().size() == 2, "Unmatched calls remain visible and cannot use a real provider fallback");
    }

    public static void testActualRelationPromptsAndRepliesRemainReviewable() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        var protocol = protocol(playback);
        var original = original(playback);
        var source = protocol.contributions(original, List.of(APPLICATION)).getFirst().contributions().getFirst();
        var query = new Query(original, source, "CONSUMES", Direction.OUTGOING, Phase.NAVIGATE, List.of(PICTURE), null);
        var proposal = protocol.evaluate(query).getFirst();
        protocol.evaluate(new Query(original, source, "CONSUMES", Direction.OUTGOING, Phase.VERIFY, List.of(PICTURE), proposal));
        check(playback.calls().size() == 3, "Extraction, navigation and verification are separate real protocol exchanges");
        for (var call : playback.calls()) {
            check(call.prompt().startsWith("You assess requirement-scoped architectural relationships. Protocol: relation-downwalk-v1.\n")
                            && call.prompt().contains(original),
                    "The full original and actual relation prompt must be retained");
            check(!call.response().isBlank(), "A response hash alone cannot support domain review");
            check(call.promptSha256().equals(ScenarioLlmPlayback.sha256(call.prompt()))
                            && call.responseSha256().equals(ScenarioLlmPlayback.sha256(call.response())),
                    "Stored text must match the exchange fingerprints");
            var reply = responseBody(call);
            for (var row : reply.path(reply.has("selections") ? "selections" : "decisions")) {
                check(!row.has("questionOwner"), "Historical prompts retain the ownership-off wire shape");
            }
        }
    }

    public static void testMissingPositiveSourceCannotBecomeAnInventedContextRejection() throws Exception {
        var fixture = ScenarioLlmPlayback.flood().fixture().deepCopy();
        var sources = (tools.jackson.databind.node.ArrayNode) fixture.at("/relationPlayback/sourceContributions");
        for (int index = 0; index < sources.size(); index++) {
            if (sources.get(index).path("nodeId").asString().equals("CP-1016")) {
                sources.remove(index);
                break;
            }
        }
        try {
            new ScenarioLlmPlayback(fixture);
            throw new AssertionError("Every positively assessed source needs an authored contribution or a reasoned rejection");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().equals("Missing positive source assessment: CP-1016"),
                    "The omitted source must fail explicitly, not disappear as navigation context");
        }
    }

    public static void testEverySelectableChannelRemainsARequiredCapability() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        var protocol = protocol(playback);
        String original = original(playback);
        var dissemination = new Node("BP-1535", "BP", "Information Retrieval and Dissemination", "", false);
        for (var channel : List.of(
                new Node("CO-1048", "CO", "Short Messaging Access Services", "", false),
                new Node("CO-1066", "CO", "Voice Access Services", "", false),
                new Node("CR-1037", "CR", "Informal Messaging Services", "", false))) {
            var contribution = protocol.contributions(original, List.of(channel)).getFirst().contributions().getFirst();
            var proposal = protocol.evaluate(new Query(original, contribution, "SUPPORTS", Direction.OUTGOING,
                    Phase.NAVIGATE, List.of(dissemination), null)).getFirst();
            check(proposal.outcome() == Outcome.MATCH && proposal.necessity() == Necessity.REQUIRED,
                    channel.id() + " must remain available even when an individual delivery uses another channel");
            check(!proposal.condition().isBlank() && proposal.alternativeGroup().isBlank(),
                    "User selection is a per-delivery condition, not a mutually exclusive architecture alternative");
            var verified = protocol.evaluate(new Query(original, contribution, "SUPPORTS", Direction.OUTGOING,
                    Phase.VERIFY, List.of(dissemination), proposal)).getFirst();
            check(verified.outcome() == Outcome.VERIFIED && verified.condition().equals(proposal.condition()),
                    "Separate verification must retain the required channel and its delivery condition");
        }
    }

    public static void testPublicReadingChannelDeliveryAndAssumedReliabilityStaySeparate() throws Exception {
        var playback = ScenarioLlmPlayback.flood();
        var node = new Node("BP-1535", "BP", "Information Retrieval and Dissemination", "", false);
        var assessment = protocol(playback).contributions(original(playback), List.of(node)).getFirst();
        check(assessment.contributions().size() == 3,
                "F1 public reading, F3 channel dispatch and A1 reliability need distinct functional scopes");
        var reading = assessment.contributions().stream().filter(part -> part.quote().startsWith("F1:")).findFirst().orElseThrow();
        var delivery = assessment.contributions().stream().filter(part -> part.quote().startsWith("F3:")).findFirst().orElseThrow();
        var reliability = assessment.contributions().stream().filter(part -> part.quote().startsWith("A1 ")).findFirst().orElseThrow();
        check(reading.condition().isBlank() && delivery.condition().isBlank(),
                "The mandatory F1/F3 functions must not depend on the supplementary A1 design assumption");
        check(reliability.condition().contains("test design assumption"), "The A1-specific scope must retain its assumption");
        check(!reading.text().contains("queue") && !delivery.text().contains("retries"),
                "Read-only and ordinary delivery scopes must not silently inherit A1 infrastructure choices");
    }

    private static RelationSearchProtocol protocol(ScenarioLlmPlayback playback) {
        return new RelationSearchProtocol(prompt -> JSON.readTree(playback.respond(prompt))
                .at("/choices/0/message/content").asString());
    }
    private static String original(ScenarioLlmPlayback playback) { return playback.fixture().at("/requirement/text").asString(); }
    private static void expectFailure(Runnable operation) {
        try { operation.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("An unknown request must fail closed");
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
