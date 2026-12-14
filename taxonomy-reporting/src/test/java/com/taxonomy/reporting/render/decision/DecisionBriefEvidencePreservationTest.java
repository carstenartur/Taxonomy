package com.taxonomy.reporting.render.decision;

import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.export.VisioDiagramService;
import com.taxonomy.export.VisioPackageBuilder;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.api.decision.DecisionReportScope;
import com.taxonomy.reporting.api.document.DecisionTreeOverview;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipInputStream;

import static com.taxonomy.dto.RequirementNodeAssessment.*;
import static org.assertj.core.api.Assertions.assertThat;

class DecisionBriefEvidencePreservationTest {
    @TempDir Path temp;

    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void sourceContributionDoesNotHideAnIndependentAssessmentAtTheSameNode(String language) throws Exception {
        String first = "The service must open a new session during failure.";
        String second = "The archive may retain recovery records after restoration.";
        String source = first + "\n" + second;
        var claim = assessment(second, "after restoration", "Independent recovery assessment.", Necessity.OPTIONAL, null);
        var contribution = new DecisionTreeOverview.Contribution("Session entry contribution.", first, "during failure");
        var finding = new DecisionTreeOverview.Finding(DecisionTreeOverview.State.CONDITIONAL, null, "", "",
                List.of(contribution), List.of()).withAssessments(List.of(claim));
        var report = report(language, source, List.of(claim), finding, DecisionReportOptions.brief());

        var groups = DecisionReaderBrief.sections(report, DecisionReportLabels.forReport(report));
        var contributions = groups.stream().filter(group -> group.title().equals(language.equals("de")
                ? "Vorgeschlagene Katalogbeiträge" : "Proposed catalogue contributions")).findFirst().orElseThrow().lines();
        assertThat(contributions).hasSize(2).anySatisfy(line -> assertThat(line)
                .contains("Independent recovery assessment.", "after restoration", "Optional"));
        for (String text : recipientText(report)) {
            assertThat(text).contains("Independent recovery assessment.", "Session entry contribution.", "Optional");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void briefRetainsSeparateDutySourcesConditionsAndCriteriaAndLabelsUnreviewedPassages(String language) throws Exception {
        String first = "When failed, Alpha must send a report.";
        String second = "When restored, Beta must send a report.";
        String candidate = "The board must authorize activation.";
        String original = first + "\n" + second + "\n" + candidate;
        String criterion = "Inspect the receiver log.";
        var claims = List.of(
                assessment(first, "When failed", "First report assessment.", Necessity.REQUIRED,
                        new RequirementDuty.Claim(first, RequirementDuty.Kind.FUNCTION, "Alpha", "report", "When failed", criterion)),
                assessment(second, "When restored", "Second report assessment.", Necessity.REQUIRED,
                        new RequirementDuty.Claim(second, RequirementDuty.Kind.FUNCTION, "Beta", "report", "When restored", criterion)));
        var register = RequirementEvidenceRegister.freeze(original, Map.of("BP", claims), null, "");
        register.requireSource(original);
        assertThat(register.duties()).extracting(RequirementDuty::origin)
                .containsExactlyInAnyOrder(RequirementDuty.Origin.MODEL, RequirementDuty.Origin.MODEL,
                        RequirementDuty.Origin.SOURCE_CANDIDATE);
        var report = report(language, original, claims, null, DecisionReportOptions.brief()).withRequirementEvidence(register);
        var groups = DecisionReaderBrief.sections(report, DecisionReportLabels.forReport(report));
        var duties = groups.stream().filter(group -> group.title().equals(language.equals("de")
                ? "Anforderungen und Prüfkriterien" : "Duties and acceptance criteria")).findFirst().orElseThrow().lines();
        assertThat(duties).hasSize(2)
                .anySatisfy(line -> assertThat(line).contains(first, "[0, " + first.length() + ")", "When failed", criterion))
                .anySatisfy(line -> assertThat(line).contains(second, "[" + (first.length() + 1) + ",", "When restored", criterion))
                .noneMatch(line -> line.contains(candidate));
        var candidates = groups.stream().filter(group -> group.title().equals(language.equals("de")
                ? "Ungeprüfte Quellstellen" : "Unreviewed source passages")).findFirst().orElseThrow().lines();
        assertThat(candidates).singleElement().asString().contains(candidate)
                .doesNotStartWith(language.equals("de") ? "Offen" : "Open");
        for (String text : recipientText(report)) {
            assertThat(text).contains(first, second, criterion,
                    language.equals("de") ? "Ungeprüfte Quellstellen" : "Unreviewed source passages");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void nativeDrawingKeepsClaimsThatWordAndHtmlPresentInTheirSeparateClaimSection(String language) throws Exception {
        String original = "Archive the record after approval. Verify the recovery target.";
        var supported = assessment("Archive the record after approval.", "after approval",
                "Archive evidence must remain available.", Necessity.OPTIONAL, null);
        var question = new RequirementNodeAssessment("Verify the recovery target.", List.of(SubjectKind.PROCESS),
                List.of(RequirementKind.QUALITY), ContributionType.DIRECT_SUBJECT, EvidenceStatus.UNRESOLVED,
                EvidenceBasis.UNSPECIFIED, Necessity.UNDETERMINED, Scope.UNSPECIFIED, "",
                "A target is still missing.", "Which recovery target applies?");
        var claims = List.of(supported, question);
        var finding = new DecisionTreeOverview.Finding(DecisionTreeOverview.State.ASSESSED).withAssessments(claims);
        var report = report(language, original, claims, finding, DecisionReportOptions.full());
        String expectedEvidence = new DecisionNodeEvidence(report).node("BP").evidence().text();
        assertThat(expectedEvidence)
                .contains(supported.requirementQuote(), supported.condition(), supported.rationale(), question.question());

        var beans = new DefaultListableBeanFactory();
        var renderer = new DecisionRationaleVisioRenderer(beans.getBeanProvider(VisioDiagramService.class),
                beans.getBeanProvider(VisioPackageBuilder.class));
        var screen = drawingContent(renderer.render(ReportRenderContext.ofPayload(report)).bytes());
        assertThat(screen.nodeReasons().get("BP")).isEqualTo(expectedEvidence);

        var appendixOptions = new DecisionReportOptions(DecisionReportOptions.Profile.FULL,
                null, null, null, null, null, new DecisionReportOptions.Visio(null, null, true, false));
        var appendixReport = report.withScope(report.scope().withOptions(appendixOptions));
        byte[] appendixBytes = renderer.render(ReportRenderContext.ofPayload(appendixReport)).bytes();
        var appendix = drawingContent(appendixBytes);
        assertThat(appendix.nodeReasons().get("BP")).isEqualTo(expectedEvidence);
        assertThat(appendix.visibleText())
                .contains(supported.requirementQuote(), supported.condition(), supported.rationale(), question.question());

        // The PDF converter prints these extracted page packages, including the readable reason appendix.
        var source = Files.write(temp.resolve("decision-with-evidence.vsdx"), appendixBytes);
        var printed = new ArrayList<String>();
        for (Path page : VisioDrawingPdf.pagePackages(source, temp))
            printed.add(drawingContent(Files.readAllBytes(page)).visibleText());
        assertThat(String.join(" ", printed))
                .contains(supported.requirementQuote(), supported.condition(), supported.rationale(), question.question());
        for (String text : recipientText(report)) {
            assertThat(text).contains(supported.rationale(), supported.condition(), question.question());
        }
    }

    private record DrawingContent(String visibleText, Map<String, String> nodeReasons) {}

    private static DrawingContent drawingContent(byte[] bytes) throws Exception {
        var parser = DocumentBuilderFactory.newNSInstance().newDocumentBuilder();
        var texts = new ArrayList<String>();
        var reasons = new LinkedHashMap<String, String>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (!entry.getName().matches("visio/pages/page[0-9]+\\.xml")) continue;
                var document = parser.parse(new ByteArrayInputStream(zip.readAllBytes()));
                var displayed = document.getElementsByTagNameNS("*", "Text");
                for (int i = 0; i < displayed.getLength(); i++) texts.add(displayed.item(i).getTextContent());
                var shapes = document.getElementsByTagNameNS("*", "Shape");
                for (int i = 0; i < shapes.getLength(); i++) {
                    var values = new LinkedHashMap<String, String>();
                    var rows = ((Element) shapes.item(i)).getElementsByTagNameNS("*", "Row");
                    for (int r = 0; r < rows.getLength(); r++) {
                        var row = (Element) rows.item(r);
                        if (!"Property".equals(((Element) row.getParentNode()).getAttribute("N"))) continue;
                        var cells = new LinkedHashMap<String, String>();
                        var elements = row.getElementsByTagNameNS("*", "Cell");
                        for (int c = 0; c < elements.getLength(); c++) {
                            var cell = (Element) elements.item(c);
                            cells.put(cell.getAttribute("N"), cell.getAttribute("V"));
                        }
                        // ShapeSheet labels are localized; the row name binds the canonical property key.
                        String key = new String(HexFormat.of().parseHex(row.getAttribute("N").substring(1)), StandardCharsets.UTF_8);
                        values.put(key, cells.get("Value"));
                    }
                    if (values.containsKey("taxonomy.id") && values.containsKey("taxonomy.presenceReason"))
                        reasons.put(values.get("taxonomy.id"), values.get("taxonomy.presenceReason"));
                }
            }
        }
        return new DrawingContent(String.join(" ", texts).replaceAll("\\s+", " "), reasons);
    }

    private static RequirementNodeAssessment assessment(String quote, String condition, String rationale,
            Necessity necessity, RequirementDuty.Claim duty) {
        return new RequirementNodeAssessment(quote, List.of(SubjectKind.INFORMATION), List.of(RequirementKind.FUNCTIONAL),
                ContributionType.SUPPORTS, EvidenceStatus.SUPPORTED, EvidenceBasis.EXPLICIT, necessity,
                Scope.DELIVERY, condition, rationale, "", null, duty);
    }

    private static DecisionRationaleReport report(String language, String original, List<RequirementNodeAssessment> claims,
            DecisionTreeOverview.Finding finding, DecisionReportOptions options) {
        var base = DecisionRationaleTemplateRendererTest.report();
        var row = new DecisionTreeOverview.DecisionTreeRow(0, "BP", "Business process", null,
                DecisionRationaleReport.Disposition.CONTINUED, null, null, null, finding);
        var tree = new DecisionTreeOverview(List.of(row), List.of());
        var scope = new DecisionReportScope(null, null, List.of(new DecisionReportScope.Root("BP", "Business process", true)),
                Set.of("BP"), Set.of("BP"), tree, options, false, false);
        return new DecisionRationaleReport(base.title(), language, original, base.status(), base.metadata(),
                base.executiveSummary(), List.of(), List.of(), List.of(), List.of(), List.of(), base.viewContext())
                .withScope(scope).withNodeAssessments(Map.of("BP", claims));
    }

    private static List<String> recipientText(DecisionRationaleReport report) throws Exception {
        var diagrams = new DecisionChapterDiagramRenderer();
        var html = new DecisionRationaleHtmlRenderer(diagrams).render(report);
        try (var document = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(diagrams).render(report)));
             var text = new XWPFWordExtractor(document)) {
            return List.of(html, text.getText());
        }
    }
}
