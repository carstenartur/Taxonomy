package com.taxonomy.reporting.render.decision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.export.VisioDiagramService;
import com.taxonomy.export.VisioPackageBuilder;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.ReportMetadata;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.ReportStatus;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.api.decision.DecisionReportScope;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import com.taxonomy.reporting.render.document.ArchitectureReportDocuments;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class DecisionRationaleVisioCompletenessTest {
    private static final String SNAPSHOT = "3fdc9743-6db0-4147-b59c-cb59e531292b";
    private static final String RECORDED_STOP = "RELATION_SEARCH_PARTIAL: 837/3722 evaluation attempts; "
            + "483 unfinished search batches. TIME_LIMIT: completed evidence retained; no further model evaluations.";

    @Test
    void workflowAppearsOnlyWithAnExplicitArchitectureAppendixForTheWholeRequirement() throws Exception {
        var base = report("de", "SUCCESS", ReportStatus.FINAL, true, true, true, List.of());
        var original = base.requirement();
        var design = new FunctionalDesign(StableIdentityHash.sha256(original), FunctionalDesign.Status.PROPOSED,
                List.of(new FunctionalDesign.Step("S1", "", "", "Fachschritt prüfen", "", "", "", "",
                        RequirementDuty.Kind.FUNCTION, new SourceSpan(0, original.length(), original))),
                List.of(), List.of(), List.of());
        var report = base.withArchitecture(base.architecture().withFunctionalDesign(design));
        var included = render(report);
        assertThat(String.join("\n", included.pageText())).contains("Fachentwurf und Belegstellen im Anhang",
                "S1 · Funktion · Fachschritt prüfen");
        assertThat(included.manifest().at("/authority/taxonomy.functionalSourceSha256/value").asText())
                .isEqualTo(design.sourceSha256());
        var withoutAppendix = new DecisionReportOptions(null, null, null, null, null, null,
                new DecisionReportOptions.Visio(null, null, false, false));
        var compact = render(report.withScope(report.scope().withOptions(withoutAppendix)));
        assertThat(compact.pageText()).hasSize(2).allSatisfy(text ->
                assertThat(text).contains("Anhang beim Export auswählen").doesNotContain("Fachschritt prüfen"));
        assertThat(compact.manifest().toString()).doesNotContain("taxonomy.functionalCard", "Fachschritt prüfen");

        var appendix = report.scope().options().visio();
        var explicit = new DecisionReportOptions(null, java.util.Set.of("CP"), null, null, null, null, appendix);
        var selected = render(report.withScope(report.scope().withOptions(explicit)));
        assertThat(String.join("\n", selected.pageText())).contains("Fachschritt prüfen", "gesamte Anforderung");
        var excluded = new DecisionReportOptions(null, null, null, null,
                java.util.Set.of(DecisionReportOptions.Section.TREE), null, appendix);
        var archive = render(report.withScope(report.scope().withOptions(excluded)));
        assertThat(archive.manifest().toString()).doesNotContain("taxonomy.functionalCard", "Fachschritt prüfen", "Fachentwurf");
    }

    @Test
    void defaultOpeningViewportContainsTheStatusBlockAndTheDrawing() throws Exception {
        var archive = render(report("de", "PARTIAL", ReportStatus.DRAFT_INCOMPLETE, false, false, false,
                List.of(RECORDED_STOP)));
        var parser = DocumentBuilderFactory.newNSInstance().newDocumentBuilder();
        var windows = parser.parse(new ByteArrayInputStream(archive.entries().get("visio/windows.xml")));
        var window = (org.w3c.dom.Element) windows.getElementsByTagNameNS("*", "Window").item(0);
        double x = Double.parseDouble(window.getAttribute("ViewCenterX"));
        double y = Double.parseDouble(window.getAttribute("ViewCenterY"));
        double scale = Double.parseDouble(window.getAttribute("ViewScale"));
        var page = parser.parse(new ByteArrayInputStream(archive.entries().get("visio/pages/page1.xml")));
        var shapes = page.getElementsByTagNameNS("*", "Shape");
        for (int i = 0; i < shapes.getLength(); i++) {
            var shape = (org.w3c.dom.Element) shapes.item(i);
            var cells = new LinkedHashMap<String, String>();
            for (var child = shape.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof org.w3c.dom.Element cell && "Cell".equals(cell.getLocalName()))
                    cells.put(cell.getAttribute("N"), cell.getAttribute("V"));
            }
            if ("1".equals(cells.get("OneD"))) continue;
            double left = Double.parseDouble(cells.get("PinX")) - Double.parseDouble(cells.get("Width"))/2;
            double right = left + Double.parseDouble(cells.get("Width"));
            double bottom = Double.parseDouble(cells.get("PinY")) - Double.parseDouble(cells.get("Height"))/2;
            double top = bottom + Double.parseDouble(cells.get("Height"));
            assertThat(left).as("shape %s left in initial view", shape.getAttribute("ID")).isGreaterThanOrEqualTo(x - 5/scale);
            assertThat(right).as("shape %s right in initial view", shape.getAttribute("ID")).isLessThanOrEqualTo(x + 5/scale);
            assertThat(bottom).as("shape %s bottom in initial view", shape.getAttribute("ID")).isGreaterThanOrEqualTo(y - 3.75/scale);
            assertThat(top).as("shape %s top in initial view", shape.getAttribute("ID")).isLessThanOrEqualTo(y + 3.75/scale);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void partialSavedSnapshotRemainsVisibleAndAuthoritativeWithoutAnAppendix(String language) throws Exception {
        var report = report(language, "PARTIAL", ReportStatus.DRAFT_INCOMPLETE, false, false, false,
                List.of(RECORDED_STOP));
        var sourceGraph = ArchitectureReportDocument.graphSha256(report.architecture().diagram());
        var archive = render(report);
        var authority = archive.manifest().path("authority");

        assertThat(authority.path("taxonomy.snapshotStatus").path("value").asText()).isEqualTo("PARTIAL");
        assertThat(authority.path("taxonomy.reportStatus").path("value").asText()).isEqualTo("DRAFT_INCOMPLETE");
        assertThat(authority.path("taxonomy.analysisComplete").path("value").asText()).isEqualTo("false");
        assertThat(authority.path("taxonomy.selectionComplete").path("value").asText()).isEqualTo("false");
        assertSourceIdentity(authority);
        assertThat(archive.pageText()).hasSize(2).allSatisfy(text -> {
            assertThat(text).contains(language.equals("de") ? "Teilergebnis" : "PARTIAL",
                    language.equals("de") ? "unvollständig" : "incomplete", SNAPSHOT);
            assertThat(text).contains(language.equals("de") ? "Auswahl" : "Selection");
            assertThat(text).doesNotContain("Resume", "Fortsetzen", "TIME_LIMIT");
        });
        assertThat(archive.manifest().path("losses")).anySatisfy(loss -> {
            assertThat(loss.path("field").asText()).isEqualTo("warnings");
            assertThat(loss.path("kind").asText()).isEqualTo("OMITTED");
            assertThat(loss.path("rationale").asText()).contains("JSON");
        });
        assertThat(String.join("\n", archive.pageText())).contains(language.equals("de")
                ? "Hinweise" : "warnings");
        // The stop reason is recorded inside architecture evidence, not the report's top-level warnings.
        assertThat(report.warnings()).isEmpty();
        assertThat(report.architecture().unresolvedGaps()).containsExactly(RECORDED_STOP);
        assertThat(ArchitectureReportDocument.graphSha256(report.architecture().diagram())).isEqualTo(sourceGraph);
        assertThat(report.metadata().analysisStatus()).isEqualTo("PARTIAL");
    }

    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void incompleteSelectionDoesNotRewriteSuccessfulSavedAnalysisWithAnAppendix(String language) throws Exception {
        var archive = render(report(language, "SUCCESS", ReportStatus.FINAL_WITH_WARNINGS, true, false, true,
                List.of()));
        var authority = archive.manifest().path("authority");

        assertThat(authority.path("taxonomy.snapshotStatus").path("value").asText()).isEqualTo("SUCCESS");
        assertThat(authority.path("taxonomy.reportStatus").path("value").asText()).isEqualTo("FINAL_WITH_WARNINGS");
        assertThat(authority.path("taxonomy.analysisComplete").path("value").asText()).isEqualTo("true");
        assertThat(authority.path("taxonomy.selectionComplete").path("value").asText()).isEqualTo("false");
        assertSourceIdentity(authority);
        String text = String.join("\n", archive.pageText());
        assertThat(text).contains(language.equals("de") ? "Erfolgreich" : "SUCCESS",
                language.equals("de") ? "Auswahl: unvollständig" : "Selection: incomplete");
        assertThat(text).doesNotContain("TIME_LIMIT", "Resume", "Fortsetzen");
        assertThat(archive.manifest().path("losses")).noneSatisfy(loss ->
                assertThat(loss.path("field").asText()).isEqualTo("warnings"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void historicalReportWithoutMetadataDoesNotInferSavedStatusOrAStopReason(String language) throws Exception {
        var archive = render(report(language, null, ReportStatus.DRAFT_INCOMPLETE, false, false, false, List.of()));
        assertThat(archive.manifest().path("authority").has("taxonomy.snapshotStatus")).isFalse();
        assertThat(archive.manifest().path("authority").has("taxonomy.snapshotId")).isFalse();
        assertThat(archive.pageText()).allSatisfy(text -> {
            assertThat(text).contains(language.equals("de") ? "Unbekannt" : "Unknown");
            assertThat(text).doesNotContain("TIME_LIMIT", "PARTIAL", "SUCCESS", "Resume", "Fortsetzen");
        });
    }

    private static void assertSourceIdentity(JsonNode authority) {
        assertThat(authority.path("taxonomy.snapshotId").path("value").asText()).isEqualTo(SNAPSHOT);
        assertThat(authority.path("taxonomy.requirementVersionId").path("value").asText()).isEqualTo("3");
        assertThat(authority.path("taxonomy.requirementVersion").path("value").asText()).isEqualTo("4");
        assertThat(authority.path("taxonomy.analysisSha256").path("value").asText()).isEqualTo("analysis-sha");
        assertThat(authority.path("taxonomy.workspaceId").path("value").asText()).isEqualTo("workspace");
        assertThat(authority.path("taxonomy.branch").path("value").asText()).isEqualTo("main");
    }

    private static DecisionRationaleReport report(String language, String snapshotStatus, ReportStatus reportStatus,
            boolean analysisComplete, boolean selectionComplete, boolean appendix, List<String> gaps) {
        var base = DecisionCompactReportTest.report(DecisionReportOptions.TreeLayout.AUTO, 2);
        var previous = base.scope();
        var options = new DecisionReportOptions(null, null, null, null, null, null,
                new DecisionReportOptions.Visio(null, null, appendix, false));
        var scope = new DecisionReportScope(previous.analysisScope(), previous.analysisCoverage(),
                previous.availableRoots(), previous.reportRoots(), previous.selectedNodeCodes(),
                previous.decisionTree(), options, analysisComplete, selectionComplete);
        var graph = new DiagramModel("Saved architecture",
                List.of(new DiagramNode("CP-1", "Saved capability", "Capability", .8, true, 0, 1, false, null, false)),
                List.of(), new DiagramLayout("LR", false));
        var evidence = new ArchitectureReportDocument.SnapshotEvidence(1L, 2L, 3L, 4, SNAPSHOT,
                "repository", "workspace", "main", "based-on-commit", "provider", "model", "taxonomy",
                ArchitectureReportDocument.graphSha256(graph));
        var architecture = ArchitectureReportDocuments.from("Architecture", language, base.requirement(), "Scope",
                "Provisional recommendation", gaps, graph, new LayeredDiagramLayoutService().layout(graph),
                scope.decisionTree(), evidence);
        return new DecisionRationaleReport(base.title(), language, base.requirement(), reportStatus,
                snapshotStatus == null ? null : metadata(base.metadata(), snapshotStatus), base.executiveSummary(),
                base.chapters(), base.leadingLeaves(), List.of(), base.productCoverageGaps(), base.discrepancies(),
                base.viewContext(), base.scoreDetails(), architecture, scope);
    }

    private static ReportMetadata metadata(ReportMetadata source, String snapshotStatus) {
        return new ReportMetadata(source.generatedAt(), source.generatedBy(), source.taxonomyApplicationVersion(),
                source.taxonomyBuildCommit(), source.taxonomyCatalogueFile(), source.taxonomyDataVersion(),
                source.taxonomyCatalogueResourceSha256(), source.taxonomyDataFingerprintSha256(),
                source.analysisSnapshotFingerprintSha256(), source.taxonomyDataSource(), source.taxonomyNodeCount(),
                source.taxonomyRootCount(), source.repositoryId(), source.workspaceId(), source.branch(),
                source.basedOnCommit(), source.basedOnCommitTimestamp(), source.projectionStale(), source.indexStale(),
                source.analysisProvider(), snapshotStatus, source.analysisModel(), SNAPSHOT, source.projectId(),
                source.requirementId(), source.requirementVersionId(), source.requirementVersionNumber(),
                source.analysisCreatedAt(), source.analysisCreatedBy(), source.recordedTaxonomyFingerprintSha256(),
                source.promptFingerprintSha256(), source.hierarchyFromImmutableSnapshot(), source.reportTimeZone(),
                source.suppliedReasonCount(), source.evaluatedNodeCount(), source.positiveNodeCount(),
                source.completenessPercent(), source.analysisDurationMillis());
    }

    private record Archive(JsonNode manifest, List<String> pageText, Map<String, byte[]> entries) { }

    private static Archive render(DecisionRationaleReport report) throws Exception {
        var beans = new DefaultListableBeanFactory();
        var renderer = new DecisionRationaleVisioRenderer(beans.getBeanProvider(VisioDiagramService.class),
                beans.getBeanProvider(VisioPackageBuilder.class));
        var result = renderer.render(ReportRenderContext.ofPayload(report));
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(result.bytes()))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (!entry.isDirectory()) entries.put(entry.getName(), zip.readAllBytes());
            }
        }
        var parser = DocumentBuilderFactory.newNSInstance().newDocumentBuilder();
        var pages = new java.util.ArrayList<String>();
        for (var entry : entries.entrySet()) {
            if (!entry.getKey().matches("visio/pages/page[0-9]+\\.xml")) continue;
            var nodes = parser.parse(new ByteArrayInputStream(entry.getValue())).getElementsByTagNameNS("*", "Text");
            var text = new StringBuilder();
            for (int i = 0; i < nodes.getLength(); i++) text.append(nodes.item(i).getTextContent()).append('\n');
            pages.add(text.toString());
        }
        return new Archive(JsonMapper.builder().build().readTree(entries.get("taxonomy/manifest.json")), pages, entries);
    }
}
