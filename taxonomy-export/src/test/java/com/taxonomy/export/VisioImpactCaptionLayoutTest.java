package com.taxonomy.export;

import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class VisioImpactCaptionLayoutTest {
    @Test void wqwDetailKeepsTheFullR1CaptionAnchoredToTheDetour() throws Exception {
        var document = new VisioDiagramService().convert(wqwGraph());
        var page = document.getPages().stream().filter(p -> p.isRelationshipDetail()
                && p.getConnects().stream().anyMatch(c -> c.getFromShape().equals("18") && c.getToShape().equals("30")))
                .findFirst().orElseThrow();
        var link = page.getConnects().stream().filter(c -> c.getFromShape().equals("18") && c.getToShape().equals("30"))
                .findFirst().orElseThrow();
        var from = page.getShapes().stream().filter(s -> s.getId().equals("18")).findFirst().orElseThrow();
        var to = page.getShapes().stream().filter(s -> s.getId().equals("30")).findFirst().orElseThrow();
        var box = link.getTextBox();
        assertThat(box.text()).contains("R1", "N18 → N30");
        assertThat(box.y()).isBetween(Math.min(from.getY(), to.getY()), Math.max(from.getY(), to.getY()));
        for (var card : page.getShapes()) {
            var bounds = new java.awt.geom.Rectangle2D.Double(card.getX() - card.getWidth()/2,
                    card.getY() - card.getHeight()/2, card.getWidth(), card.getHeight());
            assertThat(bounds.intersects(box.x() - box.width()/2, box.y() - box.height()/2, box.width(), box.height()))
                    .as("R1 detail caption covers Sheet%s", card.getId()).isFalse();
        }
        var route = new com.taxonomy.visio.VisioConnectionPoints.Columns(page.getShapes()).route(link, from, to);
        assertThat(route.sideClearance()).isNotNull();
        assertThat(box.x()).isEqualTo(route.sideLaneX());
        assertThat(route.endpoints().source().side()).isEqualTo(route.endpoints().target().side());
    }

    @Test void wqwDetailCaptionsClearLaterRailLabelsOnAllEightPages() throws Exception {
        var pages = new VisioDiagramService().convert(wqwGraph()).getPages().stream()
                .filter(com.taxonomy.visio.VisioPage::isRelationshipDetail).toList();
        assertThat(pages).hasSize(8);
        var collisions = new ArrayList<String>();
        for (var page : pages) {
            var links = page.getConnects();
            for (int i = 0; i < links.size(); i++) {
                var a = links.get(i).getTextBox();
                var box = new java.awt.geom.Rectangle2D.Double(a.x() - a.width()/2, a.y() - a.height()/2,
                        a.width(), a.height());
                for (var later : links.subList(i + 1, links.size())) {
                    var b = later.getTextBox();
                    if (box.intersects(b.x() - b.width()/2, b.y() - b.height()/2, b.width(), b.height()))
                        collisions.add(a.text().lines().findFirst().orElseThrow() + " / " + b.text().lines().findFirst().orElseThrow());
                }
            }
        }
        var page4 = pages.stream().filter(p -> p.getConnects().stream().anyMatch(c ->
                c.getFromShape().equals("13") && c.getToShape().equals("45"))).findFirst().orElseThrow();
        var r5 = page4.getConnects().stream().filter(c -> c.getFromShape().equals("13") && c.getToShape().equals("45"))
                .findFirst().orElseThrow();
        var from = page4.getShapes().stream().filter(card -> card.getId().equals("13")).findFirst().orElseThrow();
        var to = page4.getShapes().stream().filter(card -> card.getId().equals("45")).findFirst().orElseThrow();
        var route = new com.taxonomy.visio.VisioConnectionPoints.Columns(page4.getShapes()).route(r5, from, to);
        assertThat(r5.getTextBox().text()).contains("R5", "N13 → N45");
        assertThat(r5.getTextBox().x()).isEqualTo(route.sideLaneX());
        assertThat(collisions).as("WQW detail captions, including page 4 R5/R6 and R5/R7").isEmpty();
    }

    private static DiagramModel wqwGraph() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        try (var input = VisioImpactCaptionLayoutTest.class.getResourceAsStream("/archimate-v4/wqw-initial-geometry.json")) {
            return mapper.treeToValue(mapper.readTree(input).get("diagram"), DiagramModel.class);
        }
    }

    @Test void sparseOverviewRoutesPastInterveningCardAndKeepsTheCaptionOnEachStroke() throws Exception {
        var graph = new DiagramModel("Records", List.of(new DiagramNode("BP", "Process", "Business Processes", .8, true, 1),
                new DiagramNode("IP", "Record", "Information Products", .7, false, 2),
                new DiagramNode("UA", "Portal", "User Applications", .8, false, 3)),
                List.of(new DiagramEdge("a", "BP", "IP", "PRODUCES", .8), new DiagramEdge("b", "UA", "BP", "SUPPORTS", .7)), new DiagramLayout("LR", true));
        var document = new VisioDiagramService().convert(graph);
        var page = document.getPages().getFirst();
        var boxes = page.getConnects().stream().map(link -> link.getTextBox()).toList();
        assertThat(boxes).extracting(box -> box.text()).containsExactly("R1 PRODUCES", "R2 SUPPORTS");
        double strokeY = page.getShapes().getFirst().getY();
        assertThat(boxes.getFirst().y()).isEqualTo(strokeY);
        var middle = page.getShapes().get(1);
        var returning = page.getConnects().get(1);
        var route = new com.taxonomy.visio.VisioConnectionPoints.Columns(page.getShapes())
                .route(returning, page.getShapes().get(2), page.getShapes().getFirst());
        assertThat(route.lowerClearance()).isNotNull();
        assertThat(boxes.get(1).y()).isEqualTo(route.lowerLaneY());
        assertThat(boxes.get(1).y() + boxes.get(1).height() / 2).isLessThan(middle.getY() - middle.getHeight() / 2);
        var nativePage = VisioHandoffContractTest.parts(new VisioPackageBuilder().build(document)).get("visio/pages/page1.xml");
        assertThat(nativePage).contains("MIN(BeginY,EndY)", "Sheet.3!Connections.X3", "Sheet.1!Connections.X3");
    }

    @Test
    void impactCaptionsUseTheirOwnGeometryWhenOverviewContainersShiftTheOrigin() {
        var nodes = new ArrayList<DiagramNode>();
        for (int index = 0; index < 7; index++)
            nodes.add(new DiagramNode("c" + index, "Container " + index, "Layer", 0, false, 0, 0,
                    false, index == 0 ? null : "c" + (index - 1), true));
        nodes.add(new DiagramNode("leaf-a", "First selected leaf", "Capabilities", .8, false, 0, 1,
                true, "c6", false));
        nodes.add(new DiagramNode("leaf-b", "Second selected leaf", "Business Processes", .7, false, 0, 1,
                true, "c6", false));
        var graph = new DiagramModel("Nested selection", nodes,
                List.of(new DiagramEdge("edge", "leaf-a", "leaf-b", "SUPPORTS", .7)), new DiagramLayout("LR", true));
        var document = new VisioDiagramService().convert(graph);
        var overview = document.getPages().getFirst();
        var impact = document.getPages().get(1);
        var leaf = impact.getShapes().getFirst();
        var overviewLeaf = overview.getShapes().stream().filter(shape -> shape.getId().equals(leaf.getId()))
                .findFirst().orElseThrow();
        assertThat(overviewLeaf.getX()).isGreaterThan(leaf.getX());
        assertThat(impact.getShapes()).allSatisfy(shape -> assertThat(shape.getX()).isEqualTo(leaf.getX()));
        assertThat(impact.getConnects().getFirst().getTextBox().x()).isEqualTo(leaf.getX());
    }
}
