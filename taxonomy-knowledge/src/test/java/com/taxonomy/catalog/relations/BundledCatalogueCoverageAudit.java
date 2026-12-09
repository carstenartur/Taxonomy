package com.taxonomy.catalog.relations;

import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.identity.StableIdentityHash;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Explicit Maven audit of the full stock planning inputs; never run during application startup. */
class BundledCatalogueCoverageAudit {
    private static final Path OUTPUT = Path.of("target", "catalogue-coverage");
    private static final int GUI_PER_SOURCE = 6;

    private record Hit(int rank, List<String> types) { }
    private record Endpoint(String sheet, String uuid, String english, String german, String state, String description) {
        String tsv() {
            return String.join("\t", sheet, uuid, cell(english), cell(german), cell(state));
        }

        private static String cell(String value) {
            return value == null ? "" : value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
        }
    }

    private record Review(String cohort, String outcome) { }

    private static final String LEDGER_HEADER = "cohort\tsourceCode\ttargetCode\toutcome\trelationType\tsourceField"
            + "\tsourceQuote\ttargetField\ttargetQuote\treasonEn";

    private static Map<String, Review> reviewed(Plan bilingual, Plan original) throws IOException {
        var result = new TreeMap<String, Review>();
        var top6 = new HashMap<List<String>, Set<String>>();
        var input = BundledCatalogueCoverageAudit.class.getResourceAsStream("/catalogue-relations/editorial-review.tsv");
        try (var rows = new BufferedReader(new InputStreamReader(Objects.requireNonNull(input), StandardCharsets.UTF_8))) {
            assertThat(rows.readLine()).isEqualTo(LEDGER_HEADER);
            for (String row; (row = rows.readLine()) != null; ) {
                var cells = row.split("\t", -1);
                assertThat(cells).as("ledger columns: %s", row).hasSize(10);
                var cohort = cells[0];
                var key = cells[1] + "\t" + cells[2];
                var outcome = cells[3];
                var type = cells[4];
                assertThat(cohort).as(key).isIn("ITSM_TOP6", "MANAGEMENT_TOP6", "LITERAL", "SECOND_REVIEW");
                assertThat(outcome).as(key).isIn("SUPPORTED", "INSUFFICIENT_EVIDENCE");
                assertThat(cells[9]).as("editorial reason for %s", key).isNotBlank();
                assertThat(result.put(key, new Review(cohort, outcome))).as("duplicate %s", key).isNull();
                for (var plan : List.of(bilingual, original)) {
                    assertEvidence(plan, cells[1], cells[5], cells[6]);
                    assertEvidence(plan, cells[2], cells[7], cells[8]);
                    String published = plan.published().get(key);
                    if ("SUPPORTED".equals(outcome)) {
                        assertThat(type).as(key).isNotBlank().isEqualTo(published);
                    } else {
                        assertThat(type).as(key).isEmpty();
                        assertThat(published).as(key).isNull();
                    }
                }
                if (cohort.endsWith("_TOP6")) {
                    assertThat(bilingual.candidates()).containsKey(key);
                    top6.computeIfAbsent(List.of(cohort, cells[1]), unused -> new HashSet<>()).add(cells[2]);
                } else if (cohort.equals("LITERAL")) {
                    assertThat(bilingual.candidates().containsKey(key) || original.candidates().containsKey(key)).as(key).isTrue();
                }
            }
        }
        // Every source in the bilingual plan has exactly six distinct targets.
        top6.forEach((source, targets) -> assertThat(targets).as("complete ranked cohort %s", source).hasSize(GUI_PER_SOURCE));
        assertThat(result).isNotEmpty();
        return result;
    }

    private static void assertEvidence(Plan plan, String code, String field, String quote) {
        assertThat(quote).as("quote for %s", code).isNotBlank();
        var endpoint = plan.endpoints().get(code);
        assertThat(endpoint).as("retained endpoint %s", code).isNotNull();
        String value = switch (field) {
            case "nameEn" -> endpoint.english();
            case "descriptionEn" -> endpoint.description();
            default -> throw new IllegalArgumentException("Unknown review field " + field);
        };
        assertThat(value).as("%s.%s from workbook %s", code, field, plan.workbook()).contains(quote);
    }

    /** Literal substring bounded by non-word characters; no stemming, singularization or translation. */
    private record Search(Pattern title, Pattern code) {
        Search(String title, String code) {
            this(word(title), word(code));
        }

        private static Pattern word(String text) {
            return Pattern.compile("(?<![\\p{L}\\p{N}_])" + Pattern.quote(text) + "(?![\\p{L}\\p{N}_])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        }

        private static String context(Pattern pattern, String description) {
            if (description == null) return "";
            var hit = pattern.matcher(description);
            if (!hit.find()) return "";
            int start = Math.max(0, hit.start() - 95);
            int end = Math.min(description.length(), hit.end() + 95);
            return Endpoint.cell(description.substring(start, end)).strip();
        }
    }

    private record Plan(String workbook, Map<String, Long> endpointCounts, Map<String, Endpoint> endpoints,
                        Map<String, Hit> candidates, Map<String, String> published) { }

    @Test
    void measuresPublishedCoverageAgainstBothLexicalPlans() throws IOException {
        var bilingual = plan(true);
        var original = plan(false);
        assertThat(bilingual.published()).isEqualTo(original.published());
        assertThat(bilingual.published().size()).as("published stock pairs in the expanded 25AUG2025 edition")
                .isGreaterThanOrEqualTo(532);
        assertThat(bilingual.endpointCounts()).isEqualTo(original.endpointCounts());
        var keys = new TreeSet<>(bilingual.candidates().keySet());
        keys.addAll(original.candidates().keySet());
        int union = keys.size();
        int shared = bilingual.candidates().size() + original.candidates().size() - union;
        var ledger = reviewed(bilingual, original);
        // A direct source review may assess and withdraw a pair outside both retrieval plans.
        keys.addAll(ledger.keySet());
        keys.addAll(bilingual.published().keySet());
        var definition = CatalogueDefinition.standard();
        var strict = AdmbwFffmlvProfile.restrictCatalogueRelations(definition);

        var search = new HashMap<String, Search>();
        for (var item : bilingual.endpoints().entrySet()) {
            String code = item.getKey();
            Endpoint endpoint = item.getValue();
            var stock = original.endpoints().get(code);
            assertThat(List.of(endpoint.uuid(), endpoint.english())).isEqualTo(List.of(stock.uuid(), stock.english()));
            assertThat(endpoint.description()).isEqualTo(stock.description());
            search.put(code, new Search(endpoint.english(), code));
        }
        Files.createDirectories(OUTPUT);
        int strictCount = 0;
        int referencesInUnion = 0;
        var columnNames = List.of("sourceMentionsTargetTitle", "sourceMentionsTargetCode",
                "targetMentionsSourceTitle", "targetMentionsSourceCode");
        var countsByColumn = new int[columnNames.size()];
        try (var rows = Files.newBufferedWriter(OUTPUT.resolve("pairs.tsv"), StandardCharsets.UTF_8);
             var references = Files.newBufferedWriter(OUTPUT.resolve("literal-references.tsv"), StandardCharsets.UTF_8)) {
            references.write("source\ttarget\tbilingualRank\toriginalRank\tsourceNameEn\ttargetNameEn\t"
                    + String.join("\t", columnNames) + "\n");
            rows.write("source\ttarget\tbilingualRank\toriginalRank\tallowedTypes\tpublishedType\tadmbwPublished\teditorialOutcome"
                    + "\tsourceSheet\tsourceUuid\tsourceNameEn\tsourceNameDe\tsourceState"
                    + "\ttargetSheet\ttargetUuid\ttargetNameEn\ttargetNameDe\ttargetState\t" + String.join("\t", columnNames) + "\n");
            for (String key : keys) {
                String[] ends = key.split("\t");
                String source = definition.rootFromId(ends[0]);
                String target = definition.rootFromId(ends[1]);
                Hit bi = bilingual.candidates().get(key);
                Hit en = original.candidates().get(key);
                String published = bilingual.published().get(key);
                var types = definition.relationDomains().keySet().stream()
                        .filter(type -> !"RELATED_TO".equals(type) && definition.allows(source, type, target)).sorted().toList();
                if (bi != null) assertThat(bi.types()).isEqualTo(types);
                if (en != null) assertThat(en.types()).isEqualTo(types);
                if (published != null) assertThat(types).contains(published);
                boolean allowed = published != null && strict.allows(source, published, target);
                if (allowed) strictCount++;
                var from = bilingual.endpoints().get(ends[0]);
                var to = bilingual.endpoints().get(ends[1]);
                var sourceSearch = search.get(ends[0]);
                var targetSearch = search.get(ends[1]);
                var contexts = List.of(Search.context(targetSearch.title(), from.description()),
                        Search.context(targetSearch.code(), from.description()),
                        Search.context(sourceSearch.title(), to.description()),
                        Search.context(sourceSearch.code(), to.description()));
                var flags = contexts.stream().map(value -> Boolean.toString(!value.isEmpty())).toList();
                var review = ledger.get(key);
                if (review != null && review.cohort().equals("LITERAL")) assertThat(flags).as(key).contains("true");
                String outcome = published != null ? "SUPPORTED" : review == null ? "UNADJUDICATED" : review.outcome();
                // Include only planned pairs in the screening denominator, regardless of publication.
                if ((bi != null || en != null) && flags.contains("true")) {
                    referencesInUnion++;
                    for (int i = 0; i < contexts.size(); i++) if (!contexts.get(i).isEmpty()) countsByColumn[i]++;
                    references.write(String.join("\t", key, rank(bi), rank(en), Endpoint.cell(from.english()),
                            Endpoint.cell(to.english()), String.join("\t", contexts)) + "\n");
                }
                rows.write(String.join("\t", key, rank(bi), rank(en), String.join(",", types),
                        published == null ? "" : published, published == null ? "" : Boolean.toString(allowed),
                        outcome, from.tsv(), to.tsv(), String.join("\t", flags)));
                rows.write('\n');
            }
        }

        var summary = new StringBuilder("Lexical retrieval, all source roots, candidates per source = ")
                .append(GUI_PER_SOURCE).append('\n');
        var cohortCounts = new TreeMap<String, Integer>();
        ledger.values().forEach(review -> cohortCounts.merge(review.cohort() + "." + review.outcome(), 1, Integer::sum));
        cohortCounts.forEach((status, count) -> summary.append(status).append('=').append(count).append('\n'));
        summary.append("literalReferencePairsInUnion=").append(referencesInUnion).append('\n');
        for (int i = 0; i < countsByColumn.length; i++) {
            summary.append(columnNames.get(i)).append('=').append(countsByColumn[i]).append('\n');
        }
        assertThat(referencesInUnion).isEqualTo(392);
        assertThat(countsByColumn).containsExactly(259, 0, 133, 0);
        summary.append("endpointsByRoot=").append(bilingual.endpointCounts()).append('\n');
        long distinctLegalPairs = 0;
        for (var source : bilingual.endpointCounts().entrySet()) {
            for (var target : bilingual.endpointCounts().entrySet()) {
                if (definition.relationDomains().keySet().stream().anyMatch(type -> !"RELATED_TO".equals(type)
                        && definition.allows(source.getKey(), type, target.getKey()))) {
                    long self = source.getKey().equals(target.getKey()) ? 1 : 0;
                    distinctLegalPairs += source.getValue() * (target.getValue() - self);
                }
            }
        }
        summary.append("distinctLegalNonselfPairs=").append(distinctLegalPairs).append('\n');
        assertThat(distinctLegalPairs).isEqualTo(2404948L);
        var insufficient = new HashSet<String>();
        ledger.forEach((key, review) -> {
            if (review.outcome().equals("INSUFFICIENT_EVIDENCE")) insufficient.add(key);
        });
        for (Plan plan : List.of(bilingual, original)) {
            long lacking = insufficient.stream().filter(plan.candidates()::containsKey).count();
            long selected = plan.published().keySet().stream().filter(plan.candidates()::containsKey).count();
            long minimumPublishedInPlan = plan == bilingual ? 325L : 311L;
            assertThat(selected).as("published pairs in the pinned plan for workbook %s", plan.workbook())
                    .isGreaterThanOrEqualTo(minimumPublishedInPlan);
            assertThat(selected + lacking).as("reviewed directions for %s", plan.workbook())
                    .isGreaterThanOrEqualTo(plan == bilingual ? 1113L : 748L);
            writeStandardPlan(plan, insufficient, selected, lacking);
            summary.append(plan.workbook()).append(" planned=").append(plan.candidates().size())
                    .append(" publishedInPlan=").append(selected).append(" insufficientInPlan=").append(lacking)
                    .append(" unadjudicatedInPlan=").append(plan.candidates().size() - selected - lacking).append('\n');
        }
        var bothPlans = new HashSet<>(bilingual.candidates().keySet());
        bothPlans.retainAll(original.candidates().keySet());
        long publishedInBoth = bilingual.published().keySet().stream().filter(bothPlans::contains).count();
        long publishedOutside = bilingual.published().keySet().stream()
                .filter(key -> !bilingual.candidates().containsKey(key) && !original.candidates().containsKey(key)).count();
        summary.append("union=").append(union).append(" intersection=").append(shared)
                .append(" published=").append(bilingual.published().size()).append(" publishedInBoth=").append(publishedInBoth)
                .append(" publishedOutsideBoth=").append(publishedOutside).append(" admittedAdmbwDirection=").append(strictCount)
                .append('\n');
        long insufficientOutside = insufficient.stream()
                .filter(key -> !bilingual.candidates().containsKey(key) && !original.candidates().containsKey(key)).count();
        summary.append("ledgerRows=").append(ledger.size()).append(" auditPairs=").append(keys.size())
                .append(" insufficient=").append(insufficient.size()).append(" insufficientOutsideBoth=").append(insufficientOutside)
                .append(" unadjudicated=").append(keys.size() - bilingual.published().size() - insufficient.size()).append('\n');
        Files.writeString(OUTPUT.resolve("summary.txt"), summary, StandardCharsets.UTF_8);
        // Pin the measured denominator and both workbook rankings for this catalogue edition.
        assertThat(bilingual.candidates()).hasSize(8958);
        assertThat(original.candidates()).hasSize(8958);
        assertThat(union).isEqualTo(12690);
        assertThat(shared).isEqualTo(5226);
    }

    private static void writeStandardPlan(Plan plan, Set<String> insufficient, long supported, long lacking) throws IOException {
        var table = new StringBuilder("sourceCode\ttargetCode\trank\toutcome\trelationType\tsourceNameEn\ttargetNameEn\n");
        var sorted = plan.candidates().entrySet().stream().sorted(java.util.Comparator
                .comparing((Map.Entry<String, Hit> item) -> item.getKey().split("\t", 2)[0])
                .thenComparingInt(item -> item.getValue().rank())).toList();
        for (var item : sorted) {
            var key = item.getKey();
            var codes = key.split("\t", 2);
            var type = plan.published().get(key);
            var outcome = type != null ? "SUPPORTED" : insufficient.contains(key) ? "INSUFFICIENT_EVIDENCE" : "UNADJUDICATED";
            table.append(String.join("\t", key, Integer.toString(item.getValue().rank()), outcome,
                    type == null ? "" : type, Endpoint.cell(plan.endpoints().get(codes[0]).english()),
                    Endpoint.cell(plan.endpoints().get(codes[1]).english()))).append('\n');
        }
        var metadata = new LinkedHashMap<String, Object>();
        metadata.put("workbookSha256", plan.workbook());
        metadata.put("packSha256", resourceDigest("data/prepared-catalogue-relations-v1.json"));
        metadata.put("reviewSha256", resourceDigest(CatalogueReleaseCoverage.REVIEW_RESOURCE));
        metadata.put("ranksSha256", resourceDigest(BundledCandidateRanks.DIRECTORY + plan.workbook() + ".tsv"));
        metadata.put("tableSha256", StableIdentityHash.sha256(table.toString()));
        metadata.put("perSource", GUI_PER_SOURCE);
        metadata.put("total", plan.candidates().size());
        metadata.put("supported", supported);
        metadata.put("insufficient", lacking);
        metadata.put("open", plan.candidates().size() - supported - lacking);
        var index = new tools.jackson.databind.ObjectMapper().writeValueAsString(metadata) + "\n";
        var directory = OUTPUT.resolve("candidate-review");
        Files.createDirectories(directory);
        for (var file : Map.of(plan.workbook() + ".tsv", table.toString(), plan.workbook() + ".json", index).entrySet()) {
            var generated = directory.resolve(file.getKey());
            Files.writeString(generated, file.getValue(), StandardCharsets.UTF_8);
            if (!Boolean.getBoolean("catalogue.generateReviewPlans")) {
                assertThat(resourceDigest(CatalogueReleaseCoverage.PLAN_DIRECTORY + file.getKey()))
                        .as("Install reviewed candidate plan from %s", generated)
                        .isEqualTo(StableIdentityHash.sha256(file.getValue()));
            }
        }
    }

    private static String resourceDigest(String resource) throws IOException {
        try (var input = BundledCatalogueCoverageAudit.class.getResourceAsStream("/" + resource)) {
            assertThat(input).as(resource).isNotNull();
            return StableIdentityHash.sha256(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static String rank(Hit hit) {
        return hit == null ? "" : Integer.toString(hit.rank());
    }

    private static Plan plan(boolean bilingual) throws IOException {
        var roots = BundledCatalogueRelationsTest.capture(bilingual);
        var selector = new CatalogueRelationCandidates();
        var candidates = selector.computeLexicalPlan(roots);
        String workbook = roots.getFirst().catalogueProvenance().workbook().sha256();
        var ranked = new LinkedHashMap<String, List<String>>();
        for (var pair : candidates) ranked.computeIfAbsent(pair.sourceCode(), ignored -> new ArrayList<>()).add(pair.targetCode());
        var body = new StringBuilder();
        ranked.forEach((source, targets) -> body.append(source).append('\t').append(String.join("\t", targets)).append('\n'));
        String table = CatalogueRelationCandidates.lexicalInputDigest(roots) + "\t"
                + StableIdentityHash.sha256(body.toString()) + "\n" + body;
        Path generated = OUTPUT.resolve("candidate-ranks").resolve(workbook + ".tsv");
        Files.createDirectories(generated.getParent());
        Files.writeString(generated, table, StandardCharsets.UTF_8);
        if (!Boolean.getBoolean("catalogue.generateRankings")) {
            try (var shipped = BundledCatalogueCoverageAudit.class.getResourceAsStream("/" + BundledCandidateRanks.DIRECTORY + workbook + ".tsv")) {
                assertThat(shipped).as("Install ranks from %s", generated).isNotNull();
                assertThat(new String(shipped.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo(table);
            }
        }
        assertThat(selector.select(roots, Set.of(), GUI_PER_SOURCE)).containsExactlyElementsOf(candidates);
        assertThat(selector.select(roots, Set.of("BP"), GUI_PER_SOURCE)).containsExactlyElementsOf(
                candidates.stream().filter(pair -> pair.sourceCode().startsWith("BP-")).toList());
        if (bilingual) {
            var subset = roots.stream().filter(root -> Set.of("BP", "IP").contains(root.rootCode())).toList();
            var recomputed = selector.computeLexicalPlan(subset);
            assertThat(selector.select(subset, Set.of(), GUI_PER_SOURCE)).containsExactlyElementsOf(recomputed);
            assertThat(recomputed).isNotEmpty().allMatch(pair -> pair.targetCode().startsWith("IP-") || pair.targetCode().startsWith("BP-"));
        }
        var ranks = new HashMap<String, Integer>();
        var hits = new HashMap<String, Hit>();
        for (var pair : candidates) {
            int rank = ranks.merge(pair.sourceCode(), 1, Integer::sum);
            String key = pair.sourceCode() + "\t" + pair.targetCode();
            assertThat(hits.put(key, new Hit(rank, pair.allowedTypes()))).isNull();
        }
        assertThat(ranks).hasSize(1493);
        assertThat(new HashSet<>(ranks.values())).containsExactly(GUI_PER_SOURCE);
        var published = new TreeMap<String, String>();
        var graph = BundledCatalogueRelations.read(roots).orElseThrow();
        for (var hypothesis : graph.hypotheses()) {
            String key = hypothesis.sourceCode() + "\t" + hypothesis.targetCode();
            assertThat(published.put(key, hypothesis.relationType())).isNull();
        }
        var sheets = new HashMap<String, String>();
        for (var root : RelationCatalogue.of(roots).definition().roots()) sheets.put(root.code(), root.sheet());
        var counts = new TreeMap<String, Long>();
        var endpoints = new HashMap<String, Endpoint>();
        for (var node : RelationCatalogue.nodes(roots).values()) {
            if (node.parentCode() == null || node.uuid() == null || node.uuid().isBlank()) continue;
            counts.merge(node.taxonomyRoot(), 1L, Long::sum);
            endpoints.put(node.code(), new Endpoint(sheets.get(node.taxonomyRoot()), node.uuid(), node.nameEn(),
                    node.nameDe(), node.state(), node.descriptionEn()));
        }
        return new Plan(roots.getFirst().catalogueProvenance().workbook().sha256(), counts, endpoints, hits, published);
    }
}
