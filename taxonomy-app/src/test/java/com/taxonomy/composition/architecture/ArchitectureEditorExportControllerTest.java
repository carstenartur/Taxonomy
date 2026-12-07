package com.taxonomy.composition.architecture;

import com.taxonomy.dsl.planning.PlanningEntry;
import com.taxonomy.dsl.planning.PlanningInformation;
import com.taxonomy.dsl.requirements.RequirementRealization;
import com.taxonomy.editor.ArchitectureCommandPort.Context;
import com.taxonomy.editor.ArchitectureEditorController;
import com.taxonomy.editor.ArchitectureEditorExportAdapter;
import com.taxonomy.editor.ArchitectureEditorProjection;
import com.taxonomy.editor.ArchitectureEditorService;
import com.taxonomy.export.ArchitecturePdfRenderer;
import com.taxonomy.export.VisioPackageBuilder;
import com.taxonomy.extension.api.integration.AdmbwQeaExport;
import com.taxonomy.extension.api.integration.IntegrationConnectorExtension;
import com.taxonomy.extension.api.integration.IntegrationContracts.ExchangeFile;
import com.taxonomy.extension.api.plugin.ExtensionCatalog;
import com.taxonomy.extension.api.plugin.ExtensionLease;
import com.taxonomy.extension.api.plugin.ExtensionUnavailableException;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.export.SvgDiagramRenderer;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.apache.poi.xdgf.usermodel.XDGFShape;
import org.apache.poi.xdgf.usermodel.XmlVisioDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class ArchitectureEditorExportControllerTest {

    private static final String HEAD = "a1".repeat(20);
    private static final String ROOT = "{20000000-0000-0000-0000-000000000001}";
    private static final byte[] BASIS = {1, 2, 3};

    private final ArchitectureEditorService service = mock(ArchitectureEditorService.class);
    private final ExtensionCatalog catalog = mock(ExtensionCatalog.class);
    private final WorkspaceResolver resolver = mock(WorkspaceResolver.class);
    private final ArchitectureEditorProjection projection =
            new ArchitectureEditorProjection(new LayeredDiagramLayoutService());
    private final ArchitectureEditorController editor =
            new ArchitectureEditorController(service, projection, resolver);
    private final ArchitectureEditorExportController exports =
            new ArchitectureEditorExportController(
                    new ArchitectureEditorExportAdapter(service, projection),
                    resolver,
                    new SvgDiagramRenderer(),
                    new ArchitecturePdfRenderer(), catalog, new VisioPackageBuilder());
    private final RepositoryContext scope = RepositoryContext.workspace(
            "repo-a", "workspace-a", "draft", "alice");

    @Test
    void admbwAssessmentUsesAnExplicitAccessibleCheckpoint() throws Exception {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
        String dsl = """
                element service type CoreService {
                  title: "Warnmeldungsdienst";
                }
                """;
        when(service.read(scope, HEAD)).thenReturn(new ArchitectureEditorService.Document(
                Context.of(scope, HEAD), dsl, "HISTORICAL", List.of(), List.of(), 0, null, "GIT_CHECKPOINT"));
        var mvc = standaloneSetup(exports).build();
        mvc.perform(get("/api/architecture/editor.admbw.json")
                        .param("repositoryId", "repo-a").param("workspaceScopeKey", "workspace-a")
                        .param("branch", "draft").param("commit", HEAD).param("projectCode", "WARN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.commit").value(HEAD))
                .andExpect(jsonPath("$.assessment.profile").value("admbw-2026.05-fffmlv-2.0-c1-s1-r7"))
                .andExpect(jsonPath("$.assessment.capabilityToService.status").value("CHANGES_REQUIRED"))
                .andExpect(jsonPath("$.assessment.capabilityToService.elements[0].name").value("Warnmeldungsdienst"));
    }

    @Test
    void admbwAssessmentRejectsMissingCommitAndForeignWorkspace() throws Exception {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
        var mvc = standaloneSetup(exports).build();
        mvc.perform(get("/api/architecture/editor.admbw.json")
                        .param("repositoryId", "repo-a").param("workspaceScopeKey", "workspace-a")
                        .param("branch", "draft").param("revision", "4").param("projectCode", "WARN"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/architecture/editor.admbw.json")
                        .param("repositoryId", "repo-a").param("workspaceScopeKey", "workspace-b")
                        .param("branch", "draft").param("commit", HEAD).param("projectCode", "WARN"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(service);
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsOnlyTheAuthorizedCheckpointAndBasisToTheNativeExporter() throws Exception {
        var values = Map.of("requirementType", "FunctionalRequirement", "derivedFrom", "operation",
                "constraintSubject", "subject", "qualityStatus", "Fachliche Prüfung ausstehend");
        loadCheckpoint(new PlanningInformation().upsert(deliverableDsl(), "REQ-1",
                new PlanningEntry("r7", "admbw-r7", "1", "MANUAL", values), false));
        var writer = mock(AdmbwQeaExport.class);
        ExtensionLease<IntegrationConnectorExtension> lease = mock(ExtensionLease.class);
        when(catalog.acquire(AdmbwQeaExport.KEY, IntegrationConnectorExtension.class)).thenReturn(lease);
        when(lease.extension()).thenReturn(writer);
        when(writer.supportsCoverageNotes()).thenReturn(true);
        standaloneSetup(exports).build().perform(nativeRequest("workspace-a"))
                .andExpect(status().isServiceUnavailable());
        verify(writer, org.mockito.Mockito.never()).exportAdmbw(any(), any(), any());
        when(writer.supportsAssessedRequirementTags()).thenReturn(true);
        byte[] nativeBytes = {4, 5, 6};
        when(writer.exportAdmbw(any(), eq(ROOT), any())).thenReturn(
                new ExchangeFile(AdmbwQeaExport.MEDIA_TYPE, "WARN-admbw.qea", nativeBytes, List.of()));

        standaloneSetup(exports).build().perform(nativeRequest("workspace-a"))
                .andExpect(status().isOk()).andExpect(content().contentType(AdmbwQeaExport.MEDIA_TYPE))
                .andExpect(header().string("X-Taxonomy-Commit", HEAD))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"WARN-admbw.qea\""))
                .andExpect(content().bytes(nativeBytes));
        var delivery = ArgumentCaptor.forClass(AdmbwQeaExport.Delivery.class);
        var bytes = ArgumentCaptor.forClass(byte[].class);
        verify(writer).exportAdmbw(delivery.capture(), eq(ROOT), bytes.capture());
        assertThat(bytes.getValue()).containsExactly(BASIS);
        assertThat(delivery.getValue().commit()).isEqualTo(HEAD);
        assertThat(delivery.getValue().coverageNotes()).contains("Delivery coverage:", "R7 scope: all checkpoint requirements",
                "not full architecture or ADMBw method conformance");
        assertThat(delivery.getValue().views()).extracting(AdmbwQeaExport.View::viewpoint).containsExactly("C1-S1", "R7");
        assertThat(delivery.getValue().views().get(1).elements()).anySatisfy(element -> {
            assertThat(element.ref()).isEqualTo("requirement:REQ-1");
            assertThat(element.requirementVersion()).isEqualTo(2);
            assertThat(element.assessedTags()).containsExactlyEntriesOf(Map.of("QS_Status", "Fachliche Prüfung ausstehend"));
        });
        verify(lease, org.mockito.Mockito.times(2)).close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/preflight"})
    void refusesForeignContextAndStructuralFindingsBeforeInvokingThePlugin(String suffix) throws Exception {
        loadCheckpoint("");
        var mvc = standaloneSetup(exports).build();
        mvc.perform(nativeRequest("workspace-b", suffix)).andExpect(status().isNotFound());
        mvc.perform(nativeRequest("workspace-a", suffix)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ADMBW_CHANGES_REQUIRED"));
        verifyNoInteractions(catalog);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/preflight"})
    void flagsTheNativePartBindingBeforeReadingTheBasis(String suffix) throws Exception {
        String dsl = deliverableDsl() + """
                element realizer type Component {
                  title: "Warning role";
                  description: "Delivers warnings";
                  x-admbw-type: "ResourceRole";
                }
                """;
        dsl = new PlanningInformation().upsert(dsl, "REQ-1", new PlanningEntry("r7", "admbw-r7", "1", "MANUAL", Map.of(
                "requirementType", "FunctionalRequirement", "derivedFrom", "operation", "constraintSubject", "subject",
                "realizer", "realizer")), false);
        loadCheckpoint(dsl);
        var mvc = standaloneSetup(exports).build();
        mvc.perform(get("/api/architecture/editor.admbw.json").param("repositoryId", "repo-a")
                        .param("workspaceScopeKey", "workspace-a").param("branch", "draft")
                        .param("commit", HEAD).param("projectCode", "WARN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assessment.requirementDerivation.status").value("REVIEW_REQUIRED"))
                .andExpect(jsonPath("$.qeaIssues[0].object").value("element:realizer"));
        mvc.perform(nativeRequest("workspace-a", suffix)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ADMBW_QEA_PART_OWNER"));
        verifyNoInteractions(catalog);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/preflight"})
    @SuppressWarnings("unchecked")
    void ordinaryNativeRouteCannotMoveAReviewedGuidedViewToAnotherRoot(String suffix) throws Exception {
        String reviewedRoot = "{20000000-0000-0000-0000-000000000002}";
        String project = "{20000000-0000-0000-0000-000000000003}";
        String dsl = deliverableDsl().replace("relation capability REALIZES service", "relation service FULFILLS capability");
        dsl = new com.taxonomy.dsl.command.ArchitectureDslCommands().apply(dsl,
                new com.taxonomy.dsl.command.ArchitectureCommand.UpsertArchitectureView("guided", "Reviewed delivery", "Reviewed native root", List.of("capability", "service", "subject", "operation"), Map.of(
                        "x-exchange-admbw-profile", com.taxonomy.dsl.admbw.AdmbwFffmlvProfile.ID,
                        "x-exchange-admbw-project-code", "WARN", "x-exchange-admbw-native-project", project,
                        "x-exchange-admbw-native-root", reviewedRoot, "x-exchange-admbw-relation-members", "service FULFILLS capability"))).dsl();
        loadCheckpoint(dsl);
        var writer = mock(AdmbwQeaExport.class);
        ExtensionLease<IntegrationConnectorExtension> lease = mock(ExtensionLease.class);
        when(catalog.acquire(AdmbwQeaExport.KEY, IntegrationConnectorExtension.class)).thenReturn(lease);
        when(lease.extension()).thenReturn(writer);
        when(writer.supportsCoverageNotes()).thenReturn(true);
        when(writer.supportsBasisInspection()).thenReturn(true);
        when(writer.inspectAdmbwBasis(any())).thenReturn(new AdmbwQeaExport.Basis("a".repeat(64), project,
                List.of(new AdmbwQeaExport.Root(ROOT, "Other root"), new AdmbwQeaExport.Root(reviewedRoot, "Reviewed root")), List.of()));
        standaloneSetup(exports).build().perform(nativeRequest("workspace-a", suffix).param("viewId", "guided"))
                .andExpect(status().isBadRequest());
        verify(writer).inspectAdmbwBasis(any());
        verify(writer, org.mockito.Mockito.never()).exportAdmbw(any(), any(), any());
        verify(writer, org.mockito.Mockito.never()).preflightAdmbw(any(), any(), any());
        verify(lease).close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/preflight"})
    void reportsAnUnavailableNativePlugin(String suffix) throws Exception {
        loadCheckpoint(deliverableDsl());
        when(catalog.acquire(AdmbwQeaExport.KEY, IntegrationConnectorExtension.class)).thenThrow(
                new ExtensionUnavailableException(AdmbwQeaExport.KEY, ExtensionUnavailableException.Reason.UNKNOWN));
        standaloneSetup(exports).build().perform(nativeRequest("workspace-a", suffix))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ADMBW_QEA_UNAVAILABLE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/preflight"})
    void wholeCheckpointDeliveryChecksOmittedObjectsBeforeCallingTheNativeWriter(String suffix) throws Exception {
        loadCheckpoint(deliverableDsl() + """
                element procedure type Process {
                  title: "Administrative procedure";
                }
                view selected {
                  title: "Delivery";
                  include: capability;
                  include: service;
                }
                """);
        standaloneSetup(exports).build().perform(nativeRequest("workspace-a", suffix)
                        .param("viewId", "selected").param("requireCompleteCoverage", "true"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("ADMBW_QEA_INCOMPLETE_COVERAGE"))
                .andExpect(jsonPath("$.dependencies[0]").value("element:procedure · OUTSIDE_SELECTED_C1_S1_VIEW"));
        verifyNoInteractions(catalog);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/preflight"})
    void authoredWholeArchitectureRuleCannotBeOverriddenByTheExportRequest(String suffix) throws Exception {
        var source = deliverableDsl() + """
                element extra type Process {
                  title: "Outside delivery";
                }
                view focus {
                  title: "Delivery";
                  include: capability;
                  include: service;
                }
                """;
        var brief = com.taxonomy.dsl.planning.ArchitectureBrief.store(source, Map.of("objective", "Deliver a whole checkpoint"));
        loadCheckpoint(com.taxonomy.dsl.planning.ArchitectureBrief.putReference(brief, "delivery",
                Map.of("identifier", "ADMBw / FFFmLV", "edition", "2026.05 / 2.0", "section", "3.2.6.1, 3.2.8.3",
                        "role", "binding", "scope", "architecture", "rule",
                        com.taxonomy.dsl.planning.ArchitectureBrief.ADMBW_WHOLE_CHECKPOINT)));
        standaloneSetup(exports).build().perform(nativeRequest("workspace-a", suffix)
                        .param("viewId", "focus").param("requireCompleteCoverage", "false"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("ADMBW_QEA_INCOMPLETE_COVERAGE"));
        verifyNoInteractions(catalog);
    }

    @Test
    @SuppressWarnings("unchecked")
    void preflightChecksTheExactDeliveryWithoutReturningOrExportingAFile() throws Exception {
        loadCheckpoint(deliverableDsl());
        var writer = mock(AdmbwQeaExport.class);
        ExtensionLease<IntegrationConnectorExtension> lease = mock(ExtensionLease.class);
        when(catalog.acquire(AdmbwQeaExport.KEY, IntegrationConnectorExtension.class)).thenReturn(lease);
        when(lease.extension()).thenReturn(writer);
        when(writer.supportsCoverageNotes()).thenReturn(true);
        when(writer.supportsDeliveryPreflight()).thenReturn(true);

        standaloneSetup(exports).build().perform(nativeRequest("workspace-a", "/preflight")
                        .param("requireCompleteCoverage", "true"))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Taxonomy-Commit", HEAD))
                .andExpect(header().doesNotExist("Content-Disposition"))
                .andExpect(jsonPath("$.commit").value(HEAD))
                .andExpect(jsonPath("$.coverage").isString());
        var delivery = ArgumentCaptor.forClass(AdmbwQeaExport.Delivery.class);
        var bytes = ArgumentCaptor.forClass(byte[].class);
        verify(writer).preflightAdmbw(delivery.capture(), eq(ROOT), bytes.capture());
        assertThat(delivery.getValue().commit()).isEqualTo(HEAD);
        assertThat(delivery.getValue().coverageNotes()).contains("R7 scope: all checkpoint requirements");
        assertThat(bytes.getValue()).containsExactly(BASIS);
        verify(writer, org.mockito.Mockito.never()).exportAdmbw(any(), any(), any());
        verify(lease).close();
    }

    @Test
    @SuppressWarnings("unchecked")
    void preflightRequiresCapabilityAndReleasesTheLeaseAfterNativeRejection() throws Exception {
        loadCheckpoint(deliverableDsl());
        var writer = mock(AdmbwQeaExport.class);
        ExtensionLease<IntegrationConnectorExtension> lease = mock(ExtensionLease.class);
        when(catalog.acquire(AdmbwQeaExport.KEY, IntegrationConnectorExtension.class)).thenReturn(lease);
        when(lease.extension()).thenReturn(writer);
        when(writer.supportsCoverageNotes()).thenReturn(true);
        var mvc = standaloneSetup(exports).build();
        mvc.perform(nativeRequest("workspace-a", "/preflight"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ADMBW_QEA_UNAVAILABLE"));
        verify(writer, org.mockito.Mockito.never()).preflightAdmbw(any(), any(), any());

        when(writer.supportsDeliveryPreflight()).thenReturn(true);
        org.mockito.Mockito.doThrow(new IllegalArgumentException("QEA_ADMBW_DIAGRAM_EXISTS: diagram exists"))
                .when(writer).preflightAdmbw(any(), any(), any());
        mvc.perform(nativeRequest("workspace-a", "/preflight"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("QEA_ADMBW_DIAGRAM_EXISTS: diagram exists"));
        verify(writer, org.mockito.Mockito.never()).exportAdmbw(any(), any(), any());
        verify(lease, org.mockito.Mockito.times(2)).close();
    }

    @Test
    void aSelectedCleanViewDisclosesTheWholeCheckpointAndPartialSourceAnalysis() throws Exception {
        loadCheckpoint(deliverableDsl() + """
                element process type Process {
                  title: "Distribute warnings";
                }
                relation service SUPPORTS process {
                  status: "accepted";
                }
                mapping REQ-1 -> service {
                  source: "manual";
                }
                view focused {
                  title: "Capability mapping";
                  include: capability;
                  include: service;
                }
                view original-analysis {
                  title: "Original analysis";
                  include: process;
                  x-analysis-snapshot-id: "saved-analysis";
                  x-analysis-status: "PARTIAL";
                }
                """);
        standaloneSetup(exports).build().perform(get("/api/architecture/editor.admbw.json")
                        .param("repositoryId", "repo-a").param("workspaceScopeKey", "workspace-a")
                        .param("branch", "draft").param("commit", HEAD).param("projectCode", "WARN")
                        .param("viewId", "focused"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assessment.capabilityToService.status").value("REVIEW_REQUIRED"))
                .andExpect(jsonPath("$.assessment.requirementDerivation.status").value("REVIEW_REQUIRED"))
                .andExpect(jsonPath("$.assessment.coverage.status").value("PARTIAL"))
                .andExpect(jsonPath("$.assessment.coverage.elements.total").value(5))
                .andExpect(jsonPath("$.assessment.coverage.elements.represented").value(4))
                .andExpect(jsonPath("$.assessment.coverage.relations.represented").value(1))
                .andExpect(jsonPath("$.assessment.coverage.mappings.omitted").value(1))
                .andExpect(jsonPath("$.assessment.coverage.sourceAnalyses[0].snapshotId").value("saved-analysis"))
                .andExpect(jsonPath("$.assessment.coverage.sourceAnalyses[0].status").value("PARTIAL"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void anOlderPluginCannotSilentlyDropTheDeliveryCoverage() throws Exception {
        loadCheckpoint(deliverableDsl());
        var writer = mock(AdmbwQeaExport.class);
        ExtensionLease<IntegrationConnectorExtension> lease = mock(ExtensionLease.class);
        when(catalog.acquire(AdmbwQeaExport.KEY, IntegrationConnectorExtension.class)).thenReturn(lease);
        when(lease.extension()).thenReturn(writer);
        standaloneSetup(exports).build().perform(nativeRequest("workspace-a"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ADMBW_QEA_UNAVAILABLE"));
        verify(writer, org.mockito.Mockito.never()).exportAdmbw(any(), any(), any());
        verify(lease).close();
    }

    private void loadCheckpoint(String dsl) throws Exception {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
        when(service.read(scope, HEAD)).thenReturn(new ArchitectureEditorService.Document(
                Context.of(scope, HEAD), dsl, "HISTORICAL", List.of(), List.of(), 0, null, "GIT_CHECKPOINT"));
    }

    private static MockHttpServletRequestBuilder nativeRequest(String workspace) {
        return nativeRequest(workspace, "");
    }

    private static MockHttpServletRequestBuilder nativeRequest(String workspace, String suffix) {
        return post("/api/architecture/editor.admbw.qea" + suffix).param("repositoryId", "repo-a")
                .param("workspaceScopeKey", workspace).param("branch", "draft").param("commit", HEAD)
                .param("projectCode", "WARN").param("rootPackageGuid", ROOT)
                .contentType(AdmbwQeaExport.MEDIA_TYPE).content(BASIS);
    }

    private static String deliverableDsl() {
        String requirement = "The service must deliver warnings.";
        String dsl = """
                element capability type Capability {
                  title: "Warning";
                  description: "Send warnings";
                  x-admbw-catalogue-guid: "{67AEAD63-403A-48FD-A022-174DC3037CE2}";
                  x-admbw-catalogue-reference: "Example catalogue";
                }
                element service type CoreService {
                  title: "Warning service";
                  description: "Issues warnings";
                  x-admbw-type: "ServiceSpecification";
                }
                relation capability REALIZES service {
                  status: "accepted";
                }
                element operation type Component {
                  title: "Operation";
                  description: "Operating constraint";
                  x-admbw-type: "OperationalConstraint";
                }
                element subject type Component {
                  title: "Role";
                  description: "Operating role";
                  x-admbw-type: "OperationalRole";
                  x-admbw-catalogue-guid: "{55AEAD63-403A-48FD-A022-174DC3037CE2}";
                  x-admbw-catalogue-reference: "Example catalogue";
                }
                requirement REQ-1 {
                  title: "Warn";
                  text: "%s";
                  x-version: "2";
                  x-content-hash: "%s";
                }
                """.formatted(requirement, RequirementRealization.textHash(requirement));
        return new PlanningInformation().upsert(dsl, "REQ-1", new PlanningEntry("r7", "admbw-r7", "1", "MANUAL", Map.of(
                "requirementType", "FunctionalRequirement", "derivedFrom", "operation", "constraintSubject", "subject")), false);
    }

    @Test
    void selectedAdoptionViewExportsTheSameServerDerivedMembershipAsTheEditor() throws Exception {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
        var commands = new com.taxonomy.dsl.command.ArchitectureDslCommands();
        String dsl = commands.apply("",new com.taxonomy.dsl.command.ArchitectureCommand.AdoptAnalysisSnapshot(
                "analysis-view","Frozen graph","Old text","a".repeat(64),
                List.of(new com.taxonomy.dsl.command.ArchitectureCommand.SnapshotElement("system","System","Included title","")),List.of(),java.util.Map.of())).dsl();
        dsl = commands.apply(dsl,new com.taxonomy.dsl.command.ArchitectureCommand.CreateArchitectureElement("outside","System",java.util.Map.of("title","Outside title"))).dsl();
        var document = new ArchitectureEditorService.Document(Context.of(scope,HEAD,1),dsl,"READY",List.of(),List.of(),0,null,"WORKSPACE_REVISION");
        when(service.read(scope,null,1L)).thenReturn(document);
        var selected = exports.svg("repo-a","workspace-a","draft",null,1L,null,null,"analysis-view");
        assertThat(selected.getBody()).contains("Included title").doesNotContain("Outside title");
        assertThat(exports.svg("repo-a","workspace-a","draft",null,1L).getBody()).contains("Outside title");
    }

    @Test
    void visioContainsOnlyTheSelectedCheckpointViewWithItsEditableRelationship() throws Exception {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
        String dsl = """
                element capability type Capability {
                  title: "Warn the population";
                }
                element delivery type System {
                  title: "Warning service";
                }
                element outside type System {
                  title: "Unrelated system";
                }
                relation capability REALIZED_BY delivery {
                  status: accepted;
                  provenance: "Reviewed at checkpoint";
                  confidence: 0.83;
                }
                relation capability REALIZED_BY outside {
                  status: proposed;
                }
                view reviewed {
                  title: "Reviewed warnings";
                  include: capability;
                  include: delivery;
                }
                """;
        when(service.read(scope, HEAD, null)).thenReturn(new ArchitectureEditorService.Document(
                Context.of(scope, HEAD), dsl, "HISTORICAL", List.of(), List.of(), 0, null, "GIT_CHECKPOINT"));
        var mvc = standaloneSetup(exports).build();
        String path = "/api/architecture/editor.vsdx?repositoryId=repo-a&workspaceScopeKey=workspace-a&branch=draft";
        var response = mvc.perform(get(path).param("commit", HEAD).param("viewId", "reviewed").locale(java.util.Locale.ENGLISH))
                .andExpect(status().isOk()).andExpect(content().contentType("application/vnd.ms-visio.drawing"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=architecture.vsdx"))
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(header().string("ETag", "\"" + HEAD + "\""))
                .andExpect(header().string("X-Taxonomy-Source", "GIT_CHECKPOINT")).andReturn().getResponse();
        try (var drawing = new XmlVisioDocument(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            var properties = drawing.getProperties().getCustomProperties();
            assertThat(properties.getProperty("taxonomy.commit").getLpwstr()).isEqualTo(HEAD);
            assertThat(properties.getProperty("taxonomy.viewId").getLpwstr()).isEqualTo("reviewed");
            assertThat(drawing.getPages()).hasSize(1);
            var page = drawing.getPages().iterator().next();
            assertThat(page.getName()).isEqualTo("Reviewed warnings");
            Map<String, XDGFShape> shapes = new HashMap<>();
            for (var shape : page.getContent().getTopLevelShapes()) {
                var data = visioShapeData(shape);
                assertThat(data).doesNotContainKeys("taxonomy.relevance", "taxonomy.depth");
                assertThat(shapes.put(data.get("taxonomy.id"), shape)).isNull();
            }
            String relationId = "capability REALIZED_BY delivery";
            assertThat(shapes).containsOnlyKeys("capability", "delivery", relationId);
            assertThat(visioShapeData(shapes.get("capability"))).containsEntry("taxonomy.type", "Capability")
                    .containsEntry("taxonomy.label", "Warn the population");
            assertThat(visioShapeData(shapes.get("delivery"))).containsEntry("taxonomy.type", "System")
                    .containsEntry("taxonomy.label", "Warning service");
            var connector = shapes.get(relationId);
            assertThat(visioShapeData(connector)).containsEntry("taxonomy.type", "REALIZED_BY")
                    .containsEntry("taxonomy.sourceId", "capability").containsEntry("taxonomy.targetId", "delivery")
                    .containsEntry("taxonomy.status", "accepted").containsEntry("taxonomy.confidence", "0.83")
                    .containsEntry("taxonomy.provenance", "Reviewed at checkpoint");
            assertThat(page.getContent().getConnections()).extracting(
                    c -> c.getFromShape().getID(), c -> c.getFromCellName(), c -> c.getToShape().getID())
                    .containsExactlyInAnyOrder(
                            org.assertj.core.groups.Tuple.tuple(connector.getID(), "BeginX", shapes.get("capability").getID()),
                            org.assertj.core.groups.Tuple.tuple(connector.getID(), "EndX", shapes.get("delivery").getID()));
        }
        mvc.perform(get(path).param("commit", HEAD).param("viewId", "unknown"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.field").value("viewId"));
    }

    private static Map<String, String> visioShapeData(XDGFShape shape) {
        var values = new HashMap<String, String>();
        for (var section : shape.getXmlObject().getSectionList()) {
            if (!"Property".equals(section.getN())) continue;
            for (var row : section.getRowList()) {
                var cells = new HashMap<String, String>();
                row.getCellList().forEach(cell -> cells.put(cell.getN(), cell.getV()));
                values.put(cells.get("Label"), cells.get("Value"));
            }
        }
        return values;
    }

    @Test
    void visioRequiresAnExactStandInTheAuthenticatedWorkspace() throws Exception {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
        var mvc = standaloneSetup(exports).build();
        String path = "/api/architecture/editor.vsdx?repositoryId=repo-a&branch=draft";
        mvc.perform(get(path).param("workspaceScopeKey", "workspace-a"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_COMMAND"));
        mvc.perform(get(path).param("workspaceScopeKey", "workspace-b").param("commit", HEAD))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.field").value("context"));
        verifyNoInteractions(service);
    }

    @Test
    void exportRequiresAnExactRevisionOrVersionThroughSpringMvc() throws Exception {
        var mvc = standaloneSetup(exports).build();

        mvc.perform(get("/api/architecture/editor.svg")
                        .param("repositoryId", "repo-a")
                        .param("workspaceScopeKey", "workspace-a")
                        .param("branch", "draft"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_COMMAND"))
                .andExpect(jsonPath("$.detail").value(
                        "An exact revision or version is required for export"));

        verifyNoInteractions(service, resolver);
    }

    @Test
    void guessedContextIsNotFoundBeforeAnyModelHistoryOrExportRead() {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);

        assertThatThrownBy(() -> exports.svg(
                "repo-a", "workspace-b", "draft", HEAD, null))
                .isInstanceOf(com.taxonomy.dsl.command.ArchitectureDslCommands.CommandProblem.class);
        assertThatThrownBy(() -> exports.pdf(
                "repo-a", "workspace-a", "main", HEAD, null))
                .isInstanceOf(com.taxonomy.dsl.command.ArchitectureDslCommands.CommandProblem.class);

        verifyNoInteractions(service);
    }

    @Test
    void immutableJsonSvgAndPdfShareTheSameCommitAndGeometry() throws Exception {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
        String dsl = "element arch-instance type System {\n  title: \"System title\";\n}\n";
        var document = new ArchitectureEditorService.Document(
                Context.of(scope, HEAD), dsl, "HISTORICAL", List.of(), List.of(),
                0, null, "GIT_CHECKPOINT");
        when(service.read(scope, HEAD, null)).thenReturn(document);

        String requestedCommit = HEAD.toUpperCase(java.util.Locale.ROOT);
        var uppercaseDocument = new ArchitectureEditorService.Document(
                Context.of(scope, requestedCommit), dsl, "HISTORICAL", List.of(), List.of(),
                0, null, "GIT_CHECKPOINT");
        when(service.read(scope, requestedCommit, null)).thenReturn(uppercaseDocument);

        var json = editor.read("repo-a", "workspace-a", "draft", HEAD, null);
        var svg = exports.svg("repo-a", "workspace-a", "draft", HEAD, null);
        var pdf = exports.pdf("repo-a", "workspace-a", "draft", requestedCommit, null);

        assertThat(json.getBody().scene().nodes()).hasSize(1);
        assertThat(svg.getBody()).contains("System title", "arch-instance");
        assertThat(json.getHeaders().getETag()).isEqualTo("\"" + HEAD + "\"");
        assertThat(svg.getHeaders().getETag()).isEqualTo(json.getHeaders().getETag());
        assertThat(pdf.getHeaders().getETag()).isEqualTo(json.getHeaders().getETag());
        for (var responseItem : List.of(json, svg, pdf)) {
            assertThat(responseItem.getHeaders().getFirst("X-Taxonomy-Source"))
                    .isEqualTo("GIT_CHECKPOINT");
            assertThat(responseItem.getHeaders().getFirst("X-Taxonomy-Semantic-Revision"))
                    .isNull();
        }
        assertThat(svg.getHeaders().getFirst("X-Taxonomy-Layout-Source"))
                .isEqualTo("DERIVED_SERVER_LAYOUT");
        assertThat(pdf.getHeaders().getFirst("X-Taxonomy-Layout-Source"))
                .isEqualTo("DERIVED_SERVER_LAYOUT");
        try (var parsed = org.apache.pdfbox.Loader.loadPDF(pdf.getBody())) {
            assertThat(parsed.getDocumentInformation().getSubject())
                    .contains(requestedCommit, "repo-a", "workspace-a", "draft")
                    .doesNotContain("Revision 0");
            assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(parsed))
                    .contains("System title");
        }
    }

    @Test
    void editorPdfRetainsCanonicalRelationshipStatusAndAdoptedViewCoverage() throws Exception {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
        String dsl = """
                element feature type Capability {
                  title: "Einsatzfähigkeit";
                }
                element system type System {
                  title: "Führungssystem";
                }
                relation feature REALIZED_BY system {
                  status: accepted;
                  provenance: "Reviewed at checkpoint";
                }
                evidence cited {
                  for-relation: "feature REALIZED_BY system";
                  summary: "The system records the request.";
                  x-analysis-view-id: "captured";
                  x-analysis-snapshot-id: "snapshot-1";
                  x-analysis-assessed-id: "feature";
                  x-analysis-assessed-quote: "Der Antrag wird digital erfasst.";
                  x-analysis-candidate-condition: "Nach Freigabe";
                  x-analysis-direction: "OUTGOING";
                  x-analysis-origin: "LLM_SUPPORTED";
                  confidence: 0.65;
                }
                evidence different-snapshot {
                  for-relation: "feature REALIZED_BY system";
                  summary: "Belongs to snapshot two.";
                  x-analysis-snapshot-id: "snapshot-2";
                  x-analysis-view-id: "captured";
                }
                evidence other-source {
                  for-relation: "feature REALIZED_BY system";
                  summary: "Only in a different source review.";
                  x-analysis-view-id: "other";
                }
                view captured {
                  title: "Captured source view";
                  include: feature;
                  include: system;
                  x-analysis-status: "PARTIAL";
                  x-analysis-snapshot-id: "snapshot-1";
                }
                """;
        when(service.read(scope, HEAD, null)).thenReturn(new ArchitectureEditorService.Document(
                Context.of(scope, HEAD), dsl, "HISTORICAL", List.of(), List.of(), 0, null, "GIT_CHECKPOINT"));

        var response = exports.pdf("repo-a", "workspace-a", "draft", HEAD, null, null, null, "captured", () -> "  report-exporter ");
        var svg = exports.svg("repo-a", "workspace-a", "draft", HEAD, null, null, null, "captured");
        assertThat(svg.getBody()).contains("Captured source view", "PARTIAL", "snapshot-1", "Model status: accepted",
                        "Reviewed at checkpoint", "unrecorded", "Der Antrag wird digital erfasst.", "Nach Freigabe")
                .doesNotContain("Only in a different source review.", "Belongs to snapshot two.", "Depth 0", ">0%</text>");

        try (var parsed = org.apache.pdfbox.Loader.loadPDF(response.getBody())) {
            assertThat(parsed.getDocumentInformation().getAuthor()).isEqualTo("report-exporter");
            String text = new org.apache.pdfbox.text.PDFTextStripper().getText(parsed);
            assertThat(text).contains("Einsatzfähigkeit", "Führungssystem", "PARTIAL", "snapshot-1", "captured",
                            "Model status: accepted", "Reviewed at checkpoint", "unrecorded", "Der Antrag wird digital erfasst.", "Nach Freigabe")
                    .doesNotContain("Only in a different source review.", "Belongs to snapshot two.", "Depth 0", "0%");
        }
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.GERMAN);
            var german = exports.pdf("repo-a", "workspace-a", "draft", HEAD, null, null, null, "captured");
            var germanSvg = exports.svg("repo-a", "workspace-a", "draft", HEAD, null, null, null, "captured");
            assertThat(germanSvg.getBody()).contains("Kanonisches Inventar", "Originalzitat", "Der Antrag wird digital erfasst.", "Belegkonfidenz: 0.65", "Prüfrichtung: OUTGOING");
            try (var parsed = org.apache.pdfbox.Loader.loadPDF(german.getBody())) {
                assertThat(parsed.getDocumentCatalog().getLanguage()).isEqualTo("de");
                assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(parsed))
                        .contains("Exportinventar", "Originalzitat", "Der Antrag wird digital erfasst.", "Belegkonfidenz: 0.65", "Prüfrichtung: OUTGOING");
            }
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous);
        }
    }

    @Test
    void optionalLayoutReducesCrossingsAndUsesTheSameExactRevisionForSvgAndPdf() throws Exception {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
        String dsl = """
                element arch-a type Capability {
                  title: "First capability";
                }
                element arch-b type Capability {
                  title: "Second capability";
                }
                element arch-c type System {
                  title: "First system";
                }
                element arch-d type System {
                  title: "Second system";
                }
                relation arch-a REALIZED_BY arch-d {
                  status: accepted;
                }
                relation arch-b REALIZED_BY arch-c {
                  status: accepted;
                }
                """;
        var document = new ArchitectureEditorService.Document(
                Context.of(scope, null, 3), dsl, "READY", List.of(), List.of(),
                0, null, "WORKSPACE_REVISION");
        when(service.read(scope, null, 3L)).thenReturn(document);
        var mvc = standaloneSetup(editor, exports).build();
        String query = "?repositoryId=repo-a&workspaceScopeKey=workspace-a&branch=draft&revision=3";
        var response = mvc.perform(get("/api/architecture/editor" + query + "&layout=reduce-crossings"))
                .andExpect(status().isOk()).andReturn().getResponse();
        var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.getContentAsString());
        var edges = json.path("scene").path("edges");
        double sourceDifference = edges.get(0).path("sourceY").asDouble() - edges.get(1).path("sourceY").asDouble();
        double targetDifference = edges.get(0).path("targetY").asDouble() - edges.get(1).path("targetY").asDouble();
        assertThat(sourceDifference * targetDifference).as("the two edges must no longer cross").isPositive();
        assertThat(json.path("document").path("dsl").asText()).isEqualTo(dsl);
        assertThat(json.path("schema").path("layoutMode").asText()).isEqualTo("DERIVED_SERVER_LAYOUT_REDUCE_CROSSINGS");
        var svg = mvc.perform(get("/api/architecture/editor.svg" + query + "&layout=reduce-crossings"))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(svg.getHeader("X-Taxonomy-Layout-Source")).isEqualTo("DERIVED_SERVER_LAYOUT_REDUCE_CROSSINGS");
        assertThat(svg.getHeader("ETag")).isEqualTo("\"workspace-revision-3\"");
        for (var edge : edges) {
            assertThat(svg.getContentAsString()).contains(String.format(java.util.Locale.ROOT, "<line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\"", edge.path("sourceX").asDouble(), edge.path("sourceY").asDouble(), edge.path("targetX").asDouble(), edge.path("targetY").asDouble()));
        }
        var pdf = mvc.perform(get("/api/architecture/editor.pdf" + query + "&layout=reduce-crossings"))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(pdf.getHeader("X-Taxonomy-Layout-Source")).isEqualTo(svg.getHeader("X-Taxonomy-Layout-Source"));
        assertThat(pdf.getHeader("ETag")).isEqualTo(svg.getHeader("ETag"));
        try (var parsed = org.apache.pdfbox.Loader.loadPDF(pdf.getContentAsByteArray())) {
            assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(parsed)).contains("First capability", "Second system");
        }
    }

    @Test
    void optimizedUrlPinsItsInitialRevisionForRelationRefreshAndExactRevisionExports() throws Exception {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
        String elements = """
                element arch-a type Capability {
                  title: "First capability";
                }
                element arch-b type Capability {
                  title: "Second capability";
                }
                element arch-c type System {
                  title: "First system";
                }
                element arch-d type System {
                  title: "Second system";
                }
                """;
        String before = elements + """
                relation arch-a REALIZED_BY arch-d {
                  status: accepted;
                }
                relation arch-b REALIZED_BY arch-c {
                  status: accepted;
                }
                """;
        String after = before + """
                relation arch-a REALIZED_BY arch-c {
                  status: accepted;
                }
                relation arch-b REALIZED_BY arch-d {
                  status: accepted;
                }
                """;
        for (long revision : List.of(3L, 4L)) when(service.read(scope, null, revision)).thenReturn(
                new ArchitectureEditorService.Document(Context.of(scope, null, revision), revision == 3 ? before : after,
                        "READY", List.of(), List.of(), 0, null, "WORKSPACE_REVISION"));
        var mvc = standaloneSetup(editor, exports).build();
        String scopeQuery = "?repositoryId=repo-a&workspaceScopeKey=workspace-a&branch=draft&layout=reduce-crossings";
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var first = mapper.readTree(mvc.perform(get("/api/architecture/editor" + scopeQuery + "&revision=3"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(first.path("schema").path("layoutRevision").asLong(-1))
                .as("opening an optimized workspace URL captures its initial ordering revision").isEqualTo(3L);
        String query = scopeQuery + "&layoutRevision=" + first.path("schema").path("layoutRevision").asLong() + "&revision=";
        var next = mapper.readTree(mvc.perform(get("/api/architecture/editor" + query + "4"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(next.path("scene").path("nodes")).isEqualTo(first.path("scene").path("nodes"));
        assertThat(next.path("scene").path("edges").size()).isEqualTo(4);
        assertThat(next.path("schema").path("layoutRevision").asLong()).isEqualTo(3L);
        var svg = mvc.perform(get("/api/architecture/editor.svg" + query + "4"))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(svg.getHeader("ETag")).isEqualTo("\"workspace-revision-4\"");
        for (var edge : next.path("scene").path("edges")) assertThat(svg.getContentAsString()).contains(
                String.format(java.util.Locale.ROOT, "<line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\"",
                        edge.path("sourceX").asDouble(), edge.path("sourceY").asDouble(),
                        edge.path("targetX").asDouble(), edge.path("targetY").asDouble()));
        mvc.perform(get("/api/architecture/editor.pdf" + query + "4"))
                .andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("ETag", "\"workspace-revision-4\""));
        for (String invalid : List.of("-1", "5")) mvc.perform(get("/api/architecture/editor" + query.replace("layoutRevision=3", "layoutRevision=" + invalid) + "4"))
                .andExpect(status().isBadRequest());
        when(service.read(scope, HEAD, null)).thenReturn(new ArchitectureEditorService.Document(
                Context.of(scope, HEAD), before, "HISTORICAL", List.of(), List.of(), 0, null, "GIT_CHECKPOINT"));
        mvc.perform(get("/api/architecture/editor" + scopeQuery + "&commit=" + HEAD))
                .andExpect(status().isOk()).andExpect(jsonPath("$.schema.layoutRevision").isEmpty());
        mvc.perform(get("/api/architecture/editor" + scopeQuery.replace("reduce-crossings", "stable") + "&revision=3"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.schema.layoutRevision").isEmpty());
        mvc.perform(get("/api/architecture/editor.svg").param("repositoryId", "repo-a").param("workspaceScopeKey", "workspace-a")
                        .param("branch", "draft").param("commit", HEAD).param("layout", "reduce-crossings").param("layoutRevision", "3"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownLayoutIsRejectedInsteadOfSilentlyUsingStableCoordinates() throws Exception {
        var mvc = standaloneSetup(editor, exports).build();
        for (String path : List.of("/api/architecture/editor", "/api/architecture/editor.svg", "/api/architecture/editor.pdf")) {
            mvc.perform(get(path).param("layout", "surprise").param("repositoryId", "repo-a")
                            .param("workspaceScopeKey", "workspace-a").param("branch", "draft").param("revision", "3"))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void uncheckpointedJsonSvgAndPdfExposeTheSameSemanticRevision() throws Exception {
        when(resolver.resolveCurrentRepositoryContext()).thenReturn(scope);
        String dsl = "element arch-instance type System {\n  title: \"Uncheckpointed title\";\n}\n";
        var document = new ArchitectureEditorService.Document(
                Context.of(scope, null, 3), dsl, "READY", List.of(), List.of(),
                0, null, "WORKSPACE_REVISION");
        when(service.read(scope, null, 3L)).thenReturn(document);

        var json = editor.read("repo-a", "workspace-a", "draft", null, 3L);
        var svg = exports.svg("repo-a", "workspace-a", "draft", null, 3L);
        var pdf = exports.pdf("repo-a", "workspace-a", "draft", null, 3L);

        assertThat(svg.getBody()).contains("repo-a / workspace-a / draft", "Revision 3", "uncheckpointed")
                .doesNotContain("checkpoint null");
        try (var parsed = org.apache.pdfbox.Loader.loadPDF(pdf.getBody())) {
            assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(parsed))
                    .contains("repo-a / workspace-a / draft", "Revision 3", "uncheckpointed")
                    .doesNotContain("checkpoint null");
        }

        for (var responseItem : List.of(json, svg, pdf)) {
            assertThat(responseItem.getHeaders().getETag())
                    .isEqualTo("\"workspace-revision-3\"");
            assertThat(responseItem.getHeaders().getFirst("X-Taxonomy-Semantic-Revision"))
                    .isEqualTo("3");
            assertThat(responseItem.getHeaders().getFirst("X-Taxonomy-Source"))
                    .isEqualTo("WORKSPACE_REVISION");
        }
    }
}
