package com.taxonomy.export;

import com.taxonomy.diagram.DiagramCanonicalEvidence;
import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.visio.VisioConnect;
import com.taxonomy.visio.VisioDocument;
import com.taxonomy.visio.VisioPage;
import com.taxonomy.visio.VisioProperty;
import com.taxonomy.visio.VisioShape;

import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Maps the positioned editor scene to editable Visio shapes and glued connectors. */
public final class CanonicalVisioScene {
    private static final double PIXELS_PER_INCH = 96;

    private CanonicalVisioScene() { }

    public record Source(String repositoryId, String workspaceScopeKey, String branch, String commit,
                         String kind, long revision, String layoutMode, Long layoutRevision) { }

    public static byte[] render(VisioPackageBuilder writer, DiagramScene scene, DiagramCanonicalEvidence evidence,
                                Source source, Locale locale) throws IOException {
        var document = new VisioDocument();
        document.setGerman("de".equals(locale.getLanguage()));
        var page = new VisioPage("0", scene.title());
        document.getPages().add(page);
        var authority = document.getProperties();
        putText(authority, "repositoryId", source.repositoryId());
        putText(authority, "workspaceScopeKey", source.workspaceScopeKey());
        putText(authority, "branch", source.branch());
        putText(authority, "source", source.kind());
        putText(authority, "layout", source.layoutMode());
        putText(authority, "commit", source.commit());
        if ("WORKSPACE_REVISION".equals(source.kind())) {
            putText(authority, "revision", Long.toString(source.revision()));
            if (source.layoutRevision() != null) putText(authority, "layoutRevision", source.layoutRevision().toString());
        }
        putText(authority, "viewId", evidence.viewId());
        if (!evidence.analysisSources().isEmpty()) {
            putText(authority, "analysisSources", VisioHandoffProfile.json(evidence.analysisSources()));
        }

        var nativeIds = new HashMap<String, String>();
        for (var node : scene.nodes()) {
            String nativeId = Integer.toString(nativeIds.size() + 1);
            nativeIds.put(node.id(), nativeId);
            var shape = new VisioShape(nativeId, node.id() + "\n" + com.taxonomy.dto.CatalogueTerm.displayLabel(
                    node.label(), node.catalogueTerm(), document.isGerman()),
                    (node.x() + node.width() / 2) / PIXELS_PER_INCH,
                    (scene.height() - node.y() - node.height() / 2) / PIXELS_PER_INCH,
                    node.width() / PIXELS_PER_INCH, node.height() / PIXELS_PER_INCH, node.type(), false);
            var properties = shape.getProperties();
            putText(properties, "id", node.id());
            putText(properties, "type", node.type());
            putText(properties, "label", node.label());
            putText(properties, "catalogueUuid", node.catalogueUuid());
            CatalogueExportProperties.from(node.catalogueOrigin()).forEach((key, value) ->
                    properties.put(key, VisioProperty.text(value)));
            CatalogueGlossaryProperties.from(node.catalogueTerm()).forEach((key, value) ->
                    properties.put(key, VisioProperty.text(value)));
            putText(properties, "parentId", node.parentId());
            properties.put("taxonomy.container", VisioProperty.bool(node.container()));
            if (node.responsibility() != null) VisioDiagramService.putResponsibility(properties, node.responsibility());
            page.getShapes().add(shape);
        }

        for (var edge : scene.edges()) {
            var connector = new VisioConnect(nativeIds.get(edge.sourceId()), nativeIds.get(edge.targetId()), edge.relationType());
            var properties = connector.getProperties();
            putText(properties, "id", edge.id());
            putText(properties, "type", edge.relationType());
            putText(properties, "sourceId", edge.sourceId());
            putText(properties, "targetId", edge.targetId());
            putText(properties, "relationCategory", edge.relationCategory());
            var recorded = evidence.relationships().get(edge.id());
            if (recorded != null) {
                putText(properties, "status", recorded.status());
                if (recorded.status() != null) {
                    properties.put("taxonomy.proposed", VisioProperty.bool(DiagramPresentation.canonicalRelationshipProposed(evidence, edge.id())));
                }
                putText(properties, "provenance", recorded.provenance());
                if (recorded.confidence() != null) properties.put("taxonomy.confidence", VisioProperty.number(recorded.confidence()));
                if (!recorded.witnesses().isEmpty()) putText(properties, "witnesses", VisioHandoffProfile.json(recorded.witnesses()));
            }
            page.getConnects().add(connector);
        }
        VisioEvidencePages.appendCatalogue(document, page);
        VisioGlossaryPages.append(document, page);
        return writer.build(document);
    }

    private static void putText(Map<String, VisioProperty> properties, String name, String value) {
        if (value != null) properties.put("taxonomy." + name, VisioProperty.text(value));
    }
}
