package com.taxonomy.tooling;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.*;

/** Read-only comparison of source identities and explicit workbook parent references. */
final class CatalogueLeafComparison {
    private CatalogueLeafComparison() { }

    static int run(String[] args, Path directory, PrintStream out, PrintStream error) {
        if (args.length != 2) {
            error.println("Usage: compare-catalogue-leaves base.xlsx deeper.xlsx");
            return 2;
        }
        try {
            out.println(FlatJson.pretty(compare(directory.resolve(args[0]), directory.resolve(args[1]))));
            return 0;
        } catch (IOException | IllegalArgumentException failure) {
            error.println(failure.getMessage());
            return 1;
        }
    }

    private record Node(String sheet, String root, String code, String uuid, String uuidKey, String title, String parent, int ordinal) {
        Map<String, Object> reference() {
            return new TreeMap<>(Map.of("sheet", sheet, "root", root, "sourceId", code, "uuid", uuid, "title", title,
                    "sourceParent", parent));
        }
    }

    private record Ancestry(List<Node> parents, String status) {
        boolean complete() { return status.equals("COMPLETE"); }
    }

    private record Match(String status, Node previous) { }

    private static final class Catalogue {
        final List<Node> nodes = new ArrayList<>();
        final Map<String, List<Node>> byCode = new HashMap<>(), byUuid = new HashMap<>();
        final Set<Node> parents = new HashSet<>();
        final List<String> skippedSheets = new ArrayList<>();
        final Path source;
        final String digest;

        Catalogue(Path source) throws IOException {
            this.source = source;
            digest = CatalogueOverlayProposalGenerator.sha256(source);
            for (String name : OpenXmlWorkbook.sheetNames(source)) {
                var sheet = OpenXmlWorkbook.readSheet(source, name);
                if (!sheet.headers().contains("Page")) {
                    skippedSheets.add(name);
                    continue;
                }
                if (!sheet.headers().containsAll(List.of("UUID", "Parent", "Title")))
                    throw new IllegalArgumentException(name + " lacks a required source column (UUID, Parent or Title)");
                for (var row : sheet.rows()) {
                    String code = value(row, "Page");
                    int separator = code.indexOf('-');
                    String root = separator <= 0 ? "" : code.substring(0, separator);
                    String rawUuid = value(row, "UUID");
                    Node node = new Node(name, root, code, rawUuid, uuidKey(rawUuid),
                            value(row, "Title"), value(row, "Parent"), nodes.size());
                    nodes.add(node);
                    byCode.computeIfAbsent(code, ignored -> new ArrayList<>()).add(node);
                    if (node.uuidKey() != null) byUuid.computeIfAbsent(node.uuidKey(), ignored -> new ArrayList<>()).add(node);
                }
            }
            if (nodes.isEmpty()) throw new IllegalArgumentException("No catalogue source rows found in " + source);
            for (var node : nodes) parents.addAll(parentCandidates(node));
            if (!digest.equals(CatalogueOverlayProposalGenerator.sha256(source)))
                throw new IOException("Workbook changed during comparison: " + source);
        }

        boolean unique(Node node) {
            return !node.root().isBlank() && node.uuidKey() != null && byCode.get(node.code()).size() == 1
                    && byUuid.get(node.uuidKey()).size() == 1;
        }

        List<Node> parentCandidates(Node node) {
            if (node.parent().isEmpty() || node.parent().equals(node.root())) return List.of();
            var code = byCode.getOrDefault(node.parent(), List.of());
            var uuid = byUuid.getOrDefault(uuidKey(node.parent()), List.of());
            var matches = new LinkedHashSet<Node>(code);
            matches.addAll(uuid);
            return matches.stream().filter(parent -> parent.root().equals(node.root())).toList();
        }

        Ancestry ancestry(Node node) {
            var path = new ArrayList<Node>();
            var seen = new HashSet<>(Set.of(node));
            Node current = node;
            String status = "COMPLETE";
            while (!current.parent().isEmpty() && !current.parent().equals(current.root())) {
                var found = parentCandidates(current);
                if (found.isEmpty()) { status = "UNRESOLVED_PARENT"; break; }
                if (found.size() != 1) { status = "AMBIGUOUS_PARENT"; break; }
                current = found.getFirst();
                if (!seen.add(current)) { status = "CYCLE"; break; }
                path.add(current);
            }
            Collections.reverse(path);
            return new Ancestry(List.copyOf(path), status);
        }

        Map<String, Object> metadata() {
            return new TreeMap<>(Map.of("file", source.getFileName().toString(), "sha256", digest, "sourceRows", nodes.size(),
                    "skippedSheets", skippedSheets));
        }
    }

    private static String value(Map<String, String> row, String column) {
        return Objects.toString(row.get(column), "").strip();
    }

    private static String uuidKey(String value) {
        // The B7 workbook contains both the compact 32-hex spelling and the hyphenated spelling.
        String hex;
        if (value.length() == 32) hex = value;
        else if (value.length() == 36 && value.charAt(8) == '-' && value.charAt(13) == '-'
                && value.charAt(18) == '-' && value.charAt(23) == '-') hex = value.replace("-", "");
        else return null;
        if (hex.length() != 32 || !hex.chars().allMatch(c -> c >= '0' && c <= '9'
                || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F')) return null;
        return hex.toLowerCase(Locale.ROOT);
    }

    private static Match identify(Node node, Catalogue current, Catalogue previous) {
        if (!current.unique(node)) return new Match("AMBIGUOUS_IDENTITY", null);
        var sameUuid = previous.byUuid.getOrDefault(node.uuidKey(), List.of());
        if (sameUuid.isEmpty())
            return new Match(previous.byCode.containsKey(node.code()) ? "SOURCE_ID_REUSED" : "NEW", null);
        if (sameUuid.size() != 1 || !previous.unique(sameUuid.getFirst())) return new Match("AMBIGUOUS_IDENTITY", null);
        var other = sameUuid.getFirst();
        return node.root().equals(other.root()) ? new Match("MATCHED", other) : new Match("ROOT_CHANGED", null);
    }

    private static Map<String, Object> describe(Node node, Ancestry ancestry) {
        var description = new LinkedHashMap<>(node.reference());
        description.put("parentPath", ancestry.parents().stream().map(Node::code).toList());
        description.put("parentPathStatus", ancestry.status());
        return description;
    }

    static Map<String, Object> compare(Path baseFile, Path deeperFile) throws IOException {
        var base = new Catalogue(baseFile);
        var deeper = new Catalogue(deeperFile);
        var identities = new HashMap<Node, Match>();
        for (var node : deeper.nodes) identities.put(node, identify(node, deeper, base));
        var entries = new ArrayList<Map<String, Object>>();
        var counts = new TreeMap<String, Integer>();
        var expansions = new ArrayList<Map<String, Object>>();
        var expanded = new HashSet<Node>();
        var newDescendants = new HashSet<Node>();
        for (var node : deeper.nodes) {
            Match match = identities.get(node);
            counts.merge(match.status(), 1, Integer::sum);
            var path = deeper.ancestry(node);
            var description = describe(node, path);
            description.put("identity", match.status());
            if (match.previous() != null) description.put("base", describe(match.previous(), base.ancestry(match.previous())));
            entries.add(description);
            if (!path.complete() || !match.status().equals("MATCHED") && !match.status().equals("NEW")) continue;
            // A doubtful identity on an intervening step cannot establish a cross-version refinement.
            if (path.parents().stream().map(identities::get)
                    .anyMatch(parent -> !parent.status().equals("MATCHED") && !parent.status().equals("NEW"))) continue;
            for (var parent : path.parents()) {
                var former = identities.get(parent).previous();
                if (former == null || base.parents.contains(former) || !base.ancestry(former).complete()) continue;
                expanded.add(former);
                if (match.status().equals("NEW")) newDescendants.add(node);
                expansions.add(new TreeMap<>(Map.of("baseLeaf", describe(former, base.ancestry(former)),
                        "deeperAnchor", describe(parent, deeper.ancestry(parent)), "descendant", description,
                        "depthBelowAnchor", path.parents().size() - path.parents().indexOf(parent))));
            }
        }
        var unmappedBase = new ArrayList<Map<String, Object>>();
        for (var node : base.nodes) {
            var match = identify(node, base, deeper);
            if (match.status().equals("MATCHED")) continue;
            var description = describe(node, base.ancestry(node));
            description.put("identity", match.status().equals("NEW") ? "BASE_ONLY" : match.status());
            unmappedBase.add(description);
        }
        var report = new LinkedHashMap<String, Object>();
        report.put("schemaVersion", 1);
        report.put("base", base.metadata());
        report.put("deeper", deeper.metadata());
        report.put("identityCounts", counts);
        report.put("expandedBaseLeafCount", expanded.size());
        report.put("newDescendantCount", newDescendants.size());
        report.put("leafExpansions", expansions);
        report.put("deeperRows", entries);
        report.put("unmappedBaseRows", unmappedBase);
        return report;
    }
}
