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
                if (!value.isEmpty() && ("=+-@\t\r\n".indexOf(value.charAt(0)) >= 0
                        || !value.isBlank() && "=+-@".indexOf(value.stripLeading().charAt(0)) >= 0)) {
                    value = "'" + value;
                    escaped.add(columns.get(i));
                }
                contents.append('"').append(value.replace("\"", "\"\"")).append("\",");
            }
            contents.append(String.join(" ", escaped)).append("\r\n");
        });
        return contents.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] workbook(List<Table> tables) throws IOException {
        return workbook(tables, java.util.Set.of());
    }

    public static byte[] workbook(List<Table> tables, java.util.Set<String> glossaryNodes) throws IOException {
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
            var navigation = glossaryNodes.isEmpty() ? null : new GlossaryCellLinks(wb, glossaryNodes);
            for (Table table : tables) writeSheet(wb, table, navigation);
            if (navigation != null) navigation.finish();
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static void writeSheet(SXSSFWorkbook wb, Table table, GlossaryCellLinks navigation) {
        var columns = table.columns();
        Sheet sheet = wb.createSheet(table.name());
        var header = sheet.createRow(0);
        var style = wb.createCellStyle(); style.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        var font = wb.createFont(); font.setBold(true); font.setColor(IndexedColors.WHITE.getIndex()); style.setFont(font);
        for (int i = 0; i < columns.size() + 2; i++) {
            String name = i < columns.size() ? columns.get(i) : i == columns.size() ? "logical_row" : "part";
            var cell = header.createCell(i); cell.setCellValue(name); cell.setCellStyle(style);
            sheet.setColumnWidth(i, 256 * (List.of("reason", "source_quote", "required_evidence", "condition", "input_state", "output_state",
                    "catalogue_description_en", "catalogue_description_de", "catalogue_reference", "catalogue_source", "publication_statement", "publication_url").contains(name) ? 54 : 22));
        }
        sheet.createFreezePane(1, 1);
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
                row.createCell(cells.size()).setCellValue(logical[0]); row.createCell(cells.size() + 1).setCellValue(++part);
            } while (more);
        });
        sheet.setAutoFilter(new CellRangeAddress(0, physical[0], 0, columns.size() + 1));
    }
}
