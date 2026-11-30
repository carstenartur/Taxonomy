package com.taxonomy.export;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taxonomy.archimate.ArchiMateView;
import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.diagram.DiagramModel;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Actual WQW graph: native Archi labels occupied more height than the old 8 px routes. */
class ArchiMateNativeLabelSpacingTest {
    @Test
    void savedGraphKeepsParallelLabelTracksFarEnoughApartForNativeText() throws Exception {
        var graph = recordedGraph();
        assertThat(graph.nodes()).hasSize(46);
        assertThat(graph.edges()).hasSize(29);
        var model = new ArchiMateDiagramService().convert(graph);
        var directory = Files.createDirectories(Path.of("target/native-archi-label-qa"));
        Files.write(directory.resolve("wqw-geometry-fixture.xml"), new ArchiMateXmlExporter().export(model));
        assertThat(model.view().nodes()).hasSize(46);
        assertThat(model.view().connections()).hasSize(29);
        var crowded = new ArrayList<String>();
        for (var view : model.views()) {
            var tracks = longHorizontalTracks(view);
            assertThat(tracks).as("saved cross-layer relationships exercise routed label segments").isNotEmpty();
            for (int i = 0; i < tracks.size(); i++) {
                var first = tracks.get(i);
                for (int j = i + 1; j < tracks.size(); j++) {
                    var second = tracks.get(j);
                    if (first.id().equals(second.id())) continue;
                    double overlap = Math.min(first.to(), second.to()) - Math.max(first.from(), second.from());
                    if (overlap >= 80 && Math.abs(first.y() - second.y()) < 24)
                        crowded.add(view.id() + ": " + first.id() + " / " + second.id()
                                + " share " + overlap + " px with only " + Math.abs(first.y() - second.y()) + " px vertical space");
                }
            }
        }
        assertThat(crowded).as("Native REALIZES/SUPPORTS labels need their own readable tracks; source IDs remain unchanged")
                .isEmpty();
    }

    @Test
    void unrelatedSavedRelationshipsDoNotShareAVisibleVerticalTrunk() throws Exception {
        var graph = recordedGraph();
        var edges = graph.edges().stream().collect(Collectors.toMap(edge -> edge.id(), edge -> edge));
        var merged = new ArrayList<String>();
        for (var view : new ArchiMateDiagramService().convert(graph).views()) {
            var tracks = new ArrayList<Track>();
            for (var connection : view.connections()) {
                var bends = connection.bendpoints();
                for (int i = 1; i < bends.size(); i++) {
                    var a = bends.get(i - 1);
                    var b = bends.get(i);
                    if (a.x() == b.x() && Math.abs(a.y() - b.y()) >= 24)
                        tracks.add(new Track(connection.relationshipId(), Math.min(a.y(), b.y()), Math.max(a.y(), b.y()), a.x()));
                }
            }
            for (int i = 0; i < tracks.size(); i++) {
                var first = tracks.get(i);
                var firstEdge = edges.get(first.id());
                for (int j = i + 1; j < tracks.size(); j++) {
                    var second = tracks.get(j);
                    var secondEdge = edges.get(second.id());
                    var endpoints = Set.of(firstEdge.sourceId(), firstEdge.targetId());
                    if (endpoints.contains(secondEdge.sourceId()) || endpoints.contains(secondEdge.targetId())) continue;
                    int overlap = Math.min(first.to(), second.to()) - Math.max(first.from(), second.from());
                    if (overlap >= 24 && Math.abs(first.y() - second.y()) < 8)
                        merged.add(view.id() + ": unrelated " + first.id() + " / " + second.id()
                                + " share " + overlap + " px of vertical path");
                }
            }
        }
        assertThat(merged).as("A common drawn trunk must not suggest connectivity between unrelated source endpoints")
                .isEmpty();
    }

    private DiagramModel recordedGraph() throws Exception {
        var mapper = new ObjectMapper();
        try (var input = getClass().getResourceAsStream("/archimate-v4/wqw-initial-geometry.json")) {
            assertThat(input).isNotNull();
            return mapper.treeToValue(mapper.readTree(input).get("diagram"), DiagramModel.class);
        }
    }

    private record Track(String id, int from, int to, int y) { }

    private static List<Track> longHorizontalTracks(ArchiMateView view) {
        var tracks = new ArrayList<Track>();
        for (var connection : view.connections()) {
            var bends = connection.bendpoints();
            for (int i = 1; i < bends.size(); i++) {
                var a = bends.get(i - 1);
                var b = bends.get(i);
                if (a.y() == b.y() && Math.abs(a.x() - b.x()) >= 80)
                    tracks.add(new Track(connection.relationshipId(), Math.min(a.x(), b.x()), Math.max(a.x(), b.x()), a.y()));
            }
        }
        return tracks;
    }
}
