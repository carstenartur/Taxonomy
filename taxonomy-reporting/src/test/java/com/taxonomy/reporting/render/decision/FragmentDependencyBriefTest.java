package com.taxonomy.reporting.render.decision;

import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramRelationMetadata;
import com.taxonomy.dto.FragmentProposal;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.export.ArchitecturePdfRenderer;
import com.taxonomy.export.FunctionalDesignSections;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import com.taxonomy.reporting.render.document.ArchitectureReportDocuments;
import com.taxonomy.reporting.render.document.ArchitectureReportDocxRenderer;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class FragmentDependencyBriefTest {
    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void bothBriefsKeepEveryConditionWithItsUnconfirmedLink(String language) throws Exception {
        var base = ReportPresentationRegressionTest.report(language);
        var original = base.architecture().diagram();
        var link = original.edges().getFirst();
        var hypothesis = new PreparedRelationGraph.Hypothesis("H-42", link.sourceId(), "source", link.targetId(),
                "target", link.relationType(), List.of(), List.of("Gemeinsame Zeitbasis.", "Verteilte Anmeldung."),
                "Begründung", "preparation", "revision", PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE, "policy",
                new PreparedRelationGraph.English("Rationale", List.of("Shared clock.", "Distributed login.")));
        var span = new SourceSpan(0, base.requirement().length(), base.requirement());
        var proposal = new FragmentProposal("access", "v6", "login", span, "time", span, hypothesis);
        var metadata = new DiagramRelationMetadata(null, RelationOrigin.FRAGMENT_PROPOSAL, null, null,
                null, null, null, List.of(), true, proposal);
        var edge = new DiagramEdge(link.id(), link.sourceId(), link.targetId(), link.relationType(), 0, "impact", metadata);
        var graph = new DiagramModel(original.title(), original.nodes(), List.of(edge), original.layout());
        var evidence = new ArchitectureReportDocument.SnapshotEvidence(1L, 2L, 3L, 4, "fixture-snapshot",
                "fixture-repository", "fixture-workspace", "fixture-branch", "a".repeat(40), "MOCK", "fixture-model",
                "fixture-taxonomy", ArchitectureReportDocument.graphSha256(graph));
        var architecture = ArchitectureReportDocuments.from(base.title(), language, base.requirement(), "", "",
                List.of(), graph, new LayeredDiagramLayoutService().layout(graph), null, evidence);
        var report = base.withArchitecture(architecture).withScope(base.scope().withOptions(DecisionReportOptions.brief()));
        var renderer = new DecisionChapterDiagramRenderer();
        var html = new DecisionRationaleHtmlRenderer(renderer);
        var profile = FunctionalDesignSections.Profile.BRIEF;
        var source = new ArchitecturePdfRenderer.DocumentSource("Project", base.title(), 4, "author", null, null,
                "reviewer", "reader", true, language, Map.of(), null, null, profile, evidence.graphSha256());
        var snapshot = new ArchitecturePdfRenderer.SnapshotMetadata("P", "R", evidence.snapshotId(), "MOCK",
                "main", "commit", List.of(), "PARTIAL", base.requirement(), "model", source);
        boolean de = language.equals("de");
        String label = de ? "Bedingung zur Prüfung · " : "Condition to verify · ";
        var conditions = de ? hypothesis.conditions() : hypothesis.english().conditions();
        try (var pdf = Loader.loadPDF(new ArchitecturePdfRenderer().render(architecture.scene(), snapshot,
                Map.of(), Map.of(), Locale.forLanguageTag(language)))) {
            for (String text : List.of(html.render(report),
                    word(new DecisionRationaleDocxRenderer(renderer).render(report)),
                    word(new ArchitectureReportDocxRenderer().render(architecture, profile)),
                    new PDFTextStripper().getText(pdf))) {
                assertThat(text.replaceAll("\\s+", " ")).containsSubsequence(link.sourceId(), link.targetId(),
                        de ? "Bausteinvorschlag" : "Fragment proposal", label + conditions.getFirst(), label + conditions.getLast())
                        .doesNotContain(de ? "Shared clock." : "Gemeinsame Zeitbasis.");
            }
        }
        var summary = new DecisionReportOptions(DecisionReportOptions.Profile.BRIEF, null, null, null,
                Set.of(DecisionReportOptions.Section.SUMMARY));
        assertThat(html.render(report.withScope(report.scope().withOptions(summary))))
                .doesNotContain(conditions.getFirst(), conditions.getLast());
    }

    private static String word(byte[] bytes) throws Exception {
        try (var document = new XWPFDocument(new ByteArrayInputStream(bytes));
             var extractor = new XWPFWordExtractor(document)) {
            return extractor.getText();
        }
    }
}
