package com.taxonomy.analysis.reformulation;

import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DelegatedArchitecturePromptTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ORIGINAL = "Users may see only their own results. Architecture shall identify "
            + "the responsible function, its dependencies and evidence for each requirement.";
    private static final ReformulationPromptBuilder NODE = new ReformulationPromptBuilder(JSON);

    @Test
    void newProposalsFreezeBothResponsibilityContractsWithSourceAndCrossTaxonomyContext() {
        var frozen = ReformulationPromptBuilder.freezeInteractive(Map.of());
        assertThat(frozen).containsEntry("reformulationPromptVersion", "reformulation-node-v4")
                .containsEntry("reconcilePromptVersion", "reformulation-reconcile-v4");
        var input = node(frozen, "en");
        String nodePrompt = NODE.build(input, null);
        var review = review(input);
        var peers = new ReconciliationInput(review.baseline(), 1, review.sections(), review.statements(),
                review.questions(), List.of(), Map.of("edge", "{\"sourceCode\":\"BP\",\"targetCode\":\"IP\"}"),
                Map.of("shared-result", List.of("BP", "IP")), review.globalConstraintIds());
        String peerPrompt = new ReconcilePromptBuilder(JSON).build(peers, null);
        for (String instruction : List.of(nodePrompt.split("\nINPUT_DATA_JSON\n", 2)[0],
                peerPrompt.split("\nRECONCILIATION_DATA_JSON\n", 2)[0])) {
            assertThat(instruction).contains("responsible function", "dependencies", "evidence",
                    "workload", "permissions", "binding external");
        }
        for (String prompt : List.of(nodePrompt, peerPrompt)) {
            assertThat(prompt).contains(ORIGINAL, "source-1");
        }
        assertThat(peerPrompt).contains("cross-taxonomy", "shared-result", "edge", "SEMANTIC_REVIEW");
    }

    @Test
    void v4DefaultsAndOverridesAreCapturedForReformulationOnly() {
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        String nodeCode = "reformulation-node-v4";
        String reviewCode = "reformulation-reconcile-v4";
        var scoring = templates.analysisFingerprintTemplates(false);
        var portfolio = templates.analysisFingerprintTemplates(true);
        assertThat(scoring).doesNotContainKeys(nodeCode, reviewCode);
        assertThat(portfolio).doesNotContainKeys(nodeCode, reviewCode);
        assertThat(templates.effectiveTemplates()).containsKeys(nodeCode, reviewCode);

        templates.setTemplate(nodeCode, "Operator node instructions");
        templates.setTemplate(reviewCode, "Operator review instructions");
        assertThat(templates.analysisFingerprintTemplates(false)).isEqualTo(scoring);
        assertThat(templates.analysisFingerprintTemplates(true)).isEqualTo(portfolio);
        assertThat(ReformulationPromptBuilder.freezeInteractive(templates.effectiveTemplates()))
                .containsEntry("reformulationPrompt", "Operator node instructions")
                .containsEntry("reconcilePrompt", "Operator review instructions");
    }

    @Test
    void historicalNodeOnlyOrVersionOnlyRecoveryReconstructsExactV3Template() {
        var expected = "66e319a8ecb3f5e70ef44f48504cc6224d1cda78262f4e363414475b3336bd01";
        for (var archive : List.of(Map.of("reformulationPromptVersion", "reformulation-node-v3"),
                Map.of("reconcilePromptVersion", "reformulation-reconcile-v3"),
                Map.of("reformulationPromptVersion", "reformulation-node-v1"))) {
            var recovered = ReconcilePromptBuilder.freeze(archive);
            assertThat(recovered.get("reconcilePromptVersion")).isEqualTo("reformulation-reconcile-v3");
            assertThat(StableIdentityHash.sha256(recovered.get("reconcilePrompt"))).isEqualTo(expected);
        }
        var archived = Map.of("reconcilePrompt", "Operator text from an old proposal",
                "reconcilePromptVersion", "reformulation-reconcile-v3");
        assertThat(ReconcilePromptBuilder.freeze(archived)).containsAllEntriesOf(archived);
    }

    @Test
    void operatorCopiesOfHistoricalTemplatesKeepTheirFullCustomRouteOnNewProposals() {
        var frozen = ReformulationPromptBuilder.freezeInteractive(Map.of(
                "reformulation-node-v4", PromptTemplateService.shippedTemplate("reformulation-node-v3"),
                "reformulation-reconcile-v4", PromptTemplateService.shippedTemplate("reformulation-reconcile")));
        var input = node(frozen, "en");
        var review = review(input);
        assertThat(CompactSourceReformulation.applies(input)).isFalse();
        assertThat(CompactSourceReview.applies(review)).isFalse();
        assertThat(NODE.build(input, null)).startsWith("REFORMULATION PROMPT reformulation-node-v3;");
        assertThat(new ReconcilePromptBuilder(JSON).build(review, null))
                .startsWith("REQUIREMENT RECONCILIATION — reformulation-reconcile-v3 /");
    }

    @Test
    void historicalCompactNodeAndReviewKeepOriginalGermanAndEnglishInstructions() {
        var nodePrompt = PromptTemplateService.shippedTemplate("reformulation-node-v3");
        assertThat(StableIdentityHash.sha256(nodePrompt))
                .isEqualTo("de4046c098dccd4fa04e501a36d2c5650d8f6bb7133a25fc94403495cc001dd8");
        var frozen = Map.of("reformulationPromptVersion", "reformulation-node-v3", "reformulationPrompt", nodePrompt,
                "reconcilePromptVersion", "reformulation-reconcile-v3",
                "reconcilePrompt", PromptTemplateService.shippedTemplate("reformulation-reconcile"),
                "reformulationCompletionVersion", ReformulationCompletion.VERSION);
        for (var language : List.of("de", "en")) {
            var input = node(frozen, language);
            var review = review(input);
            assertThat(CompactSourceReformulation.applies(input)).isTrue();
            assertThat(CompactSourceReview.applies(review)).isTrue();
            var nodeInstruction = CompactSourceReformulation.prompt(input, null, JSON, NODE).split("\n\\{", 2)[0];
            var reviewInstruction = new CompactSourceReview(review, JSON).prompt(null).split("\nDATA\n", 2)[0];
            assertThat(StableIdentityHash.sha256(nodeInstruction)).isEqualTo(language.equals("de")
                    ? "fc30feeed9c31d1020c697c127825c2158eff79c93360df9283029b2aceb1fb0"
                    : "fbb930818d8c76339bca4fe0bb84ff1d5e8120268b92eff52b24b6c0a6b1a818");
            assertThat(StableIdentityHash.sha256(reviewInstruction)).isEqualTo(language.equals("de")
                    ? "0eb2ca3ed473043027f52ab09f9f4dd0d012ec598a4eea5cf996c33d1bf51064"
                    : "bf21be1b3efb5139204ba28783622b99fc0fd38489b18cc48e0263d50d74322c");
        }
    }

    @Test
    void currentCompactPromptsCarryLocalizedResponsibilityGuidance() {
        for (var language : List.of("de", "en")) {
            var input = node(ReformulationPromptBuilder.freezeInteractive(Map.of()), language);
            var review = review(input);
            assertThat(CompactSourceReformulation.applies(input)).isTrue();
            assertThat(CompactSourceReview.applies(review)).isTrue();
            for (var prompt : List.of(CompactSourceReformulation.prompt(input, null, JSON, NODE),
                    new CompactSourceReview(review, JSON).prompt(null))) {
                assertThat(prompt).contains(ORIGINAL, language.equals("de") ? "Architektur" : "architecture",
                        language.equals("de") ? "Berechtigungen" : "permissions");
            }
        }
    }

    @Test
    void compactReviewKeepsSeparateQuestionIdsForIdenticalObservationsOnTheSameSource() {
        var questions = List.of(question("q-function", "Who implements the check?"),
                question("q-evidence", "How is it proven?"));
        String response = """
                {"reviewNotes":[{"recordId":"q-function","observation":"Architecture owns this choice."},
                                {"recordId":"q-evidence","observation":"Architecture owns this choice."}]}
                """;
        var current = ReformulationPromptBuilder.freezeInteractive(Map.of());
        var historical = Map.of("reformulationPromptVersion", "reformulation-node-v3",
                "reformulationPrompt", PromptTemplateService.shippedTemplate("reformulation-node-v3"),
                "reconcilePromptVersion", "reformulation-reconcile-v3",
                "reconcilePrompt", PromptTemplateService.shippedTemplate("reformulation-reconcile"),
                "reformulationCompletionVersion", ReformulationCompletion.VERSION);
        for (var frozen : List.of(current, historical)) {
            var node = node(frozen, "en");
            var ids = questions.stream().map(DecisionQuestion::id).toList();
            var section = new Section("BP", "BP", "Process", "Review", List.of(), List.of("source-1"), ids);
            var review = new ReconciliationInput(node.baseline(), 1, List.of(section), node.directContributions(),
                    questions, List.of(), Map.of(), Map.of(), List.of("source-1"));
            assertThat(CompactSourceReview.applies(review)).isTrue();
            var findings = new CompactSourceReview(review, JSON).parse(response).findings();
            assertThat(findings).allSatisfy(f -> assertThat(f.statementIds()).containsExactly("source-1"));
            if (frozen.equals(current)) {
                assertThat(findings).extracting(ValidationReport.Finding::message).containsExactly(
                        "[q-function] Architecture owns this choice.", "[q-evidence] Architecture owns this choice.");
            } else {
                assertThat(findings).extracting(ValidationReport.Finding::message)
                        .containsExactly("Architecture owns this choice.");
            }
        }
    }

    private static DecisionQuestion question(String id, String wording) {
        var schema = new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.TEXT,
                List.of(), null, null, null);
        return new DecisionQuestion(id, new DecisionQuestion.Key(id, "clarification", "BP"), wording,
                List.of(), List.of("source-1"), schema, List.of(), List.of(), "Design review", DecisionQuestion.State.OPEN);
    }

    private static NodeSynthesisInput node(Map<String, String> frozen, String language) {
        var scope = new ReformulationBaseline.Scope("repo", "workspace", "main", 1, 1);
        var baseline = ReformulationBaseline.freeze(new ReformulationBaseline.Source(scope, 1, ORIGINAL),
                new ReformulationBaseline.Snapshot(scope, "snapshot", 1, "{}"), frozen, language, "v1");
        var span = new Statement.SourceSpan(0, ORIGINAL.length(), ORIGINAL);
        var source = new Statement("source-1", ORIGINAL, List.of(span), Statement.Provenance.ORIGINAL,
                List.of(), List.of(), null, Statement.EditingOrigin.SOURCE, "UNREVIEWED");
        return new NodeSynthesisInput(baseline, "BP", null, "Process", List.of(span), List.of(source),
                List.of(), Map.of(), List.of(), List.of(), "Preserve source and child IDs");
    }

    private static ReconciliationInput review(NodeSynthesisInput node) {
        var addition = new Statement("addition-1", "Consider reporting an error to the operator.", List.of(),
                Statement.Provenance.MODEL_ADDITION, List.of(), List.of(), null, Statement.EditingOrigin.MODEL, "UNREVIEWED");
        var section = new Section("BP", "BP", "Process", "Review", List.of(), List.of("source-1", addition.id()), List.of());
        return new ReconciliationInput(node.baseline(), 1, List.of(section), List.of(node.directContributions().getFirst(),
                addition), List.of(), List.of(), Map.of(), Map.of(), List.of("source-1"));
    }
}
