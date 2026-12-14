package com.taxonomy.portfolio.report;

import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.ReportMetadata;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.ReportStatus;
import com.taxonomy.reporting.api.decision.DecisionRationaleReportPlugin;
import com.taxonomy.reporting.render.decision.DecisionReportTemplateHeaders;
import com.taxonomy.reporting.render.decision.DecisionReportTemplateProvenance;
import com.taxonomy.architecture.decision.DecisionRationaleReportService;
import com.taxonomy.architecture.decision.DecisionRationaleReportService.DecisionAnalysisInput;
import com.taxonomy.reporting.render.document.ReportRendererRegistry;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.AdministrativeSourceMatch;
import com.taxonomy.dsl.planning.ArchitectureBrief;
import com.taxonomy.relations.service.AdmittedRelationRules;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.exchange.backup.PortableJsonPayloads;
import com.taxonomy.dto.ProductCoverageGap;
import com.taxonomy.dto.RelationHypothesisDto;
import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.RelationSearchModel;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.TaxonomyNodeDto;
import com.taxonomy.dto.ViewContext;
import com.taxonomy.extension.api.report.ReportFormatDescriptor;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.extension.api.report.ReportRenderResult;
import com.taxonomy.extension.api.report.ReportRendererExtension;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.ProjectRequirementVersion;
import com.taxonomy.portfolio.model.RequirementAnalysisSnapshot;
import com.taxonomy.portfolio.repository.RequirementAnalysisSnapshotRepository;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.service.PortfolioJsonCodec;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchService;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.taxonomy.dto.RequirementNodeAssessment.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DecisionRationaleSnapshotReportTest {

    private static final WorkspaceContext CONTEXT = new WorkspaceContext(
            "auditor", "workspace-a", "draft", "repository-a");
    private static final Instant SNAPSHOT_TIME = Instant.parse("2026-08-20T10:15:30Z");
    private static final Instant COMMIT_TIME = Instant.parse("2026-08-20T09:00:00Z");

    @AfterEach
    void resetLocaleContext() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    void scorelessFrozenDecisionReportsRenderTheSavedQuestionOverHttp() throws Exception {
        var repository = mock(RequirementAnalysisSnapshotRepository.class);
        var mapper = new tools.jackson.databind.ObjectMapper();
        var codec = new PortfolioJsonCodec(mapper);
        var catalogue = mock(com.taxonomy.catalog.service.TaxonomyService.class);
        var build = mock(com.taxonomy.architecture.decision.DecisionReportBuildMetadataService.class);
        when(build.current()).thenReturn(new com.taxonomy.architecture.decision.DecisionReportBuildMetadataService.BuildMetadata("1", "commit"));
        var reports = new DecisionRationaleReportService(catalogue, null, build, "UTC");
        var service = new DecisionRationaleSnapshotReportService(repository, codec, reports);
        var snapshot = snapshot("MOCK", "model-a", "taxonomy-sha", "prompt-sha", "main", "commit-a", AnalysisStatus.SUCCESS);
        var analysis = reportableAnalysis();
        analysis.setScores(Map.of());
        analysis.setReasons(Map.of());
        analysis.setProductCoverageGaps(List.of());
        analysis.setNodeAssessments(Map.of("CP", List.of(new RequirementNodeAssessment("immutable requirement",
                List.of(SubjectKind.CAPABILITY), List.of(RequirementKind.FUNCTIONAL),
                ContributionType.DIRECT_SUBJECT, EvidenceStatus.UNRESOLVED, EvidenceBasis.UNSPECIFIED,
                Necessity.UNDETERMINED, Scope.UNSPECIFIED, "", "The details remain open.", "What delivery is expected?"))));
        analysis.freezeRequirementEvidence("immutable requirement");
        when(snapshot.getAnalysisPayload()).thenReturn(codec.write(analysis));
        when(repository.findByIdAndProjectIdAndScopeKey(eq("snapshot-1"), eq(41L), anyString())).thenReturn(Optional.of(snapshot));
        var resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveCurrentContext()).thenReturn(CONTEXT);
        when(resolver.resolveCurrentUsername()).thenReturn("auditor");
        var diagrams = new com.taxonomy.reporting.render.decision.DecisionChapterDiagramRenderer();
        var renderers = new ReportRendererRegistry(List.of(
                new com.taxonomy.reporting.render.decision.DecisionRationaleJsonRenderer(mapper),
                new com.taxonomy.reporting.render.decision.DecisionRationaleHtmlRenderer(diagrams),
                new com.taxonomy.reporting.render.decision.DecisionRationaleDocxRenderer(diagrams)));
        var controller = new DecisionRationaleSnapshotReportController(service, renderers, resolver);
        var http = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
        String route = "/api/projects/41/snapshots/snapshot-1/decision-report/";
        for (String format : List.of("json", "html", "docx")) {
            var response = http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .get(route + format).param("profile", "COMPACT").param("treeLayout", "TABLE"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andReturn().getResponse();
            if (format.equals("docx")) {
                try (var doc = new org.apache.poi.xwpf.usermodel.XWPFDocument(
                        new java.io.ByteArrayInputStream(response.getContentAsByteArray()));
                        var extractor = new org.apache.poi.xwpf.extractor.XWPFWordExtractor(doc)) {
                    assertThat(extractor.getText()).contains("What delivery is expected?", "1 of 1 passages with evidence in scope");
                }
            } else {
                assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("What delivery is expected?");
            }
        }
        verifyNoInteractions(catalogue);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void relationQuestionsAndStopDiagnosticsReachVisioWithOrWithoutAPassageRegister(boolean modern) throws Exception {
        var repository = mock(RequirementAnalysisSnapshotRepository.class);
        var codec = new PortfolioJsonCodec(new tools.jackson.databind.ObjectMapper());
        var build = mock(com.taxonomy.architecture.decision.DecisionReportBuildMetadataService.class);
        when(build.current()).thenReturn(new com.taxonomy.architecture.decision.DecisionReportBuildMetadataService.BuildMetadata("1", "commit"));
        var reports = new DecisionRationaleReportService(null, null, build, "UTC");
        var service = new DecisionRationaleSnapshotReportService(repository, codec, reports);
        var snapshot = snapshot("MOCK", "model-a", "taxonomy-sha", "prompt-sha", "main", "commit-a", AnalysisStatus.PARTIAL);
        var analysis = reportableAnalysis();
        analysis.setScores(Map.of());
        analysis.setReasons(Map.of());
        analysis.setProductCoverageGaps(List.of());
        var open = new RelationSearchModel.Unfinished("CP", "SUPPLIES", RelationSearchModel.Direction.OUTGOING, List.of(),
                "UNRESOLVED", "Who receives the copy?");
        var search = new RelationSearchReport(2, StableIdentityHash.sha256("immutable requirement"), CandidateCohort.REVIEW_POLICY,
                List.of(), new RelationSearchModel.Result(List.of(), List.of(open), List.of(), 0, 0, 0), 1, 1, 0,
                List.of("Source warning."), "Review stopped here.");
        if (modern) {
            analysis.setRelationSearchReport(search);
            analysis.setCandidateCohortSize(1);
            analysis.freezeRequirementEvidence("immutable requirement");
        } else {
            var view = new RequirementArchitectureView();
            view.setRelationSearchReport(search);
            analysis.setArchitectureView(view);
        }
        when(snapshot.getAnalysisPayload()).thenReturn(codec.write(analysis));
        when(repository.findByIdAndProjectIdAndScopeKey(eq("snapshot-1"), eq(41L), anyString())).thenReturn(Optional.of(snapshot));
        var report = service.generate(41L, "snapshot-1", "auditor", CONTEXT, Locale.ENGLISH);
        assertThat(report.leadingLeaves()).isEmpty();
        assertThat(report.scope().decisionTree().candidateReview().reviewed()).isZero();
        assertThat(report.scope().decisionTree().rows()).singleElement().satisfies(row -> {
            assertThat(row.finding().state()).isEqualTo(com.taxonomy.reporting.api.document.DecisionTreeOverview.State.QUESTIONED);
            assertThat(row.finding().openRelationships()).containsExactly(open);
        });
        var beans = new org.springframework.beans.factory.support.DefaultListableBeanFactory();
        var renderer = new com.taxonomy.reporting.render.decision.DecisionRationaleVisioRenderer(
                beans.getBeanProvider(com.taxonomy.export.VisioDiagramService.class),
                beans.getBeanProvider(com.taxonomy.export.VisioPackageBuilder.class));
        var bytes = renderer.render(ReportRenderContext.ofPayload(report)).bytes();
        var pages = new StringBuilder();
        try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(bytes))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
                if (entry.getName().matches("visio/pages/page[0-9]+\\.xml"))
                    pages.append(new String(zip.readAllBytes(), StandardCharsets.UTF_8));
        }
        assertThat(pages.toString()).contains("Who receives the copy?", "Review stopped here.", "Source warning.");
    }

    @Test
    void defaultReportLanguageFollowsRecordedAnalysisAndLegacyUsesRequestLocale() {
        var repository = mock(RequirementAnalysisSnapshotRepository.class);
        var codec = mock(PortfolioJsonCodec.class);
        var reports = mock(DecisionRationaleReportService.class);
        var service = new DecisionRationaleSnapshotReportService(repository, codec, reports);
        var snapshot = snapshot("MOCK", "model-a", "taxonomy-sha", "prompt-sha", "main", "commit-a", AnalysisStatus.SUCCESS);
        var analysis = reportableAnalysis();
        analysis.setAnalysisLanguage(com.taxonomy.dto.AnalysisLanguage.GERMAN);
        analysis.setReasons(Map.of("CP", "Unveränderte gespeicherte Begründung. ORIGINAL-END-7319"));
        when(repository.findByIdAndProjectIdAndScopeKey(eq("snapshot-1"), eq(41L), anyString())).thenReturn(Optional.of(snapshot));
        when(codec.read("analysis-json", AnalysisResult.class)).thenReturn(analysis);
        when(reports.generate(any(), eq(CONTEXT), any(), any())).thenReturn(report(7));
        LocaleContextHolder.setLocale(Locale.ENGLISH);

        service.generate(41L, "snapshot-1", "auditor", CONTEXT, null);
        var captured = ArgumentCaptor.forClass(DecisionAnalysisInput.class);
        verify(reports).generate(captured.capture(), eq(CONTEXT), any(), eq(Locale.GERMAN));
        assertThat(captured.getValue().recordedReasons()).containsEntry("CP", analysis.getReasons().get("CP"));

        service.generate(41L, "snapshot-1", "auditor", CONTEXT, Locale.ENGLISH);
        verify(reports).generate(any(), eq(CONTEXT), any(), eq(Locale.ENGLISH));

        org.mockito.Mockito.clearInvocations(reports);
        analysis.setAnalysisLanguage(null);
        LocaleContextHolder.setLocale(Locale.GERMAN);
        service.generate(41L, "snapshot-1", "auditor", CONTEXT, null);
        verify(reports).generate(any(), eq(CONTEXT), any(), eq(Locale.GERMAN));
    }

    @Test
    void optionsExposeRecordedAndResolvedLanguageSeparately() {
        var reports = mock(DecisionRationaleSnapshotReportService.class);
        var resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveCurrentContext()).thenReturn(CONTEXT);
        when(resolver.resolveCurrentUsername()).thenReturn("auditor");
        when(reports.generate(eq(41L), eq("snapshot-1"), eq("auditor"), eq(CONTEXT),
                eq(Locale.ENGLISH), any(DecisionReportOptions.class))).thenReturn(report(7));
        when(reports.recordedAnalysisLanguage(41L, "snapshot-1", "auditor", CONTEXT))
                .thenReturn(com.taxonomy.dto.AnalysisLanguage.GERMAN);
        var controller = new DecisionRationaleSnapshotReportController(reports,
                new ReportRendererRegistry(List.of()), resolver);
        var options = controller.options(41L, "snapshot-1", "en").getBody();
        assertThat(options.analysisLanguage()).isEqualTo("de");
        assertThat(options.language()).isEqualTo("en");
        when(reports.recordedAnalysisLanguage(41L, "snapshot-1", "auditor", CONTEXT)).thenReturn(null);
        assertThat(controller.options(41L, "snapshot-1", "en").getBody().analysisLanguage()).isNull();
    }

    @Test
    void snapshotServiceReplaysFrozenEvidenceAndMatchingHistoricalView() {
        RequirementAnalysisSnapshotRepository repository =
                mock(RequirementAnalysisSnapshotRepository.class);
        PortfolioJsonCodec jsonCodec = mock(PortfolioJsonCodec.class);
        DecisionRationaleReportService reportService =
                mock(DecisionRationaleReportService.class);
        DecisionRationaleSnapshotReportService service =
                new DecisionRationaleSnapshotReportService(repository, jsonCodec, reportService);

        RequirementAnalysisSnapshot snapshot = snapshot(
                "MOCK", "model-a", "taxonomy-sha", "prompt-sha",
                "main", "commit-a", AnalysisStatus.SUCCESS);
        AnalysisResult analysis = reportableAnalysis();
        analysis.setProvider("ANALYSIS_PROVIDER");
        var model = new com.taxonomy.dto.AnalysisModelBinding(com.taxonomy.dto.AnalysisModelBinding.State.CATALOGUE_UNRESOLVED,
                "repository-a", "workspace-a", "draft", null, 8L, "WORKSPACE_REVISION", "c".repeat(64), null,
                "definition-4", java.util.Set.of("CP"), com.taxonomy.dto.AnalysisScope.full(), "brief-3",
                Map.of(), List.of(), java.util.Set.of(), null, "used-catalogue-4");
        analysis.setModelBinding(model);
        analysis.setAnalysisReasonLength(com.taxonomy.dto.AnalysisReasonLength.DETAILED);
        var claim = new RequirementNodeAssessment("immutable requirement", List.of(SubjectKind.CAPABILITY),
                List.of(RequirementKind.CONTEXT), ContributionType.SUPPORTS, EvidenceStatus.SUPPORTED,
                EvidenceBasis.INFERRED, Necessity.CONTEXT, Scope.EXISTING_ENVIRONMENT, "",
                "The recorded context supports operation.", "");
        var siblings = new com.taxonomy.dto.SiblingAssessmentReview("CP", List.of("first", "second", "third"));
        var claims = List.of(claim);
        var assessments = Map.of("first", claims, "second", claims, "third", claims);
        var selectedAssessments = Map.of("first", claims, "second", claims);
        analysis.setReasons(Map.of("first", "Recorded reason", "second", "Recorded reason", "third", "Recorded reason"));
        analysis.setNodeAssessments(assessments);
        analysis.setSiblingAssessmentReviews(List.of(siblings));
        analysis.setAnalysisScope(new com.taxonomy.dto.AnalysisScope(java.util.Set.of("CP"), com.taxonomy.dto.AnalysisMode.TAXONOMIES_ONLY));
        analysis.setAnalysisCoverage(com.taxonomy.dto.AnalysisCoverage.derive(analysis.getTree(), analysis.getScores(), analysis.getScores(), Map.of()));
        when(jsonCodec.readField("analysis-json", "analysisScope", com.taxonomy.dto.AnalysisScope.class)).thenReturn(analysis.getAnalysisScope());
        analysis.setViewContext(new ViewContext(
                "commit-a", "main", COMMIT_TIME, true, true, false));
        DecisionRationaleReport expected = report(7).withNodeAssessments(selectedAssessments);

        when(repository.findByIdAndProjectIdAndScopeKey(
                eq("snapshot-1"), eq(41L), anyString()))
                .thenReturn(Optional.of(snapshot));
        when(jsonCodec.read("analysis-json", AnalysisResult.class)).thenReturn(analysis);
        when(reportService.generate(any(), eq(CONTEXT), any(), eq(Locale.GERMAN)))
                .thenReturn(expected);

        DecisionRationaleReport actual = service.generate(
                41L, "  snapshot-1  ", "auditor", CONTEXT, Locale.GERMAN);

        assertThat(actual).isNotSameAs(expected);
        assertThat(actual.title()).isEqualTo(expected.title());
        assertThat(actual.requirement()).isEqualTo(expected.requirement());
        assertThat(actual.status()).isEqualTo(expected.status());
        assertThat(actual.scoreDetails()).containsKey("CP");
        assertThat(actual.nodeAssessments()).isEqualTo(selectedAssessments);
        assertThat(actual.siblingAssessmentReviews()).containsExactly(
                new com.taxonomy.dto.SiblingAssessmentReview("CP", List.of("first", "second")));
        assertThat(actual.withNodeAssessments(Map.of("second", claims)).siblingAssessmentReviews()).isEmpty();
        assertThat(actual.metadata().analysisSnapshotFingerprintSha256())
                .hasSize(64)
                .isNotEqualTo(
                        expected.metadata().analysisSnapshotFingerprintSha256());
        ArgumentCaptor<DecisionAnalysisInput> inputCaptor =
                ArgumentCaptor.forClass(DecisionAnalysisInput.class);
        ArgumentCaptor<ViewContext> viewCaptor = ArgumentCaptor.forClass(ViewContext.class);
        verify(reportService).generate(
                inputCaptor.capture(), eq(CONTEXT), viewCaptor.capture(), eq(Locale.GERMAN));

        DecisionAnalysisInput input = inputCaptor.getValue();
        var mapper = new tools.jackson.databind.ObjectMapper();
        assertThat(mapper.treeToValue(mapper.valueToTree(input.snapshotProvenance()).path("modelBinding"),
                com.taxonomy.dto.AnalysisModelBinding.class)).isEqualTo(model);
        assertThat(input.analysisScope()).isEqualTo(analysis.getAnalysisScope());
        assertThat(input.nodeAssessments()).isEqualTo(assessments);
        assertThat(input.siblingAssessmentReviews()).isEmpty(); // Preserve the historical source fingerprint.
        assertThat(input.analysisReasonLength()).isEqualTo(com.taxonomy.dto.AnalysisReasonLength.DETAILED);
        assertThat(input.analysisCoverage()).isEqualTo(analysis.getAnalysisCoverage());
        assertThat(input.businessText()).isEqualTo("immutable requirement");
        assertThat(input.provider()).isEqualTo("MOCK");
        assertThat(input.analysisStatus()).isEqualTo("SUCCESS");
        assertThat(input.scores()).containsEntry("CP", 100d);
        assertThat(input.scoreDetails()).containsKey("CP");
        assertThat(input.productCoverageGaps())
                .extracting(ProductCoverageGap::productFamilyCode)
                .containsExactly("CP");
        assertThat(input.taxonomyTree()).hasSize(1);
        assertThat(input.snapshotProvenance().snapshotId()).isEqualTo("snapshot-1");
        assertThat(input.snapshotProvenance().requirementVersionNumber()).isEqualTo(7);
        assertThat(input.snapshotProvenance().createdBy()).isEqualTo("analysis-author");
        assertThat(input.snapshotProvenance().modelName()).isEqualTo("model-a");
        assertThat(input.snapshotProvenance().taxonomyFingerprintSha256())
                .isEqualTo("taxonomy-sha");
        assertThat(input.snapshotProvenance().promptFingerprintSha256())
                .isEqualTo("prompt-sha");

        ViewContext historical = viewCaptor.getValue();
        assertThat(historical.basedOnCommit()).isEqualTo("commit-a");
        assertThat(historical.basedOnBranch()).isEqualTo("main");
        assertThat(historical.commitTimestamp()).isEqualTo(COMMIT_TIME);
        assertThat(historical.includesProvisionalRelations()).isTrue();
        assertThat(historical.projectionStale()).isTrue();
        assertThat(historical.indexStale()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "null", "full"})
    void sourceScopeRecordednessSurvivesPackedAndPlainJsonDeserialization(String recordedness) throws IOException {
        var mapper = tools.jackson.databind.json.JsonMapper.builder()
                .disable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        var codec = new PortfolioJsonCodec(mapper);
        var analysis = reportableAnalysis();
        analysis.setAnalysisLanguage(AnalysisLanguage.GERMAN);
        var json = (tools.jackson.databind.node.ObjectNode) mapper.readTree(codec.write(analysis));
        if (recordedness.equals("missing")) json.remove("analysisScope");
        if (recordedness.equals("null")) json.putNull("analysisScope");
        json.put("legacyExtra", "Unveränderte Evidenz");
        String original = " \n" + json.toString() + " ".repeat(65_536);
        String packed = PortableJsonPayloads.pack(original, 24_000_000);
        assertThat(packed).startsWith("taxonomy-json-payload:v1:");
        var repository = mock(RequirementAnalysisSnapshotRepository.class);
        var reports = mock(DecisionRationaleReportService.class);
        var snapshot = snapshot("MOCK", "model", "sha", "prompt", "main", "commit", AnalysisStatus.SUCCESS);
        doCallRealMethod().when(snapshot).getAnalysisPayload();
        when(repository.findByIdAndProjectIdAndScopeKey(eq("snapshot-1"), eq(41L), anyString()))
                .thenReturn(Optional.of(snapshot));
        when(reports.generate(any(), any(), any(), any())).thenReturn(report(7));
        var service = new DecisionRationaleSnapshotReportService(repository, codec, reports);
        var inputs = new java.util.ArrayList<DecisionAnalysisInput>();
        for (String stored : List.of(original, packed)) {
            org.springframework.test.util.ReflectionTestUtils.setField(snapshot, "analysisPayload", stored);
            clearInvocations(reports, snapshot);
            service.generate(41L, "snapshot-1", "auditor", CONTEXT, Locale.ENGLISH);
            var input = ArgumentCaptor.forClass(DecisionAnalysisInput.class);
            verify(reports).generate(input.capture(), any(), any(), any());
            inputs.add(input.getValue());
            verify(snapshot).getAnalysisPayload();
            assertThat(service.recordedAnalysisLanguage(41L, "snapshot-1", "auditor", CONTEXT))
                    .isEqualTo(AnalysisLanguage.GERMAN);
        }
        assertThat(inputs.getLast()).usingRecursiveComparison().isEqualTo(inputs.getFirst());
        if (recordedness.equals("full")) assertThat(inputs.getLast().analysisScope()).isEqualTo(com.taxonomy.dto.AnalysisScope.full());
        else assertThat(inputs.getLast().analysisScope()).isNull();
    }

    @Test
    void selectedExportUsesTheSameFrozenInputAndTypedOptions() {
        var repository = mock(RequirementAnalysisSnapshotRepository.class);
        var codec = mock(PortfolioJsonCodec.class);
        var reports = mock(DecisionRationaleReportService.class);
        var service = new DecisionRationaleSnapshotReportService(repository, codec, reports);
        var snapshot = snapshot("MOCK", "model-a", "taxonomy-sha", "prompt-sha", "main", "commit-a", AnalysisStatus.SUCCESS);
        when(repository.findByIdAndProjectIdAndScopeKey(eq("snapshot-1"), eq(41L), anyString())).thenReturn(Optional.of(snapshot));
        var analysis = reportableAnalysis();
        var scope = new AnalysisScope(Set.of("CP"), null, false, AdministrativeSourceMatch.BUNDLED_REVISION);
        analysis.setAnalysisScope(scope);
        var reference = new AnalysisModelBinding.Reference("verified-profile", "profile-source", "edition", "section",
                Map.of("rule", ArchitectureBrief.ADMBW_WHOLE_CHECKPOINT, "role", "binding", "scope", "architecture",
                        "edition", "test edition", "section", "test section"));
        var binding = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "repository-a", "workspace-a",
                "main", "a".repeat(40), 1L, "saved model", "b".repeat(64), "pinned-c3", "1", Set.of("CP"),
                scope, "brief-1", Map.of(), List.of(reference), Set.of(), null);
        analysis.setModelBinding(binding);
        var source = new AdministrativeSourceMatch.Source("FIM-LEIKA", "99107023037000", "Wohngeld Feststellung",
                AdministrativeSourceMatch.Kind.SERVICE, "FIM Portal / B100019", "DE", List.of(),
                "https://fimportal.de/api/v1/leistung-steckbriefe/99107023037000", "2025-09-08T20:31:25.653000Z",
                "6", true, List.of(), "e".repeat(64), Map.of(), List.of());
        analysis.setAdministrativeSources(List.of(new AdministrativeSourceMatch(source, List.of("Wohngeld"))));
        when(codec.read("analysis-json", AnalysisResult.class)).thenReturn(analysis);
        when(codec.readField("analysis-json", "analysisScope", AnalysisScope.class)).thenReturn(scope);
        var options = new com.taxonomy.reporting.api.decision.DecisionReportOptions(
                com.taxonomy.reporting.api.decision.DecisionReportOptions.Profile.COMPACT, java.util.Set.of("CP"), null, null, null);
        when(reports.generate(any(), eq(CONTEXT), any(), eq(Locale.ENGLISH), eq(options))).thenReturn(report(7));
        var actual = service.generate(41L, "snapshot-1", "auditor", CONTEXT, Locale.ENGLISH, options);
        assertThat(actual.metadata().analysisSnapshotId()).isEqualTo("snapshot-1");
        assertThat(actual.administrativeReferences().getEvidenceScope()).isEqualTo("REQUIREMENT_CONTEXT");
        assertThat(actual.administrativeReferences().sources()).singleElement()
                .satisfies(entry -> assertThat(entry.externalId()).isEqualTo(source.externalId()));
        assertThat(actual.chapters()).isEqualTo(report(7).chapters());
        var input = ArgumentCaptor.forClass(DecisionAnalysisInput.class);
        verify(reports).generate(input.capture(), eq(CONTEXT), any(), eq(Locale.ENGLISH), eq(options));
        assertThat(input.getValue().snapshotProvenance().modelBinding()).isSameAs(binding);
        assertThat(AdmittedRelationRules.requiresAdmbwRelationDirections(binding)).isTrue();
        assertThat(input.getValue().scores()).containsOnlyKeys("CP");
        assertThat(input.getValue().taxonomyTree()).extracting(TaxonomyNodeDto::getCode).containsExactly("CP");
    }

    @Test
    void snapshotServiceUsesSafeFallbacksWhenHistoricalContextDoesNotMatch() {
        RequirementAnalysisSnapshotRepository repository =
                mock(RequirementAnalysisSnapshotRepository.class);
        PortfolioJsonCodec jsonCodec = mock(PortfolioJsonCodec.class);
        DecisionRationaleReportService reportService =
                mock(DecisionRationaleReportService.class);
        DecisionRationaleSnapshotReportService service =
                new DecisionRationaleSnapshotReportService(repository, jsonCodec, reportService);

        RequirementAnalysisSnapshot snapshot = snapshot(
                " ", null, null, null, null, null, AnalysisStatus.PARTIAL);
        AnalysisResult analysis = reportableAnalysis();
        analysis.setProvider("ANALYSIS_PROVIDER");
        analysis.setViewContext(new ViewContext(
                "different-commit", "different-branch", COMMIT_TIME,
                false, true, true));
        analysis.setProvisionalRelations(List.of(mock(RelationHypothesisDto.class)));
        when(repository.findByIdAndProjectIdAndScopeKey(
                eq("snapshot-2"), eq(41L), anyString()))
                .thenReturn(Optional.of(snapshot));
        when(jsonCodec.read("analysis-json", AnalysisResult.class)).thenReturn(analysis);
        when(reportService.generate(any(), eq(CONTEXT), any(), eq(Locale.ENGLISH)))
                .thenReturn(report(null));

        service.generate(41L, "snapshot-2", "auditor", CONTEXT, Locale.ENGLISH);

        ArgumentCaptor<DecisionAnalysisInput> inputCaptor =
                ArgumentCaptor.forClass(DecisionAnalysisInput.class);
        ArgumentCaptor<ViewContext> viewCaptor = ArgumentCaptor.forClass(ViewContext.class);
        verify(reportService).generate(
                inputCaptor.capture(), eq(CONTEXT), viewCaptor.capture(), eq(Locale.ENGLISH));
        assertThat(inputCaptor.getValue().provider()).isEqualTo("ANALYSIS_PROVIDER");
        assertThat(inputCaptor.getValue().analysisStatus()).isEqualTo("PARTIAL");
        assertThat(inputCaptor.getValue().snapshotProvenance().modelName()).isNull();

        ViewContext historical = viewCaptor.getValue();
        assertThat(historical.basedOnCommit()).isEqualTo("unknown");
        assertThat(historical.basedOnBranch()).isEqualTo("unknown");
        assertThat(historical.commitTimestamp()).isNull();
        assertThat(historical.includesProvisionalRelations()).isTrue();
        assertThat(historical.projectionStale()).isFalse();
        assertThat(historical.indexStale()).isFalse();
    }

    @Test
    void snapshotServiceRejectsInvalidMissingAndNonReproducibleSnapshots() {
        RequirementAnalysisSnapshotRepository repository =
                mock(RequirementAnalysisSnapshotRepository.class);
        PortfolioJsonCodec jsonCodec = mock(PortfolioJsonCodec.class);
        DecisionRationaleReportService reportService =
                mock(DecisionRationaleReportService.class);
        DecisionRationaleSnapshotReportService service =
                new DecisionRationaleSnapshotReportService(repository, jsonCodec, reportService);

        assertThatThrownBy(() -> service.generate(
                null, "snapshot", "auditor", CONTEXT, Locale.ENGLISH))
                .isInstanceOf(PortfolioException.class)
                .hasMessageContaining("projectId");
        assertThatThrownBy(() -> service.generate(
                41L, "  ", "auditor", CONTEXT, Locale.ENGLISH))
                .isInstanceOf(PortfolioException.class)
                .hasMessageContaining("snapshotId");
        verifyNoInteractions(repository, jsonCodec, reportService);

        when(repository.findByIdAndProjectIdAndScopeKey(
                eq("missing"), eq(41L), anyString())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.generate(
                41L, "missing", "auditor", CONTEXT, Locale.ENGLISH))
                .isInstanceOf(PortfolioException.class)
                .hasMessageContaining("not found");

        RequirementAnalysisSnapshot snapshot = snapshot(
                "MOCK", "model", "taxonomy", "prompt",
                "main", "commit", AnalysisStatus.SUCCESS);
        when(repository.findByIdAndProjectIdAndScopeKey(
                eq("invalid"), eq(41L), anyString()))
                .thenReturn(Optional.of(snapshot));
        when(jsonCodec.read("analysis-json", AnalysisResult.class)).thenReturn(null);
        assertThatThrownBy(() -> service.generate(
                41L, "invalid", "auditor", CONTEXT, Locale.ENGLISH))
                .isInstanceOf(PortfolioException.class)
                .hasMessageContaining("score evidence");

        AnalysisResult noScores = new AnalysisResult();
        noScores.setScores(Map.of());
        when(jsonCodec.read("analysis-json", AnalysisResult.class)).thenReturn(noScores);
        assertThatThrownBy(() -> service.generate(
                41L, "invalid", "auditor", CONTEXT, Locale.ENGLISH))
                .isInstanceOf(PortfolioException.class)
                .hasMessageContaining("score evidence");

        AnalysisResult noTree = new AnalysisResult();
        noTree.setScores(Map.of("CP", 100));
        noTree.setTree(List.of());
        when(jsonCodec.read("analysis-json", AnalysisResult.class)).thenReturn(noTree);
        assertThatThrownBy(() -> service.generate(
                41L, "invalid", "auditor", CONTEXT, Locale.ENGLISH))
                .isInstanceOf(PortfolioException.class)
                .hasMessageContaining("frozen taxonomy-hierarchy");
        verify(reportService, never()).generate(any(), any(), any(), any());
    }

    @Test
    void snapshotControllerListsFormatsAndRendersTrustedDownloadMetadata() {
        DecisionRationaleSnapshotReportService reportService =
                mock(DecisionRationaleSnapshotReportService.class);
        WorkspaceResolver workspaceResolver = mock(WorkspaceResolver.class);
        DecisionRationaleReport report = report(7);
        ReportRendererExtension renderer = renderer(
                "json", "application/json", "payload", templateMetadata());
        ReportRendererRegistry registry = new ReportRendererRegistry(List.of(renderer));
        DecisionRationaleSnapshotReportController controller =
                new DecisionRationaleSnapshotReportController(
                        reportService, registry, workspaceResolver);

        when(workspaceResolver.resolveCurrentContext()).thenReturn(CONTEXT);
        when(workspaceResolver.resolveCurrentUsername()).thenReturn("auditor");
        when(reportService.generate(
                41L, "snapshot-1", "auditor", CONTEXT, Locale.GERMAN))
                .thenReturn(report);

        assertThat(controller.listFormats())
                .extracting(ReportFormatDescriptor::id)
                .containsExactly("json");

        var response = controller.export(41L, "snapshot-1", "json", "de");

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("attachment; filename=\"taxonomy-decision-rationale-report-v7.json\"");
        assertThat(response.getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getHeaders().getFirst("X-Taxonomy-Snapshot-Id"))
                .isEqualTo("snapshot-1");
        assertThat(response.getHeaders().getFirst("X-Taxonomy-Data-SHA256"))
                .isEqualTo("data-sha");
        assertThat(response.getHeaders().getFirst("X-Taxonomy-Analysis-SHA256"))
                .isEqualTo("analysis-sha");
        assertThat(response.getHeaders().getFirst(
                DecisionReportTemplateHeaders.HEADER_TEMPLATE_ID))
                .isEqualTo("decision-rationale-report");
        assertThat(response.getHeaders().getFirst(
                DecisionReportTemplateHeaders.HEADER_TEMPLATE_COMMIT))
                .isEqualTo("0123456789abcdef0123456789abcdef01234567");
        assertThat(response.getHeaders().getFirst(
                DecisionReportTemplateHeaders.HEADER_TEMPLATE_SHA256))
                .isEqualTo("c".repeat(64));
        assertThat(response.getHeaders().getFirst(
                DecisionReportTemplateHeaders.HEADER_TEMPLATE_SCHEMA_VERSION))
                .isEqualTo("1");
        assertThat(response.getBody())
                .isEqualTo("payload".getBytes(StandardCharsets.UTF_8));
        verify(reportService).generate(
                41L, "snapshot-1", "auditor", CONTEXT, Locale.GERMAN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"docx", "DOCX", " docx ", " DoCx "})
    void acceptedDocxFormatVariantsRenderFrozenCompositionAndGraphHeaders(String requestedFormat) {
        var decisions = mock(DecisionRationaleSnapshotReportService.class);
        var workbench = mock(ArchitectureWorkbenchService.class);
        var workspaceResolver = mock(WorkspaceResolver.class);
        var original = SnapshotWordReportServiceTest.decision();
        var decision = original.withScope(original.scope().withOptions(DecisionReportOptions.brief()));
        var projection = SnapshotWordReportServiceTest.projection("Saved view", "commit-a");
        when(decisions.generate(41L, "snapshot-1", "auditor", CONTEXT, Locale.ENGLISH, DecisionReportOptions.brief()))
                .thenReturn(decision);
        when(workbench.loadIfPresent(41L, "snapshot-1", "auditor", CONTEXT)).thenReturn(Optional.of(projection));
        when(workspaceResolver.resolveCurrentContext()).thenReturn(CONTEXT);
        when(workspaceResolver.resolveCurrentUsername()).thenReturn("auditor");

        var renderer = mock(ReportRendererExtension.class, org.mockito.Mockito.CALLS_REAL_METHODS);
        when(renderer.reportTypeId()).thenReturn(DecisionRationaleReportPlugin.REPORT_TYPE_ID);
        org.mockito.Mockito.doReturn(DecisionRationaleReport.class).when(renderer).reportModelType();
        when(renderer.descriptor()).thenReturn(new ReportFormatDescriptor(
                "docx", "Word", "docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", true));
        when(renderer.render(any())).thenAnswer(invocation -> {
            var rendered = invocation.getArgument(0, ReportRenderContext.class)
                    .payloadAs(DecisionRationaleReport.class);
            assertThat(rendered.scope().options().profile()).isEqualTo(DecisionReportOptions.Profile.BRIEF);
            assertThat(rendered.architecture()).isNotNull();
            assertThat(rendered.architecture().diagram().nodes())
                    .containsExactlyElementsOf(projection.diagram().nodes());
            assertThat(rendered.architecture().evidence().snapshotId()).isEqualTo("snapshot-1");
            return new ReportRenderResult("frozen Word".getBytes(StandardCharsets.UTF_8), templateMetadata());
        });
        var controller = new DecisionRationaleSnapshotReportController(
                decisions, new ReportRendererRegistry(List.of(renderer)), workspaceResolver,
                new SnapshotWordReportService(decisions, workbench));

        var response = controller.export(41L, "snapshot-1", requestedFormat, "en");

        assertThat(response.getHeaders().getFirst("X-Taxonomy-Graph-SHA256"))
                .isEqualTo(com.taxonomy.reporting.api.document.ArchitectureReportDocument
                        .graphSha256(projection.diagram()));
        assertThat(response.getHeaders().getFirst("X-Taxonomy-Snapshot-Id")).isEqualTo("snapshot-1");
        assertThat(response.getHeaders().getFirst("X-Taxonomy-Data-SHA256")).isEqualTo("data-sha");
        assertThat(response.getHeaders().getFirst("X-Taxonomy-Analysis-SHA256")).isEqualTo("analysis-sha");
        assertThat(response.getHeaders().getFirst(DecisionReportTemplateHeaders.HEADER_TEMPLATE_SHA256))
                .isEqualTo("c".repeat(64));
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("attachment; filename=\"taxonomy-decision-rationale-report-v7.docx\"");
        assertThat(response.getBody()).isEqualTo("frozen Word".getBytes(StandardCharsets.UTF_8));
        verify(workbench).loadIfPresent(41L, "snapshot-1", "auditor", CONTEXT);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"DEFAULT,de", "FULL,en", "STANDARD,de", "COMPACT,en"})
    void writesRecordedDecisionsWithoutClaimingAMissingGraph(String requestedProfile, String language) throws Exception {
        var profile = "DEFAULT".equals(requestedProfile) ? null : DecisionReportOptions.Profile.valueOf(requestedProfile);
        var options = profile == null ? DecisionReportOptions.brief()
                : new DecisionReportOptions(profile, null, null, null, null);
        var decisions = mock(DecisionRationaleSnapshotReportService.class);
        var workbench = mock(ArchitectureWorkbenchService.class);
        var resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveCurrentContext()).thenReturn(CONTEXT);
        when(resolver.resolveCurrentUsername()).thenReturn("auditor");
        var original = SnapshotWordReportServiceTest.decision(language);
        var scope = original.scope();
        var selected = original.withScope(new com.taxonomy.reporting.api.decision.DecisionReportScope(
                scope.analysisScope(), scope.analysisCoverage(), scope.availableRoots(), scope.reportRoots(),
                scope.selectedNodeCodes(), scope.decisionTree(), options, scope.analysisComplete(), scope.selectionComplete()));
        when(decisions.generate(41L, "snapshot-1", "auditor", CONTEXT, Locale.forLanguageTag(language), options))
                .thenReturn(selected);
        when(workbench.loadIfPresent(41L, "snapshot-1", "auditor", CONTEXT)).thenReturn(Optional.empty());
        var renderer = new com.taxonomy.reporting.render.decision.DecisionRationaleDocxRenderer(
                new com.taxonomy.reporting.render.decision.DecisionChapterDiagramRenderer());
        var controller = new DecisionRationaleSnapshotReportController(decisions, new ReportRendererRegistry(List.of(renderer)),
                resolver, new SnapshotWordReportService(decisions, workbench));
        var response = controller.export(41L, "snapshot-1", "docx", language, profile, null, null, null, null);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getFirst("X-Taxonomy-Graph-SHA256")).isNull();
        assertThat(response.getHeaders().getFirst("X-Taxonomy-Snapshot-Id")).isEqualTo("snapshot-1");
        try (var file = new org.apache.poi.xwpf.usermodel.XWPFDocument(new java.io.ByteArrayInputStream(response.getBody()))) {
            var content = new org.apache.poi.xwpf.extractor.XWPFWordExtractor(file).getText();
            assertThat(content).contains("Saved conclusion");
            String missing = "de".equals(language) ? "keine Architekturansicht verfügbar" : "No architecture view is available";
            if (options.includes(DecisionReportOptions.Section.ARCHITECTURE)) assertThat(content).contains(missing);
            else assertThat(content).doesNotContain(missing);
        }
        verify(workbench, never()).load(any(), any(), any(), any());
    }

    @Test
    void snapshotControllerRejectsUnknownFormatsAndDefersDefaultLanguageToTheFrozenSource() {
        DecisionRationaleSnapshotReportService reportService =
                mock(DecisionRationaleSnapshotReportService.class);
        WorkspaceResolver workspaceResolver = mock(WorkspaceResolver.class);
        ReportRendererExtension renderer = renderer("json", "application/json", "payload");
        ReportRendererRegistry registry = new ReportRendererRegistry(List.of(renderer));
        DecisionRationaleSnapshotReportController controller =
                new DecisionRationaleSnapshotReportController(
                        reportService, registry, workspaceResolver);

        assertThatThrownBy(() -> controller.export(
                41L, "snapshot-1", "pdf", "de"))
                .isInstanceOf(PortfolioException.class)
                .hasMessageContaining("Unknown decision-report format");
        verifyNoInteractions(reportService, workspaceResolver);

        LocaleContextHolder.setLocale(Locale.GERMAN);
        when(workspaceResolver.resolveCurrentContext()).thenReturn(CONTEXT);
        when(workspaceResolver.resolveCurrentUsername()).thenReturn("auditor");
        when(reportService.generate(
                41L, "snapshot-1", "auditor", CONTEXT, null))
                .thenReturn(report(null));

        var response = controller.export(41L, "snapshot-1", "json", "%%% ");

        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("attachment; filename=\"taxonomy-decision-rationale-report-vunknown.json\"");
        verify(reportService).generate(
                41L, "snapshot-1", "auditor", CONTEXT, null);

        controller.export(41L, "snapshot-1", "json", null);
        verify(reportService, org.mockito.Mockito.times(2)).generate(
                41L, "snapshot-1", "auditor", CONTEXT, null);
    }

    private RequirementAnalysisSnapshot snapshot(
            String provider,
            String model,
            String taxonomyFingerprint,
            String promptFingerprint,
            String branch,
            String commit,
            AnalysisStatus status) {
        RequirementAnalysisSnapshot snapshot = mock(RequirementAnalysisSnapshot.class);
        ProjectRequirementVersion version = mock(ProjectRequirementVersion.class);
        when(snapshot.getId()).thenReturn("snapshot-1");
        when(snapshot.getProjectId()).thenReturn(41L);
        when(snapshot.getRequirementId()).thenReturn(42L);
        when(snapshot.getRequirementVersionId()).thenReturn(43L);
        when(snapshot.getRequirementVersion()).thenReturn(version);
        when(version.getVersionNumber()).thenReturn(7);
        when(version.getText()).thenReturn("immutable requirement");
        when(snapshot.getCreatedAt()).thenReturn(SNAPSHOT_TIME);
        when(snapshot.getCreatedBy()).thenReturn("analysis-author");
        when(snapshot.getModelName()).thenReturn(model);
        when(snapshot.getTaxonomyFingerprint()).thenReturn(taxonomyFingerprint);
        when(snapshot.getPromptFingerprint()).thenReturn(promptFingerprint);
        when(snapshot.getProvider()).thenReturn(provider);
        when(snapshot.getStatus()).thenReturn(status);
        when(snapshot.getBranchName()).thenReturn(branch);
        when(snapshot.getCommitSha()).thenReturn(commit);
        when(snapshot.getAnalysisPayload()).thenReturn("analysis-json");
        return snapshot;
    }

    private AnalysisResult reportableAnalysis() {
        TaxonomyNodeDto root = new TaxonomyNodeDto();
        root.setCode("CP");
        root.setNameEn("Capability");
        root.setNameDe("Fähigkeit");
        root.setLevel(0);
        root.setChildren(List.of());

        AnalysisResult analysis = new AnalysisResult();
        analysis.setScores(Map.of("CP", 100));
        analysis.setReasons(Map.of("CP", "The requirement directly needs this capability."));
        analysis.setProductCoverageGaps(List.of(new ProductCoverageGap(
                "CP", "Capability", 100, List.of("CP-P1"),
                "No suitable product reached the threshold.")));
        analysis.setTree(List.of(root));
        analysis.setStatus("SUCCESS");
        return analysis;
    }

    @Test
    void downloadedDecisionReportLabelsTheFrozenDemoProvider() {
        var workspaceResolver = mock(WorkspaceResolver.class);
        var service = mock(DecisionRationaleSnapshotReportService.class);
        when(workspaceResolver.resolveCurrentContext()).thenReturn(CONTEXT);
        when(workspaceResolver.resolveCurrentUsername()).thenReturn("auditor");
        when(service.generate(41L, "snapshot-1", "auditor", CONTEXT, null))
                .thenReturn(report(2, "DEMO.TIME-TRACKING-V1.R1"));
        var json = new tools.jackson.databind.ObjectMapper();
        var registry = new ReportRendererRegistry(List.of(
                new com.taxonomy.reporting.render.decision.DecisionRationaleJsonRenderer(json)));
        var controller = new DecisionRationaleSnapshotReportController(service, registry, workspaceResolver);
        var binding = mock(com.taxonomy.portfolio.service.ProjectProviderBinding.class);
        when(binding.isRecordedReplay("DEMO.TIME-TRACKING-V1.R1")).thenReturn(true);
        controller.setProviderBinding(binding);
        var demo = controller.export(41L, "snapshot-1", "json", null);
        assertThat(demo.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("attachment; filename=\"DEMO-taxonomy-decision-rationale-report-v2.json\"");
        assertThat(json.readTree(demo.getBody()).path("title").asString()).isEqualTo("DEMO · Decision report");

        when(service.generate(41L, "snapshot-1", "auditor", CONTEXT, null)).thenReturn(report(2, "CUSTOM_OPENAI"));
        var normal = controller.export(41L, "snapshot-1", "json", null);
        assertThat(normal.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("attachment; filename=\"taxonomy-decision-rationale-report-v2.json\"");
        assertThat(json.readTree(normal.getBody()).path("title").asString()).isEqualTo("Decision report");
    }

    private DecisionRationaleReport report(Integer requirementVersion) {
        return report(requirementVersion, "MOCK");
    }

    private DecisionRationaleReport report(Integer requirementVersion, String provider) {
        ReportMetadata metadata = new ReportMetadata(
                Instant.parse("2026-08-21T10:00:00Z"),
                "auditor",
                "1.4.0-SNAPSHOT",
                "build-sha",
                "snapshot tree",
                "snapshot data",
                "catalogue-sha",
                "data-sha",
                "analysis-sha",
                "immutable snapshot",
                1,
                1,
                "repository-a",
                "workspace-a",
                "main",
                "commit-a",
                COMMIT_TIME,
                false,
                false,
                provider,
                "SUCCESS",
                "model-a",
                "snapshot-1",
                41L,
                42L,
                43L,
                requirementVersion,
                SNAPSHOT_TIME,
                "analysis-author",
                "data-sha",
                "prompt-sha",
                true,
                "Europe/Berlin",
                1,
                1,
                1,
                100.0);
        return new DecisionRationaleReport(
                "Decision report",
                "en",
                "immutable requirement",
                ReportStatus.FINAL,
                metadata,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null);
    }

    private Map<String, String> templateMetadata() {
        return new DecisionReportTemplateProvenance(
                "decision-rationale-report",
                "0123456789abcdef0123456789abcdef01234567",
                "c".repeat(64),
                1).artifactMetadata();
    }

    private ReportRendererExtension renderer(
            String id, String contentType, String content) {
        return renderer(id, contentType, content, Map.of());
    }

    private ReportRendererExtension renderer(
            String id,
            String contentType,
            String content,
            Map<String, String> artifactMetadata) {
        ReportFormatDescriptor descriptor = new ReportFormatDescriptor(
                id, "JSON", id, contentType, false);
        return new ReportRendererExtension() {
            @Override
            public String reportTypeId() {
                return DecisionRationaleReportPlugin.REPORT_TYPE_ID;
            }

            @Override
            public Class<?> reportModelType() {
                return DecisionRationaleReport.class;
            }

            @Override
            public ReportFormatDescriptor descriptor() {
                return descriptor;
            }

            @Override
            public ReportRenderResult render(ReportRenderContext context) {
                assertThat(context.payloadAs(DecisionRationaleReport.class)).isNotNull();
                return new ReportRenderResult(
                        content.getBytes(StandardCharsets.UTF_8), artifactMetadata);
            }
        };
    }
}
