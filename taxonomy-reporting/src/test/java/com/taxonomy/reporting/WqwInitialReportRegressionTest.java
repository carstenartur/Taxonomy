package com.taxonomy.reporting;

import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.reporting.render.decision.DecisionChapterDiagramRenderer;
import com.taxonomy.reporting.render.decision.DecisionRationaleDocxRenderer;
import com.taxonomy.reporting.render.decision.DecisionRationaleHtmlRenderer;
import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import com.taxonomy.reporting.render.document.ArchitectureFigurePlanner;
import com.taxonomy.reporting.render.document.ArchitectureFigureRenderer;
import com.taxonomy.reporting.render.document.ArchitectureReportDocxRenderer;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WqwInitialReportRegressionTest {
    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void actualCrossingAndDetouredGraphSlicesKeepEveryRelationLabelVisible(int index) throws Exception {
        var graph = WqwInitialReportFixture.figureGraph(index);
        var scene = new LayeredDiagramLayoutService().layout(graph);
        var plan = new ArchitectureFigurePlanner().plan(graph, scene);
        assertThat(plan.details()).hasSize(1);
        var panel = plan.details().getFirst();
        var figure = new ArchitectureFigureRenderer().render(panel, "de");
        var folder = Files.createDirectories(Path.of("target/wqw-report-regression"));
        Files.write(folder.resolve("detail-" + (index + 1) + ".png"), figure.png());
        var png = javax.imageio.ImageIO.read(new ByteArrayInputStream(figure.png()));
        // Exact saved cases: e1/e10/e11/e12 and e13/e14/e15. Old PNGs paint only 3 and 2 groups.
        assertThat(visibleLabelGroups(png, figure.rasterScale()))
                .as("every saved relationship has distinguishable visible key ink, including e11/e13")
                .isEqualTo(index == 0 ? 4 : 3);
        assertThat(figure.edgeIds()).containsExactlyInAnyOrderElementsOf(index == 0
                ? List.of("e1", "e10", "e11", "e12") : List.of("e13", "e14", "e15"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void missingArchitectureRelevanceRendersAsUnknownAndRecordedZeroRemainsZero(String language) {
        var report = WqwInitialReportFixture.decision(language);
        String html = new DecisionRationaleHtmlRenderer(new DecisionChapterDiagramRenderer()).render(report);
        assertThat(row(html, "CR-1038")).contains(language.equals("de") ? "Nicht bewertet" : "Not evaluated")
                .doesNotContain("%");
        assertThat(row(html, "CR-1114").replaceAll("\\s", "")).contains("0%")
                .doesNotContain("Nichtbewertet", "Notevaluated");
        assertThat(row(html, "CR-1091").replaceAll("\\s", "")).contains("17%");
        assertThat(html).contains("896aa877-5608-4fbd-84da-657c2b8ce193", "PARTIAL");
    }

    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void architecturePurposeRecommendationAndPartialQualificationPrecedeItsContents(String language) throws Exception {
        var report = WqwInitialReportFixture.architecture(language);
        try (var doc = new XWPFDocument(new ByteArrayInputStream(new ArchitectureReportDocxRenderer().render(report)))) {
            int contents = contentsIndex(doc);
            assertThat(indexContaining(doc, "Eine Organisation benötigt eine Webanwendung"))
                    .as("actual source requirement is visible before navigation").isBetween(0, contents - 1);
            assertThat(indexContaining(doc, report.recommendation()))
                    .as("saved provisional conclusion is visible before navigation").isBetween(0, contents - 1);
            assertThat(indexContaining(doc, "Der Analysezustand lautet PARTIAL"))
                    .as("partial-state qualification is visible before navigation").isBetween(0, contents - 1);
            assertThat(bodyText(doc)).contains("CR-1038", "CR-1114", "CR-1091", report.evidence().snapshotId());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void decisionConclusionAndLeadingPathPrecedeExhaustiveContentsAndReasons(String language) throws Exception {
        var report = WqwInitialReportFixture.decision(language);
        try (var doc = new XWPFDocument(new ByteArrayInputStream(
                new DecisionRationaleDocxRenderer(new DecisionChapterDiagramRenderer()).render(report)))) {
            int contents = contentsIndex(doc);
            assertThat(indexContaining(doc, report.executiveSummary().conciseConclusion()))
                    .as("saved conclusion is visible before the exhaustive contents").isBetween(0, contents - 1);
            assertThat(indexContaining(doc, new DecisionReportLabels(language).highestPath()))
                    .as("the leading decision path is not buried behind all original reasons").isBetween(0, contents - 1);
            assertThat(bodyText(doc)).contains("PARTIAL", "CR-1038", "CR-1114", "CR-1091",
                    "896aa877-5608-4fbd-84da-657c2b8ce193");
        }
    }

    private static String row(String html, String code) {
        int start = html.indexOf("<tr><td>" + code + "</td>");
        assertThat(start).as("rendered architecture row %s", code).isNotNegative();
        return html.substring(start, html.indexOf("</tr>", start));
    }

    private static int contentsIndex(XWPFDocument doc) {
        for (int i = 0; i < doc.getBodyElements().size(); i++) {
            if (doc.getBodyElements().get(i) instanceof XWPFParagraph p && "TOCHeading".equals(p.getStyle())) return i;
        }
        throw new AssertionError("Expected ready-to-read contents");
    }

    private static int indexContaining(XWPFDocument doc, String text) {
        for (int i = 0; i < doc.getBodyElements().size(); i++)
            if (elementText(doc.getBodyElements().get(i)).contains(text)) return i;
        return -1;
    }

    private static String bodyText(XWPFDocument doc) {
        return String.join("\n", doc.getBodyElements().stream().map(WqwInitialReportRegressionTest::elementText).toList());
    }

    private static String elementText(IBodyElement item) {
        if (item instanceof XWPFParagraph p) return p.getText();
        if (item instanceof XWPFTable t) return t.getText();
        return "";
    }

    /** Count visible label ink, grouping adjacent glyphs without counting node text or lines. */
    private static int visibleLabelGroups(BufferedImage image, double scale) {
        int width = image.getWidth(), height = image.getHeight();
        boolean[] ink = new boolean[width * height];
        int radius = Math.max(1, (int) Math.ceil(4 * scale));
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            if ((image.getRGB(x, y) & 0xffffff) != 0x334155) continue;
            for (int dy = Math.max(0, y - radius); dy <= Math.min(height - 1, y + radius); dy++)
                for (int dx = Math.max(0, x - radius); dx <= Math.min(width - 1, x + radius); dx++)
                    ink[dy * width + dx] = true;
        }
        int groups = 0;
        var pending = new ArrayDeque<Integer>();
        for (int start = 0; start < ink.length; start++) {
            if (!ink[start]) continue;
            groups++; ink[start] = false; pending.add(start);
            while (!pending.isEmpty()) {
                int pixel = pending.removeFirst(), x = pixel % width;
                for (int neighbour : new int[] {pixel - 1, pixel + 1, pixel - width, pixel + width}) {
                    if (neighbour < 0 || neighbour >= ink.length || Math.abs(neighbour % width - x) > 1 || !ink[neighbour]) continue;
                    ink[neighbour] = false; pending.add(neighbour);
                }
            }
        }
        return groups;
    }
}
