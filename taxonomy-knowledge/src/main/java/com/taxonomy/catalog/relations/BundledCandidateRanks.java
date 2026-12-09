package com.taxonomy.catalog.relations;

import com.taxonomy.identity.StableIdentityHash;
import org.apache.lucene.util.Version;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Ranked target codes for both standard workbooks. A missing or mismatched release falls back to Lucene. */
final class BundledCandidateRanks {
    static final int PER_SOURCE = 6;
    static final String DIRECTORY = "data/candidate-ranks/";
    private BundledCandidateRanks() { }

    static String inputDigest(String definition, Map<String, CatalogueRelationCandidates.Entry> records) {
        // Only ranking inputs contribute. Pair identities still use every retained endpoint field.
        var inputs = records.values().stream().map(entry -> RelationCatalogue.hash(entry.node().code(),
                entry.node().taxonomyRoot(), entry.node().uuid(), entry.content(), entry.context())).toList();
        return RelationCatalogue.hash(CatalogueRelationCandidates.VERSION, Version.LATEST.toString(), PER_SOURCE, definition, inputs);
    }

    static Optional<Map<String, List<String>>> read(String workbook, String definition,
                                                     Map<String, CatalogueRelationCandidates.Entry> records,
                                                     Map<String, Map<String, List<String>>> domains) {
        if (workbook == null || !workbook.matches("[a-f0-9]{64}")) return Optional.empty();
        try (var input = BundledCandidateRanks.class.getResourceAsStream("/" + DIRECTORY + workbook + ".tsv")) {
            if (input == null) return Optional.empty();
            String text = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            int headerEnd = text.indexOf('\n');
            if (headerEnd < 0) return Optional.empty();
            String body = text.substring(headerEnd + 1);
            String expected = inputDigest(definition, records) + "\t" + StableIdentityHash.sha256(body);
            if (!expected.equals(text.substring(0, headerEnd))) return Optional.empty();
            var result = new HashMap<String, List<String>>();
            for (String line : body.lines().toList()) {
                var codes = List.of(line.split("\t", -1));
                if (codes.size() != PER_SOURCE + 1 || new HashSet<>(codes).size() != codes.size()
                        || !records.keySet().containsAll(codes)
                        || result.putIfAbsent(codes.getFirst(), codes.subList(1, codes.size())) != null) {
                    throw new IllegalArgumentException("Invalid ranked target codes");
                }
            }
            for (var entry : records.values()) {
                var admissible = domains.get(entry.node().taxonomyRoot());
                var targets = result.get(entry.node().code());
                if (admissible.isEmpty() ? targets != null : targets == null
                        || targets.stream().anyMatch(code -> !admissible.containsKey(records.get(code).node().taxonomyRoot()))) {
                    throw new IllegalArgumentException("Invalid directed domains or incomplete ranked cohort");
                }
            }
            return Optional.of(result);
        } catch (IOException | IllegalArgumentException error) {
            LoggerFactory.getLogger(BundledCandidateRanks.class).warn("Cannot use prepared lexical ranks for {}", workbook, error);
            return Optional.empty();
        }
    }
}
