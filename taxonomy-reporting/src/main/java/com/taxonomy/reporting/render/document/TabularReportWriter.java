package com.taxonomy.reporting.render.document;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Serializes literal evidence as filterable sheets and recoverable, formula-safe UTF-8 CSV. */
public final class TabularReportWriter {
    private TabularReportWriter() {}

    public record Table(String name, List<String> columns, Consumer<Consumer<List<String>>> rows) {}

    public static byte[] csv(Table table) {
        var columns = table.columns();
        var contents = new StringBuilder();
        contents.append(String.join(",", columns)).append(",csv_escaped_columns\r\n");
        table.rows().accept(cells -> {
            var escaped = new ArrayList<String>();
            for (int i = 0; i < cells.size(); i++) {
                String value = cells.get(i);
                // Preserve exact recoverability: this column lists cells with one protective quote prefixed.
                if (needsProtection(value)) {
                    value = "'" + value;
                    escaped.add(columns.get(i));
                }
                contents.append('"').append(value.replace("\"", "\"\"")).append("\",");
            }
            contents.append(String.join(" ", escaped)).append("\r\n");
        });
        return contents.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static boolean needsProtection(String value) {
        // Some readers trim non-breaking spaces or a BOM and normalize full-width operators.
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if ("=+-@\t\r\n＝＋－＠".indexOf(c) >= 0) return true;
            if (!(Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\ufeff')) return false;
        }
        return false;
    }

    public static byte[] workbook(List<Table> tables) throws IOException {
        return workbook(tables, java.util.Set.of());
    }

    public static byte[] workbook(List<Table> tables, java.util.Set<String> glossaryNodes) throws IOException {
        return workbook(tables, glossaryNodes, null);
    }

    static byte[] workbook(List<Table> tables, java.util.Set<String> glossaryNodes,
                           ArchitectureReviewSheet review) throws IOException {
        try (var wb = new SXSSFWorkbook(100); var out = new ByteArrayOutputStream()) {
            // POI supplies the formatting record but omits the standard style name.
            var stylesheet = wb.getXSSFWorkbook().getStylesSource().getCTStylesheet();
            if (!stylesheet.isSetCellStyles()) {
                var names = stylesheet.addNewCellStyles();
                var normal = names.addNewCellStyle();
                normal.setName("Normal");
                normal.setBuiltinId(0);
                normal.setXfId(0);
                names.setCount(1);
            }
            if (review != null) review.reserveFirstSheet(wb);
            var navigation = glossaryNodes.isEmpty() ? null : new GlossaryCellLinks(wb, glossaryNodes);
            for (Table table : tables) writeSheet(wb, table, navigation, review);
            if (navigation != null) navigation.finish();
            if (review != null) review.render(wb);
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static int columnWidth(String name) {
        return switch (name) {
            case "reason", "source_quote", "required_evidence", "catalogue_description_en", "catalogue_description_de",
                 "publication_statement", "publication_url" -> 72;
            case "condition", "input_state", "output_state", "action", "object", "state", "reference",
                 "catalogue_reference", "catalogue_source", "element_title", "catalogue_name_de", "catalogue_name_en" -> 44;
            case "actor", "role", "row_kind", "related_label", "source_sha256", "taxonomy_fingerprint" -> 34;
            case "part", "logical_row" -> 15;
            default -> Math.max(22, name.length() + 4);
        };
    }

    static void printLayout(Sheet sheet, short paper) {
        sheet.setFitToPage(true);
        var setup = sheet.getPrintSetup();
        setup.setPaperSize(paper);
        setup.setLandscape(true);
        setup.setFitWidth((short) 1);
        setup.setFitHeight((short) 0);
        sheet.setRepeatingRows(CellRangeAddress.valueOf("1:1"));
        sheet.getFooter().setLeft("Taxonomy  |  &A");
        sheet.getFooter().setRight("&P / &N");
    }

    private static void writeSheet(SXSSFWorkbook wb, Table table, GlossaryCellLinks navigation,
                                   ArchitectureReviewSheet review) {
        var columns = table.columns();
        Sheet sheet = wb.createSheet(table.name());
        var header = sheet.createRow(0);
        header.setHeightInPoints(26);
        var style = wb.createCellStyle(); style.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        var font = wb.createFont(); font.setBold(true); font.setColor(IndexedColors.WHITE.getIndex()); style.setFont(font);
        for (int i = 0; i < columns.size() + 2; i++) {
            String name = i < columns.size() ? columns.get(i) : i == columns.size() ? "logical_row" : "part";
            var cell = header.createCell(i); cell.setCellValue(name); cell.setCellStyle(style);
            sheet.setColumnWidth(i, 256 * columnWidth(name));
        }
        sheet.createFreezePane(columns.size() > 1 && "id".equals(columns.get(1)) ? 2 : 1, 1);
        printLayout(sheet, PrintSetup.A3_PAPERSIZE);
        var body = wb.createCellStyle();
        body.setWrapText(true);
        body.setVerticalAlignment(VerticalAlignment.TOP);
        java.util.Map<String,Integer> fields = new java.util.HashMap<>();
        for (int i = 0; i < columns.size(); i++) fields.put(columns.get(i), i);
        int[] logical = {0}, physical = {0};
        table.rows().accept(cells -> {
            logical[0]++;
            // Long fields continue on subsequent physical rows with the same logical_row; every cell stays literal text.
            int[] offsets = new int[cells.size()];
            boolean more;
            int part = 0;
            do {
                more = false;
                var row = sheet.createRow(++physical[0]);
                for (int c = 0; c < cells.size(); c++) {
                    String value = cells.get(c); int start = offsets[c], end = Math.min(value.length(), start + 32767);
                    if (end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))) end--;
                    var cell = row.createCell(c);
                    cell.setCellValue(value.substring(start, end));
                    cell.setCellStyle(body);
                    offsets[c] = end;
                    more |= end < value.length();
                }
                if (part == 0 && navigation != null) navigation.record(row, fields, cells);
                if (part == 0 && review != null) review.record(row, fields, cells);
                row.createCell(cells.size()).setCellValue(logical[0]); row.createCell(cells.size() + 1).setCellValue(++part);
            } while (more);
        });
        sheet.setAutoFilter(new CellRangeAddress(0, physical[0], 0, columns.size() + 1));
    }
}
