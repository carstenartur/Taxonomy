package com.taxonomy.portfolio.report;

import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.Projection;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchService;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.render.decision.DecisionChapterDiagramRenderer;
import com.taxonomy.reporting.render.decision.DecisionRationaleDocxRenderer;
import com.taxonomy.reporting.render.document.ArchitectureFigurePlanner;
import com.taxonomy.reporting.render.document.ReportRendererRegistry;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SnapshotBriefArchitectureSizeTest {
    @ParameterizedTest
    @ValueSource(strings = {"DEFAULT", "BRIEF"})
    void decisionBriefCanBeDownloadedWhenTheSavedGraphExceedsWordDiagramLimits(String choice) throws Exception {
        var decisions = mock(DecisionRationaleSnapshotReportService.class);
        var workbench = mock(ArchitectureWorkbenchService.class);
        var workspace = mock(WorkspaceResolver.class);
        var context = SnapshotWordReportServiceTest.CONTEXT;
        when(workspace.resolveCurrentContext()).thenReturn(context);
        when(workspace.resolveCurrentUsername()).thenReturn("auditor");
        var decision = SnapshotWordReportServiceTest.decision();
        when(decisions.generate(eq(41L), eq("snapshot-1"), eq("auditor"), eq(context), eq(Locale.ENGLISH), any()))
                .thenAnswer(call -> decision.withScope(decision.scope().withOptions(call.getArgument(5))));
        var original = SnapshotWordReportServiceTest.projection("Saved view", "commit-a");
        var nodes = IntStream.rangeClosed(0, ArchitectureFigurePlanner.MAX_NODES)
                .mapToObj(index -> new DiagramNode("N-" + index, "Saved node " + index, "Capability", .9, true, 0))
                .toList();
        var graph = new DiagramModel("Saved large graph", nodes, List.of(), new DiagramLayout("LR", false));
        var saved = new Projection(original.projectId(), original.projectKey(), original.projectTitle(),
                original.requirementId(), original.requirementKey(), original.requirementTitle(), original.requirementText(),
                original.snapshotId(), original.snapshotStatus(), original.snapshotCreatedAt(), original.provider(),
                original.modelName(), original.workspaceId(), original.branchName(), original.commitSha(),
                graph, new LayeredDiagramLayoutService().layout(graph), original.elements(), original.relations(),
                original.warnings(), original.exportProvenance());
        when(workbench.loadIfPresent(41L, "snapshot-1", "auditor", context)).thenReturn(Optional.of(saved));
        var controller = new DecisionRationaleSnapshotReportController(decisions,
                new ReportRendererRegistry(List.of(new DecisionRationaleDocxRenderer(new DecisionChapterDiagramRenderer()))),
                workspace, new SnapshotWordReportService(decisions, workbench));
        var profile = "DEFAULT".equals(choice) ? null : DecisionReportOptions.Profile.BRIEF;

        var response = controller.export(41L, "snapshot-1", "docx", "en", profile, null, null, null, null);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getFirst("X-Taxonomy-Snapshot-Id")).isEqualTo("snapshot-1");
        assertThat(response.getHeaders().getFirst("X-Taxonomy-Graph-SHA256"))
                .isEqualTo(com.taxonomy.reporting.api.document.ArchitectureReportDocument.graphSha256(graph));
        try (var document = new XWPFDocument(new ByteArrayInputStream(response.getBody()));
             var text = new XWPFWordExtractor(document)) {
            assertThat(text.getText()).contains("Saved conclusion", "Saved node", "more in the full report");
            assertThat(document.getAllPictures()).isEmpty();
        }
        assertThatThrownBy(() -> controller.export(41L, "snapshot-1", "docx", "en",
                DecisionReportOptions.Profile.FULL, null, null, null, null))
                .isInstanceOf(PortfolioException.class).hasMessageContaining("ceiling");
    }
}
