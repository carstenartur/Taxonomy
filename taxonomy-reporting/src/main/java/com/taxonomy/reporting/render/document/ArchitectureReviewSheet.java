package com.taxonomy.reporting.render.document;

import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.export.DiagramPresentation;
import com.taxonomy.reformulation.Statement.SourceSpan;
import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFColor;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Printable, localized reading order over the unchanged, machine-readable sheets. */
final class ArchitectureReviewSheet {
    private static final int[] WIDTHS = {23, 54, 56, 23};
    private static final String HEADING = "164865";
    private final FunctionalDesign design;
    private final List<RequirementDuty> duties;
    private final DiagramModel graph;
    private final String snapshot;
    private final boolean de;
    private final boolean showResponsibilities;
    private final String reportRoots;
    private final Map<String, ArrayDeque<String>> addresses = new HashMap<>();
    private final Map<SourceSpan, String> sources = new HashMap<>();
    private final Map<String, CellStyle[]> styles = new HashMap<>();
    private Sheet sheet;
    private int next;
    private int links;

    ArchitectureReviewSheet(FunctionalDesign design, List<RequirementDuty> duties, DiagramModel graph,
                            String snapshot, boolean german, boolean showResponsibilities, String reportRoots) {
        this.showResponsibilities = showResponsibilities;
        this.reportRoots = reportRoots;
        this.design = design;
        this.duties = duties;
        this.graph = graph;
        this.snapshot = snapshot;
        de = german;
        // Match the source numbering of the full Word and PDF reports, even when open issues come first here.
        design.steps().forEach(step -> cite(step.source()));
        design.transfers().forEach(transfer -> cite(transfer.source()));
    }

    /** Data may span several physical rows, so link to the first actual cell rather than a logical row number. */
    void record(Row row, Map<String, Integer> fields, List<String> cells) {
        String kind = cells.get(fields.get("row_kind"));
        String field = switch (kind) {
            case "functional_step", "functional_transfer", "functional_review_question",
                    "functional_unassessed_source", "source_requirement", "duty" -> "source_quote";
            case "functional_gap" -> "reason";
            case "architecture_element", "architecture_relation" -> "id";
            default -> null;
        };
        if (field == null) return;
        String address = new CellReference(row.getSheet().getSheetName(), row.getRowNum(), fields.get(field), true, true)
                .formatAsString();
        addresses.computeIfAbsent(kind, unused -> new ArrayDeque<>()).add(address);
    }

    void reserveFirstSheet(Workbook workbook) {
        sheet = workbook.createSheet(de ? "Prüfübersicht" : "Review");
    }

    void render(Workbook workbook) {
        int index = workbook.getSheetIndex(sheet);
        workbook.setActiveSheet(index);
        workbook.setSelectedTab(index);
        sheet.setDisplayGridlines(false);
        for (int c = 0; c < WIDTHS.length; c++) sheet.setColumnWidth(c, 256 * WIDTHS[c]);
        entry(null, de ? "Prüfbereich" : "Review area", de ? "Gegenstand" : "Subject",
                de ? "Details und Prüfbedarf" : "Details and review needs", de ? "Quelle / Daten" : "Source / data");
        boolean partial = design.status() == FunctionalDesign.Status.PARTIAL;
        entry("source_requirement", partial ? (de ? "Teilentwurf" : "Partial design") : (de ? "Entwurf" : "Proposal"),
                (de ? "Schritte · " : "Steps · ") + design.steps().size() + (de ? "    Übergaben · " : "    Handoffs · ")
                        + design.transfers().size() + (snapshot == null ? "" : "\nSnapshot " + snapshot),
                de ? "Vorgesehenes Verhalten. Betriebsnachweise gesondert prüfen. Quellen verlinken auf die Daten. [Beginn, Ende) zählt ab 0 in UTF-16."
                        : "Proposed behaviour. Verify operational evidence separately. Source links open the data. [Start, end) counts UTF-16 units from 0.",
                de ? "Originaltext" : "Original text");
        if (!reportRoots.isBlank()) entry(null, de ? "Berichtsauswahl" : "Report selection", reportRoots,
                de ? "Die Auswahl begrenzt die Katalogelemente. Der Fachentwurf gilt für die gesamte Anforderung."
                        : "The selection limits catalogue elements. The design covers the entire requirement.", "");
        for (var review : design.reviewQuestions())
            entry("functional_review_question", de ? "Prüffrage zum Ablaufmuster" : "Workflow pattern review",
                    review.question(), review.source().exactText(), cite(review.source()));
        for (String gap : design.gaps())
            entry("functional_gap", de ? "Offene Frage" : "Open question", gap, "", de ? "Fachentwurf" : "Functional design");
        for (var span : design.unassessedSources())
            entry("functional_unassessed_source", de ? "Ungeprüft" : "Unassessed", span.exactText(), "", cite(span));
        var participants = new HashMap<String, String>();
        for (var step : design.steps()) {
            String person = step.actor();
            if (!step.role().isBlank() && !step.role().equals(person)) {
                person = person.isBlank() ? label(de ? "Rolle" : "Role", step.role()) : person + " (" + step.role() + ")";
            }
            participants.put(step.id(), person.isBlank() ? (de ? "Akteur offen" : "Actor unspecified") : person);
        }
        for (var edge : design.transfers()) {
            entry("functional_transfer", (de ? "Übergabe" : "Handoff") + "\n" + edge.fromStep() + " → " + edge.toStep(),
                    join(participants.get(edge.fromStep()) + " → " + participants.get(edge.toStep()),
                            label(de ? "Gegenstand" : "Object", edge.object())),
                    join(edge.state(), edge.reference()), cite(edge.source()));
        }
        for (var step : design.steps()) {
            entry("functional_step", step.id() + "\n" + kind(step.kind()),
                    join(step.action(), participants.get(step.id()), label(de ? "Gegenstand" : "Object", step.object())),
                    join(label(de ? "Eingang" : "Input", step.inputState()), label(de ? "Ergebnis" : "Output", step.outputState()),
                            label(de ? "Bedingung" : "Condition", step.condition())), cite(step.source()));
        }
        for (var duty : duties) {
            String state = switch (duty.state()) {
                case OPEN -> de ? "Offen" : "Open";
                case CONDITIONAL -> de ? "Bedingt" : "Conditional";
                case CONFLICT -> de ? "Widersprüchlich" : "Conflicting";
                case DESIGN_SUPPORTED -> de ? "Im Entwurf belegt" : "Supported in design";
            };
            entry("duty", (duty.origin() == RequirementDuty.Origin.MODEL ? (de ? "Prüfkriterium" : "Criterion")
                    : (de ? "Prüfkandidat" : "Unreviewed candidate")) + "\n" + state, duty.span().exactText(),
                    join(kind(duty.kind()), duty.requiredEvidence(), duty.condition()), cite(duty.span()));
        }
        var nodes = graph.nodes().stream().filter(n -> !n.container()).toList();
        entry(null, de ? "Katalog" : "Catalogue", (de ? "Elemente · " : "Elements · ") + nodes.size(),
                (de ? "Gerichtete Beziehungen · " : "Directed relationships · ") + graph.edges().size(), "");
        for (var node : nodes)
            entry("architecture_element", "Element", DiagramPresentation.nodeLabel(node, de),
                    !showResponsibilities || node.responsibility() == null ? "" : label(de ? "Zuständig" : "Responsible", node.responsibility().name()), node.id());
        for (var edge : graph.edges())
            entry("architecture_relation", de ? "Beziehung" : "Relationship", edge.sourceId() + " → " + edge.targetId(),
                    join(DiagramPresentation.relationshipLabel(edge.relationType(), de),
                            DiagramPresentation.relationshipStatus(edge.metadata(), de)), edge.id());
        sheet.createFreezePane(1, 1);
        sheet.setAutoFilter(new CellRangeAddress(0, next - 1, 0, WIDTHS.length - 1));
        TabularReportWriter.printLayout(sheet, PrintSetup.A4_PAPERSIZE);
        workbook.setPrintArea(index, 0, WIDTHS.length - 1, 0, next - 1);
    }

    private String kind(RequirementDuty.Kind kind) {
        return switch (kind) {
            case FUNCTION -> de ? "Funktion" : "Function";
            case PROHIBITION -> de ? "Verbot" : "Prohibition";
            case CONSTRAINT -> de ? "Rahmenbedingung" : "Constraint";
            case QUALITY -> de ? "Qualität" : "Quality";
        };
    }

    private String cite(SourceSpan span) {
        return sources.computeIfAbsent(span, unused -> "Q" + (sources.size() + 1)) + " [" + span.start() + ", " + span.end() + ")";
    }

    private static String label(String label, String value) {
        return value == null || value.isBlank() ? "" : label + " · " + value;
    }

    private static String join(String... parts) {
        return Stream.of(parts).filter(Objects::nonNull).filter(s -> !s.isBlank()).collect(Collectors.joining("\n"));
    }

    private void entry(String kind, String category, String subject, String details, String reference) {
        String target = kind == null ? null : addresses.get(kind).removeFirst();
        var fill = next == 0 ? HEADING
                : "functional_gap".equals(kind) || "functional_review_question".equals(kind)
                        || "functional_unassessed_source".equals(kind) ? "FFF4D8"
                : next % 2 == 0 ? "EDF5F9" : "FFFFFF";
        var palette = styles.computeIfAbsent(fill, this::palette);
        String[] parts = {category, Objects.toString(subject, ""), details, reference};
        boolean more;
        do {
            more = false;
            var row = sheet.createRow(next++);
            int lines = 1;
            for (int i = 0; i < parts.length; i++) {
                // Bound each printed row without dropping text or splitting UTF-16 pairs at the Excel cell limit.
                String text = parts[i];
                int width = WIDTHS[i] * 4 / 5;
                int count = 1, column = 0, end = 0;
                while (end < text.length() && count < 14) {
                    int cp = text.codePointAt(end);
                    end += Character.charCount(cp);
                    if (cp == '\n' || ++column >= width) {
                        count++;
                        column = 0;
                    }
                }
                lines = Math.max(lines, count);
                var cell = row.createCell(i);
                cell.setCellValue(text.substring(0, end));
                parts[i] = text.substring(end);
                more |= !parts[i].isEmpty();
                if (i == 3 && target != null && !text.isBlank() && links < 65000) {
                    var link = sheet.getWorkbook().getCreationHelper().createHyperlink(HyperlinkType.DOCUMENT);
                    link.setAddress(target);
                    cell.setHyperlink(link);
                    cell.setCellStyle(palette[2]);
                    links++;
                } else cell.setCellStyle(palette[i == 0 ? 1 : 0]);
            }
            row.setHeightInPoints(9 + lines * 15);
        } while (more);
    }

    private CellStyle[] palette(String fill) {
        var wb = sheet.getWorkbook();
        var palette = new CellStyle[3];
        for (int i = 0; i < palette.length; i++) {
            var font = wb.createFont();
            font.setFontHeightInPoints((short) 11);
            font.setBold(HEADING.equals(fill) || i == 1);
            font.setColor((HEADING.equals(fill) ? IndexedColors.WHITE
                    : i == 2 ? IndexedColors.DARK_TEAL : IndexedColors.BLACK).getIndex());
            if (i == 2) font.setUnderline(Font.U_SINGLE);
            var style = wb.createCellStyle();
            style.setFont(font);
            style.setWrapText(true);
            style.setVerticalAlignment(VerticalAlignment.CENTER);
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            style.setFillForegroundColor(new XSSFColor(java.util.HexFormat.of().parseHex(fill)));
            palette[i] = style;
        }
        return palette;
    }
}
