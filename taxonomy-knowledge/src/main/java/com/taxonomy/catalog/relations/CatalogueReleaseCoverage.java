package com.taxonomy.catalog.relations;

import com.taxonomy.catalog.definition.BundledCatalogue;
import com.taxonomy.catalog.provenance.CatalogueSourceBytes;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/** Small, source-bound summary for the administration view. Only the aggregate counts are retained in memory. */
public record CatalogueReleaseCoverage(int catalogueNodes, int nodesWithSourceReference, int businessProcesses,
        int processesWithSourceReference, int processesWithPublicationEvidence, int publishedRelations,
        int relationsWithPublicationEvidence, int nispMatches, FitSmReview fitSm) {

    public static final String RESOURCE = "data/catalogue-release-coverage-v1.json";
    public static final String REVIEW_RESOURCE = "catalogue-relations/editorial-review.tsv";
    public static final String FITSM_RESOURCE = "data/fitsm-process-inventory-v1.json";
    private static final Optional<CatalogueReleaseCoverage> REPORT = load();

    public record FitSmReview(int processes, int statements, int mappedStatements, int openStatements, int partiallyMappedStatements) { }

    public static Optional<CatalogueReleaseCoverage> forCatalogue(List<RootCatalogueSnapshot> roots) {
        if (REPORT.isEmpty()) return Optional.empty();
        // This verifies the active workbook, applied overlay, relations, definition and actual endpoint evidence.
        return BundledCatalogueRelations.read(roots)
                .filter(graph -> graph.hypotheses().size() == REPORT.get().publishedRelations())
                .flatMap(graph -> REPORT);
    }

    private static Optional<CatalogueReleaseCoverage> load() {
        try (var input = new ClassPathResource(RESOURCE).getInputStream()) {
            var report = new ObjectMapper().readTree(input);
            var pack = new ClassPathResource("data/prepared-catalogue-relations-v1.json");
            String actualDigest = CatalogueSourceBytes.capture(pack::getInputStream).sha256();
            if (report.required("schemaVersion").intValue() != 1
                    || !BundledCatalogue.ORIGINAL_SHA256.equals(report.required("workbookSha256").stringValue())
                    || !actualDigest.equals(report.required("relationsPackSha256").stringValue())) {
                throw new IllegalArgumentException("Release index and installed source editions differ");
            }
            return Optional.of(new CatalogueReleaseCoverage(count(report, "catalogueNodes"),
                    count(report, "nodesWithSourceReference"), count(report, "businessProcesses"),
                    count(report, "processesWithSourceReference"), count(report, "processesWithPublicationEvidence"),
                    count(report, "publishedRelations"), count(report, "relationsWithPublicationEvidence"),
                    count(report.required("crosswalk"), "exactMatches"), readFitSm(actualDigest)));
        } catch (IOException | RuntimeException error) {
            LoggerFactory.getLogger(CatalogueReleaseCoverage.class).warn("Catalogue release index unavailable", error);
            return Optional.empty();
        }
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
