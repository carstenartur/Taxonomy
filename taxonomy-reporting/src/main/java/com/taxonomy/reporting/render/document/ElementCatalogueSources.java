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
        writer.columnWidths(writer.table(headings(labels), rows), 16, 30, 30, 24);
    }

    public static List<String> headings(DecisionReportLabels labels) {
        return List.of(labels.node(), labels.catalogueSource(), labels.catalogueReference(), labels.catalogueEdition());
    }

    public static List<String> row(String code, CatalogueElementOrigin origin) {
        return List.of(code, Objects.toString(origin.source(), "—"), Objects.toString(origin.reference(), "—"),
                Objects.toString(origin.edition(), "—"));
    }
}
