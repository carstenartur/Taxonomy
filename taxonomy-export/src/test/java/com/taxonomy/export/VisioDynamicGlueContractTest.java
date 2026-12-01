package com.taxonomy.export;

import com.taxonomy.diagram.VisioDrawingOptions;
import com.taxonomy.visio.VisioConnect;
import com.taxonomy.visio.VisioPageLayout;
import com.taxonomy.visio.VisioPage;
import com.taxonomy.visio.VisioShape;
import com.taxonomy.visio.converter.VisioPageContentsConverter;
import com.thoughtworks.xstream.XStream;
import com.thoughtworks.xstream.io.xml.XppDriver;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class VisioDynamicGlueContractTest {

    private static final String VISIO_NS =
            "http://schemas.microsoft.com/office/visio/2012/main";

    @Test
    void nativePointGlueUsesCanonicalRotatingTransformAndEditableRouting()
            throws Exception {
        VisioPage page = new VisioPage("1", "Architecture");
        page.getShapes().add(new VisioShape(
                "1", "Source", 1, 1, 2, 1, "Capability", false));
        page.getShapes().add(new VisioShape(
                "2", "Target", 4, 3, 2, 1, "Service", false));
        page.getConnects().add(new VisioConnect("1", "2", "SUPPORTS"));

        XStream xstream = new XStream(new XppDriver());
        xstream.setMode(XStream.NO_REFERENCES);
        xstream.alias("PageContents", VisioPage.class);
        xstream.registerConverter(new VisioPageContentsConverter());
        Document document = parse(xstream.toXML(page));

        Element connector = shapeById(document, "3");
        assertThat(cellValue(connector, "OneD")).isEqualTo("1");
        assertThat(cellValue(connector, "ObjType")).isEqualTo("2");
        assertThat(cellValue(connector, "GlueType")).isEqualTo("2");

        // Persisted values place the connector on the linked boundaries before
        // a consumer recalculates the connection-point dependencies.
        assertThat(cellValue(connector, "BeginX")).isEqualTo("2");
        assertThat(cellValue(connector, "BeginY")).isEqualTo("1");
        assertThat(cellValue(connector, "EndX")).isEqualTo("3");
        assertThat(cellValue(connector, "EndY")).isEqualTo("3");
        assertThat(cellValue(connector, "PinX")).isEqualTo("2.5");
        assertThat(cellValue(connector, "PinY")).isEqualTo("2");
        assertThat(cellValue(connector, "Width"))
                .isEqualTo("2.23606797749979");
        assertThat(cellValue(connector, "LocPinX"))
                .isEqualTo("1.118033988749895");
        assertThat(cellValue(connector, "Angle"))
                .isEqualTo("1.1071487177940904");

        assertThat(cellFormula(connector, "BeginX"))
                .isEqualTo("PAR(PNT(Sheet.1!Connections.X2,Sheet.1!Connections.Y2))");
        assertThat(cellFormula(connector, "BeginY"))
                .isEqualTo(cellFormula(connector, "BeginX"));
        assertThat(cellFormula(connector, "EndX"))
                .isEqualTo("PAR(PNT(Sheet.2!Connections.X1,Sheet.2!Connections.Y1))");
        assertThat(cellFormula(connector, "EndY"))
                .isEqualTo(cellFormula(connector, "EndX"));

        assertThat(cellFormula(connector, "PinX"))
                .isEqualTo("(BeginX+EndX)*0.5");
        assertThat(cellFormula(connector, "PinY"))
                .isEqualTo("(BeginY+EndY)*0.5");
        assertThat(cellFormula(connector, "Width"))
                .isEqualTo("SQRT((EndX-BeginX)^2+(EndY-BeginY)^2)");
        assertThat(cellValue(connector, "Height")).isEqualTo("0");
        assertThat(cellFormula(connector, "LocPinX")).isEqualTo("Width*0.5");
        assertThat(cellValue(connector, "LocPinY")).isEqualTo("0");
        assertThat(cellFormula(connector, "Angle"))
                .isEqualTo("ATAN2(EndY-BeginY,EndX-BeginX)");

        Element lineTo = geometryRow(connector, "LineTo");
        assertThat(cellFormula(lineTo, "X")).isEqualTo("Width");
        assertThat(cellValue(lineTo, "X"))
                .isEqualTo("2.23606797749979");
        assertThat(cellValue(lineTo, "Y")).isEqualTo("0");

        NodeList connects = document.getElementsByTagNameNS(VISIO_NS, "Connect");
        assertThat(connects.getLength()).isEqualTo(2);
        assertThat(connectAttributes(connects))
                .containsExactly(
                        "BeginX:1:Connections.X2",
                        "EndX:2:Connections.X1");
    }

    @Test
    void wqwSameColumnGeometryClearsForeignCardsAndKeepsBothDirectionsEditableAndOnPage() throws Exception {
        // Page 3 before document-wide magnification: the R1 endpoint and blocker IDs are native sheet IDs.
        for (boolean reversed : List.of(false, true)) {
            var page = new VisioPage("3", "Relationships");
            var ids = List.of("18", "20", "22", "25", "30", "40");
            for (int i = 0; i < ids.size(); i++)
                page.getShapes().add(new VisioShape(ids.get(i), ids.get(i), 2.2 + (i % 2) * 4,
                        9.4 - (i / 2) * 3.3, 3.2, 1.4, "Service", false));
            var source = reversed ? "30" : "18";
            var target = reversed ? "18" : "30";
            page.getConnects().add(new VisioConnect(source, target, "REALIZES"));
            page.getConnects().add(new VisioConnect("22", "40", "REALIZES"));
            page.getConnects().add(new VisioConnect("20", "25", "REALIZES"));
            page.getConnects().add(new VisioConnect("22", "25", "REALIZES"));
            var wall = new VisioDrawingOptions(VisioDrawingOptions.Mode.WALL, VisioDrawingOptions.Paper.A4, false, false, true);
            for (var layout : List.of(VisioPageLayout.of(page, null), VisioPageLayout.of(page, wall))) {
                var stream = new XStream(new XppDriver());
                stream.alias("PageContents", VisioPage.class);
                stream.registerConverter(new VisioPageContentsConverter(ExportTheme.defaults(), layout, null));
                var connector = shapeById(parse(stream.toXML(page)), "41");
                assertThat(cellFormula(connector, "BeginX")).contains("Sheet." + source + "!Connections.");
                assertThat(cellFormula(connector, "EndX")).contains("Sheet." + target + "!Connections.");
                var segments = new ArrayList<Line2D.Double>();
                var rows = connector.getElementsByTagNameNS(VISIO_NS, "Row");
                Point2D.Double previous = null;
                for (int r = 0; r < rows.getLength(); r++) {
                    var row = (Element) rows.item(r);
                    if (!"Geometry".equals(((Element) row.getParentNode()).getAttribute("N"))) continue;
                    var pt = pagePoint(connector, row, "X", "Y");
                    assertThat(pt.x).isBetween(0d, layout.width());
                    assertThat(pt.y).isBetween(0d, layout.height());
                    if (previous != null) segments.add(new Line2D.Double(previous, pt));
                    previous = pt;
                }
                for (var card : page.getShapes()) {
                    var box = new Rectangle2D.Double(layout.x(card.getX() - card.getWidth()/2) + .001,
                            layout.y(card.getY() - card.getHeight()/2) + .001, layout.length(card.getWidth()) - .002,
                            layout.length(card.getHeight()) - .002);
                    assertThat(segments).as("R1 crosses Sheet%s", card.getId()).noneMatch(box::intersectsLine);
                }
                assertThat(segments).hasSizeGreaterThan(1);
                var caption = pagePoint(connector, connector, "TxtPinX", "TxtPinY");
                assertThat(segments).anyMatch(segment -> segment.ptSegDist(caption) < .001);
                var firstBend = geometryRow(connector, "LineTo");
                assertThat(cellFormula(firstBend, "X")).contains("Angle");
                assertThat(cellFormula(firstBend, "Y")).contains("Angle");
            }
        }
    }

    @Test
    void posterFitIncludesTheOuterLaneEvenWhenItHasNoCaption() throws Exception {
        var page = new VisioPage("1", "Wide cards");
        for (int row = 0; row < 3; row++)
            page.getShapes().add(new VisioShape(Integer.toString(row + 1), "Card", 8, 1 + row * 1.4,
                    14, .9, "Service", false));
        page.getConnects().add(new VisioConnect("1", "3", ""));
        var options = new VisioDrawingOptions(VisioDrawingOptions.Mode.WALL, VisioDrawingOptions.Paper.A4, false, false, false);
        var layout = VisioPageLayout.of(page, options);
        var stream = new XStream(new XppDriver());
        stream.alias("PageContents", VisioPage.class);
        stream.registerConverter(new VisioPageContentsConverter(ExportTheme.defaults(), layout, options));
        var connector = shapeById(parse(stream.toXML(page)), "4");
        var bend = pagePoint(connector, geometryRow(connector, "LineTo"), "X", "Y");
        double margin = layout.height() * .03;
        assertThat(bend.x).isBetween(margin - .00001, layout.width() - margin + .00001);
        assertThat(bend.x < layout.x(1) || bend.x > layout.x(15)).isTrue();
    }

    private static Point2D.Double pagePoint(Element connector, Element row, String xName, String yName) {
        double angle = Double.parseDouble(cellValue(connector, "Angle"));
        double x = Double.parseDouble(cellValue(row, xName)), y = Double.parseDouble(cellValue(row, yName));
        return new Point2D.Double(Double.parseDouble(cellValue(connector, "BeginX")) + x * Math.cos(angle) - y * Math.sin(angle),
                Double.parseDouble(cellValue(connector, "BeginY")) + x * Math.sin(angle) + y * Math.cos(angle));
    }

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(
                "http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature(
                "http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature(
                "http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(
                xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static Element shapeById(Document document, String id) {
        NodeList shapes = document.getElementsByTagNameNS(VISIO_NS, "Shape");
        for (int index = 0; index < shapes.getLength(); index++) {
            Element shape = (Element) shapes.item(index);
            if (id.equals(shape.getAttribute("ID"))) {
                return shape;
            }
        }
        throw new AssertionError("Missing shape " + id);
    }

    private static Element geometryRow(Element shape, String type) {
        NodeList rows = shape.getElementsByTagNameNS(VISIO_NS, "Row");
        for (int index = 0; index < rows.getLength(); index++) {
            Element row = (Element) rows.item(index);
            if (type.equals(row.getAttribute("T"))) {
                return row;
            }
        }
        throw new AssertionError("Missing geometry row " + type);
    }

    private static String cellValue(Element parent, String name) {
        return cell(parent, name).getAttribute("V");
    }

    private static String cellFormula(Element parent, String name) {
        return cell(parent, name).getAttribute("F");
    }

    private static Element cell(Element parent, String name) {
        NodeList cells = parent.getElementsByTagNameNS(VISIO_NS, "Cell");
        for (int index = 0; index < cells.getLength(); index++) {
            Element cell = (Element) cells.item(index);
            if (name.equals(cell.getAttribute("N"))) {
                return cell;
            }
        }
        throw new AssertionError("Missing cell " + name);
    }

    private static List<String> connectAttributes(NodeList connects) {
        List<String> values = new ArrayList<>();
        for (int index = 0; index < connects.getLength(); index++) {
            Element connect = (Element) connects.item(index);
            values.add(connect.getAttribute("FromCell")
                    + ":" + connect.getAttribute("ToSheet")
                    + ":" + connect.getAttribute("ToCell"));
        }
        return values;
    }
}
