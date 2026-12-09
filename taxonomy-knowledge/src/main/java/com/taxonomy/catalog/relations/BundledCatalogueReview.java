package com.taxonomy.catalog.relations;

import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore.DirectedPair;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot.Node;
import com.taxonomy.identity.StableIdentityHash;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Prior editorial decisions about the two workbook texts. Used only when creating an optional local work list. */
record BundledCatalogueReview(String digest, Set<DirectedPair> insufficient) {
    private static final String HEADER = "cohort\tsourceCode\ttargetCode\toutcome\trelationType\tsourceField\tsourceQuote\ttargetField\ttargetQuote\treasonEn";

    static Optional<BundledCatalogueReview> read(Map<String, Node> nodes) {
        try (var input = BundledCatalogueReview.class.getResourceAsStream("/" + CatalogueReleaseCoverage.REVIEW_RESOURCE)) {
            if (input == null) return Optional.empty();
            var text = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            var lines = text.lines().iterator();
            if (!lines.hasNext() || !HEADER.equals(lines.next())) throw new IllegalArgumentException("Invalid editorial review header");
            var decisions = new HashSet<DirectedPair>();
            while (lines.hasNext()) {
                var cells = lines.next().split("\t", -1);
                if (cells.length != 10) throw new IllegalArgumentException("Invalid editorial review columns");
                if ("SUPPORTED".equals(cells[3])) continue;
                if (!"INSUFFICIENT_EVIDENCE".equals(cells[3]) || !cells[4].isEmpty() || cells[9].isBlank()
                        || !contains(nodes.get(cells[1]), cells[5], cells[6])
                        || !contains(nodes.get(cells[2]), cells[7], cells[8])
                        || !decisions.add(new DirectedPair(cells[1], cells[2]))) {
                    throw new IllegalArgumentException("Incompatible editorial review for " + cells[1] + " to " + cells[2]);
                }
            }
            return Optional.of(new BundledCatalogueReview(StableIdentityHash.sha256(text), Set.copyOf(decisions)));
        } catch (IOException | IllegalArgumentException error) {
            LoggerFactory.getLogger(BundledCatalogueReview.class).warn("Editorial reviews unavailable for this catalogue", error);
            return Optional.empty();
        }
    }

    private static boolean contains(Node node, String field, String quote) {
        if (node == null || quote.isBlank()) return false;
        String value = switch (field) {
            case "nameEn" -> node.nameEn();
            case "descriptionEn" -> node.descriptionEn();
            default -> null;
        };
        return value != null && value.contains(quote);
    }
}
