package com.taxonomy.catalog.snapshot;

import com.taxonomy.dto.CatalogueAnalysisPreview.Association;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.CatalogueAnalysisPreview.Ranking;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CatalogueReviewHintsTest {
    private static final Ranking EMPTY = new Ranking("CATALOGUE_LEXICAL", List.of(), List.of());
    private static CataloguePreviewIndex index;

    @BeforeAll static void catalogue() throws Exception {
        index = new CataloguePreviewIndex(CatalogueVocabularyBenchmark.snapshots());
    }

    @Test void reviewLeadsAreNeitherSourceEvidenceNorScoredLiveHits() {
        for (String text : List.of("Die Buchausleihe nutzt ein Online-Terminal.",
                "Visitors submit their application from an online terminal.")) {
            var ranking = index.forReview(EMPTY, text, Set.of("CO"), 16);
            assertThat(ranking.nodes()).filteredOn(Node::architectureCandidate).singleElement().satisfies(node -> {
                assertThat(node.code()).isEqualTo("CO-1038");
                assertThat(node.score()).isNull();
                assertThat(node.retrievalProvenance()).isEqualTo("REVIEW_HINT");
            });
            assertThat(index.sourceReviewCandidates(text, List.of("CO-1038"))).isEmpty();
            assertThat(index.forReview(EMPTY, text, Set.of("UA"), 16)).isSameAs(EMPTY);
            assertThat(ranking.relationships()).isEmpty();
            assertThat(ranking.preparedFocus()).isNull();
        }
    }

    @Test void noHintsFromExcludedTentativeOrDisconnectedPhrases() {
        for (String text : List.of("Kein Online-Terminal.", "An online terminal is optional.",
                "Ist ein Online-Terminal sinnvoll?", "Sign in. Via browser.", "Login without web access.",
                "Zugriff einschränken. Keine Datensicherheit.",
                "Das Online-Terminal ist nötig. Kein IP-Netzzugang.")) {
            assertThat(index.forReview(EMPTY, text, Set.of("CO", "CP"), 16)).as(text).isSameAs(EMPTY);
        }
    }

    @Test void aManualProcessKeepsItsOwnExclusionsWhenTechnologyIsRuledOut() {
        var text = "Lohnabrechnung per Post. Kein Vergütungsmanagement. Es wird kein IT-System eingesetzt.";
        assertThat(index.forReview(EMPTY, text, Set.of("BP"), 16)).isSameAs(EMPTY);
        var independent = "Lohnabrechnung per Post. Es wird kein IT-System eingesetzt.";
        assertThat(index.forReview(EMPTY, independent, Set.of("BP"), 16).nodes())
                .filteredOn(Node::architectureCandidate).extracting(Node::code).containsExactly("BP-1680");
    }

    @Test void alternativesAreBoundedPerRootAndDoNotDisplaceTheLeaderOrItsEvidence() {
        var direct = List.of(candidate("CP-1016"), candidate("CP-1023"), candidate("CP-1091"), candidate("CP-1059"));
        var ranking = new Ranking("CATALOGUE_HYBRID", direct, List.of(new Association("CP-1016", "CP-1059", List.of("scope"))));
        var text = "The web application must restrict access. Repeat the web application test.";
        var result = index.forReview(ranking, text, Set.of("CP"), 4);
        assertThat(result.nodes()).filteredOn(Node::architectureCandidate).extracting(Node::code)
                .containsExactly("CP-1016", "CP-1122", "CP-1023", "CP-1091");
        assertThat(result.associations()).isEmpty();
        assertThat(index.forReview(ranking, text, Set.of("CP"), 4)).isEqualTo(result);
        assertThat(index.forReview(ranking, text, Set.of("CP"), 3)).isSameAs(ranking);
        assertThat(ranking.nodes()).isEqualTo(direct);
    }

    @Test void aLeadAlreadyInTheRankingRetainsItsRealScoreAndOtherRootsKeepTheirOrder() {
        var existing = candidate("CP-1122");
        var first = candidate("CP-1016");
        var other = List.of(candidate("CR-1036"), candidate("CR-1006"));
        var ranking = new Ranking("CATALOGUE_HYBRID", List.of(first, other.getFirst(), candidate("CP-1059"),
                other.getLast(), existing), List.of());
        var result = index.forReview(ranking, "Web application with central login.", Set.of("CP", "CR"), 4);
        var selected = result.nodes().stream().filter(Node::architectureCandidate).toList();
        assertThat(selected).containsExactly(first, other.getFirst(), existing, other.getLast(), candidate("CP-1059"));
    }

    @Test void aProcessCanBeReviewedWithoutClassifyingItAsTheNamedService() {
        var text = "Die Personalabrechnung verarbeitet Personalstammdaten.";
        assertThat(index.forReview(EMPTY, text, Set.of("BP"), 16).nodes())
                .filteredOn(Node::architectureCandidate).extracting(Node::code)
                .containsExactlyInAnyOrder("BP-1500", "BP-1680");
        assertThat(index.sourceReviewCandidates(text, List.of("BP-1500", "BP-1680", "IP-2051", "CR-1036")))
                .containsExactly("IP-2051", "CR-1036");
    }

    private static Node candidate(String code) {
        var n = index.node(code);
        return new Node(code, n.parentCode(), n.taxonomyRoot(), n.nameEn(), n.nameDe(), 1d, n.analysisRole(), true, n.sortOrder());
    }
}
