package com.taxonomy.tooling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FitSmProcessInventoryTest {
    @Test
    void joinsWrappedBulletsAcrossPagesAndIgnoresEarlierContentsAndLaterActivities() {
        String pages = "PR1 Example (EX) ....... 2\n\f"
                + "PR1 Example (EX)\nPROCESS INPUTS\n ●   first part\nPage 9 Version 3.0.2\n\f"
                + "Part 2: Process activities and implementation\ncontinued on next page\n"
                + " ○ a nested detail\n ACTIVITIES: ONGOING PROCESS EXECUTION\n ● not a process input\n"
                + "PROCESS OUTPUTS\n ●  formal record\nPROCESS CHART\nPage 10 Version 3.0.2\n";
        var parsed = FitSmProcessInventory.parse(pages);
        assertThat(parsed).hasSize(2);
        var input = parsed.getFirst();
        assertThat(input.id()).isEqualTo("PR1-INPUT-01");
        assertThat(input.sourceText()).isEqualTo("first part continued on next page ○ a nested detail");
        assertThat(input.firstPage()).isEqualTo(9);
        assertThat(input.lastPage()).isEqualTo(10);
        assertThat(parsed.getLast().sourceText()).isEqualTo("formal record");
    }

    @Test
    void onlyAnExplicitDirectionAndMatchingPublicationCanResolveAnItem() {
        var items = new ArrayList<FitSmProcessInventory.Statement>();
        var ledger = new ArrayList<>(List.of("statement\ttextSha256\tlabelDe\trelationSource\trelationTarget"));
        for (int i = 1; i <= 14; i++) {
            for (String direction : List.of("INPUT", "OUTPUT")) {
                String process = "PR" + i;
                var item = new FitSmProcessInventory.Statement(process + "-" + direction + "-01", process, "Process",
                        direction, i, i, "example");
                items.add(item);
                String pair = i == 7 && direction.equals("INPUT") ? "BP-1246\tIP-1472" : "-\t-";
                ledger.add(item.id() + "\t" + item.digest() + "\tBeleg\t" + pair);
            }
        }
        var docs = List.of(Map.of("id", FitSmProcessInventory.DOCUMENT, "sha256", FitSmProcessInventory.PDF_DIGEST));
        var sources = List.of(Map.of("publicationId", FitSmProcessInventory.DOCUMENT));
        var edge = Map.of("sourceCode", "BP-1246", "targetCode", "IP-1472", "relationType", "CONSUMES", "publicationEvidence", sources);
        var prepared = Map.<String, Object>of("publications", docs, "entries", List.of(edge));
        var result = FitSmProcessInventory.assemble(items, prepared, ledger, false);
        assertThat(result).containsEntry("processCount", 14).containsEntry("statementCount", 28)
                .containsEntry("mappedStatementCount", 1).containsEntry("openStatementCount", 27);
        assertThat(FlatJson.pretty(result)).doesNotContain("sourceText");
        assertThat(FlatJson.pretty(FitSmProcessInventory.assemble(items, prepared, ledger, true))).contains("sourceText");
        var detailed = new ArrayList<String>();
        detailed.add(ledger.getFirst() + "\tcoverage\treasonDe\treasonEn");
        for (String line : ledger.subList(1, ledger.size())) {
            detailed.add(line + (line.endsWith("-") ? "\tUNMAPPED" : "\tPARTIAL") + "\tTeil geprüft\tReviewed scope");
        }
        var scoped = FitSmProcessInventory.assemble(items, prepared, detailed, false);
        assertThat(scoped).containsEntry("partiallyMappedStatementCount", 1);
        assertThat(FlatJson.pretty(scoped)).contains("Reviewed scope", "Teil geprüft");
        detailed.set(1, detailed.get(1).replace("UNMAPPED", "FULL"));
        assertThatThrownBy(() -> FitSmProcessInventory.assemble(items, prepared, detailed, false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Invalid FitSM coverage");
        var wrongDirection = new ArrayList<>(ledger);
        wrongDirection.set(14, wrongDirection.get(14).replace("-\t-", "BP-1246\tIP-1472"));
        assertThatThrownBy(() -> FitSmProcessInventory.assemble(items, prepared, wrongDirection, false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("reversed mapping");
        var changed = new ArrayList<>(ledger);
        changed.set(1, changed.get(1).replace(items.getFirst().digest(), "a".repeat(64)));
        assertThatThrownBy(() -> FitSmProcessInventory.assemble(items, prepared, changed, false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("changed FitSM statement");
        assertThatThrownBy(() -> FitSmProcessInventory.assemble(items.subList(1, items.size()), prepared, ledger, false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Missing FitSM");
    }
}
