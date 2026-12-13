package com.taxonomy.export;

import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class PdfSectionPaginationTest {
    @Test
    void threeLineDecisionCannotLeaveASingleLineOnTheNextPage() throws Exception {
        try (var doc = new PDDocument();
             var paper = new PdfReportLayout(doc, PdfDiagramText.loadFont(doc, false), PdfDiagramText.loadFont(doc, true),
                     DiagramLanguage.GERMAN, "QA", ExportTheme.defaults())) {
            paper.newPage();
            paper.body("Vorherige Entscheidung");
            paper.space(paper.remaining() - 34);
            paper.body("Freigabe\nBedingung\nVerantwortung");
            paper.numberPages();
            var reader = new PDFTextStripper();
            reader.setStartPage(2);
            assertThat(reader.getText(doc)).contains("Freigabe", "Bedingung", "Verantwortung");
        }
    }

    @ParameterizedTest
    @CsvSource({"GERMAN, (Fortsetzung)", "ENGLISH, (continued)"})
    void repeatedLongHeadingsKeepIdentifierAndMarkerInsideThePrintMargins(DiagramLanguage language, String marker) throws Exception {
        String heading = "S23 " + "Long functional step with recorded source and condition ".repeat(5) + "terminal word";
        String identifier = "E31 " + "Long evidence record identifier ".repeat(8);
        byte[] bytes;
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream();
             var paper = new PdfReportLayout(doc, PdfDiagramText.loadFont(doc, false), PdfDiagramText.loadFont(doc, true),
                     language, "QA", ExportTheme.defaults())) {
            paper.newPage();
            paper.section(heading, false);
            paper.body("Source detail on the first page");
            paper.newPage();
            paper.body("Source detail on the second page");
            paper.entry("Evidence", identifier, null);
            paper.newPage();
            paper.body("Source detail on the third page");
            paper.numberPages();
            doc.save(out);
            bytes = out.toByteArray();
        }
        try (var doc = Loader.loadPDF(bytes)) {
            var reader = new PDFTextStripper() {
                @Override protected void writeString(String text, java.util.List<org.apache.pdfbox.text.TextPosition> positions)
                        throws java.io.IOException {
                    for (var glyph : positions) {
                        assertThat(glyph.getXDirAdj() + glyph.getWidthDirAdj())
                                .as("Right print margin for %s", text).isLessThanOrEqualTo(PdfReportLayout.RIGHT + .25f);
                    }
                    super.writeString(text, positions);
                }
            };
            assertThat(doc.getNumberOfPages()).isEqualTo(3);
            reader.setEndPage(1);
            assertThat(reader.getText(doc).replaceAll("\\s+", " ")).contains(heading, "Source detail on the first page").doesNotContain(marker);
            for (int page = 2; page <= 3; page++) {
                reader.setStartPage(page);
                reader.setEndPage(page);
                assertThat(reader.getText(doc)).contains(page == 2 ? "S23" : "E31", marker,
                        page == 2 ? "Source detail on the second page" : "Source detail on the third page");
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"120, 2", "360, 1"})
    void sectionAndBookmarkShareThePageWhereTheFirstRelationshipStarts(int available, int expectedPage) throws Exception {
        String heading = "Relationships and evidence";
        byte[] bytes;
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream();
             var paper = new PdfReportLayout(doc, new PDType1Font(Standard14Fonts.FontName.HELVETICA),
                     new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD), DiagramLanguage.ENGLISH,
                     "QA", ExportTheme.defaults())) {
            paper.newPage();
            paper.body("Preceding elements");
            paper.space(paper.remaining() - available);
            paper.section(heading, false);
            paper.ensure(180);  // The first relationship's measured evidence group.
            paper.entry("Registers supply decisions", "R1", null);
            paper.body("Evidence for the first relationship");
            paper.finishEntry();
            paper.ensure(paper.remaining() + 1);
            paper.entry("Departments review decisions", "R2", null);
            paper.finishEntry();
            paper.numberPages();
            doc.save(out);
            bytes = out.toByteArray();
        }
        try (var doc = Loader.loadPDF(bytes)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(expectedPage + 1);
            var bookmark = doc.getDocumentCatalog().getDocumentOutline().getFirstChild();
            assertThat(bookmark.getTitle()).isEqualTo(heading);
            assertThat(doc.getPages().indexOf(bookmark.findDestinationPage(doc)) + 1).isEqualTo(expectedPage);
            var reader = new PDFTextStripper();
            for (int page = 1; page <= doc.getNumberOfPages(); page++) {
                reader.setStartPage(page);
                reader.setEndPage(page);
                String text = reader.getText(doc);
                if (page < expectedPage) assertThat(text).doesNotContain(heading);
                else if (page == expectedPage) assertThat(text)
                        .contains(heading, "Registers supply decisions", "Evidence for the first relationship")
                        .doesNotContain("(continued)");
                else assertThat(text).contains(heading + " (continued)", "Departments review decisions");
            }
        }
    }
}
