package com.taxonomy.reporting.render.decision;

import com.taxonomy.dto.AdministrativeSourceMatch;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.reporting.api.decision.AdministrativeReferenceAppendix;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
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
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DecisionAdministrativeReferencesReportTest {
    private static final String ID = "99107023037000";
    private static final String URI = "https://fimportal.de/api/v1/leistung-steckbriefe/" + ID;
    private static final String VERSION = "2025-09-08T20:31:25.653000Z";
    private static final String REVISION = "1".repeat(40);
    private static final String HEADING = "Administrative sources for the requirement";

    private static DecisionRationaleReport report(AnalysisResult analysis) {
        return DecisionRationaleTemplateRendererTest.report()
                .withAdministrativeReferences(AdministrativeReferenceAppendix.frozen(analysis));
    }

    private static AnalysisResult saved(boolean active, String title) {
        var analysis = new AnalysisResult();
        if (active) analysis.setAnalysisScope(new AnalysisScope(Set.of("CP"), null, false, REVISION));
        if (title != null) {
            var source = new AdministrativeSourceMatch.Source("FIM-LEIKA", ID, title, AdministrativeSourceMatch.Kind.SERVICE,
                    "FIM Portal / B100019", "DE", List.of(), URI, VERSION, "6", true, List.of(),
                    "b".repeat(64), Map.of(), List.of());
            analysis.setAdministrativeSources(List.of(new AdministrativeSourceMatch(source, List.of("Wohngeld"))));
        }
        return analysis;
    }

    @Test
    void legacyAndDisabledSnapshotsKeepTheirPreviousReportShape() {
        var json = JsonMapper.builder().build();
        var html = new DecisionRationaleHtmlRenderer(new DecisionChapterDiagramRenderer());
        var archived = json.readValue("{\"status\":\"SUCCESS\",\"scores\":{\"CP\":100}}", AnalysisResult.class);
        for (var saved : List.of(archived, saved(false, "Wohngeld Feststellung"))) {
            var report = report(saved);
            var context = ReportRenderContext.ofPayload(report);
            assertThat(json.readTree(new DecisionRationaleJsonRenderer(json).render(context).bytes())
                    .has("administrativeReferences")).isFalse();
            assertThat(html.render(report)).doesNotContain(HEADING);
            assertThat(new String(new DecisionEvidenceTable(false).render(context).bytes(), StandardCharsets.UTF_8))
                    .doesNotContain("administrative_catalogue_revision", "administrative_context", ID);
        }
    }

    @Test
    void selectedRevisionWithZeroMatchesRemainsVisible() {
        var report = report(saved(true, null));
        assertThat(report.administrativeReferences().sources()).isEmpty();
        assertThat(new DecisionRationaleHtmlRenderer(new DecisionChapterDiagramRenderer()).render(report))
                .contains(HEADING, REVISION, "No source matches were recorded");
        assertThat(new String(new DecisionEvidenceTable(false).render(ReportRenderContext.ofPayload(report)).bytes(),
                StandardCharsets.UTF_8)).contains("administrative_context").doesNotContain("administrative_source");
    }

    @Test
    void directedExternalModelStaysInItsOwnTraceAcrossSnapshotRoundTripAndReaderFormats() throws Exception {
        var model = new AdministrativeSourceMatch.ModelExcerpt(
                List.of(new AdministrativeSourceMatch.ModelNode("sender-id", "BusinessRole", "Case worker"),
                        new AdministrativeSourceMatch.ModelNode("file-id", "BusinessObject", "Case file")),
                List.of(new AdministrativeSourceMatch.ModelEdge("edge-id", "Access", "sender-id", "file-id",
                        Map.of("accessType", "Write"))), List.of("case file"));
        var source = new AdministrativeSourceMatch.Source("EXAMPLE", "view-1", "Case handling",
                AdministrativeSourceMatch.Kind.REFERENCE_ARCHITECTURE, "Publisher", "EU", List.of(), URI,
                VERSION, "PUBLISHED", true, List.of(), "b".repeat(64), Map.of(), List.of(), model);
        var analysis = saved(true, null);
        analysis.setAdministrativeSources(List.of(new AdministrativeSourceMatch(source, List.of("case file"))));
        var mapper = JsonMapper.builder().build();
        var frozen = mapper.readValue(mapper.writeValueAsBytes(analysis), AnalysisResult.class);
        var report = report(frozen);
        var context = ReportRenderContext.ofPayload(report);
        var diagrams = new DecisionChapterDiagramRenderer();
        assertThat(report.administrativeReferences().sources().getFirst().model()).isEqualTo(model);
        assertThat(org.springframework.web.util.HtmlUtils.htmlUnescape(new DecisionRationaleHtmlRenderer(diagrams).render(report)))
                .contains("Case worker · Access · Case file", "accessType=Write", "edge-id");
        try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)));
                var extractor = new XWPFWordExtractor(document)) {
            assertThat(extractor.getText()).contains("Case worker · Access · Case file", "edge-id");
        }
        assertThat(new String(new DecisionEvidenceTable(false).render(context).bytes(), StandardCharsets.UTF_8))
                .contains("external_model_relationship", "external_model_element", "edge-id", "accessType=Write");
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(new DecisionEvidenceTable(true).render(context).bytes()))) {
            var sheet = workbook.getSheetAt(0);
            var columns = new HashMap<String, Integer>();
            sheet.getRow(0).forEach(cell -> columns.put(cell.getStringCellValue(), cell.getColumnIndex()));
            var edge = sheet.getRow(6);
            assertThat(edge.getCell(columns.get("external_model_source")).getStringCellValue()).isEqualTo("sender-id");
            assertThat(edge.getCell(columns.get("external_model_target")).getStringCellValue()).isEqualTo("file-id");
            assertThat(edge.getCell(columns.get("catalogue_from")).getStringCellValue()).isEmpty();
        }
    }

    @Test
    void allFiveFormatsIdentifyTheFrozenRequirementContextApartFromModelEvidence() throws Exception {
        String title = "=Service <label>";
        var report = report(saved(true, title)).withTitle("Replayed view");
        var context = ReportRenderContext.ofPayload(report);
        var mapper = JsonMapper.builder().build();
        var json = mapper.readTree(new DecisionRationaleJsonRenderer(mapper).render(context).bytes());
        var appendix = json.path("administrativeReferences");
        assertThat(appendix.path("catalogueRevision").asString()).isEqualTo(REVISION);
        assertThat(appendix.path("evidenceScope").asString()).isEqualTo("REQUIREMENT_CONTEXT");
        var source = appendix.path("sources").get(0);
        assertThat(source.path("externalId").asString()).isEqualTo(ID);
        assertThat(source.path("scheme").asString()).isEqualTo("FIM-LEIKA");
        assertThat(source.path("sourceUri").asString()).isEqualTo(URI);
        assertThat(source.path("version").asString()).isEqualTo(VERSION);
        assertThat(source.has("crosswalks")).isFalse();
        assertThat(json.path("chapters").toString()).doesNotContain(ID, title);
        var diagrams = new DecisionChapterDiagramRenderer();
        assertThat(new DecisionRationaleHtmlRenderer(diagrams).render(report))
                .contains(HEADING, "entire saved requirement", "&lt;label&gt;", REVISION, ID, URI, VERSION, "FIM-LEIKA")
                .doesNotContain(title);
        try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)));
                var extractor = new XWPFWordExtractor(document)) {
            assertThat(extractor.getText()).contains(HEADING, "entire saved requirement", title, REVISION, ID, VERSION, URI);
        }
        assertThat(new String(new DecisionEvidenceTable(false).render(context).bytes(), StandardCharsets.UTF_8))
                .contains("administrative_source", "REQUIREMENT_CONTEXT", REVISION, "'" + title, ID, VERSION, URI, "source_title");
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(new DecisionEvidenceTable(true).render(context).bytes()))) {
            var sheet = workbook.getSheetAt(0);
            var columns = new HashMap<String, Integer>();
            sheet.getRow(0).forEach(cell -> columns.put(cell.getStringCellValue(), cell.getColumnIndex()));
            var line = sheet.getRow(3);
            assertThat(line.getCell(columns.get("row_kind")).getStringCellValue()).isEqualTo("administrative_source");
            assertThat(line.getCell(columns.get("external_id")).getStringCellValue()).isEqualTo(ID);
            assertThat(line.getCell(columns.get("source_uri")).getStringCellValue()).isEqualTo(URI);
            assertThat(line.getCell(columns.get("source_version")).getStringCellValue()).isEqualTo(VERSION);
            assertThat(line.getCell(columns.get("source_title")).getCellType()).isEqualTo(CellType.STRING);
            assertThat(line.getCell(columns.get("source_title")).getStringCellValue()).isEqualTo(title);
            assertThat(line.getCell(columns.get("catalogue_from")).getStringCellValue()).isEmpty();
            assertThat(line.getCell(columns.get("relation")).getStringCellValue()).isEmpty();
        }
    }
}
