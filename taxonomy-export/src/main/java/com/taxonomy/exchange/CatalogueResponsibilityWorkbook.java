package com.taxonomy.exchange;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbookType;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.zip.ZipInputStream;

/** Two-column Excel exchange for direct catalogue responsibilities. Column indexes start at zero. */
public final class CatalogueResponsibilityWorkbook {
    private static final int MAX_UPLOAD_BYTES = 8 * 1024 * 1024;
    private static final int MAX_EXPANDED_BYTES = 24 * 1024 * 1024;
    private static final int MAX_PARTS = 1024;
    private static final int MAX_DATA_ROWS = 20000;
    private static final int MAX_CELLS = 200000;
    private static final int SAMPLE_SIZE = 12;
    private static final int SAMPLE_TEXT_LENGTH = 180;

    private CatalogueResponsibilityWorkbook() {}

    public record Assignment(String taxonomyId, String organization) {}
    public record ExportStand(String branch, Long workspaceRevision, String gitCheckpoint) {}
    public record SelectedRow(int rowNumber, String taxonomyId, String organization) {}
    public record SampleRow(int rowNumber, List<String> cells) {}
    public record Sample(String sheetName, int columnCount, List<SampleRow> rows) {}
    private record Value(String text, boolean requiresLiteral) {}
    private record SourceRow(int number, Map<Integer, Value> values) {
        String selected(int column) {
            Value value = values.get(column);
            if (value == null) return "";
            if (value.requiresLiteral()) {
                String address = CellReference.convertNumToColString(column) + number;
                throw new IllegalArgumentException("Cell " + address + " contains a formula or an Excel error. Paste its value before importing.");
            }
            return value.text();
        }
    }

    public static byte[] write(List<Assignment> assignments) throws IOException {
        return write(assignments, Locale.ENGLISH, null);
    }

    public static byte[] write(List<Assignment> assignments, Locale locale, ExportStand stand) throws IOException {
        var language = locale != null && "de".equals(locale.getLanguage()) ? Locale.GERMAN : Locale.ROOT;
        var text = ResourceBundle.getBundle("exchange.responsibilities", language);
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            // POI creates the default formatting record but omits its built-in name.
            var stylesheet = workbook.getStylesSource().getCTStylesheet();
            if (!stylesheet.isSetCellStyles()) {
                var names = stylesheet.addNewCellStyles();
                var normal = names.addNewCellStyle();
                normal.setName("Normal");
                normal.setBuiltinId(0);
                normal.setXfId(0);
                names.setCount(1);
            }
            workbook.getProperties().getCoreProperties().setTitle(text.getString("title"));
            var sheet = workbook.createSheet(text.getString("dataSheet"));
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue(text.getString("taxonomy"));
            header.createCell(1).setCellValue(text.getString("organization"));
            var font = workbook.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            var style = workbook.createCellStyle();
            style.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            style.setVerticalAlignment(VerticalAlignment.CENTER);
            header.setHeightInPoints(23);
            style.setFont(font);
            header.forEach(cell -> cell.setCellStyle(style));
            int index = 1;
            for (Assignment assignment : assignments) {
                var row = sheet.createRow(index++);
                row.createCell(0).setCellValue(assignment.taxonomyId());
                row.createCell(1).setCellValue(assignment.organization());
            }
            sheet.createFreezePane(0, 1);
            sheet.setRepeatingRows(new CellRangeAddress(0, 0, -1, -1));
            fitPrintedColumns(sheet);
            sheet.setAutoFilter(new CellRangeAddress(0, index - 1, 0, 1));
            sheet.setColumnWidth(0, 24 * 256);
            sheet.setColumnWidth(1, 60 * 256);
            addNotes(workbook, text, style, assignments.size(), stand);
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private static void addNotes(XSSFWorkbook workbook, ResourceBundle text, CellStyle heading, int count,
                                 ExportStand stand) {
        var notes = workbook.createSheet(text.getString("notesSheet"));
        notes.setDisplayGridlines(false);
        fitPrintedColumns(notes);
        notes.setColumnWidth(0, 26 * 256);
        notes.setColumnWidth(1, 83 * 256);
        var title = notes.createRow(0);
        title.setHeightInPoints(28);
        title.createCell(0).setCellValue(text.getString("title"));
        title.getCell(0).setCellStyle(heading);
        notes.addMergedRegion(new CellRangeAddress(0, 0, 0, 1));

        var bold = workbook.createFont();
        bold.setBold(true);
        var labelStyle = workbook.createCellStyle();
        labelStyle.setFont(bold);
        labelStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        var valueStyle = workbook.createCellStyle();
        valueStyle.setWrapText(true);
        valueStyle.setVerticalAlignment(VerticalAlignment.CENTER);

        var rows = new ArrayList<List<String>>();
        if (stand != null) {
            rows.add(List.of(text.getString("branch"), stand.branch()));
            if (stand.workspaceRevision() != null) {
                rows.add(List.of(text.getString("revision"), stand.workspaceRevision().toString()));
            }
            if (stand.gitCheckpoint() != null) {
                rows.add(List.of(text.getString("checkpoint"), stand.gitCheckpoint()));
            }
        }
        rows.add(List.of(text.getString("count"), Integer.toString(count)));
        for (var key : List.of("scope", "inheritance", "import", "blanks")) {
            rows.add(List.of(text.getString(key + ".label"), text.getString(key + ".text")));
        }
        for (var pair : rows) {
            var row = notes.createRow(notes.getLastRowNum() + 1);
            row.setHeightInPoints(pair.get(1).length() > 65 ? 44 : 24);
            var label = row.createCell(0);
            label.setCellValue(pair.get(0));
            label.setCellStyle(labelStyle);
            var value = row.createCell(1);
            value.setCellValue(pair.get(1));
            value.setCellStyle(valueStyle);
        }
    }

    private static void fitPrintedColumns(XSSFSheet sheet) {
        sheet.setFitToPage(true);
        var print = sheet.getPrintSetup();
        print.setLandscape(true);
        print.setFitWidth((short) 1);
        print.setFitHeight((short) 0);
    }

    public static Sheet read(InputStream input) throws IOException {
        byte[] upload = input.readNBytes(MAX_UPLOAD_BYTES + 1);
        if (upload.length > MAX_UPLOAD_BYTES) throw new IllegalArgumentException("The Excel upload exceeds 8 MiB.");
        checkPackageSize(upload);
        try (var workbook = openWorkbook(upload)) {
            if (workbook.getWorkbookType() != XSSFWorkbookType.XLSX) throw new IllegalArgumentException("Choose a .xlsx workbook.");
            if (workbook.getNumberOfSheets() == 0) throw new IllegalArgumentException("The workbook has no worksheets.");
            var sheet = workbook.getSheetAt(0);
            if (sheet.getPhysicalNumberOfRows() > MAX_DATA_ROWS + 1) {
                throw new IllegalArgumentException("The first worksheet exceeds " + MAX_DATA_ROWS + " data rows.");
            }
            var rows = new ArrayList<SourceRow>();
            var formatter = new DataFormatter(Locale.ROOT);
            int width = 0;
            int cellCount = 0;
            for (var row : sheet) {
                cellCount += row.getPhysicalNumberOfCells();
                if (cellCount > MAX_CELLS) throw new IllegalArgumentException("The first worksheet exceeds " + MAX_CELLS + " cells.");
                var values = new HashMap<Integer, Value>();
                for (var cell : row) {
                    var type = cell.getCellType();
                    String text = type == CellType.FORMULA ? "=" + cell.getCellFormula() : formatter.formatCellValue(cell);
                    if (text.isBlank()) continue;
                    int column = cell.getColumnIndex();
                    values.put(column, new Value(text, type == CellType.FORMULA || type == CellType.ERROR));
                    width = Math.max(width, column + 1);
                }
                if (!values.isEmpty()) rows.add(new SourceRow(row.getRowNum() + 1, values));
            }
            if (rows.isEmpty()) throw new IllegalArgumentException("The first worksheet has no data.");
            return new Sheet(sheet.getSheetName(), width, rows);
        }
    }

    private static XSSFWorkbook openWorkbook(byte[] upload) {
        try {
            return new XSSFWorkbook(new ByteArrayInputStream(upload));
        } catch (IOException | RuntimeException exception) {
            throw new IllegalArgumentException("Choose a readable .xlsx workbook.", exception);
        }
    }

    /** POI opens the whole OOXML package. Bound the actual decompressed bytes before loading it. */
    private static void checkPackageSize(byte[] upload) {
        int count = 0;
        int bytes = 0;
        byte[] buffer = new byte[8192];
        try (var zip = new ZipInputStream(new ByteArrayInputStream(upload))) {
            while (zip.getNextEntry() != null) {
                if (++count > MAX_PARTS) throw new IllegalArgumentException("The Excel workbook has too many package parts.");
                for (int length; (length = zip.read(buffer)) != -1;) {
                    bytes += length;
                    if (bytes > MAX_EXPANDED_BYTES) throw new IllegalArgumentException("The expanded Excel workbook exceeds 24 MiB.");
                }
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("Choose a readable .xlsx workbook.", exception);
        }
        if (count == 0) throw new IllegalArgumentException("Choose a readable .xlsx workbook.");
    }

    public static final class Sheet {
        private final String name;
        private final int width;
        private final List<SourceRow> rows;

        private Sheet(String name, int width, List<SourceRow> rows) {
            this.name = name;
            this.width = width;
            this.rows = rows;
        }

        public Sample sample() {
            var result = new ArrayList<SampleRow>();
            for (var row : rows.subList(0, Math.min(rows.size(), SAMPLE_SIZE))) {
                var cells = new ArrayList<String>(width);
                for (int column = 0; column < width; column++) {
                    Value value = row.values().get(column);
                    String text = value == null ? "" : value.text();
                    cells.add(text.length() > SAMPLE_TEXT_LENGTH ? text.substring(0, SAMPLE_TEXT_LENGTH) + "…" : text);
                }
                result.add(new SampleRow(row.number(), List.copyOf(cells)));
            }
            return new Sample(name, width, List.copyOf(result));
        }

        public List<SelectedRow> select(int taxonomyColumn, int organizationColumn, boolean header) {
            if (taxonomyColumn == organizationColumn || taxonomyColumn < 0 || organizationColumn < 0
                    || taxonomyColumn >= width || organizationColumn >= width) {
                throw new IllegalArgumentException("Choose two different columns within the first worksheet.");
            }
            var selected = new ArrayList<SelectedRow>();
            for (var row : rows.subList(header ? 1 : 0, rows.size())) {
                String id = row.selected(taxonomyColumn);
                String organization = row.selected(organizationColumn);
                if (!id.isBlank() || !organization.isBlank()) selected.add(new SelectedRow(row.number(), id, organization));
            }
            return List.copyOf(selected);
        }
    }
}
