package com.taxonomy.ui;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** Regression contract for document-import controls and result panels under the strict CSP. */
class DocumentImportCspContractTest {

    @Test
    void resultPanelsStartHiddenAndUseNativeVisibilityUnderStrictCsp() throws IOException {
        String template = resource("/templates/index.html");
        String source = resource("/static/js/shared/taxonomy-document-import.js");

        for (String id : new String[]{"docCandidateReviewPanel", "docAiResultPanel", "docRegMapResultPanel"}) {
            assertThat(template).containsPattern("<div\\b[^>]*id=\"" + id + "\"[^>]*\\bhidden\\b");
        }
        for (String panel : new String[]{"reviewPanel", "aiResultPanel", "regMapPanel"}) {
            assertThat(source).contains(panel + ".hidden = true;", panel + ".hidden = false;")
                    .doesNotContain(panel + ".style.display");
        }
    }

    private static String resource(String path) throws IOException {
        try (InputStream input = DocumentImportCspContractTest.class.getResourceAsStream(path)) {
            assertThat(input).as("classpath resource %s", path).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
