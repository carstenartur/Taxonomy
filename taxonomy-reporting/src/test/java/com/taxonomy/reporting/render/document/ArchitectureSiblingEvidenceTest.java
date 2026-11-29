package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.ArchitectureReport;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.SiblingAssessmentReview;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import com.taxonomy.reporting.api.document.DecisionTreeOverview;
import com.taxonomy.reporting.api.document.SiblingAssessmentReviewSummary;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static com.taxonomy.dto.RequirementNodeAssessment.*;
import static org.assertj.core.api.Assertions.assertThat;

class ArchitectureSiblingEvidenceTest {
    private static final String QUOTE = "  Share the <original> warning.  ";
    private static final String FIRST = "IP-1001";
    private static final String SECOND = "IP-1002";
    private static final List<SiblingAssessmentReview> REVIEWS =
            List.of(new SiblingAssessmentReview("IP", List.of(FIRST, SECOND)));
    private static final List<RequirementNodeAssessment> CLAIMS = List.of(
            new RequirementNodeAssessment(QUOTE, List.of(SubjectKind.INFORMATION), List.of(RequirementKind.FUNCTIONAL),
                    ContributionType.SUPPORTS, EvidenceStatus.SUPPORTED, EvidenceBasis.EXPLICIT, Necessity.REQUIRED,
                    Scope.DELIVERY, "", "The warning is shared.", ""));
    private static final Map<String, List<RequirementNodeAssessment>> ASSESSMENTS = Map.of(FIRST, CLAIMS, SECOND, CLAIMS);

    @ParameterizedTest
    @ValueSource(strings = {"en", "de"})
    void liveAndFrozenWordQualifyTheClaimsInTheirEvidenceSection(String language) throws Exception {
        var renderer = new ArchitectureReportDocxRenderer();
        var live = new ArchitectureReport();
        live.setBusinessText("Requirement: " + QUOTE);
        live.setNodeAssessments(ASSESSMENTS);
        live.setSiblingAssessmentReviews(REVIEWS);
        assertReviewedEvidence(renderer.render(live, language), language);
        assertReviewedEvidence(renderer.render(frozen(language).withSiblingAssessmentReviews(REVIEWS)), language);
    }

    private static void assertReviewedEvidence(byte[] bytes, String language) throws IOException {
        boolean german = language.equals("de");
        var heading = german ? "Anforderungsbeiträge und Beleglage" : "Requirement contributions and evidence";
        var status = german ? "Belegt" : "Supported";
        var summary = SiblingAssessmentReviewSummary.lines(REVIEWS, german);
        assertThat(summary.getFirst()).contains(german ? "„Belegt“" : "“Supported”",
                german ? "Katalogdefinition" : "catalogue definition", german ? "Originalpassage" : "original passage");
        try (var doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            var paragraphs = doc.getParagraphs();
            var text = paragraphs.stream().map(XWPFParagraph::getText).toList();
            var statuses = paragraphs.stream().filter(p -> p.getText().startsWith(status + " · ")).toList();
            assertThat(statuses).hasSize(2).allSatisfy(p ->
                    assertThat(p.getRuns().getFirst().getColor()).isEqualTo("166534"));
            assertThat(text).containsSubsequence(heading, summary.getFirst(),
                    (german ? "Unter IP" : "Under IP") + " · " + FIRST + ", " + SECOND,
                    statuses.getFirst().getText(), QUOTE, statuses.getLast().getText(), QUOTE);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "de"})
    void historicalWordDoesNotInferAReviewFromIdenticalRecordedClaims(String language) throws Exception {
        var renderer = new ArchitectureReportDocxRenderer();
        var live = new ArchitectureReport();
        live.setNodeAssessments(ASSESSMENTS);
        for (var bytes : List.of(renderer.render(live, language), renderer.render(frozen(language)))) {
            try (var doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
                var text = doc.getParagraphs().stream().map(XWPFParagraph::getText).toList();
                assertThat(text).contains(QUOTE).noneMatch(p -> p.contains(FIRST + ", " + SECOND));
                assertThat(text).doesNotContainAnyElementsOf(SiblingAssessmentReviewSummary.lines(REVIEWS, language.equals("de")));
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void summaryListsThreeGroupsAndEightMembersWithExactOmissionCounts(boolean german) {
        var reviews = IntStream.rangeClosed(1, 5).mapToObj(group -> new SiblingAssessmentReview("P" + group,
                IntStream.rangeClosed(1, 9).mapToObj(i -> "C" + group + "-" + i).toList())).toList();
        var lines = SiblingAssessmentReviewSummary.lines(reviews, german);
        assertThat(lines).hasSize(5);
        for (int group = 1; group <= 3; group++) {
            assertThat(lines.get(group)).contains("P" + group, "C" + group + "-8",
                    german ? "weitere Elemente: 1" : "additional elements: 1")
                    .doesNotContain("C" + group + "-9");
        }
        assertThat(String.join("\n", lines)).doesNotContain("P4", "P5", "C4-", "C5-");
        assertThat(lines.getLast()).isEqualTo(german ? "Weitere Gruppen mit Prüfbedarf: 2" : "Additional groups requiring review: 2");
        assertThat(SiblingAssessmentReviewSummary.lines(List.of(), german)).isEmpty();
    }

    private static ArchitectureReportDocument frozen(String language) {
        // Siblings suppressed from the diagram still have recorded individual assessments.
        var graph = ArchitectureFigurePlannerTest.graph(1, false);
        var evidence = new ArchitectureReportDocument.SnapshotEvidence(1L, 2L, 3L, 1,
                "snapshot", "repo", "workspace", "main", "commit", "mock", "model", "taxonomy",
                ArchitectureReportDocument.graphSha256(graph));
        return ArchitectureReportDocuments.from("Report", language, "Requirement: " + QUOTE, "Scope",
                "Recommendation", List.of(), graph, new LayeredDiagramLayoutService().layout(graph),
                DecisionTreeOverview.from(List.of()), evidence).withNodeAssessments(ASSESSMENTS);
    }
}
