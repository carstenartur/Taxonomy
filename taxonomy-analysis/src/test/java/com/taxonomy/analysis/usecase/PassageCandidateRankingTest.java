package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.CatalogueAnalysisPreview.Ranking;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class PassageCandidateRankingTest {
    @Test void aRarePassageReceivesRoomBesideTheWholeRequirementLeaders() {
        String text = "A common service. A rare obligation.";
        Ranking whole = ranking("UA", "common-a", "common-b", "common-c", "common-d");
        Ranking rare = ranking("UA", "rare", "common-d");
        var responses = Map.of(text, whole, "A common service.", whole, " A rare obligation.", rare);
        var calls = new ArrayList<String>();
        var result = PassageCandidateRanking.capture(text, Set.of("UA"), 4, query -> {
            calls.add(query);
            return responses.get(query);
        });
        assertThat(candidates(result.ranking())).containsExactly("common-a", "common-b", "rare", "common-c");
        assertThat(calls).containsExactly(text, "A common service.", " A rare obligation.");
        assertThat(result.queries()).hasSize(2);
        assertThat(result.totalPassages()).isEqualTo(2);
    }

    @Test void rootBudgetsAndCatalogueAncestorsSurviveBalancedSelection() {
        String text = "The process requires a service. Its record must be available.";
        var nodes = new ArrayList<Node>();
        nodes.add(root("UA")); nodes.add(root("IP")); nodes.add(root("BP"));
        nodes.add(node("ua-parent", "UA", "UA", false));
        nodes.add(node("ua-a", "ua-parent", "UA", true));
        nodes.add(node("ip-a", "IP", "IP", true));
        nodes.add(node("foreign", "BP", "BP", true));
        Ranking whole = new Ranking("CATALOGUE_LEXICAL", List.copyOf(nodes), List.of());
        var result = PassageCandidateRanking.capture(text, Set.of("UA", "IP"), 1, ignored -> whole);
        assertThat(candidates(result.ranking())).containsExactly("ip-a", "ua-a");
        assertThat(result.ranking().nodes()).extracting(Node::code)
                .contains("UA", "IP", "ua-parent").doesNotContain("BP", "foreign");
        assertThat(result.ranking().nodes().stream().filter(n -> !n.architectureCandidate()))
                .allSatisfy(n -> assertThat(n.score()).isNull());
    }

    @Test void queryWorkIsBoundedAndIncludesTheEndOfALongRequirement() {
        String text = IntStream.range(0, 40).mapToObj(i -> "Clause " + i + ".").collect(java.util.stream.Collectors.joining(" "));
        var calls = new ArrayList<String>();
        var result = PassageCandidateRanking.capture(text, Set.of("UA"), 4, query -> {
            calls.add(query);
            return ranking("UA", "entry");
        });
        assertThat(calls).hasSize(17).contains(text, "Clause 0.", " Clause 39.");
        assertThat(result.queries()).hasSize(16);
        assertThat(result.totalPassages()).isEqualTo(40);
        assertThat(result.queries()).allSatisfy(q -> assertThat(q.span().matches(text)).isTrue());
        assertThat(candidates(result.ranking())).containsExactly("entry");
    }

    @Test void onePassageDoesNotDuplicateTheWholeSourceQuery() {
        String text = "One requirement.";
        var calls = new ArrayList<String>();
        var result = PassageCandidateRanking.capture(text, Set.of("UA"), 4, query -> {
            calls.add(query);
            return ranking("UA", "entry");
        });
        assertThat(calls).containsExactly(text);
        assertThat(result.totalPassages()).isEqualTo(1);
        assertThat(candidates(result.ranking())).containsExactly("entry");
    }

    @Test void limitedCandidateSlotsStillReachTheFirstAndLastDistinctPassage() {
        String text = IntStream.range(0, 16).mapToObj(i -> "Clause " + i + ".").collect(java.util.stream.Collectors.joining(" "));
        Ranking whole = ranking("UA", "leader-a", "leader-b", "leader-c", "leader-d");
        var queries = new java.util.LinkedHashMap<String, Ranking>();
        queries.put(text, whole);
        var passages = com.taxonomy.reformulation.Statement.SourceSpan.passages(text);
        for (int i = 0; i < passages.size(); i++) queries.put(passages.get(i).exactText(), ranking("UA", "passage-" + i));
        var result = PassageCandidateRanking.capture(text, Set.of("UA"), 16, queries::get);
        assertThat(candidates(result.ranking())).hasSize(16)
                .contains("leader-a", "leader-b", "leader-c", "leader-d", "passage-0", "passage-15");
        assertThat(candidates(result.ranking()).subList(0, 8)).as("A smaller source batch still reaches both ends")
                .contains("passage-0", "passage-15");
        var selectedPositions = candidates(result.ranking()).stream().filter(code -> code.startsWith("passage-"))
                .mapToInt(code -> Integer.parseInt(code.substring("passage-".length()))).sorted().toArray();
        for (int i = 1; i < selectedPositions.length; i++)
            assertThat(selectedPositions[i] - selectedPositions[i - 1]).as("No long block of admitted queries is starved").isLessThanOrEqualTo(2);
        assertThat(result.queries()).hasSize(16);
    }

    @Test void firstReviewIncludesAFirstChoiceSharedByDistinctClauses() {
        String source = "Requests enter a queue. A cancellation releases capacity. The next allocation uses that capacity.";
        Ranking whole = ranking("BP", "first", "second", "third", "fourth");
        var result = PassageCandidateRanking.capture(source, Set.of("BP"), 16, query -> {
            if (query.equals(source) || query.startsWith("Requests")) return whole;
            return ranking("BP", "capacity", "second");
        });

        assertThat(candidates(result.ranking())).containsExactly("first", "capacity", "second", "third", "fourth");
        assertThat(result.queries()).hasSize(3);
    }

    @Test void repeatedTextDoesNotCastIndependentVotes() {
        String source = "Same duty. Same duty. Same duty.";
        Ranking whole = ranking("BP", "first", "second", "third", "fourth");
        var result = PassageCandidateRanking.capture(source, Set.of("BP"), 16,
                query -> query.equals(source) ? whole : ranking("BP", "repeated"));
        assertThat(candidates(result.ranking())).containsExactly("first", "second", "third", "fourth", "repeated");
    }

    @Test void rootsShareAnEarlySourceCohortWithoutExceedingTheirOwnBudgets() {
        var nodes = new ArrayList<Node>();
        for (String root : List.of("UA", "IP")) {
            nodes.add(root(root));
            for (int i = 0; i < 16; i++) nodes.add(node(root + "-" + i, root, root, true));
        }
        var result = PassageCandidateRanking.capture("One requirement.", Set.of("UA", "IP"), 16,
                ignored -> new Ranking("CATALOGUE_LEXICAL", nodes, List.of()));
        var early = result.ranking().nodes().stream().filter(Node::architectureCandidate).limit(8).toList();
        assertThat(early).filteredOn(node -> node.taxonomyRoot().equals("UA")).hasSize(4);
        assertThat(early).filteredOn(node -> node.taxonomyRoot().equals("IP")).hasSize(4);
    }

    @Test void aGlobalCapDoesNotExcludeTheLastCustomCatalogueRoots() {
        var nodes = new ArrayList<Node>(); var roots = new java.util.TreeSet<String>();
        for (int r = 0; r < 40; r++) {
            String root = "R" + r; roots.add(root); nodes.add(root(root));
            for (int i = 0; i < 16; i++) nodes.add(node(root + "-" + i, root, root, true));
        }
        var result = PassageCandidateRanking.capture("One requirement.", roots, 16,
                ignored -> new Ranking("CATALOGUE_LEXICAL", nodes, List.of()));
        var selected = result.ranking().nodes().stream().filter(Node::architectureCandidate).toList();
        assertThat(selected).hasSize(com.taxonomy.dto.CandidateCohort.MAX_CANDIDATES);
        assertThat(selected.stream().limit(40).map(Node::taxonomyRoot)).containsExactlyInAnyOrderElementsOf(roots);
        var counts = selected.stream().collect(java.util.stream.Collectors.groupingBy(Node::taxonomyRoot,
                java.util.stream.Collectors.counting()));
        assertThat(counts).hasSize(40);
        assertThat(counts.values()).allMatch(count -> count >= 12 && count <= 13);
    }

    @Test void aPreparedCounterpartSharesTheFirstCohortWithADenseDirectRoot() {
        var nodes = new ArrayList<Node>();
        for (int i = 0; i < 16; i++) nodes.add(node("process-" + i, "BP", "BP", true));
        nodes.add(new Node("record", "IP", "IP", "Record", "Record", null, "SUBSTANTIVE", true, 1, "PREPARED_RELATION"));
        var ordered = com.taxonomy.dto.CatalogueAnalysisPreview.Ranking.fairCandidates(nodes);
        assertThat(ordered.subList(0, 2)).extracting(Node::code).containsExactly("process-0", "record");
        assertThat(ordered.stream().filter(node -> node.taxonomyRoot().equals("BP")).map(Node::code))
                .containsExactlyElementsOf(nodes.subList(0, 16).stream().map(Node::code).toList());
    }

    @Test void wholeRequirementScoresOrderRootTurnsWithoutReplacingTheirPassageCandidates() {
        var nodes = List.of(node("IP-first", "IP", "IP", true), node("UA-passage", "UA", "UA", true),
                node("BP-first", "BP", "BP", true), node("UA-second", "UA", "UA", true),
                node("CR-prepared", "CR", "CR", true));
        var whole = new Ranking("CATALOGUE_LEXICAL", List.of(
                new Node("UA-second", "UA", "UA", "UA", "UA", 9d, "SUBSTANTIVE", true, 1),
                nodes.get(0), nodes.get(2)), List.of());

        assertThat(Ranking.fairCandidates(nodes, whole)).extracting(Node::code)
                .containsExactly("UA-passage", "BP-first", "IP-first", "CR-prepared", "UA-second");
        assertThat(Ranking.fairCandidates(nodes)).extracting(Node::code)
                .containsExactly("BP-first", "CR-prepared", "IP-first", "UA-passage", "UA-second");
    }

    @Test void repeatedPassagesReuseOnlyLocalRetrievalAndKeepEverySourceOccurrence() {
        String text = "Same requirement. Same requirement. Same requirement.";
        var calls = new ArrayList<String>();
        var result = PassageCandidateRanking.capture(text, Set.of("UA"), 4, query -> {
            calls.add(query);
            return ranking("UA", "entry");
        });
        assertThat(result.queries()).hasSize(3);
        assertThat(calls).hasSize(3);
        assertThat(result.queries().getFirst().span().start()).isZero();
        assertThat(result.queries().getLast().span().start()).isPositive();
        assertThat(result.queries()).allSatisfy(q -> assertThat(q.span().matches(text)).isTrue());
        assertThat(candidates(result.ranking())).doesNotHaveDuplicates();
    }

    @Test void narrowCuesSurviveTheCutWhileUncorroboratedAlternativesStayEligible() {
        String text = "Receive stock. Inspect stock. Record damage. Return stock.";
        Ranking whole = ranking("IP", "inventory", "transfer", "storage", "balance");
        var result = PassageCandidateRanking.capture(text, Set.of("IP"), 4, query -> query.equals(text)
                        ? whole : ranking("IP", query.strip(), "inventory", "transfer", "defect-record"),
                (passage, codes) -> passage.contains("damage") ? List.of("defect-record") : List.of());
        assertThat(candidates(result.ranking())).hasSize(4)
                .contains("inventory", "defect-record", "Receive stock.", "Return stock.");
        assertThat(result.queries().get(2).corroborated()).containsExactly("defect-record");
        assertThat(result.queries().getFirst().corroborated()).isEmpty();
    }

    private static List<String> candidates(Ranking value) {
        return value.nodes().stream().filter(Node::architectureCandidate).map(Node::code).toList();
    }
    private static Ranking ranking(String root, String... ids) {
        var nodes = new ArrayList<Node>(); nodes.add(root(root));
        for (String id : ids) nodes.add(node(id, root, root, true));
        return new Ranking("CATALOGUE_LEXICAL", List.copyOf(nodes), List.of());
    }
    private static Node root(String root) { return node(root, null, root, false); }
    private static Node node(String code, String parent, String root, boolean candidate) {
        return new Node(code, parent, root, code, code, candidate ? 1d : null,
                candidate ? "SUBSTANTIVE" : "GROUPING", candidate, 1);
    }
}
