package com.taxonomy.catalog.administration;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Independent DOM reconstruction of the redistributable views, including their exact JSON encoding. */
class BundledReferenceModelReproductionTest {
    private static final String RESOURCES = "/catalogue/administration/models/";
    private static final String NS = "http://www.opengroup.org/xsd/archimate/3.0/";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> BUNDLED = Set.of("FITKO", "GEMMA");

    @Test void reconstructsTheBundledFilesFromThePublishersOriginals() throws Exception {
        String inputs = System.getProperty("taxonomy.reference.bundledOriginals", System.getProperty("taxonomy.reference.originals"));
        assumeTrue(inputs != null && !inputs.isBlank(), "Supply the local FITKO and GEMMA XML originals");
        String output = System.getProperty("taxonomy.reference.output");
        var verified = new HashSet<String>();
        for (JsonNode source : JSON.readTree(resource("originals.json"))) {
            String scheme = source.required("scheme").asString();
            if (!BUNDLED.contains(scheme)) continue;
            assertTrue(verified.add(scheme), "Duplicate manifest entry " + scheme);
            String stem = scheme.toLowerCase(Locale.ROOT);
            Path original = Path.of(inputs, stem + ".xml");
            assertEquals(source.required("size").asLong(), Files.size(original), "Original size for " + scheme);
            byte[] xml = Files.readAllBytes(original);
            assertEquals(source.required("sha256").asString(), HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(xml)), "Original digest for " + scheme);
            byte[] excerpt = project(source, xml);
            String filename = stem + "-views.json";
            if (output != null)
                Files.write(Files.createDirectories(Path.of(output)).resolve(filename), excerpt);
            assertArrayEquals(resource(filename), excerpt, filename);
        }
        assertEquals(BUNDLED, verified);
    }

    private static byte[] resource(String filename) throws IOException {
        try (var stream = Objects.requireNonNull(BundledReferenceModelReproductionTest.class.getResourceAsStream(RESOURCES + filename))) {
            return stream.readAllBytes();
        }
    }

    private static byte[] project(JsonNode source, byte[] xml) throws Exception {
        var factory = DocumentBuilderFactory.newDefaultNSInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var root = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml)).getDocumentElement();
        assertEquals(NS, root.getNamespaceURI());
        assertEquals("model", root.getLocalName());
        assertEquals(source.required("modelId").asString(), root.getAttribute("identifier"));
        var elements = index(root, "element");
        var relationships = index(root, "relationship");
        var diagrams = index(root, "view");
        var result = JSON.createArrayNode();
        for (JsonNode selection : source.required("selections")) {
            String id = selection.required("id").asString();
            Element diagram = Objects.requireNonNull(diagrams.get(id), id);
            ObjectNode view = result.addObject();
            view.set("scheme", source.required("scheme"));
            view.put("externalId", id).put("title", name(diagram));
            for (String field : new String[]{"version", "publisher", "jurisdiction", "sourceUri"})
                view.set(field, source.required(field));
            view.set("sourceSha256", source.required("sha256"));
            view.set("terms", selection.required("terms"));
            var nodes = view.putArray("nodes");
            var edges = view.putArray("edges");
            var endpoints = new TreeSet<String>();
            var inView = new HashSet<String>();
            var connections = diagram.getElementsByTagNameNS(NS, "connection");
            for (int i = 0, count = connections.getLength(); i < count; i++)
                inView.add(((Element) connections.item(i)).getAttribute("relationshipRef"));
            for (JsonNode ref : selection.required("relationships")) {
                String key = ref.asString();
                assertTrue(inView.contains(key), () -> "Relationship " + key + " absent from view " + id);
                Element edge = Objects.requireNonNull(relationships.get(key), key);
                var projected = edges.addObject().put("id", key).put("type", type(edge));
                for (String end : new String[]{"source", "target"}) {
                    String endpoint = edge.getAttribute(end);
                    endpoints.add(endpoint);
                    projected.put(end, endpoint);
                }
                var qualifiers = projected.putObject("qualifiers");
                for (String field : new String[]{"accessType", "isDirected"})
                    if (edge.hasAttribute(field)) qualifiers.put(field, edge.getAttribute(field));
                String label = name(edge);
                if (!label.isEmpty()) qualifiers.put("name", label);
            }
            for (String endpoint : endpoints) {
                Element node = Objects.requireNonNull(elements.get(endpoint), endpoint);
                nodes.addObject().put("id", endpoint).put("type", type(node)).put("name", name(node));
            }
        }
        var separators = Separators.createDefaultInstance().withObjectNameValueSpacing(Separators.Spacing.AFTER)
                .withObjectEmptySeparator("").withArrayEmptySeparator("");
        var indent = new DefaultIndenter("  ", "\n");
        var printer = new DefaultPrettyPrinter(separators).withObjectIndenter(indent).withArrayIndenter(indent);
        return (JSON.writer().with(printer).writeValueAsString(result) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static Map<String, Element> index(Element root, String type) {
        var index = new HashMap<String, Element>();
        var entries = root.getElementsByTagNameNS(NS, type);
        for (int i = 0, count = entries.getLength(); i < count; i++) {
            var element = (Element) entries.item(i);
            index.put(element.getAttribute("identifier"), element);
        }
        return index;
    }

    private static String type(Element element) {
        return element.getAttributeNS(XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, "type");
    }

    private static String name(Element element) {
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling())
            if (NS.equals(child.getNamespaceURI()) && "name".equals(child.getLocalName()))
                return child.getTextContent();
        return "";
    }
}
