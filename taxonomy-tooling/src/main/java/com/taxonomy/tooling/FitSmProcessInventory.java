package com.taxonomy.tooling;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Release-time reader for the input/output tables of the pinned FitSM-2 edition. */
final class FitSmProcessInventory {
    static final String DOCUMENT = "fitsm-2-v3-0-2";
    static final String PDF_DIGEST = "a6bb80d0df6ef1a928359f3248dc348897891bd3f584a2a06fcfbdcdd1d03def";
    private static final Pattern PROCESS = Pattern.compile("(PR[1-9][0-9]?) (.+) \\(([A-Z]+)\\)");
    private static final Pattern FOOTER = Pattern.compile("(?m)^\\s*Page (\\d+) Version 3\\.0\\.2\\s*$");
    private static final String HEADER = "Part 2: Process activities and implementation";
    private static final String LEDGER_HEADER = "statement\ttextSha256\tlabelDe\trelationSource\trelationTarget";

    private static final String REVIEW_HEADER = LEDGER_HEADER + "\tcoverage\treasonDe\treasonEn";

    private FitSmProcessInventory() { }

    record Statement(String id, String process, String processTitle, String direction, int firstPage,
                     int lastPage, String sourceText) {
        String digest() {
            return CatalogueOverlayProposalGenerator.sha256(sourceText.getBytes(StandardCharsets.UTF_8));
        }
    }

    private record Review(String digest, String label, String source, String target, String coverage, String reasonDe, String reasonEn) { }

    static int run(String[] args, Path directory, PrintStream out, PrintStream err) {
        boolean check = args.length == 5 && "--check".equals(args[4]);
        boolean fullText = args.length == 5 && "--source-text".equals(args[4]);
        if (args.length < 4 || args.length > 5 || args.length == 5 && !check && !fullText) {
            err.println("Usage: prepare-fitsm-processes fitsm.pdf prepared-relations.json review.tsv output.json [--source-text | --check]");
            return 2;
        }
        try {
            Path pdf = directory.resolve(args[0]);
            if (!PDF_DIGEST.equals(CatalogueOverlayProposalGenerator.sha256(pdf))) {
                throw new IllegalArgumentException("Expected FitSM-2 version 3.0.2 with SHA-256 " + PDF_DIGEST);
            }
            byte[] relationBytes = Files.readAllBytes(directory.resolve(args[1]));
            var relations = FlatJson.parseObject(new String(relationBytes, StandardCharsets.UTF_8));
            String text = extract(pdf);
            if (!PDF_DIGEST.equals(CatalogueOverlayProposalGenerator.sha256(pdf))) {
                throw new IOException("FitSM input changed during extraction");
            }
            Map<String, Object> report = assemble(parse(text), relations, Files.readAllLines(directory.resolve(args[2])), fullText);
            report.put("preparedRelationsSha256", CatalogueOverlayProposalGenerator.sha256(relationBytes));
            Path outputFile = directory.resolve(args[3]);
            String json = FlatJson.pretty(report) + "\n";
            if (check) {
                if (!json.equals(Files.readString(outputFile))) {
                    throw new IllegalArgumentException("Stale FitSM release inventory: " + outputFile);
                }
            } else {
                CatalogueOverlayProposalGenerator.atomicWrite(outputFile, json);
            }
            out.println("FitSM-2: " + report.get("statementCount") + " source statements, "
                    + report.get("mappedStatementCount") + " with a reviewed C3 relationship");
            return 0;
        } catch (IOException | IllegalArgumentException e) {
            err.println(e.getMessage());
            return 1;
        }
    }

    private static String extract(Path pdf) throws IOException {
        var process = new ProcessBuilder("pdftotext", "-layout", "-enc", "UTF-8", pdf.toAbsolutePath().toString(), "-")
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var stream = process.getInputStream()) {
            String text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            if (process.waitFor() != 0) throw new IOException("pdftotext failed for pinned FitSM edition");
            return text;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while extracting FitSM process tables", interrupted);
        } finally {
            process.destroy();
        }
    }

    static List<Statement> parse(String document) {
        var result = new ArrayList<Statement>();
        String process = "", title = "", direction = "";
        int ordinal = 0, first = 0, last = 0;
        var buffer = new StringBuilder();
        for (String page : document.split("\f")) {
            var footer = FOOTER.matcher(page);
            if (!footer.find()) continue;
            int pageNumber = Integer.parseInt(footer.group(1));
            String content = page.substring(0, footer.start());
            for (String raw : content.split("\\R")) {
                String line = raw.strip();
                if (line.isEmpty() || line.equals(HEADER)) continue;
                var heading = PROCESS.matcher(line);
                boolean headingFound = heading.matches();
                boolean input = line.equals("PROCESS INPUTS");
                boolean output = line.equals("PROCESS OUTPUTS");
                boolean otherSection = line.startsWith("ACTIVITIES:") || line.equals("OBJECTIVE")
                        || line.equals("KEY QUESTIONS") || line.equals("PROCESS CHART") || line.equals("KEY INTERFACES");
                boolean bullet = line.startsWith("●");
                if (headingFound || input || output || otherSection || bullet) {
                    if (!buffer.isEmpty()) {
                        result.add(statement(process, title, direction, ordinal, first, last, buffer));
                        buffer.setLength(0);
                    }
                }
                if (headingFound) {
                    process = heading.group(1);
                    title = heading.group(2);
                    direction = "";
                } else if (input || output) {
                    direction = input ? "INPUT" : "OUTPUT";
                    ordinal = 0;
                } else if (otherSection) {
                    direction = "";
                } else if (!direction.isEmpty() && !process.isEmpty()) {
                    if (bullet) {
                        ordinal++;
                        first = pageNumber;
                        buffer.append(line.substring(1).strip());
                    } else if (!buffer.isEmpty()) {
                        buffer.append(' ').append(line);
                    }
                    last = pageNumber;
                }
            }
        }
        if (!buffer.isEmpty()) result.add(statement(process, title, direction, ordinal, first, last, buffer));
        return result;
    }

    private static Statement statement(String process, String title, String direction, int ordinal,
                                       int first, int last, StringBuilder buffer) {
        String id = String.format(Locale.ROOT, "%s-%s-%02d", process, direction, ordinal);
        return new Statement(id, process, title, direction, first, last, buffer.toString().replaceAll("\\s+", " "));
    }

    static Map<String, Object> assemble(List<Statement> statements, Map<String, Object> relations,
                                        List<String> ledger, boolean includeSourceText) {
        Map<String, Review> reviews = readLedger(ledger);
        Map<String, String> cited = new HashMap<>();
        boolean editionMatches = objects(relations, "publications").stream()
                .anyMatch(p -> DOCUMENT.equals(p.get("id")) && PDF_DIGEST.equals(p.get("sha256")));
        if (!editionMatches) throw new IllegalArgumentException("Release does not cite the pinned FitSM edition");
        for (var edge : objects(relations, "entries")) {
            if (edge.get("publicationEvidence") != null && objects(edge, "publicationEvidence").stream()
                    .anyMatch(p -> DOCUMENT.equals(p.get("publicationId")))) {
                cited.put(edge.get("sourceCode") + "/" + edge.get("targetCode"), (String) edge.get("relationType"));
            }
        }
        var rows = new ArrayList<Map<String, Object>>();
        Set<String> sections = new HashSet<>();
        int mapped = 0;
        int partial = 0;
        for (var item : statements) {
            Review review = reviews.remove(item.id());
            if (review == null || !item.digest().equals(review.digest())) {
                throw new IllegalArgumentException("Unreviewed or changed FitSM statement: " + item.id());
            }
            sections.add(item.process() + "/" + item.direction());
            var row = new LinkedHashMap<String, Object>();
            row.put("id", item.id());
            row.put("process", item.process());
            row.put("processTitle", item.processTitle());
            row.put("direction", item.direction());
            row.put("printedPage", item.firstPage());
            if (item.lastPage() != item.firstPage()) row.put("throughPage", item.lastPage());
            row.put("labelDe", review.label());
            row.put("textSha256", item.digest());
            if (includeSourceText) row.put("sourceText", item.sourceText());
            if (!"-".equals(review.source())) {
                String type = cited.get(review.source() + "/" + review.target());
                String expected = "INPUT".equals(item.direction()) ? "CONSUMES" : "PRODUCES";
                if (!expected.equals(type)) throw new IllegalArgumentException("Unpublished or reversed mapping: " + item.id());
                row.put("mappingStatus", "REVIEWED_RELATION");
                row.put("sourceCode", review.source());
                row.put("relationType", type);
                row.put("targetCode", review.target());
                mapped++;
            } else {
                row.put("mappingStatus", "OPEN");
            }
            if (review.coverage() != null) {
                row.put("coverage", review.coverage());
                row.put("reviewDe", review.reasonDe());
                row.put("reviewEn", review.reasonEn());
                if ("PARTIAL".equals(review.coverage())) partial++;
            }
            rows.add(row);
        }
        for (int i = 1; i <= 14; i++) {
            if (!sections.contains("PR" + i + "/INPUT") || !sections.contains("PR" + i + "/OUTPUT")) {
                throw new IllegalArgumentException("Missing FitSM input/output table for PR" + i);
            }
        }
        if (sections.size() != 28 || !reviews.isEmpty()) throw new IllegalArgumentException("Incomplete FitSM table or leftover review entries");
        var report = new LinkedHashMap<String, Object>();
        report.put("schema", "fitsm-process-inventory-v1");
        report.put("publicationId", DOCUMENT);
        report.put("edition", "3.0.2");
        report.put("url", "https://zenodo.org/records/17978744");
        report.put("authors", "Owen Appleton, Sy Holsinger, Michael Brenner, Thomas Schaaf, Yannick Legré (FitSM e.V.)");
        report.put("license", "CC BY 4.0, https://creativecommons.org/licenses/by/4.0/");
        report.put("pdfSha256", PDF_DIGEST);
        report.put("processCount", sections.size() / 2);
        report.put("statementCount", rows.size());
        report.put("mappedStatementCount", mapped);
        report.put("openStatementCount", rows.size() - mapped);
        if (!ledger.isEmpty() && REVIEW_HEADER.equals(ledger.getFirst())) report.put("partiallyMappedStatementCount", partial);
        report.put("statements", rows);
        return report;
    }

    private static List<Map<?, ?>> objects(Map<?, ?> object, String field) {
        if (!(object.get(field) instanceof List<?> list)) throw new IllegalArgumentException("Missing list: " + field);
        var result = new ArrayList<Map<?, ?>>();
        for (Object value : list) {
            if (!(value instanceof Map<?, ?> entry)) throw new IllegalArgumentException("Invalid entry in " + field);
            result.add(entry);
        }
        return result;
    }

    private static Map<String, Review> readLedger(List<String> ledger) {
        if (ledger.isEmpty() || !(LEDGER_HEADER.equals(ledger.getFirst()) || REVIEW_HEADER.equals(ledger.getFirst()))) throw new IllegalArgumentException("Invalid FitSM review header");
        boolean detailed = REVIEW_HEADER.equals(ledger.getFirst());
        var result = new HashMap<String, Review>();
        for (int i = 1; i < ledger.size(); i++) {
            String[] c = ledger.get(i).split("\t", -1);
            if (c.length != (detailed ? 8 : 5) || !c[1].matches("[a-f0-9]{64}") || c[2].isBlank()
                    || c[3].isBlank() || c[4].isBlank() || "-".equals(c[3]) != "-".equals(c[4])) {
                throw new IllegalArgumentException("Invalid FitSM review at line " + (i + 1));
            }
            if (detailed && (!Set.of("FULL", "PARTIAL", "UNMAPPED").contains(c[5])
                    || "UNMAPPED".equals(c[5]) != "-".equals(c[3]) || c[6].isBlank() || c[7].isBlank())) {
                throw new IllegalArgumentException("Invalid FitSM coverage or missing review reason at line " + (i + 1));
            }
            var review = new Review(c[1], c[2], c[3], c[4], detailed ? c[5] : null,
                    detailed ? c[6] : null, detailed ? c[7] : null);
            if (result.putIfAbsent(c[0], review) != null) throw new IllegalArgumentException("Duplicate FitSM statement " + c[0]);
        }
        return result;
    }
}
