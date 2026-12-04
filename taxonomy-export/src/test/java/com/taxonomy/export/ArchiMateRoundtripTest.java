package com.taxonomy.export;

import com.taxonomy.archimate.exchange.ArchiMateExchangeProfile;
import com.taxonomy.archimate.exchange.ArchiMateExchangeReader;
import com.taxonomy.archimate.exchange.ArchiMateIds;
import com.taxonomy.archimate.exchange.ArchiMateSchema;
import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;

import com.taxonomy.archimate.*;
import com.taxonomy.diagram.*;
import com.taxonomy.model.RelationType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** Canonical graph -> normative XML -> clean profile import -> semantic comparison. */
class ArchiMateRoundtripTest {
    private final ArchiMateDiagramService converter = new ArchiMateDiagramService();
    private final ArchiMateXmlExporter exporter = new ArchiMateXmlExporter();
    private final ArchiMateExchangeReader reader = new ArchiMateExchangeReader();

    @Test
    void relationshipMeasurementMustBeRecordedOrExplicitlyUnavailable() {
        var model = converter.convert(representative());
        var relation = model.relationships().getFirst();
        var conflict = new ArchiMateExportMetadata("snapshot", Map.of(), Map.of(),
                Map.of(relation.id(), Map.of("taxonomy.relevanceUnrecorded", ArchiMateProperty.flag(true))), List.of()).apply(model);
        assertThrows(IllegalArgumentException.class, () -> reader.read(exporter.export(conflict)));
        var xml = ArchiMateSchema.parse(exporter.export(model));
        var edge = (org.w3c.dom.Element) xml.getElementsByTagNameNS(ArchiMateSchema.NAMESPACE, "relationship").item(0);
        var properties = edge.getElementsByTagNameNS(ArchiMateSchema.NAMESPACE, "property");
        for (int i = 0; i < properties.getLength(); i++) {
            var property = (org.w3c.dom.Element) properties.item(i);
            if (ArchiMateIds.id("property", "taxonomy.relevance").equals(property.getAttribute("propertyDefinitionRef"))) {
                property.getParentNode().removeChild(property);
                break;
            }
        }
        assertThrows(IllegalArgumentException.class, () -> reader.read(xml));
    }

    @Test
    void canonicalGraphPropertiesOrganizationsAndMultipleViewsSurviveRepeatedImportExport() {
        DiagramModel graph = representative();
        ArchiMateModel model = converter.convert(graph);
        model = new ArchiMateExportMetadata("snapshot-frozen-42", Map.of(
                "taxonomy.snapshotId", ArchiMateProperty.text("frozen-42"),
                "taxonomy.authoritativeCommit", ArchiMateProperty.text("a".repeat(40))),
                Map.of("space id", Map.of("taxonomy.decisionRationale", ArchiMateProperty.text("Approved: Grüße & 漢字\r\nEvidence"),
                        "taxonomy.reviewStatus", ArchiMateProperty.text("ACCEPTED"))), Map.of(), List.of()).apply(model);
        byte[] original = exporter.export(model);
        for (int i = 0; i < 3; i++) {
            ArchiMateModel imported = reader.read(original);
            assertEquals(graph, reader.toDiagram(imported));
            assertEquals(model, imported); // includes qualifiers, all typed properties and view membership/geometry
            assertEquals(2, imported.views().size());
            assertArrayEquals(original, exporter.export(imported));
            model = imported;
        }
    }

    @Test
    void exportAllocatesRoomForLongNodeTitlesAndRelationshipLabels() {
        String title = "Dienst zur Zusammenarbeit und Dokumentation über mehrere Ausbildungsstandorte "
                + "mit Verantwortlichkeiten, Änderungsprotokoll und getrennten Zugriffsrollen";
        var graph = new DiagramModel("Layered catalogue", List.of(
                new DiagramNode("wide", title, "Core Services", .8, false, 1),
                new DiagramNode("next", "Other service", "Core Services", .3, false, 1),
                new DiagramNode("target", "Education", "Business Processes", .9, true, 2)),
                List.of(new DiagramEdge("reverse", "target", "wide", "ENABLES", .6),
                        new DiagramEdge("supports", "wide", "target", "SUPPORTS", .8)), null);

        var view = reader.read(exporter.export(converter.convert(graph))).view();
        var longName = view.nodes().getFirst();
        var next = view.nodes().get(1);
        var target = view.nodes().getLast();
        assertEquals(title, longName.label());
        assertEquals(longName.w(), next.w(), "One column keeps a clear outside routing corridor beside every card");
        assertTrue(longName.w() > target.w(), "The long title still receives more width than the short-label column");
        assertTrue(longName.h() > next.h());
        assertTrue(next.y() > longName.y() + longName.h());
        assertTrue(target.x() - longName.x() - longName.w() >= 100);
        assertEquals(List.of("supports", "reverse"), view.connections().stream()
                .map(ArchiMateViewConnection::relationshipId).toList());
    }

    @Test
    void unqualifiedAccessIsExplicitOnTheWireAndRemainsUnqualifiedInTaxonomy() {
        var graph = new DiagramModel("Access modes", List.of(
                new DiagramNode("process", "Process", "Business Processes", .8, false, 1),
                new DiagramNode("content", "Content", "Information Products", .3, false, 2)),
                List.of(new DiagramEdge("requires", "process", "content", "REQUIRES", .8)), null);
        byte[] xml = exporter.export(converter.convert(graph));

        assertTrue(new String(xml, StandardCharsets.UTF_8).contains("accessType=\"Access\""));
        var read = reader.read(xml);
        assertNull(read.relationships().getFirst().accessType());
        assertEquals(graph, reader.toDiagram(read));
    }

    @Test
    void crossLayerEdgeAvoidsAnIntermediateTitleAndKeepsItsPathOnExchangeReturn() {
        var graph = new DiagramModel("Cross-layer connection", List.of(
                new DiagramNode("from", "Service", "Core Services", .8, false, 1),
                new DiagramNode("between", "Another service", "Core Services", .6, false, 2),
                new DiagramNode("to", "Education", "Business Processes", .9, false, 3)),
                List.of(new DiagramEdge("cross", "from", "to", "SUPPORTS", .8)), null);
        var converted = converter.convert(graph);
        var view = converted.view();
        var route = view.connections().getFirst().bendpoints();
        var box = view.nodes().get(1);

        assertFalse(route.isEmpty());
        assertTrue(route.stream().anyMatch(point -> point.y() < box.y() || point.y() > box.y() + box.h()));
        assertEquals(converted, reader.read(exporter.export(converted)));
        assertEquals(graph, reader.toDiagram(reader.read(exporter.export(converted))));
    }

    @Test
    void profileCoversAllDomainRelationshipTypesAndEveryDeclaredMappingValidates() {
        for (RelationType type : RelationType.values()) assertNotNull(ArchiMateExchangeProfile.relationship(type.name()));
        var elements = ArchiMateExchangeProfile.mappings().stream().filter(m -> m.scope().equals("element"))
                .map(m -> new DiagramNode(m.sourceType(), "Identical display name", m.sourceType(), 0.5, false, 1)).toList();
        var relations = ArchiMateExchangeProfile.mappings().stream().filter(m -> m.scope().equals("relationship"))
                .map(m -> new DiagramEdge(m.sourceType(), elements.getFirst().id(), elements.getLast().id(), m.sourceType(), .75, "trace")).toList();
        var graph = new DiagramModel("All declared mappings", elements, relations, new DiagramLayout("LR", true));
        var model = converter.convert(graph);
        var imported = reader.read(exporter.export(model));
        assertEquals(graph, reader.toDiagram(imported));
        assertEquals(elements.size() + relations.size(), imported.losses().stream()
                .filter(loss -> "type".equals(loss.field())).count());
        for (var loss : imported.losses().stream().filter(loss -> "layout".equals(loss.field())).toList()) {
            assertEquals("relationship", loss.scope());
            assertEquals("APPROXIMATED", loss.kind());
            assertTrue(relations.stream().anyMatch(relation -> relation.id().equals(loss.id())));
        }
        for (var relationship : imported.relationships()) {
            String expectedKind = "Association".equals(relationship.archiMateType()) && !"RELATED_TO".equals(relationship.name())
                    ? "APPROXIMATED" : "MAPPED";
            assertTrue(imported.losses().stream().anyMatch(loss -> "relationship".equals(loss.scope())
                    && "type".equals(loss.field()) && loss.id().equals(relationship.id()) && expectedKind.equals(loss.kind())));
        }
    }

    @Test
    void servingUsesProviderToConsumerInXmlAndReversesTheExistingRoute() {
        var graph = new DiagramModel("Use a service", List.of(
                new DiagramNode("actor", "Consumer", "Business Processes", 1, true, 1),
                new DiagramNode("between", "Another service", "Core Services", 0, false, 2),
                new DiagramNode("provider", "Provider", "Core Services", 1, false, 3)),
                List.of(new DiagramEdge("usage", "actor", "provider", "USES", 1)), null);
        var model = converter.convert(graph);
        byte[] xml = exporter.export(model);
        var root = ArchiMateSchema.parse(xml);
        var relation = (org.w3c.dom.Element) root.getElementsByTagNameNS(ArchiMateSchema.NAMESPACE, "relationship").item(0);
        assertEquals("Serving", ArchiMateExchangeReader.type(relation));
        assertEquals(ArchiMateIds.id("element", "provider"), relation.getAttribute("source"));
        assertEquals(ArchiMateIds.id("element", "actor"), relation.getAttribute("target"));
        var nativeConnection = (org.w3c.dom.Element) root.getElementsByTagNameNS(ArchiMateSchema.NAMESPACE, "connection").item(0);
        assertEquals(ArchiMateIds.id("node", "layered", "provider"), nativeConnection.getAttribute("source"));
        var nativePoints = ArchiMateExchangeReader.children(nativeConnection, "bendpoint").stream().map(point ->
                new ArchiMateViewConnection.Bendpoint(Integer.parseInt(point.getAttribute("x")), Integer.parseInt(point.getAttribute("y")))).toList();
        var canonicalRoute = model.view().connections().getFirst().bendpoints();
        assertFalse(canonicalRoute.isEmpty());
        assertEquals(canonicalRoute.reversed(), nativePoints);
        assertEquals(model, reader.read(xml));
        assertEquals(graph, reader.toDiagram(reader.read(xml)));
    }

    @Test
    void unsupportedServingIsADirectedReportedApproximation() {
        var model = converter.convert(representative());
        var usage = model.relationships().getFirst();
        assertEquals("Association", usage.archiMateType());
        assertTrue(model.losses().stream().anyMatch(loss -> loss.id().equals(usage.id())
                && loss.kind().equals("APPROXIMATED") && loss.rationale().contains("TechnologyService to Capability")));
        byte[] xml = exporter.export(model);
        var root = ArchiMateSchema.parse(xml);
        var relation = (org.w3c.dom.Element) root.getElementsByTagNameNS(ArchiMateSchema.NAMESPACE, "relationship").item(0);
        assertEquals("true", relation.getAttribute("isDirected"));
        relation.removeAttribute("isDirected");
        assertThrows(IllegalArgumentException.class, () -> reader.read(root));
    }

    @Test
    void identifiersAreInjectiveAcrossDomainsAndStableAcrossNamesOrderingAndLayout() {
        List<String> sourceIds = List.of("a b", "a-b", "a_b", "rel-a", "view-1", "漢字", "id-node-0000000161", "a:b");
        Set<String> external = new HashSet<>();
        for (String source : sourceIds) {
            for (String domain : List.of("model", "element", "relationship", "view", "property")) {
                String id = ArchiMateIds.id(domain, source);
                assertTrue(id.matches("[A-Za-z_][A-Za-z0-9_.-]*"));
                assertTrue(external.add(id));
                assertEquals(List.of(source), ArchiMateIds.decode(domain, id));
            }
        }
        assertNotEquals(ArchiMateIds.id("node", "a", "bc"), ArchiMateIds.id("node", "ab", "c"));
        DiagramModel graph = representative();
        List<DiagramNode> changed = new ArrayList<>(graph.nodes().stream().map(n ->
                new DiagramNode(n.id(), "Renamed", n.type(), .5, n.anchor(), n.layer() + 2, n.depth(),
                        n.selectedForImpact(), n.parentId(), false)).toList());
        Collections.reverse(changed);
        var before = converter.convert(graph);
        var after = converter.convert(new DiagramModel("Different title", changed, graph.edges().reversed(), new DiagramLayout("TB", false)));
        assertEquals(before.id(), after.id());
        Set<String> beforeIds = elementXmlIds(exporter.export(before));
        assertEquals(beforeIds, elementXmlIds(exporter.export(after)));
    }

    @Test
    void graphIdentityDistinguishesRelationshipMembershipDirectionIdentityAndType() {
        DiagramModel graph = representative();
        String original = converter.convert(graph).id();
        DiagramEdge edge = graph.edges().getFirst();
        List<List<DiagramEdge>> variants = List.of(
                List.of(),
                graph.edges().subList(1, graph.edges().size()),
                List.of(new DiagramEdge("renamed-edge", edge.sourceId(), edge.targetId(), edge.relationType(), edge.relevance()), graph.edges().getLast()),
                List.of(new DiagramEdge(edge.id(), edge.targetId(), edge.sourceId(), edge.relationType(), edge.relevance()), graph.edges().getLast()),
                List.of(new DiagramEdge(edge.id(), edge.sourceId(), edge.targetId(), "SUPPORTS", edge.relevance()), graph.edges().getLast()));
        for (List<DiagramEdge> edges : variants) {
            assertNotEquals(original, converter.convert(new DiagramModel(graph.title(), graph.nodes(), edges, graph.layout())).id());
        }
        var changedTypes = List.of(graph.nodes().get(0), graph.nodes().get(1),
                new DiagramNode("other", "Other", "Capabilities", .2, false, 3));
        assertNotEquals(original, converter.convert(new DiagramModel(graph.title(), changedTypes, graph.edges(), graph.layout())).id());
    }

    @Test
    void allSelectedObjectsAreExportedOrNamedInLossReport() {
        var nodes = new ArrayList<>(representative().nodes());
        nodes.add(new DiagramNode("container", "Visual container", "Unknown visual group", .0, false, 1, 0, false, null, true));
        var edges = new ArrayList<>(representative().edges());
        edges.add(new DiagramEdge("container-edge", "container", "space id", "CONTAINS", .5));
        var model = reader.read(exporter.export(converter.convert(new DiagramModel("Containers", nodes, edges, new DiagramLayout("LR", true)))));
        Set<String> elements = new HashSet<>(model.elements().stream().map(ArchiMateElement::id).toList());
        Set<String> relationships = new HashSet<>(model.relationships().stream().map(ArchiMateRelationship::id).toList());
        model.losses().stream().filter(l -> l.kind().equals("OMITTED")).forEach(loss -> {
            if (loss.scope().equals("element")) elements.add(loss.id());
            if (loss.scope().equals("relationship")) relationships.add(loss.id());
        });
        assertEquals(new HashSet<>(nodes.stream().map(DiagramNode::id).toList()), elements);
        assertEquals(new HashSet<>(edges.stream().map(DiagramEdge::id).toList()), relationships);
    }

    @Test
    void unknownSemanticTypesFailWithoutImplicitFallback() {
        assertThrows(IllegalArgumentException.class, () -> converter.convert(new DiagramModel("Unsupported",
                List.of(new DiagramNode("n", "Name", "Secret new type", .5, false, 1)), List.of(), null)));
        assertThrows(IllegalArgumentException.class, () -> ArchiMateExchangeProfile.relationship("INVENTED"));
        assertThrows(IllegalArgumentException.class, () -> ArchiMateExchangeProfile.element(null));
    }

    @Test
    void boundedLargeUnicodeModelValidatesAndRetainsEveryIdentity() {
        var nodes = IntStream.range(0, 1000).mapToObj(i -> new DiagramNode("node " + i,
                "Übereinstimmung 漢字 🌍 ".repeat(i % 7 + 1), "Capabilities", .123456789, false, i % 8)).toList();
        var graph = new DiagramModel("Large model", nodes, List.of(), new DiagramLayout("LR", true));
        assertEquals(graph, reader.toDiagram(reader.read(exporter.export(converter.convert(graph)))));
        var tooMany = new DiagramModel("too many", Collections.nCopies(ArchiMateSchema.MAX_ELEMENTS + 1, nodes.getFirst()), List.of(), null);
        assertThrows(IllegalArgumentException.class, () -> converter.convert(tooMany));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\u0000", "\u0001", "\u000b", "\ufffe", "\ud800", "\udfff"})
    void rejectsUnsafeXmlCharactersInsteadOfReplacingOrEmittingThem(String invalid) {
        var graph = new DiagramModel("Unsafe " + invalid,
                List.of(new DiagramNode("n", "Safe", "Capabilities", .5, false, 1)), List.of(), null);
        assertThrows(IllegalArgumentException.class, () -> exporter.export(converter.convert(graph)));
        assertThrows(IllegalArgumentException.class, () -> ArchiMateIds.id("element", invalid));
    }

    @ParameterizedTest
    @CsvSource({"model,type", "model,viewpoint", "element,type", "element,viewpoint",
            "view,type", "propertyDefinition,viewpoint"})
    void domReaderRejectsAttributesOutsideTheirElementSpecificProfile(String element, String attribute) {
        var document = ArchiMateSchema.parse(exporter.export(converter.convert(representative())));
        var target = (org.w3c.dom.Element) document.getElementsByTagNameNS(ArchiMateSchema.NAMESPACE, element).item(0);
        target.setAttribute(attribute, "unexpected");
        var error = assertThrows(IllegalArgumentException.class, () -> reader.read(document));
        assertEquals("Unsupported exchange attribute on " + element + ": " + attribute, error.getMessage());
    }

    @Test
    void normativeValidationRejectsMissingAbstractTypesInvalidStylesIdsAndReferences() {
        String xml = new String(exporter.export(converter.convert(representative())), StandardCharsets.UTF_8);
        for (String invalid : List.of(
                xml.replaceFirst(" xsi:type=\"Element\"", ""),
                xml.replaceFirst(" xsi:type=\"Relationship\"", ""),
                xml.replaceFirst("xsi:type=\"Element\"", "xsi:type=\"Capability\""),
                xml.replaceFirst("<style lineWidth=\"3\">", "<style><lineWidth>3</lineWidth>"),
                xml.replaceFirst("identifier=\"[^\"]+\"", "identifier=\"invalid id\""),
                xml.replaceFirst("elementRef=\"[^\"]+\"", "elementRef=\"missing\""),
                xml.replaceFirst("relationshipRef=\"[^\"]+\"", "relationshipRef=\"missing\""),
                xml.replaceFirst("propertyDefinitionRef=\"[^\"]+\"", "propertyDefinitionRef=\"missing\""),
                xml.replaceFirst("source=\"[^\"]+\"", "source=\"missing\""),
                xml.replaceFirst("r=\"255\"", "r=\"300\""))) {
            assertNotEquals(xml, invalid, "negative fixture must change the input");
            assertThrows(IllegalArgumentException.class, () -> ArchiMateSchema.parse(invalid.getBytes(StandardCharsets.UTF_8)));
        }
    }

    @Test
    void rejectsDanglingDuplicateAndMisroutedModelReferencesBeforeSerialization() {
        var model = converter.convert(representative());
        var duplicate = new ArchiMateModel(model.id(), model.title(), List.of(model.elements().getFirst(), model.elements().getFirst()),
                List.of(), Map.of(), List.of(), model.properties(), List.of());
        assertThrows(IllegalArgumentException.class, () -> exporter.export(duplicate));
        var relation = new ArchiMateRelationship("bad", "missing", "space id", "Association", null, "bad");
        var badReference = new ArchiMateModel(model.id(), model.title(), model.elements(), List.of(relation), Map.of(), List.of(), model.properties(), List.of());
        assertThrows(IllegalArgumentException.class, () -> exporter.export(badReference));
        var view = model.view();
        var connection = new ArchiMateViewConnection("bad", "r", "space-id", "space id");
        var badView = new ArchiMateView(view.id(), view.name(), view.nodes(), List.of(connection));
        var misrouted = new ArchiMateModel(model.id(), model.title(), model.elements(), model.relationships(), Map.of(), List.of(badView), model.properties(), List.of());
        assertThrows(IllegalArgumentException.class, () -> exporter.export(misrouted));
    }

    @Test
    void rejectsDtdsSpoofedPropertyTypesAndWrongOriginalIdentities() {
        String xml = new String(exporter.export(converter.convert(representative())), StandardCharsets.UTF_8);
        String dtd = xml.replace("?><model", "?><!DOCTYPE model [<!ENTITY xxe SYSTEM 'file:///etc/passwd'>]><model");
        assertThrows(IllegalArgumentException.class, () -> reader.read(dtd.getBytes(StandardCharsets.UTF_8)));
        String wrongId = xml.replace("<value xml:lang=\"en\">space id</value>", "<value xml:lang=\"en\">different</value>");
        assertThrows(IllegalArgumentException.class, () -> reader.read(wrongId.getBytes(StandardCharsets.UTF_8)));
        String typed = xml.replace("type=\"boolean\"", "type=\"string\"");
        assertThrows(IllegalArgumentException.class, () -> reader.read(typed.getBytes(StandardCharsets.UTF_8)));
    }

    private Set<String> elementXmlIds(byte[] xml) {
        var document = ArchiMateSchema.parse(xml);
        Set<String> ids = new HashSet<>();
        var elements = document.getElementsByTagNameNS(ArchiMateSchema.NAMESPACE, "element");
        for (int i = 0; i < elements.getLength(); i++) ids.add(((org.w3c.dom.Element) elements.item(i)).getAttribute("identifier"));
        return ids;
    }

    @Test
    void schemaValidButUnsupportedExtensionsFailWithoutSilentSemanticLoss() {
        String xml = new String(exporter.export(converter.convert(representative())), StandardCharsets.UTF_8);
        for (String extension : List.of(
                xml.replaceFirst("</name>", "</name><documentation xml:lang=\"en\">Extra model meaning</documentation>"),
                xml.replaceFirst("</name>", "</name><name xml:lang=\"de\">Weitere Sprachfassung</name>"),
                xml.replaceFirst("<fillColor r=", "<fillColor a=\"25\" r="))) {
            byte[] bytes = extension.getBytes(StandardCharsets.UTF_8);
            assertDoesNotThrow(() -> ArchiMateSchema.parse(bytes));
            assertThrows(IllegalArgumentException.class, () -> reader.read(bytes));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void schemaValidAdditionalViewPropertiesAreRejectedRatherThanLost(int viewIndex) {
        String xml = new String(exporter.export(converter.convert(representative())), StandardCharsets.UTF_8);
        String propertyId = ArchiMateIds.id("property", "consumer.reviewNotes");
        xml = xml.replace("</propertyDefinitions>",
                "<propertyDefinition identifier=\"" + propertyId + "\" type=\"string\">"
                        + "<name>consumer.reviewNotes</name></propertyDefinition></propertyDefinitions>");
        int viewStart = -1;
        for (int index = 0; index <= viewIndex; index++) viewStart = xml.indexOf("<view ", viewStart + 1);
        assertTrue(viewStart >= 0, "fixture must contain the selected view");
        int propertiesEnd = xml.indexOf("</properties>", viewStart);
        assertTrue(propertiesEnd > viewStart, "fixture must contain view identity properties");
        String property = "<property propertyDefinitionRef=\"" + propertyId + "\">"
                + "<value xml:lang=\"en\">Approved view: Grüße &amp; 漢字</value></property>";
        byte[] extended = (xml.substring(0, propertiesEnd) + property + xml.substring(propertiesEnd))
                .getBytes(StandardCharsets.UTF_8);
        assertDoesNotThrow(() -> ArchiMateSchema.parse(extended), "the extension is valid Exchange XML");
        var error = assertThrows(IllegalArgumentException.class, () -> reader.read(extended));
        assertTrue(error.getMessage().contains("Unsupported view properties"));
        assertTrue(error.getMessage().contains("consumer.reviewNotes"));
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void exchangeCodecsUseSupportedJdkProvidersDespiteClasspathConfiguration() {
        byte[] xml = exporter.export(converter.convert(representative()));
        Map<String, String> originals = new HashMap<>();
        for (String setting : List.of("javax.xml.parsers.DocumentBuilderFactory", "javax.xml.stream.XMLOutputFactory")) {
            originals.put(setting, System.getProperty(setting));
        }
        try {
            originals.keySet().forEach(setting -> System.setProperty(setting, "unavailable.thirdparty.Factory"));
            assertArrayEquals(xml, exporter.export(converter.convert(representative())));
            assertDoesNotThrow(() -> ArchiMateSchema.parse(xml));
            assertEquals(representative(), reader.toDiagram(reader.read(xml)));
        } finally {
            originals.forEach((setting, original) -> {
                if (original == null) System.clearProperty(setting);
                else System.setProperty(setting, original);
            });
        }
    }

    @Test
    void profileDetectionRequiresTheSpecificMarkerOnTheModel() {
        byte[] xml = exporter.export(converter.convert(representative()));
        var document = ArchiMateSchema.parse(xml);
        assertTrue(ArchiMateExchangeReader.hasTaxonomyProfile(document));
        var root = document.getDocumentElement();
        String definitionId = ArchiMateIds.id("property", "taxonomy.mappingProfile");
        var modelProperties = ArchiMateExchangeReader.child(root, "properties");
        var marker = ArchiMateExchangeReader.children(modelProperties, "property").stream()
                .filter(property -> definitionId.equals(property.getAttribute("propertyDefinitionRef")))
                .findFirst().orElseThrow();
        ArchiMateExchangeReader.child(marker, "value").setTextContent("unsupported-future-profile");
        assertTrue(ArchiMateExchangeReader.hasTaxonomyProfile(document), "unknown versions must reach strict validation");
        assertThrows(IllegalArgumentException.class, () -> reader.read(document));
        modelProperties.removeChild(marker);
        assertFalse(ArchiMateExchangeReader.hasTaxonomyProfile(document), "an unused definition does not declare a profile");
        var firstElement = ArchiMateExchangeReader.child(ArchiMateExchangeReader.child(root, "elements"), "element");
        ArchiMateExchangeReader.child(firstElement, "properties").appendChild(marker);
        assertFalse(ArchiMateExchangeReader.hasTaxonomyProfile(document), "an element property is not a model declaration");

        var unrelated = ArchiMateSchema.parse(xml);
        var definitions = ArchiMateExchangeReader.child(unrelated.getDocumentElement(), "propertyDefinitions");
        var definition = ArchiMateExchangeReader.children(definitions, "propertyDefinition").stream()
                .filter(item -> definitionId.equals(item.getAttribute("identifier"))).findFirst().orElseThrow();
        ArchiMateExchangeReader.child(definition, "name").setTextContent("taxonomy.externalClassification");
        assertFalse(ArchiMateExchangeReader.hasTaxonomyProfile(unrelated), "a shared property prefix does not declare our profile");
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void invalidRuntimeParserConfigurationKeepsTheExchangeErrorContext() {
        byte[] xml = exporter.export(converter.convert(representative()));
        String property = "jdk.xml.entityExpansionLimit";
        String previous = System.getProperty(property);
        try {
            System.setProperty(property, "not-a-number");
            var error = assertThrows(IllegalArgumentException.class, () -> ArchiMateSchema.parse(xml));
            assertTrue(error.getMessage().startsWith("Invalid ArchiMate 3.1 Exchange XML:"));
            assertInstanceOf(RuntimeException.class, error.getCause());
        } finally {
            if (previous == null) System.clearProperty(property);
            else System.setProperty(property, previous);
        }
        assertDoesNotThrow(() -> ArchiMateSchema.parse(xml));
    }

    @Test
    void schemaParserEnforcesTheNumericDepthLimit() {
        String prefix = "<model xmlns=\"" + ArchiMateSchema.NAMESPACE + "\" identifier=\"depth-test\"><name>Depth</name><organizations>";
        String suffix = "</organizations></model>";
        String group = "<item><label>Group</label>";
        assertDoesNotThrow(() -> ArchiMateSchema.parse((prefix + group.repeat(20) + "</item>".repeat(20) + suffix)
                .getBytes(StandardCharsets.UTF_8)));
        var error = assertThrows(IllegalArgumentException.class, () -> ArchiMateSchema.parse(
                (prefix + group.repeat(130) + "</item>".repeat(130) + suffix).getBytes(StandardCharsets.UTF_8)));
        assertTrue(error.getMessage().contains("maxElementDepth"));
    }

    static DiagramModel representative() {
        return new DiagramModel("Long Unicode name: Grüße 漢字 🌍 & < > \" ' ".repeat(10), List.of(
                new DiagramNode("space id", "Duplicate name", "Capabilities", .9123456789, true, 1, 2, false, null, false),
                new DiagramNode("space-id", "Duplicate name", "Core Services", .78654321, false, 2, 3, true, "space id", false),
                new DiagramNode("other", "Other", "Information Products", .2, false, 3)),
                List.of(new DiagramEdge("r", "space id", "space-id", "USES", .876543, "dependency"),
                        new DiagramEdge("read", "space-id", "other", "CONSUMES", .234567, "data")), new DiagramLayout("LR", true));
    }
}
