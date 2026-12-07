package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.dto.RequirementEvidenceRegister.*;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WordWitnessInventoryTest {
    @Test
    void sharesOnlyIdenticalTextAndKeepsEachWitnessEndpointAttributionAndReference() throws Exception {
        String reason = "The published source explicitly assigns this responsibility to the receiving authority.";
        String quote = "Residents can review the published warning and its source before choosing a notification channel.";
        var origin = new Location(Attribution.REPEATED, null, null, null);
        var foreign = new Location(Attribution.OTHER_SOURCE, null, null, null);
        var witnesses = List.of(
                relation("A", "B", Direction.OUTGOING, quote, origin, reason),
                relation("B", "A", Direction.INCOMING, quote, origin, reason),
                relation("C", "A", Direction.INCOMING, quote, foreign, reason + " Additional qualifier."));
        var register = new RequirementEvidenceRegister(1, "0".repeat(64), List.of(), witnesses, "");
        try (var doc = new XWPFDocument()) {
            var writer = new WordDocumentWriter(doc, new DecisionReportLabels("en"));
            var texts = new WordEvidenceTexts();
            texts.detail(writer, "Rationale: " + reason);
            RequirementEvidenceSection.inventoryWord(writer, register, false, texts);
            var paragraphs = doc.getParagraphs().stream().map(XWPFParagraph::getText).toList();
            assertThat(paragraphs).anyMatch(p -> p.contains("Repeated quote"))
                    .anyMatch(p -> p.contains("Different source revision"))
                    .anyMatch(p -> p.contains("#1 A Outgoing SUPPORTS B / #2 B Incoming SUPPORTS A"))
                    .anyMatch(p -> p.contains("#3 C Incoming SUPPORTS A") && p.contains(reason + " Additional qualifier."));
            assertThat(paragraphs.stream().filter(p -> p.contains(quote))).hasSize(2);
            assertThat(paragraphs.getFirst()).contains(reason + " [T1]");
            var links = doc.getParagraphs().stream().flatMap(p -> p.getCTP().getHyperlinkList().stream())
                    .map(link -> link.getAnchor()).toList();
            var anchors = doc.getParagraphs().stream().flatMap(p -> p.getCTP().getBookmarkStartList().stream())
                    .map(anchor -> anchor.getName()).toList();
            assertThat(links).containsExactly("evidence_text_T1");
            assertThat(anchors).containsExactlyInAnyOrderElementsOf(links);
        }
    }

    @Test void largeFindingsKeepEachOrdinalSubjectAndCounterpartInShortParagraphs() throws Exception {
        var location = new Location(Attribution.NO_QUOTE, null, null, null);
        var witnesses = java.util.stream.IntStream.rangeClosed(1, 17)
                .mapToObj(i -> new Witness(Kind.OPEN_RELATION, "A", List.of("B-" + i), "SUPPORTS", Direction.OUTGOING,
                        "", location, State.UNRESOLVED, null, null, "", "", "", null, List.of()))
                .toList();
        var register = new RequirementEvidenceRegister(1, "0".repeat(64), List.of(), witnesses, "");
        try (var doc = new XWPFDocument()) {
            RequirementEvidenceSection.inventoryWord(new WordDocumentWriter(doc, new DecisionReportLabels("de")),
                    register, true, new WordEvidenceTexts());
            var paragraphs = doc.getParagraphs().stream().map(XWPFParagraph::getText).toList();
            assertThat(paragraphs).contains("17 Belege im Register");
            var entries = paragraphs.stream().filter(p -> p.startsWith("#")).toList();
            assertThat(entries).hasSize(5).allMatch(p -> p.chars().filter(c -> c == '#').count() <= 4);
            assertThat(entries.stream().flatMap(p -> java.util.Arrays.stream(p.split("   ·   "))).toList())
                    .containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, 17)
                            .mapToObj(i -> "#" + i + " A B-" + i).toList());
        }
    }

    @Test
    void largeFindingsPreserveOriginalOrdinalsAcrossSubjectsAndDirections() throws Exception {
        var location = new Location(Attribution.NO_QUOTE, null, null, null);
        var witnesses = java.util.stream.IntStream.rangeClosed(1, 6)
                .mapToObj(i -> new Witness(Kind.OPEN_RELATION, i % 2 == 0 ? "C" : "A",
                        i == 6 ? List.<String>of() : List.of("B-" + i), "SUPPORTS",
                        i % 3 == 0 ? Direction.INCOMING : Direction.OUTGOING,
                        "", location, State.UNRESOLVED, null, null, "", "", "", null, List.of()))
                .toList();
        var register = new RequirementEvidenceRegister(1, "0".repeat(64), List.of(), witnesses, "");
        try (var doc = new XWPFDocument()) {
            RequirementEvidenceSection.inventoryWord(new WordDocumentWriter(doc, new DecisionReportLabels("en")),
                    register, false, new WordEvidenceTexts());
            var paragraphs = doc.getParagraphs().stream().map(XWPFParagraph::getText).toList();
            assertThat(paragraphs).containsSubsequence(
                    "A Outgoing SUPPORTS", "#1 A B-1   ·   #5 A B-5",
                    "C Outgoing SUPPORTS", "#2 C B-2   ·   #4 C B-4",
                    "A Incoming SUPPORTS", "#3 A B-3",
                    "C Incoming SUPPORTS", "#6 C");
            assertThat(paragraphs.stream().filter(p -> p.startsWith("#"))
                    .flatMap(p -> java.util.Arrays.stream(p.split("   ·   "))).toList())
                    .containsExactlyInAnyOrder("#1 A B-1", "#2 C B-2", "#3 A B-3", "#4 C B-4", "#5 A B-5", "#6 C");
        }
    }

    private Witness relation(String source, String target, Direction direction, String quote, Location location, String reason) {
        return new Witness(Kind.VERIFIED_RELATION, source, List.of(target), "SUPPORTS", direction,
                quote, location, State.SUPPORTED, "REQUIRED", null, "", reason, "", null, List.of());
    }
}
