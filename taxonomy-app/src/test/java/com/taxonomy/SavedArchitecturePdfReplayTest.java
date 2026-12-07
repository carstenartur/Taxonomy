package com.taxonomy;

import com.taxonomy.export.DiagramProjectionService;
import com.taxonomy.export.ExportThemeProvider;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.export.SvgDiagramRenderer;
import com.taxonomy.portfolio.dto.PortfolioDtos.ProjectView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementView;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotDetail;
import com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService;
import com.taxonomy.portfolio.service.ProjectPortfolioService;
import com.taxonomy.portfolio.workbench.ArchitectureSnapshotExportService;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchController;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchService;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Offline replay of a native QA capture through the regular saved-architecture PDF download. */
@EnabledIfSystemProperty(named = "taxonomy.pdf.captureVersion", matches = ".+")
class SavedArchitecturePdfReplayTest {
    @Test
    void downloadFromRetainedRecords() throws Exception {
        var directory = Path.of(System.getProperty("taxonomy.pdf.captureVersion"));
        var slice = Integer.getInteger("taxonomy.pdf.captureSlice", 1);
        var location = Path.of(System.getProperty("taxonomy.pdf.output"));
        var mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build();
        var project = mapper.readValue(directory.resolve("project.json").toFile(), ProjectView.class);
        var requirement = mapper.readValue(directory.resolve("requirement.json").toFile(), RequirementView.class);
        var retained = mapper.readTree(directory.resolve(Integer.toString(slice)).resolve("snapshot.json").toFile());
        var recorded = (ObjectNode) retained.required("summary");
        var metadata = mapper.readTree(directory.resolve("exports/report.json").toFile()).required("metadata");
        assertThat(metadata.required("analysisSnapshotId").asString()).isEqualTo(recorded.required("id").asString());
        if (!recorded.hasNonNull("createdBy") && metadata.hasNonNull("analysisCreatedBy")) {
            recorded.put("createdBy", metadata.required("analysisCreatedBy").asString());
        }

        var snapshot = mapper.treeToValue(retained, SnapshotDetail.class);
        var summary = snapshot.summary();
        var version = requirement.currentVersion();
        assertThat(summary.projectId()).isEqualTo(project.id());
        assertThat(summary.requirementId()).isEqualTo(requirement.id());
        assertThat(summary.requirementVersionId()).isEqualTo(version.id());
        var exporter = "qa-export";
        var context = new WorkspaceContext(exporter, summary.workspaceId(), summary.branchName(),
                metadata.required("repositoryId").asString());
        var resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveCurrentUsername()).thenReturn(exporter);
        when(resolver.resolveCurrentContext()).thenReturn(context);
        var records = mock(PortfolioAnalysisPersistenceService.class);
        var projects = mock(ProjectPortfolioService.class);
        when(records.getSnapshot(project.id(), summary.id(), exporter, context)).thenReturn(snapshot);
        when(projects.getProject(project.id(), exporter, context)).thenReturn(project);
        when(projects.getRequirement(project.id(), requirement.id(), exporter, context)).thenReturn(requirement);
        when(projects.listRequirementVersions(project.id(), requirement.id(), exporter, context)).thenReturn(List.of(version));

        var build = new Properties();
        try (var info = getClass().getResourceAsStream("/META-INF/build-info.properties")) {
            assertThat(info).as("Current application build metadata").isNotNull();
            build.load(info);
        }
        var renderer = new com.taxonomy.export.ArchitecturePdfRenderer(ExportThemeProvider.defaults(), Clock.systemUTC(),
                build.getProperty("build.version"));
        var workbench = new ArchitectureWorkbenchService(records, projects, new DiagramProjectionService(),
                new LayeredDiagramLayoutService(), new SvgDiagramRenderer(),
                new com.taxonomy.portfolio.workbench.ArchitecturePdfRenderer(renderer));
        var controller = new ArchitectureWorkbenchController(workbench, mock(ArchitectureSnapshotExportService.class),
                projects, resolver,
                new com.taxonomy.reporting.render.document.ArchitectureInventoryTable(false),
                new com.taxonomy.reporting.render.document.ArchitectureInventoryTable(true));
        var response = MockMvcBuilders.standaloneSetup(controller).build().perform(
                get("/api/projects/{project}/architecture-workbench/{snapshot}.pdf", project.id(), summary.id())
                        .param("language", "de"))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andReturn().getResponse().getContentAsByteArray();
        Files.write(location, response, StandardOpenOption.CREATE_NEW);
    }
}
