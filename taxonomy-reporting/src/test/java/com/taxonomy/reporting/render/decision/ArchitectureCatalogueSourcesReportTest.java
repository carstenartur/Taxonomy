package com.taxonomy.reporting.render.decision;

import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.CatalogueElementOrigin;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import com.taxonomy.reporting.render.document.ArchitectureReportDocuments;
import com.taxonomy.reporting.render.document.ArchitectureReportDocxRenderer;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArchitectureCatalogueSourcesReportTest {
    private static final String SOURCE = "ITILv4, 5.2.15.1";
    private static final String REFERENCE = "ITIL 4";
    private static final String EDITION = "revision:abc123";
    private static final String UUID = "229637e8-1720-4e2b-b9df-bc9fa09133fb";

    private static DiagramModel graph(String source, String reference, String edition) {
        var nodes = List.of(
                new DiagramNode("BP-1489", "Saved business process", "Business Processes", .8, true, 0, 2,
                        false, null, false, null, null, UUID, CatalogueElementOrigin.of(source, reference, edition)),
                new DiagramNode("CP-2", "Reference only", "Capabilities", .5, false, 1, 2,
                        false, null, false, null, null, null, CatalogueElementOrigin.of(null, "=source<&>", null)),
                new DiagramNode("CP-3", "Uncited", "Capabilities", .4, false, 1, 2, false, null, false));
        return new DiagramModel("Saved architecture", nodes,
                List.of(new DiagramEdge("R-12", "BP-1489", "CP-2", "SUPPORTS", .8)),
                new DiagramLayout("LR", false));
    }

    @Test void authoritativeSourceAndReferenceAreIndividuallyBoundToTheRetainedGraph() {
        var graph = graph(SOURCE, REFERENCE, EDITION);
        var digest = ArchitectureReportDocument.graphSha256(graph);
        var originalScene = new LayeredDiagramLayoutService().layout(graph);
        for (var changed : List.of(graph("Other publisher", REFERENCE, EDITION),
                graph(SOURCE, "Other section", EDITION), graph(SOURCE, REFERENCE, "revision:next"))) {
            assertThat(ArchitectureReportDocument.graphSha256(changed)).isNotEqualTo(digest);
            assertThatThrownBy(() -> com.taxonomy.reporting.api.document.ArchitectureEvidence.validateEvidence(changed, originalScene))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test void scopedSnapshotFilesContainTheSameElementReferenceAndDirectedRelation() throws Exception {
        var graph = graph(SOURCE, REFERENCE, EDITION);
        var evidence = new ArchitectureReportDocument.SnapshotEvidence(1L, 2L, 3L, 4, "snapshot",
                "repo", "workspace", "main", "commit", "provider", "model", "taxonomy",
                ArchitectureReportDocument.graphSha256(graph));
        var base = DecisionRationaleTemplateRendererTest.report();
        var architecture = ArchitectureReportDocuments.from("Retained overview", "en", base.requirement(), "Saved scope",
                "Review", List.of(), graph, new LayeredDiagramLayoutService().layout(graph), null, evidence);
        var report = base.withArchitecture(architecture);
        var context = ReportRenderContext.ofPayload(report);
        var mapper = JsonMapper.builder().build();
        var elements = mapper.readTree(new DecisionRationaleJsonRenderer(mapper).render(context).bytes())
                .path("architecture").path("elements");
        assertThat(elements.get(0).path("id").asString()).isEqualTo("BP-1489");
        assertThat(elements.get(0).path("catalogueOrigin").path("source").asString()).isEqualTo(SOURCE);
        assertThat(elements.get(0).path("catalogueOrigin").path("reference").asString()).isEqualTo(REFERENCE);
        assertThat(elements.get(0).path("catalogueUuid").asString()).isEqualTo(UUID);
        assertThat(elements.get(2).has("catalogueOrigin")).isFalse();

        var chapters = new DecisionChapterDiagramRenderer();
        var html = new DecisionRationaleHtmlRenderer(chapters).render(report);
        assertThat(html).contains("class=\"architecture-figure\"", "data:image/png;base64,", SOURCE, REFERENCE,
                EDITION, "=source&lt;&amp;&gt;", "R-12", "BP-1489 → CP-2");
        for (var bytes : List.of(new DecisionRationaleDocxRenderer(chapters).render(report),
                new ArchitectureReportDocxRenderer().render(architecture))) {
            try (var doc = new XWPFDocument(new ByteArrayInputStream(bytes)); var text = new XWPFWordExtractor(doc)) {
                assertThat(doc.getAllPictures()).isNotEmpty();
                assertThat(text.getText()).contains(SOURCE, REFERENCE, EDITION, "=source<&>", "R-12", "BP-1489", "CP-2", "CP-3");
            }
        }
        var csv = new String(new DecisionEvidenceTable(false).render(context).bytes(), StandardCharsets.UTF_8);
        assertThat(csv).contains("catalogue_source,catalogue_reference,catalogue_edition",
                "\"" + SOURCE + "\",\"" + REFERENCE + "\",\"" + EDITION + "\"", "\"'=source<&>\"",
                "catalogue_reference\r\n", "\"R-12\"", "\"BP-1489\",\"SUPPORTS\",\"CP-2\"");
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(new DecisionEvidenceTable(true).render(context).bytes()))) {
            var sheet = workbook.getSheetAt(0);
            var columns = new HashMap<String,Integer>();
            sheet.getRow(0).forEach(cell -> columns.put(cell.getStringCellValue(), cell.getColumnIndex()));
            var byId = new HashMap<String, org.apache.poi.ss.usermodel.Row>();
            sheet.forEach(row -> byId.put(row.getCell(columns.get("id")).getStringCellValue(), row));
            assertThat(byId.keySet()).contains("BP-1489", "CP-2", "CP-3", "R-12");
            assertThat(byId.get("BP-1489").getCell(columns.get("catalogue_source")).getStringCellValue()).isEqualTo(SOURCE);
            assertThat(byId.get("BP-1489").getCell(columns.get("catalogue_reference")).getStringCellValue()).isEqualTo(REFERENCE);
            assertThat(byId.get("BP-1489").getCell(columns.get("catalogue_edition")).getStringCellValue()).isEqualTo(EDITION);
            assertThat(byId.get("CP-2").getCell(columns.get("catalogue_reference")).getCellType()).isEqualTo(CellType.STRING);
            assertThat(byId.get("CP-2").getCell(columns.get("catalogue_reference")).getStringCellValue()).isEqualTo("=source<&>");
            assertThat(byId.get("CP-3").getCell(columns.get("catalogue_source")).getStringCellValue()).isEmpty();
            assertThat(byId.get("R-12").getCell(columns.get("catalogue_from")).getStringCellValue()).isEqualTo("BP-1489");
            assertThat(byId.get("R-12").getCell(columns.get("catalogue_to")).getStringCellValue()).isEqualTo("CP-2");
        }
    }
}
