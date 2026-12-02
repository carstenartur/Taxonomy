package com.taxonomy.export;

import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.diagram.VisioDrawingOptions;
import com.taxonomy.visio.VisioExportMetadata;
import com.taxonomy.visio.VisioProperty;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VisioDrawingScoreTest {
    @Test void displayedScoresUseTheDrawingLanguageAndRetainTheRecordedRelevance() {
        var scores = List.of(.013000000000000001, .37200000000000005, .0045000000000000005, 1.0e-12);
        var english = List.of("1.3%", "37.2%", "0.45%", "<0.000001%");
        var german = List.of("1,3%", "37,2%", "0,45%", "<0,000001%");
        var nodes = new ArrayList<DiagramNode>();
        for (int i = 0; i < scores.size(); i++)
            nodes.add(new DiagramNode("N" + i, "Node " + i, "Capability", scores.get(i), false, 0));
        var graph = new DiagramModel("Scores", nodes, List.of(), new DiagramLayout("LR", false));
        for (boolean de : List.of(false, true)) {
            var drawing = new VisioDiagramService().convert(graph, VisioExportMetadata.unbound(), null,
                    VisioDrawingOptions.screen(de));
            var shapes = drawing.getPages().getFirst().getShapes();
            for (int i = 0; i < scores.size(); i++) {
                assertEquals("N" + i + " · " + (de ? german : english).get(i),
                        shapes.get(i).getText().lines().findFirst().orElseThrow());
                assertEquals(VisioProperty.number(scores.get(i)), shapes.get(i).getProperties().get("taxonomy.relevance"));
            }
        }
    }
}
