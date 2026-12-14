package com.taxonomy.export;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.CatalogueElementOrigin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Converts a neutral {@link DiagramModel} into Mermaid flowchart syntax.
 *
 * <p>The generated output is suitable for embedding in GitHub READMEs, Confluence pages,
 * and any Markdown renderer that supports Mermaid diagrams.</p>
 *
 * <p><strong>Selection vs. Rendering:</strong> Node/edge selection and curation are
 * handled by {@link DiagramSelectionPolicy} implementations <em>before</em> this
 * renderer is called.  This service is responsible only for rendering the curated
 * result.  The {@link #exportShowcase(DiagramModel, MermaidLabels)} method
 * internally applies a {@link LeafOnlyDiagramSelectionPolicy} for backward
 * compatibility.</p>
 *
 * <h3>Containment</h3>
 * <p>Nodes flagged with {@link DiagramNode#container()}{@code == true} are rendered
 * as nested Mermaid sub-graphs that visually contain their child nodes (identified
 * by {@link DiagramNode#parentId()}).  This produces the "container with children
 * inside" layout required for clustered impact diagrams.</p>
 *
 * <h3>Internationalization</h3>
 * <p>All overloads accept an optional {@link MermaidLabels} parameter.
 * When provided, display labels (layer titles, relation edge labels, anchor/hotspot
 * markers) are resolved through localized labels while internal identifiers
 * (node IDs, classDef names, edge source/target references) remain stable.</p>
 */
public class MermaidExportService {

    private static final JsonMapper JSON = new JsonMapper();
    private static final java.util.regex.Pattern SIMPLE_EDGE_LABEL =
            java.util.regex.Pattern.compile("[\\p{L}\\p{N} ]+");
    private static final String TITLE_GROUP = "taxonomy_diagram_title";
    private static final Set<String> RESERVED_IDS = Set.of(TITLE_GROUP, "end", "subgraph", "graph", "flowchart",
            "classDef", "class", "style", "click", "linkStyle", "interpolate", "call", "href",
            "_top", "_self", "_parent", "_blank");

    private static final Map<String, String> LAYER_STYLE = Map.of(
            "Capabilities", "cap",
            "Business Processes", "proc",
            "Business Roles", "role",
            "Services", "svc",
            "COI Services", "svc",
            "Core Services", "svc",
            "Applications", "app",
            "User Applications", "app",
            "Information Products", "info",
            "Communications Services", "comm"
    );

    // ── Standard export ─────────────────────────────────────────────────────

    /**
     * Exports a {@link DiagramModel} as a Mermaid flowchart string using default English labels.
     *
     * @param model the neutral diagram model
     * @return Mermaid-formatted diagram text
     */
    public String export(DiagramModel model) {
        return export(model, MermaidLabels.english());
    }

    /**
     * Exports a {@link DiagramModel} as a Mermaid flowchart string using the given localized labels.
     *
     * <p>Container nodes ({@link DiagramNode#container()}) are rendered as nested
     * sub-graphs whose children appear visually inside them.</p>
     *
     * @param model  the neutral diagram model
     * @param labels locale-specific display labels
     * @return Mermaid-formatted diagram text
     */
    public String export(DiagramModel model, MermaidLabels labels) {
        if (model == null) {
            return "flowchart LR\n" + emptyNode(labels);
        }

        StringBuilder sb = new StringBuilder();
        String direction = switch (model.layout() == null ? null : model.layout().direction()) {
            case "TD", "TB", "BT", "RL" -> model.layout().direction();
            case null, default -> "LR";
        };
        boolean titled = model.title() != null && !model.title().isBlank();
        // Long nested-subgraph captions are wrapped inside the first layer by Mermaid's auto layout.
        // Mermaid's document title sits above the canvas and is independent of its child layers.
        boolean documentTitle = titled && model.title().length() > 64;
        if (documentTitle) {
            sb.append("---\ntitle: ").append(json(model.title().replace('\n', ' ').replace('\r', ' '))).append("\n---\n");
        }
        sb.append("flowchart ").append(direction).append('\n');
        appendAccessibleGlossary(sb, model.nodes(), labels);
        boolean titleGroup = titled && !documentTitle;
        if (titleGroup) {
            sb.append("    subgraph ").append(TITLE_GROUP).append("[\"").append(escapeTitle(model.title())).append("\"]\n");
            sb.append("        direction ").append(direction).append('\n');
        }
        if (model.nodes().isEmpty()) {
            sb.append(emptyNode(labels));
            if (titleGroup) sb.append("    end\n");
            return sb.toString();
        }

        MermaidIds ids = MermaidIds.forNodes(model.nodes());
        renderLayerSubgraphs(sb, model.nodes(), labels, false, ids);

        renderEdges(sb, model.edges(), labels, ids, true);
        if (titleGroup) sb.append("    end\n");

        appendStyleDefinitions(sb);
        if (titleGroup) sb.append("    class ").append(TITLE_GROUP).append(" diagramTitle\n");
        appendClassAssignments(sb, model.nodes(), ids);

        return sb.toString();
    }

    // ── Showcase export ─────────────────────────────────────────────────────

    /**
     * Exports a {@link DiagramModel} optimized for README/showcase rendering
     * using default English labels.
     *
     * @param model the neutral diagram model
     * @return Mermaid-formatted diagram text optimized for showcase/README embedding
     */
    public String exportShowcase(DiagramModel model) {
        return exportShowcase(model, MermaidLabels.english());
    }

    /**
     * Exports a {@link DiagramModel} optimized for README/showcase rendering
     * using the given localized labels.
     *
     * <p>Selection logic (root/scaffolding suppression, edge re-routing) is
     * delegated to a {@link LeafOnlyDiagramSelectionPolicy}.  This method
     * handles only rendering concerns (TD layout, stadium shapes, multi-line
     * labels, abbreviated subgraph titles, etc.).</p>
     *
     * @param model  the neutral diagram model
     * @param labels locale-specific display labels
     * @return Mermaid-formatted diagram text optimized for showcase/README embedding
     */
    public String exportShowcase(DiagramModel model, MermaidLabels labels) {
        if (model == null || model.nodes().isEmpty()) {
            return "flowchart TD\n" + emptyNode(labels);
        }

        // Delegate selection to the leaf-only policy
        DiagramModel curated = new LeafOnlyDiagramSelectionPolicy().apply(model);

        List<DiagramNode> showcaseNodes = curated.nodes();
        List<DiagramEdge> showcaseEdges = curated.edges();
        MermaidIds ids = MermaidIds.forNodes(showcaseNodes);

        // ── Render ──────────────────────────────────────────────────────────
        StringBuilder sb = new StringBuilder();
        sb.append("flowchart TD\n");
        appendAccessibleGlossary(sb, showcaseNodes, labels);

        Map<String, List<DiagramNode>> grouped = showcaseNodes.stream()
                .collect(Collectors.groupingBy(
                        DiagramNode::type, LinkedHashMap::new, Collectors.toList()));

        List<Map.Entry<String, List<DiagramNode>>> sortedGroups = grouped.entrySet().stream()
                .sorted(Comparator.comparingInt(e -> layerOrder(e.getKey())))
                .toList();

        for (Map.Entry<String, List<DiagramNode>> entry : sortedGroups) {
            String type = entry.getKey();
            List<DiagramNode> nodes = entry.getValue();
            String subId = ids.layers().get(type);
            String displayType = labels.showcaseLayerLabel(type);

            sb.append("    subgraph ").append(subId)
              .append("[\"").append(escapeTitle(displayType)).append("\"]\n");
            for (DiagramNode node : nodes) {
                renderNode(sb, node, labels, true, "        ", ids);
            }
            sb.append("    end\n    class ").append(subId).append(" diagramLayer\n");
        }

        renderEdges(sb, showcaseEdges, labels, ids, false);

        appendStyleDefinitions(sb);
        // Pass nodes in subgraph render order for deterministic class assignments
        List<DiagramNode> renderOrder = sortedGroups.stream()
                .flatMap(e -> e.getValue().stream()).toList();
        appendClassAssignments(sb, renderOrder, ids);

        return sb.toString();
    }

    // ── Layer subgraph rendering with containment support ────────────────────

    /**
     * Renders nodes grouped by layer as Mermaid sub-graphs, with support for
     * nested containment when nodes are flagged as containers.
     */
    private void renderLayerSubgraphs(StringBuilder sb, List<DiagramNode> allNodes,
                                       MermaidLabels labels, boolean showcase, MermaidIds ids) {
        // Index: parentId → children
        Map<String, List<DiagramNode>> childrenOf = new LinkedHashMap<>();
        Set<String> childIds = new LinkedHashSet<>();
        for (DiagramNode n : allNodes) {
            if (n.parentId() != null) {
                // Only link to parent if the parent is actually a container in the model
                boolean parentIsContainer = allNodes.stream()
                        .anyMatch(p -> p.id().equals(n.parentId()) && p.container());
                if (parentIsContainer) {
                    childrenOf.computeIfAbsent(n.parentId(), k -> new ArrayList<>()).add(n);
                    childIds.add(n.id());
                }
            }
        }

        // Group top-level nodes (non-children) by type
        Map<String, List<DiagramNode>> grouped = allNodes.stream()
                .filter(n -> !childIds.contains(n.id()))
                .collect(Collectors.groupingBy(
                        DiagramNode::type, LinkedHashMap::new, Collectors.toList()));

        List<Map.Entry<String, List<DiagramNode>>> sortedGroups = grouped.entrySet().stream()
                .sorted(Comparator.comparingInt(e -> layerOrder(e.getKey())))
                .toList();

        for (Map.Entry<String, List<DiagramNode>> entry : sortedGroups) {
            String type = entry.getKey();
            List<DiagramNode> nodes = entry.getValue();
            String subId = ids.layers().get(type);
            String displayType = showcase ? labels.showcaseLayerLabel(type) : labels.layerLabel(type);

            sb.append("    subgraph ").append(subId)
              .append("[\"").append(escapeTitle(displayType)).append("\"]\n");

            for (DiagramNode node : nodes) {
                if (node.container()) {
                    // Render as nested sub-graph containing its children
                    renderContainerSubgraph(sb, node, childrenOf, labels, showcase, ids);
                } else {
                    renderNode(sb, node, labels, showcase, "        ", ids);
                }
            }

            sb.append("    end\n    class ").append(subId).append(" diagramLayer\n");
        }
    }

    /**
     * Renders a container node as a nested Mermaid sub-graph with its children inside.
     */
    private void renderContainerSubgraph(StringBuilder sb, DiagramNode container,
                                          Map<String, List<DiagramNode>> childrenOf,
                                          MermaidLabels labels, boolean showcase, MermaidIds ids) {
        String containerId = ids.node(container.id());
        appendCatalogueComment(sb, container);
        sb.append("        subgraph ").append(containerId)
          .append("[\"").append(escapeTitle(com.taxonomy.dto.CatalogueTerm.displayLabel(container.label(), container.catalogueTerm(), labels.germanLabels()))).append(catalogueCaption(container, labels)).append("\"]\n");

        List<DiagramNode> children = childrenOf.getOrDefault(container.id(), List.of());
        for (DiagramNode child : children) {
            if (child.container()) {
                renderContainerSubgraph(sb, child, childrenOf, labels, showcase, ids);
            } else {
                renderNode(sb, child, labels, showcase, "            ", ids);
            }
        }

        sb.append("        end\n");
    }

    /**
     * Renders a single non-container node with the appropriate shape and label.
     */
    private void renderNode(StringBuilder sb, DiagramNode node, MermaidLabels labels,
                             boolean showcase, String indent, MermaidIds ids) {
        String nodeId = ids.node(node.id());
        appendCatalogueComment(sb, node);
        boolean rounded = showcase && (node.anchor() || hotspot(node));
        String title = com.taxonomy.dto.CatalogueTerm.displayLabel(node.label(), node.catalogueTerm(), labels.germanLabels());
        String label = showcase
                ? escapeTitle(truncateLabel(title, MermaidLabels.SHOWCASE_MAX_LABEL_LENGTH))
                    + "<br/>" + escape(buildShowcaseMetaLine(node, labels))
                : escapeTitle(node.id() + " " + title + buildSuffix(node, labels));
        sb.append(indent).append(nodeId).append(rounded ? "([\"" : "[\"").append(label)
                .append(catalogueCaption(node, labels)).append(rounded ? "\"])" : "\"]").append('\n');
    }

    private static String emptyNode(MermaidLabels labels) {
        return "    empty[\"" + (labels.germanLabels() ? "Keine Daten" : "No data") + "\"]\n";
    }

    private static boolean hotspot(DiagramNode node) {
        return node.relevanceRecorded() && node.relevance() >= MermaidLabels.HOTSPOT_THRESHOLD;
    }

    private static String catalogueCaption(DiagramNode node, MermaidLabels labels) {
        CatalogueElementOrigin origin = node.catalogueOrigin();
        if (origin == null) return "";
        String source = origin.source() == null ? null : (labels.germanLabels() ? "Quelle: " : "Source: ") + origin.source();
        String reference = origin.reference() == null ? null : "Ref. " + origin.reference();
        String citation;
        if (source == null || reference == null) {
            citation = source == null ? reference : source;
        } else if (source.length() + reference.length() <= 50) {
            citation = source + " · " + reference;
        } else {
            citation = source.length() < reference.length() ? source : reference;
        }
        return citation == null ? "" : "<br/>" + escapeTitle(truncateLabel(citation, 52));
    }

    /** A single native accDescr survives strict-mode rendering as the SVG's accessible description. */
    private static void appendAccessibleGlossary(StringBuilder sb, List<DiagramNode> nodes, MermaidLabels labels) {
        var entries = new java.util.StringJoiner(" | ");
        boolean german = labels.germanLabels();
        for (var node : nodes) {
            var term = node.catalogueTerm();
            if (term == null || !term.hasExplanation(german)) continue;
            var fields = CatalogueGlossaryProperties.lines(term, german ? DiagramLanguage.GERMAN : DiagramLanguage.ENGLISH);
            entries.add(node.id() + " · " + (term.name(german) == null ? node.label() : term.name(german))
                    + " · " + String.join(" · ", fields));
        }
        if (entries.length() != 0) sb.append("    accDescr: ").append(german ? "Glossar: " : "Glossary: ")
                .append(escapeTitle(entries.toString())).append('\n');
    }

    private record GlossaryComment(String element, com.taxonomy.dto.CatalogueTerm term) { }

    private record CatalogueComment(String element, CatalogueElementOrigin origin) { }

    private static void appendCatalogueComment(StringBuilder sb, DiagramNode node) {
        if (node.catalogueTerm() != null) appendComment(sb, "glossary", new GlossaryComment(node.id(), node.catalogueTerm()));
        if (node.catalogueOrigin() != null) {
            appendComment(sb, "catalogue", new CatalogueComment(node.id(), node.catalogueOrigin()));
        }
    }

    private static void renderEdges(StringBuilder sb, List<DiagramEdge> edges, MermaidLabels labels, MermaidIds ids, boolean includeEvidence) {
        for (DiagramEdge edge : edges) {
            // Mermaid otherwise creates a phantom vertex, or binds the edge to a colliding sanitized ID.
            if (!ids.nodes().containsKey(edge.sourceId()) || !ids.nodes().containsKey(edge.targetId())) continue;
            if (includeEvidence && edge.metadata() != null) appendComment(sb, "relationship", edge);
            boolean proposed = edge.metadata() != null && edge.metadata().proposed();
            String arrow = proposed ? " -.->|" : " -->|";
            // Bare edge labels interpret parentheses, pipes and other punctuation as graph syntax.
            String label = escapeTitle(labels.relationLabel(edge.relationType()));
            if (proposed) label += " · " + DiagramPresentation.relationshipStatus(edge.metadata(), labels.germanLabels());
            sb.append("    ").append(ids.node(edge.sourceId())).append(arrow)
                    .append(SIMPLE_EDGE_LABEL.matcher(label).matches() ? label : "\"" + label + "\"")
                    .append("| ").append(ids.node(edge.targetId())).append('\n');
        }
    }

    private static void appendComment(StringBuilder sb, String kind, Object data) {
        sb.append("    %% ").append(kind).append(' ').append(json(data)).append('\n');
    }

    private static String json(Object data) {
        try {
            return JSON.writeValueAsString(data).replace("%", "\\u0025")
                    .replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialize Mermaid metadata", ex);
        }
    }

    // ── Shared helpers ──────────────────────────────────────────────────────

    /**
     * Builds the suffix for a node label: anchor marker, hotspot marker, relevance percentage.
     */
    private String buildSuffix(DiagramNode node, MermaidLabels labels) {
        StringBuilder suffix = new StringBuilder();
        if (node.anchor()) {
            suffix.append(' ').append(labels.anchorMarker());
        }
        if (hotspot(node)) {
            suffix.append(' ').append(labels.hotspotMarker());
        }
        double pct = node.relevance() * 100;
        if (node.relevanceRecorded() && pct > 0) {
            suffix.append(" [").append(com.taxonomy.dto.AnalysisPercentages.display(pct)).append(']');
        }
        return suffix.toString();
    }

    /**
     * Builds the second line of a showcase node label (metadata line).
     * Format: "★ ⚠ 85%" or "65%" depending on the node's role.
     */
    private String buildShowcaseMetaLine(DiagramNode node, MermaidLabels labels) {
        StringBuilder meta = new StringBuilder();
        if (node.anchor()) {
            meta.append(labels.anchorMarker());
        }
        if (hotspot(node)) {
            if (!meta.isEmpty()) meta.append(' ');
            meta.append(labels.hotspotMarker());
        }
        double pct = node.relevance() * 100;
        if (node.relevanceRecorded() && pct > 0) {
            if (!meta.isEmpty()) meta.append(' ');
            meta.append(com.taxonomy.dto.AnalysisPercentages.display(pct));
        }
        return meta.toString();
    }

    /**
     * Truncates a label to the given max length, appending "…" if truncated.
     */
    static String truncateLabel(String label, int maxLength) {
        if (label == null) return "";
        if (label.length() <= maxLength) return label;
        int end = maxLength - 1;
        if (end > 0 && Character.isHighSurrogate(label.charAt(end - 1))) end--;
        return label.substring(0, end) + "\u2026";
    }

    private void appendStyleDefinitions(StringBuilder sb) {
        appendLayerStyle(sb, "cap", "Capabilities");
        appendLayerStyle(sb, "proc", "Business Processes");
        appendLayerStyle(sb, "role", "Business Roles");
        appendLayerStyle(sb, "svc", "Services");
        appendLayerStyle(sb, "app", "Applications");
        appendLayerStyle(sb, "info", "Information Products");
        appendLayerStyle(sb, "comm", "Communications Services");
        appendLayerStyle(sb, "neutral", "Systems");
        sb.append("    classDef diagramTitle fill:#FFFFFF,stroke:#64748B,color:#172033\n");
        sb.append("    classDef diagramLayer fill:#F8FAFC,stroke:#94A3B8,color:#172033\n");
        sb.append("    classDef hotspot stroke:#334155,stroke-width:3px\n");
    }

    private static void appendLayerStyle(StringBuilder sb, String style, String type) {
        sb.append("    classDef ").append(style).append(" fill:").append(DiagramPresentation.fill(type))
                .append(",color:#172033,stroke:#64748B\n");
    }

    private void appendClassAssignments(StringBuilder sb, List<DiagramNode> nodes, MermaidIds ids) {
        for (DiagramNode node : nodes) {
            if (node.container()) continue; // containers are sub-graphs, not styled nodes
            String cls = LAYER_STYLE.getOrDefault(node.type(), DiagramPresentation.layer(node.type()));
            sb.append("    class ").append(ids.node(node.id())).append(' ')
                    .append(LAYER_STYLE.containsValue(cls) ? cls : "neutral").append('\n');
            if (hotspot(node)) {
                sb.append("    class ").append(ids.node(node.id())).append(" hotspot\n");
            }
        }
    }

    private int layerOrder(String type) {
        return switch (type) {
            case "Capabilities" -> 1;
            case "Business Processes", "Business Roles" -> 2;
            case "Services", "COI Services", "Core Services" -> 3;
            case "Applications", "User Applications" -> 4;
            case "Information Products" -> 5;
            case "Communications Services" -> 6;
            default -> 99;
        };
    }

    /**
     * Sanitize a node/subgraph ID for Mermaid (alphanumeric + underscores only).
     */
    static String sanitizeId(String id) {
        if (id == null) return "unknown";
        return id.replaceAll("[^a-zA-Z0-9_]", "_");
    }

    private record MermaidIds(Map<String, String> nodes, Map<String, String> layers) {
        private static MermaidIds forNodes(List<DiagramNode> items) {
            Set<String> used = new LinkedHashSet<>(RESERVED_IDS);
            Map<String, Integer> suffixes = new LinkedHashMap<>();
            Map<String, String> layerIds = new LinkedHashMap<>();
            items.stream().map(DiagramNode::type).distinct().sorted()
                    .forEach(type -> layerIds.put(type, claim(type, used, suffixes)));
            Map<String, String> nodeIds = new LinkedHashMap<>();
            items.stream().map(DiagramNode::id).distinct().sorted()
                    .forEach(id -> nodeIds.put(id, claim(id, used, suffixes)));
            return new MermaidIds(nodeIds, layerIds);
        }

        private static String claim(String id, Set<String> used, Map<String, Integer> suffixes) {
            String base = sanitizeId(id);
            String candidate = base;
            while (!used.add(candidate)) {
                int suffix = suffixes.merge(base, 2, (previous, first) -> previous + 1);
                candidate = base + '_' + suffix;
            }
            return candidate;
        }

        private String node(String id) {
            String alias = nodes.get(id);
            return alias == null ? sanitizeId(id) : alias;
        }
    }

    private static String escapeTitle(String title) {
        if (title == null) return "";
        return escape(title.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("%%", "&percnt;&percnt;").replace("\u2028", " ").replace("\u2029", " ")
                .replace("\r\n", " ").replace('\r', ' ').replace('\n', ' '));
    }

    /**
     * Escape special characters for Mermaid labels.
     */
    static String escape(String text) {
        if (text == null) return "";
        return text.replace("\"", "&quot;").replace("#", "&num;");
    }

    /**
     * Returns {@code true} if the node ID matches the taxonomy scaffolding pattern
     * {@code XX-1000} (two uppercase letters, dash, 1000). These first-level
     * container nodes are semantically redundant with their root and should be
     * suppressed in showcase/impact views when concrete leaf nodes are available.
     */
    static boolean isScaffoldingId(String id) {
        if (id == null || id.length() != 7) {
            return false;
        }
        // Expect pattern [A-Z]{2}-1000
        if (id.charAt(2) != '-') {
            return false;
        }
        char c0 = id.charAt(0);
        char c1 = id.charAt(1);
        if (c0 < 'A' || c0 > 'Z' || c1 < 'A' || c1 > 'Z') {
            return false;
        }
        return id.endsWith("-1000");
    }
}
