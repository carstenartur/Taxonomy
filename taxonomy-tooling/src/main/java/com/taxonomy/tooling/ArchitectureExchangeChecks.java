package com.taxonomy.tooling;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.XMLConstants;
import javax.xml.crypto.OctetStreamData;
import javax.xml.crypto.dsig.CanonicalizationMethod;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.spec.C14NMethodParameterSpec;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;

/** Read-only comparisons of a vendor MDG and a consumer's ArchiMate Open Exchange re-export. */
final class ArchitectureExchangeChecks {
    private static final String MDG = "NAFv4-ADMBw-MDG-2026.05.xml";
    private static final String ARCHIMATE = "http://www.opengroup.org/xsd/archimate/3.0/";
    private static final String XSI = XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI;

    private ArchitectureExchangeChecks() { }

    static int run(String command, String[] args, Path directory, PrintStream out, PrintStream error) {
        try {
            return "check-admbw-source".equals(command) ? compareMdg(args, directory, out, error)
                    : compareConsumer(args, directory, out, error);
        } catch (Exception failure) {
            error.println(failure.getMessage());
            return 1;
        }
    }

    private static int compareMdg(String[] args, Path directory, PrintStream out, PrintStream error) throws Exception {
        if (args.length != 1) {
            error.println("Usage: check-admbw-source official-mdg.zip");
            return 2;
        }
        var fixture = directory.resolve("taxonomy-sparx-mapping/src/test/resources/admbw/" + MDG + ".gz");
        byte[] official = officialXml(directory.resolve(args[0]));
        byte[] reference;
        try (var input = new GZIPInputStream(Files.newInputStream(fixture))) {
            reference = limited(input, 4 * 1024 * 1024);
        }
        byte[] canonical = structure(official);
        boolean equal = Arrays.equals(canonical, structure(reference));
        var result = new LinkedHashMap<String,Object>();
        result.put("edition", "2026.05");
        result.put("officialSha256", digest(official));
        result.put("fixtureSha256", digest(reference));
        result.put("comparedStructureSha256", digest(canonical));
        result.put("excludedAttribute", "MDG.Technology/Documentation/@supportURI");
        result.put("equal", equal);
        out.println(FlatJson.pretty(result));
        return equal ? 0 : 1;
    }

    private static int compareConsumer(String[] args, Path directory, PrintStream out, PrintStream error) throws Exception {
        var arguments = new ArrayList<>(List.of(args));
        boolean requireLossless = arguments.remove("--require-lossless");
        if (arguments.size() != 2) {
            error.println("Usage: compare-archimate-consumer input.xml consumer.xml [--require-lossless]");
            return 2;
        }
        var first = records(directory.resolve(arguments.getFirst()));
        var second = records(directory.resolve(arguments.getLast()));
        var comparison = new LinkedHashMap<String,Object>();
        boolean equal = true;
        for (var entry : first.groups.entrySet()) {
            var before = entry.getValue();
            var after = second.groups.get(entry.getKey());
            int input = total(before), output = total(after);
            int shared = before.entrySet().stream().mapToInt(e -> Math.min(e.getValue(), after.getOrDefault(e.getKey(), 0))).sum();
            var count = new LinkedHashMap<String,Integer>();
            count.put("input", input); count.put("output", output);
            count.put("missing", input - shared); count.put("added", output - shared);
            comparison.put(entry.getKey(), count);
            equal &= input == shared && output == shared;
        }
        var result = new LinkedHashMap<String,Object>();
        result.put("inputSha256", first.digest);
        result.put("consumerOutputSha256", second.digest);
        result.put("comparison", comparison);
        out.println(FlatJson.pretty(result));
        return !requireLossless || equal ? 0 : 1;
    }

    /** Read the named entry in literal ZIP or gzip-wrapped ZIP deliveries, without extracting files. */
    private static byte[] officialXml(Path path) throws IOException {
        boolean wrapped;
        try (var file = Files.newInputStream(path)) {
            wrapped = file.read() == 0x1f && file.read() == 0x8b;
        }
        if (!wrapped) return entry(path);
        Path archive = Files.createTempFile("admbw-mdg-", ".zip");
        try {
            try (var file = Files.newInputStream(path); var input = new GZIPInputStream(file);
                 var output = Files.newOutputStream(archive)) {
                input.transferTo(output);
            }
            return entry(archive);
        } finally {
            Files.deleteIfExists(archive);
        }
    }

    private static byte[] entry(Path archive) throws IOException {
        try (var zip = new ZipFile(archive.toFile())) {
            var entry = zip.getEntry(MDG);
            if (entry == null) throw new IOException("Missing archive entry " + MDG);
            try (var data = zip.getInputStream(entry)) {
                return limited(data, 4 * 1024 * 1024);
            }
        }
    }

    private static byte[] limited(InputStream input, int limit) throws IOException {
        byte[] bytes = input.readNBytes(limit + 1);
        if (bytes.length > limit) throw new IOException("XML or archive exceeds the comparison size limit");
        return bytes;
    }

    private static byte[] structure(byte[] xml) throws Exception {
        var root = XmlSupport.parse(new ByteArrayInputStream(xml)).getDocumentElement();
        var docs = XmlSupport.child(root, "Documentation");
        if (!"MDG.Technology".equals(root.getTagName()) || root.getNamespaceURI() != null || docs == null
                || docs.getNamespaceURI() != null || !"2026.05".equals(docs.getAttribute("version")))
            throw new IOException("Expected the ADMBw 2026.05 MDG technology");
        docs.removeAttribute("supportURI");
        // Use the JDK's W3C exclusive C14N implementation, retaining significant text and attribute values.
        var factory = TransformerFactory.newDefaultInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        var serialized = new ByteArrayOutputStream();
        var transform = factory.newTransformer();
        transform.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transform.transform(new DOMSource(root), new StreamResult(serialized));
        var c14n = XMLSignatureFactory.getInstance("DOM").newCanonicalizationMethod(
                CanonicalizationMethod.EXCLUSIVE, (C14NMethodParameterSpec) null);
        var bytes = (OctetStreamData) c14n.transform(new OctetStreamData(new ByteArrayInputStream(serialized.toByteArray())), null);
        return bytes.getOctetStream().readAllBytes();
    }

    private record Model(String digest, Map<String,Map<List<String>,Integer>> groups) { }

    private static Model records(Path path) throws Exception {
        byte[] xml = Files.readAllBytes(path);
        var root = XmlSupport.parse(new ByteArrayInputStream(xml)).getDocumentElement();
        if (!ARCHIMATE.equals(root.getNamespaceURI()) || !"model".equals(root.getLocalName()))
            throw new IOException("Expected an ArchiMate exchange model in " + path);
        var definitions = new HashMap<String,String>();
        for (var def : elements(root.getElementsByTagNameNS(ARCHIMATE, "propertyDefinition"))) {
            var names = children(def, "name");
            definitions.put(optional(def, "identifier"), names.isEmpty() ? null : leadingText(names.getFirst()));
        }
        var groups = new LinkedHashMap<String,Map<List<String>,Integer>>();
        for (String kind : List.of("element","relationship","view","node","connection","propertyValue","propertyValueIgnoringWhitespace"))
            groups.put(kind, new HashMap<>());
        for (String kind : List.of("name", "documentation", "label")) {
            groups.put(kind, new HashMap<>());
            groups.put(kind + "IgnoringLanguage", new HashMap<>());
        }
        var owners = new ArrayList<Element>();
        owners.add(root);
        owners.addAll(elements(root.getElementsByTagName("*")));
        for (var owner : owners) {
            String id = owner.getAttribute("identifier");
            if (ARCHIMATE.equals(owner.getNamespaceURI())) {
                List<String> fields = switch (owner.getLocalName()) {
                    case "element" -> List.of(id, owner.getAttributeNS(XSI, "type"));
                    case "relationship" -> List.of(id, owner.getAttributeNS(XSI, "type"), owner.getAttribute("source"), owner.getAttribute("target"));
                    case "view" -> List.of(id);
                    case "node" -> List.of(id, owner.getAttribute("elementRef"));
                    case "connection" -> List.of(id, owner.getAttribute("relationshipRef"), owner.getAttribute("source"), owner.getAttribute("target"));
                    default -> List.of();
                };
                if (!fields.isEmpty()) groups.get(owner.getLocalName()).merge(fields, 1, Integer::sum);
                if (owner == root || !fields.isEmpty()) collectLocalizedText(owner, id, groups);
            }
            for (var container : children(owner, "properties")) for (var p : children(container, "property")) {
                String key = definitions.get(optional(p, "propertyDefinitionRef"));
                for (var value : children(p, "value")) {
                    var text = leadingText(value);
                    groups.get("propertyValue").merge(Arrays.asList(optional(owner, "identifier"), key, text), 1, Integer::sum);
                    var aligned = new StringBuilder();
                    text.codePoints().filter(cp -> !Character.isWhitespace(cp) && !Character.isSpaceChar(cp) && cp != 0x85)
                            .forEach(aligned::appendCodePoint);
                    groups.get("propertyValueIgnoringWhitespace").merge(Arrays.asList(optional(owner, "identifier"), key, aligned.toString()), 1, Integer::sum);
                }
            }
        }
        return new Model(digest(xml), groups);
    }

    private static void collectLocalizedText(Element owner, String id, Map<String,Map<List<String>,Integer>> groups) {
        for (Node n = owner.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element child) || !ARCHIMATE.equals(child.getNamespaceURI())) continue;
            String kind = child.getLocalName();
            if (!"name".equals(kind) && !"documentation".equals(kind) && !"label".equals(kind)) continue;
            String text = child.getTextContent();
            String ownerType = owner.getLocalName();
            groups.get(kind).merge(List.of(ownerType, id, language(child), text), 1, Integer::sum);
            groups.get(kind + "IgnoringLanguage").merge(List.of(ownerType, id, text), 1, Integer::sum);
        }
    }

    private static String language(Element text) {
        for (Node n = text; n instanceof Element ancestor; n = n.getParentNode()) {
            if (ancestor.hasAttributeNS(XMLConstants.XML_NS_URI, "lang")) {
                // XML language is inherited. An empty value resets it and language tags are case-insensitive.
                return ancestor.getAttributeNS(XMLConstants.XML_NS_URI, "lang").toLowerCase(Locale.ROOT);
            }
        }
        return "";
    }

    private static int total(Map<List<String>,Integer> values) { return values.values().stream().mapToInt(Integer::intValue).sum(); }

    private static List<Element> children(Element e, String tag) {
        return XmlSupport.children(e, tag).stream().filter(child -> ARCHIMATE.equals(child.getNamespaceURI())).toList();
    }

    private static List<Element> elements(NodeList nodes) {
        var result = new ArrayList<Element>(nodes.getLength());
        for (int i = 0; i < nodes.getLength(); i++) result.add((Element) nodes.item(i));
        return result;
    }

    private static String optional(Element e, String name) { return e.hasAttribute(name) ? e.getAttribute(name) : null; }

    private static String leadingText(Element e) {
        var text = new StringBuilder();
        for (Node n = e.getFirstChild(); n != null && !(n instanceof Element); n = n.getNextSibling())
            if (n instanceof Text) text.append(n.getNodeValue());
        return text.toString();
    }

    private static String digest(byte[] bytes) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
