package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.definition.BundledCatalogue;
import com.taxonomy.catalog.provenance.CatalogueSourceBytes;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.InputReference;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Snapshot;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.catalog.service.TaxonomyService;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Opt-in lexical retrieval probe. Run main with this module's test classpath and an output directory.
 * Emits individual per-root ranks (up to 256) and timings for ordinary sixteen-candidate retrieval.
 * All runs use the same retained bilingual workbook, overlay and predeclared holdout.
 * Mode 0 is the baseline and mode 1 enables the search vocabulary. A rank of zero means the
 * target is absent from the first 256 results. An exclamation mark identifies a negative control.
 * Build timing excludes reading the workbook. Query timing excludes caller-level caches and inference. */
public final class CatalogueVocabularyBenchmark {
    interface Search { List<String> codes(String text, Set<String> roots, int budget); }
    private record Query(String root, String target, String text) {}

    private static Search index(List<RootCatalogueSnapshot> roots, boolean vocabulary) {
        var index = new CataloguePreviewIndex(roots, vocabulary);
        return (text, scope, budget) -> index.query(text, scope, budget, true).matches().stream()
                .map(CataloguePreviewIndex.Match::code).toList();
    }

    public static void main(String[] args) throws Exception {
        run(Path.of(args[0]), roots -> index(roots, false));
    }

    static void run(Path output, Function<List<RootCatalogueSnapshot>, Search> baseline) throws Exception {
        Files.createDirectories(output);
        List<Query> queries;
        try (var input = new ClassPathResource("testdata/catalogue-vocabulary-holdout.tsv").getInputStream();
             var reader = new java.io.BufferedReader(new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8))) {
            queries = reader.lines().map(line -> line.split("\t", 3)).map(row -> new Query(row[0], row[1], row[2])).toList();
        }
        var roots = snapshots();
        System.out.println("Loaded nodes: " + roots.stream().mapToInt(r -> r.nodes().size()).sum());
        List<Function<List<RootCatalogueSnapshot>, Search>> modes = List.of(baseline, s -> index(s, true));
        var build = new ArrayList<String>(List.of("round\tmode\tnanoseconds"));
        var indexes = new Search[2];
        for (int round = 0; round < 12; round++) {
            for (int step = 0; step < 2; step++) {
                int mode = (round + step) % 2;
                long start = System.nanoTime();
                indexes[mode] = modes.get(mode).apply(roots);
                long elapsed = System.nanoTime() - start;
                if (round >= 4) build.add(round + "\t" + mode + "\t" + elapsed);
            }
        }
        Files.write(output.resolve("build.tsv"), build);
        var disabled = index(roots, false);
        var rankings = new ArrayList<String>(List.of("query\troot\ttarget\tmode\trank_to_256\ttop_16"));
        for (int q = 0; q < queries.size(); q++) {
            var query = queries.get(q);
            var scope = Set.of(query.root());
            for (int mode = 0; mode < 2; mode++) {
                var codes = indexes[mode].codes(query.text(), scope, 256);
                if (mode == 0 && !disabled.codes(query.text(), scope, 256).equals(codes))
                    throw new AssertionError("Disabled vocabulary differs from baseline at query " + (q + 1));
                var target = query.target().replace("!", "");
                int rank = codes.indexOf(target) + 1;
                rankings.add((q + 1) + "\t" + query.root() + "\t" + query.target() + "\t" + mode + "\t" + rank
                        + "\t" + String.join(",", codes.stream().limit(16).toList()));
            }
        }
        Files.write(output.resolve("ranks.tsv"), rankings);
        var timings = new ArrayList<String>(List.of("round\tquery\tmode\tnanoseconds"));
        for (int round = 0; round < 130; round++) {
            for (int offset = 0; offset < queries.size(); offset++) {
                int q = (round + offset) % queries.size();
                var query = queries.get(q);
                var scope = Set.of(query.root());
                for (int step = 0; step < 2; step++) {
                    int mode = (round + q + step) % 2;
                    long start = System.nanoTime();
                    indexes[mode].codes(query.text(), scope, 16);
                    long elapsed = System.nanoTime() - start;
                    if (round >= 30) timings.add(round + "\t" + (q + 1) + "\t" + mode + "\t" + elapsed);
                }
            }
        }
        Files.write(output.resolve("query.tsv"), timings);
    }

    private static List<RootCatalogueSnapshot> snapshots() throws Exception {
        var workbook = CatalogueSourceBytes.capture(() -> new ClassPathResource(BundledCatalogue.BILINGUAL_PATH).getInputStream());
        var overlay = CatalogueSourceBytes.capture(() -> new ClassPathResource("data/nato-taxonomy.json").getInputStream());
        var service = new CatalogueOverlayService(new ObjectMapper(), new DefaultResourceLoader(), true, "probe");
        var provenance = new Snapshot("00000000-0000-0000-0000-000000000001", Instant.EPOCH,
                new InputReference(Use.APPLIED, workbook.sha256(), workbook.length()),
                new InputReference(Use.APPLIED, overlay.sha256(), overlay.length()), new InputReference(Use.NOT_USED, null, 0));
        try (var input = workbook.openStream(); var book = new XSSFWorkbook(input)) {
            var source = new CatalogueSourceIdentity("probe", "local", "main", "holdout");
            var hierarchy = TaxonomyService.readWorkbookNodes(book);
            var retained = service.applyRetainedHierarchy(hierarchy.nodes(), hierarchy.uuidToCode(), overlay);
            var perRoot = hierarchy.nodes().values().stream().map(node -> RootCatalogueSnapshot.Node.capture(node,
                    retained.getNodeMetadata(node.getCode()), retained.hasParentPatch(node.getCode())))
                    .collect(Collectors.groupingBy(RootCatalogueSnapshot.Node::taxonomyRoot));
            return perRoot.entrySet().stream().map(group -> new RootCatalogueSnapshot(2, source, group.getKey(),
                    group.getValue(), retained.getOverlayMetadata(), provenance)).toList();
        }
    }
}
