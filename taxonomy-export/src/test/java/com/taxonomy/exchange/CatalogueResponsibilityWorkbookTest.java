package com.taxonomy.exchange;

import com.taxonomy.exchange.CatalogueResponsibilityWorkbook.Assignment;
import com.taxonomy.exchange.CatalogueResponsibilityWorkbook.SampleRow;
import com.taxonomy.exchange.CatalogueResponsibilityWorkbook.SelectedRow;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class CatalogueResponsibilityWorkbookTest {
    @Test
    void exportedLiteralTextRoundTripsThroughThePublicReader() throws IOException {
        byte[] bytes = CatalogueResponsibilityWorkbook.write(List.of(
                new Assignment("BP-1000", "=Quality & Audit"), new Assignment("IP-1000", "Århus")));
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertEquals("Responsibilities", book.getSheetName(0));
            assertEquals("Export notes", book.getSheetName(1));
            assertEquals("1:1", book.getSheetAt(0).getRepeatingRows().formatAsString());
            for (int i = 0; i < book.getNumberOfSheets(); i++) {
                var sheet = book.getSheetAt(i);
                assertTrue(sheet.getFitToPage());
                assertEquals(1, sheet.getPrintSetup().getFitWidth());
                assertEquals(0, sheet.getPrintSetup().getFitHeight());
            }
            assertEquals(CellType.STRING, book.getSheetAt(0).getRow(1).getCell(1).getCellType());
            var styles = book.getStylesSource().getCTStylesheet();
            var normal = styles.getCellStyles().getCellStyleArray(0);
            assertEquals("Normal", normal.getName());
            assertTrue(normal.isSetBuiltinId());
            assertEquals(0, normal.getBuiltinId());
            assertEquals(0, normal.getXfId());
            assertNotNull(styles.getCellStyleXfs().getXfArray(0));
        }
        var sheet = CatalogueResponsibilityWorkbook.read(new ByteArrayInputStream(bytes));
        assertEquals(List.of("Taxonomy ID", "Organization"), sheet.sample().rows().getFirst().cells());
        assertEquals(List.of(new SelectedRow(2, "BP-1000", "=Quality & Audit"),
                new SelectedRow(3, "IP-1000", "Århus")), sheet.select(0, 1, true));
    }

    @Test
    void emptyGermanExportKeepsTwoImportColumnsAndDescribesTheSelectedGitCheckpoint() throws IOException {
        var stand = new CatalogueResponsibilityWorkbook.ExportStand("planung", null, "ab".repeat(20));
        byte[] bytes = CatalogueResponsibilityWorkbook.write(List.of(), Locale.GERMANY, stand);
        var sheet = CatalogueResponsibilityWorkbook.read(new ByteArrayInputStream(bytes));
        assertEquals("Zuständigkeiten", sheet.sample().sheetName());
        assertEquals(2, sheet.sample().columnCount());
        assertEquals(List.of("Taxonomie-ID", "Organisationselement"), sheet.sample().rows().getFirst().cells());
        assertTrue(sheet.select(0, 1, true).isEmpty());
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var info = workbook.getSheet("Exporthinweise");
            assertEquals("Git-Stand", info.getRow(2).getCell(0).getStringCellValue());
            assertEquals(stand.gitCheckpoint(), info.getRow(2).getCell(1).getStringCellValue());
            assertEquals("0", info.getRow(3).getCell(1).getStringCellValue());
            assertTrue(info.getRow(5).getCell(1).getStringCellValue().contains("erben"));
            assertTrue(info.getRow(7).getCell(1).getStringCellValue().contains("erhalten"));
        }
    }

    @Test
    void previewAndMappingKeepWorksheetCoordinatesAndRespectArbitraryColumnOrder() throws IOException {
        var sheet = workbook(first -> {
            first.createRow(0).createCell(0).setCellValue(" ");
            var header = first.createRow(2);
            header.createCell(1).setCellValue("Team");
            header.createCell(3).setCellValue("Prozess");
            var row = first.createRow(5);
            row.createCell(1).setCellValue("Beschaffung");
            row.createCell(3).setCellValue("bp-1000 – Material beschaffen");
            first.createRow(6).createCell(0).setCellFormula("2+2");
            first.createRow(8).createCell(3).setCellValue("cr-1000");
        });
        assertEquals("Zuordnungen", sheet.sample().sheetName());
        assertEquals(4, sheet.sample().columnCount());
        assertEquals(new SampleRow(3, List.of("", "Team", "", "Prozess")), sheet.sample().rows().getFirst());
        assertEquals(List.of(new SelectedRow(6, "bp-1000 – Material beschaffen", "Beschaffung"),
                new SelectedRow(9, "cr-1000", "")), sheet.select(3, 1, true));
        assertEquals(new SelectedRow(3, "Prozess", "Team"), sheet.select(3, 1, false).getFirst());
        assertThrows(IllegalArgumentException.class, () -> sheet.select(3, 3, false));
        assertThrows(IllegalArgumentException.class, () -> sheet.select(-1, 3, false));
        assertThrows(IllegalArgumentException.class, () -> sheet.select(4, 3, false));
    }

    @Test
    void validatesMappedCellsAcrossTheWholeSheetAndReportsExactAddresses() throws IOException {
        var sheet = workbook(first -> {
            for (int i = 0; i < 15; i++) {
                var row = first.createRow(i);
                row.createCell(0).setCellValue("Org");
                row.createCell(1).setCellValue("IP-" + i);
            }
            first.getRow(14).createCell(2).setCellFormula("1+1");
            first.getRow(14).createCell(3).setCellErrorValue(FormulaError.DIV0.getCode());
        });
        assertEquals(12, sheet.sample().rows().size());
        assertEquals(15, sheet.select(1, 0, false).size());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> sheet.select(1, 2, false)).getMessage().contains("C15"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> sheet.select(1, 3, false)).getMessage().contains("D15"));
    }

    @Test
    void rejectsEmptyUnreadableAndOversizedWorkbooksBeforeMapping() throws IOException {
        assertThrows(IllegalArgumentException.class, () -> workbook(first -> {}));
        assertThrows(IllegalArgumentException.class, () -> CatalogueResponsibilityWorkbook.read(new ByteArrayInputStream(new byte[]{1, 2, 3})));
        var output = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry("xl/test"));
            var chunk = new byte[8192];
            for (int i = 0; i <= 24 * 1024 * 1024 / chunk.length; i++) zip.write(chunk);
        }
        var error = assertThrows(IllegalArgumentException.class, () ->
                CatalogueResponsibilityWorkbook.read(new ByteArrayInputStream(output.toByteArray())));
        assertTrue(error.getMessage().contains("24 MiB"));
    }

    private CatalogueResponsibilityWorkbook.Sheet workbook(Consumer<XSSFSheet> populate) throws IOException {
        try (var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            populate.accept(book.createSheet("Zuordnungen"));
            book.createSheet("Unused").createRow(0).createCell(0).setCellValue("Ignore me");
            book.write(out);
            return CatalogueResponsibilityWorkbook.read(new ByteArrayInputStream(out.toByteArray()));
        }
    }
}
