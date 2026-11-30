package com.taxonomy.export;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taxonomy.archimate.ArchiMateViewConnection;
import com.taxonomy.archimate.ArchiMateViewNode;
import com.taxonomy.diagram.DiagramModel;
import org.junit.jupiter.api.Test;

import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Actual WQW native caption collision regression.
 *
 * Real native Archi output placed SUPPORTS e20 at (936,268), and e17's final
 * horizontal leg crossed that label. An 80 x 20 pixel envelope covers the
 * actually observed single-line native caption plus modest clearance. This
 * checks the visible invariant, without demanding one particular detour.
 */
class ArchiMateNativeCaptionClearanceTest {
    @Test
    void recordedSupportCaptionIsNotStruckThroughByAnotherRelationship() throws Exception {
        var mapper = new ObjectMapper();
        DiagramModel graph;
        try (var input = getClass().getResourceAsStream("/archimate-v4/wqw-initial-geometry.json")) {
            assertThat(input).isNotNull();
            graph = mapper.treeToValue(mapper.readTree(input).get("diagram"), DiagramModel.class);
        }
        assertThat(graph.nodes()).hasSize(46);
        assertThat(graph.edges()).hasSize(29);
        var result = new ArchiMateDiagramService().convert(graph);
        assertThat(result.elements()).hasSize(46);
        assertThat(result.relationships()).hasSize(29);
        assertThat(result.losses()).as("The actual graph must satisfy native clearance without a crowded fallback")
                .noneMatch(loss -> "layout".equals(loss.field()));
        var crossed = new ArrayList<String>();
        for (var view : result.views()) {
            var nodes = view.nodes().stream().collect(Collectors.toMap(ArchiMateViewNode::id, n -> n));
            var affected = view.connections().stream()
                    .filter(c -> c.relationshipId().equals("e20")).findFirst().orElseThrow();
            var route = points(affected, nodes);
            int middle = route.size() / 2;
            var a = route.get(middle - 1);
            var b = route.get(middle);
            var caption = new Rectangle2D.Double((a.x + b.x) / 2 - 40,
                    (a.y + b.y) / 2 - 10, 80, 20);
            for (var other : view.connections()) {
                if (other.relationshipId().equals(affected.relationshipId())) continue;
                var otherPoints = points(other, nodes);
                for (int i = 1; i < otherPoints.size(); i++) {
                    var start = otherPoints.get(i - 1);
                    var end = otherPoints.get(i);
                    if (caption.intersectsLine(start.x, start.y, end.x, end.y)) {
                        crossed.add(view.id() + ": " + other.relationshipId()
                                + " crosses e20 caption at " + caption);
                    }
                }
            }
        }
        assertThat(crossed).as("The actual native SUPPORTS caption must remain clear of foreign connection ink")
                .isEmpty();
    }

    private static List<Point2D.Double> points(ArchiMateViewConnection connection,
                                               Map<String, ArchiMateViewNode> nodes) {
        var source = nodes.get(connection.sourceNodeId());
        var target = nodes.get(connection.targetNodeId());
        var result = new ArrayList<Point2D.Double>();
        result.add(new Point2D.Double(source.x() <= target.x() ? source.x() + source.w() : source.x(),
                source.y() + source.h() / 2.0));
        connection.bendpoints().forEach(p -> result.add(new Point2D.Double(p.x(), p.y())));
        result.add(new Point2D.Double(source.x() >= target.x() ? target.x() + target.w() : target.x(),
                target.y() + target.h() / 2.0));
        return result;
    }
}
