package com.taxonomy.export;

import com.taxonomy.archimate.exchange.ArchiMateExchangeProfile;
import com.taxonomy.archimate.exchange.ArchiMateIds;
import com.taxonomy.archimate.exchange.ArchiMateSchema;

import com.taxonomy.archimate.ArchiMateElement;
import com.taxonomy.archimate.ArchiMateExportMetadata;
import com.taxonomy.archimate.ArchiMateProperty;
import com.taxonomy.archimate.ArchiMateLoss;
import com.taxonomy.archimate.ArchiMateModel;
import com.taxonomy.archimate.ArchiMateRelationship;
import com.taxonomy.archimate.ArchiMateView;
import com.taxonomy.archimate.ArchiMateViewConnection;
import com.taxonomy.archimate.ArchiMateViewNode;
import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.diagram.DiagramSceneEdge;
import com.taxonomy.diagram.DiagramSceneNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Converts a neutral {@link DiagramModel} into an {@link ArchiMateModel} by mapping
 * taxonomy types to ArchiMate element types, relationship types to ArchiMate relationship
 * types, and computing pixel-based layout positions for the diagram view.
 */
public class ArchiMateDiagramService {

    private static final int MIN_NODE_WIDTH = 220;
    private static final int MAX_NODE_WIDTH = 340;
    private static final int MIN_NODE_HEIGHT = 52;
    private static final int LABEL_HORIZONTAL_INSET = 54;
    private static final int LABEL_VERTICAL_INSET = 22;
    private static final int LABEL_CHARACTER_WIDTH = 9;
    private static final int LABEL_LINE_HEIGHT = 17;
    private static final int LAYER_GAP = 144;
    private static final int ROW_GAP = 48;
    private static final int NATIVE_LABEL_TRACK_SPACING = 24;
    private static final int MARGIN = 40;
    private static final int MAX_ROUTING_NODE_EDGE_PAIRS = 20_000;
    private static final Pattern LABEL_WORD = Pattern.compile("\\S+");

    /**
     * Converts a {@link DiagramModel} to an {@link ArchiMateModel}.
     */
    public ArchiMateModel convert(DiagramModel model) {
        return convert(model, DiagramLanguage.ENGLISH, Map.of());
    }

    /** Size and route the actual labels the recipient will see, keeping the frozen names for re-import. */
    public ArchiMateModel convert(DiagramModel model, ArchiMateExportMetadata metadata) {
        var language = ArchiMateProperty.text("de").equals(metadata.properties().get("taxonomy.displayLanguage"))
                ? DiagramLanguage.GERMAN : DiagramLanguage.ENGLISH;
        return metadata.apply(convert(model, language, metadata.elements()));
    }

    private ArchiMateModel convert(DiagramModel model, DiagramLanguage language,
                                   Map<String, Map<String, ArchiMateProperty>> metadata) {
        if (model.nodes().size() > ArchiMateSchema.MAX_ELEMENTS || model.edges().size() > ArchiMateSchema.MAX_RELATIONSHIPS) {
            throw new IllegalArgumentException("Model exceeds bounded exchange profile");
        }
        Set<String> allIds = model.nodes().stream().map(DiagramNode::id).collect(Collectors.toSet());
        for (DiagramEdge edge : model.edges()) {
            if (!allIds.contains(edge.sourceId()) || !allIds.contains(edge.targetId())) {
                throw new IllegalArgumentException("Unresolved relationship endpoint: " + edge.id());
            }
        }
        for (DiagramNode node : model.nodes()) {
            if (node.parentId() != null && (!allIds.contains(node.parentId()) || node.id().equals(node.parentId()))) {
                throw new IllegalArgumentException("Invalid node parent: " + node.id());
            }
        }
        List<ArchiMateLoss> losses = new ArrayList<>();
        List<ArchiMateElement> elements = buildElements(model.nodes(), losses, language, metadata);
        Map<String, ArchiMateExchangeProfile.Mapping> elementMappings = elements.stream().collect(Collectors.toMap(
                ArchiMateElement::id, e -> ArchiMateExchangeProfile.element(e.properties().get("taxonomy.type").value())));
        Set<String> elementIds = elementMappings.keySet();
        List<ArchiMateRelationship> relationships = buildRelationships(model.edges(), elementMappings, losses, language);
        Map<String, List<String>> organizations = buildOrganizations(model.nodes());
        Set<String> reversed = relationships.stream().filter(r -> ArchiMateExchangeProfile.reversedEndpoints(ArchiMateExchangeProfile.VERSION, r))
                .map(ArchiMateRelationship::id).collect(Collectors.toSet());
        var names = new HashMap<String, String>();
        elements.forEach(element -> names.put(element.id(), element.label()));
        ArchiMateView view = buildView(model, names, reversed, losses);
        Map<String, ArchiMateProperty> properties = new LinkedHashMap<>();
        properties.put("taxonomy.mappingProfile", ArchiMateProperty.text(ArchiMateExchangeProfile.VERSION));
        properties.put("taxonomy.exporterVersion", ArchiMateProperty.text("archimate-writer-v4"));
        properties.put("taxonomy.idProfile", ArchiMateProperty.text("length-prefixed-utf8-hex-v1"));
        properties.put("taxonomy.scoreSemantics", ArchiMateProperty.text("relevance in [0,1]; anchor and impact are separate selection flags"));
        if (model.layout() != null) {
            properties.put("taxonomy.layoutDirection", ArchiMateProperty.text(model.layout().direction()));
            properties.put("taxonomy.groupByLayer", ArchiMateProperty.flag(model.layout().groupByLayer()));
        }
        List<ArchiMateView> views = new ArrayList<>();
        views.add(view);
        Set<String> impact = model.nodes().stream().filter(n -> n.anchor() || n.selectedForImpact())
                .map(DiagramNode::id).filter(elementIds::contains).collect(Collectors.toSet());
        if (!impact.isEmpty() && impact.size() < elementIds.size()) {
            views.add(new ArchiMateView("impact", "Anchor and impact selection",
                    view.nodes().stream().filter(n -> impact.contains(n.elementId())).toList(),
                    view.connections().stream().filter(c -> impact.contains(c.sourceNodeId())
                            && impact.contains(c.targetNodeId())).toList()));
        }
        // Unbound model identity describes typed membership and relationship topology,
        // independent of display text, scores, ordering and generated layout.
        String identity;
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            elements.stream().sorted(Comparator.comparing(ArchiMateElement::id)).forEach(element -> digest.update(
                    ArchiMateIds.id("element", element.id(), element.properties().get("taxonomy.type").value())
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            relationships.stream().sorted(Comparator.comparing(ArchiMateRelationship::id)).forEach(relation -> digest.update(
                    ArchiMateIds.id("relationship", relation.id(), relation.sourceId(), relation.targetId(),
                            relation.properties().get("taxonomy.type").value()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            identity = "graph-" + java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
        return new ArchiMateModel(identity,
                model.title() != null ? model.title() : "Architecture View", elements,
                relationships, organizations, views, properties, losses);
    }

    private List<ArchiMateElement> buildElements(List<DiagramNode> nodes, List<ArchiMateLoss> losses,
                                                 DiagramLanguage language, Map<String, Map<String, ArchiMateProperty>> metadata) {
        List<ArchiMateElement> elements = new ArrayList<>();
        Set<String> identities = new java.util.HashSet<>();
        for (DiagramNode node : nodes) {
            ArchiMateIds.requireIdentity(node.id());
            if (!identities.add(node.id())) throw new IllegalArgumentException("Duplicate node identity: " + node.id());
            if (node.container()) {
                losses.add(new ArchiMateLoss("element", node.id(), "container", "OMITTED",
                        "Visual-only container is not an architecture element; grouping geometry is omitted."));
                continue;
            }
            var mapping = ArchiMateExchangeProfile.element(node.type());
            Map<String, ArchiMateProperty> properties = new LinkedHashMap<>();
            properties.put("taxonomy.type", ArchiMateProperty.text(node.type()));
            if (node.catalogueUuid() != null) properties.put("taxonomy.catalogueUuid", ArchiMateProperty.text(node.catalogueUuid()));
            CatalogueExportProperties.proposal(node.fragmentProposal()).forEach((key, value) ->
                    properties.put(key, ArchiMateProperty.text(value)));
            if (node.fragmentProposal() != null) properties.put("Taxonomy.status", ArchiMateProperty.text("proposed"));
            CatalogueExportProperties.from(node.catalogueOrigin()).forEach((key, value) ->
                    properties.put(key, ArchiMateProperty.text(value)));
            CatalogueGlossaryProperties.forArchiMate(node.catalogueTerm()).forEach((key, value) ->
                    properties.put(key, ArchiMateProperty.text(value)));
            if (node.responsibility() != null) {
                var owner = node.responsibility();
                properties.put("taxonomy.responsibilityUnitId", ArchiMateProperty.text(owner.unitId()));
                properties.put("taxonomy.responsibilityName", ArchiMateProperty.text(owner.name()));
                properties.put("taxonomy.responsibilitySourceId", ArchiMateProperty.text(owner.sourceId()));
            }
            if (node.relevanceRecorded()) properties.put("taxonomy.relevance", score(node.relevance()));
            else properties.put("taxonomy.relevanceUnrecorded", ArchiMateProperty.flag(true));
            if (!node.depthRecorded()) properties.put("taxonomy.depthUnrecorded", ArchiMateProperty.flag(true));
            properties.put("taxonomy.anchor", ArchiMateProperty.flag(node.anchor()));
            properties.put("taxonomy.selectedForImpact", ArchiMateProperty.flag(node.selectedForImpact()));
            properties.put("taxonomy.layer", ArchiMateProperty.number(node.layer()));
            properties.put("taxonomy.depth", ArchiMateProperty.number(node.depth()));
            if (node.parentId() != null) properties.put("taxonomy.parentId", ArchiMateProperty.text(node.parentId()));
            losses.add(new ArchiMateLoss("element", node.id(), "type", mapping.kind(), mapping.rationale()));
            var documentation = new ArrayList<String>();
            documentation.addAll(CatalogueGlossaryProperties.lines(node.catalogueTerm(), language));
            documentation.addAll(CatalogueExportProperties.lines(node.catalogueOrigin(), language));
            String label = node.label();
            var translated = metadata.getOrDefault(node.id(), Map.of()).get("taxonomy.displayLabelDe");
            if (language.german() && translated != null && !translated.value().equals(label)) {
                properties.put("taxonomy.canonicalLabel", ArchiMateProperty.text(label));
                label = translated.value();
            }
            elements.add(new ArchiMateElement(node.id(), label, mapping.targetType(),
                    documentation.isEmpty() ? null : node.id() + "\n" + String.join("\n", documentation), properties));
        }
        return elements;
    }

    private List<ArchiMateRelationship> buildRelationships(List<DiagramEdge> edges,
                                                           Map<String, ArchiMateExchangeProfile.Mapping> elements,
                                                           List<ArchiMateLoss> losses, DiagramLanguage language) {
        List<ArchiMateRelationship> relationships = new ArrayList<>();
        Set<String> identities = new java.util.HashSet<>();
        for (DiagramEdge edge : edges) {
            ArchiMateIds.requireIdentity(edge.id());
            if (!identities.add(edge.id())) throw new IllegalArgumentException("Duplicate relationship identity: " + edge.id());
            var source = elements.get(edge.sourceId());
            var target = elements.get(edge.targetId());
            if (source == null || target == null) {
                losses.add(new ArchiMateLoss("relationship", edge.id(), "endpoints", "OMITTED",
                        "Relationship touches an omitted visual container."));
                continue;
            }
            var mapping = ArchiMateExchangeProfile.relationship(ArchiMateExchangeProfile.VERSION, edge.relationType(), source, target);
            Map<String, ArchiMateProperty> properties = new LinkedHashMap<>();
            properties.put("taxonomy.type", ArchiMateProperty.text(edge.relationType()));
            if (edge.relevanceRecorded()) properties.put("taxonomy.relevance", score(edge.relevance()));
            else properties.put("taxonomy.relevanceUnrecorded", ArchiMateProperty.flag(true));
            if (edge.relationCategory() != null) properties.put("taxonomy.relationCategory", ArchiMateProperty.text(edge.relationCategory()));
            properties.putAll(com.taxonomy.archimate.exchange.ArchiMateRelationProvenance.write(edge.metadata()));
            losses.add(new ArchiMateLoss("relationship", edge.id(), "type", mapping.kind(), mapping.rationale()));
            String name = edge.relationType();
            if (edge.metadata() != null && edge.metadata().origin() == com.taxonomy.dto.RelationOrigin.FRAGMENT_PROPOSAL) {
                // Use the canonical exchange status so an editor importing the file keeps this edge pending.
                properties.put("Taxonomy.status", ArchiMateProperty.text("proposed"));
                name += " · " + DiagramPresentation.relationshipStatus(edge.metadata(), language.german());
            }
            relationships.add(new ArchiMateRelationship(edge.id(), edge.sourceId(), edge.targetId(),
                    mapping.targetType(), mapping.accessType(), name, properties));
        }
        return relationships;
    }

    private static ArchiMateProperty score(double value) {
        if (!Double.isFinite(value) || value < 0 || value > 1) throw new IllegalArgumentException("Relevance must be in [0,1]");
        return ArchiMateProperty.number(value);
    }

    private Map<String, List<String>> buildOrganizations(List<DiagramNode> nodes) {
        Map<String, List<String>> organizations = new LinkedHashMap<>();
        for (DiagramNode node : nodes) {
            if (node.container()) continue; // grouping-only nodes are not architecture elements
            String type = node.type() != null ? node.type() : "Unknown";
            organizations.computeIfAbsent(type, k -> new ArrayList<>()).add(node.id());
        }
        return organizations;
    }

    private ArchiMateView buildView(DiagramModel model, Map<String, String> names, Set<String> reversed,
                                    List<ArchiMateLoss> losses) {
        Map<Integer, List<DiagramNode>> layerGroups = new TreeMap<>();
        for (DiagramNode node : model.nodes()) {
            if (node.container()) continue;
            layerGroups.computeIfAbsent(node.layer(), k -> new ArrayList<>()).add(node);
        }

        List<ArchiMateViewNode> viewNodes = new ArrayList<>();
        Map<String, Integer> nodeOrder = new HashMap<>();
        int x = MARGIN;
        for (List<DiagramNode> layerNodes : layerGroups.values()) {
            int y = MARGIN;
            // One outside corridor per column. A narrow card's port must not route
            // vertically through a wider neighbour in the same native column.
            int layerWidth = layerNodes.stream().mapToInt(node ->
                    nodeWidth(Objects.requireNonNullElse(names.get(node.id()), node.id()))).max().orElse(MIN_NODE_WIDTH);
            for (DiagramNode node : layerNodes) {
                String sizingLabel = Objects.requireNonNullElse(names.get(node.id()), node.id());
                int width = layerWidth;
                int height = nodeHeight(sizingLabel, width);
                int[] color = toColor(node.type());
                int lineWidth = node.anchor() ? 3 : 1;
                nodeOrder.put(node.id(), viewNodes.size());
                viewNodes.add(new ArchiMateViewNode(
                        node.id(),
                        node.id(),
                        x, y,
                        width, height,
                        names.get(node.id()),
                        color[0], color[1], color[2],
                        lineWidth));
                y += height + ROW_GAP;
            }
            x += layerWidth + LAYER_GAP;
        }

        List<ArchiMateViewConnection> viewConnections = new ArrayList<>();
        for (DiagramEdge edge : model.edges()) {
            if (names.containsKey(edge.sourceId()) && names.containsKey(edge.targetId())) {
                viewConnections.add(new ArchiMateViewConnection(
                        edge.id(),
                        edge.id(),
                        edge.sourceId(),
                        edge.targetId()));
            }
        }
        // Archi serializes outgoing connections in view-node order. Match that
        // order while retaining the sequence of connections from each source.
        viewConnections.sort(Comparator.comparingInt(connection -> nodeOrder.get(reversed.contains(connection.relationshipId())
                ? connection.targetNodeId() : connection.sourceNodeId())));

        String viewName = model.title() != null ? model.title() : "Architecture View";
        var labels = new HashMap<String, String>();
        model.edges().forEach(edge -> labels.put(edge.id(), edge.relationType()));
        var routed = routeConnections(viewNodes, viewConnections, labels);
        if (!routed.crowdedIds().isEmpty()) {
            // A reserved caption consumes corridor space as well as a route track.
            // Retry once with that extra width only when the original layout did
            // not fit. Ordinary small models retain their original coordinates.
            int extraGap = (int) Math.ceil(Math.min(MAX_NODE_WIDTH, labels.values().stream()
                    .mapToDouble(DiagramEdgeRouting::nativeCaptionWidth).max().orElse(0)));
            if (extraGap > 0) {
                var columns = new TreeMap<Integer, Integer>();
                viewNodes.forEach(node -> columns.computeIfAbsent(node.x(), ignored -> columns.size()));
                viewNodes = viewNodes.stream().map(node -> new ArchiMateViewNode(node.id(), node.elementId(),
                        node.x() + columns.get(node.x()) * extraGap, node.y(), node.w(), node.h(), node.label(),
                        node.r(), node.g(), node.b(), node.lineWidth())).toList();
                routed = routeConnections(viewNodes, viewConnections, labels);
            }
        }
        for (String id : routed.crowdedIds()) {
            losses.add(new ArchiMateLoss("relationship", id, "layout", "APPROXIMATED",
                    "Bounded native routing could not satisfy every label and track clearance constraint; "
                            + "inspect this connector in the consuming tool."));
        }
        return new ArchiMateView("layered", viewName, viewNodes, routed.connections());
    }

    private record RoutedConnections(List<ArchiMateViewConnection> connections, List<String> crowdedIds) { }

    private static RoutedConnections routeConnections(List<ArchiMateViewNode> viewNodes,
                                                                  List<ArchiMateViewConnection> connections,
                                                                  Map<String, String> labels) {
        // Testing candidate paths against every card is useful on ordinary views.
        // Keep conversion bounded for the largest permitted exchange graphs.
        if (connections.isEmpty() || (long) viewNodes.size() * connections.size() > MAX_ROUTING_NODE_EDGE_PAIRS) {
            return new RoutedConnections(connections, List.of());
        }
        var cards = viewNodes.stream().map(node -> new DiagramSceneNode(node.id(), node.label(), null, 0,
                false, 0, 0, false, null, false, node.x(), node.y(), node.w(), node.h())).toList();
        var byId = cards.stream().collect(Collectors.toMap(DiagramSceneNode::id, node -> node));
        var edges = connections.stream().map(connection -> {
            var source = byId.get(connection.sourceNodeId());
            var target = byId.get(connection.targetNodeId());
            var sourceX = source.x() <= target.x() ? source.x() + source.width() : source.x();
            var targetX = source.x() >= target.x() ? target.x() + target.width() : target.x();
            return new DiagramSceneEdge(connection.id(), source.id(), target.id(), labels.get(connection.relationshipId()), 0, null,
                    sourceX, source.y() + source.height() / 2, targetX, target.y() + target.height() / 2);
        }).toList();
        double width = cards.stream().mapToDouble(card -> card.x() + card.width()).max().orElseThrow() + MARGIN;
        double height = cards.stream().mapToDouble(card -> card.y() + card.height()).max().orElseThrow() + MARGIN;
        // Native consumers place full relationship names on these paths. Keep their
        // label tracks and unrelated vertical legs distinct; other renderers use the
        // shared router's original compact policy.
        var routing = new DiagramEdgeRouting(new DiagramScene(null, width, height, "LR", cards, edges),
                NATIVE_LABEL_TRACK_SPACING, true, true);
        var result = new ArrayList<ArchiMateViewConnection>(connections.size());
        for (int i = 0; i < connections.size(); i++) {
            var connection = connections.get(i);
            var detour = routing.detourForLine(edges.get(i));
            if (detour == null) {
                result.add(connection);
                continue;
            }
            var points = detour.points();
            var bends = points.subList(1, points.size() - 1).stream()
                    .map(point -> new ArchiMateViewConnection.Bendpoint(
                            Math.toIntExact(Math.round(point.x())), Math.toIntExact(Math.round(point.y())))).toList();
            result.add(new ArchiMateViewConnection(connection.id(), connection.relationshipId(), connection.sourceNodeId(),
                    connection.targetNodeId(), bends));
        }
        return new RoutedConnections(result, routing.crowdedRouteIds());
    }

    private static int nodeWidth(String label) {
        int maximumCharacters = (MAX_NODE_WIDTH - LABEL_HORIZONTAL_INSET) / LABEL_CHARACTER_WIDTH + 1;
        return Math.clamp(LABEL_HORIZONTAL_INSET + Math.min(label.length(), maximumCharacters) * LABEL_CHARACTER_WIDTH,
                MIN_NODE_WIDTH, MAX_NODE_WIDTH);
    }

    private static int nodeHeight(String label, int width) {
        // Allow for the native ArchiMate symbol and conservatively budget glyph widths
        // so geometry is the same on exporter hosts with different system fonts.
        int columns = (width - LABEL_HORIZONTAL_INSET) / LABEL_CHARACTER_WIDTH;
        return Math.max(MIN_NODE_HEIGHT, LABEL_VERTICAL_INSET + labelLines(label, columns) * LABEL_LINE_HEIGHT);
    }

    static int labelLines(String label, int columns) {
        int lines = 1;
        int usedColumns = 0;
        var words = LABEL_WORD.matcher(label);
        while (words.find()) {
            int wordLength = words.end() - words.start();
            if (usedColumns > 0 && usedColumns + 1 + wordLength > columns) {
                lines++;
                usedColumns = 0;
            }
            if (usedColumns == 0) {
                lines += (wordLength - 1) / columns;
                usedColumns = (wordLength - 1) % columns + 1;
            } else {
                usedColumns += 1 + wordLength;
            }
        }
        return lines;
    }

    // ── Type mappings ─────────────────────────────────────────────────────────

    public static String toArchiMateType(String taxonomyType) {
        return ArchiMateExchangeProfile.element(taxonomyType).targetType();
    }

    public static String toArchiMateRelType(String relationType) {
        return ArchiMateExchangeProfile.relationship(relationType).targetType();
    }

    public static String toAccessType(String relationType) {
        return ArchiMateExchangeProfile.relationship(relationType).accessType();
    }

    public static int[] toColor(String taxonomyType) {
        String family = DiagramPresentation.layer(taxonomyType);
        if (!family.equals("default") && !family.equals("system") && !family.equals("component")) {
            java.awt.Color color = java.awt.Color.decode(DiagramPresentation.fill(taxonomyType));
            return new int[]{color.getRed(), color.getGreen(), color.getBlue()};
        }
        if (taxonomyType == null) return new int[]{224, 224, 224};
        return switch (taxonomyType) {
            case "Systems"                -> new int[]{181, 204, 255};
            case "Components"             -> new int[]{204, 181, 255};
            case "System"                 -> new int[]{204, 204, 255};
            case "Component"              -> new int[]{224, 204, 255};
            default                       -> new int[]{224, 224, 224};
        };
    }
}
