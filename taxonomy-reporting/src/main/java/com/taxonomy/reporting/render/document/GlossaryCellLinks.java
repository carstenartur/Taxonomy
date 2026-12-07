package com.taxonomy.reporting.render.document;

import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellReference;
import java.util.*;

/** Resolve in-document jumps after streaming, using actual first rows even when large cells spill. */
final class GlossaryCellLinks {
    private record Key(String kind, String id) {}
    private record Jump(Hyperlink link, Key dest) {}
    private final Workbook workbook;
    private final Set<String> nodeIds;
    private final Map<Key,String> targets = new HashMap<>();
    private final List<Jump> jumps = new ArrayList<>();
    private final CellStyle style;

    GlossaryCellLinks(Workbook wb, Set<String> nodeIds) {
        workbook = wb;
        this.nodeIds = nodeIds;
        style = wb.createCellStyle();
        var font = wb.createFont();
        font.setColor(IndexedColors.DARK_TEAL.getIndex());
        font.setUnderline(Font.U_SINGLE);
        style.setFont(font);
        style.setWrapText(true);
        style.setVerticalAlignment(VerticalAlignment.TOP);
    }

    void record(Row row, Map<String,Integer> fields, List<String> cells) {
        String kind = cells.get(fields.get("row_kind"));
        int idColumn = fields.get("id");
        String id = cells.get(idColumn);
        if ("architecture_container".equals(kind)) kind = "architecture_element";
        if (!Set.of("architecture_element", "architecture_relation", "glossary_term", "glossary_use", "glossary_passage").contains(kind)) return;
        if (!"glossary_use".equals(kind))
            targets.put(new Key(kind, id), new CellReference(row.getSheet().getSheetName(), row.getRowNum(), idColumn, true, true).formatAsString());
        switch (kind) {
            case "architecture_element" -> {
                if (fields.containsKey("catalogue_term_id") && !cells.get(fields.get("catalogue_term_id")).isEmpty())
                    jump(row.getCell(idColumn), "glossary_term", id);
            }
            case "glossary_term" -> jump(row.getCell(idColumn), "architecture_element", id);
            case "glossary_use" -> {
                jump(row.getCell(idColumn), "glossary_term", id);
                int column = fields.get("related_id");
                jump(row.getCell(fields.get("related_label")), cells.get(fields.get("related_kind")), cells.get(column));
            }
            case "architecture_relation" -> {
                for (String target : List.of("catalogue_from", "catalogue_to")) {
                    int column = fields.get(target);
                    // The graph endpoint always exists, even when it has no glossary entry.
                    if (nodeIds.contains(cells.get(column))) jump(row.getCell(column), "architecture_element", cells.get(column));
                }
            }
            default -> { }
        }
    }

    private void jump(Cell cell, String kind, String id) {
        var link = workbook.getCreationHelper().createHyperlink(HyperlinkType.DOCUMENT);
        cell.setHyperlink(link);
        cell.setCellStyle(style);
        jumps.add(new Jump(link, new Key(kind, id)));
    }

    void finish() {
        for (var jump : jumps) {
            var address = targets.get(jump.dest());
            if (address == null) throw new IllegalArgumentException("Missing glossary navigation target " + jump.dest());
            jump.link().setAddress(address);
        }
    }
}
