package com.taxonomy.catalog.administration;

import com.taxonomy.dto.AdministrativeSourceMatch.ModelEdge;
import com.taxonomy.dto.AdministrativeSourceMatch.ModelNode;
import com.taxonomy.dto.AdministrativeSourceMatch.ModelView;
import tools.jackson.databind.ObjectMapper;

import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static javax.xml.stream.XMLStreamConstants.END_ELEMENT;
import static javax.xml.stream.XMLStreamConstants.START_ELEMENT;

/** Selected published ArchiMate views. Their relationships describe the external model only. */
public final class PublicReferenceModelCatalogue {
    public static final int EIRA_BYTES = 4_983_651;
    private static final String NAMESPACE = "http://www.opengroup.org/xsd/archimate/3.0/";
    private static final String BASE = "/catalogue/administration/models/";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final List<Original> ORIGINALS = List.of(load("originals.json", Original[].class));
    private static final List<ModelView> BUNDLED = bundled();

    private PublicReferenceModelCatalogue() {}

    record Selection(String id, List<String> terms, List<String> relationships) {}
    record Original(String scheme, String version, String publisher, String jurisdiction, String sourceUri,
                            String sha256, int size, String modelId, List<Selection> selections) {}
    private record Diagram(String name, Set<String> relationships) {}

    public static List<ModelView> views() {
        return BUNDLED;
    }

    /** Called only for a user-supplied EIRA file in the private workspace import. */
    public static List<ModelView> readEira(byte[] xml) {
        return project("EIRA", xml);
    }

    private static List<ModelView> bundled() {
        List<ModelView> views = new ArrayList<>();
        for (String file : List.of("fitko-views.json", "gemma-views.json"))
            views.addAll(List.of(load(file, ModelView[].class)));
        return List.copyOf(views);
    }

    private static <T> T load(String name, Class<T> type) {
        try (InputStream stream = PublicReferenceModelCatalogue.class.getResourceAsStream(BASE + name)) {
            if (stream == null) throw new IOException("Missing catalogue resource " + name);
            return MAPPER.readValue(stream, type);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load published model metadata", e);
        }
    }

    /** Also used by the offline maintainer check for the two bundled models. */
    static List<ModelView> project(String scheme, byte[] xml) {
        Original original = ORIGINALS.stream().filter(item -> item.scheme().equals(scheme)).findFirst().orElseThrow();
        return project(original, xml);
    }

    static List<ModelView> project(Original original, byte[] xml) {
        if (xml == null || xml.length != original.size() || !hash(xml).equals(original.sha256()))
            throw new IllegalArgumentException("Expected the pinned " + original.scheme() + " ArchiMate exchange XML, version " + original.version());
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try {
            XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
            try {
                return select(original, reader);
            } finally {
                reader.close();
            }
        } catch (XMLStreamException e) {
            throw new IllegalArgumentException("Invalid ArchiMate source for " + original.scheme(), e);
        }
    }

    private static List<ModelView> select(Original original, XMLStreamReader reader) throws XMLStreamException {
        Map<String, ModelNode> nodes = new HashMap<>();
        Map<String, ModelEdge> edges = new HashMap<>();
        Map<String, Diagram> diagrams = new HashMap<>();
        Set<String> wantedEdges = new HashSet<>();
        Set<String> wantedViews = new HashSet<>();
        for (Selection view : original.selections()) {
            wantedViews.add(view.id());
            wantedEdges.addAll(view.relationships());
        }
        reader.nextTag();
        if (!NAMESPACE.equals(reader.getNamespaceURI()) || !"model".equals(reader.getLocalName())
                || !original.modelId().equals(reader.getAttributeValue(null, "identifier")))
            throw new IllegalArgumentException("Unexpected original model identity");
        while (reader.hasNext()) {
            if (reader.next() != START_ELEMENT || !NAMESPACE.equals(reader.getNamespaceURI())) continue;
            String id = reader.getAttributeValue(null, "identifier");
            String type = reader.getAttributeValue(XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, "type");
            switch (reader.getLocalName()) {
                case "element" -> nodes.put(id, new ModelNode(id, type, readName(reader, null)));
                case "relationship" -> {
                    if (wantedEdges.contains(id)) {
                        var attributes = new LinkedHashMap<String, String>();
                        for (String key : List.of("accessType", "isDirected")) {
                            String value = reader.getAttributeValue(null, key);
                            if (value != null) attributes.put(key, value);
                        }
                        String source = reader.getAttributeValue(null, "source");
                        String target = reader.getAttributeValue(null, "target");
                        String name = readName(reader, null);
                        if (!name.isEmpty()) attributes.put("name", name);
                        edges.put(id, new ModelEdge(id, type, source, target, Map.copyOf(attributes)));
                    }
                }
                case "view" -> {
                    if (wantedViews.contains(id)) {
                        Set<String> connections = new HashSet<>();
                        String name = readName(reader, connections);
                        diagrams.put(id, new Diagram(name, connections));
                    }
                }
                default -> { /* Other exchange structures only describe layout or metadata. */ }
            }
        }
        List<ModelView> result = new ArrayList<>();
        for (Selection selection : original.selections()) {
            Diagram diagram = diagrams.get(selection.id());
            if (diagram == null || !diagram.relationships().containsAll(selection.relationships()))
                throw new IllegalArgumentException("Relationship absent from original view " + selection.id());
            List<ModelEdge> selected = selection.relationships().stream().map(edges::get).toList();
            var endpoints = new TreeMap<String, ModelNode>();
            for (ModelEdge edge : selected) {
                if (edge == null || !nodes.containsKey(edge.source()) || !nodes.containsKey(edge.target()))
                    throw new IllegalArgumentException("Could not resolve original relation endpoints in " + selection.id());
                endpoints.put(edge.source(), nodes.get(edge.source()));
                endpoints.put(edge.target(), nodes.get(edge.target()));
            }
            result.add(new ModelView(original.scheme(), selection.id(), diagram.name(), original.version(),
                    original.publisher(), original.jurisdiction(), original.sourceUri(), original.sha256(),
                    selection.terms(), List.copyOf(endpoints.values()), selected));
        }
        return List.copyOf(result);
    }

    /** Only a direct name belongs to the current element. A diagram may contain nested placements. */
    private static String readName(XMLStreamReader reader, Set<String> connections) throws XMLStreamException {
        String name = "";
        int depth = 1;
        while (depth != 0) {
            int event = reader.next();
            if (event == START_ELEMENT) {
                depth++;
                if (!NAMESPACE.equals(reader.getNamespaceURI())) continue;
                if (depth == 2 && "name".equals(reader.getLocalName()) && name.isEmpty()) {
                    name = reader.getElementText();
                    depth--;
                } else if (connections != null && "connection".equals(reader.getLocalName())) {
                    String relationship = reader.getAttributeValue(null, "relationshipRef");
                    if (relationship != null) connections.add(relationship);
                }
            } else if (event == END_ELEMENT) {
                depth--;
            }
        }
        return name;
    }

    private static String hash(byte[] xml) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(xml));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
