package com.taxonomy.export;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.diagram.DiagramSceneEdge;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.awt.geom.Rectangle2D;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Uses the actual native coordinates and IDs; no production branch uses these fixture IDs. */
class DiagramNativeCaptionRoutingTest {
    static Stream<List<String>> orders() {
        return Stream.of(List.of("e3", "e17", "e20"), List.of("e3", "e20", "e17"),
                List.of("e17", "e3", "e20"), List.of("e17", "e20", "e3"),
                List.of("e20", "e3", "e17"), List.of("e20", "e17", "e3"));
    }

    @ParameterizedTest
    @MethodSource("orders")
    void actualCaptionsAndForeignPathsStaySeparateInEitherAllocationOrder(List<String> order) throws Exception {
        var original = recordedScene();
        assertThat(original.nodes()).hasSize(46);
        var byId = original.edges().stream().collect(Collectors.toMap(DiagramSceneEdge::id, e -> e));
        var scene = new DiagramScene(original.title(), original.width(), original.height(), "LR", original.nodes(),
                order.stream().map(byId::get).toList());
        var routes = route(scene, true);
        assertThat(routes.keySet()).containsExactlyElementsOf(order);
        assertCardsClear(scene, routes);
        var captions = new LinkedHashMap<String, Rectangle2D>();
        for (var edge : scene.edges()) {
            // Each actual relation type has eight ASCII characters. The observed
            // native glyphs fit in an 80 x 20 envelope including clearance.
            var points = routes.get(edge.id());
            int middle = points.size() / 2;
            var a = points.get(middle - 1);
            var b = points.get(middle);
            var caption = new Rectangle2D.Double((a.x() + b.x()) / 2 - 40,
                    (a.y() + b.y()) / 2 - 10, 80, 20);
            assertThat(caption.getMinX()).isGreaterThanOrEqualTo(4);
            assertThat(caption.getMinY()).isGreaterThanOrEqualTo(4);
            assertThat(caption.getMaxX()).isLessThanOrEqualTo(scene.width() - 4);
            assertThat(caption.getMaxY()).isLessThanOrEqualTo(scene.height() - 4);
            for (var card : scene.nodes())
                assertThat(caption.intersects(card.x(), card.y(), card.width(), card.height()))
                        .as("caption %s must not cover card %s", edge.id(), card.id()).isFalse();
            for (var other : routes.entrySet()) {
                if (other.getKey().equals(edge.id())) continue;
                assertThat(intersects(caption, other.getValue()))
                        .as("%s label crossed by %s for allocation order %s", edge.id(), other.getKey(), order).isFalse();
            }
            assertThat(captions.values()).noneMatch(caption::intersects);
            captions.put(edge.id(), caption);
        }
    }

    @Test
    void textThatCannotFitUsesAFiniteCardClearFallbackWithoutDroppingAnEdge() throws Exception {
        var actual = recordedScene();
        // Deliberate stress input derived from the same coordinates, explicitly
        // not a claim about the saved analysis. Text wider than the whole canvas
        // makes every label candidate impossible, exercising the bounded fallback.
        var edges = actual.edges().stream().map(e -> new DiagramSceneEdge(e.id(), e.sourceId(), e.targetId(),
                e.relationType().repeat(64), e.relevance(), e.relationCategory(),
                e.sourceX(), e.sourceY(), e.targetX(), e.targetY())).toList();
        var scene = new DiagramScene(actual.title(), actual.width(), actual.height(), "LR", actual.nodes(), edges);
        var router = new DiagramEdgeRouting(scene, 24, true, true);
        var routes = route(scene, router);
        assertThat(routes).hasSize(3);
        assertThat(router.crowdedRouteIds()).as("Unavoidable text conflicts remain explicit").isNotEmpty();
        assertCardsClear(scene, routes);
        for (var route : routes.values()) {
            assertThat(route).hasSizeBetween(2, 6);
            for (var point : route) {
                assertThat(point.x()).isBetween(0.0, scene.width());
                assertThat(point.y()).isBetween(0.0, scene.height());
            }
        }
    }

    private static Map<String, List<DiagramEdgeRouting.Point>> route(DiagramScene scene, boolean reserveCaptions) {
        var router = new DiagramEdgeRouting(scene, 24, true, reserveCaptions);
        return route(scene, router);
    }

    private static Map<String, List<DiagramEdgeRouting.Point>> route(DiagramScene scene, DiagramEdgeRouting router) {
        var routes = new LinkedHashMap<String, List<DiagramEdgeRouting.Point>>();
        for (var edge : scene.edges()) {
            var detour = router.detourForLine(edge);
            routes.put(edge.id(), detour == null ? List.of(
                    new DiagramEdgeRouting.Point(edge.sourceX(), edge.sourceY()),
                    new DiagramEdgeRouting.Point(edge.targetX(), edge.targetY())) : detour.points());
        }
        return routes;
    }

    private static void assertCardsClear(DiagramScene scene, Map<String, List<DiagramEdgeRouting.Point>> routes) {
        for (var edge : scene.edges()) {
            var route = routes.get(edge.id());
            for (var card : scene.nodes()) {
                boolean endpoint = card.id().equals(edge.sourceId()) || card.id().equals(edge.targetId());
                double inset = endpoint ? .25 : 0;
                var box = new Rectangle2D.Double(card.x() + inset, card.y() + inset,
                        card.width() - 2 * inset, card.height() - 2 * inset);
                assertThat(intersects(box, route)).as("%s route crosses card %s", edge.id(), card.id()).isFalse();
            }
        }
    }

    private static boolean intersects(Rectangle2D rectangle, List<DiagramEdgeRouting.Point> points) {
        for (int i = 1; i < points.size(); i++) {
            var a = points.get(i - 1);
            var b = points.get(i);
            if (rectangle.intersectsLine(a.x(), a.y(), b.x(), b.y())) return true;
        }
        return false;
    }

    private static DiagramScene recordedScene() throws Exception {
        var mapper = new ObjectMapper();
        try (var input = DiagramNativeCaptionRoutingTest.class.getResourceAsStream(
                "/archimate-v4/wqw-native-caption-collision.json")) {
            assertThat(input).isNotNull();
            return mapper.treeToValue(mapper.readTree(input).get("scene"), DiagramScene.class);
        }
    }
}
