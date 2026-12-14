package com.taxonomy.portfolio.workbench;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.taxonomy.archimate.exchange.ArchiMateExchangeReader;
import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.architecture.export.CanonicalDiagramExportService;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.export.ArchiMateDiagramService;
import com.taxonomy.export.VisioDiagramService;
import com.taxonomy.export.VisioPackageBuilder;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.Projection;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.workspace.service.WorkspaceContext;

import org.junit.jupiter.api.Test;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class FunctionalExchangeAcceptanceTest {
    private static final WorkspaceContext CONTEXT = new WorkspaceContext("alice", "w", "review", "repo");
    private static final String ORIGINAL = "A prepares a file.\nB reads the file.\nC cannot publish the file.";
    private final ArchitectureWorkbenchService workbench = mock(ArchitectureWorkbenchService.class);
    private final ArchitectureSnapshotExportService exports = new ArchitectureSnapshotExportService(workbench,
            new CanonicalDiagramExportService(new VisioDiagramService(), new VisioPackageBuilder(),
                    new ArchiMateDiagramService(), new ArchiMateXmlExporter()));

    @Test void noCatalogueHitsStillDeliverNativePagesMatchingDslAndOfflineNavigation() throws Exception {
        var p = snapshot(ORIGINAL);
        when(workbench.load(4L, "abc", "alice", CONTEXT)).thenReturn(p);
        var archi = exports.exportArchiMateBundle(4L, "abc", "alice", CONTEXT, Locale.GERMAN);
        var visio = exports.exportVisioBundle(4L, "abc", "alice", CONTEXT, Locale.GERMAN);
        assertThat(visio.canonicalGraphSha256()).isEqualTo(archi.canonicalGraphSha256());
        var xml = unpack(archi.content());
        var drawing = unpack(visio.content());
        var reader = new ArchiMateExchangeReader();
        var model = reader.read(xml.get("model.archimate.xml"));
        assertThat(model.elements()).isEmpty();
        assertThat(model.relationships()).isEmpty();
        assertThat(model.views()).isNotEmpty().allSatisfy(view -> assertThat(view.notes()).isNotEmpty());
        assertThat(xml.get("model.archimate.xml")).isEqualTo(exports.exportArchiMate(4L, "abc", "alice", CONTEXT, Locale.GERMAN).content());
        assertThat(unpack(drawing.get("diagram.vsdx"))).containsKey("visio/pages/page1.xml");
        for (var bundle : List.of(xml, drawing)) {
            var manifest = new JsonMapper().readTree(bundle.get("manifest.json")).path("functionalDesign");
            assertThat(manifest.path("steps").asInt()).isEqualTo(3);
            assertThat(manifest.path("transfers").asInt()).isEqualTo(1);
            assertThat(manifest.path("sourceSha256").asText()).isEqualTo(StableIdentityHash.sha256(ORIGINAL));
            for (String file : List.of("functional-design.taxdsl", "index.html"))
                assertThat(manifest.path("files").path(file).asText()).isEqualTo(StableIdentityHash.sha256(text(bundle, file)));
            assertThat(text(bundle, "functional-design.taxdsl")).isEqualTo(FunctionalDesignDsl.render(
                    p.functionalDesign(), ORIGINAL, "abc", "R-1", p.requirementTitle()));
            assertThat(text(bundle, "index.html")).contains("Fachliche Übergaben", "Verbot", "S3", "href=\"#S2\"",
                    "Quelle Q1", "href=\"#Q1\"", "&lt;script&gt;", ORIGINAL).doesNotContain("<script>", "PRIVATE_WARNING", "R-1 · R-1");
        }
        assertThat(text(xml, "index.html")).contains("href=\"model.archimate.xml\"");
        assertThat(text(drawing, "index.html")).contains("href=\"diagram.vsdx\"");
        var english = unpack(exports.exportArchiMateBundle(4L, "abc", "alice", CONTEXT, Locale.ENGLISH).content());
        assertThat(text(english, "index.html")).contains("Functional handoffs", "Prohibition", "Source Q1");
        assertThat(english.get("functional-design.taxdsl")).isEqualTo(xml.get("functional-design.taxdsl"));
    }

    @Test void aDifferentRequirementVersionCannotUnlockAnEmptyDiagram() {
        when(workbench.load(4L, "abc", "alice", CONTEXT)).thenReturn(snapshot(ORIGINAL + " revised"));
        assertThatThrownBy(() -> exports.exportVisioBundle(4L, "abc", "alice", CONTEXT)).isInstanceOf(PortfolioException.class);
        assertThatThrownBy(() -> exports.exportArchiMateBundle(4L, "abc", "alice", CONTEXT)).isInstanceOf(PortfolioException.class);
    }

    private static Projection snapshot(String text) {
        var spans = SourceSpan.passages(ORIGINAL);
        var steps = List.of(
                new FunctionalDesign.Step("S1", "A", "", "prepare", "file", "", "ready", "", RequirementDuty.Kind.FUNCTION, spans.get(0)),
                new FunctionalDesign.Step("S2", "B", "", "read", "file", "ready", "", "", RequirementDuty.Kind.FUNCTION, spans.get(1)),
                new FunctionalDesign.Step("S3", "C", "", "publish", "file", "", "", "", RequirementDuty.Kind.PROHIBITION, spans.get(2)));
        var design = new FunctionalDesign(StableIdentityHash.sha256(ORIGINAL), FunctionalDesign.Status.PARTIAL, steps,
                List.of(new FunctionalDesign.Transfer("S1", "S2", "file", "ready", new SourceSpan(0, ORIGINAL.length(), ORIGINAL))),
                List.of("Review <script>alert(1)</script> & others"), List.of(spans.get(2)));
        var graph = new DiagramModel("File", List.of(), List.of(), new DiagramLayout("LR", false));
        var scene = new DiagramScene("File", 0, 0, "LR", List.of(), List.of());
        return new Projection(4L, "P", "Project", 1L, "R-1", "R-1", text, "abc", AnalysisStatus.PARTIAL,
                Instant.EPOCH, "local", "model", "w", "review", "abcd1234", graph, scene, Map.of(), Map.of(),
                List.of("PRIVATE_WARNING"), null, null, null, Map.of(), null, Map.of(), design);
    }

    private static String text(Map<String, byte[]> files, String name) {
        return new String(files.get(name), StandardCharsets.UTF_8);
    }

    private static Map<String, byte[]> unpack(byte[] bytes) throws IOException {
        var files = new HashMap<String, byte[]>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
                files.put(entry.getName(), zip.readAllBytes());
        }
        return files;
    }
}
