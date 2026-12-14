package com.taxonomy.acceptance;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import com.taxonomy.reporting.api.document.DecisionTreeOverview;

import com.taxonomy.archimate.exchange.ArchiMateExchangeReader;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.exchange.ArchiMateExchangeCodec;
import com.taxonomy.catalog.service.importer.StructurizrDslParser;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** Assertions consume real downloaded bytes and the persisted scene, never fabricated outputs. */
public final class ScenarioExportQa {
    private static final ObjectMapper JSON = new ObjectMapper();
    private ScenarioExportQa() { }

    private static org.w3c.dom.Document XmlSupport(String xml) throws Exception {
        var factory=DocumentBuilderFactory.newInstance();factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD,"");
        factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    public static void verifyDecisionBrief(byte[] word, byte[] html, String snapshot, DiagramModel graph) throws Exception {
        String digest = com.taxonomy.reporting.api.document.ArchitectureReportDocument.graphSha256(graph);
        assertThat(new String(html, StandardCharsets.UTF_8)).contains(snapshot, digest);
        try (var document = new XWPFDocument(new ByteArrayInputStream(word));
             var extractor = new XWPFWordExtractor(document)) {
            assertThat(extractor.getText()).contains(snapshot, digest);
            var properties = document.getProperties().getCustomProperties();
            assertThat(properties.getProperty("taxonomy.snapshot.id").getLpwstr()).isEqualTo(snapshot);
            assertThat(properties.getProperty("taxonomy.graph.sha256").getLpwstr()).isEqualTo(digest);
        }
    }

    public static Map<String, Object> verify(JsonNode projection, Map<String, byte[]> artifacts,
                                            Path output, boolean render) throws Exception {
        String snapshot = projection.path("snapshotId").asText();
        String requirement = projection.path("requirementKey").asText();
        DiagramModel expected = JSON.treeToValue(projection.get("diagram"), DiagramModel.class);
        assertThat(expected.title()).contains(requirement).doesNotContain("archview.");
        var reader = new ArchiMateExchangeReader();
        var imported = reader.read(artifacts.get("architecture.archimate.xml"));
        assertThat(reader.toDiagram(imported)).isEqualTo(expected);
        var exchange = new ArchiMateExchangeCodec();
        var inbound = exchange.read(artifacts.get("architecture.archimate.xml"), snapshot, true);
        var replay = exchange.read(exchange.write(inbound), snapshot, true);
        assertThat(replay.artifacts()).extracting(artifact -> artifact.id())
                .containsExactlyInAnyOrderElementsOf(inbound.artifacts().stream().map(artifact -> artifact.id()).toList());
        assertThat(replay.relations()).extracting(relation -> relation.id())
                .containsExactlyInAnyOrderElementsOf(inbound.relations().stream().map(relation -> relation.id()).toList());
        var archimateBundle = unzip(artifacts.get("architecture.archimate.zip"));
        assertThat(archimateBundle.get("model.archimate.xml")).isEqualTo(artifacts.get("architecture.archimate.xml"));
        assertThat(archimateBundle.keySet()).containsExactlyInAnyOrder("model.archimate.xml", "manifest.json",
                "mapping-profile.tsv", "ORIGIN.md", "LICENSE-EPL-2.0.txt", "index.html", "functional-design.taxdsl");
        var archimateManifest = JSON.readTree(archimateBundle.get("manifest.json"));
        assertThat(archimateManifest.path("mappingProfileSha256").asText())
                .isEqualTo(sha256(archimateBundle.get("mapping-profile.tsv")));
        JsonNode design = projection.required("functionalDesign");
        assertThat(design.required("steps").size()).as("Saved scenario steps").isPositive();
        assertThat(design.required("sourceSha256").asText()).isEqualTo(
                sha256(projection.required("requirementText").asText().getBytes(StandardCharsets.UTF_8)));
        verifyCompanions(archimateBundle, archimateManifest, "model.archimate.xml", design, artifacts.get("functional-design.taxdsl"));
        assertThat(archimateManifest.path("xmlSha256").asText())
                .isEqualTo(sha256(artifacts.get("architecture.archimate.xml")));

        verifySparx(expected, artifacts);

        Set<String> semanticIds = verifyVisio(expected, snapshot, artifacts, design);

        var svg = xml(artifacts.get("architecture.svg"));
        assertThat(svg.getDocumentElement().getLocalName()).isEqualTo("svg");
        assertThat(svg.getElementsByTagName("script").getLength()).isZero();
        Set<String> renderedIds = new TreeSet<>();
        var groups = svg.getElementsByTagName("g");
        for (int i = 0; i < groups.getLength(); i++) {
            var group = (org.w3c.dom.Element) groups.item(i);
            if (group.hasAttribute("data-node-id")) renderedIds.add(group.getAttribute("data-node-id"));
        }
        assertThat(renderedIds).containsExactlyInAnyOrderElementsOf(expected.nodes().stream().map(node -> node.id()).toList());
        JsonNode scene = projection.path("scene");
        for (JsonNode node : scene.path("nodes")) {
            assertThat(node.path("label").asText()).isNotBlank();
            assertThat(node.path("x").asDouble()).isGreaterThanOrEqualTo(0);
            assertThat(node.path("y").asDouble()).isGreaterThanOrEqualTo(0);
            assertThat(node.path("x").asDouble() + node.path("width").asDouble()).isLessThanOrEqualTo(scene.path("width").asDouble());
            assertThat(node.path("y").asDouble() + node.path("height").asDouble()).isLessThanOrEqualTo(scene.path("height").asDouble());
        }
        try (var document = Loader.loadPDF(artifacts.get("architecture.pdf"))) {
            var glyphs = new ArrayList<org.apache.pdfbox.text.TextPosition>();
            String text = new PDFTextStripper() {
                @Override protected void writeString(String value, List<org.apache.pdfbox.text.TextPosition> positions)
                        throws java.io.IOException {
                    glyphs.addAll(positions);
                    super.writeString(value, positions);
                }
            }.getText(document);
            assertThat(text).contains(snapshot, requirement);
            for (String id : renderedIds) assertThat(text).contains(id);
            assertThat(glyphs).isNotEmpty().allSatisfy(glyph ->
                    assertThat(glyph.getFontSizeInPt()).as("PDF glyph: %s", glyph.getUnicode()).isGreaterThanOrEqualTo(7));
            assertThat(document.getNumberOfPages()).isPositive();
            if (render) ImageIO.write(new PDFRenderer(document).renderImageWithDPI(0, 110), "png",
                    output.resolve("architecture-pdf.png").toFile());
        }
        String reportHtml = new String(artifacts.get("decision.html"), StandardCharsets.UTF_8);
        assertThat(reportHtml).contains(requirement, snapshot, "FLOOD-001");
        JsonNode decision = JSON.readTree(artifacts.get("decision.json"));
        assertThat(decision.toString()).contains(requirement, snapshot);
        String wordGraphHash = com.taxonomy.reporting.api.document.ArchitectureReportDocument.graphSha256(expected);
        for (String file : List.of("decision.docx", "report.docx")) {
            try (var document = new XWPFDocument(new ByteArrayInputStream(artifacts.get(file)));
                 var extractor = new XWPFWordExtractor(document)) {
                String text = extractor.getText();
                assertThat(text).contains(projection.path("requirementText").asText(), snapshot, wordGraphHash);
                assertThat(document.getProperties().getCustomProperties().getProperty("taxonomy.snapshot.id").getLpwstr()).isEqualTo(snapshot);
                assertThat(document.getProperties().getCustomProperties().getProperty("taxonomy.graph.sha256").getLpwstr()).isEqualTo(wordGraphHash);
                assertThat(document.getTables().size()).isGreaterThanOrEqualTo(4);
                assertThat(document.getAllPictures().size()).isGreaterThanOrEqualTo(3);
                String xml = document.getDocument().xmlText();
                assertThat(xml).contains("Heading1", "Caption", "SEQ Figure", "tblHeader", "cantSplit", "architecture-overview", "architecture-detail-");
                verifyReadyContents(document, file.equals("decision.docx") ? 2 : 1,
                        file.equals("decision.docx") ? "decision_summary" : "architecture_requirement");
                for (var node : expected.nodes()) assertThat(text).contains(node.id());
                for (var edge : expected.edges()) assertThat(text).contains(edge.id());
                assertThat(document.getParagraphs()).noneMatch(p -> p.getText().contains("\t"));
                var word = XmlSupport(document.getDocument().xmlText());
                var drawings = word.getElementsByTagNameNS("http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing", "docPr");
                for (int i=0;i<drawings.getLength();i++) {
                    var drawing = (org.w3c.dom.Element)drawings.item(i);
                    assertThat(drawing.getAttribute("title")).isNotBlank();
                    assertThat(drawing.getAttribute("descr")).isNotBlank();
                }
                if (file.equals("decision.docx")) {
                    var chapters = JSON.treeToValue(decision, com.taxonomy.reporting.api.decision.DecisionRationaleReport.class).chapters();
                    var bookmarks = word.getElementsByTagNameNS("http://schemas.openxmlformats.org/wordprocessingml/2006/main", "bookmarkStart");
                    var links = word.getElementsByTagNameNS("http://schemas.openxmlformats.org/wordprocessingml/2006/main", "hyperlink");
                    Set<String> names=new HashSet<>(), anchors=new HashSet<>();
                    for(int i=0;i<bookmarks.getLength();i++) names.add(((org.w3c.dom.Element)bookmarks.item(i)).getAttributeNS("http://schemas.openxmlformats.org/wordprocessingml/2006/main","name"));
                    for(int i=0;i<links.getLength();i++) anchors.add(((org.w3c.dom.Element)links.item(i)).getAttributeNS("http://schemas.openxmlformats.org/wordprocessingml/2006/main","anchor"));
                    for(var chapter:chapters) {
                        String bookmark=com.taxonomy.reporting.api.document.DecisionTreeOverview.bookmark(chapter);
                        assertThat(names).contains(bookmark);assertThat(anchors).contains(bookmark);
                        assertThat(text).contains(chapter.parentCode(),chapter.decisionSummary(),chapter.comparativeRationale());
                    }
                }
            }
        }
        for (String format : List.of("html", "markdown", "json")) {
            assertThat(new String(artifacts.get("report." + format), StandardCharsets.UTF_8)).contains(requirement);
        }
        var scoreProjection = JSON.readTree(artifacts.get("report.json")).required("architectureView");
        assertThat(scoreProjection.required("includedElements").isArray()).as("score projection elements").isTrue();
        assertThat(scoreProjection.required("includedRelationships").isArray()).as("score projection relationships").isTrue();
        assertThat(scoreProjection.required("totalElements").isIntegralNumber()).isTrue();
        assertThat(scoreProjection.required("totalRelationships").isIntegralNumber()).isTrue();
        int scoreElements = scoreProjection.required("includedElements").size();
        int scoreRelations = scoreProjection.required("includedRelationships").size();
        assertThat(scoreProjection.required("totalElements").bigIntegerValue()).isEqualTo(java.math.BigInteger.valueOf(scoreElements));
        assertThat(scoreProjection.required("totalRelationships").bigIntegerValue()).isEqualTo(java.math.BigInteger.valueOf(scoreRelations));
        String structurizrFile = artifacts.keySet().stream().filter(name -> name.startsWith("adapter-structurizr.")).findFirst().orElseThrow();
        var officialParser = new com.structurizr.dsl.StructurizrDslParser();
        officialParser.setRestricted(true);
        officialParser.parse(new String(artifacts.get(structurizrFile), StandardCharsets.UTF_8));
        assertThat(officialParser.getWorkspace().getModel().getElements()).hasSize(semanticIds.size());
        assertThat(officialParser.getWorkspace().getModel().getElements()).extracting(e -> e.getProperties().get("taxonomy.id"))
                .containsExactlyInAnyOrderElementsOf(semanticIds);
        assertThat(officialParser.getWorkspace().getModel().getElements()).extracting(e -> e.getProperties().get("taxonomy.label"))
                .containsExactlyInAnyOrderElementsOf(expected.nodes().stream().filter(n -> !n.container()).map(n -> n.label()).toList());
        assertThat(officialParser.getWorkspace().getModel().getRelationships()).hasSize(expected.edges().size());
        var structurizr = new StructurizrDslParser().parse(new ByteArrayInputStream(artifacts.get(structurizrFile)));
        assertThat(structurizr.elements()).extracting(element -> element.name())
                .containsExactlyInAnyOrderElementsOf(expected.nodes().stream().filter(node -> !node.container())
                        .map(node -> node.label() + " [" + node.id() + "]").toList());
        String mermaidFile = artifacts.keySet().stream().filter(name -> name.startsWith("adapter-mermaid.")).findFirst().orElseThrow();
        String mermaid = new String(artifacts.get(mermaidFile), StandardCharsets.UTF_8);
        assertThat(mermaid).contains("flowchart");
        for (var node : expected.nodes()) assertThat(mermaid).contains(node.label());
        // Report observations as observations: an automatically generated candidate is not an approved design.
        Set<String> connected = new HashSet<>();
        expected.edges().forEach(edge -> { connected.add(edge.sourceId()); connected.add(edge.targetId()); });
        var isolated = semanticIds.stream().filter(id -> !connected.contains(id)).toList();
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("snapshotId", snapshot);
        report.put("semanticElements", semanticIds.size());
        report.put("relationships", expected.edges().size());
        report.put("isolatedElements", isolated);
        report.put("reportSources", Map.of(
                "savedAnalysis", Map.of("files", List.of("report.docx", "decision.html", "decision.json", "decision.docx"),
                        "snapshotId", snapshot, "elements", semanticIds.size(), "relationships", expected.edges().size()),
                "scoreProjection", Map.of("files", List.of("report.html", "report.markdown", "report.json"),
                        "endpoint", "POST /api/report/{format}", "minScore", 50,
                        "elements", scoreElements, "relationships", scoreRelations)));
        report.put("architectureState", "GENERATED_CANDIDATE");
        report.put("referenceReview", Map.of("decision", "SEPARATE_DOMAIN_ACCEPTANCE_REQUIRED",
                "document", "docs/qa/scenario-reference-review.md", "productionApproval", false,
                "reference", "scenarios/flood-quality-reference.json",
                "requiredGates", List.of("classification-quality.json", "relation-quality.json",
                        "architecture-quality.json", "integration-quality.json")));
        report.put("automaticChecks", List.of("ArchiMate semantic round trip", "Visio identity and endpoint parity",
                "ZIP and manifest checksums", "Editable TaxDSL parity and offline guides in ArchiMate and Visio bundles",
                "SVG identity and scene bounds", "PDF text, provenance and minimum 7pt glyph size",
                "DOCX/HTML/JSON report provenance", "All registered diagram adapters, including Sparx fresh-copy handoff",
                "ArchiMate integration codec round trip", "Structurizr official 6.2.3 parser and local importer parity",
                "Legacy Markdown/HTML/DOCX/JSON report endpoints"));
        report.put("notCertified", List.of("Sparx EA desktop", "Microsoft Visio desktop", "operational flood-warning design"));
        Map<String, String> hashes = new TreeMap<>();
        artifacts.forEach((name, bytes) -> hashes.put(name, sha256(bytes)));
        report.put("artifactSha256", hashes);
        return report;
    }

    private static void verifyCompanions(Map<String, byte[]> bundle, JsonNode manifest, String nativeFile,
                                 JsonNode design, byte[] editable) throws Exception {
        var saved = manifest.required("functionalDesign");
        assertThat(saved.required("sourceSha256")).isEqualTo(design.required("sourceSha256"));
        assertThat(saved.required("status")).isEqualTo(design.required("status"));
        for (String field : List.of("steps", "transfers", "gaps", "unassessedSources")) {
            assertThat(saved.required(field).asInt()).as("Recorded %s", field).isEqualTo(design.path(field).size());
        }
        var files = saved.required("files");
        assertThat(files.propertyNames()).containsExactlyInAnyOrder("functional-design.taxdsl", "index.html");
        for (String file : files.propertyNames()) {
            assertThat(bundle.get(file)).as("Bundled %s", file).isNotEmpty();
            assertThat(files.required(file).asText()).as("Digest of %s", file).isEqualTo(sha256(bundle.get(file)));
        }
        assertThat(bundle.get("functional-design.taxdsl")).as("Standalone TaxDSL").isEqualTo(editable);
        String guide = new String(bundle.get("index.html"), StandardCharsets.UTF_8);
        assertThat(guide).contains("href=\"" + nativeFile + "\"", "href=\"functional-design.taxdsl\"", "href=\"manifest.json\"")
                .doesNotContainIgnoringCase("<script");
        for (var step : design.required("steps")) {
            assertThat(guide).contains("id=\"" + step.required("id").asText() + "\"");
        }
    }

    static Set<String> verifyVisio(DiagramModel expected, String snapshot, Map<String, byte[]> artifacts) throws Exception {
        return verifyVisio(expected, snapshot, artifacts, null);
    }

    static Set<String> verifyVisio(DiagramModel expected, String snapshot, Map<String, byte[]> artifacts,
                                   JsonNode design) throws Exception {
        var visioBundle = unzip(artifacts.get("architecture.visio.zip"));
        var bundleManifest = JSON.readTree(visioBundle.get("manifest.json"));
        if (design == null) {
            assertThat(visioBundle.keySet()).containsExactlyInAnyOrder("diagram.vsdx", "manifest.json", "mapping-profile.json");
            assertThat(bundleManifest.has("functionalDesign")).isFalse();
        } else {
            assertThat(visioBundle.keySet()).containsExactlyInAnyOrder("diagram.vsdx", "manifest.json",
                    "mapping-profile.json", "index.html", "functional-design.taxdsl");
            verifyCompanions(visioBundle, bundleManifest, "diagram.vsdx", design, artifacts.get("functional-design.taxdsl"));
        }
        assertThat(bundleManifest.at("/artifact/file").asText()).isEqualTo("diagram.vsdx");
        assertThat(bundleManifest.at("/artifact/sha256").asText()).isEqualTo(sha256(visioBundle.get("diagram.vsdx")));
        assertThat(bundleManifest.at("/mappingProfile/file").asText()).isEqualTo("mapping-profile.json");
        assertThat(bundleManifest.at("/mappingProfile/sha256").asText()).isEqualTo(sha256(visioBundle.get("mapping-profile.json")));
        var bundledParts = unzip(visioBundle.get("diagram.vsdx"));
        assertThat(visioBundle.get("mapping-profile.json")).isEqualTo(bundledParts.get("taxonomy/mapping-profile.json"));
        boolean german = design != null && new String(visioBundle.get("index.html"), StandardCharsets.UTF_8)
                .startsWith("<!doctype html><html lang=\"de\">");
        var standalone = verifyVisioPackage(expected, snapshot, unzip(artifacts.get("architecture.vsdx")), german);
        var bundled = verifyVisioPackage(expected, snapshot, bundledParts, german);
        assertThat(bundleManifest.path("handoff")).isEqualTo(bundled);
        if (design != null) {
            assertThat(bundled.at("/authority/taxonomy.functionalSourceSha256/value")).isEqualTo(design.required("sourceSha256"));
            assertThat(bundled.at("/authority/taxonomy.functionalStatus/value")).isEqualTo(design.required("status"));
        }
        for (String field : List.of("schemaVersion", "exportProfile", "profileSha256", "certification", "losses")) {
            assertThat(standalone.hasNonNull(field)).as("Standalone Visio %s", field).isTrue();
            assertThat(bundled.hasNonNull(field)).as("Bundled Visio %s", field).isTrue();
            assertThat(standalone.get(field)).as("Stable Visio %s", field).isEqualTo(bundled.get(field));
        }
        // Each HTTP download has its own truthful export time. Frozen authority and graph records remain exact.
        assertThat(stableVisioAuthority(standalone)).isEqualTo(stableVisioAuthority(bundled));
        assertThat(visioSemanticRecords(standalone)).isEqualTo(visioSemanticRecords(bundled));
        Set<String> semanticIds = new TreeSet<>();
        expected.nodes().stream().filter(node -> !node.container()).forEach(node -> semanticIds.add(node.id()));
        return semanticIds;
    }

    private static JsonNode verifyVisioPackage(DiagramModel expected, String snapshot, Map<String, byte[]> visio,
                                               boolean german) throws Exception {
        var visioManifest = JSON.readTree(visio.get("taxonomy/manifest.json"));
        assertThat(visioManifest.at("/authority/taxonomy.snapshotId/value").asText()).isEqualTo(snapshot);
        assertThat(visioManifest.path("exportProfile").asText()).isEqualTo(com.taxonomy.export.VisioHandoffProfile.ID);
        assertThat(visio.get("taxonomy/mapping-profile.json")).isEqualTo(
                com.taxonomy.export.VisioHandoffProfile.profileJson().getBytes(StandardCharsets.UTF_8));
        assertThat(visioManifest.path("profileSha256").asText()).isEqualTo(sha256(visio.get("taxonomy/mapping-profile.json")));
        verifyVisioExportContext(visioManifest, visio, german);
        Set<String> shapeIds = new TreeSet<>();
        Set<String> relationIds = new TreeSet<>();
        for (JsonNode page : visioManifest.path("pages")) {
            Set<String> localIds = new HashSet<>();
            for (JsonNode shape : page.path("shapes")) {
                JsonNode properties = shape.path("properties");
                if ("true".equals(properties.path("taxonomy.presentationOnly").path("value").asText())) {
                    // Evidence text is visible content, not a graph node or a connector endpoint.
                    assertThat(properties.path("taxonomy.presentationOnly").path("kind").asText()).isEqualTo("BOOLEAN");
                    assertThat(properties.has("taxonomy.id")).isFalse();
                    assertThat(shape.path("label").asText()).isNotBlank();
                    continue;
                }
                assertThat(properties.path("taxonomy.id").path("value").asText()).isNotBlank();
                localIds.add(shape.path("shapeId").asText());
                shapeIds.add(shape.path("properties").path("taxonomy.id").path("value").asText());
            }
            for (JsonNode relation : page.path("relationships")) {
                assertThat(localIds).contains(relation.path("sourceShapeId").asText(), relation.path("targetShapeId").asText());
                relationIds.add(relation.path("properties").path("taxonomy.id").path("value").asText());
            }
        }
        Set<String> semanticIds = new TreeSet<>();
        expected.nodes().stream().filter(node -> !node.container()).forEach(node -> semanticIds.add(node.id()));
        assertThat(shapeIds).containsExactlyInAnyOrderElementsOf(semanticIds);
        assertThat(relationIds).containsExactlyInAnyOrderElementsOf(expected.edges().stream()
                .filter(edge -> semanticIds.contains(edge.sourceId()) && semanticIds.contains(edge.targetId()))
                .map(edge -> edge.id()).toList());
        for (var file : visio.entrySet()) {
            if (file.getKey().endsWith(".xml") || file.getKey().endsWith(".rels")) xml(file.getValue());
        }

        return visioManifest;
    }

    private static ObjectNode stableVisioAuthority(JsonNode manifest) {
        ObjectNode authority = (ObjectNode) manifest.path("authority").deepCopy();
        authority.remove("taxonomy.exportedAt"); // Validated independently against this package's native and visible data.
        // Timestamp length can change source pagination; each count is checked against that package's actual pages.
        authority.remove("taxonomy.requirementContextPages");
        return authority;
    }

    private static Map<String, List<JsonNode>> visioSemanticRecords(JsonNode manifest) {
        List<JsonNode> shapes = new ArrayList<>(), relationships = new ArrayList<>();
        for (JsonNode page : manifest.path("pages")) {
            for (JsonNode shape : page.path("shapes")) {
                if (shape.path("properties").has("taxonomy.id")) shapes.add(shape);
            }
            page.path("relationships").forEach(relationships::add);
        }
        return Map.of("shapes", shapes, "relationships", relationships);
    }

    /** Localized labels are presentation. The native ShapeSheet row name encodes the exact Taxonomy property. */
    private static String nativeProperty(String name) {
        String id = "t" + HexFormat.of().formatHex(name.getBytes(StandardCharsets.UTF_8));
        return "//*[local-name()='Shape']/*[local-name()='Section' and @N='Property']"
                + "/*[local-name()='Row' and @N='" + id + "']/*[local-name()='Cell' and @N='Value']";
    }

    private static void verifyVisioExportContext(JsonNode manifest, Map<String, byte[]> parts, boolean german) throws Exception {
        JsonNode time = manifest.at("/authority/taxonomy.exportedAt");
        assertThat(time.path("kind").asText()).isEqualTo("STRING");
        String exportedAt = time.path("value").asText();
        assertThatCode(() -> Instant.parse(exportedAt)).doesNotThrowAnyException();
        var xpath = XPathFactory.newInstance().newXPath();
        var nativeDocument = xml(parts.get("docProps/custom.xml"));
        var nativeTime = (org.w3c.dom.NodeList) xpath.evaluate(
                "//*[local-name()='property' and @name='taxonomy.exportedAt']/*",
                nativeDocument, XPathConstants.NODESET);
        assertThat(nativeTime.getLength()).isEqualTo(1);
        assertThat(nativeTime.item(0).getLocalName()).isEqualTo("lpwstr");
        assertThat(nativeTime.item(0).getTextContent()).isEqualTo(exportedAt);
        int pageNumber = 0, contextCount = 0, requirementPages = 0;
        for (JsonNode page : manifest.path("pages")) {
            Map<String, JsonNode> contexts = new HashMap<>();
            Set<String> sourceBodies = new HashSet<>();
            for (JsonNode shape : page.path("shapes")) {
                var properties = shape.path("properties");
                if (properties.has("taxonomy.requirementContent")) {
                    assertThat(properties.at("/taxonomy.requirementContent/kind").asText()).isEqualTo("BOOLEAN");
                    assertThat(properties.at("/taxonomy.requirementContent/value").asText()).isEqualTo("true");
                    sourceBodies.add(shape.path("shapeId").asText());
                }
                if (properties.has("taxonomy.generatorName") || properties.has("taxonomy.exportedAt")) {
                    assertThat(properties.path("taxonomy.exportedAt")).isEqualTo(time);
                    assertThat(shape.path("label").asText().replaceAll("\\s+", " ")).contains((german ? "Export erstellt am: " : "Export created: ") + exportedAt);
                    contexts.put(shape.path("shapeId").asText(), shape);
                }
            }
            var nativePage = xml(parts.get("visio/pages/page" + (++pageNumber) + ".xml"));
            var nativeTimes = (org.w3c.dom.NodeList) xpath.evaluate(
                    nativeProperty("taxonomy.exportedAt"), nativePage, XPathConstants.NODESET);
            assertThat(nativeTimes.getLength()).isEqualTo(contexts.size());
            for (int i = 0; i < nativeTimes.getLength(); i++) {
                var cell = (org.w3c.dom.Element) nativeTimes.item(i);
                assertThat(cell.getAttribute("V")).isEqualTo(exportedAt);
                assertThat(cell.getAttribute("U")).isEqualTo("STR");
                assertThat(xpath.evaluate("../*[local-name()='Cell' and @N='Type']/@V", cell)).isEqualTo("0");
                var shape = (org.w3c.dom.Element) cell.getParentNode().getParentNode().getParentNode();
                assertThat(contexts).containsKey(shape.getAttribute("ID"));
                assertThat(xpath.evaluate("*[local-name()='Text']", shape))
                        .isEqualTo(contexts.get(shape.getAttribute("ID")).path("label").asText());
            }
            var nativeBodies = (org.w3c.dom.NodeList) xpath.evaluate(
                    nativeProperty("taxonomy.requirementContent"), nativePage, XPathConstants.NODESET);
            assertThat(nativeBodies.getLength()).isEqualTo(sourceBodies.size());
            for (int i = 0; i < nativeBodies.getLength(); i++) {
                var cell = (org.w3c.dom.Element) nativeBodies.item(i);
                assertThat(cell.getAttribute("V")).isEqualTo("1");
                assertThat(xpath.evaluate("../*[local-name()='Cell' and @N='Type']/@V", cell)).isEqualTo("3");
                var shape = (org.w3c.dom.Element) cell.getParentNode().getParentNode().getParentNode();
                assertThat(sourceBodies).contains(shape.getAttribute("ID"));
            }
            if (!sourceBodies.isEmpty()) {
                assertThat(sourceBodies).hasSize(1);
                requirementPages++;
            }
            contextCount += contexts.size();
        }
        assertThat(contextCount).isPositive();
        assertThat(manifest.at("/authority/taxonomy.requirementContextPages/kind").asText()).isEqualTo("NUMBER");
        assertThat(manifest.at("/authority/taxonomy.requirementContextPages/value").asText()).isEqualTo(Integer.toString(requirementPages));
        assertThat(xpath.evaluate("//*[local-name()='property' and @name='taxonomy.requirementContextPages']/*[local-name()='r8']",
                nativeDocument)).isEqualTo(Integer.toString(requirementPages));
    }

    public static void verifyReadyContents(XWPFDocument document, int depth, String reportStartAnchor) throws Exception {
        assertThat(document.getSettings().getCTSettings().isSetUpdateFields()).isFalse();
        verifyNoAutomaticTocFields(XmlSupport(document.getDocument().xmlText()));
        var body = document.getBodyElements();
        int headingIndex = -1;
        for (int i = 0; i < body.size(); i++) {
            if (body.get(i) instanceof org.apache.poi.xwpf.usermodel.XWPFParagraph paragraph
                    && "TOCHeading".equals(paragraph.getStyle())) {
                headingIndex = i;
                break;
            }
        }
        assertThat(headingIndex).as("A ready-to-read contents section is present").isGreaterThanOrEqualTo(0);
        assertThat(headingIndex + 1).isLessThan(body.size());
        assertThat(body.get(headingIndex + 1)).isInstanceOf(org.apache.poi.xwpf.usermodel.XWPFTable.class);
        var contents = (org.apache.poi.xwpf.usermodel.XWPFTable) body.get(headingIndex + 1);
        var followingHeadings = body.subList(headingIndex + 2, body.size()).stream()
                .filter(org.apache.poi.xwpf.usermodel.XWPFParagraph.class::isInstance)
                .map(org.apache.poi.xwpf.usermodel.XWPFParagraph.class::cast)
                .filter(paragraph -> paragraph.getStyle() != null && paragraph.getStyle().matches("Heading[1-" + depth + "]"))
                .toList();
        assertThat(followingHeadings).isNotEmpty();
        // Report introductions precede the contents table. The renderer's explicit
        // first report heading also excludes any earlier template cover headings.
        assertThat(reportStartAnchor).isNotBlank();
        var reportStarts = new ArrayList<Integer>();
        for (int i = 0; i < body.size(); i++) {
            if (body.get(i) instanceof org.apache.poi.xwpf.usermodel.XWPFParagraph paragraph) {
                for (var bookmark : paragraph.getCTP().getBookmarkStartList()) {
                    if (reportStartAnchor.equals(bookmark.getName())) reportStarts.add(i);
                }
            }
        }
        assertThat(reportStarts).as("Unique report start bookmark: %s", reportStartAnchor).hasSize(1);
        var headings = body.subList(reportStarts.getFirst(), body.size()).stream()
                .filter(org.apache.poi.xwpf.usermodel.XWPFParagraph.class::isInstance)
                .map(org.apache.poi.xwpf.usermodel.XWPFParagraph.class::cast)
                .filter(paragraph -> paragraph.getStyle() != null && paragraph.getStyle().matches("Heading[1-" + depth + "]"))
                .toList();
        assertThat(headings).isNotEmpty();
        assertThat(contents.getNumberOfRows())
                .as("Contents rows for report start %s at outline depth %s", reportStartAnchor, depth)
                .isEqualTo(headings.size() + 1);
        for (int i = 0; i < headings.size(); i++) {
            var heading = headings.get(i);
            var row = contents.getRow(i + 1);
            assertThat(row.getCell(0).getText()).isEqualTo(heading.getText());
            var links = row.getCell(1).getParagraphs().getFirst().getCTP().getHyperlinkList();
            assertThat(links).hasSize(1);
            String anchor = links.getFirst().getAnchor();
            assertThat(anchor).isNotBlank();
            assertThat(heading.getCTP().getBookmarkStartList()).extracting(bookmark -> bookmark.getName()).contains(anchor);
        }
    }

    private static void verifyNoAutomaticTocFields(org.w3c.dom.Document word) {
        String namespace = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
        var fields = new ArrayDeque<WordFieldInstruction>();
        var elements = word.getElementsByTagNameNS(namespace, "*");
        for (int i = 0; i < elements.getLength(); i++) {
            var element = (org.w3c.dom.Element) elements.item(i);
            switch (element.getLocalName()) {
                case "fldSimple" -> verifyNotTocInstruction(element.getAttributeNS(namespace, "instr"));
                case "fldChar" -> {
                    switch (element.getAttributeNS(namespace, "fldCharType")) {
                        case "begin" -> fields.push(new WordFieldInstruction());
                        case "separate" -> {
                            if (!fields.isEmpty()) {
                                verifyNotTocInstruction(fields.peek().text.toString());
                                fields.peek().collecting = false;
                            }
                        }
                        case "end" -> {
                            if (!fields.isEmpty()) verifyNotTocInstruction(fields.pop().text.toString());
                        }
                        default -> { }
                    }
                }
                case "instrText" -> {
                    if (fields.isEmpty()) {
                        verifyNotTocInstruction(element.getTextContent());
                    } else if (fields.peek().collecting) {
                        // Runs can split the keyword itself. Preserve every code unit and
                        // keep each nested field independent of its parent's instruction.
                        fields.peek().text.append(element.getTextContent());
                    }
                }
                default -> { }
            }
        }
        // An incomplete field must not bypass the check by omitting its final marker.
        for (var field : fields) verifyNotTocInstruction(field.text.toString());
    }

    private static void verifyNotTocInstruction(String instruction) {
        assertThat(instruction.stripLeading().matches("(?is)TOC(?:\\s|\\\\|$).*"))
                .as("Ready-to-read contents must not depend on a Word TOC field").isFalse();
    }

    private static final class WordFieldInstruction {
        final StringBuilder text = new StringBuilder();
        boolean collecting = true;
    }

    public static Map<String, byte[]> unzip(byte[] bytes) throws Exception {
        assertThat(bytes).isNotNull();
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                assertThat(entries).doesNotContainKey(entry.getName());
                entries.put(entry.getName(), zip.readAllBytes());
            }
        }
        assertThat(entries).isNotEmpty();
        return entries;
    }
    private static org.w3c.dom.Document xml(byte[] bytes) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
    }
    static void verifySparx(DiagramModel expected, Map<String, byte[]> artifacts) throws Exception {
        var sparxBundle = unzip(artifacts.get("adapter-sparx.sparx.zip"));
        assertThat(sparxBundle.keySet()).containsExactlyInAnyOrder("architecture.xmi", "manifest.json", "README.txt");
        var sparxManifest = JSON.readTree(sparxBundle.get("manifest.json"));
        assertThat(sparxManifest.path("mode").asText()).isEqualTo("fresh-copy");
        assertThat(sparxManifest.path("exchangeProfile").asText()).isEqualTo("sparx-xmi-2.1@3");
        assertThat(sparxManifest.path("productCompatibility").asText()).isEqualTo("not-certified");
        assertThat(sparxManifest.path("syncCheckpointChanged").asBoolean(true)).isFalse();
        assertThat(sparxManifest.path("sha256").asText()).isEqualTo(sha256(sparxBundle.get("architecture.xmi")));
        var sparx = new com.taxonomy.exchange.sparx.SparxXmiCodec("3").read(sparxBundle.get("architecture.xmi"), null, false);
        assertThat(sparx.artifacts()).hasSize(expected.nodes().size());
        assertThat(sparx.relations()).hasSize(expected.edges().size());
        assertThat(sparx.artifacts()).extracting(a -> a.attributes().get("tag:taxonomy.sourceId"))
                .containsExactlyInAnyOrderElementsOf(expected.nodes().stream().map(node -> node.id()).toList());
        assertThat(sparx.relations()).extracting(r -> r.attributes().get("tag:taxonomy.sourceId"))
                .containsExactlyInAnyOrderElementsOf(expected.edges().stream().map(edge -> edge.id()).toList());
        Map<String, String> sparxSourceIds = new HashMap<>();
        sparx.artifacts().forEach(a -> sparxSourceIds.put(a.id(), a.attributes().get("tag:taxonomy.sourceId")));
        Map<String, com.taxonomy.diagram.DiagramEdge> expectedEdges = new HashMap<>();
        expected.edges().forEach(edge -> expectedEdges.put(edge.id(), edge));
        sparx.relations().forEach(relation -> {
            var edge = expectedEdges.get(relation.attributes().get("tag:taxonomy.sourceId"));
            assertThat(sparxSourceIds.get(relation.source())).isEqualTo(edge.sourceId());
            assertThat(sparxSourceIds.get(relation.target())).isEqualTo(edge.targetId());
            assertThat(relation.attributes().get("tag:taxonomy.sourceType")).isEqualTo(edge.relationType());
            assertThat(relation.extensions().get("canonicalType")).isEqualTo(edge.relationType());
            assertThat(relation.attributes().get("tag:taxonomy.relationType")).isEqualTo(edge.relationType());
            assertThat(relation.extensions().get("direction")).isEqualTo("Source -> Destination");
            assertThat(relation.attributes().get("tag:taxonomy.relationProvenance"))
                    .isEqualTo(new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(edge.metadata()).toString());
        });
    }

    public static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (java.security.NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }
}
