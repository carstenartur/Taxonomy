package com.taxonomy.tooling;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;

class CatalogueSourceInventoryTest {
    @Test void pinsEditionAndPreservesSourceTextPhysicalRowsAndCoverage(@TempDir Path directory) throws Exception {
        Path workbook = directory.resolve("catalogue.xlsx");
        var blank = List.of("", "", "", "", "", "", "", "", "", "", "", "");
        CatalogueOverlayProposalGeneratorTest.writeWorkbook(workbook, List.of(
                row("IP-101", "Original\norganisation ", ""), blank,
                row("CR-1", "", "Article 14"), row("BP-2", "Manual", "§ 7"), row("UA-3", "", "")));
        String digest = CatalogueOverlayProposalGenerator.sha256(workbook);
        var result = CatalogueSourceInventory.inventory(workbook, digest);
        assertThat(result).containsEntry("rowCount", 4).containsEntry("workbookSha256", digest)
                .containsEntry("coverage", Map.of("both", 1, "neither", 1, "sourceOnly", 1, "referenceOnly", 1));
        assertThat(result.get("sourceLabelCounts")).isEqualTo(Map.of("Original\norganisation", 1, "Manual", 1));
        assertThat(result.get("referenceLabelCounts")).isEqualTo(Map.of("Article 14", 1, "§ 7", 1));
        @SuppressWarnings("unchecked")
        var rows = (List<Map<String, Object>>) result.get("entries");
        assertThat(rows).extracting(r -> r.get("row")).containsExactly(2, 4, 5, 6);
        assertThat(rows.getFirst()).containsEntry("Source", "Original\norganisation ")
                .containsEntry("sheet", "Information Products").containsEntry("State", "draft")
                .containsEntry("missingFields", List.of("Reference"));
        assertThat(FlatJson.pretty(CatalogueSourceInventory.inventory(workbook, null))).isEqualTo(FlatJson.pretty(result));
        assertThatThrownBy(() -> CatalogueSourceInventory.inventory(workbook, "0".repeat(64)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static List<String> row(String code, String source, String reference) {
        return List.of(code, "00000000-0000-4000-8000-000000000001", "Test", "", "", "", "", source, reference, "", "draft", "");
    }
}
