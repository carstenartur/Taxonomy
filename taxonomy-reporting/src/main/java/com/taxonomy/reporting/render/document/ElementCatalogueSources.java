package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.CatalogueElementOrigin;
import com.taxonomy.reporting.render.decision.DecisionReportLabels;

import java.util.List;
import java.util.Objects;

/** Column order and exact published wording shared by the human-readable architecture reports. */
public final class ElementCatalogueSources {
    private ElementCatalogueSources() {}

    static void writeWord(WordDocumentWriter writer, DecisionReportLabels labels, List<List<String>> rows) {
        if (rows.isEmpty()) return;
        writer.heading(labels.catalogueAttribution(), 2, null);
        String edition = rows.getFirst().get(3);
        if (rows.size() > 1 && !edition.isBlank() && !edition.equals("—")
                && rows.stream().allMatch(row -> edition.equals(row.get(3)))) {
            // A repeated revision identifier otherwise determines every row's height. State its
            // complete value and scope once, keeping every element/source/reference binding visible.
            var scope = writer.paragraph(labels.catalogueEdition()
                    + (labels.german() ? " (für alle Einträge der folgenden Tabelle): "
                    : " (all entries in the following table): ") + edition);
            scope.setKeepNext(true);
            writer.columnWidths(writer.table(headings(labels).subList(0, 3),
                    rows.stream().map(row -> row.subList(0, 3)).toList()), 16, 42, 42);
        } else {
            // Mixed or missing revisions must remain attached to their individual source rows.
            writer.columnWidths(writer.table(headings(labels), rows), 16, 30, 30, 24);
        }
    }

    public static List<String> headings(DecisionReportLabels labels) {
        return List.of(labels.node(), labels.catalogueSource(), labels.catalogueReference(), labels.catalogueEdition());
    }

    public static List<String> row(String code, CatalogueElementOrigin origin) {
        return List.of(code, Objects.toString(origin.source(), "—"), Objects.toString(origin.reference(), "—"),
                Objects.toString(origin.edition(), "—"));
    }
}
