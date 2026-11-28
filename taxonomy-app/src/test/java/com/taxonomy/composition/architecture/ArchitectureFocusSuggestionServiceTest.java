package com.taxonomy.composition.architecture;

import com.taxonomy.analysis.dto.AiTargetDtos.AiTargetDescriptor;
import com.taxonomy.analysis.dto.AiTargetDtos.AiTargetHealth;
import com.taxonomy.analysis.dto.AiTargetDtos.AiTargetMode;
import com.taxonomy.analysis.dto.AiTargetDtos.PromptBudget;
import com.taxonomy.analysis.service.AiPromptBudgetPolicy;
import com.taxonomy.analysis.service.LlmCompletionOptions;
import com.taxonomy.analysis.service.LlmService;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.editor.ArchitectureCommandPort.Context;
import com.taxonomy.extension.api.llm.ProviderId;
import com.taxonomy.editor.ArchitectureEditorService;
import com.taxonomy.workspace.service.RepositoryContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ArchitectureFocusSuggestionServiceTest {
    private final RepositoryContext scope = RepositoryContext.workspace("repo", "workspace", "draft", "alice");
    private final Context context = Context.of(scope, "ab".repeat(20), 7);
    private final ArchitectureEditorService editor = mock(ArchitectureEditorService.class);
    private final LlmService llm = mock(LlmService.class);
    private final AiPromptBudgetPolicy budget = mock(AiPromptBudgetPolicy.class);
    private final ArchitectureFocusSuggestionService service = new ArchitectureFocusSuggestionService(editor, llm, budget);
    private static final String DSL = """
            element arch-service type CoreService {
              title: "Order processing service";
              description: "Processes and validates customer orders";
            }
            element arch-app type UserApplication {
              title: "Order processing application";
              description: "Submits customer orders for validation";
            }
            element arch-product type InformationProduct {
              title: "Order information";
              description: "Customer order records";
            }
            """;

    @BeforeEach void document() throws Exception {
        when(editor.read(scope, null, null)).thenReturn(doc(DSL));
    }
    private ArchitectureEditorService.Document doc(String dsl) {
        return new ArchitectureEditorService.Document(context, dsl, "READY", List.of(), List.of(), 0, null, "WORKSPACE_REVISION");
    }
    private ArchitectureFocusSuggestionService.Request request(boolean ai) {
        return new ArchitectureFocusSuggestionService.Request(context, "arch-service", 8, ai, "en");
    }

    @Test void durableFocusRetainsNativeResponseOnlyAfterBudgetAcceptance() throws Exception {
        generative(validReply("Processes and validates customer orders"));
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        service.useChildOperations(new com.taxonomy.analysis.operation.AnalysisChildOperations() {
            @Override public <T> T execute(String kind, String fingerprint, Class<T> type, boolean dispatch,
                    java.util.function.Supplier<T> work, java.util.function.BooleanSupplier sourceCurrent) {
                assertThat(kind).isEqualTo("FOCUS_INVESTIGATION");
                assertThat(fingerprint).matches("[a-f0-9]{64}");
                assertThat(type).isEqualTo(ArchitectureFocusSuggestionService.Response.class);
                assertThat(dispatch).isTrue();
                assertThat(sourceCurrent.getAsBoolean()).isTrue();
                calls.incrementAndGet();
                var result = work.get();
                try { when(editor.read(scope, null, null)).thenReturn(doc(DSL + " ")); }
                catch (java.io.IOException unexpected) { throw new AssertionError(unexpected); }
                assertThat(sourceCurrent.getAsBoolean()).isFalse();
                return result;
            }
        });
        assertThat(service.investigate(scope, request(false)).modelCalls()).isZero();
        var assessed = service.investigate(scope, request(true));
        assertThat(assessed.outcome()).isEqualTo("ASSESSED");
        var stored = new tools.jackson.databind.ObjectMapper().valueToTree(assessed);
        com.taxonomy.analysis.operation.ChildAnalysisReceipt.validate("FOCUS_INVESTIGATION", "focus", stored);
        assertThat(calls).hasValue(1);
    }

    @Test void replayedFocusCanReturnItsNativeAssessmentWithoutAdmittingPhysicalWork() throws Exception {
        generative(validReply("Processes and validates customer orders"));
        when(llm.interactiveDispatchAvailable(false)).thenReturn(false);
        service.useChildOperations(new com.taxonomy.analysis.operation.AnalysisChildOperations() {
            @Override public <T> T execute(String kind, String fingerprint, Class<T> type, boolean dispatch,
                    java.util.function.Supplier<T> work, java.util.function.BooleanSupplier current) {
                assertThat(dispatch).isFalse();
                return work.get();
            }
        });
        assertThat(service.investigate(scope, request(true)).outcome()).isEqualTo("ASSESSED");
    }

    @Test void editedInstructionsChangeReceiptIdentityAndResetRestoresIt() throws Exception {
        generative(validReply("Processes and validates customer orders"));
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "promptTemplates", templates);
        var fingerprints = new java.util.ArrayList<String>();
        service.useChildOperations(new com.taxonomy.analysis.operation.AnalysisChildOperations() {
            @Override public <T> T execute(String kind, String fingerprint, Class<T> type, boolean dispatch,
                    java.util.function.Supplier<T> work, java.util.function.BooleanSupplier sourceCurrent) {
                fingerprints.add(fingerprint);
                return work.get();
            }
        });

        service.investigate(scope, request(true));
        templates.setTemplate("architecture-focus", "Use a short rationale.");
        service.investigate(scope, request(true));
        templates.resetTemplate("architecture-focus");
        service.investigate(scope, request(true));

        assertThat(fingerprints.getFirst()).isEqualTo(fingerprints.getLast()).isNotEqualTo(fingerprints.get(1));
        verify(llm).callLlmRaw(argThat(prompt -> prompt.contains("Use a short rationale.\n\nINPUT=")
                && prompt.contains("Use only offered directed triples.")), any());
    }

    @Test void localCandidatesUseCustomUncheckpointedElementsWithoutProviderAccess() throws Exception {
        var response = service.investigate(scope, request(false));
        assertThat(response.outcome()).isEqualTo("LOCAL_CANDIDATES");
        assertThat(response.method()).isEqualTo("LOCAL_TEXT_UNASSESSED");
        assertThat(response.modelCalls()).isZero();
        assertThat(response.context()).isEqualTo(context);
        assertThat(response.sourceHash()).matches("[a-f0-9]{64}");
        assertThat(response.suggestions()).anySatisfy(suggestion -> {
            assertThat(suggestion.sourceId()).isEqualTo("arch-app");
            assertThat(suggestion.targetId()).isEqualTo("arch-service");
            assertThat(suggestion.relationType()).isEqualTo("USES");
            assertThat(suggestion.properties()).containsEntry("x-focus-revision", "7")
                    .containsEntry("x-focus-method", "LOCAL_TEXT_UNASSESSED");
            assertThat(suggestion.evidence()).allSatisfy(evidence -> assertThat(DSL).contains(evidence.quote()));
        });
        verifyNoInteractions(llm, budget);
    }

    @Test void staleRevisionAndForeignScopeFailBeforeProviderAccess() {
        var stale = new ArchitectureFocusSuggestionService.Request(Context.of(scope, context.commit(), 6), "arch-service", 8, true, "en");
        assertThatThrownBy(() -> service.investigate(scope, stale)).hasMessageContaining("revision");
        var foreign = new ArchitectureFocusSuggestionService.Request(Context.of(RepositoryContext.workspace("repo", "other", "draft", "alice"), context.commit(), 7), "arch-service", 8, true, "en");
        assertThatThrownBy(() -> service.investigate(scope, foreign)).hasMessageContaining("context");
        verifyNoInteractions(llm, budget);
    }

    @Test void excludesExistingIncompatibleContainmentAndSelfTriples() throws Exception {
        when(editor.read(scope, null, null)).thenReturn(doc(DSL + "relation arch-app USES arch-service {\n  status: accepted;\n}\n"));
        var response = service.investigate(scope, request(false));
        assertThat(response.suggestions()).noneSatisfy(s -> {
            assertThat(s.sourceId()).isEqualTo("arch-app");
            assertThat(s.targetId()).isEqualTo("arch-service");
            assertThat(s.relationType()).isEqualTo("USES");
        }).allSatisfy(s -> {
            assertThat(s.sourceId()).isNotEqualTo(s.targetId());
            assertThat(s.relationType()).isNotEqualTo("CONTAINS");
            assertThat(s.sourceId() + " " + s.relationType() + " " + s.targetId())
                    .isNotEqualTo("arch-service USES arch-app");
        });
    }

    @Test void offeredRelationsFollowTheSelectedWorkbookAndTheAuthoredBriefTogether() throws Exception {
        var catalogue = new com.taxonomy.dsl.model.CatalogueDefinition("registry-A", false,
                List.of(new com.taxonomy.dsl.model.CatalogueDefinition.Root("Registers", "PR", "PublicRegister")),
                List.of(new com.taxonomy.dsl.model.CatalogueDefinition.Direction("PR", "DEPENDS_ON", "PR"),
                        new com.taxonomy.dsl.model.CatalogueDefinition.Direction("PR", "USES", "PR")));
        var source = """
                meta {
                  catalogueRevision: "registry-A";
                }
                element registry-a type PublicRegister {
                  title: "Registry office";
                }
                element registry-b type PublicRegister {
                  title: "Registry service";
                }
                """;
        var brief = com.taxonomy.dsl.planning.ArchitectureBrief.store(source, Map.of("objective", "Model public registers"));
        var cited = com.taxonomy.dsl.planning.ArchitectureBrief.putReference(brief, "decision", Map.of(
                "identifier", "Registry decision", "edition", "1", "section", "2", "scope", "architecture",
                "role", "binding", "rule", "exclude-relation-v1", "relation", "DEPENDS_ON"));
        service.useCatalogueDefinitions(model -> {
            assertThat(model.getCatalogueRevision()).isEqualTo("registry-A");
            return catalogue;
        });
        when(editor.read(scope, null, null)).thenReturn(doc(cited));
        var investigation = new ArchitectureFocusSuggestionService.Request(context, "registry-a", 8, false, "en");
        assertThat(service.investigate(scope, investigation).suggestions()).hasSize(2)
                .extracting(ArchitectureFocusSuggestionService.Suggestion::relationType).containsOnly("USES");
        verifyNoInteractions(llm, budget);
    }

    @Test void focusOffersOnlyMappedDirectionsWhenTheArchitectureBriefBindsTheProfile() throws Exception {
        var source = DSL + """
                element cap type Capability {
                  title: "Order processing";
                  description: "Processes and validates customer orders";
                }
                """;
        var brief = com.taxonomy.dsl.planning.ArchitectureBrief.store(source, Map.of("objective", "Model order processing"));
        var rule = Map.of("identifier", "FFFmLV", "edition", "2.0", "section", "3.2.6.1", "role", "binding",
                "scope", "architecture", "rule", com.taxonomy.dsl.admbw.AdmbwFffmlvProfile.ID);
        when(editor.read(scope, null, null)).thenReturn(doc(com.taxonomy.dsl.planning.ArchitectureBrief.putReference(brief, "delivery", rule)));
        var suggestions = service.investigate(scope, request(false)).suggestions();
        assertThat(suggestions).extracting(ArchitectureFocusSuggestionService.Suggestion::sourceId,
                        ArchitectureFocusSuggestionService.Suggestion::relationType, ArchitectureFocusSuggestionService.Suggestion::targetId)
                .containsExactlyInAnyOrder(tuple("arch-service", "FULFILLS", "cap"), tuple("cap", "REALIZES", "arch-service"));
        verifyNoInteractions(llm, budget);
    }

    @Test void unsupportedGenerationRetainsHonestUnassessedLocalCandidates() throws Exception {
        when(llm.supportsGenerativeCompletion()).thenReturn(false);
        var response = service.investigate(scope, request(true));
        assertThat(response.outcome()).isEqualTo("UNASSESSED");
        assertThat(response.modelCalls()).isZero();
        assertThat(response.suggestions()).isNotEmpty();
        verify(llm, never()).callLlmRaw(anyString(), any());
    }

    @Test void validatesOfferedTriplesAndExactQuotesAndPersistsFullProvenance() throws Exception {
        generative(validReply("Processes and validates customer orders"));
        var response = service.investigate(scope, request(true));
        assertThat(response.outcome()).isEqualTo("ASSESSED");
        assertThat(response.modelCalls()).isEqualTo(1);
        assertThat(response.method()).isEqualTo("AI:test-provider");
        assertThat(response.suggestions()).singleElement().satisfies(s -> {
            assertThat(s.rationale()).isEqualTo("The application sends orders to the validation service.");
            assertThat(s.properties()).containsEntry("x-focus-rationale", s.rationale())
                    .containsEntry("x-focus-source-hash", response.sourceHash());
            assertThat(s.properties().get("x-focus-evidence")).contains("arch-service", "description");
        });
        verify(budget).requireWithinBudget(anyString(), eq("TEST_PROVIDER"));
        verify(llm, times(1)).callLlmRaw(anyString(), any(LlmCompletionOptions.class));
    }

    @Test void malformedModelAndFabricatedQuotesAreFailuresNotAssessedNegatives() throws Exception {
        generative("not json");
        assertThat(service.investigate(scope, request(true)).outcome()).isEqualTo("FAILED");
        when(llm.callLlmRaw(anyString(), any())).thenReturn(validReply("Invented deployed connection"));
        var unsupported = service.investigate(scope, request(true));
        assertThat(unsupported.outcome()).isEqualTo("FAILED");
        assertThat(unsupported.method()).startsWith("LOCAL_TEXT_UNASSESSED");
        assertThat(unsupported.suggestions()).isNotEmpty();
    }

    @Test void emptySuccessfulAssessmentDiffersFromProviderFailure() throws Exception {
        generative("{\"suggestions\":[]}");
        assertThat(service.investigate(scope, request(true)).outcome()).isEqualTo("ASSESSED");
        when(llm.callLlmRaw(anyString(), any())).thenThrow(new IllegalStateException("unavailable"));
        assertThat(service.investigate(scope, request(true)).outcome()).isEqualTo("FAILED");
    }

    @Test void unknownSourceAndInvalidBoundsNeverSpendModelCalls() {
        assertThatThrownBy(() -> service.investigate(scope,
                new ArchitectureFocusSuggestionService.Request(context, "guessed", 8, true, "en"))).hasMessageContaining("element");
        assertThatThrownBy(() -> new ArchitectureFocusSuggestionService.Request(context, "arch-service", 25, true, "en"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ArchitectureFocusSuggestionService.Request(context, "arch-service", 8, true, "xx"))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(llm, budget);
    }

    @Test void providerCannotIntroduceAnUnofferedTripleOrDuplicateEvidenceKeys() throws Exception {
        generative(validReply("Processes and validates customer orders").replace("arch-app", "guessed-id"));
        assertThat(service.investigate(scope, request(true)).outcome()).isEqualTo("FAILED");
        when(llm.callLlmRaw(anyString(), any())).thenReturn("{\"suggestions\":[],\"suggestions\":[]}");
        assertThat(service.investigate(scope, request(true)).outcome()).isEqualTo("FAILED");
    }

    @Test void promptIncludesOnlyActualMappedRequirementContextAndEscapesSourceAsData() throws Exception {
        when(editor.read(scope, null, null)).thenReturn(doc(DSL + """
                requirement req-order {
                  title: "Order requirement";
                  text: "Orders shall be validated before fulfillment";
                }
                mapping req-order -> arch-service {
                  source: analysis;
                }
                requirement req-unrelated {
                  title: "Unrelated";
                  text: "Do not disclose unrelated context";
                }
                """));
        generative("{\"suggestions\":[]}");
        service.investigate(scope, request(true));
        var prompt = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(llm).callLlmRaw(prompt.capture(), any());
        assertThat(prompt.getValue()).contains("Orders shall be validated before fulfillment")
                .doesNotContain("Do not disclose unrelated context");
    }

    @Test void candidateLimitBoundsAiOfferAndResultAndHashChangesWithDurableSource() throws Exception {
        var bounded = new ArchitectureFocusSuggestionService.Request(context, "arch-service", 1, false, "de");
        var first = service.investigate(scope, bounded);
        assertThat(first.candidateCount()).isEqualTo(1);
        assertThat(first.suggestions()).hasSize(1);
        when(editor.read(scope, null, null)).thenReturn(doc(DSL.replace("Order information", "Revised order information")));
        assertThat(service.investigate(scope, bounded).sourceHash()).isNotEqualTo(first.sourceHash());
    }

    @Test void allScopePinsAndCheckpointIdentityMustMatchBeforeGeneration() throws Exception {
        var variants = List.of(
                new Context("other", context.workspaceScopeKey(), context.branch(), context.commit(), 7, "alice", "PRIVATE_WORKSPACE"),
                new Context("repo", context.workspaceScopeKey(), "main", context.commit(), 7, "alice", "PRIVATE_WORKSPACE"),
                new Context("repo", context.workspaceScopeKey(), "draft", context.commit(), 7, "bob", "PRIVATE_WORKSPACE"),
                new Context("repo", context.workspaceScopeKey(), "draft", context.commit(), 7, "alice", "READ_ONLY"),
                new Context("repo", context.workspaceScopeKey(), "draft", "cd".repeat(20), 7, "alice", "PRIVATE_WORKSPACE"));
        for (var changed : variants) assertThatThrownBy(() -> service.investigate(scope,
                new ArchitectureFocusSuggestionService.Request(changed, "arch-service", 8, true, "en")))
                .isInstanceOf(com.taxonomy.dsl.command.ArchitectureDslCommands.CommandProblem.class);
        when(editor.read(scope, null, null)).thenReturn(new ArchitectureEditorService.Document(context, DSL,
                "VERSION_CHANGED", List.of(), List.of(), 0, null, "WORKSPACE_REVISION"));
        assertThatThrownBy(() -> service.investigate(scope, request(true))).hasMessageContaining("not ready");
        verifyNoInteractions(llm, budget);
    }

    @Test void bindingRuleIsAppliedBeforeOfferingCandidatesToTheProvider() throws Exception {
        var brief = com.taxonomy.dsl.planning.ArchitectureBrief.store(DSL, Map.of("objective", "Model order processing"));
        var dsl = com.taxonomy.dsl.planning.ArchitectureBrief.putReference(brief, "local-rule", Map.of(
                "identifier", "Local decision", "edition", "1", "section", "4", "role", "binding",
                "scope", "architecture", "rule", "exclude-relation-v1", "relation", "USES"));
        when(editor.read(scope, null, null)).thenReturn(doc(dsl));
        generative("{\"suggestions\":[]}");
        service.investigate(scope, request(true));
        var capture = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(llm).callLlmRaw(capture.capture(), any());
        assertThat(capture.getValue()).doesNotContain("\"relationType\":\"USES\"");
        assertThat(capture.getValue()).contains("\"relationType\":");
    }

    @Test void emptyArchitectureNeighborhoodDoesNotCallAnyProvider() throws Exception {
        when(editor.read(scope, null, null)).thenReturn(doc("element arch-service type CoreService {\n  title: \"Orders\";\n}\n"));
        var response = service.investigate(scope, request(true));
        assertThat(response.outcome()).isEqualTo("NO_CANDIDATES");
        assertThat(response.candidateCount()).isZero();
        assertThat(response.suggestions()).isEmpty();
        verifyNoInteractions(llm, budget);
    }

    @Test void unrelatedElementsWithOnlyGenericGermanAndEnglishWordsDoNotBecomeCandidates() throws Exception {
        when(editor.read(scope, null, null)).thenReturn(doc("""
                element arch-service type CoreService {
                  title: "The system for radar tracking qa2b3";
                  description: "Anwendung für das System und den Prozess";
                }
                element arch-app type UserApplication {
                  title: "The system for payroll accounting qa2b3";
                  description: "Anwendung für das System und den Prozess";
                }
                """));
        var result = service.investigate(scope, request(true));
        assertThat(result.outcome()).isEqualTo("NO_CANDIDATES");
        assertThat(result.suggestions()).isEmpty();
        verifyNoInteractions(llm, budget);
    }

    @Test void recognizedLegacyDisplayDescriptionsDoNotBecomeAuthoredEvidenceInTheWorkingModel() throws Exception {
        when(editor.read(scope, null, null)).thenReturn(doc("""
                element arch-service type CoreService {
                  title: "Radar tracking";
                  description: "Requirement-scoped contribution: Shared dispatch evaluation from the retained analysis";
                }
                element arch-app type UserApplication {
                  title: "Payroll accounting";
                  description: "Requirement-scoped contribution: Shared dispatch evaluation from the retained analysis";
                }
                view analysis-earlier {
                  title: "Earlier evidence";
                  include: arch-service;
                  include: arch-app;
                  x-analysis-snapshot-id: "earlier";
                }
                """));
        assertThat(service.investigate(scope, request(true)).outcome()).isEqualTo("NO_CANDIDATES");
        verifyNoInteractions(llm, budget);
    }

    @Test void aSnapshotReusingAuthoredElementsDoesNotRemoveTheirEvidence() throws Exception {
        String authored = """
                element arch-service type CoreService {
                  title: "Inspection";
                  description: "Dispatch the aircraft clearance to each crew";
                }
                element arch-app type UserApplication {
                  title: "Flight console";
                  description: "Record dispatch acknowledgements from the crew";
                }
                """;
        var dsl = new ArchitectureDslCommands();
        var command = new AdoptAnalysisSnapshot("analysis-existing", "Earlier source", "", "a".repeat(64),
                List.of(new SnapshotElement("arch-service", "CoreService", "Captured service", "Generated presence explanation"),
                        new SnapshotElement("arch-app", "UserApplication", "Captured application", "Generated presence explanation")),
                List.of(), Map.of("x-analysis-snapshot-id", "existing"));
        when(editor.read(scope, null, null)).thenReturn(doc(dsl.apply(authored, command).dsl()));
        assertThat(service.investigate(scope, request(false)).suggestions()).isNotEmpty().allSatisfy(suggestion ->
                assertThat(suggestion.evidence()).allSatisfy(witness -> assertThat(witness.quote()).containsIgnoringCase("dispatch")));
    }

    @Test void aNewlyAdoptedDescriptionBecomesAnAuthoredBasisAfterAnExplicitEdit() throws Exception {
        String authored = """
                element arch-service type CoreService {
                  title: "Inspection";
                  description: "Dispatch the aircraft clearance to each crew";
                }
                """;
        var dsl = new ArchitectureDslCommands();
        var command = new AdoptAnalysisSnapshot("analysis-new", "Earlier source", "", "a".repeat(64),
                List.of(new SnapshotElement("arch-app", "UserApplication", "Flight console", "An arbitrary generated dispatch explanation")),
                List.of(), Map.of("x-analysis-snapshot-id", "new"));
        String adopted = dsl.apply(authored, command).dsl();
        when(editor.read(scope, null, null)).thenReturn(doc(adopted));
        assertThat(service.investigate(scope, request(false)).suggestions()).isEmpty();

        var edited = dsl.apply(adopted, new UpdateArchitectureElement("arch-app", null,
                Map.of("description", "Record dispatch acknowledgements from the crew"))).dsl();
        when(editor.read(scope, null, null)).thenReturn(doc(edited));
        assertThat(service.investigate(scope, request(false)).suggestions()).isNotEmpty().allSatisfy(suggestion ->
                assertThat(suggestion.evidence()).allSatisfy(witness -> assertThat(witness.quote()).containsIgnoringCase("dispatch")));
    }

    @Test void evidenceForDifferentPeersGetsReservedSlotsBeforeExtraRelationTypes() throws Exception {
        var result = service.investigate(scope,
                new ArchitectureFocusSuggestionService.Request(context, "arch-service", 2, false, "en"));
        assertThat(result.suggestions()).extracting(s -> "arch-service".equals(s.sourceId()) ? s.targetId() : s.sourceId())
                .containsExactlyInAnyOrder("arch-app", "arch-product");
        assertThat(result.suggestions()).allSatisfy(s -> assertThat(s.rationale()).contains("Unassessed", "order"));
    }

    @Test void navigationRootsNeverBecomeCandidateEndpointsEvenWithSharedText() throws Exception {
        when(editor.read(scope, null, null)).thenReturn(doc(DSL + """
                element CP type Capability {
                  title: "Order processing category";
                  description: "Processes and validates customer orders";
                }
                """));
        var root = new ArchitectureFocusSuggestionService.Request(context, "CP", 8, true, "en");
        assertThat(service.investigate(scope, root).outcome()).isEqualTo("NO_CANDIDATES");
        assertThat(service.investigate(scope, request(false)).suggestions())
                .noneMatch(s -> "CP".equals(s.sourceId()) || "CP".equals(s.targetId()));
        verifyNoInteractions(llm, budget);
    }

    @Test void promptAdmissionFailureDoesNotSpendACompletionOrBecomeAnAssessedNegative() throws Exception {
        generative("{\"suggestions\":[]}");
        when(budget.requireWithinBudget(anyString(), eq("TEST_PROVIDER"))).thenThrow(new IllegalArgumentException("too large"));
        var response = service.investigate(scope, request(true));
        assertThat(response.outcome()).isEqualTo("UNASSESSED");
        assertThat(response.modelCalls()).isZero();
        assertThat(response.suggestions()).isNotEmpty();
        verify(llm, never()).callLlmRaw(anyString(), any());
    }

    @Test void oversizedOutputAndControlBearingRationaleFailWithoutLosingLocalCandidates() throws Exception {
        generative("x".repeat(65_537));
        assertThat(service.investigate(scope, request(true)).outcome()).isEqualTo("FAILED");
        when(llm.callLlmRaw(anyString(), any())).thenReturn(validReply("Processes and validates customer orders")
                .replace("The application sends orders", "The application\\n sends orders"));
        assertThat(service.investigate(scope, request(true)).outcome()).isEqualTo("FAILED");
    }

    @Test void saturatedTopRankedPeerDoesNotHideAvailableCandidatesElsewhereInArchitecture() throws Exception {
        when(editor.read(scope, null, null)).thenReturn(doc(DSL + """
                relation arch-app USES arch-service {
                  status: accepted;
                }
                relation arch-app RELATED_TO arch-service {
                  status: accepted;
                }
                relation arch-service RELATED_TO arch-app {
                  status: accepted;
                }
                """));
        var response = service.investigate(scope,
                new ArchitectureFocusSuggestionService.Request(context, "arch-service", 1, false, "en"));
        assertThat(response.suggestions()).hasSize(1);
        assertThat(response.suggestions().getFirst().sourceId() + " " + response.suggestions().getFirst().targetId())
                .contains("arch-product");
    }

    @Test void actualSourceControlCharactersAreEscapedInPersistableEvidenceWithoutChangingTheQuote() throws Exception {
        String actual = "Processes " + (char) 0x85 + " and validates customer orders";
        when(editor.read(scope, null, null)).thenReturn(doc(DSL.replace("Processes and validates customer orders", actual)));
        var response = service.investigate(scope, request(false));
        assertThat(response.suggestions()).isNotEmpty();
        assertThat(response.suggestions()).allSatisfy(s -> assertThat(s.properties().values())
                .allSatisfy(v -> assertThat(v.chars().anyMatch(Character::isISOControl)).isFalse()));
        assertThat(response.suggestions()).anySatisfy(s -> assertThat(s.evidence())
                .anySatisfy(e -> assertThat(e.quote()).isEqualTo(actual)));
    }

    @Test void mockProviderStaysExplicitlyUnassessedWithoutPretendingToSpendAModelCall() throws Exception {
        when(llm.isMockMode()).thenReturn(true);
        var response = service.investigate(scope, request(true));
        assertThat(response.outcome()).isEqualTo("UNASSESSED");
        assertThat(response.method()).isEqualTo("LOCAL_TEXT_UNASSESSED:MOCK_PROVIDER");
        assertThat(response.modelCalls()).isZero();
        assertThat(response.suggestions()).isNotEmpty();
        verify(llm, never()).callLlmRaw(anyString(), any());
    }

    @Test void unavailableAdmittedProviderReturnsUnassessedWithoutAttemptingCompletion() throws Exception {
        generative(null);
        when(budget.requireWithinBudget(anyString(), eq("TEST_PROVIDER"))).thenReturn(target(false));
        var response = service.investigate(scope, request(true));
        assertThat(response.outcome()).isEqualTo("UNASSESSED");
        assertThat(response.method()).isEqualTo("LOCAL_TEXT_UNASSESSED:AI_UNAVAILABLE");
        assertThat(response.modelCalls()).isZero();
        assertThat(response.suggestions()).isNotEmpty();
        verify(llm, never()).callLlmRaw(anyString(), any());
    }

    @Test void availableProviderEmptyResponseStillCountsTheAttemptAndFails() throws Exception {
        generative(null);
        var response = service.investigate(scope, request(true));
        assertThat(response.outcome()).isEqualTo("FAILED");
        assertThat(response.modelCalls()).isEqualTo(1);
        verify(llm, times(1)).callLlmRaw(anyString(), any());
    }

    @Test void collidingMappedRequirementIdsCannotOverwriteEitherArchitectureEndpointTitle() throws Exception {
        when(editor.read(scope, null, null)).thenReturn(doc(DSL + collidingRequirements()));
        generative("{\"suggestions\":[]}");
        service.investigate(scope, request(true));
        var prompt = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(llm).callLlmRaw(prompt.capture(), any());
        assertThat(prompt.getValue()).contains("Order processing service", "Order processing application")
                .doesNotContain("Colliding requirement service title", "Colliding requirement application title",
                        "Requirement-only service claim", "Requirement-only application claim");
    }

    @Test void collidingRequirementTextCannotSatisfyEitherEndpointEvidence() throws Exception {
        when(editor.read(scope, null, null)).thenReturn(doc(DSL + collidingRequirements()));
        generative("{\"suggestions\":[]}");
        String original = validReply("Processes and validates customer orders");
        for (String reply : List.of(
                original.replace("\"field\":\"description\",\"quote\":\"Processes and validates customer orders\"",
                        "\"field\":\"text\",\"quote\":\"Requirement-only service claim\""),
                original.replace("\"field\":\"description\",\"quote\":\"Submits customer orders for validation\"",
                        "\"field\":\"text\",\"quote\":\"Requirement-only application claim\""))) {
            when(llm.callLlmRaw(anyString(), any())).thenReturn(reply);
            var response = service.investigate(scope, request(true));
            assertThat(response.outcome()).isEqualTo("FAILED");
            assertThat(response.modelCalls()).isEqualTo(1);
            assertThat(response.suggestions()).allSatisfy(s -> assertThat(s.evidence())
                    .noneSatisfy(e -> assertThat(e.field()).isEqualTo("text")));
        }
    }

    private static String collidingRequirements() {
        return """
                requirement arch-service {
                  title: "Colliding requirement service title";
                  text: "Requirement-only service claim";
                }
                mapping arch-service -> arch-service {
                  source: analysis;
                }
                requirement arch-app {
                  title: "Colliding requirement application title";
                  text: "Requirement-only application claim";
                }
                mapping arch-app -> arch-service {
                  source: analysis;
                }
                """;
    }

    private static AiTargetDescriptor target(boolean available) {
        return new AiTargetDescriptor("test-target", "Test provider", "TEST_PROVIDER", "test-model", AiTargetMode.REMOTE,
                available ? AiTargetHealth.READY : AiTargetHealth.UNAVAILABLE, available, false, false,
                new PromptBudget(120_000, 120_000, 30_000), "test-configuration", available ? null : "Missing credentials");
    }

    private void generative(String reply) {
        when(llm.interactiveDispatchAvailable(false)).thenReturn(true);
        when(llm.supportsGenerativeCompletion()).thenReturn(true);
        when(llm.getActiveProviderName()).thenReturn("test-provider");
        when(llm.getActiveProviderId()).thenReturn(new ProviderId("TEST_PROVIDER"));
        when(budget.requireWithinBudget(anyString(), eq("TEST_PROVIDER"))).thenReturn(target(true));
        when(llm.callLlmRaw(anyString(), any())).thenReturn(reply);
    }
    private static String validReply(String quote) {
        return """
                {"suggestions":[{"sourceId":"arch-app","targetId":"arch-service","relationType":"USES",
                "rationale":"The application sends orders to the validation service.","evidence":[
                {"elementId":"arch-app","field":"description","quote":"Submits customer orders for validation"},
                {"elementId":"arch-service","field":"description","quote":"%s"}]}]}
                """.formatted(quote);
    }
}
