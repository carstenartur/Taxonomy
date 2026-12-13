package com.taxonomy.export;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taxonomy.diagram.DiagramCanonicalEvidence;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramRelationMetadata;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.diagram.DiagramSceneEdge;
import com.taxonomy.diagram.DiagramSceneNode;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DiagramEdgeRoutingTest {
    @Test void recordedWqwCaptionsRemainVisibleAndClearOfAllForeignStrokesInEitherOrder() throws Exception {
        var mapper = new ObjectMapper();
        DiagramModel graph;
        try (var input = getClass().getResourceAsStream("/archimate-v4/wqw-initial-geometry.json")) {
            graph = mapper.treeToValue(mapper.readTree(input).get("diagram"), DiagramModel.class);
        }
        var layout = new LayeredDiagramLayoutService().layout(graph);
        var proposed = new DiagramRelationMetadata(null, RelationOrigin.LLM_SUPPORTED, null, null, null, null, null, List.of());
        var edges = layout.edges().stream().map(e -> new DiagramSceneEdge(e.id(), e.sourceId(), e.targetId(),
                e.relationType(), e.relevance(), e.relationCategory(), e.sourceX(), e.sourceY(), e.targetX(),
                e.targetY(), proposed)).toList();
        assertThat(edges).hasSize(29);
        var localizedTypes = Map.of("REALIZES", "wird realisiert durch", "CONSUMES", "nutzt als Eingabe", "SUPPORTS", "unterstützt");
        for (var order : List.of(edges, edges.reversed())) {
            var scene = new DiagramScene(layout.title(), layout.width(), layout.height(), layout.direction(), layout.nodes(), order);
            String svg = new SvgDiagramRenderer().render(scene, Map.of(), Map.of(), Locale.GERMAN);
            var paths = svgPaths(svg);
            var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(svg)));
            var groups = doc.getElementsByTagName("g");
            var captionBoxes = new ArrayList<Rectangle2D>();
            int owner = 0;
            for (int g = 0; g < groups.getLength(); g++) {
                var group = (Element) groups.item(g);
                if (!"architecture-edge".equals(group.getAttribute("class"))) continue;
                var edge = order.get(owner);
                assertThat(group.getAttribute("data-edge-id")).isEqualTo(edge.id());
                assertDirectedClear(paths.get(owner), scene, edge);
                var labels = group.getElementsByTagName("text");
                var caption = new StringBuilder();
                for (int l = 0; l < labels.getLength(); l++) {
                    var label = (Element) labels.item(l);
                    caption.append(label.getTextContent()).append(' ');
                    var metrics = new Font("Arial", Font.PLAIN, 11).getStringBounds(label.getTextContent(),
                            new FontRenderContext(null, true, true));
                    double x = Double.parseDouble(label.getAttribute("x")), y = Double.parseDouble(label.getAttribute("y"));
                    double width = Double.parseDouble(label.getAttribute("textLength"));
                    var box = new Rectangle2D.Double(x - width / 2, y + metrics.getY(), width, metrics.getHeight());
                    assertCaptionClearsCards(scene, box);
                    for (var previous : captionBoxes) {
                        if (box.getMinY() >= previous.getMaxY() || box.getMaxY() <= previous.getMinY()) continue;
                        double gap = Math.max(box.getMinX() - previous.getMaxX(), previous.getMinX() - box.getMaxX());
                        // Centers and textLength are each rounded to hundredths in the SVG.
                        assertThat(gap).as("readable separation beside %s", edge.id()).isGreaterThanOrEqualTo(4 - .015);
                    }
                    captionBoxes.add(box);
                    // Even the outer candidate band stays within two measured lines of its own path.
                    double reach = 2 * box.height + 4.02;
                    var nearby = new Rectangle2D.Double(box.x - reach, box.y - reach,
                            box.width + 2 * reach, box.height + 2 * reach);
                    var ownPath = paths.get(owner);
                    assertThat(java.util.stream.IntStream.range(1, ownPath.size()).anyMatch(i -> nearby.intersectsLine(
                            ownPath.get(i-1).x, ownPath.get(i-1).y, ownPath.get(i).x, ownPath.get(i).y)))
                            .as("caption stays beside %s", edge.id()).isTrue();
                    for (int other = 0; other < paths.size(); other++) {
                        var path = paths.get(other);
                        var ink = .6 + .9 * Math.max(0, order.get(other).relevance());
                        var clear = new Rectangle2D.Double(box.x - ink, box.y - ink, box.width + 2 * ink, box.height + 2 * ink);
                        for (int i = 1; i < path.size(); i++)
                            assertThat(clear.intersectsLine(path.get(i-1).x, path.get(i-1).y, path.get(i).x, path.get(i).y))
                                    .as("%s crosses %s label %s at %s, segment %s %s", order.get(other).id(), edge.id(), label.getTextContent(), box, path.get(i - 1), path.get(i)).isFalse();
                    }
                }
                assertThat(group.getElementsByTagName("title").item(0).getTextContent()).contains(edge.relationType());
                assertThat(caption.toString()).contains(localizedTypes.get(edge.relationType()), "KI-Vorschlag");
                owner++;
            }
            assertThat(owner).isEqualTo(29);
        }
    }

    @Test void crowdedConnectorsGetDistinctReadableReferencesAndADirectedKey() throws Exception {
        var nodes = new ArrayList<DiagramSceneNode>();
        var edges = new ArrayList<DiagramSceneEdge>();
        for (int i = 0; i < 3; i++) {
            nodes.add(card("from-" + i, 52, 52 + i * 116));
            nodes.add(card("to-" + i, 326, 52 + i * 116));
        }
        for (int from = 0; from < 3; from++) {
            for (int to = 0; to < 3; to++) {
                var source = nodes.get(2 * from);
                var target = nodes.get(2 * to + 1);
                edges.add(new DiagramSceneEdge(source.id() + "-" + target.id(), source.id(), target.id(),
                        "REQUIRES", .6, "impact", source.x() + source.width(), source.y() + 41, target.x(), target.y() + 41));
            }
        }
        for (var order : List.of(edges, edges.reversed())) {
            var scene = new DiagramScene("Services", 760, 420, "LR", nodes, order);
            var svg = new SvgDiagramRenderer().render(scene);
            var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(svg)));
            var paths = svgPaths(svg);
            var xpath = javax.xml.xpath.XPathFactory.newInstance().newXPath();
            var boxes = new ArrayList<Rectangle2D>();
            var markedEdges = new java.util.HashSet<String>();
            var groups = doc.getElementsByTagName("g");
            for (int i = 0; i < groups.getLength(); i++) {
                var group = (Element) groups.item(i);
                if (!"edge-marker".equals(group.getAttribute("class"))) continue;
                var ref = Integer.parseInt(group.getElementsByTagName("text").item(0).getTextContent());
                var edge = edges.get(ref - 1);
                assertThat(group.getAttribute("data-edge-id")).isEqualTo(edge.id());
                assertThat(markedEdges.add(edge.id())).isTrue();
                var key = (Element) xpath.evaluate("//*[@id='key-" + ref + "']", doc, javax.xml.xpath.XPathConstants.NODE);
                assertThat(key).isNotNull();
                assertThat(key.getTextContent()).contains(edge.sourceId() + " → " + edge.targetId(), "REQUIRES");
                var rect = (Element) group.getElementsByTagName("rect").item(0);
                var box = new Rectangle2D.Double(Double.parseDouble(rect.getAttribute("x")), Double.parseDouble(rect.getAttribute("y")),
                        Double.parseDouble(rect.getAttribute("width")), Double.parseDouble(rect.getAttribute("height")));
                assertCaptionClearsCards(scene, box);
                assertThat(boxes).noneMatch(box::intersects);
                boxes.add(box);
                for (int other = 0; other < order.size(); other++) {
                    if (edge.equals(order.get(other))) continue;
                    var path = paths.get(other);
                    for (int k = 1; k < path.size(); k++) {
                        assertThat(box.intersectsLine(new java.awt.geom.Line2D.Double(path.get(k - 1), path.get(k)))).isFalse();
                    }
                }
            }
            assertThat(markedEdges).containsExactlyInAnyOrderElementsOf(edges.stream().map(DiagramSceneEdge::id).toList());
        }
    }

    @Test void retainedA1SvgShowsTheDirectedConnectorInFrontOfNoCard() throws Exception {
        var scene = a1(0, 1458);
        var svg = new SvgDiagramRenderer().render(scene);
        var paths = svgPaths(svg);
        assertDirectedClear(paths.getFirst(), scene, scene.edges().getFirst());
        assertThat(svg).contains("data-node-id=\"CI-1047\" transform=\"translate(906.00,400.00)\"", "marker-end=");
    }

    @Test void singlePdfPanelRoutesA1GeometryAroundTheIntermediateCard() throws Exception {
        // Translate the same three cards into one readable A3 panel.
        var scene = a1(524, 934);
        var edge = scene.edges().getFirst();
        try (var pdf = Loader.loadPDF(new ArchitecturePdfRenderer().render(scene, "Retained A1 geometry"))) {
            double originX = PdfDiagramPages.PAGE_MARGIN;
            double originY = PdfDiagramPages.PAGE_HEIGHT - PdfDiagramPages.PAGE_MARGIN - PdfDiagramPages.HEADER_HEIGHT;
            var tokens = new PDFStreamParser(pdf.getPage(0)).parse();
            var path = new ArrayList<Point2D.Double>();
            boolean cleared = false;
            for (int i = 2; i < tokens.size(); i++) {
                if (!(tokens.get(i) instanceof Operator operation)) continue;
                if ("S".equals(operation.getName()) && !path.isEmpty()) {
                    assertDirectedClear(path, scene, edge);
                    cleared = true;
                    break;
                }
                if (!"m".equals(operation.getName()) && !"l".equals(operation.getName())) continue;
                double x = ((COSNumber) tokens.get(i - 2)).floatValue() - originX;
                double y = originY - ((COSNumber) tokens.get(i - 1)).floatValue();
                if ("m".equals(operation.getName()) && Math.abs(x - edge.sourceX()) < .01
                        && Math.abs(y - edge.sourceY()) < .01 || "l".equals(operation.getName()) && !path.isEmpty())
                    path.add(new Point2D.Double(x, y));
            }
            assertThat(cleared).as("directed stroked connector on the first panel").isTrue();
        }
    }

    @Test void safeStraightSvgRetainsItsOriginalPortsAndLine() {
        var source = card("source", 52, 52);
        var target = card("target", 382, 52);
        var edge = new DiagramSceneEdge("clear", source.id(), target.id(), "SUPPORTS", .7, "impact", 290, 93, 382, 93);
        var scene = new DiagramScene("Clear", 760, 420, "LR", List.of(source, target), List.of(edge));
        assertThat(new SvgDiagramRenderer().render(scene))
                .contains("<line x1=\"290.00\" y1=\"93.00\" x2=\"382.00\" y2=\"93.00\"");
    }

    @Test void admbwDeliveryViewLabelsItsDirectRelationshipClearOfAllFourCards() throws Exception {
        var target = card("admbw-native-a8cd1f93-21d8-4d8f-8904-e2071eaaf431", 52, 110);
        var upper = card("admbw-constraint-d898e450629d458f576bff712d9adc7168ff7a55842695d147f2a8cc4d6cc7d4", 382, 52);
        var lower = card("admbw-native-59f81f16-da5f-4339-8efe-129b58c43df3", 382, 168);
        var source = card("arch-e03f6ff6-005a-5b6d-81f5-e74c28c019a9", 712, 110);
        String id = source.id() + " FULFILLS " + target.id();
        var edge = new DiagramSceneEdge(id, source.id(), target.id(), "FULFILLS", 0, "impact", 712, 151, 290, 151);
        var scene = new DiagramScene("ADMBw-Liefersicht", 1002, 420, "LR", List.of(target, upper, lower, source), List.of(edge));
        var evidence = new DiagramCanonicalEvidence("delivery", List.of(),
                Map.of(id, new DiagramCanonicalEvidence.Relationship("accepted", null, null)));
        var svg = new SvgDiagramRenderer().renderCanonical(scene, evidence, Locale.GERMAN);
        var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(svg)));
        var edgeGroup = (Element) doc.getElementsByTagName("line").item(0).getParentNode();
        var labels = edgeGroup.getElementsByTagName("text");
        var values = new ArrayList<String>();
        for (int i = 0; i < labels.getLength(); i++) {
            var label = (Element) labels.item(i);
            values.add(label.getTextContent());
            double width = Double.parseDouble(label.getAttribute("textLength"));
            var glyphs = new Font("Arial", Font.PLAIN, 11).getStringBounds(label.getTextContent(),
                    new FontRenderContext(null, true, true));
            var box = new Rectangle2D.Double(Double.parseDouble(label.getAttribute("x")) - width / 2,
                    Double.parseDouble(label.getAttribute("y")) + glyphs.getY(), width, glyphs.getHeight());
            assertCaptionClearsCards(scene, box);
        }
        assertThat(values).containsExactly("erfüllt", "akzeptiert");

        try (var pdf = Loader.loadPDF(new ArchitecturePdfRenderer().renderCanonical(scene, "", evidence, Locale.GERMAN))) {
            var stripper = new PDFTextStripper() {
                @Override protected void writeString(String value, List<TextPosition> positions) throws java.io.IOException {
                    if (value.contains("erfüllt")) {
                        for (var glyph : positions) {
                            double x = glyph.getXDirAdj() - PdfDiagramPages.PAGE_MARGIN;
                            double baseline = glyph.getYDirAdj() - PdfDiagramPages.PAGE_MARGIN - PdfDiagramPages.HEADER_HEIGHT;
                            assertCaptionClearsCards(scene, new Rectangle2D.Double(x, baseline - glyph.getHeightDir(),
                                    glyph.getWidthDirAdj(), glyph.getHeightDir()));
                        }
                    }
                    super.writeString(value, positions);
                }
            };
            stripper.setEndPage(1);
            assertThat(stripper.getText(pdf)).contains("erfüllt · akzeptiert");
        }
    }

    private static void assertCaptionClearsCards(DiagramScene scene, Rectangle2D box) {
        for (var node : scene.nodes())
            assertThat(box.intersects(node.x(), node.y(), node.width(), node.height()))
                    .as("caption %s overlaps card %s", box, node.id()).isFalse();
    }

    @Test void verticalLoopAndParallelSvgLinksRetainTheirPortsAndAvoidTheCards() throws Exception {
        var top = card("top", 52, 52);
        var middle = card("middle", 52, 168);
        var bottom = card("bottom", 52, 284);
        var edges = List.of(
                new DiagramSceneEdge("vertical", "top", "bottom", "SUPPORTS", .7, "impact", 290, 93, 52, 325),
                new DiagramSceneEdge("parallel", "top", "bottom", "SUPPORTS", .7, "impact", 290, 93, 52, 325),
                new DiagramSceneEdge("loop", "middle", "middle", "SUPPORTS", .7, "impact", 290, 209, 52, 209));
        var scene = new DiagramScene("Stacked", 760, 420, "LR", List.of(top, middle, bottom), edges);
        var paths = svgPaths(new SvgDiagramRenderer().render(scene));
        for (int i = 0; i < paths.size(); i++) assertDirectedClear(paths.get(i), scene, edges.get(i));
        assertThat(paths.getFirst()).isNotEqualTo(paths.get(1));
    }

    @Test void adjacentDetourCaptionsDoNotOverprintAndAllRelationsKeepTheirInventoryEntries() throws Exception {
        var original = a1(0, 1458);
        var edges = List.of(
                new DiagramSceneEdge("e1", "CI-1151", "BP-2125", "SUPPORTS", .7, "impact", 1168, 441, 814, 441),
                new DiagramSceneEdge("e2", "CI-1151", "BP-2125", "USES", .7, "impact", 1168, 441, 814, 441),
                new DiagramSceneEdge("e3", "CI-1151", "BP-2125", "REQUIRES", .7, "impact", 1168, 441, 814, 441));
        var scene = new DiagramScene(original.title(), original.width(), original.height(), "LR", original.nodes(), edges);
        var svg = new SvgDiagramRenderer().render(scene);
        var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(svg)));
        var texts = doc.getElementsByTagName("text");
        var boxes = new ArrayList<Rectangle2D>();
        var font = new Font("Arial", Font.PLAIN, 11);
        var fontContext = new FontRenderContext(null, true, true);
        for (int i = 0; i < texts.getLength(); i++) {
            var text = (Element) texts.item(i);
            if (!(text.getParentNode() instanceof Element parent) || !"architecture-edge".equals(parent.getAttribute("class"))) continue;
            var measured = font.getStringBounds(text.getTextContent(), fontContext);
            double x = Double.parseDouble(text.getAttribute("x")), y = Double.parseDouble(text.getAttribute("y"));
            var box = new Rectangle2D.Double(x - measured.getWidth() / 2, y + measured.getY(),
                    measured.getWidth(), measured.getHeight());
            assertThat(boxes).noneMatch(box::intersects);
            boxes.add(box);
        }
        assertThat(boxes).isNotEmpty();
        assertThat(svgPaths(svg)).hasSize(3);
        assertThat(svg).contains("e1 | CI-1151", "e2 | CI-1151", "e3 | CI-1151");
    }

    @Test void oppositeDirectedRelationshipsBetweenDifferentEndpointsUseDistinctTracksAndCaptions() throws Exception {
        var nodes = List.of(card("left", 52, 168), card("left-inner", 382, 168),
                card("intermediate", 712, 168), card("right-inner", 1042, 168), card("right", 1372, 168));
        var edges = List.of(
                new DiagramSceneEdge("outer", "left", "right", "SUPPORTS", .7, "impact", 290, 209, 1372, 209),
                new DiagramSceneEdge("inner", "right-inner", "left-inner", "FULFILLS", .7, "impact", 1042, 209, 620, 209));
        var scene = new DiagramScene("Distinct relationships", 1662, 420, "LR", nodes, edges);
        String svg = new SvgDiagramRenderer().render(scene);
        var paths = svgPaths(svg);
        assertDirectedClear(paths.get(0), scene, edges.get(0));
        assertDirectedClear(paths.get(1), scene, edges.get(1));
        assertThat(Math.abs(paths.get(0).get(2).y - paths.get(1).get(2).y)).isGreaterThanOrEqualTo(8);
        assertThat(svg).contains(">SUPPORTS · ", ">FULFILLS · ");
    }

    @Test void crossPagePdfShowsDirectionAndLinksToBothEndpointPanelsAndInventory() throws Exception {
        var source = new DiagramSceneNode("SOURCE", "Named source service", "Service", .7, false, 2, 0,
                false, null, false, 80, 100, 238, 82);
        var target = new DiagramSceneNode("TARGET", "Named target capability", "Capability", .7, false, 2, 0,
                false, null, false, 1320, 100, 238, 82);
        var edge = new DiagramSceneEdge("cross", "SOURCE", "TARGET", "FULFILLS", .7, "impact", 318, 141, 1320, 141);
        var scene = new DiagramScene("Cross-page architecture", 1610, 420, "LR", List.of(source, target), List.of(edge));
        var evidence = new DiagramCanonicalEvidence(null, List.of(),
                Map.of(edge.id(), new DiagramCanonicalEvidence.Relationship("accepted", null, null)));
        try (var pdf = Loader.loadPDF(new ArchitecturePdfRenderer().renderCanonical(scene, "", evidence, Locale.GERMAN))) {
            for (int panel = 0; panel < 2; panel++) {
                var stripper = new PDFTextStripper();
                stripper.setStartPage(panel + 1);
                stripper.setEndPage(panel + 1);
                assertThat(stripper.getText(pdf)).contains("Named source service", "Named target capability", "D1 · SOURCE", "D2 · TARGET",
                        "erfüllt · akzeptiert", "Beziehungsinventar öffnen");
                var links = pdf.getPage(panel).getAnnotations();
                assertThat(links).hasSize(2);
                var destinations = new ArrayList<Integer>();
                for (var annotation : links) {
                    var link = (PDAnnotationLink) annotation;
                    var action = (PDActionGoTo) link.getAction();
                    destinations.add(((PDPageDestination) action.getDestination()).retrievePageNumber());
                }
                assertThat(destinations).containsExactlyInAnyOrder(1 - panel, 2);
            }
        }
    }

    @Test void fullRelevanceDetourArrowFitsItsApproachInTheTwentyFourUnitGutter() throws Exception {
        var target = card("target", 52, 168);
        var adjacent = card("adjacent", 314, 168);
        var source = card("source", 576, 168);
        var edge = new DiagramSceneEdge("e1", source.id(), target.id(), "SUPPORTS", 1, "impact", 576, 209, 290, 209);
        var scene = new DiagramScene("Narrow gutter", 866, 420, "LR", List.of(source, adjacent, target), List.of(edge));
        String svg = new SvgDiagramRenderer().render(scene);
        var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(svg)));
        var polyline = (Element) doc.getElementsByTagName("polyline").item(0);
        var markers = doc.getElementsByTagName("marker");
        String id = polyline.getAttribute("marker-end").replace("url(#", "").replace(")", "");
        Element marker = null;
        for (int i = 0; i < markers.getLength(); i++) {
            var candidate = (Element) markers.item(i);
            if (id.equals(candidate.getAttribute("id"))) marker = candidate;
        }
        assertThat(marker).isNotNull();
        double scale = "userSpaceOnUse".equals(marker.getAttribute("markerUnits")) ? 1
                : Double.parseDouble(polyline.getAttribute("stroke-width"));
        double arrowExtent = Double.parseDouble(marker.getAttribute("refX")) * scale;
        var path = svgPaths(svg).getFirst();
        double approachLength = path.getLast().distance(path.get(path.size() - 2));
        assertThat(arrowExtent).as("arrow head stays in the final route leg").isLessThanOrEqualTo(approachLength);
    }

    private static DiagramScene a1(double offsetX, double width) {
        var source = card("CI-1151", 1168 - offsetX, 400);
        var target = card("BP-2125", 576 - offsetX, 400);
        var intermediate = card("CI-1047", 906 - offsetX, 400);
        var edge = new DiagramSceneEdge("e1", source.id(), target.id(), "SUPPORTS", .7, "impact",
                1168 - offsetX, 441, 814 - offsetX, 441);
        return new DiagramScene("Retained A1 geometry", width, 650, "LR",
                List.of(source, target, intermediate), List.of(edge));
    }

    private static DiagramSceneNode card(String id, double x, double y) {
        return new DiagramSceneNode(id, id, "COI Services", .7, false, 2, 0,
                false, null, false, x, y, 238, 82);
    }

    private static List<List<Point2D.Double>> svgPaths(String svg) throws Exception {
        var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(svg)));
        var groups = doc.getElementsByTagName("g");
        var result = new ArrayList<List<Point2D.Double>>();
        for (int i = 0; i < groups.getLength(); i++) {
            var group = (Element) groups.item(i);
            if (!"architecture-edge".equals(group.getAttribute("class"))) continue;
            var polyline = (Element) group.getElementsByTagName("polyline").item(0);
            if (polyline != null) {
                assertThat(polyline.getAttribute("marker-end")).startsWith("url(#arrow-");
                result.add(Arrays.stream(polyline.getAttribute("points").split(" ")).map(pair -> {
                    var values = pair.split(",");
                    return new Point2D.Double(Double.parseDouble(values[0]), Double.parseDouble(values[1]));
                }).toList());
            } else {
                var line = (Element) group.getElementsByTagName("line").item(0);
                result.add(List.of(point(line, "1"), point(line, "2")));
            }
        }
        return result;
    }

    private static Point2D.Double point(Element line, String suffix) {
        return new Point2D.Double(Double.parseDouble(line.getAttribute("x" + suffix)),
                Double.parseDouble(line.getAttribute("y" + suffix)));
    }

    private static void assertDirectedClear(List<Point2D.Double> path, DiagramScene scene, DiagramSceneEdge edge) {
        assertThat(path.getFirst().distance(edge.sourceX(), edge.sourceY())).isLessThan(.01);
        assertThat(path.getLast().distance(edge.targetX(), edge.targetY())).isLessThan(.01);
        for (var node : scene.nodes()) {
            var interior = new Rectangle2D.Double(node.x() + .25, node.y() + .25, node.width() - .5, node.height() - .5);
            for (int index = 1; index < path.size(); index++)
                assertThat(interior.intersectsLine(path.get(index - 1).x, path.get(index - 1).y,
                        path.get(index).x, path.get(index).y)).as("connector crosses %s", node.id()).isFalse();
        }
        assertThat(path).allMatch(point -> point.x >= 0 && point.x <= scene.width() && point.y >= 0 && point.y <= scene.height());
    }
}
