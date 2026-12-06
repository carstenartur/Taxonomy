package com.taxonomy.export;

import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;

import java.util.HashMap;
import java.util.Map;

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
        int counter = 1;

        for (DiagramNode node : model.nodes()) {
            // Container-only nodes are visual grouping constructs — skip them
            // so that they do not become false architecture semantics in the export.
            if (node.container()) continue;
            // Use node.id() to guarantee uniqueness; fall back to label for readability
            String id = sanitizeId(node.id(), counter++);
            // Ensure uniqueness even after sanitization
            String baseId = id;
            while (idMap.containsValue(id)) id = baseId + "_" + counter++;
            idMap.put(node.id(), id);
            // The neutral graph has no C4 system/container hierarchy. Custom elements
            // preserve its taxonomy semantics without inventing software boundaries.
            String c4Type = "element";
            sb.append("        ").append(id).append(" = ").append(c4Type)
                    .append(" \"").append(escapeQuotes(node.label() + " [" + node.id() + "]")).append("\"");
            if (node.type() != null && !node.type().isEmpty()) {
                sb.append(" \"").append(escapeQuotes(node.type())).append("\"");
            }
            sb.append(" {\n            properties {\n");
            sb.append("                \"taxonomy.id\" \"").append(escapeQuotes(node.id())).append("\"\n");
            sb.append("                \"taxonomy.label\" \"").append(escapeQuotes(node.label())).append("\"\n");
            CatalogueExportProperties.from(node.catalogueOrigin()).forEach((key, value) -> appendCatalogueProperty(sb, key, value));
            CatalogueGlossaryProperties.from(node.catalogueTerm()).forEach((key, value) -> appendCatalogueProperty(sb, key, value));
            if (node.catalogueUuid() != null) {
                sb.append("                \"taxonomy.catalogueUuid\" \"").append(escapeQuotes(node.catalogueUuid())).append("\"\n");
            }
            sb.append("            }\n        }\n");
        }

        if (!model.nodes().isEmpty() && !model.edges().isEmpty()) {
            sb.append('\n');
        }

        for (DiagramEdge edge : model.edges()) {
            // Skip edges referencing nodes not declared in the model
            if (!idMap.containsKey(edge.sourceId()) || !idMap.containsKey(edge.targetId())) {
                continue;
            }
            String src = idMap.get(edge.sourceId());
            String tgt = idMap.get(edge.targetId());
            String desc = edge.relationType() != null ? edge.relationType() : "";
            sb.append("        ").append(src).append(" -> ").append(tgt)
                    .append(" \"").append(escapeQuotes(desc)).append("\"")
                    .append('\n');
        }

        sb.append("    }\n\n");
        sb.append("    views {\n");
        sb.append("        custom \"overview\" {\n");
        sb.append("            include *\n");
        sb.append("            autoLayout\n");
        sb.append("        }\n");
        sb.append("    }\n");
        sb.append("}\n");

        return sb.toString();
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

    private void appendCatalogueProperty(StringBuilder sb, String key, String raw) {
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
