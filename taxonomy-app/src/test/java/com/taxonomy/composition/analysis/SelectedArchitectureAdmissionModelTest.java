package com.taxonomy.composition.analysis;

import com.taxonomy.catalog.definition.RetainedCatalogueDefinitions;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.Definition;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.Policy;
import com.taxonomy.dsl.command.ArchitectureCommand.PublishBuildingBlock;
import com.taxonomy.dsl.command.ArchitectureCommand.RelationKey;
import com.taxonomy.dsl.command.ArchitectureCommand.SetBuildingBlockPolicy;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dsl.model.CatalogueDefinitionResolver.Node;
import com.taxonomy.dsl.model.ProjectCatalogue;
import com.taxonomy.dsl.planning.ArchitectureBrief;
import com.taxonomy.dto.AnalysisMode;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.CatalogueAnalysisPreview.Relationship;
import com.taxonomy.dto.OrganizationBlockMatch;
import com.taxonomy.dto.TaxonomyResponsibilityLookup.Assignment;
import com.taxonomy.editor.ArchitectureCommandPort.Context;
import com.taxonomy.editor.ArchitectureEditorService;
import com.taxonomy.editor.ArchitectureEditorService.Document;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.workspace.model.SystemRepository;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.taxonomy.dto.AnalysisModelBinding.State.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SelectedArchitectureAdmissionModelTest {
    private static final UUID A = UUID.fromString("01010101-0101-4101-a101-010101010101");
    private static final UUID B = UUID.fromString("02020202-0202-4202-a202-020202020202");
    private static final String FIRST = "a".repeat(40), SECOND = "b".repeat(40);
    private static final RepositoryContext PROJECT = RepositoryContext.workspace("project", "workspace", "design", "reader");
    private static final WorkspaceContext WORKSPACE = new WorkspaceContext("reader", "workspace", "design", "project");
    private static final CatalogueDefinition NINE = new CatalogueDefinition("municipal-v1", true,
            List.of(new CatalogueDefinition.Root("Administrative services", "AS", "AdministrativeService")), List.of());
    private final WorkspaceResolver resolver = mock(WorkspaceResolver.class);
    private final ArchitectureEditorService editor = mock(ArchitectureEditorService.class);
    private final CatalogueSourceJournal sources = mock(CatalogueSourceJournal.class);
    private final RetainedCatalogueDefinitions definitions = spy(new RetainedCatalogueDefinitions(sources));
    private final SelectedArchitectureAdmissionModel admission =
            new SelectedArchitectureAdmissionModel(resolver, editor, definitions);

    @BeforeEach void authorize() {
        when(resolver.resolveCurrentRepositoryContextForRead()).thenReturn(PROJECT);
    }

    @Test void previewReadsTypedEvidenceFromTheSameHistoricalSemanticModelAsTheBinding() throws Exception {
        retain(A, CatalogueDefinition.standard());
        String dsl = ProjectCatalogue.initial("administration", A) + """
                element UA-1 type UserApplication {
                  title: "Permit explorer";
                }
                element CR-1 type CoreService {
                  title: "Permit data service";
                }
                relation UA-1 USES CR-1 {
                  status: "proposed";
                  provenance: "municipal architecture review";
                  x-rationale: "Check the permit against its data service.";
                }
                relation UA-1 USES CR-unknown {
                  status: "accepted";
                }
                """;
        when(editor.readSource(PROJECT, null, 4L)).thenReturn(semantic(FIRST, dsl, 4, 3, "HISTORICAL"));
        when(editor.historicalCheckpoint(eq(PROJECT), any(), isNull())).thenReturn(null);

        var preview = admission.capturePreview(WORKSPACE, null, 4L, AnalysisScope.full());

        assertEquals(4L, preview.binding().semanticRevision());
        assertEquals(StableIdentityHash.sha256(dsl), preview.binding().modelSha256());
        assertEquals(List.of(new Relationship("UA-1", "CR-1", "USES",
                "municipal architecture review", "proposed", false, "Check the permit against its data service.")),
                preview.projectRelations().stream().map(row -> row.relationship()).toList());
        assertEquals("UA", preview.projectRelations().getFirst().sourceRoot());
        assertEquals("CR", preview.projectRelations().getFirst().targetRoot());
    }

    @Test void capturedPreferenceReferencesTheLocalElementOfTheAuthorizedHistoricalModel() throws Exception {
        retain(A, CatalogueDefinition.standard());
        String initial = ProjectCatalogue.initial("administration", A) + """
                organization city {
                  title: "Stadt";
                  x-preferred-fragment.PROCUREMENT_AWARD: "award-service";
                }
                organization buying {
                  title: "Vergabestelle";
                  parentId: "city";
                }
                element award-service type UserApplication {
                  title: "Vergabeportal";
                }
                """;
        String dsl = ArchitectureBrief.store(initial, Map.of("objective", "Vergabe prüfen", "targetOrganizationId", "buying"));
        when(editor.readSource(PROJECT, null, 4L)).thenReturn(semantic(FIRST, dsl, 4, 3, "HISTORICAL"));
        var scope = new AnalysisScope(Set.of(), AnalysisMode.FULL, true);
        var preview = admission.capturePreview(WORKSPACE, null, 4L, scope);
        var captured = admission.capture(WORKSPACE, null, 4L, scope);
        assertEquals(preview.binding().fragmentPreferences(), captured.fragmentPreferences());
        var use = captured.fragmentPreferences().get("PROCUREMENT_AWARD");
        assertNotNull(use);
        assertEquals("buying", use.targetOrgId());
        assertEquals("city", use.ruleOrgId());
        assertEquals("award-service", use.elementId());
        assertEquals("Vergabeportal", use.elementTitle());
        assertEquals(PROJECT.repositoryId(), use.repositoryId());
        assertEquals(StableIdentityHash.sha256(dsl), use.modelSha256());
        assertTrue(admission.capture(WORKSPACE, null, 4L, AnalysisScope.full()).fragmentPreferences().isEmpty());
    }

    @Test void selectedPublicationUsesInheritedPolicyAndUuidMappingWithSourceAndRejectionChecks() throws Exception {
        retain(A, CatalogueDefinition.standard());
        String model = publishedBlock();
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, model));
        var app = new Node("UA-1", "UA", null, "Chat", null, null, A.toString());
        var service = new Node("CR-2", "CR", null, "Messaging", null, null, B.toString());
        doReturn(List.of(app, service)).when(definitions).analysisNodes(A.toString());
        var scope = new AnalysisScope(Set.of("UA", "CR"), AnalysisMode.FULL, true);
        var selected = admission.capturePreview(WORKSPACE, FIRST, null, scope);
        var catalogue = selected.organizationBlocks();
        String text = "Die Leitstelle benötigt einen gesicherten Chat für die Schichtübergabe.";
        var codes = Set.of("UA-1", "CR-2");
        var matches = catalogue.match(text, codes, Set.of());
        assertEquals(1, matches.size());
        var block = matches.getFirst();
        assertEquals("handover", block.blockId());
        assertEquals("2", block.version());
        assertEquals("control", block.targetOrgId());
        assertEquals("city", block.ruleOrgId());
        assertEquals("REQUIRE", block.policy());
        assertEquals(StableIdentityHash.sha256(model), block.modelSha256());
        assertTrue(block.evidence().matches(text));
        assertEquals(List.of("CR-2"), block.elements().stream().filter(OrganizationBlockMatch.Element::interfaceElement)
                .map(OrganizationBlockMatch.Element::code).toList());
        assertEquals(List.of(new OrganizationBlockMatch.Relation("UA-1", "USES", "CR-2")), block.relations());
        block.requireModel(selected.binding());
        var rejection = new CandidateCohort.RejectedRelation("UA-1", "CR-2", "USES");
        assertTrue(catalogue.match(text, codes, Set.of(rejection)).isEmpty());
        assertTrue(catalogue.match(text, Set.of("UA-1"), Set.of()).isEmpty());
        assertTrue(catalogue.match("Die Schichtübergabe darf keinen Chat verwenden.", codes, Set.of()).isEmpty());
        assertTrue(catalogue.match("Eine Fachkonferenz verwendet Chat.", codes, Set.of()).isEmpty());
        assertEquals(1, catalogue.match("The shift handover must use secure chat.", codes, Set.of()).size());

        var retrieval = new CandidateRetrievalPlan(CandidateRetrievalPlan.ADJACENT_TARGET_POLICY,
                StableIdentityHash.sha256(text), 1, List.of(), List.of(new CandidateRetrievalPlan.Query(
                        block.evidence(), "CATALOGUE_LEXICAL", List.of()))).withOrganizationBlocks(matches)
                .withAdministrativeSources(null, List.of()).withCompletePreparedRoutes().withBoundedTargetPackets();
        var cohort = new CandidateCohort(A.toString(), "CATALOGUE_LEXICAL", List.copyOf(codes), Set.of(), null, Set.of(), retrieval);
        cohort.requireSource(text);
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var saved = json.readValue(json.writeValueAsBytes(cohort), CandidateCohort.class);
        assertEquals(matches, saved.retrievalPlan().organizationBlocks());
        var result = new com.taxonomy.dto.AnalysisResult();
        result.setModelBinding(selected.binding());
        result.freezeRequirementEvidence(text, saved);
        var evidence = result.getRequirementEvidence();
        assertEquals(matches, evidence.withStopReason("PAUSED").select(codes).organizationBlocks());
        assertTrue(evidence.witnesses().isEmpty());
        assertEquals(0, evidence.getOverview().modelVerifiedWitnesses());
        var stored = json.readValue(json.writeValueAsBytes(evidence), com.taxonomy.dto.RequirementEvidenceRegister.class);
        stored.requireSource(text);
        assertEquals(evidence, stored);
        var old = json.valueToTree(stored).asObject();
        old.put("version", 10);
        assertThrows(tools.jackson.core.JacksonException.class,
                () -> json.treeToValue(old, com.taxonomy.dto.RequirementEvidenceRegister.class));
        old.remove("organizationBlocks");
        assertTrue(json.treeToValue(old, com.taxonomy.dto.RequirementEvidenceRegister.class).organizationBlocks().isEmpty());
        var partial = json.writeValueAsString(evidence.select(Set.of("UA-1")));
        assertFalse(partial.contains("organizationBlocks"));
        assertFalse(partial.contains(block.digest()));
        result.freezeRequirementEvidence(text);
        assertEquals(matches, result.getRequirementEvidence().organizationBlocks());
        result.setModelBinding(selected.binding().withScope(AnalysisScope.full()));
        result.freezeRequirementEvidence(text);
        assertTrue(result.getRequirementEvidence().organizationBlocks().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> retrieval.requireCohort(List.of("UA-1")));
        assertThrows(IllegalArgumentException.class, () -> new CandidateCohort(A.toString(), "CATALOGUE_LEXICAL",
                List.copyOf(codes), Set.of(), null, Set.of(rejection), retrieval));
        assertThrows(IllegalArgumentException.class, () -> block.requireModel(selected.binding().withScope(AnalysisScope.full())));

        // A non-unique or changed catalogue identity must not bind an imported ID by its text alone.
        doReturn(List.of(app, service, new Node("UA-3", "UA", null, "Other", null, null, A.toString())))
                .when(definitions).analysisNodes(A.toString());
        assertTrue(catalogue.match(text, codes, Set.of()).isEmpty());
    }

    @Test void excludedDisabledAndStrictSelectionsNeverOfferPublishedBlocks() throws Exception {
        retain(A, CatalogueDefinition.standard());
        String model = publishedBlock();
        var scope = new AnalysisScope(Set.of("UA", "CR"), AnalysisMode.FULL, true);
        var disabled = com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort.OrganizationBlocks.NONE;
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, model));
        assertSame(disabled, admission.capturePreview(WORKSPACE, FIRST, null, AnalysisScope.full()).organizationBlocks());
        String excluded = new ArchitectureDslCommands().apply(model, new SetBuildingBlockPolicy(
                "control", "project", "handover", Policy.EXCLUDE)).dsl();
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, excluded));
        assertSame(disabled, admission.capturePreview(WORKSPACE, FIRST, null, scope).organizationBlocks());
        String strict = ArchitectureBrief.putReference(model, "commission", Map.of(
                "identifier", "Architecture decision", "edition", "2026", "section", "4.2",
                "role", "binding", "scope", "architecture", "rule", ArchitectureBrief.ADMBW_WHOLE_CHECKPOINT));
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, strict));
        assertSame(disabled, admission.capturePreview(WORKSPACE, FIRST, null, scope).organizationBlocks());
        verify(definitions, never()).analysisNodes(any());
    }

    private static String publishedBlock() {
        String model = ProjectCatalogue.initial("administration", A) + """
                organization city {
                  title: "City";
                }
                organization control {
                  title: "Control room";
                  parentId: "city";
                }
                element importedChat type UserApplication {
                  title: "Chat";
                  x-catalogue-uuid: "%s";
                }
                element importedMessaging type CoreService {
                  title: "Messaging";
                  x-catalogue-uuid: "%s";
                }
                relation importedChat USES importedMessaging {
                  status: "accepted";
                }
                """.formatted(A, B);
        model = ArchitectureBrief.store(model, Map.of("objective", "Plan operations", "targetOrganizationId", "control"));
        var commands = new ArchitectureDslCommands();
        var definition = new Definition("handover", "2", "Chat zur Schichtübergabe", "Secure shift handover",
                List.of("importedChat", "importedMessaging"),
                List.of(new RelationKey("importedChat", "USES", "importedMessaging")), Set.of("importedMessaging"));
        String published = commands.apply(model, new PublishBuildingBlock(definition)).dsl();
        return commands.apply(published, new SetBuildingBlockPolicy("city", "project", "handover", Policy.REQUIRE)).dsl();
    }

    @Test void primarySourceReadinessUsesOnlyTheConfiguredCentralBranch() throws Exception {
        var primary = new SystemRepository();
        primary.setPrimaryRepo(true);
        primary.setRepositoryId("primary");
        primary.setDefaultBranch("published");
        var expected = RepositoryContext.centralRead("primary", "published", "mail-readiness");
        when(editor.hasSourceAtHead(expected)).thenReturn(true);

        assertTrue(admission.hasPrimarySource(primary, "mail-readiness"));
        verify(editor).hasSourceAtHead(expected);
        verifyNoInteractions(resolver, sources);
    }

    private static String brief(UUID generation) {
        var seed = ProjectCatalogue.initial("administration", generation);
        String model = ArchitectureBrief.store(seed, Map.of("objective", "Design the municipal registry", "stage", "target"));
        return ArchitectureBrief.putReference(model, "commission", Map.of("identifier", "Architecture decision",
                "edition", "2026", "section", "4.2", "role", "binding", "scope", "architecture",
                "rule", ArchitectureBrief.RULE, "relation", "DEPENDS_ON"));
    }

    @Test void previewCapturesDirectCapturedAndLegacyElementResponsibilitiesIncludingUnmodeledChildren() throws Exception {
        retain(A, CatalogueDefinition.standard());
        doReturn(List.of(catalogueNode("BP", "BP", null), catalogueNode("BP-1000", "BP", "BP"),
                catalogueNode("PROCESS.1", "BP", "BP-1000"), catalogueNode("IP-2000", "IP", "IP")))
                .when(definitions).analysisNodes(A.toString());
        var variants = Map.of(
                "x-responsible-organization-id: \"operations\";", new Assignment("operations", "Operations", "BP-1000"),
                """
                x-captured-responsibility-unit: "captured-unit";
                x-captured-responsibility-name: "Recorded unit";
                x-captured-responsibility-source: "BP-legacy";
                """, new Assignment("captured-unit", "Recorded unit", "BP-legacy"),
                "x-responsible-organization: \"Legacy operations\";", new Assignment("legacy:Legacy operations", "Legacy operations", "BP-1000"));
        for (var variant : variants.entrySet()) {
            String dsl = ProjectCatalogue.initial("administration", A) + """
                    organization operations {
                      title: "Operations";
                    }
                    element BP-1000 type BusinessProcess {
                      title: "Retain records";
                      taxonomy: "BP";
                    """ + variant.getKey() + "\n}\n";
            when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, dsl));
            var scope = new AnalysisScope(Set.of("BP"), AnalysisMode.FULL);
            var binding = admission.capturePreview(WORKSPACE, FIRST, null, scope).binding();
            assertEquals(variant.getValue(), binding.responsibilities().get("BP-1000"));
            assertEquals(variant.getValue(), binding.responsibilities().get("PROCESS.1"));
            assertEquals(Set.of("BP-1000", "PROCESS.1"), binding.responsibilities().keySet());
            assertEquals(A.toString(), binding.analysisCatalogueRevision());
            assertEquals("standard-v1", binding.catalogueDefinitionVersion());
            assertEquals(FIRST, binding.commit());
            assertEquals(StableIdentityHash.sha256(dsl), binding.modelSha256());
        }
        verify(editor, never()).readSource(PROJECT, null, null);
        verify(sources, never()).current();
    }

    private static CatalogueSourceJournal.Snapshot generation(UUID id, CatalogueSourceJournal.Use use) {
        var workbook = new CatalogueSourceJournal.InputReference(use,
                use == CatalogueSourceJournal.Use.APPLIED ? "c".repeat(64) : null, 128);
        var absent = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.NOT_USED, null, 0);
        return new CatalogueSourceJournal.Snapshot(id.toString(), Instant.EPOCH, workbook, absent, absent);
    }

    private void retain(UUID id, CatalogueDefinition definition) {
        var generation = generation(id, CatalogueSourceJournal.Use.APPLIED);
        when(sources.findRevision(id.toString())).thenReturn(Optional.of(generation));
        doReturn(definition).when(definitions).forGeneration(generation);
    }

    private static Document git(String commit, String dsl) {
        return new Document(Context.version(PROJECT, commit), dsl, "HISTORICAL", List.of(), List.of(), 0, null, "GIT_CHECKPOINT");
    }

    private static Document semantic(String commit, String dsl, long revision, long checkpointRevision, String state) {
        return new Document(Context.of(PROJECT, commit, revision), dsl, state, List.of(), List.of(),
                checkpointRevision, null, "WORKSPACE_REVISION");
    }

    @Test void capturedAdmbwRuleSurvivesReplayAndStaysOnItsSelectedCheckpoint() throws IOException {
        retain(A, CatalogueDefinition.standard());
        String ordinary = ArchitectureBrief.store(ProjectCatalogue.initial("administration", A),
                Map.of("objective", "Deliver architecture", "context", "admbw"));
        String constrained = ArchitectureBrief.putReference(ordinary, "direction-rule",
                Map.of("identifier", "Contract", "edition", "2026", "section", "4.2", "role", "binding",
                        "scope", "architecture", "rule", com.taxonomy.dsl.admbw.AdmbwFffmlvProfile.ID));
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, constrained));
        when(editor.readSource(PROJECT, SECOND, null)).thenReturn(git(SECOND, ordinary));

        var admitted = admission.capture(WORKSPACE, FIRST, null, null);
        assertEquals(RESOLVED, admitted.state());
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var retained = json.readValue(json.writeValueAsBytes(admitted), AnalysisModelBinding.class);
        assertTrue(ArchitectureBrief.requiresAdmbwRelationDirections(retained.references().getFirst().values()));
        assertTrue(admission.capture(WORKSPACE, SECOND, null, null).references().isEmpty());
    }

    @Test void reachableCheckpointFreezesItsOwnCatalogueCanonicalReferencesAndRequestedRoot() throws Exception {
        String historical = ProjectCatalogue.compareWith(brief(A), B);
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, historical));
        when(editor.readSource(PROJECT, SECOND, null)).thenReturn(git(SECOND, brief(B)));
        retain(A, NINE);
        retain(B, CatalogueDefinition.standard());
        AnalysisScope requested = new AnalysisScope(Set.of("AS"), AnalysisMode.FULL);
        var result = admission.capture(WORKSPACE, FIRST, null, requested);
        assertEquals(RESOLVED, result.state());
        assertEquals("project", result.repositoryId());
        assertEquals("design", result.branch());
        assertEquals("workspace", result.workspaceScopeKey());
        assertEquals(FIRST, result.commit());
        assertNull(result.semanticRevision());
        assertEquals(StableIdentityHash.sha256(historical), result.modelSha256());
        assertEquals(A.toString(), result.catalogueRevision());
        assertEquals(A.toString(), result.executionCatalogueRevision());
        assertEquals("municipal-v1", result.catalogueDefinitionVersion());
        assertEquals(Set.of("AS"), result.rootCodes());
        assertEquals(requested, result.scope());
        assertEquals("Design the municipal registry", result.briefFields().get("objective"));
        assertEquals(Set.of("DEPENDS_ON"), result.excludedRelationTypes());
        var reference = result.references().getFirst();
        assertNotNull(reference.sourceId());
        assertNotNull(reference.sourceVersionId());
        assertNotNull(reference.sourceFragmentId());
        assertEquals("4.2", reference.values().get("section"));
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        assertEquals(result, json.readValue(json.writeValueAsBytes(result), AnalysisModelBinding.class));
        assertEquals(9, admission.capture(WORKSPACE, FIRST, null, null).rootCodes().size());
        assertThrows(IllegalArgumentException.class, () -> admission.capture(WORKSPACE, SECOND, null, requested));
        verify(sources, never()).current();
        verify(definitions, never()).current();
    }

    @Test void legacyAndMissingOrUnretainedCatalogueNeverSubstituteAnotherGeneration() throws Exception {
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, ""));
        var legacy = admission.capture(WORKSPACE, FIRST, null, null);
        assertEquals(CATALOGUE_UNRESOLVED, legacy.state());
        assertNull(legacy.catalogueRevision());
        assertNull(legacy.briefVersion());
        assertTrue(legacy.rootCodes().isEmpty());
        verify(sources).current();
        verify(definitions, never()).forGeneration(any());
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, brief(A)));
        when(sources.findRevision(A.toString())).thenReturn(Optional.empty())
                .thenReturn(Optional.of(generation(A, CatalogueSourceJournal.Use.NOT_RETAINED)));
        for (int i = 0; i < 2; i++) {
            var result = admission.capture(WORKSPACE, FIRST, null, null);
            assertEquals(CATALOGUE_UNRESOLVED, result.state());
            assertEquals(A.toString(), result.catalogueRevision());
            assertNull(result.executionCatalogueRevision());
            assertEquals(A.toString(), result.analysisCatalogueRevision());
            assertNull(result.catalogueDefinitionVersion());
            assertEquals(Set.of(), result.rootCodes());
        }
        verify(definitions, never()).forGeneration(any());
    }

    @Test void unpinnedStartsFreezeTheAppliedExecutionCatalogueWhileModelProvenanceStaysUnknown() throws Exception {
        var first = generation(A, CatalogueSourceJournal.Use.APPLIED);
        var next = generation(B, CatalogueSourceJournal.Use.APPLIED);
        when(sources.current()).thenReturn(first).thenReturn(next);
        doReturn(NINE).when(definitions).forGeneration(first);
        doReturn(CatalogueDefinition.standard()).when(definitions).forGeneration(next);
        when(editor.readSource(PROJECT, null, null)).thenReturn(semantic(null, "", 0, 0, "READY"));
        var requested = new AnalysisScope(Set.of("AS"), AnalysisMode.FULL);
        var frozen = admission.capture(WORKSPACE, null, null, requested);
        assertEquals(CATALOGUE_UNRESOLVED, frozen.state());
        assertNull(frozen.catalogueRevision());
        assertNull(frozen.commit());
        assertEquals(A.toString(), frozen.analysisCatalogueRevision());
        assertEquals(A.toString(), frozen.executionCatalogueRevision());
        assertEquals("municipal-v1", frozen.catalogueDefinitionVersion());
        assertEquals(Set.of("AS"), frozen.rootCodes());
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        assertEquals(frozen, json.readValue(json.writeValueAsBytes(frozen), AnalysisModelBinding.class));
        assertThrows(IllegalArgumentException.class, () -> admission.capture(WORKSPACE, null, null, requested));
        assertEquals(A.toString(), frozen.analysisCatalogueRevision());
        verify(sources, times(2)).current();
        verify(definitions, never()).current();
    }

    @Test void catalogueResponsibilityIsCapturedBeforeArchitectureAndOnlyInTheRequestedTaxonomy() throws Exception {
        String original = ProjectCatalogue.initial("administration", A) + """
                organization operations {
                  title: "Operations";
                }
                organization information {
                  title: "Information management";
                }
                catalogueResponsibility BP {
                  organization: "operations";
                }
                catalogueResponsibility IP {
                  organization: "information";
                }
                """;
        var scope = new AnalysisScope(Set.of("BP"), AnalysisMode.TAXONOMIES_ONLY);
        retain(A, CatalogueDefinition.standard());
        doReturn(List.of(catalogueNode("BP", "BP", null), catalogueNode("IP", "IP", null),
                catalogueNode("BP-1000", "BP", "BP"), catalogueNode("PROCESS.1", "BP", "BP-1000"),
                catalogueNode("IP-2000", "IP", "IP"))).when(definitions).analysisNodes(A.toString());
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, original));
        when(editor.readSource(PROJECT, SECOND, null)).thenReturn(git(SECOND, original.replace("Operations", "New team name")));
        var old = admission.capture(WORKSPACE, FIRST, null, scope);
        assertEquals(Set.of("BP", "BP-1000", "PROCESS.1"), old.responsibilities().keySet());
        assertEquals(new Assignment("operations", "Operations", "BP"), old.responsibilities().get("PROCESS.1"));
        assertEquals("New team name", admission.capture(WORKSPACE, SECOND, null, scope).responsibilities().get("PROCESS.1").name());
        assertEquals("Operations", admission.resolve(old).get("PROCESS.1").name());
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        assertEquals(old, json.readValue(json.writeValueAsBytes(old), AnalysisModelBinding.class));
    }

    private static Node catalogueNode(String code, String root, String parent) {
        return new Node(code, root, parent, code, null, null);
    }

    @Test void aPreexistingJsonBindingKeepsItsRecordedPinAndAnUnretainedCurrentGenerationClaimsNoExecutionBasis() throws Exception {
        retain(A, NINE);
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, brief(A)));
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var recorded = admission.capture(WORKSPACE, FIRST, null, null);
        var fields = json.valueToTree(recorded).asObject();
        fields.remove("executionCatalogueRevision");
        var historical = json.treeToValue(fields, AnalysisModelBinding.class);
        assertNull(historical.executionCatalogueRevision());
        assertEquals(A.toString(), historical.analysisCatalogueRevision());
        verify(sources, never()).current();
        when(editor.readSource(PROJECT, SECOND, null)).thenReturn(git(SECOND, ""));
        when(sources.current()).thenReturn(generation(B, CatalogueSourceJournal.Use.NOT_RETAINED));
        var unknown = admission.capture(WORKSPACE, SECOND, null, null);
        assertEquals(CATALOGUE_UNRESOLVED, unknown.state());
        assertNull(unknown.catalogueRevision());
        assertNull(unknown.executionCatalogueRevision());
        assertNull(unknown.analysisCatalogueRevision());
        assertTrue(unknown.rootCodes().isEmpty());
        assertNull(unknown.catalogueDefinitionVersion());
    }

    @Test void unknownPolicyIsVisibleWithoutInventingAnEffectiveRule() throws IOException {
        retain(A, NINE);
        String future = brief(A).replaceFirst("(?m)^(\\s*x-brief\\.version\\s*:\\s*)[^;]+;", "$1 8;");
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, future));
        var result = admission.capture(WORKSPACE, FIRST, null, null);
        assertEquals(PROFILE_UNRESOLVED, result.state());
        assertEquals("8", result.briefVersion());
        assertEquals("UNSUPPORTED_ARCHITECTURE_BRIEF", result.profileProblem());
        assertTrue(result.excludedRelationTypes().isEmpty());
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, ProjectCatalogue.initial("administration", A)));
        assertEquals(BRIEF_UNASSIGNED, admission.capture(WORKSPACE, FIRST, null, null).state());
    }

    @Test void oldSemanticRevisionRequiresItsOwnHistoricalReceipt() throws Exception {
        String dsl = brief(A);
        retain(A, NINE);
        var document = semantic(SECOND, dsl, 2, 5, "HISTORICAL");
        when(editor.readSource(PROJECT, null, 2L)).thenReturn(document);
        when(editor.historicalCheckpoint(PROJECT, document, FIRST)).thenReturn(FIRST);
        var result = admission.capture(WORKSPACE, FIRST, 2L, null);
        assertEquals(RESOLVED, result.state());
        assertEquals(2L, result.semanticRevision());
        assertEquals(FIRST, result.commit());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> admission.capture(WORKSPACE, SECOND, 2L, null)).getStatusCode());
        var withoutReceipt = admission.capture(WORKSPACE, null, 2L, null);
        assertEquals(MODEL_UNCOMMITTED, withoutReceipt.state());
        assertNull(withoutReceipt.commit());
        assertEquals(StableIdentityHash.sha256(dsl), withoutReceipt.modelSha256());
    }

    @Test void aPendingReconciliationParentIsNeverClaimedAsAnEarlierPublishedRevision() throws Exception {
        String historical = brief(A);
        retain(A, NINE);
        var document = new Document(Context.of(PROJECT, SECOND, 4), historical, "HISTORICAL", List.of(), List.of(),
                4, "pending-reconciliation", "WORKSPACE_REVISION");
        when(editor.readSource(PROJECT, null, 4L)).thenReturn(document);
        when(editor.historicalCheckpoint(PROJECT, document, null)).thenReturn(FIRST);
        var result = admission.capture(WORKSPACE, null, 4L, null);
        assertEquals(FIRST, result.commit());
        assertEquals(RESOLVED, result.state());
        assertThrows(ResponseStatusException.class, () -> admission.capture(WORKSPACE, SECOND, 4L, null));
    }

    @Test void draftRecordsCheckpointBaseAndExactSemanticContentWithoutClaimingPublication() throws Exception {
        String dsl = brief(A);
        retain(A, NINE);
        when(editor.readSource(PROJECT, null, null)).thenReturn(semantic(FIRST, dsl, 6, 5, "READY"));
        var draft = admission.capturePreview(WORKSPACE, null, null, null);
        assertEquals(false, draft.publishedCheckpoint());
        var result = draft.binding();
        assertEquals(MODEL_UNCOMMITTED, result.state());
        assertEquals(6L, result.semanticRevision());
        assertEquals(FIRST, result.commit());
        assertEquals(StableIdentityHash.sha256(dsl), result.modelSha256());
        when(editor.readSource(PROJECT, null, 6L)).thenReturn(semantic(FIRST, dsl, 6, 6, "READY"));
        var published = admission.capturePreview(WORKSPACE, FIRST, 6L, null);
        assertEquals(true, published.publishedCheckpoint());
        assertEquals(draft.binding().commit(), published.binding().commit());
        assertEquals(RESOLVED, published.binding().state());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> admission.capture(WORKSPACE, SECOND, 6L, null)).getStatusCode());
    }

    @Test void profileChoiceUsesTheSamePublishedModelAndTheEditorsRoleAndScope() throws Exception {
        String assigned = brief(A);
        retain(A, NINE);
        when(editor.readSource(PROJECT, null, 4L)).thenReturn(semantic(FIRST, assigned, 4, 4, "READY"));
        var controller = new AnalysisProfilePreviewController(admission, Optional.empty());
        var architect = org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(
                "reader", "", List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ARCHITECT")));
        var reader = org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(
                "reader", "", List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER")));
        var known = controller.read("project", "workspace", "design", null, 4L, architect).getBody();
        assertEquals(ProfilePreview.Decision.ASSIGNED, known.decision());
        assertTrue(known.editable());
        assertFalse(controller.read("project", "workspace", "design", null, 4L, reader).getBody().editable());
        assertThrows(ResponseStatusException.class, () -> controller.read("project", "other", "design", null, 4L, architect));
        var conflict = ArchitectureBrief.putReference(assigned, "second", Map.of("identifier", "Architecture decision",
                "edition", "2027", "section", "4.2", "role", "binding", "scope", "architecture"));
        when(editor.readSource(PROJECT, null, 4L)).thenReturn(semantic(FIRST, conflict, 4, 4, "READY"));
        assertEquals(ProfilePreview.Decision.CONFLICTING_EDITIONS,
                controller.read("project", "workspace", "design", null, 4L, architect).getBody().decision());
        var binding = admission.capture(WORKSPACE, null, 4L, null);
        assertEquals(PROFILE_UNRESOLVED, binding.state());
        assertTrue(binding.excludedRelationTypes().isEmpty());
        assertEquals("REFERENCE_PROFILE_CONFLICTING_EDITIONS", binding.profileProblem());
        String open = ArchitectureBrief.putReference(assigned, "second", Map.of("identifier", "Reference to review",
                "role", "open", "scope", "architecture"));
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, open));
        var historical = controller.read("project", "workspace", "design", FIRST, null, architect);
        assertEquals("no-store", historical.getHeaders().getCacheControl());
        assertEquals(ProfilePreview.Decision.OPEN, historical.getBody().decision());
        assertFalse(historical.getBody().editable());
        assertEquals(Set.of("DEPENDS_ON"), admission.capture(WORKSPACE, FIRST, null, null).excludedRelationTypes());
        String noAssignments = ArchitectureBrief.store(ProjectCatalogue.initial("administration", A), Map.of("objective", "Develop services"));
        when(editor.readSource(PROJECT, FIRST, null)).thenReturn(git(FIRST, noAssignments));
        assertEquals(ProfilePreview.Decision.UNASSIGNED, controller.read("project", "workspace", "design", FIRST, null, architect).getBody().decision());
        assertEquals("Develop services", admission.capture(WORKSPACE, FIRST, null, null).briefFields().get("objective"));
    }

    @Test void authorizationRoutingAndUnstableWorkspaceFailBeforeBinding() throws Exception {
        for (var changed : List.of(new WorkspaceContext("other-reader", "workspace", "design", "project"),
                new WorkspaceContext("reader", "other-workspace", "design", "project"),
                new WorkspaceContext("reader", "workspace", "other-branch", "project"),
                new WorkspaceContext("reader", "workspace", "design", "other-project"))) {
            assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                    () -> admission.capture(changed, null, null, null)).getStatusCode());
        }
        verifyNoInteractions(editor);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> admission.capture(WORKSPACE, "HEAD", null, null)).getStatusCode());
        for (String state : List.of("VERSION_CHANGED", "CHECKPOINT_PENDING")) {
            when(editor.readSource(PROJECT, null, null)).thenReturn(semantic(FIRST, "", 7, 7, state));
            assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                    () -> admission.capture(WORKSPACE, null, null, null)).getStatusCode());
        }
        when(editor.readSource(PROJECT, null, null)).thenThrow(new IOException("repository unavailable"));
        var unavailable = assertThrows(ResponseStatusException.class,
                () -> admission.capture(WORKSPACE, null, null, null));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unavailable.getStatusCode());
        assertEquals("Cannot read the selected architecture version", unavailable.getReason());
        verifyNoInteractions(sources, definitions);
        verify(editor, never()).historicalCheckpoint(any(), any(), any());
    }
}
