package com.taxonomy.editor;

import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;
import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.workspace.service.RepositoryContext;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.assertj.core.api.Assertions.assertThat;

class BuildingBlockViewSelectionTest {
    @Test void unrelatedEdgesBetweenBoundEndpointsRemainOutsideTheBlockView() {
        String source = """
                element system type System {
                  title: "Archive";
                }
                element component type Component {
                  title: "Transfer handler";
                }
                relation system CONTAINS component {
                  status: accepted;
                }
                """;
        var commands = new ArchitectureDslCommands();
        var definition = new Definition("selected", "1", "Selected interfaces", "", List.of("system", "component"), List.of(), Set.of("system", "component"));
        String published = commands.apply(source, new PublishBuildingBlock(definition)).dsl();
        Published block = ArchitectureBuildingBlocks.publication(published, "selected", "1");
        var pin = new SourcePin("publisher", "main", "a".repeat(40), block.blockId(), block.version(), block.digest());
        String adopted = commands.apply(source, new AdoptBuildingBlock("selection", pin, block, Map.of("system", "system", "component", "component"), null)).dsl();
        var context = ArchitectureCommandPort.Context.of(RepositoryContext.workspace("repo", "copy", "draft", "alice"), null, 1);
        var document = new ArchitectureEditorService.Document(context, adopted, "READY", List.of(), List.of(), 0, null, "WORKSPACE_REVISION");
        var projection = new ArchitectureEditorProjection(new LayeredDiagramLayoutService());
        assertThat(projection.project(document, true).scene().edges()).hasSize(1);
        var selected = projection.project(document, true, DiagramLayout.Strategy.STABLE, null, "block-instance-selection");
        assertThat(selected.scene().nodes()).hasSize(2);
        assertThat(selected.scene().edges()).isEmpty();
    }
}
