package com.taxonomy.export;

import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.diagram.DiagramSceneEdge;
import com.taxonomy.export.DiagramEdgeRouting.Detour;
import com.taxonomy.export.DiagramEdgeRouting.Point;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Places measured labels beside a segment of their own route, after all routes are known. */
final class SvgEdgeCaptions {
    record Label(double x, double baseline, String text) { }
    private record Stroke(DiagramSceneEdge owner, Line2D line, double radius) {
        boolean intersects(Rectangle2D box) {
            return line.intersects(box.getX() - radius, box.getY() - radius,
                    box.getWidth() + 2 * radius, box.getHeight() + 2 * radius);
        }
    }

    private static final double HORIZONTAL_CAPTION_GAP = 4;

    // Small adjustments find the free space between tightly spaced parallel strokes.
    private static final double[] FINE_OFFSETS = {-9, -11, -13, -15, -17, -19, -21, -23, -26, -28, -30,
            12, 14, 18, 20, 22, 24, 26, 30};
    private final DiagramScene scene;
    private boolean needsKey;
    private final Font font;
    private final FontRenderContext context = new FontRenderContext(null, true, true);
    private final List<Rectangle2D> occupied = new ArrayList<>();
    private final List<Stroke> strokes = new ArrayList<>();

    SvgEdgeCaptions(DiagramScene scene, Map<DiagramSceneEdge, Detour> detours, Font font) {
        this.scene = scene;
        this.font = font;
        for (var edge : scene.edges()) {
            var path = points(edge, detours.get(edge));
            for (int i = 1; i < path.size(); i++) {
                var a = path.get(i - 1);
                var b = path.get(i);
                strokes.add(new Stroke(edge, new Line2D.Double(a.x(), a.y(), b.x(), b.y()), strokeWidth(edge) / 2 + 1));
            }
        }
    }

    static double strokeWidth(DiagramSceneEdge edge) {
        return 1.2 + Math.max(0, edge.relevance()) * 1.8;
    }

    private static List<Point> points(DiagramSceneEdge edge, Detour detour) {
        return detour == null ? List.of(new Point(edge.sourceX(), edge.sourceY()), new Point(edge.targetX(), edge.targetY()))
                : detour.points();
    }

    List<Label> place(DiagramSceneEdge edge, Detour detour, String kind, String status) {
        var path = points(edge, detour);
        var anchors = new ArrayList<Point>();
        int middle = detour == null ? 1 : 3;
        addAnchors(anchors, path.get(middle - 1), path.get(middle));
        for (int i = 1; i < path.size(); i++) {
            if (i != middle) addAnchors(anchors, path.get(i - 1), path.get(i));
        }
        var labels = new ArrayList<Label>();
        double[] above, below;
        if (detour == null) {
            // A straight SVG marker scales with the stroke width.
            var metrics = font.getLineMetrics("Ag", context);
            double marker = 4 * strokeWidth(edge) + 2;
            double top = -Math.max(15, marker + metrics.getDescent());
            double bottom = Math.max(23, marker + metrics.getAscent());
            above = new double[]{top, bottom, -24, 32};
            below = new double[]{bottom, top, -24, 32};
        } else {
            above = new double[]{-6, 16, -18, 28, -24, 32};
            below = new double[]{16, -6, 28, -18, -24, 32};
            if (placeLabel(edge, labels, anchors, kind + " · " + status, above, false)) return labels;
        }
        boolean hasKind = placeLabel(edge, labels, anchors, kind, above, true);
        boolean hasStatus = placeLabel(edge, labels, anchors, status, below, true);
        if (!hasKind || !hasStatus) needsKey = true;
        return labels;
    }

    private static void addAnchors(List<Point> anchors, Point a, Point b) {
        double dx = b.x() - a.x(), dy = b.y() - a.y();
        int intervals = Math.min(100, (int) Math.ceil(Math.hypot(dx, dy) / 8));
        anchors.add(new Point(a.x() + dx / 2, a.y() + dy / 2));
        for (int step = 1; step < intervals; step++) {
            double offset = .5 * step / intervals;
            anchors.add(new Point(a.x() + dx * (.5 + offset), a.y() + dy * (.5 + offset)));
            anchors.add(new Point(a.x() + dx * (.5 - offset), a.y() + dy * (.5 - offset)));
        }
        anchors.add(a);
        anchors.add(b);
    }

    private boolean placeLabel(DiagramSceneEdge edge, List<Label> labels, List<Point> anchors,
                               String value, double[] offsets, boolean keepVisible) {
        String text = DiagramTextWrapper.wrapMeasured(value, font, 210, 1, "").getFirst();
        var glyphs = font.getStringBounds(text, context);
        Label fallback = null;
        Rectangle2D fallbackBox = null;
        // Keep even a side-aligned label within four units horizontally of its anchor.
        // The final band is at most two text-line heights from this segment's anchor.
        double h = glyphs.getHeight();
        double[] outer = { -glyphs.getMaxY() - 1.5 * h, -glyphs.getMinY() + 1.5 * h,
                -glyphs.getMaxY() - 2 * h, -glyphs.getMinY() + 2 * h };
        for (var candidates : List.of(offsets, FINE_OFFSETS, outer)) {
            for (double side : new double[]{0, -1, 1, -.5, .5}) {
                for (var anchor : anchors) {
                    double x = anchor.x() + side * (glyphs.getWidth() / 2 + 4);
                    for (double offset : candidates) {
                        double baseline = anchor.y() + offset;
                        var box = new Rectangle2D.Double(x - glyphs.getWidth() / 2, baseline + glyphs.getY(),
                                glyphs.getWidth(), glyphs.getHeight());
                        if (!fits(box)) continue;
                        if (strokes.stream().noneMatch(stroke -> stroke.intersects(box))) {
                            labels.add(new Label(x, baseline, text));
                            reserve(box);
                            return true;
                        }
                        if (keepVisible && fallback == null) {
                            fallback = new Label(x, baseline, text);
                            fallbackBox = box;
                        }
                    }
                }
            }
        }
        // When every local position has foreign ink, retain the visible label beside its route.
        if (keepVisible && text.contains(" ") && (placeWrapped(labels, anchors, text)
                || placeAlongRoute(edge, labels, anchors, text, offsets))) return true;
        if (fallback == null) return false;
        for (Stroke stroke : strokes) {
            if (stroke.owner() != edge && stroke.intersects(fallbackBox)) needsKey = true;
        }
        reserve(fallbackBox);
        labels.add(fallback);
        return true;
    }

    private boolean fits(Rectangle2D box) {
        return box.getMinX() >= 0 && box.getMaxX() <= scene.width() && box.getMinY() >= 0 && box.getMaxY() <= scene.height()
                && occupied.stream().noneMatch(box::intersects)
                && scene.nodes().stream().noneMatch(n -> box.intersects(n.x(), n.y(), n.width(), n.height()));
    }

    /** A long localized caption can fit in the corridor between cards at its natural word breaks. */
    private boolean placeWrapped(List<Label> labels, List<Point> anchors, String text) {
        String[] words = text.split(" ");
        double fullWidth = font.getStringBounds(text, context).getWidth();
        for (double fraction : new double[]{.72, .55, .42}) {
            double width = fullWidth * fraction;
            for (String word : words) width = Math.max(width, font.getStringBounds(word, context).getWidth());
            var lines = DiagramTextWrapper.wrapMeasured(text, font, width + .01, 3, "");
            if (lines.size() < 2 || !String.join(" ", lines).equals(text)) continue;
            var bounds = lines.stream().map(line -> font.getStringBounds(line, context)).toList();
            double lineHeight = bounds.getFirst().getHeight() + 1;
            double halfWidth = bounds.stream().mapToDouble(Rectangle2D::getWidth).max().orElseThrow() / 2;
            for (var anchor : anchors) {
                for (double side : new double[]{0, 1, -1, .5, -.5}) {
                    double x = anchor.x() + side * (halfWidth + 4);
                    // Center the stack around, just above, or just below the track.
                    for (double offset : new double[]{0, -lineHeight, lineHeight, -lineHeight / 2, lineHeight / 2}) {
                        double top = anchor.y() + offset - lineHeight * lines.size() / 2;
                        var boxes = new ArrayList<Rectangle2D>();
                        for (int i = 0; i < lines.size(); i++) {
                            var glyphs = bounds.get(i);
                            var box = new Rectangle2D.Double(x - glyphs.getWidth() / 2, top + i * lineHeight,
                                    glyphs.getWidth(), glyphs.getHeight());
                            if (!fits(box) || strokes.stream().anyMatch(stroke -> stroke.intersects(box))) break;
                            boxes.add(box);
                        }
                        if (boxes.size() != lines.size()) continue;
                        for (int i = 0; i < lines.size(); i++) {
                            labels.add(new Label(x, boxes.get(i).getY() - bounds.get(i).getY(), lines.get(i)));
                            reserve(boxes.get(i));
                        }
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** On thin parallel tracks keep complete words in nearby free intervals when a stack cannot clear the strokes. */
    private boolean placeAlongRoute(DiagramSceneEdge edge, List<Label> labels, List<Point> anchors, String text, double[] offsets) {
        String[] words = text.split(" ");
        var splits = new ArrayList<List<String>>();
        for (int split = 1; split < words.length; split++) {
            splits.add(List.of(String.join(" ", java.util.Arrays.copyOfRange(words, 0, split)),
                    String.join(" ", java.util.Arrays.copyOfRange(words, split, words.length))));
        }
        if (words.length > 2) splits.add(List.of(words));
        for (var pieces : splits) {
            var placed = new ArrayList<Label>();
            int reserved = occupied.size();
            List<Point> nearby = anchors;
            for (String piece : pieces) {
                if (!placeLabel(edge, placed, nearby, piece, offsets, false)) break;
                var previous = placed.getLast();
                // Keep successive words on this part of the edge, within one normal caption width.
                nearby = anchors.stream().filter(a -> Math.hypot(a.x() - previous.x(), a.y() - previous.baseline()) <= 210)
                        .sorted(Comparator.comparingDouble(a -> Math.hypot(a.x() - previous.x(), a.y() - previous.baseline())))
                        .toList();
            }
            if (placed.size() == pieces.size()) {
                labels.addAll(placed);
                return true;
            }
            occupied.subList(reserved, occupied.size()).clear();
        }
        return false;
    }

    boolean needsKey() { return needsKey; }

    record Marker(double x, double y, double width, Point anchor) { }

    /** Put the reference on its own stroke, or join it to a clear position with a short leader. */
    Marker marker(DiagramSceneEdge edge, Detour route, String reference) {
        double width = Math.ceil(font.getStringBounds(reference, context).getWidth()) + 6;
        var path = points(edge, route);
        var anchors = new ArrayList<Point>();
        for (int i = 1; i < path.size(); i++) addAnchors(anchors, path.get(i - 1), path.get(i));
        // Reserve the first/last part for the port and its directional arrow.
        Point source = path.getFirst(), target = path.getLast();
        anchors.removeIf(point -> Math.hypot(point.x() - source.x(), point.y() - source.y()) < 12
                || Math.hypot(point.x() - target.x(), point.y() - target.y()) < 12);
        var foreign = strokes.stream().filter(stroke -> stroke.owner() != edge).toList();
        var marker = findMarker(edge, anchors, foreign, width, true);
        // Coincident paths may require a crossing for a dashed leader. The badge always stays clear.
        return marker != null ? marker : findMarker(edge, anchors, foreign, width, false);
    }

    private Marker findMarker(DiagramSceneEdge edge, List<Point> anchors, List<Stroke> foreign,
                              double width, boolean clearLeader) {
        int[] distances = clearLeader ? new int[]{0, 12, 20, 32, 48} : new int[]{12, 20, 32, 48, 72, 96};
        for (int distance : distances) {
            for (Point anchor : anchors) {
                for (int direction = 0; direction < (distance == 0 ? 1 : 8); direction++) {
                    double angle = Math.PI * direction / 4;
                    double x = anchor.x() + distance * Math.cos(angle), y = anchor.y() + distance * Math.sin(angle);
                    var box = new Rectangle2D.Double(x - width / 2, y - 8, width, 16);
                    if (!fits(box) || foreign.stream().anyMatch(stroke -> stroke.intersects(box))) continue;
                    if (distance > 0) {
                        var leader = new Line2D.Double(anchor.x(), anchor.y(), x, y);
                        if (occupied.stream().anyMatch(rect -> rect.intersectsLine(leader))
                                || scene.nodes().stream().anyMatch(n -> leader.intersects(n.x(), n.y(), n.width(), n.height()))
                                || (clearLeader && foreign.stream().anyMatch(stroke -> stroke.line().intersectsLine(leader)))) continue;
                        strokes.add(new Stroke(edge, leader, 1));
                    }
                    reserve(box);
                    return new Marker(x, y, width, anchor);
                }
            }
        }
        // Exactly coincident or obstructed paths can have no individual segment to mark.
        // Each directed relationship still gets its own visible, linked key entry.
        return null;
    }

    /** Reserve horizontal whitespace so adjacent labels in the same text band remain distinct. */
    private void reserve(Rectangle2D box) {
        occupied.add(new Rectangle2D.Double(box.getX() - HORIZONTAL_CAPTION_GAP, box.getY(),
                box.getWidth() + 2 * HORIZONTAL_CAPTION_GAP, box.getHeight()));
    }
}
