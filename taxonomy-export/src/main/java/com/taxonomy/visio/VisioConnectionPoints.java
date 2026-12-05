package com.taxonomy.visio;

import java.awt.geom.Line2D;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Native side ports and their cached page coordinates. Port rows are zero-based in XML. */
public final class VisioConnectionPoints {
    private VisioConnectionPoints() { }

    public enum Side {
        LEFT(1, 0, .5), RIGHT(2, 1, .5), BOTTOM(3, .5, 0), TOP(4, .5, 1);
        private final int number;
        private final double xFraction;
        private final double yFraction;
        Side(int number, double xFraction, double yFraction) {
            this.number = number; this.xFraction = xFraction; this.yFraction = yFraction;
        }
        public int number() { return number; }
        public double xFraction() { return xFraction; }
        public double yFraction() { return yFraction; }
        public Side opposite() { return switch (this) { case LEFT -> RIGHT; case RIGHT -> LEFT; case BOTTOM -> TOP; case TOP -> BOTTOM; }; }
    }

    public record Point(Side side, double x, double y) {
        public String formula(String shapeId) {
            return "PAR(PNT(Sheet." + shapeId + "!Connections.X" + side.number()
                    + ",Sheet." + shapeId + "!Connections.Y" + side.number() + "))";
        }
    }

    public record Endpoints(Point source, Point target) {
        public double length() { return Math.hypot(target.x() - source.x(), target.y() - source.y()); }
    }

    /** Native orthogonal lanes expressed relative to the glued endpoints. */
    public record Route(Endpoints endpoints, Double gutterFraction, Double lowerClearance, Double sideClearance) {
        public Route(Endpoints endpoints, Double gutterFraction) { this(endpoints, gutterFraction, null, null); }
        public Route(Endpoints endpoints, Double gutterFraction, Double lowerClearance) {
            this(endpoints, gutterFraction, lowerClearance, null);
        }
        public double sideLaneX() {
            double x = sideClearance > 0 ? Math.max(endpoints.source().x(), endpoints.target().x())
                    : Math.min(endpoints.source().x(), endpoints.target().x());
            return x + sideClearance;
        }
        public double lowerLaneY() {
            return Math.min(endpoints.source().y(), endpoints.target().y()) - lowerClearance;
        }
    }

    /** Bounds shared by every shape in a layout column, including wider siblings. */
    public static final class Columns {
        private final NavigableMap<Double, Column> columns = new TreeMap<>();

        private final boolean sparse;

        public Columns(List<VisioShape> shapes) {
            int nodes = 0;
            for (var shape : shapes) {
                if (!VisioNativeShape.isPresentationOnly(shape) && !VisioNativeShape.isContainer(shape)) {
                    columns.computeIfAbsent(shape.getX(), ignored -> new Column(shape.getX())).add(shape);
                    nodes++;
                }
            }
            sparse = nodes <= 12;
        }

        public Route route(VisioConnect link, VisioShape source, VisioShape target) {
            var direct = new Route(between(source, target), null);
            double left = Math.min(source.getX(), target.getX());
            double right = Math.max(source.getX(), target.getX());
            var leftColumn = columns.get(left);
            if (left == right && source != target && leftColumn != null
                    && !VisioNativeShape.isContainer(source) && !VisioNativeShape.isContainer(target)
                    && leftColumn.obstructs(direct.endpoints(), source, target)) {
                // Use the gutter alongside the full column, including siblings wider than the endpoints.
                for (var side : List.of(Side.RIGHT, Side.LEFT)) {
                    boolean rightward = side == Side.RIGHT;
                    double boundary = left + (rightward ? leftColumn.halfWidth : -leftColumn.halfWidth);
                    var neighbor = rightward ? columns.higherEntry(left) : columns.lowerEntry(left);
                    double clearance = .4;
                    if (neighbor != null) {
                        double gap = Math.abs(neighbor.getKey() - left) - leftColumn.halfWidth - neighbor.getValue().halfWidth;
                        if (gap <= 0) continue;
                        clearance = Math.min(clearance, gap / 2);
                    }
                    var ends = new Endpoints(point(source, side), point(target, side));
                    double lane = boundary + (rightward ? clearance : -clearance);
                    double port = rightward ? Math.max(ends.source().x(), ends.target().x())
                            : Math.min(ends.source().x(), ends.target().x());
                    return new Route(ends, null, null, lane - port);
                }
            }
            if (sparse && left < right && source.getY() == target.getY() && leftColumn != null
                    && columns.containsKey(right) && !VisioNativeShape.isContainer(source) && !VisioNativeShape.isContainer(target)) {
                var span = columns.subMap(left, true, right, true).values();
                if (span.size() > 2 && span.stream().allMatch(column -> column.rows.firstKey() >= source.getY())
                        && span.stream().anyMatch(column -> column.obstructs(direct.endpoints(), source, target))) {
                    var ends = new Endpoints(point(source, Side.BOTTOM), point(target, Side.BOTTOM));
                    double lane = span.stream().mapToDouble(column -> column.rows.firstKey() - column.halfHeight)
                            .min().orElseThrow() - .4;
                    if (lane >= .35)
                        return new Route(ends, null, Math.min(ends.source().y(), ends.target().y()) - lane);
                }
            }
            if (leftColumn == null || !Double.valueOf(right).equals(columns.higherKey(left))
                    || source.getY() == target.getY() || VisioNativeShape.isContainer(source)
                    || VisioNativeShape.isContainer(target)) return direct;

            var rightColumn = columns.get(right);
            double start = left + leftColumn.halfWidth;
            double end = right - rightColumn.halfWidth;
            if (start >= end) return direct;
            boolean hierarchy = VisioProperty.text("DECISION_HIERARCHY").equals(link.getProperties().get("taxonomy.type"));
            if (!hierarchy && !leftColumn.obstructs(direct.endpoints(), source, target)
                    && !rightColumn.obstructs(direct.endpoints(), source, target)) return direct;

            Side side = source.getX() == left ? Side.RIGHT : Side.LEFT;
            var endpoints = new Endpoints(point(source, side), point(target, side.opposite()));
            double fraction = ((start + end) / 2 - endpoints.source().x())
                    / (endpoints.target().x() - endpoints.source().x());
            return new Route(endpoints, fraction);
        }

        private static final class Column {
            private final NavigableMap<Double, List<VisioShape>> rows = new TreeMap<>();
            private final double x;
            private double halfWidth;
            private double halfHeight;

            Column(double x) { this.x = x; }

            void add(VisioShape shape) {
                halfWidth = Math.max(halfWidth, shape.getWidth() / 2);
                halfHeight = Math.max(halfHeight, shape.getHeight() / 2);
                rows.computeIfAbsent(shape.getY(), ignored -> new ArrayList<>()).add(shape);
            }

            boolean obstructs(Endpoints edge, VisioShape source, VisioShape target) {
                var begin = edge.source();
                var end = edge.target();
                // Search only rows traversed while the direct line is inside this column.
                double dx = end.x() - begin.x();
                double a = (x - halfWidth - begin.x()) / dx;
                double b = (x + halfWidth - begin.x()) / dx;
                double first = Math.max(0, Math.min(a, b));
                double last = Math.min(1, Math.max(a, b));
                if (first >= last) return false;
                double dy = end.y() - begin.y();
                double firstY = begin.y() + first * dy;
                double lastY = begin.y() + last * dy;
                double bottom = Math.min(firstY, lastY) - halfHeight;
                double top = Math.max(firstY, lastY) + halfHeight;
                var line = new Line2D.Double(begin.x(), begin.y(), end.x(), end.y());
                for (var row : rows.subMap(bottom, true, top, true).values()) {
                    for (var shape : row) {
                        if (shape != source && shape != target && line.intersects(
                                shape.getX() - shape.getWidth() / 2, shape.getY() - shape.getHeight() / 2,
                                shape.getWidth(), shape.getHeight())) return true;
                    }
                }
                return false;
            }
        }
    }

    public static Endpoints between(VisioShape source, VisioShape target) {
        double dx = target.getX() - source.getX(), dy = target.getY() - source.getY();
        // Glue on the separated axis when the two bodies overlap on the other.
        // Otherwise the final segment can enter the opaque target before its native arrowhead.
        double gapX = Math.abs(dx) - (source.getWidth() + target.getWidth()) / 2;
        double gapY = Math.abs(dy) - (source.getHeight() + target.getHeight()) / 2;
        boolean horizontal = Math.abs(dx) >= Math.abs(dy);
        if (gapX < 0 && gapY > 0) horizontal = false;
        if (gapY < 0 && gapX > 0) horizontal = true;
        Side start = horizontal ? (dx >= 0 ? Side.RIGHT : Side.LEFT) : (dy >= 0 ? Side.TOP : Side.BOTTOM);
        Endpoints endpoints = new Endpoints(point(source, start), point(target, start.opposite()));
        if (endpoints.length() == 0 && (dx != 0 || dy != 0)) {
            // Touching shapes still need a visible, editable connector. Use the
            // adjacent sides instead of emitting a collapsed zero-length shape.
            start = start == Side.LEFT || start == Side.RIGHT ? Side.TOP : Side.RIGHT;
            endpoints = new Endpoints(point(source, start), point(target, start));
        }
        return endpoints;
    }

    private static Point point(VisioShape shape, Side side) {
        return new Point(side, shape.getX() + (side.xFraction() - .5) * shape.getWidth(),
                shape.getY() + (side.yFraction() - .5) * shape.getHeight());
    }
}
