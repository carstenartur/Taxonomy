package com.taxonomy.tooling;

import org.w3c.dom.Element;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Exact ArchiMate C3T UUID matches and model incidence statistics; no functional relations are inferred. */
final class NispCatalogueCrosswalk {
    private static final String ARCHIMATE_3 = "http://www.opengroup.org/xsd/archimate/3.0/";

    private NispCatalogueCrosswalk() {}

    static Map<String, Object> read(Path file, String expectedDigest, Map<String, String> codesByUuid,
            Map<String, Map<?, ?>> nodes) throws IOException {
        String digest = CatalogueOverlayProposalGenerator.sha256(file);
        if (!digest.equalsIgnoreCase(expectedDigest)) throw new IllegalArgumentException("NISP model digest mismatch");
        Element model = XmlSupport.parse(file).getDocumentElement();
        if (!"model".equals(model.getLocalName()) || !ARCHIMATE_3.equals(model.getNamespaceURI()))
            throw new IllegalArgumentException("Expected an ArchiMate 3 exchange model");
        String uuidProperty = uuidProperty(model);

        var matches = new TreeMap<String, Map<String, Object>>();
        var codesByModelElement = new HashMap<String, String>();
        var modelIds = new HashSet<String>();
        var modelUuids = new HashSet<String>();
        var unmatched = new TreeMap<String, String>();
        int changedTitles = 0;
        for (Element element : XmlSupport.children(requireChild(model, "elements"), "element")) {
            String id = element.getAttribute("identifier");
            if (id.isBlank() || !modelIds.add(id))
                throw new IllegalArgumentException("Missing or duplicate ArchiMate identifier: " + id);
            String uuid = c3Uuid(element, uuidProperty);
            if (uuid == null) continue;
            if (!modelUuids.add(uuid)) throw new IllegalArgumentException("Ambiguous C3T UUID: " + uuid);
            String code = codesByUuid.get(uuid);
            if (code == null) {
                unmatched.put(uuid, id);
                continue;
            }
            String name = XmlSupport.childText(element, "name");
            var match = new LinkedHashMap<String, Object>();
            match.put("modelId", id);
            if (!name.equals(nodes.get(code).get("Title"))) {
                changedTitles++;
                match.put("modelTitle", name);
            }
            matches.put(code, match);
            codesByModelElement.put(id, code);
        }
        var countsByCode = new HashMap<String, Integer>();
        int one = 0;
        int both = 0;
        var relations = XmlSupport.children(requireChild(model, "relationships"), "relationship");
        for (Element relation : relations) {
            String source = codesByModelElement.get(relation.getAttribute("source"));
            String target = codesByModelElement.get(relation.getAttribute("target"));
            if (source != null && target != null) {
                both++;
            } else if (source != null || target != null) {
                one++;
                countsByCode.merge(source != null ? source : target, 1, Integer::sum);
            }
        }
        matches.forEach((code, match) -> match.put("relationsWithOneMatchedEndpoint", countsByCode.getOrDefault(code, 0)));
        if (!digest.equals(CatalogueOverlayProposalGenerator.sha256(file)))
            throw new IOException("NISP model changed during preparation");
        var result = new LinkedHashMap<String, Object>();
        result.put("modelSha256", digest);
        result.put("modelTitle", XmlSupport.childText(model, "name"));
        result.put("modelId", model.getAttribute("identifier"));
        result.put("modelElements", modelIds.size());
        result.put("modelRelations", relations.size());
        result.put("c3Uuids", modelUuids.size());
        result.put("exactMatches", matches.size());
        result.put("changedTitles", changedTitles);
        result.put("relationsWithOneMatchedEndpoint", one);
        result.put("relationsWithBothMatchedEndpoints", both);
        result.put("matches", matches);
        result.put("unmatched", unmatched);
        return result;
    }

    private static Element requireChild(Element model, String localName) {
        Element child = XmlSupport.child(model, localName);
        if (child == null) throw new IllegalArgumentException("ArchiMate model is missing " + localName);
        return child;
    }

    private static String uuidProperty(Element model) {
        String uuidProperty = null;
        var ids = new HashSet<String>();
        for (Element definition : XmlSupport.children(requireChild(model, "propertyDefinitions"), "propertyDefinition")) {
            String id = definition.getAttribute("identifier");
            if (id.isBlank() || !ids.add(id))
                throw new IllegalArgumentException("Missing or duplicate property definition: " + id);
            if ("C3T UUID".equals(XmlSupport.childText(definition, "name"))) {
                if (uuidProperty != null) throw new IllegalArgumentException("Multiple C3T UUID definitions");
                uuidProperty = id;
            }
        }
        if (uuidProperty == null) throw new IllegalArgumentException("C3T UUID property definition is missing");
        return uuidProperty;
    }

    private static String c3Uuid(Element element, String uuidProperty) {
        String uuid = null;
        for (Element property : XmlSupport.children(XmlSupport.child(element, "properties"), "property")) {
            if (uuidProperty.equals(property.getAttribute("propertyDefinitionRef"))) {
                var values = XmlSupport.children(property, "value");
                if (uuid != null || values.size() != 1)
                    throw new IllegalArgumentException("Multiple C3T UUID values on " + element.getAttribute("identifier"));
                uuid = CatalogueReleasePreparation.uuid(XmlSupport.text(values.getFirst()));
            }
        }
        return uuid;
    }
}
