package com.taxonomy.architecture.decision;

import com.taxonomy.acceptance.ScenarioExportQa;
import com.taxonomy.architecture.report.CandidateTreeEvidence;
import com.taxonomy.dto.RelationSearchModel;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reporting.render.decision.DecisionChapterDiagramRenderer;
import com.taxonomy.reporting.render.decision.DecisionRationaleDocxRenderer;
import com.taxonomy.reporting.render.decision.DecisionRationaleTemplateRenderer;
import com.taxonomy.reporting.templates.DecisionRationaleTemplateContract;
import com.taxonomy.templates.api.DocumentTemplates;
import com.taxonomy.templates.api.OoxmlTemplateMediaTypes;
import com.taxonomy.templates.api.TemplateFile;
import com.taxonomy.templates.api.TemplateManifest;
import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.time.Instant;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import com.taxonomy.reporting.render.decision.DecisionReportPresentation;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.api.document.DecisionTreeOverview;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport.*;
import com.taxonomy.architecture.decision.DecisionRationaleReportService.DecisionAnalysisInput;
import com.taxonomy.reporting.api.document.DecisionTreeOverview.DecisionTreeRow;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.*;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DecisionExportScopeTest {
    private final List<TaxonomyNodeDto> tree = List.of(
            node("CP", "Capabilities", 0,
                    node("BP-looking", "Actually a capability", 1),
                    node("CP-zero", "Rejected alternative", 1)),
            node("BP", "Processes", 0, node("CP-looking", "Actually a process", 1)));
    private final WorkspaceContext context = new WorkspaceContext("author", "workspace", "main", "repo");


    @Test
    void liveDecisionHttpAcceptsScorelessClaimsAndRejectsEmptyEvidence() throws Exception {
        var taxonomy = mock(TaxonomyService.class);
        var process = new com.taxonomy.catalog.model.TaxonomyNode();
        process.setCode("BP");
        process.setTaxonomyRoot("BP");
        process.setNameEn("Processes");
        when(taxonomy.getRootNodes()).thenReturn(List.of(process));
        when(taxonomy.getChildrenMap()).thenReturn(Map.of());
        when(taxonomy.getFingerprintTree()).thenReturn(tree);
        when(taxonomy.toFingerprintTree(any())).thenReturn(tree);
        var catalogue = mock(TaxonomyCatalogueMetadataService.class);
        when(catalogue.getMetadata()).thenReturn(new TaxonomyCatalogueMetadataService.CatalogueMetadata(
                "catalogue.xlsx", "v1", "hash", "source", null, null, null, null));
        var build = mock(DecisionReportBuildMetadataService.class);
        when(build.current()).thenReturn(new DecisionReportBuildMetadataService.BuildMetadata("1", "commit"));
        var reports = new DecisionRationaleReportService(taxonomy, catalogue, build, "UTC");
        var repositories = mock(com.taxonomy.versioning.service.RepositoryStateService.class);
        when(repositories.readSelectedViewContext(context)).thenReturn(Optional.of(
                new ViewContext("commit", "main", null, false, false, false)));
        var workspaces = mock(com.taxonomy.workspace.service.WorkspaceResolver.class);
        when(workspaces.resolveUnambiguousContextForRead()).thenReturn(context);
        var mapper = new tools.jackson.databind.ObjectMapper();
        var renderers = new com.taxonomy.reporting.render.document.ReportRendererRegistry(List.of(
                new com.taxonomy.reporting.render.decision.DecisionRationaleJsonRenderer(mapper)));
        var controller = new com.taxonomy.composition.report.DecisionRationaleReportController(reports, renderers,
                repositories, workspaces, new DecisionRationaleScoreSemanticsAdapter(), taxonomy);
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
        var base = Map.<String, Object>of("businessText", "Frozen requirement", "scores", Map.of());
        var payload = new LinkedHashMap<>(base);
        var claims = Map.of("BP", List.of(unresolved("Which retention interval?")));
        payload.put("nodeAssessments", claims);
        payload.put("requirementEvidence", com.taxonomy.dto.RequirementEvidenceRegister.freeze("Frozen requirement", claims, null, null));
        var response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/decision-report/json").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(payload)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse();
        var json = mapper.readTree(response.getContentAsByteArray());
        assertThat(json.path("nodeAssessments").path("BP").get(0).path("question").asString())
                .isEqualTo("Which retention interval?");
        assertThat(json.path("metadata").path("evaluatedNodeCount").asInt()).isZero();
        assertThat(json.path("requirementEvidence").path("overview").path("withEvidence").asInt()).isOne();
        // The accepted source position alone cannot turn an imported node claim into a verified edge.
        var imported = (tools.jackson.databind.node.ObjectNode) mapper.readTree(mapper.writeValueAsBytes(payload));
        var witness = (tools.jackson.databind.node.ObjectNode) imported.at("/requirementEvidence/witnesses/0");
        witness.put("kind", "VERIFIED_RELATION");
        witness.put("state", "SUPPORTED");
        witness.put("necessity", "REQUIRED");
        witness.put("relationType", "SUPPORTS");
        witness.put("direction", "OUTGOING");
        witness.putArray("counterparts").add("CP");
        witness.remove("question");
        witness.remove("questionOwner");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/decision-report/json").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(imported)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        for (String missing : List.of("counterparts", "relationType", "direction", "necessity", "sameEndpoint", "quote", "interpretation", "question")) {
            var broken = imported.deepCopy();
            var invalid = (tools.jackson.databind.node.ObjectNode) broken.at("/requirementEvidence/witnesses/0");
            if (missing.equals("sameEndpoint")) invalid.putArray("counterparts").add("BP");
            else if (missing.equals("question")) invalid.put("question", "Pending verification?");
            else invalid.remove(missing);
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .post("/api/decision-report/json").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsBytes(broken)))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        }
        payload.put("businessText", "Frozen requirement ");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/decision-report/json").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(payload)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/decision-report/json").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(base)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        var reviewedRoot = new RelationSearchModel.Node("BP", "BP", "Processes", "", true);
        var rejected = new RelationSearchModel.SourceAssessment(reviewedRoot, List.of(), "No matching process.", null);
        var review = new RelationSearchReport(2, StableIdentityHash.sha256("Frozen requirement"), CandidateCohort.REVIEW_POLICY,
                List.of(rejected), new RelationSearchModel.Result(List.of(), List.of(), List.of(), 0, 0, 0),
                1, 2, 0, List.of(), "");
        var candidateRequest = new LinkedHashMap<String, Object>(base);
        candidateRequest.put("candidateCohortSize", 1);
        candidateRequest.put("relationSearchReport", review);
        var export = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/decision-report/json").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(candidateRequest)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn();
        var candidateTree = mapper.readTree(export.getResponse().getContentAsByteArray()).path("scope").path("decisionTree");
        assertThat(candidateTree.path("candidateReview").path("reviewed").asInt()).isEqualTo(1);
        assertThat(candidateTree.toString()).contains("NO_CONTRIBUTION", "No matching process.");
        candidateRequest.put("businessText", "Changed requirement");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/decision-report/json")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(candidateRequest)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());

    }

    @Test
    void selectedExportsKeepOnlyInScopeScorelessClaimsAndTheWholeSourceDigest() throws Exception {
        var selectedClaim = unresolved("Selected question?");
        var foreignClaim = unresolved("Other root question?");
        var evidence = Map.of("BP-looking", List.of(selectedClaim), "CP-looking", List.of(foreignClaim));
        var input = input(Map.of()).withNodeAssessments(evidence).withRequirementEvidence(
                com.taxonomy.dto.RequirementEvidenceRegister.freeze("Frozen requirement", evidence, null, null));
        var full = generate(input, null);
        var selected = generate(input, compact("CP"));
        assertThat(selected.nodeAssessments()).containsOnlyKeys("BP-looking");
        var evidenceRow = selected.scope().decisionTree().rows().stream().filter(row -> row.code().equals("BP-looking")).findFirst().orElseThrow();
        assertThat(evidenceRow.finding().assessments()).containsExactly(selectedClaim);
        assertThat(evidenceRow.finding().evidenceText(false)).contains("Selected question?").doesNotContain("Other root question?");
        assertThat(full.nodeAssessments()).containsOnlyKeys("BP-looking", "CP-looking");
        assertThat(selected.requirementEvidence().sourceSha256()).isEqualTo(full.requirementEvidence().sourceSha256());
        assertThat(selected.requirementEvidence().witnesses()).extracting(com.taxonomy.dto.RequirementEvidenceRegister.Witness::nodeCode)
                .containsExactly("BP-looking");
        assertThat(selected.metadata().analysisSnapshotFingerprintSha256())
                .isEqualTo(full.metadata().analysisSnapshotFingerprintSha256());
        assertThat(selected.scope().selectedNodeCodes()).contains("BP-looking", "CP", "CP-zero");

        var diagrams = new com.taxonomy.reporting.render.decision.DecisionChapterDiagramRenderer();
        var json = new tools.jackson.databind.ObjectMapper();
        var bytes = new com.taxonomy.reporting.render.decision.DecisionRationaleJsonRenderer(json)
                .render(com.taxonomy.extension.api.report.ReportRenderContext.ofPayload(selected)).bytes();
        var claims = json.readTree(bytes).path("nodeAssessments");
        assertThat(claims.path("BP-looking").get(0).path("question").asString()).isEqualTo("Selected question?");
        assertThat(claims.has("CP-looking")).isFalse();
        var html = new com.taxonomy.reporting.render.decision.DecisionRationaleHtmlRenderer(diagrams).render(selected);
        assertThat(html).contains("Selected question?", "Nodes with recorded evidence: 1", "Without recorded requirement evidence: 2")
                .doesNotContain("Other root question?");
        var word = new com.taxonomy.reporting.render.decision.DecisionRationaleDocxRenderer(diagrams).render(selected);
        try (var document = new org.apache.poi.xwpf.usermodel.XWPFDocument(new java.io.ByteArrayInputStream(word));
                var extractor = new org.apache.poi.xwpf.extractor.XWPFWordExtractor(document)) {
            assertThat(extractor.getText()).contains("Selected question?", "Nodes with recorded evidence: 1", "Without recorded requirement evidence: 2")
                    .doesNotContain("Other root question?");
        }
    }

    @Test
    void analysisScopeRejectsForeignPositiveAssessmentWithoutAScore() {
        var scope = new AnalysisScope(Set.of("CP"), AnalysisMode.TAXONOMIES_ONLY);
        var base = input(Map.of()).withScope(scope, null);
        var supported = new RequirementNodeAssessment("Frozen requirement",
                List.of(RequirementNodeAssessment.SubjectKind.PROCESS), List.of(RequirementNodeAssessment.RequirementKind.FUNCTIONAL),
                RequirementNodeAssessment.ContributionType.SUPPORTS, RequirementNodeAssessment.EvidenceStatus.SUPPORTED,
                RequirementNodeAssessment.EvidenceBasis.EXPLICIT, RequirementNodeAssessment.Necessity.REQUIRED,
                RequirementNodeAssessment.Scope.DELIVERY, "", "Captured supporting evidence.", "");
        assertThat(generate(base.withNodeAssessments(Map.of("BP-looking", List.of(supported))), null).nodeAssessments())
                .containsOnlyKeys("BP-looking");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> generate(base.withNodeAssessments(Map.of("CP-looking", List.of(supported))), null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> generate(input(Map.of()).withNodeAssessments(Map.of("unknown", List.of(supported))), null));
    }

    private static RequirementNodeAssessment unresolved(String question) {
        return new RequirementNodeAssessment("Frozen requirement", List.of(RequirementNodeAssessment.SubjectKind.PROCESS),
                List.of(RequirementNodeAssessment.RequirementKind.FUNCTIONAL), RequirementNodeAssessment.ContributionType.DIRECT_SUBJECT,
                RequirementNodeAssessment.EvidenceStatus.UNRESOLVED, RequirementNodeAssessment.EvidenceBasis.UNSPECIFIED,
                RequirementNodeAssessment.Necessity.UNDETERMINED, RequirementNodeAssessment.Scope.UNSPECIFIED,
                "", "More detail is needed.", question);
    }

    @Test
    void completedSelectedAnalysisDoesNotRequireUnselectedRoots() {
        var report = generate(input(Map.of("CP", 80d, "BP-looking", 80d, "CP-zero", 0d))
                .withScope(new AnalysisScope(Set.of("CP"), AnalysisMode.TAXONOMIES_ONLY), null), null);
        assertThat(report.status()).isEqualTo(ReportStatus.FINAL);
        assertThat(report.metadata().completenessPercent()).isEqualTo(100.0);
        assertThat(report.scope().reportRoots()).containsExactly("CP");
        assertThat(report.scope().analysisScope().includesRelations()).isFalse();
        assertThat(report.scope().decisionTree().rows()).extracting(DecisionTreeRow::code)
                .containsExactly("CP", "BP-looking", "CP-zero");
    }

    @Test
    void presentationSelectionUsesAncestryAndPreservesSourceFingerprint() {
        var input = input(Map.of("CP", 80d, "BP-looking", 80d, "CP-zero", 0d, "BP", 95d, "CP-looking", 95d));
        var full = generate(input, null);
        var selected = generate(input, compact("CP"));
        assertThat(selected.leadingLeaves()).extracting(LeafCandidate::code).containsExactly("BP-looking");
        assertThat(selected.leadingLeaves().getFirst().taxonomyRoot()).isEqualTo("CP");
        assertThat(selected.executiveSummary().leadingLeaf().code()).isEqualTo("BP-looking");
        assertThat(selected.chapters()).extracting(DecisionChapter::parentCode).containsExactly("CP");
        assertThat(selected.metadata().analysisSnapshotFingerprintSha256())
                .isEqualTo(full.metadata().analysisSnapshotFingerprintSha256());
        assertThat(selected.metadata().taxonomyDataFingerprintSha256())
                .isEqualTo(full.metadata().taxonomyDataFingerprintSha256());
        assertThat(selected.scope().selectedNodeCodes()).contains("BP-looking").doesNotContain("CP-looking");
        assertThat(selected.scope().analysisScope()).isNull();
    }

    @Test
    void selectingSuccessfulRootDoesNotHideIncompleteSourceAnalysis() {
        var scores = Map.of("CP", 80d, "BP-looking", 80d, "CP-zero", 0d);
        var coverage = AnalysisCoverage.derive(tree, scores, scores, Map.of("BP", "FAILED: unavailable"));
        var report = generate(input(scores).withScope(AnalysisScope.full(), coverage), compact("CP"));
        assertThat(report.status()).isEqualTo(ReportStatus.DRAFT_INCOMPLETE);
        assertThat(report.scope().selectionComplete()).isTrue();
        assertThat(report.scope().analysisComplete()).isFalse();
        assertThat(report.scope().analysisCoverage()).isEqualTo(coverage);
    }

    @Test
    void zeroRootAndMissingAlternativesSurviveWithoutPositiveChapter() {
        var rejected = generate(input(Map.of("CP", 0d, "BP", 0d)), compact("CP"));
        assertThat(rejected.scope().decisionTree().rows()).extracting(DecisionTreeRow::code).containsExactly("CP");
        assertThat(rejected.scope().decisionTree().rows().getFirst().disposition()).isEqualTo(Disposition.REJECTED);
        assertThat(rejected.scope().recordedReasons()).containsOnlyKeys("CP").containsEntry("CP", "Saved reason for CP");
        assertThat(new tools.jackson.databind.json.JsonMapper().valueToTree(rejected).path("scope").path("recordedReasons").path("CP").asText())
                .isEqualTo("Saved reason for CP");
        var partial = generate(input(Map.of("CP", 80d, "BP-looking", 80d, "BP", 0d)), compact("CP"));
        assertThat(partial.scope().decisionTree().rows()).extracting(DecisionTreeRow::code)
                .containsExactly("CP", "BP-looking", "CP-zero");
        assertThat(partial.scope().decisionTree().rows().getLast().score()).isNull();
        assertThat(partial.scope().selectionComplete()).isFalse();
    }

    @Test
    void rejectsUnknownRootsAndRootsOutsideRecordedAnalysisScope() {
        var input = input(Map.of("CP", 80d, "BP-looking", 80d, "CP-zero", 0d))
                .withScope(new AnalysisScope(Set.of("CP"), AnalysisMode.FULL), null);
        assertThatIllegalArgumentException().isThrownBy(() -> generate(input, compact("unknown")));
        assertThatIllegalArgumentException().isThrownBy(() -> generate(input, compact("BP")));
    }

    @Test
    void explicitEmptySelectionDoesNotWidenToAllRoots() {
        assertThatIllegalArgumentException().isThrownBy(() -> new DecisionReportOptions(
                DecisionReportOptions.Profile.COMPACT, Set.of(), null, null, null));
        assertThat(DecisionReportOptions.full().taxonomyRoots()).isEmpty();
    }

    @Test
    void recordedScopeCannotContradictSuppliedScores() {
        var input = input(Map.of("CP", 0d, "BP", 100d, "CP-looking", 100d))
                .withScope(new AnalysisScope(Set.of("CP"), AnalysisMode.FULL), null);
        assertThatIllegalArgumentException().isThrownBy(() -> generate(input, null));
    }

    @Test
    void sourceFingerprintDistinguishesTaxonomiesOnlyFromFullAnalysis() {
        var input = input(Map.of("CP", 80d, "BP-looking", 80d, "CP-zero", 0d));
        var taxonomyOnly = generate(input.withScope(new AnalysisScope(Set.of("CP"), AnalysisMode.TAXONOMIES_ONLY), null), null);
        var full = generate(input.withScope(new AnalysisScope(Set.of("CP"), AnalysisMode.FULL), null), null);
        assertThat(taxonomyOnly.metadata().analysisSnapshotFingerprintSha256())
                .isNotEqualTo(full.metadata().analysisSnapshotFingerprintSha256());
    }

    @Test
    void scoreAdaptationKeepsSelectedRawEvidenceAndRemainsIdempotent() {
        var input = input(Map.of("CP", 80d, "BP-looking", 80d, "CP-zero", 0d, "BP", 95d, "CP-looking", 95d));
        var details = Map.of("BP-looking", new AnalysisScoreDetail("BP-looking", null, 80, 80, "CP", 80),
                "CP-looking", new AnalysisScoreDetail("CP-looking", null, 95, 95, "BP", 95));
        var adapter = new DecisionRationaleScoreSemanticsAdapter();
        var selected = adapter.adapt(generate(input, compact("CP")), details, Locale.ENGLISH);
        var full = adapter.adapt(generate(input, null), details, Locale.ENGLISH);
        assertThat(selected.scoreDetails()).containsOnlyKeys("BP-looking");
        assertThat(selected.metadata().analysisSnapshotFingerprintSha256())
                .isEqualTo(full.metadata().analysisSnapshotFingerprintSha256());
        assertThat(adapter.adapt(selected, details, Locale.ENGLISH).metadata().analysisSnapshotFingerprintSha256())
                .isEqualTo(selected.metadata().analysisSnapshotFingerprintSha256());
    }

    @Test
    void generatedScoreDescriptionsNeverBecomeRecordedAiReasons() {
        var scores = Map.of("CP", 80d, "BP-looking", 64d, "CP-zero", 0d);
        var base = input(scores);
        var details = Map.of("BP-looking", new AnalysisScoreDetail("BP-looking", AnalysisScoreKind.PRODUCT_SUITABILITY,
                80, 64, "CP", 80));
        var adapter = new DecisionRationaleScoreSemanticsAdapter();
        var enriched = adapter.enrichReasons(Map.of(), details, Locale.ENGLISH);
        var input = new DecisionAnalysisInput(base.businessText(), scores, enriched, "MOCK", "SUCCESS", List.of(),
                List.of(), tree, base.snapshotProvenance(), details)
                .withRecordedReasons(Map.of())
                .withScope(new AnalysisScope(Set.of("CP"), AnalysisMode.TAXONOMIES_ONLY), null);
        var report = adapter.adapt(generate(input, compact("CP")), details, Locale.ENGLISH);
        assertThat(report.scope().recordedReasons()).isEmpty();
        assertThat(report.metadata().suppliedReasonCount()).isZero();
        assertThat(report.warnings()).anyMatch(warning -> warning.contains("available for 2 positively scored nodes"));
        assertThat(report.leadingLeaves().getFirst().reasonSource()).isNotEqualTo(ReasonSource.AI_SCORING);
        assertThat(String.join("\n", DecisionReportPresentation.compactReasons(report)))
                .contains("Product suitability: 80%", new DecisionReportLabels("en").deterministicReason())
                .doesNotContain(new DecisionReportLabels("en").aiReason());
    }

    @Test
    void oldSnapshotCannotAcquireCurrentResponsibilitiesEvenWhenExplicitlyRequested() {
        var lookup = mock(TaxonomyResponsibilityLookup.class);
        var service = service();
        service.setResponsibilityLookup(lookup);
        var source = input(Map.of("CP", 80d, "BP-looking", 80d, "CP-zero", 0d));
        var options = new DecisionReportOptions(null, null, null, null, null, true);
        var report = service.generate(source, context, null, Locale.ENGLISH, options, null, true);
        assertThat(report.scope().decisionTree().responsibilitiesByCode()).isEmpty();
        verifyNoInteractions(lookup);
    }

    @ParameterizedTest
    @CsvSource({"true,false", "true,true", "false,false", "false,true"})
    void nativeContentsFollowTheFirstReportHeadingWithPassageEvidence(boolean summary, boolean useTemplate) throws Exception {
        var sections = EnumSet.of(DecisionReportOptions.Section.TREE, DecisionReportOptions.Section.EVIDENCE);
        if (summary) sections.add(DecisionReportOptions.Section.SUMMARY);
        if (useTemplate) sections.add(DecisionReportOptions.Section.TITLE_PAGE);
        var options = new DecisionReportOptions(DecisionReportOptions.Profile.FULL, null,
                DecisionReportOptions.Contents.FULL, null, sections);
        var register = RequirementEvidenceRegister.freeze("Frozen requirement", Map.of(), null, null);
        var report = generate(input(Map.of("BP-looking", 80d)).withRequirementEvidence(register), options);
        var renderer = new DecisionRationaleDocxRenderer(
                new DecisionChapterDiagramRenderer());
        byte[] bytes = useTemplate ? bundledTemplate().render(renderer, report) : renderer.render(report);
        try (var word = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            var paragraphs = word.getParagraphs();
            var overview = paragraphs.stream().filter(p -> "Heading1".equals(p.getStyle())
                    && "Evidence by source passage".equals(p.getText())).findFirst().orElseThrow();
            var contents = paragraphs.stream().filter(p -> "TOCHeading".equals(p.getStyle())).findFirst().orElseThrow();
            assertThat(paragraphs.indexOf(overview)).isLessThan(paragraphs.indexOf(contents));
            String start = summary ? "decision_summary" : overview.getCTP().getBookmarkStartArray(0).getName();
            ScenarioExportQa.verifyReadyContents(word, 2, start);
        }
    }

    private static DecisionRationaleTemplateRenderer bundledTemplate() throws Exception {
        var contract = new DecisionRationaleTemplateContract();
        try (var input = DecisionExportScopeTest.class.getResourceAsStream("/" + DecisionRationaleTemplateContract.DEFAULT_RESOURCE)) {
            byte[] bytes = Objects.requireNonNull(input).readAllBytes();
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            var manifest = new TemplateManifest(1, contract.templateId(), "Controlled", "controlled.dotx",
                    OoxmlTemplateMediaTypes.DOTX_MEDIA_TYPE, Instant.EPOCH.toString(),
                    "admin", bytes.length, 1, digest);
            var templates = mock(DocumentTemplates.class);
            when(templates.downloadCurrentValidated(contract.templateId())).thenReturn(
                    new TemplateFile(manifest, "a".repeat(40), bytes, Instant.EPOCH));
            return new DecisionRationaleTemplateRenderer(templates, contract);
        }
    }

    @Test
    void scorelessReviewRetainsQuotesQuestionsScopeAndVerifiedRelationOrientation() {
        var source = new RelationSearchModel.Node("BP-looking", "CP", "Reviewed function", "", false);
        var target = new RelationSearchModel.Node("CP-looking", "BP", "Related function", "", false);
        var noContribution = new RelationSearchModel.Node("CP-zero", "CP", "Reviewed alternative", "", false);
        var contribution = new RelationSearchModel.Contribution(source, "Preserve the original.", "Frozen", "Only after approval");
        var accepted = new RelationSearchModel.SourceAssessment(source, List.of(contribution), "Saved rationale.", "Still open?");
        var rejected = new RelationSearchModel.SourceAssessment(noContribution, List.of(), "Outside this requirement.", null);
        var verification = new RelationSearchModel.Decision(target.id(), RelationSearchModel.Outcome.VERIFIED, "Consumes the original.",
                "requirement", RelationSearchModel.Necessity.REQUIRED, "", "", "Verified rationale.", "");
        var catalogue = new PreparedRelationGraph.Hypothesis("origin", target.id(), null, source.id(), null, "CONSUMES",
                List.of(), List.of("Requires a retained copy."), "Proposed condition.", "preparation-1", null, null, null);
        var check = new RelationSearchModel.ConditionAssessment(0, RelationSearchModel.Applicability.SATISFIED,
                "Frozen", "The saved copy satisfies this condition.");
        var edge = new RelationSearchModel.Edge(contribution, target, "CONSUMES", RelationSearchModel.Direction.INCOMING,
                verification.withPreparedEvidence(List.of(new RelationSearchModel.PreparedEvidence(catalogue, List.of(check)))));
        var question = new RelationSearchModel.Unfinished(source.id(), "PRODUCES", RelationSearchModel.Direction.INCOMING,
                List.of(target.id()), "UNRESOLVED", "Which participant supplies the copy?", null, "BP", QuestionOwner.ARCHITECTURE);
        var queued = new RelationSearchModel.Unfinished("CP", "USES", RelationSearchModel.Direction.OUTGOING,
                List.of(target.id()), "BUDGET_LIMIT", "");
        var raw = new RelationSearchReport(2, StableIdentityHash.sha256("Frozen requirement"), CandidateCohort.REVIEW_POLICY,
                List.of(accepted, rejected), new RelationSearchModel.Result(List.of(edge), List.of(question, queued), List.of(), 0, 0, 0),
                1, 2, 0, List.of("Saved warning."), "Saved stop.");
        var unclosed = new RelationSearchModel.Decision(target.id(), RelationSearchModel.Outcome.VERIFIED, "Consumes the original.",
                "requirement", RelationSearchModel.Necessity.REQUIRED, "", "", "Unclosed claim.", "Open issue?");
        var disputed = new RelationSearchModel.Edge(contribution, target, "CONSUMES", RelationSearchModel.Direction.OUTGOING, unclosed);
        var historical = new RelationSearchReport(2, raw.originalSha256(), raw.policy(), raw.sources(),
                new RelationSearchModel.Result(List.of(disputed), List.of(), List.of(), 0, 0, 0), 1, 2, 0, List.of(), "");
        assertThat(CandidateTreeEvidence.from("Frozen requirement", 4, historical).relationships()).isEmpty();
        assertThatThrownBy(() -> CandidateTreeEvidence.from("Changed requirement", 4, raw)).isInstanceOf(IllegalArgumentException.class);
        var input = input(Map.of()).withCandidateReview(CandidateTreeEvidence.from("Frozen requirement", 4, raw));
        var report = generate(input, null);
        var tree = report.scope().decisionTree();
        assertThat(tree.candidateReview()).isEqualTo(new DecisionTreeOverview.ReviewCounts(4, 2, 1, 1, "Saved stop.", List.of("Saved warning.")));
        assertThat(report.executiveSummary().conciseConclusion()).contains("2 of 4", "1 with contributions");
        assertThat(tree.rows()).allMatch(row -> row.score() == null);
        var supported = tree.rows().stream().filter(row -> row.code().equals(source.id())).findFirst().orElseThrow();
        assertThat(supported.finding().state()).isEqualTo(DecisionTreeOverview.State.CONDITIONAL);
        assertThat(supported.finding().question()).isEqualTo("Still open?");
        assertThat(supported.finding().evidenceText(false)).contains("Frozen", "Only after approval", "Saved rationale.",
                "Still open?", "CP-looking → CONSUMES → BP-looking", "Verified rationale.");
        var nodes = new com.taxonomy.reporting.render.decision.DecisionNodeEvidence(report);
        for (String endpoint : List.of(source.id(), target.id())) {
            assertThat(nodes.node(endpoint).evidence().text()).contains("Only after approval", "Requires a retained copy.",
                    "origin / preparation-1", "“Frozen”", "The saved copy satisfies this condition.");
        }
        assertThat(supported.finding().openRelationships()).containsExactly(question);
        assertThat(nodes.node(target.id()).row().finding().openRelationships()).isEmpty();
        assertThat(supported.finding().evidenceText(false)).contains("Open relationship question", "incoming", "Architecture", question.question());
        assertThat(report.warnings()).contains("Candidate review stop reason: Saved stop.", "Candidate review warning: Saved warning.");
        assertThat(report.leadingLeaves()).isEmpty();
        assertThat(nodes.linkedReasonCodes()).containsExactlyInAnyOrder(source.id(), target.id(), noContribution.id());
        assertThat(nodes.node(noContribution.id()).evidence().text()).isEqualTo("Outside this requirement.");
        var mixed = generate(input(Map.of(source.id(), 0.5)).withCandidateReview(input.candidateReview()), null);
        var mixedRow = mixed.scope().decisionTree().rows().stream().filter(row -> row.code().equals(source.id())).findFirst().orElseThrow();
        assertThat(mixedRow.score()).isEqualTo(0.5);
        assertThat(mixedRow.disposition()).isEqualTo(Disposition.LEAF_CANDIDATE);
        assertThat(mixedRow.finding()).isEqualTo(supported.finding());
        var selected = generate(input, compact("CP")).scope().decisionTree();
        assertThat(selected.candidateReview().admitted()).isNull();
        assertThat(selected.rows()).noneMatch(row -> row.code().equals(target.id()));
        assertThat(selected.rows()).allMatch(row -> row.finding().relationships().isEmpty() && row.finding().openRelationships().isEmpty());
    }

    @Test
    void parentSelectionAndMissingChildOrProductWeightHaveDistinctOutcomes() {
        var stopped = generate(input(Map.of("CP", 1d, "BP-looking", 0d, "CP-zero", 0d, "BP", 0d)), null);
        assertThat(stopped.scope().decisionTree().rows()).filteredOn(row -> row.code().equals("CP"))
                .extracting(DecisionTreeRow::disposition).containsExactly(Disposition.SELECTED_PARENT);
        assertThat(stopped.executiveSummary().conciseConclusion()).contains("Selection ends", "CP");
        assertThat(stopped.chapters()).extracting(DecisionChapter::parentCode).contains("CP");
        assertThat(stopped.scope().analysisComplete()).isTrue();
        var pending = generate(input(Map.of("CP", 1d, "CP-zero", 0d, "BP", 0d)), null);
        assertThat(pending.scope().decisionTree().rows()).filteredOn(row -> row.code().equals("CP"))
                .extracting(DecisionTreeRow::disposition).containsExactly(Disposition.CHILDREN_OPEN);
        var missingWeight = new AnalysisScoreDetail("BP-looking", AnalysisScoreKind.PRODUCT_SUITABILITY, 60d, 0d, "CP", (Double) null);
        var base = input(Map.of("BP-looking", 0d));
        var typed = new DecisionAnalysisInput(base.businessText(), base.scores(), base.reasons(), base.provider(),
                base.analysisStatus(), List.of(), List.of(), base.taxonomyTree(), base.snapshotProvenance(), Map.of("BP-looking", missingWeight));
        var row = generate(typed, null).scope().decisionTree().rows().stream().filter(node -> node.code().equals("BP-looking")).findFirst().orElseThrow();
        assertThat(row.score()).isNull();
        assertThat(row.finding().label(true)).contains("Eignung 60%", "Effektive Relevanz offen");
        assertThat(row.disposition()).isNotEqualTo(Disposition.REJECTED);
    }

    private DecisionAnalysisInput input(Map<String, Double> scores) {
        var reasons = new LinkedHashMap<String, String>();
        scores.forEach((code, score) -> reasons.put(code, "Saved reason for " + code));
        var provenance = new DecisionRationaleReportService.AnalysisSnapshotProvenance("snapshot", 1L, 2L,
                3L, 1, java.time.Instant.EPOCH, "author", "mock-model", TaxonomyDataFingerprint.sha256(tree), "prompt");
        return new DecisionAnalysisInput("Frozen requirement", scores, reasons, "MOCK", "SUCCESS",
                List.of(), tree, provenance);
    }

    private DecisionRationaleReport generate(DecisionAnalysisInput input, DecisionReportOptions options) {
        return service().generate(input, context, null, Locale.ENGLISH, options);
    }

    private DecisionRationaleReportService service() {
        var catalogue = mock(TaxonomyCatalogueMetadataService.class);
        var build = mock(DecisionReportBuildMetadataService.class);
        when(catalogue.getMetadata()).thenReturn(new TaxonomyCatalogueMetadataService.CatalogueMetadata(
                "catalogue.xlsx", "v1", "hash", "source", null, null, null, null));
        when(build.current()).thenReturn(new DecisionReportBuildMetadataService.BuildMetadata("1", "commit"));
        return new DecisionRationaleReportService(mock(TaxonomyService.class), catalogue, build, "UTC");
    }

    private static DecisionReportOptions compact(String root) {
        return new DecisionReportOptions(DecisionReportOptions.Profile.COMPACT, Set.of(root), null, null, null);
    }

    private static TaxonomyNodeDto node(String code, String name, int level, TaxonomyNodeDto... children) {
        var node = new TaxonomyNodeDto();
        node.setCode(code); node.setNameEn(name); node.setLevel(level); node.setChildren(List.of(children));
        return node;
    }
}
