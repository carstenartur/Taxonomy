package com.taxonomy.catalog.relations;

import com.taxonomy.catalog.definition.BundledCatalogue;
import com.taxonomy.catalog.provenance.CatalogueSourceBytes;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Small, source-bound summary for the administration view. Only the aggregate counts are retained in memory. */
public record CatalogueReleaseCoverage(int catalogueNodes, int nodesWithSourceReference, int businessProcesses,
        int processesWithSourceReference, int processesWithPublicationEvidence, int publishedRelations,
        int relationsWithPublicationEvidence, int nispMatches, FitSmReview fitSm, StandardPlan standardPlan) {

    public static final String RESOURCE = "data/catalogue-release-coverage-v1.json";
    public static final String REVIEW_RESOURCE = "catalogue-relations/editorial-review.tsv";
    public static final String FITSM_RESOURCE = "data/fitsm-process-inventory-v1.json";
    static final String PLAN_DIRECTORY = "data/candidate-review/";
    private static final Map<String, CatalogueReleaseCoverage> REPORTS = load();

    public record StandardPlan(String workbookSha256, int perSource, int total, int supported, int insufficient, int open) {
        public String resourcePath() { return PLAN_DIRECTORY + workbookSha256 + ".tsv"; }
    }

    public record FitSmReview(int processes, int statements, int mappedStatements, int openStatements, int partiallyMappedStatements) { }

    public static Optional<CatalogueReleaseCoverage> forCatalogue(List<RootCatalogueSnapshot> roots) {
        if (roots.isEmpty()) return Optional.empty();
        var workbook = roots.getFirst().catalogueProvenance().workbook();
        if (workbook.use() != Use.APPLIED || workbook.sha256() == null) return Optional.empty();
        var report = REPORTS.get(workbook.sha256());
        if (report == null) return Optional.empty();
        // This verifies the active workbook, applied overlay, relations, definition and actual endpoint evidence.
        return BundledCatalogueRelations.read(roots)
                .filter(graph -> graph.hypotheses().size() == report.publishedRelations())
                .map(graph -> report);
    }

    private static Map<String, CatalogueReleaseCoverage> load() {
        try (var input = new ClassPathResource(RESOURCE).getInputStream()) {
            var report = new ObjectMapper().readTree(input);
            var pack = new ClassPathResource("data/prepared-catalogue-relations-v1.json");
            var packBytes = CatalogueSourceBytes.capture(pack::getInputStream);
            String actualDigest = packBytes.sha256();
            if (report.required("schemaVersion").intValue() != 1
                    || !BundledCatalogue.ORIGINAL_SHA256.equals(report.required("workbookSha256").stringValue())
                    || !actualDigest.equals(report.required("relationsPackSha256").stringValue())) {
                throw new IllegalArgumentException("Release index and installed source editions differ");
            }
            var summaries = new HashMap<String, CatalogueReleaseCoverage>();
            var fitSm = readFitSm(actualDigest);
            try (var packInput = packBytes.openStream()) {
                for (var edition : new ObjectMapper().readTree(packInput).required("workbookSha256")) {
                    String digest = edition.stringValue();
                    if (!digest.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid workbook digest");
                    summaries.put(digest, new CatalogueReleaseCoverage(count(report, "catalogueNodes"),
                            count(report, "nodesWithSourceReference"), count(report, "businessProcesses"),
                            count(report, "processesWithSourceReference"), count(report, "processesWithPublicationEvidence"),
                            count(report, "publishedRelations"), count(report, "relationsWithPublicationEvidence"),
                            count(report.required("crosswalk"), "exactMatches"), fitSm, readPlan(digest, actualDigest)));
                }
            }
            return Map.copyOf(summaries);
        } catch (IOException | RuntimeException error) {
            LoggerFactory.getLogger(CatalogueReleaseCoverage.class).warn("Catalogue release index unavailable", error);
            return Map.of();
        }
    }

    private static StandardPlan readPlan(String workbook, String packDigest) {
        String prefix = PLAN_DIRECTORY + workbook;
        try (var input = new ClassPathResource(prefix + ".json").getInputStream()) {
            var data = new ObjectMapper().readTree(input);
            if (!workbook.equals(data.required("workbookSha256").stringValue())
                    || !packDigest.equals(data.required("packSha256").stringValue())
                    || !digest(REVIEW_RESOURCE).equals(data.required("reviewSha256").stringValue())
                    || !digest(BundledCandidateRanks.DIRECTORY + workbook + ".tsv").equals(data.required("ranksSha256").stringValue())
                    || !digest(prefix + ".tsv").equals(data.required("tableSha256").stringValue())) {
                throw new IllegalArgumentException("Standard candidate plan and installed resources differ");
            }
            var plan = new StandardPlan(workbook, count(data, "perSource"), count(data, "total"),
                    count(data, "supported"), count(data, "insufficient"), count(data, "open"));
            if (plan.perSource() != BundledCandidateRanks.PER_SOURCE || plan.total() <= 0
                    || (long) plan.supported() + plan.insufficient() + plan.open() != plan.total()) {
                throw new IllegalArgumentException("Inconsistent standard candidate totals");
            }
            return plan;
        } catch (IOException | RuntimeException error) {
            LoggerFactory.getLogger(CatalogueReleaseCoverage.class).warn("Standard plan unavailable for {}", workbook, error);
            return null;
        }
    }

    private static String digest(String resource) throws IOException {
        return CatalogueSourceBytes.capture(new ClassPathResource(resource)::getInputStream).sha256();
    }

    private static FitSmReview readFitSm(String packDigest) {
        try (var input = new ClassPathResource(FITSM_RESOURCE).getInputStream()) {
            var review = new ObjectMapper().readTree(input);
            if (!"fitsm-process-inventory-v1".equals(review.required("schema").stringValue())
                    || !packDigest.equals(review.required("preparedRelationsSha256").stringValue())) {
                throw new IllegalArgumentException("FitSM inventory belongs to a different edition");
            }
            var summary = new FitSmReview(count(review, "processCount"), count(review, "statementCount"),
                    count(review, "mappedStatementCount"), count(review, "openStatementCount"),
                    review.has("partiallyMappedStatementCount") ? count(review, "partiallyMappedStatementCount") : 0);
            if (summary.mappedStatements() + summary.openStatements() != summary.statements()
                    || summary.partiallyMappedStatements() > summary.mappedStatements()) {
                throw new IllegalArgumentException("Inconsistent FitSM review totals");
            }
            return summary;
        } catch (IOException | RuntimeException error) {
            LoggerFactory.getLogger(CatalogueReleaseCoverage.class).warn("FitSM release inventory unavailable", error);
            return null;
        }
    }

    private static int count(JsonNode report, String field) {
        var value = report.required(field);
        if (!value.isInt() || value.intValue() < 0) throw new IllegalArgumentException("Invalid count: " + field);
        return value.intValue();
    }
}
