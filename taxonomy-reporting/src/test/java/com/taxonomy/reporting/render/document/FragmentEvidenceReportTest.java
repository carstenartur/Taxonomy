package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.ArchitectureReport;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class FragmentEvidenceReportTest {
    @Test
    void recipientCanTraceRequirementAndExternalGuidanceInBothLanguagesAndFormats() throws Exception {
        String original = "Refer to the <award report>.";
        var span = new SourceSpan(13, 27, "<award report>");
        String url = "https://reference.example/manual#award";
        var match = new ArchitectureFragmentMatch("PROCUREMENT_AWARD", ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.INCOMPLETE, List.of(new ArchitectureFragmentMatch.Role("report", false,
                ArchitectureFragmentMatch.Finding.PRESENT, span), new ArchitectureFragmentMatch.Role("award", true,
                ArchitectureFragmentMatch.Finding.MISSING, null)),
                List.of(new ArchitectureFragmentMatch.Binding("IP-1158", "62e3f5d6-0d57-4aa8-87fb-148b5b906b01", "report", "draft")),
                List.of(), List.of(new ArchitectureFragmentMatch.Reference("award", "Reference Manual", "2025", "§ 4",
                url, "Das Handbuch beschreibt den Zuschlag.", "The manual describes the award.")),
                List.of(new ArchitectureFragmentMatch.LocalizedText("Bericht vergleichen.", "Compare the report.")),
                List.of(new ArchitectureFragmentMatch.LocalizedText("Wer prüft?", "Who reviews?")));
        var register = new RequirementEvidenceRegister(8, StableIdentityHash.sha256(original), List.of(
                new RequirementEvidenceRegister.Passage("p1", new SourceSpan(0, original.length(), original))),
                List.of(), "", List.of(), List.of(), List.of(match));
        var report = new ArchitectureReport();
        report.setBusinessText(original);
        report.setRequirementEvidence(register);
        var renderer = new ArchitectureReportTextRenderer();
        for (String lang : List.of("de", "en")) {
            boolean de = lang.equals("de");
            report.setLanguageTag(lang);
            var html = renderer.renderHtml(report);
            var markdown = renderer.renderMarkdown(report);
            var decisionHtml = new StringBuilder();
            RequirementEvidenceSection.overviewHtml(decisionHtml, register, de, false);
            try (var doc = new XWPFDocument(new ByteArrayInputStream(renderer.renderDocx(report)))) {
                var word = doc.getParagraphs().stream().map(p -> p.getText()).collect(Collectors.joining("\n"));
                assertThat(Arrays.stream(doc.getHyperlinks()).map(link -> link.getURL())).contains(url);
                for (var text : List.of(word, org.springframework.web.util.HtmlUtils.htmlUnescape(html), markdown,
                        org.springframework.web.util.HtmlUtils.htmlUnescape(decisionHtml.toString()))) {
                    assertThat(text).contains(de ? "Belege aus der Projektanforderung" : "Evidence from the project requirement",
                            de ? "Belege aus externen Referenzen" : "Evidence from external references",
                            de ? "Das Handbuch beschreibt den Zuschlag." : "The manual describes the award.",
                            de ? "Wer prüft?" : "Who reviews?", de ? "Bericht vergleichen." : "Compare the report.",
                            de ? "Katalogentwurf" : "Catalogue draft", "IP-1158", "Reference Manual", "2025", "§ 4", "[13, 27)");
                }
                assertThat(html).contains("&lt;award report&gt;", "href=\"" + url + "\"");
                assertThat(decisionHtml.toString()).contains("&lt;award report&gt;", "href=\"" + url + "\"");
                assertThat(markdown).contains(url);
                assertThat(word).contains("<award report>");
            }
        }
        report.setRequirementEvidence(register.select(java.util.Set.of("BP-1101")));
        assertThat(renderer.renderHtml(report)).doesNotContain(url, "Reference Manual", "IP-1158", "Compare the report.");
        var suppressed = new ArchitectureFragmentMatch("PROCUREMENT_AWARD", ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.PROFILE_SUPPRESSED, List.of(), List.of(), List.of());
        report.setRequirementEvidence(new RequirementEvidenceRegister(8, register.sourceSha256(), register.passages(),
                List.of(), "", List.of(), List.of(), List.of(suppressed)));
        assertThat(renderer.renderHtml(report)).contains("Suppressed by strict ADMBw profile")
                .doesNotContain(url, "Reference Manual", "IP-1158", "Compare the report.");
    }
}
