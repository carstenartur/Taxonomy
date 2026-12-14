package com.taxonomy.export;

import com.taxonomy.diagram.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class MermaidExportServiceTest {

    private final MermaidExportService service = new MermaidExportService();


    @Test
    void proposalCaptionIsReadableEvenWithoutColorsAndTheDottedLine() {
        var proposal = new DiagramRelationMetadata(8L, com.taxonomy.dto.RelationOrigin.LLM_SUPPORTED, .63, null,
                "Herkunft\nund Bedingung", null, null, List.of());
        var graph = new DiagramModel("Übergabe", List.of(
                new DiagramNode("A", "Ablauf", "Business Processes", .95, true, 1),
                new DiagramNode("B", "Dokument", "Information Products", .7, false, 2)),
                List.of(new DiagramEdge("E1", "A", "B", "REQUIRES", .6, "trace", proposal)), null);
        String result = service.export(graph, MermaidLabels.german());
        assertTrue(result.contains("A -.->|\"benötigt · KI-Vorschlag\"| B"), result);
        assertTrue(result.contains("class Business_Processes diagramLayer"), result);
        assertTrue(service.export(graph).contains("requires · AI-proposed"));
    }

    @Test
    void customLayerAndRelationshipLabelsCannotIntroduceMermaidSyntax() {
        var source = new DiagramNode("A", "Quelle", "Fachlich\n<intern> %%{init:opaque}%%", .2, false, 1);
        var target = new DiagramNode("B", "Senke", "Systems", .4, false, 2);
        var graph = new DiagramModel("Übergabe", List.of(source, target),
                List.of(new DiagramEdge("e", "A", "B", "SEND (PDF | \"XML\")", .7)),
                new DiagramLayout("LR\nphantom[\"Fremd\"]", false));

        String result = service.export(graph, MermaidLabels.german());

        assertTrue(result.startsWith("flowchart LR\n"), result);
        assertFalse(result.contains("phantom"), result);
        assertFalse(result.contains("%%{init:"), result);
        assertTrue(result.contains("Fachlich &lt;intern&gt;"), result);
        assertTrue(result.contains("A -->|\"SEND (PDF | &quot;XML&quot;)\"| B"), result);
        assertTrue(result.contains("subgraph Systems[\"Systeme\"]"), result);
    }

    @Test
    void undeclaredEndpointCannotCreateAnEdgeToAnUnrelatedAliasOrAnInventedNode() {
        var node = new DiagramNode("a-b", "Service", "Services", 1.0, false, 1, 2, false,
                null, false, null, new DiagramNode.MissingMeasurements(true, false));
        var graph = new DiagramModel("Test", List.of(node), List.of(
                new DiagramEdge("E1", "a-b", "a_b", "SUPPORTS", .6),
                new DiagramEdge("E2", "a-b", "other", "SUPPORTS", .7)), null);

        String result = service.export(graph);
        assertFalse(result.contains(" -->"), result);
        assertFalse(result.contains("100%"), result);
        assertFalse(result.contains("class a_b hotspot"), result);
    }

    @Test
    void germanLabelsCoverEveryCanonicalRelationAndEmptyViews() {
        var de = MermaidLabels.german();
        for (var relation : com.taxonomy.model.RelationType.values()) {
            assertTrue(de.relationLabels().containsKey(relation.name()), relation.name());
        }
        assertEquals("enthält", de.relationLabel("CONTAINS"));
        assertEquals("benötigt", de.relationLabel("REQUIRES"));
        assertTrue(service.export(null, de).contains("Keine Daten"));
        assertTrue(service.exportShowcase(null, de).contains("Keine Daten"));
        assertEquals("A…", MermaidExportService.truncateLabel("A📂B", 3));
    }

    @Test
    void nullModelProducesEmptyDiagram() {
        String result = service.export(null);

        assertTrue(result.startsWith("flowchart LR"));
        assertTrue(result.contains("No data"));
    }

    @Test
    void emptyNodesProducesEmptyDiagram() {
        var model = new DiagramModel("Test", List.of(), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertTrue(result.contains("No data"));
    }

    @Test
    void singleNodeIsRendered() {
        var node = new DiagramNode("CP-1023", "Capability A", "Capabilities", 0.8, false, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertTrue(result.startsWith("flowchart LR"));
        assertTrue(result.contains("CP_1023"));
        assertTrue(result.contains("Capability A"));
    }

    @Test
    void anchorNodeGetsStarMarker() {
        var node = new DiagramNode("CP-1023", "Anchor Node", "Capabilities", 0.9, true, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertTrue(result.contains("★"));
    }

    @Test
    void nonAnchorNodeHasNoStarMarker() {
        var node = new DiagramNode("CP-1023", "Normal Node", "Capabilities", 0.8, false, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertFalse(result.contains("★"));
    }

    @Test
    void relevancePercentageIsShown() {
        var node = new DiagramNode("CP-1023", "Capability A", "Capabilities", 0.85, false, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertTrue(result.contains("85%"));
    }

    @Test
    void zeroRelevanceIsNotShown() {
        var node = new DiagramNode("CP-1023", "Capability A", "Capabilities", 0.0, true, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertFalse(result.contains("0%"));
    }

    @Test
    void passiveRealizesLabelKeepsTheCanonicalCapabilityToServiceDirection() {
        var node1 = new DiagramNode("CP-1023", "Cap A", "Capabilities", 0.8, false, 1);
        var node2 = new DiagramNode("CR-1047", "Service B", "Core Services", 0.7, false, 3);
        var edge = new DiagramEdge("e1", "CP-1023", "CR-1047", "REALIZES", 0.75);
        var model = new DiagramModel("Test", List.of(node1, node2), List.of(edge),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertTrue(result.contains("CP_1023 -->|is realized by| CR_1047"));
        assertFalse(result.contains("CR_1047 -->"));
    }

    @Test
    void collidingSpellingsRemainDistinctDirectedEndpoints() {
        var source = new DiagramNode("fixture-a-b", "Source process", "Business Processes", .6, false, 2);
        var target = new DiagramNode("fixture-a_b", "Target information", "Information Products", .4, false, 5);
        var edge = new DiagramEdge("fixture-edge", "fixture-a-b", "fixture-a_b", "CONSUMES", .3);
        var model = new DiagramModel("Authored graph", List.of(source, target), List.of(edge), new DiagramLayout("LR", true));

        String result = service.export(model);

        var sourceDeclaration = Pattern.compile("(?m)^\\s*([a-zA-Z0-9_]+)\\[\"fixture-a-b Source process").matcher(result);
        var targetDeclaration = Pattern.compile("(?m)^\\s*([a-zA-Z0-9_]+)\\[\"fixture-a_b Target information").matcher(result);
        assertTrue(sourceDeclaration.find(), result);
        assertTrue(targetDeclaration.find(), result);
        assertNotEquals(sourceDeclaration.group(1), targetDeclaration.group(1), "Distinct nodes must not become a self-relation");
        assertTrue(result.contains(sourceDeclaration.group(1) + " -->|consumes| " + targetDeclaration.group(1)), result);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"_top", "_self", "_parent", "_blank"})
    void linkTargetTokensRemainDistinctDirectedNodesAndLayerLabels(String token) {
        var source = new DiagramNode(token, "Source", "Business Processes", .6, false, 2);
        var target = new DiagramNode(token + "_2", "Target", "Information Products", .4, false, 3);
        var sameLayer = new DiagramNode("layer-member", "Member", token, 0, false, 1);
        var edge = new DiagramEdge("edge", source.id(), target.id(), "CONSUMES", .3);
        var graph = new DiagramModel("Authored graph", List.of(source, target, sameLayer), List.of(edge),
                new DiagramLayout("LR", true));

        String result = service.export(graph);
        var layer = Pattern.compile("subgraph (\\w+)\\[\"" + token + "\"\\]").matcher(result);
        var start = Pattern.compile("(\\w+)\\[\"" + token + " Source").matcher(result);
        var end = Pattern.compile("(\\w+)\\[\"" + token + "_2 Target").matcher(result);
        assertTrue(layer.find() && start.find() && end.find(), result);
        assertFalse(List.of(layer.group(1), start.group(1), end.group(1)).contains(token), result);
        assertEquals(3, java.util.stream.Stream.of(layer.group(1), start.group(1), end.group(1)).distinct().count());
        assertTrue(result.contains(start.group(1) + " -->|consumes| " + end.group(1)), result);
    }

    @Test
    void workingTitleAndPartialStatusAppearInTheDiagram() {
        var node = new DiagramNode("fixture-node", "Übergabe", "Business Processes", .6, false, 2);
        var model = new DiagramModel("Arbeitsstand Übergabe — PARTIAL / TEILERGEBNIS", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertTrue(result.lines().anyMatch(line -> line.contains("Arbeitsstand Übergabe — PARTIAL / TEILERGEBNIS")
                && !line.stripLeading().startsWith("%%")), result);
    }

    @ParameterizedTest
    @ValueSource(strings = {"LR", "TB"})
    void titleGroupPreservesConfiguredDiagramDirection(String direction) {
        var node = new DiagramNode("fixture-node", "Authored node", "Business Processes", .6, false, 2);
        var model = new DiagramModel("Authored diagram", List.of(node), List.of(), new DiagramLayout(direction, true));

        String result = service.export(model);

        assertTrue(result.startsWith("flowchart " + direction + "\n"), result);
        var titleGroup = Pattern.compile("(?m)^\\h+subgraph\\h+\\S+\\[\"Authored diagram\"\\]\\R\\h+direction "
                + direction + "$");
        assertTrue(titleGroup.matcher(result).find(), "The titled subgraph must preserve the graph direction:\n" + result);
    }

    @Test
    void nodesGroupedByTypeInSubgraphs() {
        var node1 = new DiagramNode("CP-1023", "Cap A", "Capabilities", 0.8, false, 1);
        var node2 = new DiagramNode("CP-1024", "Cap B", "Capabilities", 0.7, false, 1);
        var model = new DiagramModel("Test", List.of(node1, node2), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertTrue(result.contains("subgraph Capabilities"));
    }

    @Test
    void layoutDirectionIsUsed() {
        var node = new DiagramNode("CP-1023", "Cap A", "Capabilities", 0.8, false, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("TB", true));

        String result = service.export(model);

        assertTrue(result.startsWith("flowchart TB"));
    }

    @Test
    void nullLayoutDefaultsToLR() {
        var node = new DiagramNode("CP-1023", "Cap A", "Capabilities", 0.8, false, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(), null);

        String result = service.export(model);

        assertTrue(result.startsWith("flowchart LR"));
    }

    @Test
    void classDefsAreIncluded() {
        var node = new DiagramNode("CP-1023", "Cap A", "Capabilities", 0.8, false, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertTrue(result.contains("classDef cap"));
        assertTrue(result.contains("classDef svc"));
    }

    @Test
    void classIsAppliedToCapabilityNodes() {
        var node = new DiagramNode("CP-1023", "Cap A", "Capabilities", 0.8, false, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertTrue(result.contains("class CP_1023 cap"));
    }

    @Test
    void sanitizeIdReplacesSpecialCharacters() {
        assertEquals("CP_1023", MermaidExportService.sanitizeId("CP-1023"));
        assertEquals("unknown", MermaidExportService.sanitizeId(null));
        assertEquals("hello_world", MermaidExportService.sanitizeId("hello world"));
    }

    @Test
    void escapeHandlesSpecialCharacters() {
        assertEquals("", MermaidExportService.escape(null));
        assertEquals("&quot;quoted&quot;", MermaidExportService.escape("\"quoted\""));
        assertEquals("&num;tag", MermaidExportService.escape("#tag"));
    }

    @Test
    void multipleLayerTypesAreSortedCorrectly() {
        var cap = new DiagramNode("CP-1023", "Cap", "Capabilities", 0.8, false, 1);
        var svc = new DiagramNode("CR-1047", "Svc", "Core Services", 0.7, false, 3);
        var app = new DiagramNode("UA-2001", "App", "User Applications", 0.6, false, 4);
        var model = new DiagramModel("Test", List.of(svc, app, cap), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        int capPos = result.indexOf("Capabilities");
        int svcPos = result.indexOf("Core Services");
        int appPos = result.indexOf("User Applications");
        assertTrue(capPos < svcPos, "Capabilities should appear before Core Services");
        assertTrue(svcPos < appPos, "Core Services should appear before User Applications");
    }

    // ── Showcase mode tests ──────────────────────────────────────────────

    @Test
    void showcaseNullModelProducesTDEmptyDiagram() {
        String result = service.exportShowcase(null);

        assertTrue(result.startsWith("flowchart TD"));
        assertTrue(result.contains("No data"));
    }

    @Test
    void showcaseUsesTDDirection() {
        var node = new DiagramNode("CP-1023", "Cap A", "Capabilities", 0.9, true, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model);

        assertTrue(result.startsWith("flowchart TD"));
    }

    @Test
    void showcaseSuppressesRootNodesWhenLeavesExist() {
        var root = new DiagramNode("CP", "Capabilities", "Capabilities", 0.92, true, 1);
        var leaf = new DiagramNode("CP-1023", "Communication Capabilities", "Capabilities", 0.85, true, 1);
        var model = new DiagramModel("Test", List.of(root, leaf), List.of(),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model);

        assertTrue(result.contains("CP_1023"), "Leaf node should be present");
        // Root node "CP" should NOT appear as a standalone node declaration
        assertFalse(result.matches("(?s).*\\bCP\\[\"Capabilities.*"), "Root node should be suppressed");
    }

    @Test
    void showcaseKeepsRootWhenNoLeavesExist() {
        var root = new DiagramNode("CI", "COI Services", "COI Services", 0.74, false, 3);
        var model = new DiagramModel("Test", List.of(root), List.of(),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model);

        assertTrue(result.contains("CI["), "Root-only layer should keep root node");
    }

    @Test
    void showcaseReroutesEdgesFromSuppressedRoots() {
        var rootCp = new DiagramNode("CP", "Capabilities", "Capabilities", 0.92, true, 1);
        var leafCp = new DiagramNode("CP-1023", "Comm Cap", "Capabilities", 0.85, true, 1);
        var rootCr = new DiagramNode("CR", "Core Services", "Core Services", 0.81, true, 3);
        var leafCr = new DiagramNode("CR-1047", "Infra Services", "Core Services", 0.75, true, 3);
        var edge = new DiagramEdge("e1", "CP", "CR", "REALIZES", 0.74);
        var model = new DiagramModel("Test",
                List.of(rootCp, leafCp, rootCr, leafCr), List.of(edge),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model);

        // Edge should be re-routed from CP→CR to CP-1023→CR-1047 with localized label
        assertTrue(result.contains("CP_1023 -->|is realized by| CR_1047"),
                "Edge should be re-routed through leaf nodes");
        assertFalse(result.contains("CP -->|"),
                "Original root-based edge should not appear");
    }

    @Test
    void showcaseLabelsOmitRedundantCodePrefix() {
        var node = new DiagramNode("CP-1023", "Communication Capabilities", "Capabilities", 0.85, true, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model);

        // Showcase mode uses multi-line labels with name on top and metadata on bottom
        assertTrue(result.contains("Communication Capabilities<br/>"), "Name should be on first line");
        assertTrue(result.contains("★"), "Anchor marker should be present");
        assertTrue(result.contains("⚠"), "Hotspot marker should be present for relevance ≥ 80%");
        assertTrue(result.contains("85%"), "Relevance percentage should be present");
    }

    @Test
    void showcaseDeduplicatesReroutedEdges() {
        var rootCp = new DiagramNode("CP", "Capabilities", "Capabilities", 0.9, true, 1);
        var leafCp = new DiagramNode("CP-1023", "Cap", "Capabilities", 0.85, true, 1);
        var rootCr = new DiagramNode("CR", "Core Services", "Core Services", 0.8, true, 3);
        var leafCr = new DiagramNode("CR-1047", "Svc", "Core Services", 0.75, true, 3);
        // Two different edges that re-route to the same pair
        var edge1 = new DiagramEdge("e1", "CP", "CR", "REALIZES", 0.7);
        var edge2 = new DiagramEdge("e2", "CP", "CR", "REALIZES", 0.6);
        var model = new DiagramModel("Test",
                List.of(rootCp, leafCp, rootCr, leafCr), List.of(edge1, edge2),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model);

        // Count occurrences of the re-routed edge (now lowercase label)
        int count = result.split("CP_1023 -->\\|is realized by\\| CR_1047", -1).length - 1;
        assertEquals(1, count, "Deduplicated edges should appear only once");
    }

    // ── Localization tests ──────────────────────────────────────────────

    @Test
    void exportWithGermanLabelsUsesLocalizedLayerNames() {
        var node = new DiagramNode("CP-1023", "Cap A", "Capabilities", 0.8, false, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model, MermaidLabels.german());

        assertTrue(result.contains("F\u00e4higkeiten"), "German layer label expected");
        assertFalse(result.contains("subgraph Capabilities[\"Capabilities\""),
                "English label should not appear in subgraph title");
    }

    @Test
    void exportWithGermanLabelsUsesLocalizedRelationLabels() {
        var node1 = new DiagramNode("CP-1023", "Cap A", "Capabilities", 0.8, false, 1);
        var node2 = new DiagramNode("CR-1047", "Svc B", "Core Services", 0.7, false, 3);
        var edge = new DiagramEdge("e1", "CP-1023", "CR-1047", "REALIZES", 0.75);
        var model = new DiagramModel("Test", List.of(node1, node2), List.of(edge),
                new DiagramLayout("LR", true));

        String result = service.export(model, MermaidLabels.german());

        assertTrue(result.contains("CP_1023 -->|wird realisiert durch| CR_1047"),
                "The German passive label must retain the capability-to-service arrow");
        assertFalse(result.contains("CR_1047 -->"));
    }

    @Test
    void showcaseWithGermanLabels() {
        var node = new DiagramNode("CP-1023", "Comm Cap", "Capabilities", 0.85, true, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model, MermaidLabels.german());

        assertTrue(result.contains("F\u00e4higkeiten"), "German layer label expected");
    }

    @Test
    void hotspotMarkerAppliedToHighRelevanceNodes() {
        var hot = new DiagramNode("CP-1023", "Hot Node", "Capabilities", 0.85, true, 1);
        var normal = new DiagramNode("CR-1047", "Normal Node", "Core Services", 0.5, false, 3);
        var model = new DiagramModel("Test", List.of(hot, normal), List.of(),
                new DiagramLayout("LR", true));

        String result = service.export(model);

        assertTrue(result.contains("Hot Node ★ ⚠"), "Hotspot marker expected on high-relevance node");
        assertFalse(result.contains("Normal Node ★"), "Normal node should not have anchor marker");
        assertFalse(result.contains("Normal Node") && result.contains("⚠ [50%]"),
                "Normal node should not have hotspot marker");
        assertTrue(result.contains("classDef hotspot"), "Hotspot class definition expected");
        assertTrue(result.contains("class CP_1023 hotspot"), "Hotspot class should be applied to hot node");
    }

    @Test
    void subgraphIdRemainsStableAcrossLocales() {
        var node = new DiagramNode("CP-1023", "Cap", "Capabilities", 0.8, false, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String english = service.export(model, MermaidLabels.english());
        String german = service.export(model, MermaidLabels.german());

        // Subgraph ID must be the same (stable) — only the display label changes
        assertTrue(english.contains("subgraph Capabilities[\"Capabilities\"]"));
        assertTrue(german.contains("subgraph Capabilities[\"F\u00e4higkeiten\"]"));
    }

    @Test
    void mermaidLabelsEnglishDefaults() {
        MermaidLabels labels = MermaidLabels.english();
        assertEquals("Capabilities", labels.layerLabel("Capabilities"));
        assertEquals("is realized by", labels.relationLabel("REALIZES"));
        assertEquals("depends on", labels.relationLabel("DEPENDS_ON"));
        assertEquals("★", labels.anchorMarker());
        assertEquals("⚠", labels.hotspotMarker());
    }

    @Test
    void mermaidLabelsGermanDefaults() {
        MermaidLabels labels = MermaidLabels.german();
        assertEquals("F\u00e4higkeiten", labels.layerLabel("Capabilities"));
        assertEquals("Gesch\u00e4ftsprozesse", labels.layerLabel("Business Processes"));
        assertEquals("wird realisiert durch", labels.relationLabel("REALIZES"));
        assertEquals("unterst\u00fctzt", labels.relationLabel("SUPPORTS"));
    }

    @Test
    void mermaidLabelsFallbackForUnknownKeys() {
        MermaidLabels labels = MermaidLabels.english();
        assertEquals("Custom Layer", labels.layerLabel("Custom Layer"));
        assertEquals("custom type", labels.relationLabel("CUSTOM_TYPE"));
    }

    // ── Showcase visual improvement tests ────────────────────────────────

    @Test
    void showcaseUsesAbbreviatedSubgraphTitles() {
        var node = new DiagramNode("CP-1023", "Cap", "Capabilities", 0.85, true, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model);

        // Should use abbreviated showcase layer label with emoji
        assertTrue(result.contains("\uD83D\uDD35 Capabilities"), "Showcase should use abbreviated layer label with emoji");
    }

    @Test
    void showcaseUsesMultiLineLabels() {
        var node = new DiagramNode("CP-1023", "Comm Capabilities", "Capabilities", 0.85, true, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model);

        assertTrue(result.contains("<br/>"), "Showcase should use multi-line labels");
        assertTrue(result.contains("Comm Capabilities<br/>"), "Name should be on first line");
    }

    @Test
    void showcaseUsesStadiumShapeForAnchors() {
        var anchor = new DiagramNode("CP-1023", "Cap", "Capabilities", 0.85, true, 1);
        var normal = new DiagramNode("CR-1047", "Svc", "Core Services", 0.5, false, 3);
        var model = new DiagramModel("Test", List.of(anchor, normal), List.of(),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model);

        // Anchor node should use stadium shape ([" ... "])
        assertTrue(result.contains("CP_1023([\""), "Anchor should use stadium shape");
        // Normal node should use regular shape [" ... "]
        assertFalse(result.contains("CR_1047(["), "Non-anchor low-relevance node should use regular shape");
    }

    @Test
    void showcaseLimitsEdgesToMaxCount() {
        var cap = new DiagramNode("CP-1023", "Cap", "Capabilities", 0.9, true, 1);
        var model = new DiagramModel("Test", List.of(cap), List.of(), new DiagramLayout("LR", true));
        // Create more edges than SHOWCASE_MAX_EDGES
        List<DiagramNode> nodes = new ArrayList<>(List.of(cap));
        List<DiagramEdge> edges = new ArrayList<>();
        for (int idx = 0; idx < MermaidLabels.SHOWCASE_MAX_EDGES + 5; idx++) {
            String nodeId = "CR-" + (1000 + idx);
            nodes.add(new DiagramNode(nodeId, "Svc" + idx, "Core Services", 0.5 + idx * 0.01, false, 3));
            edges.add(new DiagramEdge("e" + idx, "CP-1023", nodeId, "REALIZES", 0.5 + idx * 0.01));
        }
        var fullModel = new DiagramModel("Test", nodes, edges, new DiagramLayout("LR", true));

        String result = service.exportShowcase(fullModel);

        // Count the number of edge lines (-->|...|)
        long edgeCount = result.lines().filter(l -> l.contains("-->|")).count();
        assertTrue(edgeCount <= MermaidLabels.SHOWCASE_MAX_EDGES,
                "Showcase should limit edges to " + MermaidLabels.SHOWCASE_MAX_EDGES + " but had " + edgeCount);
    }

    @Test
    void showcaseTruncatesLongLabels() {
        var node = new DiagramNode("CP-1023",
                "Communication and Information System Capabilities for Enterprise Integration",
                "Capabilities", 0.9, true, 1);
        var model = new DiagramModel("Test", List.of(node), List.of(),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model);

        // Label should be truncated (not contain the full 70+ char name)
        assertFalse(result.contains("Enterprise Integration"),
                "Long label should be truncated in showcase mode");
        assertTrue(result.contains("\u2026"), "Truncated label should end with ellipsis");
    }

    @Test
    void truncateLabelShortTextUnchanged() {
        assertEquals("Short", MermaidExportService.truncateLabel("Short", 40));
    }

    @Test
    void truncateLabelLongTextTruncated() {
        String result = MermaidExportService.truncateLabel("This is a very long label that exceeds the limit", 20);
        assertTrue(result.endsWith("\u2026"), "Should end with ellipsis");
        assertTrue(result.length() <= 20, "Should not exceed max length");
    }

    @Test
    void truncateLabelNullReturnsEmpty() {
        assertEquals("", MermaidExportService.truncateLabel(null, 40));
    }

    @Test
    void showcaseLayerLabelReturnsAbbreviatedLabel() {
        MermaidLabels labels = MermaidLabels.english();
        assertTrue(labels.showcaseLayerLabel("Communications Services").contains("Communications"),
                "Showcase label should contain abbreviated name");
        assertTrue(labels.showcaseLayerLabel("Communications Services").contains("\uD83D\uDD34"),
                "Showcase label should contain emoji");
    }

    @Test
    void showcaseLayerLabelGermanReturnsAbbreviatedLabel() {
        MermaidLabels labels = MermaidLabels.german();
        assertTrue(labels.showcaseLayerLabel("Communications Services").contains("Kommunikation"),
                "German showcase label should contain abbreviated name");
    }

    @Test
    void showcaseSuppressesScaffoldingNodesWhenLeavesExist() {
        // CP-1000 is a scaffolding container node; CP-1023 is concrete
        var scaffolding = new DiagramNode("CP-1000", "Capabilities", "Capabilities", 0.9, true, 1);
        var leaf = new DiagramNode("CP-1023", "Secure Messaging", "Capabilities", 0.85, true, 1);
        var model = new DiagramModel("Test", List.of(scaffolding, leaf), List.of(),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model);

        assertTrue(result.contains("CP_1023"), "Concrete leaf should be present");
        assertFalse(result.contains("CP_1000"), "Scaffolding CP-1000 should be suppressed");
    }

    @Test
    void isScaffoldingIdRecognisesAllCategories() {
        for (String cat : List.of("BP", "BR", "CP", "CI", "CO", "CR", "IP", "UA")) {
            assertTrue(MermaidExportService.isScaffoldingId(cat + "-1000"),
                    cat + "-1000 should be scaffolding");
        }
        assertFalse(MermaidExportService.isScaffoldingId("CP-1023"), "CP-1023 is not scaffolding");
        assertFalse(MermaidExportService.isScaffoldingId("CP"), "Root code is not scaffolding (separate check)");
        assertFalse(MermaidExportService.isScaffoldingId(null), "null is not scaffolding");
    }

    @Test
    void showcaseScaffoldingSuppressionWithGermanLabels() {
        // Verify scaffolding suppression works correctly with German i18n labels
        var scaffolding = new DiagramNode("CR-1000", "Core Services", "Core Services", 0.9, true, 3);
        var leaf = new DiagramNode("CR-1047", "Infrastructure Services", "Core Services", 0.85, true, 3);
        var edge = new DiagramEdge("e1", "CR-1000", "CR-1047", "REALIZES", 0.7);
        var model = new DiagramModel("Test", List.of(scaffolding, leaf), List.of(edge),
                new DiagramLayout("LR", true));

        String result = service.exportShowcase(model, MermaidLabels.german());

        // Scaffolding CR-1000 suppressed, leaf CR-1047 kept
        assertTrue(result.contains("CR_1047"), "Leaf node should be present with German labels");
        assertFalse(result.contains("CR_1000"), "Scaffolding CR-1000 should be suppressed with German labels");
        // German layer label should be used
        assertTrue(result.contains("Kerndienste"), "German showcase layer label should be used");
    }
}
