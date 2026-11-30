package com.taxonomy.visio;

import java.util.Map;
import java.util.TreeMap;

public class VisioConnect {
    private final String fromShape;
    private final String toShape;
    private final String relationType;
    private VisioTextBox textBox;
    private final Map<String, VisioProperty> properties = new TreeMap<>();

    public VisioConnect(String fromShape, String toShape, String relationType) {
        this.fromShape = fromShape;
        this.toShape = toShape;
        this.relationType = relationType;
    }

    public VisioTextBox getTextBox() { return textBox; }
    public void setTextBox(VisioTextBox textBox) { this.textBox = textBox; }

    public VisioTextBox textBoxOrDefault(VisioConnectionPoints.Route route) {
        if (textBox != null || route.sideClearance() == null) return textBoxOrDefault(route.endpoints());
        var ends = route.endpoints();
        return new VisioTextBox(relationType, route.sideLaneX(), (ends.source().y() + ends.target().y()) / 2, 2, .5);
    }

    public VisioTextBox textBoxOrDefault(VisioConnectionPoints.Endpoints endpoints) {
        if (textBox != null) return textBox;
        return new VisioTextBox(relationType, (endpoints.source().x() + endpoints.target().x()) / 2,
                (endpoints.source().y() + endpoints.target().y()) / 2, 2, .5);
    }

    public String getFromShape() { return fromShape; }
    public String getToShape() { return toShape; }
    public String getRelationType() { return relationType; }
    public Map<String, VisioProperty> getProperties() { return properties; }
}
