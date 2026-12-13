package com.taxonomy.reporting.render.document;

import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.reporting.api.document.ArchitectureInventory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class FunctionalDesignTableTest {
    @Test void savedDesignRemainsTraceableWithoutCatalogueNodesInBothFormats() throws Exception {
        String original = "A opens a parcel. B checks the parcel.";
        var passages = SourceSpan.passages(original);
        var design = new FunctionalDesign(StableIdentityHash.sha256(original), FunctionalDesign.Status.PARTIAL, List.of(
                new FunctionalDesign.Step("S1", "A", "", "open", "parcel", "", "opened", "", RequirementDuty.Kind.FUNCTION, passages.getFirst()),
                new FunctionalDesign.Step("S2", "B", "", "check", "parcel", "opened", "", "", RequirementDuty.Kind.FUNCTION, passages.getLast())),
                List.of(new FunctionalDesign.Transfer("S1", "S2", "parcel", "opened", new SourceSpan(0, original.length(), original))),
                List.of("Who documents damage?"), List.of());
        var graph = new DiagramModel("X", List.of(), List.of(), null);
        var report = ReportRenderContext.ofPayload(new ArchitectureInventory(graph, Map.of(), Map.of(), Map.of("snapshot_id", "snap-7"),
                true, null, original, design));
        var csv = new String(new ArchitectureInventoryTable(false).render(report).bytes(), StandardCharsets.UTF_8);
        assertThat(csv).contains("functional_transfer", "Who documents damage?", design.sourceSha256(), "snap-7").doesNotContain("architecture_relation");
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(new ArchitectureInventoryTable(true).render(report).bytes()))) {
            var sheet = wb.getSheet("Fachentwurf");
            assertThat(sheet.getLastRowNum()).isEqualTo(5);
            var head = sheet.getRow(0);
            var fields = new java.util.HashMap<String,Integer>();
            for (var cell : head) fields.put(cell.getStringCellValue(), cell.getColumnIndex());
            var transfer = sheet.getRow(4);
            assertThat(transfer.getCell(fields.get("from_step")).getStringCellValue()).isEqualTo("S1");
            assertThat(transfer.getCell(fields.get("to_step")).getStringCellValue()).isEqualTo("S2");
            assertThat(transfer.getCell(fields.get("source_quote")).getStringCellValue()).isEqualTo(original);
            assertThat(transfer.getCell(fields.get("snapshot_id")).getStringCellValue()).isEqualTo("snap-7");
        }
        var stale = ReportRenderContext.ofPayload(new ArchitectureInventory(graph, Map.of(), Map.of(), Map.of(), true, null, "changed", design));
        assertThat(new String(new ArchitectureInventoryTable(false).render(stale).bytes(), StandardCharsets.UTF_8))
                .doesNotContain("functional_transfer", design.sourceSha256());
    }
}
