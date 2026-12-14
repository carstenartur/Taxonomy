package com.taxonomy.export;

import com.taxonomy.archimate.exchange.ArchiMateRelationProvenance;
import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Exports a {@link DiagramModel} as Structurizr DSL text.
 *
 * <p>This is the reverse of {@code StructurizrDslParser}: given an internal architecture
 * model, it produces a Structurizr custom view with explicit taxonomy identities.
 * The flat model does not imply a C4 software-system/container hierarchy.</p>
 */
public class StructurizrExportService {

    /**
     * Exports the given {@link DiagramModel} as a Structurizr DSL workspace string.
     *
     * @param model the neutral diagram model
     * @return Structurizr DSL text
     */
    public String export(DiagramModel model) {
        StringBuilder sb = new StringBuilder();
        sb.append("workspace {\n");
        if (model.title() != null && !model.title().isBlank()) {
            String title = escapeQuotes(model.title().replace("\r\n", " ").replace('\r', ' ').replace('\n', ' '));
            if (title.endsWith("\\")) {
                // A trailing backslash escapes the closing quote in a quoted name. The native text block preserves it.
                sb.append("    name \"\"\"\n        ").append(title).append("\n    \"\"\"\n");
            } else {
                sb.append("    name \"").append(title).append("\"\n");
            }
        }
        sb.append('\n');
        sb.append("    model {\n");

        Map<String, String> idMap = new HashMap<>();
        Set<String> aliases = new HashSet<>();
        Map<String, String> palette = new LinkedHashMap<>();
        int counter = 1;

        for (DiagramNode node : model.nodes()) {
            // Container-only nodes are visual grouping constructs — skip them
            // so that they do not become false architecture semantics in the export.
            if (node.container()) continue;
            // Keep aliases unique in the native reader, independent of case and removed punctuation.
            String id = sanitizeId(node.id(), counter++);
            String baseId = id;
            while (!aliases.add(id.toLowerCase(Locale.ROOT))) id = baseId + "_" + counter++;
            idMap.put(node.id(), id);
            appendElement(sb, node, id, palette);
        }

        if (!model.nodes().isEmpty() && !model.edges().isEmpty()) {
            sb.append('\n');
        }

        Map<Connector, Integer> descriptions = new HashMap<>();
        boolean hasProposals = false;
        for (DiagramEdge edge : model.edges()) {
            // Skip edges referencing nodes not declared in the model
            if (!idMap.containsKey(edge.sourceId()) || !idMap.containsKey(edge.targetId())) {
                continue;
            }
            String src = idMap.get(edge.sourceId());
            String tgt = idMap.get(edge.targetId());
            String desc = uniqueDescription(src, tgt, edge.relationType(), descriptions);
            sb.append("        ").append(src).append(" -> ").append(tgt)
                    .append(" \"").append(desc).append("\" {\n");
            if (edge.metadata() != null && edge.metadata().proposed()) {
                sb.append("            tags \"Taxonomy.proposed\"\n");
                hasProposals = true;
            }
            appendRelationshipProperties(sb, edge);
        }

        sb.append("    }\n\n");
        appendViews(sb, model, palette, hasProposals);
        sb.append("}\n");

        return sb.toString();
    }

    private void appendElement(StringBuilder sb, DiagramNode node, String id, Map<String, String> palette) {
        // The neutral graph has no C4 system/container hierarchy. Custom elements
        // preserve its taxonomy semantics without inventing software boundaries.
        String tag = "Taxonomy." + DiagramPresentation.layer(node.type());
        palette.putIfAbsent(tag, DiagramPresentation.fill(node.type()));
        String name = node.label() == null || node.label().isBlank() ? node.id() : node.label() + " [" + node.id() + "]";
        sb.append("        ").append(id).append(" = element \"").append(inline(name)).append("\"");
        if (node.type() != null && !node.type().isEmpty()) {
            sb.append(" \"").append(inline(node.type())).append("\"");
        }
        sb.append(" {\n            tags \"").append(tag).append("\"\n            properties {\n");
        property(sb, "taxonomy.id", node.id());
        property(sb, "taxonomy.label", node.label());
        property(sb, "taxonomy.sourceType", node.type());
        property(sb, "taxonomy.sourceParentId", node.parentId());
        property(sb, "taxonomy.anchor", Boolean.toString(node.anchor()));
        property(sb, "taxonomy.selectedForImpact", Boolean.toString(node.selectedForImpact()));
        property(sb, "taxonomy.layer", Integer.toString(node.layer()));
        if (node.depthRecorded()) property(sb, "taxonomy.depth", Integer.toString(node.depth()));
        if (node.relevanceRecorded()) property(sb, "taxonomy.relevance", Double.toString(node.relevance()));
        CatalogueExportProperties.proposal(node.fragmentProposal()).forEach((key, value) -> property(sb, key, value));
        if (node.responsibility() != null) {
            var owner = node.responsibility();
            property(sb, "taxonomy.responsibilityUnitId", owner.unitId());
            property(sb, "taxonomy.responsibilityName", owner.name());
            property(sb, "taxonomy.responsibilitySourceId", owner.sourceId());
        }
        CatalogueExportProperties.from(node.catalogueOrigin()).forEach((key, value) -> property(sb, key, value));
        CatalogueGlossaryProperties.from(node.catalogueTerm()).forEach((key, value) -> property(sb, key, value));
        property(sb, "taxonomy.catalogueUuid", node.catalogueUuid());
        sb.append("            }\n        }\n");
    }

    private void appendRelationshipProperties(StringBuilder sb, DiagramEdge edge) {
        sb.append("            properties {\n");
        property(sb, "taxonomy.id", edge.id());
        property(sb, "taxonomy.relationType", edge.relationType());
        property(sb, "taxonomy.relationCategory", edge.relationCategory());
        property(sb, "taxonomy.provenanceStatus", DiagramPresentation.relationshipStatus(edge.metadata()));
        if (edge.relevanceRecorded()) property(sb, "taxonomy.relevance", Double.toString(edge.relevance()));
        ArchiMateRelationProvenance.write(edge.metadata())
                .forEach((key, value) -> property(sb, key, value.value()));
        sb.append("            }\n        }\n");
    }

    private static void appendViews(StringBuilder sb, DiagramModel model, Map<String, String> palette, boolean hasProposals) {
        sb.append("    views {\n");
        sb.append("        custom \"overview\" {\n");
        sb.append("            include *\n");
        String direction = switch (model.layout() == null ? null : model.layout().direction()) {
            case "LR" -> "lr";
            case "RL" -> "rl";
            case "BT" -> "bt";
            case null, default -> "tb";
        };
        sb.append("            autoLayout ").append(direction).append('\n');
        sb.append("        }\n");
        if (!palette.isEmpty()) {
            sb.append("        styles {\n");
            palette.forEach((tag, fill) -> sb.append("            element \"").append(tag).append("\" {\n")
                    .append("                background \"").append(fill).append("\"\n")
                    .append("                color \"#172033\"\n                stroke \"#64748B\"\n            }\n"));
            if (hasProposals) {
                sb.append("            relationship \"Taxonomy.proposed\" {\n")
                        .append("                style dashed\n                color \"#92400E\"\n            }\n");
            }
            sb.append("        }\n");
        }
        sb.append("    }\n");
    }

    String sanitizeId(String label, int counter) {
        if (label == null || label.isBlank()) {
            return "element" + counter;
        }
        String id = label.replaceAll("[^a-zA-Z0-9]", "");
        if (id.isEmpty()) {
            return "element" + counter;
        }
        return Character.toLowerCase(id.charAt(0)) + id.substring(1);
    }

    private record Connector(String source, String target, String caption) { }

    // Structurizr requires distinct descriptions for the same ordered pair. Keep the original
    // relation type and identity in the connector properties, independent of its view caption.
    private String uniqueDescription(String src, String tgt, String type, Map<Connector, Integer> used) {
        String base = inline(type);
        var key = new Connector(src, tgt, base.toLowerCase(Locale.ROOT));
        if (used.putIfAbsent(key, 1) == null) return base;
        String suffix;
        do {
            suffix = " [" + used.merge(key, 1, Integer::sum) + "]";
        } while (used.putIfAbsent(new Connector(src, tgt, key.caption() + suffix), 1) != null);
        return base + suffix;
    }

    private String inline(String text) {
        String value = escapeQuotes(text).replace("\r\n", "\n").replace('\r', '\n').replace("\n", "\\n");
        return value.endsWith("\\") ? value + " " : value;
    }

    private void property(StringBuilder sb, String key, String raw) {
        // Structurizr rejects blank property values. Absent optional evidence stays absent;
        // do not trim nonblank values; keep meaningful surrounding whitespace.
        if (raw == null || raw.isBlank()) return;
        String indent = "                ";
        String display = escapeQuotes(raw.replace("\r\n", "\n").replace('\r', '\n').replace("\n", "\\n"));
        sb.append(indent).append('"').append(key).append("\" ");
        if (display.endsWith("\\")) {
            sb.append("\"\"\"\n").append(indent).append("    ").append(display).append('\n').append(indent).append("\"\"\"\n");
        } else {
            sb.append('"').append(display).append("\"\n");
        }
        // The DSL parser expands literal backslash-n even in text blocks, normalizes line endings
        // and strips indentation at the start of a block. Keep the exact original alongside the readable value.
        if (raw.contains("\\n") || raw.contains("\r") || display.endsWith("\\") && !raw.equals(raw.stripLeading())) {
            String encoded = java.util.Base64.getEncoder().encodeToString(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            sb.append(indent).append('"').append(key).append(".utf8Base64\" \"").append(encoded).append("\"\n");
        }
    }

    private String escapeQuotes(String s) {
        return s == null ? "" : s.replace("\"", "\\\"");
    }
}
