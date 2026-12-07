package com.taxonomy.reporting.render.document;

import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.CatalogueTerm;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GlossaryWorkbookTest {
    @Test void internalJumpsFindTheActualRowAfterLongDefinitionsAndCsvKeepsLiteralAliases() throws Exception {
        var term = new CatalogueTerm("A", "A", null, "X".repeat(32766) + "😀", List.of(), List.of("x,y", "z"));
        var graph = new DiagramModel("Example", List.of(node("A", term), node("B", CatalogueTerm.described("B", "B", "", "=definition"))),
                List.of(new DiagramEdge("rel", "A", "B", "PRODUCES", 1)), new DiagramLayout("LR", false));
        byte[] xlsx = new ArchitectureInventoryTable(true).render(graph, Map.of(), Map.of(), Map.of(), true);
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            var first = wb.getSheet("Elemente");
            var id = first.getRow(3).getCell(1);
            assertThat(id.getStringCellValue()).isEqualTo("B");
            var termCell = target(wb, id);
            assertThat(termCell.getSheet().getSheetName()).isEqualTo("Glossar");
            assertThat(target(wb, termCell).getAddress()).isEqualTo(id.getAddress());
            for (var sheet : wb) for (var row : sheet) for (var cell : row)
                if (cell.getHyperlink() != null) assertThat(target(wb, cell).getStringCellValue()).isNotBlank();
        }
        String csv = new String(new ArchitectureInventoryTable(false).render(graph, Map.of(), Map.of(), Map.of(), true), StandardCharsets.UTF_8);
        assertThat(csv).contains("catalogue_description_de", "'=definition", "glossary_use", "[\"\"x,y\"\",\"\"z\"\"]");
    }

    private DiagramNode node(String id, CatalogueTerm term) {
        return new DiagramNode(id, id, "BP", 1, false, 1, 2, false, null, false, null, null, null, null, term);
    }

    private Cell target(XSSFWorkbook workbook, Cell cell) {
        var dest = new CellReference(cell.getHyperlink().getAddress());
        return workbook.getSheet(dest.getSheetName()).getRow(dest.getRow()).getCell(dest.getCol());
    }
}
