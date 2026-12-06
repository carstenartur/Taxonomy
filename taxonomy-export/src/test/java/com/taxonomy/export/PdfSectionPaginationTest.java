package com.taxonomy.export;

import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class PdfSectionPaginationTest {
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
