package com.taxonomy.portfolio.workbench;

import com.taxonomy.architecture.pipeline.ArchitectureViewContext;
import com.taxonomy.architecture.pipeline.EvidenceRelationProjection;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.AnalysisMode;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.FragmentProposal;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.architecture.service.ArchitectureReportService;
import com.taxonomy.dto.AnalysisCopilotResult;
import com.taxonomy.exchange.sparx.SparxXmiCodec;
import com.taxonomy.export.ArchiMateDiagramService;
import com.taxonomy.export.MermaidExportService;
import com.taxonomy.export.SparxDiagramHandoff;
import com.taxonomy.export.VisioDiagramService;
import com.taxonomy.portfolio.dto.PortfolioDtos.RelationMappingView;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import com.taxonomy.reporting.api.document.DecisionTreeOverview;
import com.taxonomy.reporting.render.document.ArchitectureReportDocuments;
import com.taxonomy.reporting.render.document.ArchitectureReportDocxRenderer;
import com.taxonomy.reporting.render.document.ArchitectureReportTextRenderer;
import java.io.ByteArrayInputStream;
import java.util.Locale;
import java.util.UUID;
import java.util.zip.ZipInputStream;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.ObjectMapper;
import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RelationSearchModel.Contribution;
import com.taxonomy.dto.RelationSearchModel.Decision;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Edge;
import com.taxonomy.dto.RelationSearchModel.Necessity;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.dto.RelationSearchModel.Outcome;
import com.taxonomy.dto.RelationSearchModel.Result;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementRelationshipView;
import com.taxonomy.dto.TaxonomyResponsibilityLookup.Assignment;
import com.taxonomy.export.DiagramProjectionService;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.export.SvgDiagramRenderer;
import com.taxonomy.portfolio.dto.PortfolioDtos.ProjectView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementVersionView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementView;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotDetail;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotSummary;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.Criticality;
import com.taxonomy.portfolio.model.PortfolioTypes.ProjectStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.RequirementStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.RequirementType;
import com.taxonomy.portfolio.model.PortfolioTypes.ReviewStatus;
import com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.service.ProjectPortfolioService;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.Projection;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ArchitectureWorkbenchServiceTest {

    private static final Long PROJECT_ID = 42L;
    private static final Long REQUIREMENT_ID = 7L;
    private static final String SNAPSHOT_ID = "snapshot-1";
    private static final WorkspaceContext CONTEXT =
            new WorkspaceContext("alice", "workspace-a", "feature-a");

    private final PortfolioAnalysisPersistenceService persistenceService =
            mock(PortfolioAnalysisPersistenceService.class);
    private final ProjectPortfolioService projectService =
            mock(ProjectPortfolioService.class);
    private final ArchitectureWorkbenchService service =
            new ArchitectureWorkbenchService(
                    persistenceService,
                    projectService,
                    new DiagramProjectionService(),
                    new LayeredDiagramLayoutService(),
                    new SvgDiagramRenderer(),
                    new ArchitecturePdfRenderer(
                            new com.taxonomy.export.ArchitecturePdfRenderer()));

    @Test
    void replaysPersistedArchitectureForBrowserSvgAndPdfWithoutNewAnalysis() throws Exception {
        when(persistenceService.getSnapshot(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .thenReturn(snapshotWithArchitecture());
        when(projectService.getProject(PROJECT_ID, "alice", CONTEXT))
                .thenReturn(project());
        when(projectService.getRequirement(PROJECT_ID, REQUIREMENT_ID, "alice", CONTEXT))
                .thenReturn(requirement());
        when(projectService.listRequirementVersions(
                PROJECT_ID, REQUIREMENT_ID, "alice", CONTEXT))
                .thenReturn(List.of(version()));

        Projection projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        String svg = service.renderSvg(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        byte[] pdf = service.renderPdf(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);

        assertThat(projection.scene().nodes()).hasSize(2);
        assertThat(projection.scene().edges()).hasSize(1);
        assertThat(projection.requirementText()).isEqualTo("Provide secure command information.");
        assertThat(projection.exportProvenance().requirementVersionCreatedBy()).isEqualTo("alice");
        assertThat(projection.exportProvenance().requirementVersionCreatedAt())
                .isEqualTo(Instant.parse("2026-08-05T11:00:00Z"));
        assertThat(svg).contains("CP-1").contains("CR-1").doesNotContain("window.print");
        assertThat(new String(pdf, 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1))
                .isEqualTo("%PDF-");
        try (var document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            assertThat(text)
                    .contains("Sichere Führungsarchitektur")
                    .contains("P-001")
                    .contains("REQ-001")
                    .contains("snapshot-1")
                    .contains("Secure command information", "vector PDF export");
        }

        verify(persistenceService, times(3))
                .getSnapshot(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
    }

    @Test
    void diagramExportsShowTheCapturedAssignmentWithItsOriginalSource() throws Exception {
        var snapshot = snapshotWithArchitecture();
        var assignment = new Assignment("unit-42", "Küste & Betrieb", "CP-1000");
        var element = snapshot.analysis().getArchitectureView().getIncludedElements().getFirst();
        element.setResponsibility(assignment);
        prepareSnapshot(snapshot);
        var projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);

        assertThat(projection.scene().nodes()).anySatisfy(node -> {
            assertThat(node.id()).isEqualTo(element.getNodeCode());
            assertThat(node.label()).isEqualTo(element.getTitle());
            assertThat(node.responsibility()).isEqualTo(assignment);
        });
        String svg = service.renderSvg(projection, java.util.Locale.UK);
        assertThat(svg).contains("Küste &amp; Betrieb", "unit-42", "CP-1000", assignment.color());
        try (var pdf = Loader.loadPDF(service.renderPdf(projection, java.util.Locale.UK))) {
            assertThat(new PDFTextStripper().getText(pdf)).contains("Küste & Betrieb", "unit-42", "CP-1000");
        }
    }

    @Test
    void diagramLanguageUsesTheFrozenAnalysisOrAnExplicitOverrideWithoutTranslatingEvidence() throws Exception {
        var snapshot = snapshotWithArchitecture();
        snapshot.analysis().setAnalysisLanguage(com.taxonomy.dto.AnalysisLanguage.GERMAN);
        String sourceReason = "Recorded original analysis evidence 7412";
        snapshot.analysis().setReasons(Map.of("CP-1", sourceReason));
        snapshot.analysis().setWarnings(List.of("Long frozen warning ".repeat(80) + "WARNING-END-7412"));
        prepareSnapshot(snapshot);
        var projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);

        String german = service.renderSvg(projection, null);
        String english = service.renderSvg(projection, java.util.Locale.UK);
        assertThat(german).contains("xml:lang=\"de\"", "Bewertungen und vollständige Begründungen",
                "Herkunft nicht aufgezeichnet", sourceReason, "CP-1");
        assertThat(english).contains("xml:lang=\"en\"", "Scores and complete explanations",
                "Origin unrecorded", sourceReason, "CP-1");
        try (var de = Loader.loadPDF(service.renderPdf(projection, null));
             var en = Loader.loadPDF(service.renderPdf(projection, java.util.Locale.UK))) {
            assertThat(de.getDocumentCatalog().getLanguage()).isEqualTo("de");
            assertThat(en.getDocumentCatalog().getLanguage()).isEqualTo("en");
            assertThat(new PDFTextStripper().getText(de)).contains("Architekturelemente", "Anforderung REQ-001",
                    "Beziehungen und Nachweise", "Prüfhinweise", "WARNING-END-7412", sourceReason, "CP-1");
            assertThat(new PDFTextStripper().getText(en)).contains("Architecture elements", "Requirement REQ-001",
                    "Relationships and evidence", "Review notes", "WARNING-END-7412", sourceReason, "CP-1");
        }
    }

    private static SnapshotDetail fragmentSnapshot() {
        var snapshot = snapshotWithArchitecture();
        var analysis = snapshot.analysis();
        analysis.setAnalysisScope(new AnalysisScope(Set.of("CP", "CR"), AnalysisMode.FULL, true));
        analysis.setCandidateCohortSize(2);
        var element = analysis.getArchitectureView().getIncludedElements().getFirst();
        element.setOrigin(NodeOrigin.FRAGMENT_PROPOSAL);
        var quote = new SourceSpan(0, version().text().length(), version().text());
        element.setFragmentProposal(new FragmentProposal("fragment", "1", "role", quote, null, null, null));
        element.setPresenceReason("Proposed role from the saved source passage.");
        element.setRelevance(0);
        analysis.setReasons(Map.of(element.getNodeCode(), "Unrelated scoring rationale"));
        var source = new Node(element.getNodeCode(), "CP", "Reader", "", false);
        var contribution = new Contribution(source, "Unrelated contribution", version().text(), "On request");
        var assessment = new com.taxonomy.dto.RelationSearchModel.SourceAssessment(source,
                List.of(contribution), "Unrelated assessment rationale", "");
        var hash = com.taxonomy.identity.StableIdentityHash.sha256(version().text());
        analysis.setRelationSearchReport(new RelationSearchReport(1, hash, "test",
                List.of(assessment), new Result(List.of(), List.of(), List.of(), 0, 0, 0), 1, 1, 0, List.of(), ""));
        var relation = analysis.getArchitectureView().getIncludedRelationships().getFirst();
        relation.setOrigin(RelationOrigin.FRAGMENT_PROPOSAL);
        var hypothesis = new PreparedRelationGraph.Hypothesis("h1", "CP-1", "source", "CR-1", "target",
                "REALIZED_BY", List.of(), List.of(), "Rationale", "preparation", "revision", "model", "policy");
        relation.setFragmentProposal(new FragmentProposal("fragment", "1", "role", quote, "target", quote, hypothesis));
        relation.setPropagatedRelevance(0);
        relation.setPresenceReason("Proposed fragment link");
        return snapshot;
    }

    @Test
    void fragmentProposalPreservesTheFrozenRationaleWithoutBorrowingAnAssessment() {
        var snapshot = fragmentSnapshot();
        var element = snapshot.analysis().getArchitectureView().getIncludedElements().getFirst();
        var relation = snapshot.analysis().getArchitectureView().getIncludedRelationships().getFirst();
        prepareSnapshot(snapshot);

        var projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        var evidence = projection.nodeEvidence().get(element.getNodeCode());
        assertThat(evidence.origin()).isEqualTo(NodeOrigin.FRAGMENT_PROPOSAL);
        assertThat(evidence.rationale()).isEqualTo(element.getPresenceReason());
        assertThat(evidence.contributions()).isEmpty();
        assertThat(projection.diagram().nodes()).allSatisfy(node -> assertThat(node.relevanceRecorded()).isFalse());
        var edge = projection.diagram().edges().getFirst();
        assertThat(edge.relevanceRecorded()).isFalse();
        assertThat(edge.metadata().origin()).isEqualTo(RelationOrigin.FRAGMENT_PROPOSAL);
        assertThat(edge.metadata().proposed()).isTrue();
        assertThat(edge.metadata().aiProposed()).isFalse();
        assertThat(edge.metadata().confidence()).isNull();
        assertThat(edge.metadata().presenceReason()).isEqualTo(relation.getPresenceReason());
    }

    @Test
    void rendersTheProposalHeadingOnlyOnceWhenTheQuotationAlreadyIncludesIt() {
        var snapshot = fragmentSnapshot();
        var element = snapshot.analysis().getArchitectureView().getIncludedElements().getFirst();
        element.setIncludedBecause(element.getPresenceReason() + " · " + version().text());
        prepareSnapshot(snapshot);
        var loaded = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        assertThat(loaded.nodeEvidence().get(element.getNodeCode()).rationale()).isEqualTo(element.getIncludedBecause());
    }

    @Test
    void refusesToReopenFragmentProposalsOutsideTheFrozenSelection() {
        var snapshot = fragmentSnapshot();
        var analysis = snapshot.analysis();
        prepareSnapshot(snapshot);
        for (var scope : List.of(AnalysisScope.full(), new AnalysisScope(Set.of("CR"), AnalysisMode.FULL, true),
                new AnalysisScope(Set.of("CP"), AnalysisMode.FULL, true),
                new AnalysisScope(Set.of(), AnalysisMode.TAXONOMIES_ONLY, true))) {
            analysis.setAnalysisScope(scope);
            assertThatThrownBy(() -> service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("outside the recorded");
        }
    }

    @Test
    void refusesToBorrowAFragmentSourcePassageFromAnotherVersion() {
        var snapshot = fragmentSnapshot();
        prepareSnapshot(snapshot);
        var edge = snapshot.analysis().getArchitectureView().getIncludedRelationships().getFirst();
        var proposal = edge.getFragmentProposal();
        edge.setFragmentProposal(new FragmentProposal(proposal.fragmentId(), proposal.version(), proposal.role(),
                proposal.evidence(), proposal.targetRole(), new SourceSpan(0, 3, "???"), proposal.hypothesis()));
        assertThatThrownBy(() -> service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .isInstanceOf(PortfolioException.class).hasMessageContaining("does not match the recorded requirement");
    }

    @Test
    void inspectorUsesFrozenNodeOriginAndQuotedContributionsFromTheSelectedRequirementVersion() {
        var snapshot = snapshotWithArchitecture();
        var element = snapshot.analysis().getArchitectureView().getIncludedElements().getFirst();
        var origin = com.taxonomy.dto.NodeOrigin.CONDITIONAL_CONTRIBUTION;
        element.setOrigin(origin);
        var source = new Node(element.getNodeCode(), "CP", "Reader", "", false);
        var contribution = new Contribution(source, "Deliver the authorised record", version().text(), "On request");
        element.setPresenceReason(RequirementElementView.projectedContributionSummary(List.of(contribution), true));
        element.setIncludedBecause(element.getPresenceReason());
        snapshot.analysis().setReasons(Map.of(element.getNodeCode(), "Separate scoring rationale."));
        var assessment = new com.taxonomy.dto.RelationSearchModel.SourceAssessment(source,
                List.of(contribution), "The stated result is conditional.", "");
        var hash = com.taxonomy.identity.StableIdentityHash.sha256(version().text());
        var result = new Result(List.of(), List.of(), List.of(), 0, 0, 0);
        snapshot.analysis().setRelationSearchReport(new RelationSearchReport(1, hash, "test",
                List.of(assessment), result, 1, 1, 0, List.of(), ""));
        prepareSnapshot(snapshot);
        var projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        var evidence = projection.nodeEvidence().get(element.getNodeCode());
        assertThat(evidence.origin()).isEqualTo(origin);
        assertThat(evidence.rationale()).contains("Separate scoring rationale.", assessment.rationale())
                .doesNotContain(RequirementElementView.CONDITIONAL_HEADING);
        assertThat(evidence.contributions()).containsExactly(new ArchitectureWorkbenchDtos.NodeContribution(
                contribution.text(), version().text(), "On request", null));
        assertThat(new ObjectMapper().writeValueAsString(projection)).contains("\"nodeEvidence\"", "\"CONDITIONAL_CONTRIBUTION\"");
        snapshot.analysis().setRelationSearchReport(new RelationSearchReport(1, "b".repeat(64), "test",
                List.of(assessment), result, 1, 1, 0, List.of(), ""));
        var older = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT).nodeEvidence().get(element.getNodeCode());
        assertThat(older.origin()).isEqualTo(origin);
        assertThat(older.contributions()).isEmpty();
        assertThat(older.rationale()).contains(element.getPresenceReason());
    }

    @Test
    void frozenExportsRetainScoringAndInclusionExplanationsTogether() throws Exception {
        var snapshot = snapshotWithArchitecture();
        String scoringReason = "The recorded assessment retains the original rationale. ".repeat(70) + "SCORING-REASON-END-927";
        String presenceReason = "The recorded architecture inclusion is justified. PRESENCE-REASON-END-927";
        String includedBecause = "A saved traversal connects this element to the requirement. INCLUSION-REASON-END-927";
        snapshot.analysis().setReasons(Map.of("CP-1", scoringReason));
        var element = snapshot.analysis().getArchitectureView().getIncludedElements().stream()
                .filter(candidate -> "CP-1".equals(candidate.getNodeCode())).findFirst().orElseThrow();
        element.setPresenceReason(presenceReason);
        element.setIncludedBecause(includedBecause);
        prepareSnapshot(snapshot);
        assertThat(service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT).nodeReasons().get("CP-1"))
                .contains(scoringReason, presenceReason, includedBecause);
        String svg = service.renderSvg(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        var xml = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new java.io.ByteArrayInputStream(svg.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var visible = new StringBuilder();
        var labels = xml.getElementsByTagName("text");
        for (int index = 0; index < labels.getLength(); index++) visible.append(labels.item(index).getTextContent()).append(' ');
        assertThat(visible.toString()).contains("SCORING-REASON-END-927", "PRESENCE-REASON-END-927", "INCLUSION-REASON-END-927");
        try (var document = Loader.loadPDF(service.renderPdf(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))) {
            assertThat(new PDFTextStripper().getText(document)).contains("SCORING-REASON-END-927", "PRESENCE-REASON-END-927", "INCLUSION-REASON-END-927");
        }
    }

    @Test
    void legacyRelationMappingEvidenceIsVisibleInFrozenSvgAndPdf() throws Exception {
        var base = snapshotWithArchitecture();
        String reason = "The mapping retains the full recorded inclusion assessment. ".repeat(70)
                + "WORKBENCH-RELATION-SELECTION-END-5831";
        String comment = "The reviewer records a distinct and independently preserved explanation. ".repeat(70)
                + "WORKBENCH-RELATION-REVIEW-END-5831";
        String excluded = "RELATION-OUTSIDE-FROZEN-GRAPH-5831";
        var mapping = new com.taxonomy.portfolio.dto.PortfolioDtos.RelationMappingView(
                1L, SNAPSHOT_ID, "CP-1", "CR-1", "REALIZED_BY", null, null, .82, .8, reason,
                ReviewStatus.CONFIRMED, "reviewer", Instant.EPOCH, comment);
        var outside = new com.taxonomy.portfolio.dto.PortfolioDtos.RelationMappingView(
                2L, SNAPSHOT_ID, "CR-1", "CP-1", "REALIZED_BY", null, null, .5, .5, excluded,
                null, null, null, excluded);
        prepareSnapshot(new SnapshotDetail(base.summary(), base.analysis(), base.gapAnalysis(),
                base.patternDetection(), base.recommendation(), base.elementMappings(), List.of(mapping, outside)));
        var projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        assertThat(projection.diagram().edges()).hasSize(1);
        assertThat(projection.diagram().edges().getFirst().metadata().presenceReason()).isNull();
        String svg = service.renderSvg(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        var xml = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new java.io.ByteArrayInputStream(svg.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var visible = new StringBuilder();
        var labels = xml.getElementsByTagName("text");
        for (int index = 0; index < labels.getLength(); index++) visible.append(labels.item(index).getTextContent()).append(' ');
        String pdf;
        try (var document = Loader.loadPDF(service.renderPdf(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))) {
            pdf = new PDFTextStripper().getText(document);
        }
        org.junit.jupiter.api.Assertions.assertAll(
                () -> assertThat(visible.toString()).contains("WORKBENCH-RELATION-SELECTION-END-5831", "WORKBENCH-RELATION-REVIEW-END-5831",
                        "Recorded selection reason", "Recorded review comment").doesNotContain(excluded),
                () -> assertThat(pdf).contains("WORKBENCH-RELATION-SELECTION-END-5831", "WORKBENCH-RELATION-REVIEW-END-5831",
                        "Recorded selection reason", "Recorded review comment").doesNotContain(excluded));
    }

    @Test
    void carriesPersistedTitleProvenanceEvenWhenItMatchesMutableFallbackText() {
        var snapshot=snapshotWithArchitecture();
        snapshot.analysis().getArchitectureView().setViewTitle("P-001 / REQ-001 — Secure command information");
        prepareSnapshot(snapshot);
        var projection=service.load(PROJECT_ID,SNAPSHOT_ID,"alice",CONTEXT);
        assertThat(projection.persistedViewTitle()).isEqualTo("P-001 / REQ-001 — Secure command information");
    }

    @Test
    void restoredLegacyPartialSnapshotLabelsItsDiagramWithoutCoverage() {
        var snapshot = snapshotWithArchitecture();
        snapshot.analysis().setStatus("PARTIAL");
        assertThat(snapshot.analysis().getAnalysisCoverage()).isNull();
        assertThat(snapshot.analysis().getArchitectureView().getAnalysisCoverage()).isNull();
        prepareSnapshot(snapshot);

        String svg = service.renderSvg(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);

        assertThat(svg).contains("PARTIAL", "CP-1", "CR-1").doesNotContain("0 unassessed");
    }

    @Test
    void snapshotWarningsPreferRecordedRelationCountsOverTheGenericDuplicate() {
        var snapshot = snapshotWithArchitecture();
        String summary = "RELATION_SEARCH_PARTIAL: 16/16 evaluation attempts; 8 pending and 2 unresolved.";
        String fallback = "RELATION_SEARCH_PARTIAL: see the analysis report for unassessed work, questions and budget limits.";
        snapshot.analysis().setWarnings(List.of(summary));
        snapshot.analysis().getArchitectureView().setNotes(List.of(fallback));
        prepareSnapshot(snapshot);

        assertThat(service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT).warnings())
                .contains(summary).doesNotContain(fallback);
        assertThat(snapshot.analysis().getArchitectureView().getNotes()).contains(fallback);
    }

    @Test
    void svgShowsFrozenSnapshotIdentityPartialStatusAndUnfinishedWorkOnItsCanvas() throws Exception {
        var snapshot = snapshotWithArchitecture();
        snapshot.analysis().setStatus("PARTIAL");
        String partial = "RELATION_SEARCH_PARTIAL: 24/24 evaluation attempts; 231 unfinished search batches. "
                + "42 unassessed sources; 298 pending and 2 unresolved source/target searches.";
        String question = "CI-1151: Original unresolved question?";
        snapshot.analysis().setWarnings(List.of(partial, question));
        prepareSnapshot(snapshot);
        var projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var doc = factory.newDocumentBuilder().parse(new org.xml.sax.InputSource(new java.io.StringReader(
                service.renderSvg(projection, java.util.Locale.ENGLISH))));
        var nodes = doc.getElementsByTagName("text");
        var visible = new StringBuilder();
        for (int index = 0; index < nodes.getLength(); index++) visible.append(nodes.item(index).getTextContent()).append('\n');
        assertThat(visible.toString().replaceAll("\\s+", " ")).contains("PARTIAL", SNAPSHOT_ID, projection.projectKey(), projection.requirementKey(),
                projection.provider(), projection.commitSha(), question, "24/24 evaluation attempts", "42 unassessed sources",
                "298 pending and 2 unresolved");
        assertThat(snapshot.analysis().getWarnings()).containsExactly(partial, question);
    }

    @Test
    void frozenPartialCoverageIsLocalizedForSvgPdfAndNativeExchangeWithoutChangingTheCanonicalGraph() throws Exception {
        var snapshot = snapshotWithArchitecture();
        snapshot.analysis().getArchitectureView().getIncludedRelationships().getFirst().setRelationType("REALIZES");
        snapshot.analysis().setStatus("PARTIAL");
        var assessment = new com.taxonomy.dto.AnalysisCoverage.NodeAssessment(
                com.taxonomy.dto.AnalysisCoverage.State.UNKNOWN, (Double) null, null,
                com.taxonomy.dto.AnalysisCoverage.Descendants.UNASSESSED, "LEFT_OPEN: waiting");
        snapshot.analysis().setAnalysisCoverage(new com.taxonomy.dto.AnalysisCoverage(Map.of("CP-1", assessment), 0, 1, 1));
        prepareSnapshot(snapshot);
        var projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        var english = projection.scene().title();
        assertThat(english).contains("1 unassessed, including 1 open or blocked");
        assertThat(projection.displayScene(java.util.Locale.ENGLISH)).isSameAs(projection.scene());
        var german = projection.displayScene(java.util.Locale.GERMAN);
        assertThat(german.title()).contains("1 ohne Bewertung, davon 1 offen oder blockiert (CP-1)");
        assertThat(german.nodes()).isEqualTo(projection.scene().nodes());
        assertThat(german.edges()).isEqualTo(projection.scene().edges());
        assertThat(service.renderSvg(projection, java.util.Locale.GERMAN)).contains("1 ohne Bewertung");
        try (var document = Loader.loadPDF(service.renderPdf(projection, java.util.Locale.GERMAN))) {
            assertThat(document.getDocumentInformation().getTitle()).isEqualTo(projection.requirementTitle());
            assertThat(new PDFTextStripper().getText(document).replaceAll("\\s+", " ")).contains(german.title());
        }
        var exports = new ArchitectureSnapshotExportService(service,
                new com.taxonomy.architecture.export.CanonicalDiagramExportService(
                        new com.taxonomy.export.VisioDiagramService(), new com.taxonomy.export.VisioPackageBuilder(),
                        new com.taxonomy.export.ArchiMateDiagramService(), new com.taxonomy.archimate.exchange.ArchiMateXmlExporter()));
        var xml = exports.exportArchiMate(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT, java.util.Locale.GERMAN);
        var vsdx = exports.exportVisio(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT, java.util.Locale.GERMAN);
        var original = exports.exportArchiMate(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT, java.util.Locale.ENGLISH);
        assertThat(xml.canonicalGraphSha256()).isEqualTo(vsdx.canonicalGraphSha256()).isEqualTo(original.canonicalGraphSha256());
        assertThat(new String(xml.content(), java.nio.charset.StandardCharsets.UTF_8)).contains(german.title());
        assertThat(new String(original.content(), java.nio.charset.StandardCharsets.UTF_8)).contains(english);
        try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(vsdx.content()))) {
            String pages = null;
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if ("visio/pages/pages.xml".equals(entry.getName())) {
                    pages = new String(zip.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    break;
                }
            }
            assertThat(pages).contains(german.title()).doesNotContain("unassessed, including");
        }
        assertThat(projection.diagram().title()).isEqualTo(english);
    }

    @Test
    void exposesTheSavedFunctionalDesignWithoutInventingCatalogueElements() {
        var analysis = new AnalysisResult(Map.of(), List.of());
        var original = version().text();
        var design = new com.taxonomy.dto.FunctionalDesign(
                com.taxonomy.identity.StableIdentityHash.sha256(original), com.taxonomy.dto.FunctionalDesign.Status.PARTIAL,
                List.of(), List.of(), List.of("Identify the recipient."),
                List.of(new com.taxonomy.reformulation.Statement.SourceSpan(0, original.length(), original)));
        analysis.setFunctionalDesign(design);
        prepareSnapshot(new SnapshotDetail(summary(), analysis, null, null, null, List.of(), List.of()));
        var projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        assertThat(projection.functionalDesign()).isEqualTo(design);
        assertThat(projection.scene().nodes()).isEmpty();
        assertThat(projection.scene().edges()).isEmpty();

        analysis.setFunctionalDesign(new com.taxonomy.dto.FunctionalDesign(
                com.taxonomy.identity.StableIdentityHash.sha256("Other requirement"), design.status(),
                design.steps(), design.transfers(), design.gaps(), design.unassessedSources()));
        assertThat(service.loadIfPresent(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT)).isEmpty();
        assertThatThrownBy(() -> service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .isInstanceOf(MissingSnapshotArchitecture.class);
    }

    @Test
    void failsClearlyWhenSnapshotContainsNoArchitecture() {
        AnalysisResult analysis = new AnalysisResult(Map.of("CP-1", 90), List.of());
        analysis.setStatus("SUCCESS");
        when(persistenceService.getSnapshot(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .thenReturn(new SnapshotDetail(
                        summary(), analysis, null, null, null, List.of(), List.of()));

        assertThatThrownBy(() -> service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .isInstanceOfSatisfying(MissingSnapshotArchitecture.class, empty -> {
                    var response = new com.taxonomy.portfolio.controller.PortfolioExceptionHandler()
                            .handlePortfolioException(empty,
                                    new org.springframework.mock.web.MockHttpServletRequest("GET", "/snapshot-architecture"));
                    assertThat(response.getStatusCode().value()).isEqualTo(409);
                    assertThat(response.getBody().getProperties())
                            .containsEntry("code", "SNAPSHOT_ARCHITECTURE_EMPTY")
                            .containsEntry("projectId", PROJECT_ID).containsEntry("requirementId", REQUIREMENT_ID)
                            .containsEntry("snapshotId", SNAPSHOT_ID).containsEntry("snapshotStatus", AnalysisStatus.SUCCESS)
                            .containsEntry("requirementVersionId", 99L).containsEntry("repositoryId", CONTEXT.repositoryId())
                            .containsEntry("workspaceId", CONTEXT.workspaceId()).containsEntry("branch", CONTEXT.currentBranch());
                })
                .hasMessageContaining("no persisted architecture view");
    }

    @Test
    void emptySnapshotEvidenceCoordinatesRequireTheRecordedWorkspaceAndBranch() {
        var context = new WorkspaceContext("alice", CONTEXT.workspaceId(), "different-branch", CONTEXT.repositoryId());
        AnalysisResult analysis = new AnalysisResult(Map.of("CP-1", 90), List.of());
        when(persistenceService.getSnapshot(PROJECT_ID, SNAPSHOT_ID, "alice", context))
                .thenReturn(new SnapshotDetail(summary(), analysis, null, null, null, List.of(), List.of()));

        assertThatThrownBy(() -> service.load(PROJECT_ID, SNAPSHOT_ID, "alice", context))
                .isInstanceOfSatisfying(MissingSnapshotArchitecture.class, empty -> {
                    var response = new com.taxonomy.portfolio.controller.PortfolioExceptionHandler()
                            .handlePortfolioException(empty,
                                    new org.springframework.mock.web.MockHttpServletRequest("GET", "/snapshot-architecture"));
                    assertThat(response.getBody().getProperties())
                            .doesNotContainKeys("repositoryId", "workspaceId", "branch", "requirementVersionId");
                });
    }

    @Test
    void rejectsMissingSnapshotIdentityBeforeAccessingPersistence() {
        for (String id : new String[] { null, "", "  " }) {
            assertThatThrownBy(() -> service.load(PROJECT_ID, id, "alice", CONTEXT))
                    .isInstanceOf(PortfolioException.class)
                    .hasMessageContaining("snapshotId is required");
        }
        verifyNoInteractions(persistenceService, projectService);
    }

    @Test
    void optionalGraphAbsenceStillUsesTheAuthorizedSavedSource() {
        AnalysisResult analysis = new AnalysisResult(Map.of("CP-1", 90), List.of());
        when(persistenceService.getSnapshot(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .thenReturn(new SnapshotDetail(summary(), analysis, null, null, null, List.of(), List.of()));
        assertThat(service.loadIfPresent(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT)).isEmpty();
        analysis.setArchitectureView(new RequirementArchitectureView());
        assertThat(service.loadIfPresent(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT)).isEmpty();
        verify(persistenceService, times(2)).getSnapshot(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        verifyNoInteractions(projectService);
    }

    @Test
    void optionalGraphDoesNotSwallowInvalidEvidenceOrAccessErrors() {
        var snapshot = snapshotWithArchitecture();
        snapshot.analysis().getArchitectureView().setIncludedElements(List.of());
        when(persistenceService.getSnapshot(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT)).thenReturn(snapshot);
        assertThatThrownBy(() -> service.loadIfPresent(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .isInstanceOf(PortfolioException.class);
        when(persistenceService.getSnapshot(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .thenThrow(PortfolioException.notFound("Unavailable saved source"));
        assertThatThrownBy(() -> service.loadIfPresent(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .hasMessageContaining("Unavailable saved source");
        verifyNoInteractions(projectService);
    }

    @Test
    void rejectsSnapshotWithoutPersistedAnalysisBeforeReadingCurrentProjectData() {
        when(persistenceService.getSnapshot(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .thenReturn(new SnapshotDetail(summary(), null, null, null, null, null, null));

        assertThatThrownBy(() -> service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .isInstanceOf(PortfolioException.class)
                .hasMessageContaining("no persisted architecture view");
        verifyNoInteractions(projectService);
    }

    @Test
    void keepsFrozenTextAuthorAndDateAfterANewerVersionBecomesCurrent() {
        prepareSnapshot(snapshotWithArchitecture());
        RequirementVersionView current = new RequirementVersionView(100L, 4,
                "New current text must not appear in the frozen export.", "new-hash", "Edited later", "bob",
                Instant.parse("2026-08-06T13:00:00Z"), null);
        RequirementView original = requirement();
        when(projectService.getRequirement(PROJECT_ID, REQUIREMENT_ID, "alice", CONTEXT)).thenReturn(
                new RequirementView(original.id(), original.projectId(), original.requirementKey(), original.title(),
                        original.status(), original.priority(), original.criticality(), original.requirementType(),
                        original.reviewStatus(), original.ownerUsername(), current.id(), original.currentAnalysisSnapshotId(),
                        original.createdAt(), current.createdAt(), current));
        when(projectService.listRequirementVersions(PROJECT_ID, REQUIREMENT_ID, "alice", CONTEXT))
                .thenReturn(List.of(current, version()));

        Projection projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);

        assertThat(projection.requirementText()).isEqualTo(version().text());
        assertThat(projection.exportProvenance().requirementVersionId()).isEqualTo(version().id());
        assertThat(projection.exportProvenance().requirementVersionCreatedBy()).isEqualTo(version().createdBy());
        assertThat(projection.exportProvenance().requirementVersionCreatedAt()).isEqualTo(version().createdAt());
    }

    @Test
    void neverSubstitutesCurrentRequirementTextForMissingHistoricalVersion() {
        prepareSnapshot(snapshotWithArchitecture());
        when(projectService.listRequirementVersions(PROJECT_ID, REQUIREMENT_ID, "alice", CONTEXT))
                .thenReturn(List.of(new RequirementVersionView(
                        100L, 4, "Current requirement text must not replace historical evidence.",
                        "current-hash", "Current revision", "alice",
                        Instant.parse("2026-08-05T13:00:00Z"), null)));

        assertThatThrownBy(() -> service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .isInstanceOf(PortfolioException.class)
                .hasMessageContaining("Requirement version for snapshot was not found: 99");
    }

    @Test
    void replaysLegacySnapshotWithMissingOptionalMetadataAndStableFallbackTitle() {
        for (String title : new String[] { null, "  " }) {
            SnapshotDetail persisted = snapshotWithArchitecture();
            persisted.analysis().getArchitectureView().setViewTitle(title);
            persisted.analysis().getArchitectureView().setNotes(null);
            persisted.analysis().setWarnings(null);
            prepareSnapshot(new SnapshotDetail(summary(), persisted.analysis(), null, null, null, null, null));

            Projection projection = service.load(PROJECT_ID, "  " + SNAPSHOT_ID + "  ", "alice", CONTEXT);

            assertThat(projection.diagram().title())
                    .isEqualTo("P-001 / REQ-001 — Secure command information");
            assertThat(projection.requirementText()).isEqualTo(version().text());
            assertThat(projection.elements()).isEmpty();
            assertThat(projection.relations()).isEmpty();
            assertThat(projection.warnings()).isEmpty();
            assertThat(projection.exportProvenance().requirementVersionId()).isEqualTo(99L);
            assertThat(projection.exportProvenance().taxonomyFingerprint()).isEqualTo("taxonomy-fingerprint");
            assertThat(projection.exportProvenance().repositoryId()).isEqualTo(CONTEXT.repositoryId());
        }
    }

    @Test
    void usesReadableRequirementTitleWhenSnapshotStoresAnUnresolvedPolicyKey() {
        SnapshotDetail persisted = snapshotWithArchitecture();
        persisted.analysis().getArchitectureView().setViewTitle("archview.policy.title.defaultImpact");
        prepareSnapshot(persisted);
        Projection projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        assertThat(new tools.jackson.databind.ObjectMapper().valueToTree(projection)
                .path("policyTitleKey").asString()).isEqualTo("archview.policy.title.defaultImpact");
        assertThat(projection.diagram().title()).contains("REQ-001", "Secure command information")
                .doesNotContain("archview.");
        assertThat(service.renderSvg(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .contains("REQ-001").doesNotContain("archview.policy.title.");
    }

    @Test
    void legacySnapshotProjectsOnlyUuidsRecordedInItsOwnTree() {
        var snapshot = snapshotWithArchitecture();
        var root = new com.taxonomy.dto.TaxonomyNodeDto();
        root.setCode("CP");
        var child = new com.taxonomy.dto.TaxonomyNodeDto();
        child.setCode("CP-1");
        child.setLevel(1);
        child.setUuid("c51af50e-1588-4ef1-bda8-3cc9c967963b");
        root.setChildren(List.of(child));
        snapshot.analysis().setTree(List.of(root));
        prepareSnapshot(snapshot);

        var diagram = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT).diagram();
        assertThat(diagram.nodes()).filteredOn(node -> node.id().equals("CP-1")).singleElement()
                .extracting(node -> node.catalogueUuid()).isEqualTo(child.getUuid());
        assertThat(diagram.nodes()).filteredOn(node -> node.id().equals("CR-1")).singleElement()
                .extracting(node -> node.catalogueUuid()).isNull();
    }

    @Test
    void removesEmptyAndDuplicatePersistedWarningsWithoutChangingTheirOrder() {
        SnapshotDetail persisted = snapshotWithArchitecture();
        persisted.analysis().setWarnings(java.util.Arrays.asList(null, "", "Review relation", "  "));
        persisted.analysis().getArchitectureView().setNotes(List.of("Review relation", "Review evidence"));
        prepareSnapshot(persisted);

        assertThat(service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT).warnings())
                .containsExactly("Review relation", "Review evidence");
    }

    @ParameterizedTest
    @CsvSource({
            "candidate-review-v1,0,Score unrecorded",
            "candidate-review-v2/source-passages-v1,0,Score unrecorded",
            "hierarchical,0,0%", "hierarchical,0.48,48%"
    })
    void savedRelationshipMeasurementSurvivesProjectionAndExport(String policy, double relevance, String expected) throws Exception {
        SnapshotDetail base = snapshotWithArchitecture();
        AnalysisResult analysis = base.analysis();
        boolean candidate = CandidateCohort.isReviewPolicy(policy);
        if (candidate) {
            var source = new Node("CP-1", "CP", "Reader", "", false);
            var target = new Node("CR-1", "CR", "Record", "", false);
            var contribution = new Contribution(source, "Read the record", "Read evidence.", "reader");
            var decision = new Decision(target.id(), Outcome.VERIFIED, "Read the record", "Read evidence.",
                    Necessity.REQUIRED, "", "", "The reader requires the recorded evidence", "");
            var edge = new Edge(contribution, target, "CONSUMES", Direction.OUTGOING, decision);
            var report = new RelationSearchReport(1, "a".repeat(64), policy, List.of(),
                    new Result(List.of(edge), List.of(), List.of(), 3, 3, 0), 4, 10, 0, List.of(), "");
            var context = new ArchitectureViewContext(Map.of(), "Read evidence.", 0, List.of());
            EvidenceRelationProjection.apply(context, report);
            analysis = new AnalysisResult(Map.of(), List.of());
            analysis.setArchitectureView(context.getView());
            if (policy.equals(CandidateCohort.PASSAGE_REVIEW_POLICY)) {
                analysis.setRelationSearchReport(report);
                context.getView().setRelationSearchReport(null);
            }
        } else {
            var retained = analysis.getArchitectureView().getIncludedRelationships().getFirst();
            retained.setRelationType("CONSUMES");
            retained.setPropagatedRelevance(relevance);
        }
        var relationship = analysis.getArchitectureView().getIncludedRelationships().getFirst();
        var mapping = new RelationMappingView(1L, SNAPSHOT_ID,
                relationship.getSourceCode(), relationship.getTargetCode(), relationship.getRelationType(),
                candidate ? RelationOrigin.LLM_SUPPORTED.name() : null, relationship.getRelationCategory(),
                relationship.getPropagatedRelevance(), 0, "Saved relationship", ReviewStatus.CONFIRMED, "reviewer", Instant.EPOCH, null);
        var nodes = analysis.getArchitectureView().getIncludedElements();
        var mappings = nodes.stream().map(node -> new com.taxonomy.portfolio.dto.PortfolioDtos.ElementMappingView(
                (long) nodes.indexOf(node) + 1, SNAPSHOT_ID, node.getNodeCode(), node.getTitle(), node.getTaxonomySheet(),
                0, node.getRelevance(), 0, null, null, null, true, null, null, null, null, null, null)).toList();
        prepareSnapshot(new SnapshotDetail(base.summary(), analysis, null, null, null, mappings, List.of(mapping)));
        Projection projection = service.load(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT);
        var sceneEdge = projection.scene().edges().getFirst();
        var json = new ObjectMapper().valueToTree(sceneEdge);
        assertThat(sceneEdge.sourceId()).isEqualTo("CP-1");
        assertThat(sceneEdge.targetId()).isEqualTo("CR-1");
        assertThat(projection.relations().get("CP-1|CR-1|CONSUMES").reviewStatus()).isEqualTo(ReviewStatus.CONFIRMED);
        String svg = service.renderSvg(projection, Locale.ENGLISH);
        String pdf;
        try (var document = Loader.loadPDF(service.renderPdf(projection, Locale.ENGLISH))) {
            pdf = new PDFTextStripper().getText(document).replaceAll("\\s+", " ");
        }
        assertReportingMeasurement(projection, analysis, expected, candidate);
        assertExchangeMeasurement(projection, candidate, relevance);
        String category = sceneEdge.relationCategory();
        org.junit.jupiter.api.Assertions.assertAll(
                () -> assertThat(json.path("metadata").path("relevanceUnrecorded").asBoolean(false)).isEqualTo(candidate),
                () -> assertThat(svg).contains("CONSUMES | " + expected + " | " + category),
                () -> assertThat(pdf).contains("CP-1 → CR-1 · uses as input "
                        + (candidate ? expected : "Relevance " + expected) + " · Impact relationship"));
    }

    private static void assertReportingMeasurement(Projection projection, AnalysisResult analysis, String expected,
                                                  boolean candidate) throws Exception {
        var graph = projection.diagram();
        var evidence = new ArchitectureReportDocument.SnapshotEvidence(PROJECT_ID, REQUIREMENT_ID, 1L, 1, SNAPSHOT_ID,
                "repository-a", "workspace-a", "main", "commit", "LOCAL_ONNX", "model", "catalogue",
                ArchitectureReportDocument.graphSha256(graph));
        var report = ArchitectureReportDocuments.from(
                "Saved evidence", "en", "Read evidence.", "", "", List.of(), graph, projection.scene(),
                DecisionTreeOverview.from(List.of()), evidence);
        byte[] word = new ArchitectureReportDocxRenderer().render(report);
        try (var document = new XWPFDocument(new ByteArrayInputStream(word))) {
            var scores = document.getTables().stream()
                    .filter(table -> table.getRow(0).getTableCells().getLast().getText().equals("Effective relevance"))
                    .flatMap(table -> table.getRows().stream())
                    .filter(row -> row.getTableCells().stream().anyMatch(cell -> "CONSUMES".equals(cell.getText())))
                    .map(row -> row.getTableCells().getLast().getText()).toList();
            assertThat(scores).containsExactly(candidate ? "Not evaluated" : expected);
        }
        analysis.setCopilot(new AnalysisCopilotResult(2, "SKIPPED_SCOPE", null, null, null, List.of()));
        var retained = new ArchitectureReportService(null, null, null,
                new DiagramProjectionService(), new MermaidExportService(), null, null)
                .generateRetainedReport(analysis, "Read evidence.");
        String html = new ArchitectureReportTextRenderer().renderHtml(retained, "en");
        assertThat(html).contains("CONSUMES | " + expected + " | ");
    }

    private static void assertExchangeMeasurement(Projection projection, boolean candidate, double relevance) throws Exception {
        var graph = projection.diagram();
        var hash = ArchitectureReportDocument.graphSha256(graph);
        var exchange = ArchiMateSnapshotMetadata.from(projection, graph, hash).apply(new ArchiMateDiagramService().convert(graph));
        assertThat(exchange.elements()).allSatisfy(element -> {
            assertThat(element.properties().containsKey("taxonomy.directScore")).isEqualTo(!candidate);
            assertThat(element.properties().containsKey("taxonomy.confidence")).isEqualTo(!candidate);
        });
        var archimate = exchange.relationships().getFirst().properties();
        assertThat(archimate.containsKey("taxonomy.confidence")).isEqualTo(!candidate);
        var reader = new com.taxonomy.archimate.exchange.ArchiMateExchangeReader();
        var imported = reader.toDiagram(reader.read(new com.taxonomy.archimate.exchange.ArchiMateXmlExporter().export(exchange)));
        var importedEdge = imported.edges().getFirst();
        assertThat(importedEdge.relevanceRecorded()).isEqualTo(!candidate);
        assertThat(importedEdge.relevance()).isEqualTo(relevance);
        for (var node : imported.nodes()) {
            var original = graph.nodes().stream().filter(n -> n.id().equals(node.id())).findFirst().orElseThrow();
            assertThat(node.relevanceRecorded()).isEqualTo(original.relevanceRecorded());
            assertThat(node.depth()).isEqualTo(original.depth());
            assertThat(node.depthRecorded()).isEqualTo(original.depthRecorded());
        }
        var drawing = new VisioDiagramService().convert(graph, VisioSnapshotMetadata.from(projection, graph, hash),
                null, com.taxonomy.diagram.VisioDrawingOptions.screen(false)).getPages().getFirst();
        var visio = drawing.getConnects().getFirst().getProperties();
        assertThat(visio.containsKey("taxonomy.confidence")).isEqualTo(!candidate);
        assertThat(drawing.getShapes()).filteredOn(shape -> shape.getProperties().containsKey("taxonomy.id"))
                .hasSize(graph.nodes().size()).allSatisfy(shape -> {
            assertThat(shape.getProperties().containsKey("taxonomy.relevance")).isEqualTo(!candidate);
            assertThat(shape.getProperties().containsKey("taxonomy.directScore")).isEqualTo(!candidate);
            assertThat(shape.getProperties().containsKey("taxonomy.confidence")).isEqualTo(!candidate);
            if (candidate) assertThat(shape.getText()).contains("Score unrecorded").doesNotContain("0%");
        });
        byte[] bundle = SparxDiagramHandoff.build(graph, UUID.randomUUID());
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bundle))) {
            while (true) {
                var entry = zip.getNextEntry();
                assertThat(entry).as("Sparx bundle contains the XMI graph").isNotNull();
                if (entry.getName().equals("architecture.xmi")) break;
            }
            var decoded = new SparxXmiCodec("3").read(zip.readAllBytes(), null, false);
            var sparx = decoded.relations().getFirst().attributes();
            assertThat(decoded.artifacts()).allSatisfy(node ->
                    assertThat(node.attributes().containsKey("tag:taxonomy.relevance")).isEqualTo(!candidate));
            if (candidate) {
                assertThat(archimate).doesNotContainKey("taxonomy.relevance");
                assertThat(visio).doesNotContainKey("taxonomy.relevance");
                assertThat(sparx).doesNotContainKey("tag:taxonomy.relevance");
            } else {
                assertThat(Double.parseDouble(archimate.get("taxonomy.relevance").value())).isEqualTo(relevance);
                assertThat(Double.parseDouble(visio.get("taxonomy.relevance").value())).isEqualTo(relevance);
                assertThat(Double.parseDouble(sparx.get("tag:taxonomy.relevance"))).isEqualTo(relevance);
            }
        }
    }

    @Test
    void olderRelationshipRecordsWithoutAvailabilityRetainTheirRecordedZero() {
        var mapper = new ObjectMapper();
        var metadata = mapper.readValue("{}", com.taxonomy.diagram.DiagramRelationMetadata.class);
        assertThat(new com.taxonomy.diagram.DiagramEdge("edge", "A", "B", "CONSUMES", 0, "impact", metadata)
                .relevanceRecorded()).isTrue();
        var oldWordRow = mapper.readValue("""
                {"id":"edge","sourceId":"A","targetId":"B","type":"CONSUMES","category":"impact","relevance":0}
                """, ArchitectureReportDocument.RelationRow.class);
        assertThat(oldWordRow.relevance()).isZero();
        assertThat(oldWordRow.relevanceRecorded()).isTrue();
    }

    private void prepareSnapshot(SnapshotDetail snapshot) {
        when(persistenceService.getSnapshot(PROJECT_ID, SNAPSHOT_ID, "alice", CONTEXT))
                .thenReturn(snapshot);
        when(projectService.getProject(PROJECT_ID, "alice", CONTEXT)).thenReturn(project());
        when(projectService.getRequirement(PROJECT_ID, REQUIREMENT_ID, "alice", CONTEXT))
                .thenReturn(requirement());
        when(projectService.listRequirementVersions(PROJECT_ID, REQUIREMENT_ID, "alice", CONTEXT))
                .thenReturn(List.of(version()));
    }

    private static SnapshotDetail snapshotWithArchitecture() {
        RequirementElementView capability = element(
                "CP-1", "Command capability", "CP", 0.92, true, 1);
        RequirementElementView service = element(
                "CR-1", "Secure exchange", "CR", 0.84, false, 3);
        RequirementRelationshipView relation = new RequirementRelationshipView();
        relation.setSourceCode("CP-1");
        relation.setTargetCode("CR-1");
        relation.setRelationType("REALIZED_BY");
        relation.setPropagatedRelevance(0.82);
        relation.setRelationCategory(RequirementRelationshipView.CATEGORY_IMPACT);

        RequirementArchitectureView view = new RequirementArchitectureView();
        view.setViewTitle("Sichere Führungsarchitektur");
        view.setIncludedElements(List.of(capability, service));
        view.setIncludedRelationships(List.of(relation));
        view.setNotes(List.of("One provisional relation is shown."));

        AnalysisResult analysis = new AnalysisResult(Map.of("CP-1", 92, "CR-1", 84), List.of());
        analysis.setStatus("SUCCESS");
        analysis.setArchitectureView(view);
        analysis.setWarnings(List.of("Review provisional relations."));

        return new SnapshotDetail(summary(), analysis, null, null, null, List.of(), List.of());
    }

    private static RequirementElementView element(
            String code, String title, String root, double relevance, boolean anchor, int depth) {
        RequirementElementView element = new RequirementElementView();
        element.setNodeCode(code);
        element.setTitle(title);
        element.setTaxonomySheet(root);
        element.setRelevance(relevance);
        element.setAnchor(anchor);
        element.setTaxonomyDepth(depth);
        element.setSelectedForImpact(true);
        return element;
    }

    private static SnapshotSummary summary() {
        return new SnapshotSummary(
                SNAPSHOT_ID, PROJECT_ID, REQUIREMENT_ID, "REQ-001", 99L, 3, "job-1",
                AnalysisStatus.SUCCESS, "GEMINI", "gemini-model",
                "taxonomy-fingerprint", "prompt-fingerprint", "workspace-a", "feature-a",
                "abcdef1234567890", Instant.parse("2026-08-05T12:00:00Z"),
                1234, 1, null);
    }

    private static ProjectView project() {
        Instant now = Instant.parse("2026-08-05T12:00:00Z");
        return new ProjectView(
                PROJECT_ID, "P-001", "Secure command", "Project", ProjectStatus.ACTIVE,
                "alice", "workspace-a", null, null, BigDecimal.ZERO, "EUR", now, now,
                1, 0, 0);
    }

    private static RequirementView requirement() {
        Instant now = Instant.parse("2026-08-05T12:00:00Z");
        return new RequirementView(
                REQUIREMENT_ID, PROJECT_ID, "REQ-001", "Secure command information",
                RequirementStatus.APPROVED, 90, Criticality.MISSION_CRITICAL,
                RequirementType.SECURITY, ReviewStatus.CONFIRMED, "alice",
                99L, SNAPSHOT_ID, now, now, version());
    }

    private static RequirementVersionView version() {
        return new RequirementVersionView(
                99L, 3, "Provide secure command information.", "hash", "Reviewed",
                "alice", Instant.parse("2026-08-05T11:00:00Z"), null);
    }
}
