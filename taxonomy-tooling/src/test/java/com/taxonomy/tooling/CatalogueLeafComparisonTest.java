package com.taxonomy.tooling;

import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;

class CatalogueLeafComparisonTest {
    private static String uuid(int number) {
        return "00000000-0000-4000-8000-%012d".formatted(number);
    }

    private static List<String> row(String code, int number, String title, String parent) {
        return List.of(code, uuid(number), title, "", parent, "", "", "fixture", "", "1", "active", "");
    }

    @Test void mapsRenumberedLeafAndDistinguishesNewAndRelocatedDescendants(@TempDir Path directory) throws Exception {
        Path base = directory.resolve("base.xlsx"), detail = directory.resolve("detail.xlsx");
        CatalogueOverlayProposalGeneratorTest.writeWorkbook(base, List.of(
                row("IP-1", 1, "Original leaf", ""), row("IP-2", 2, "Other existing concept", ""),
                row("IP-3", 3, "Same title", "")));
        CatalogueOverlayProposalGeneratorTest.writeWorkbook(detail, List.of(
                row("IP-101", 1, "Renamed leaf", ""), row("IP-2", 2, "Other existing concept", "IP-101"),
                row("IP-3", 3, "Same title", ""), row("IP-4", 4, "Same title", uuid(1)),
                row("IP-5", 5, "Grandchild", "IP-4"), row("IP-6", 6, "Same title", "")));
        var report = CatalogueLeafComparison.compare(base, detail);
        assertThat(report.get("identityCounts")).isEqualTo(Map.of("MATCHED", 3, "NEW", 3));
        assertThat(report).containsEntry("expandedBaseLeafCount", 1).containsEntry("newDescendantCount", 2);
        var expansions = rows(report, "leafExpansions");
        assertThat(expansions).hasSize(3);
        assertThat(expansions).allSatisfy(entry -> {
            assertThat(child(entry, "baseLeaf")).containsEntry("sourceId", "IP-1").containsEntry("uuid", uuid(1));
            assertThat(child(entry, "deeperAnchor")).containsEntry("sourceId", "IP-101");
        });
        var grandchild = expansions.stream().filter(e -> Integer.valueOf(2).equals(e.get("depthBelowAnchor"))).findFirst().orElseThrow();
        assertThat(child(grandchild, "descendant")).containsEntry("identity", "NEW")
                .containsEntry("parentPath", List.of("IP-101", "IP-4"));
        assertThat(expansions).anyMatch(e -> child(e, "descendant").get("identity").equals("MATCHED"));
    }

    @Test void duplicateIdsCrossRootMovesReusedIdsCyclesAndOrphansCannotSupplyARefinement(@TempDir Path directory) throws Exception {
        Path base = directory.resolve("base.xlsx"), detail = directory.resolve("detail.xlsx");
        CatalogueOverlayProposalGeneratorTest.writeWorkbook(base, List.of(
                row("IP-1", 1, "Leaf", ""), row("IP-2", 2, "Other", ""), row("IP-3", 3, "Reused", "")));
        CatalogueOverlayProposalGeneratorTest.writeWorkbook(detail, List.of(
                row("IP-1", 1, "Leaf", ""), row("CP-2", 2, "Other", ""), row("IP-3", 30, "Reused", "IP-1"),
                row("IP-4", 4, "Duplicate UUID", "IP-1"), row("IP-5", 4, "Duplicate UUID", "IP-1"),
                row("IP-6", 6, "Orphan", "IP-55"), row("IP-7", 7, "Cycle", "IP-8"), row("IP-8", 8, "Cycle", "IP-7"),
                row("IP-9", 9, "Descendant of ambiguous parent", "IP-4"), row("IP-10", 10, "Ambiguous reference", uuid(4))));
        var report = CatalogueLeafComparison.compare(base, detail);
        assertThat(report.get("identityCounts")).isEqualTo(Map.of("MATCHED", 1, "ROOT_CHANGED", 1,
                "SOURCE_ID_REUSED", 1, "AMBIGUOUS_IDENTITY", 2, "NEW", 5));
        assertThat(rows(report, "leafExpansions")).isEmpty();
        assertThat(rows(report, "deeperRows")).extracting(e -> e.get("parentPathStatus"))
                .contains("UNRESOLVED_PARENT", "AMBIGUOUS_PARENT", "CYCLE");
        assertThat(rows(report, "unmappedBaseRows")).extracting(e -> e.get("identity"))
                .containsExactly("ROOT_CHANGED", "SOURCE_ID_REUSED");
    }

    @Test void englishAndBilingualBaselineSevenHaveTheSameSourceNodesAndLeaves() throws Exception {
        var data = CatalogueHierarchyAuditTest.root().resolve("taxonomy-knowledge/src/main/resources/data");
        String name = "C3_Taxonomy_Catalogue_25AUG2025.xlsx";
        var report = CatalogueLeafComparison.compare(data.resolve(name), data.resolve("bilingual").resolve(name));
        assertThat(report.get("identityCounts")).isEqualTo(Map.of("MATCHED", 2564));
        assertThat(report).containsEntry("expandedBaseLeafCount", 0).containsEntry("newDescendantCount", 0);
        assertThat(child(report, "deeper").get("sha256")).isNotEqualTo(child(report, "base").get("sha256"));
        assertThat(rows(report, "unmappedBaseRows")).isEmpty();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> child(Map<String, Object> map, String key) {
        return (Map<String, Object>)map.get(key);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Map<String, Object> map, String key) {
        return (List<Map<String, Object>>)map.get(key);
    }
}
