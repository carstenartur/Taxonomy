package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort;
import com.taxonomy.analysis.usecase.CandidateAnalysisAdmission;
import com.taxonomy.analysis.usecase.PreviewRequirementUseCase;
import com.taxonomy.catalog.snapshot.*;
import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dto.*;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Uses the packaged bilingual workbook, normal preview, admission and freeze paths. */
class ReferenceWorkflowPathTest {
    private static final String COMMIT = "b".repeat(40), REVISION = "00000000-0000-0000-0000-000000000001";
    private static final Set<String> ROOTS = Set.of("BP", "IP", "CR", "CP", "BR");
    private static final WorkspaceContext DESK = new WorkspaceContext("reader", "desk", "design", "civic");
    private static CatalogueSnapshotService archives;
    private record Result(CatalogueAnalysisPreview preview, RequirementEvidenceRegister register) {}
    @BeforeAll static void loadWorkbook() throws Exception {
        var source = new CatalogueSourceIdentity("civic", "desk", "design", COMMIT, "a".repeat(64));
        var snapshots = AdministrativeFragmentFactorialTest.archive().captureRevision(source, REVISION, Set.of());
        archives = mock(CatalogueSnapshotService.class);
        when(archives.captureRevision(source, REVISION, Set.of())).thenReturn(snapshots);
    }

    private Result analyze(String original, boolean strict) {
        return analyze(original, strict, null);
    }

    private Result analyze(String original, boolean strict, OrganizationFragmentUse preferred) {
        var scope = new AnalysisScope(ROOTS, AnalysisMode.FULL, true);
        var refs = strict ? List.of(new AnalysisModelBinding.Reference("rule", "profile", null, null,
                Map.of("rule", AdmbwFffmlvProfile.ID, "role", "binding", "scope", "architecture",
                        "edition", "1", "section", "C1-S1"))) : List.<AnalysisModelBinding.Reference>of();
        var model = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "civic", "desk", "design", COMMIT,
                null, "GIT_CHECKPOINT", "a".repeat(64), REVISION, "standard-v1", ROOTS, scope, "1",
                preferred == null ? Map.of() : Map.of("targetOrganizationId", preferred.targetOrgId()), refs, Set.of(), null,
                null, Map.of(), preferred == null ? Map.of() : Map.of("PROCUREMENT_AWARD", preferred));
        AnalysisAdmissionModelPort access = (workspace, commit, semanticRevision, selected) -> {
            assertThat(selected.architectureFragments()).as("requested at authorized model capture").isTrue();
            return model;
        };
        var resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveUnambiguousContextForRead()).thenReturn(DESK);
        var previews = new RetainedCataloguePreview(archives, mock(SemanticCataloguePreview.class));
        var relations = new CataloguePreviewRelationIndex(archives);
        var preview = new PreviewRequirementUseCase(access, resolver, (k,v) -> 4000, previews, relations)
                .preview(new CatalogueAnalysisPreview.Request(original, ROOTS, COMMIT, null, true));
        var cohort = new CandidateAnalysisAdmission(previews, relations, Optional.of(access)).capture(original, model, DESK, scope);
        var result = new AnalysisResult();
        result.freezeRequirementEvidence(original, cohort);
        return new Result(preview, result.getRequirementEvidence());
    }

    @Test void aLocalImplementationIsSelectedOnlyForAnAdmittedFamilyAndSurvivesTheSnapshot() throws Exception {
        String source = "Die Vergabestelle bewertet die Angebote. Das Gremium sendet den Bewertungsbericht an die Direktion. "
                + "Die Direktion unterzeichnet die Zuschlagsentscheidung.";
        var use = new OrganizationFragmentUse("buy", "Vergabe", "city", "Stadt", "award-service", "Vergabedienst",
                "UserApplication", "civic", "a".repeat(64));
        var scoped = analyze(source, false, use);
        assertThat(scoped.preview.architectureFragments().getFirst().localImplementation()).isEqualTo(use);
        var mapper = JsonMapper.builder().build();
        var loaded = mapper.readValue(mapper.writeValueAsBytes(scoped.register), RequirementEvidenceRegister.class);
        assertThat(loaded.architectureFragments()).extracting(ArchitectureFragmentMatch::localImplementation).contains(use);
        assertThat(loaded.select(Set.of()).architectureFragments()).noneMatch(m -> m.localImplementation() != null);
        assertThat(analyze(source, false).register.architectureFragments()).allMatch(m -> m.localImplementation() == null);
        assertThat(analyze(source, true, use).preview.architectureFragments()).allMatch(m -> m.localImplementation() == null);
        assertThat(analyze("Die Öffnungszeiten sind zu veröffentlichen.", false, use).preview.architectureFragments())
                .noneMatch(m -> m.localImplementation() != null);
    }

    @Test void identifiedDecisionAndReturnAreSpecifiedEvenWhenTheModelStillLacksVerifiedHandoffs() {
        String original = "Die Vergabestelle bewertet die Angebote. Das Gremium sendet den Bewertungsbericht an die Direktion. "
                + "Die Direktion unterzeichnet die Zuschlagsentscheidung. Bei Ablehnung geht der Bericht zur Überarbeitung an das Gremium zurück. "
                + "Die örtlichen Wertgrenzen bleiben offen.";
        var result = analyze(original, false);
        assertThat(result.preview.architectureFragments()).filteredOn(f -> f.id().equals("PROCUREMENT_AWARD"))
                .singleElement().satisfies(f -> {
                    assertThat(f.references()).anyMatch(r -> r.locator().contains("AW-1"));
                    assertThat(f.candidates()).extracting(ArchitectureFragmentMatch.Binding::code).contains("BR-1117");
                });
        assertThat(result.register.getWorkflowSteps()).extracting(RequirementEvidenceRegister.WorkflowStep::role)
                .containsExactlyInAnyOrder("reportSubmission", "documentedAward", "returnForRevision");
        assertThat(result.register.getOutcomeTrace().sourceDecisions()).extracting(RequirementOutcomeTrace.SourceDecision::quote)
                .containsExactly("Die örtlichen Wertgrenzen bleiben offen.");
        assertThat(result.register.getWorkflowSteps()).allMatch(step -> step.source().matches(original)
                && step.modelState() == RequirementDuty.State.OPEN && step.witnesses().isEmpty());
        var selected = result.register.select(Set.of("BP-1101"));
        assertThat(selected.getWorkflowSteps()).isEqualTo(result.register.getWorkflowSteps());
        assertThat(selected.architectureFragments()).flatExtracting(ArchitectureFragmentMatch::candidates)
                .allMatch(b -> b.code().equals("BP-1101"));
        var mapper = JsonMapper.builder().build();
        var restored = mapper.readValue(mapper.writeValueAsBytes(result.register), RequirementEvidenceRegister.class);
        restored.requireSource(original);
        assertThat(restored.getWorkflowSteps()).isEqualTo(result.register.getWorkflowSteps());
    }

    @Test void declinedProcedureVariantsAndUnspecifiedReturnRoutesCannotBeClaimedAsSourceSteps() {
        String base = "The committee evaluates tenders. The director signs the award decision. ";
        for (String variant : List.of("The report might be returned for revision.", "Does the panel submit the report to the director?",
                "If the report is rejected, the committee returns the report to the director for revision.",
                "The director does not return the report to the committee.", "If the director rejects the recommendation, it files the report.")) {
            assertThat(analyze(base + variant, false).register.getWorkflowSteps())
                    .extracting(RequirementEvidenceRegister.WorkflowStep::role).containsExactly("documentedAward");
        }
        String stated = base + "If the director rejects the recommendation, it returns the report to the committee for revision.";
        assertThat(analyze(stated, false).register.getWorkflowSteps()).extracting(RequirementEvidenceRegister.WorkflowStep::role)
                .containsExactlyInAnyOrder("documentedAward", "returnForRevision");
        var suppressed = analyze(stated, true);
        assertThat(suppressed.register.getWorkflowSteps()).isEmpty();
        assertThat(suppressed.preview.architectureFragments()).allMatch(m -> m.status() == ArchitectureFragmentMatch.Status.PROFILE_SUPPRESSED);
    }

    @Test void rejectionWithoutRevisionAndUndecidedOrNegatedSignaturesDoNotEstablishThoseSteps() {
        String procurement = "Das Gremium bewertet Angebote. Die Zuschlagsentscheidung wird geprüft. ";
        for (String excluded : List.of("Bei Ablehnung geht der Bericht an das Gremium zurück.",
                "Bei Ablehnung geht der Bericht ohne Überarbeitung an das Gremium zurück.",
                "Ob die Direktion die Zuschlagsentscheidung unterzeichnet, ist noch offen.",
                "Die Direktion unterzeichnet die Zuschlagsentscheidung nicht.",
                "Die Leitung dokumentiert die Vergabeentscheidung möglicherweise.")) {
            assertThat(analyze(procurement + excluded, false).register.getWorkflowSteps()).isEmpty();
        }
        String english = "The committee evaluates tenders. The award decision requires review. ";
        for (String excluded : List.of("Whether the director signs the award decision remains undecided.",
                "The director does not sign the award decision.", "The director signs the award decision?",
                "If the director rejects the report, it returns the report to the panel for filing.")) {
            assertThat(analyze(english + excluded, false).register.getWorkflowSteps()).isEmpty();
        }
    }

    @Test void queuedWorkPreservesTheResultAndRecoveryRequirementsButLeavesPollingAndReplyMessagesAsOptions() {
        for (String original : List.of(
                "Die Bearbeitung erfolgt im Hintergrund. Ein angenommener Auftrag darf bei einem Neustart nicht verloren gehen. "
                        + "Eine wiederholte Zustellung desselben Auftrags darf keine doppelten fachlichen Ergebnisse erzeugen. Ergebnisse müssen dauerhaft verfügbar bleiben.",
                "A background worker retrieves jobs. An accepted job must survive a worker restart. "
                        + "Redelivery of a job must not produce duplicate results. Job results must remain available.")) {
            var result = analyze(original, false);
            assertThat(result.register.getWorkflowSteps()).as(original).extracting(RequirementEvidenceRegister.WorkflowStep::role)
                    .containsExactlyInAnyOrder("restartRetention", "singleResult", "resultAvailability");
            assertThat(result.preview.architectureFragments()).filteredOn(f -> f.id().equals("BACKGROUND_JOB"))
                    .singleElement().satisfies(f -> {
                        assertThat(f.references()).hasSize(2);
                        assertThat(f.candidates()).extracting(ArchitectureFragmentMatch.Binding::code).contains("CR-1097", "CR-1142");
                    });
            assertThat(result.register.getWorkflowSteps()).allMatch(step -> step.modelState() == RequirementDuty.State.OPEN);
        }
        for (String original : List.of(
                "Background processing is available. Jobs must not be accepted. Job results must remain available.",
                "Die Bearbeitung erfolgt im Hintergrund. Aufträge dürfen nicht angenommen werden. Ergebnisse müssen verfügbar bleiben.")) {
            var excluded = analyze(original, false);
            assertThat(excluded.preview.architectureFragments()).filteredOn(f -> f.id().equals("BACKGROUND_JOB"))
                    .singleElement().satisfies(f -> assertThat(f.status()).isEqualTo(ArchitectureFragmentMatch.Status.EXCLUDED));
            assertThat(excluded.register.getWorkflowSteps()).isEmpty();
        }
        String noRequirement = "Background processing handles a job. Results might remain available. No redelivery is required.";
        assertThat(analyze(noRequirement, false).register.getWorkflowSteps()).isEmpty();
    }
}
