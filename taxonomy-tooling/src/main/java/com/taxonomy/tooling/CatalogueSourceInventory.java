package com.taxonomy.tooling;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Local curation input: source cells and their physical workbook locations, including missing evidence. */
final class CatalogueSourceInventory {
    private static final List<String> FIELDS = List.of("Page", "UUID", "Title", "State", "Source", "Reference");

    private CatalogueSourceInventory() {}

    static int run(String[] args, Path directory, PrintStream out, PrintStream error) {
        if (args.length < 1 || args.length > 2) {
            error.println("Usage: inventory-catalogue-sources workbook.xlsx [expected-sha256]");
            return 2;
        }
        try {
            out.println(FlatJson.pretty(inventory(directory.resolve(args[0]), args.length == 2 ? args[1] : null)));
            return 0;
        } catch (IOException | IllegalArgumentException failure) {
            error.println(failure.getMessage());
            return 1;
        }
    }

    static Map<String, Object> inventory(Path workbook, String expectedSha256) throws IOException {
        return inventory(workbook, expectedSha256, false);
    }

    static Map<String, Object> inventory(Path workbook, String expectedSha256, boolean includeDescriptions)
            throws IOException {
        String digest = CatalogueOverlayProposalGenerator.sha256(workbook);
        if (expectedSha256 != null && !digest.equalsIgnoreCase(expectedSha256))
            throw new IllegalArgumentException("Workbook SHA-256 differs from the requested edition: " + digest);
        var entries = new ArrayList<Map<String, Object>>();
        var skipped = new ArrayList<String>();
        var sourceLabels = new TreeMap<String, Integer>();
        var referenceLabels = new TreeMap<String, Integer>();
        var counts = new TreeMap<String, Integer>();
        for (String key : List.of("both", "sourceOnly", "referenceOnly", "neither")) counts.put(key, 0);
        for (String name : OpenXmlWorkbook.sheetNames(workbook)) {
            var sheet = OpenXmlWorkbook.readSheet(workbook, name, true);
            if (!sheet.headers().contains("Page")) {
                skipped.add(name);
                continue;
            }
            var required = sheet.headers().stream().filter(FIELDS::contains).toList();
            if (!required.containsAll(FIELDS) || new HashSet<>(required).size() != required.size())
                throw new IllegalArgumentException("Missing or duplicated catalogue headers on sheet " + name);
            for (int i = 0; i < sheet.rows().size(); i++) {
                var row = sheet.rows().get(i);
                var missing = FIELDS.stream().filter(k -> row.get(k) == null || row.get(k).isBlank()).toList();
                var entry = new LinkedHashMap<String, Object>();
                entry.put("sheet", name);
                entry.put("row", sheet.rowNumbers().get(i));
                for (String field : FIELDS) entry.put(field, row.get(field));
                entry.put("missingFields", missing);
                if (includeDescriptions) {
                    if (!sheet.headers().contains("Description"))
                        throw new IllegalArgumentException("Missing Description on sheet " + name);
                    entry.put("Description", row.get("Description"));
                    for (String translation : List.of("Title DE", "Description DE")) {
                        if (row.get(translation) != null && !row.get(translation).isBlank())
                            entry.put(translation, row.get(translation));
                    }
                }
                entries.add(entry);

                boolean hasSource = !missing.contains("Source");
                boolean hasReference = !missing.contains("Reference");
                if (hasSource) sourceLabels.merge(row.get("Source").strip(), 1, Integer::sum);
                if (hasReference) referenceLabels.merge(row.get("Reference").strip(), 1, Integer::sum);
                String group = hasSource ? (hasReference ? "both" : "sourceOnly") : (hasReference ? "referenceOnly" : "neither");
                counts.merge(group, 1, Integer::sum);
            }
        }
        if (entries.isEmpty()) throw new IllegalArgumentException("No catalogue rows found in workbook");
        if (!digest.equals(CatalogueOverlayProposalGenerator.sha256(workbook)))
            throw new IOException("Workbook changed during source inventory");
        var report = new LinkedHashMap<String, Object>();
        report.put("schema", "catalogue-source-inventory-v1");
        report.put("workbookSha256", digest);
        report.put("rowCount", entries.size());
        report.put("coverage", counts);
        report.put("sourceLabelCounts", sourceLabels);
        report.put("referenceLabelCounts", referenceLabels);
        report.put("skippedSheets", skipped);
        report.put("entries", entries);
        return report;
    }
}
