package com.taxonomy.export;

import com.taxonomy.dto.CatalogueTerm;
import com.taxonomy.visio.VisioDocument;
import com.taxonomy.visio.VisioPage;
import com.taxonomy.visio.VisioProperty;
import com.taxonomy.visio.VisioShape;
import com.taxonomy.visio.VisioTextBox;

import java.awt.Font;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/** Editable, printable text shapes, addressed by the native page and sheet ID in both directions. */
final class VisioGlossaryPages {
    private static final Font FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 10);
    private static final int PAGE_LINES = 50;
    private static final double LEADING = .19;
    private static final double WIDTH = 7.5;
    private record Entry(String code, String label, CatalogueTerm term, VisioShape shape) { }
    private VisioGlossaryPages() { }

    static void append(VisioDocument document, VisioPage overview) {
        var language = document.isGerman() ? DiagramLanguage.GERMAN : DiagramLanguage.ENGLISH;
        var entries = new ArrayList<Entry>();
        for (var shape : overview.getShapes()) {
            var properties = shape.getProperties();
            var id = properties.get("taxonomy.id");
            if (id == null) continue;
            CatalogueTerm term = CatalogueGlossaryProperties.read(key -> {
                var field = properties.get(key);
                return field == null ? null : field.value();
            });
            if (term == null) continue;
            var label = term.name(language.german());
            entries.add(new Entry(id.value(), label == null ? properties.get("taxonomy.label").value() : label, term, shape));
        }
        if (entries.isEmpty()) return;
        var collator = Collator.getInstance(document.isGerman() ? Locale.GERMAN : Locale.ENGLISH);
        entries.sort(Comparator.comparing(Entry::label, collator).thenComparing(Entry::code));
        var destinations = new HashMap<String, VisioProperty>();
        VisioPage page = null;
        int used = 0, pageCount = 0;
        for (var entry : entries) {
            var fields = new ArrayList<String>();
            fields.add(entry.label() + " · " + entry.code());
            fields.addAll(CatalogueGlossaryProperties.lines(entry.term(), language));
            for (String key : List.of("taxonomy.catalogueSource", "taxonomy.catalogueReference", "taxonomy.catalogueEdition")) {
                var value = entry.shape().getProperties().get(key);
                if (value != null) fields.add(com.taxonomy.visio.converter.VisioPropertyLabels.label(key, document.isGerman()) + ": " + value.value());
            }
            var lines = new ArrayList<String>();
            for (String field : fields) lines.addAll(DiagramTextWrapper.wrapMeasured(field, FONT,
                    (WIDTH * 72 - 20) / 1.15, Integer.MAX_VALUE, ""));
            int offset = 0;
            while (offset < lines.size()) {
                if (page == null || PAGE_LINES - used < Math.min(3, lines.size() - offset)) {
                    String name = language.text("Glossary ", "Glossar ") + (++pageCount);
                    page = new VisioPage(Integer.toString(document.getPages().size()), name);
                    page.setEvidencePage(true);
                    page.setLegend(new VisioTextBox(name, 4.15, 11.05, WIDTH, .4));
                    document.getPages().add(page);
                    used = 0;
                }
                int take = Math.min(lines.size() - offset, PAGE_LINES - used);
                double height = take * LEADING + .16;
                String sheet = Integer.toString(page.getShapes().size() + 1);
                var text = new VisioShape(sheet, String.join("\n", lines.subList(offset, offset + take)),
                        4.15, 10.65 - used * LEADING - height / 2, WIDTH, height, "Evidence", false);
                text.getProperties().put("taxonomy.presentationOnly", VisioProperty.bool(true));
                text.getProperties().put("taxonomy.glossaryReturn", VisioProperty.text(sheetTarget(overview, entry.shape().getId())));
                page.getShapes().add(text);
                if (offset == 0) destinations.put(entry.code(), VisioProperty.text(sheetTarget(page, sheet)));
                used += take + 1;
                offset += take;
            }
        }
        for (var diagram : document.getPages()) if (!diagram.isEvidencePage()) {
            for (var shape : diagram.getShapes()) {
                VisioProperty id = shape.getProperties().get("taxonomy.id");
                if (id != null && destinations.containsKey(id.value()))
                    shape.getProperties().put("taxonomy.glossaryTarget", destinations.get(id.value()));
            }
        }
        var metadata = document.getProperties();
        int previous = Integer.parseInt(metadata.getOrDefault("taxonomy.evidencePages", VisioProperty.number(0)).value());
        metadata.put("taxonomy.evidencePages", VisioProperty.number(previous + pageCount));
    }

    private static String sheetTarget(VisioPage page, String shapeId) {
        return "TaxonomyPage." + page.getId() + "/Sheet." + shapeId;
    }
}
