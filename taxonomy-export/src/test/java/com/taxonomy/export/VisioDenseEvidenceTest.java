package com.taxonomy.export;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.taxonomy.diagram.*;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.visio.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VisioDenseEvidenceTest {
    private static final JsonMapper JSON = new JsonMapper();
    private static final Node SOURCE = new Node("a", "CP", "Source", "", false);
    private static final Node TARGET = new Node("b", "IP", "Target", "", false);
    private static final Map<String, VisioProperty> AUTHORITY = Map.of(
            "taxonomy.reviewStatus", VisioProperty.text("REJECTED"),
            "taxonomy.decisionBy", VisioProperty.text("human reviewer"),
            "taxonomy.confidence", VisioProperty.number(.4));

    private static Edge scope(int index, String quote) {
        Direction direction = index % 2 == 0 ? Direction.INCOMING : Direction.OUTGOING;
        var source = direction == Direction.INCOMING ? TARGET : SOURCE;
        var target = direction == Direction.INCOMING ? SOURCE : TARGET;
        var contribution = new Contribution(source, "meaning " + index, quote, index == 1 ? "" : "if " + index);
        var decision = new Decision(target.id(), Outcome.UNRESOLVED, "decision " + index, "decision quote " + index,
                Necessity.ALTERNATIVE, "decision condition " + index, "alternative " + index, "rationale " + index,
                index == 2 ? null : "question " + index);
        return new Edge(contribution, target, "USES", direction, decision);
    }

    private static String quote(int index) { return "=literal <&\" 😀\nsource " + index; }

    private static List<Edge> scopes(int count) {
        var entries = new ArrayList<Edge>();
        for (int i = 1; i <= count; i++) entries.add(scope(i, quote(i)));
        return entries;
    }

    private static VisioDocument drawing(List<Edge> entries, Map<String, VisioProperty> authority,
                                         VisioDrawingOptions options) {
        var nodes = new ArrayList<DiagramNode>();
        nodes.add(new DiagramNode("a", "Source", "Capability", .5, true, 0));
        nodes.add(new DiagramNode("b", "Target", "Process", .5, true, 1));
        for (int i = 0; i < 11; i++) nodes.add(new DiagramNode("other" + i, "Other", "Process", .4, false, 2));
        var metadata = new DiagramRelationMetadata(42L, RelationOrigin.LLM_SUPPORTED, .75, "included",
                "derived", "recorded reason", null, entries);
        var edge = new DiagramEdge("r", "a", "b", "USES", .8, "impact", metadata);
        return new VisioDiagramService().convert(new DiagramModel("Dense evidence", nodes, List.of(edge),
                new DiagramLayout("LR", false)), new VisioExportMetadata(Map.of(), Map.of(), Map.of("r", authority),
                List.of()), null, options);
    }

    @Test void denseEvidenceSurvivesNativePackageAndBothManifests() throws Exception {
        var document = drawing(scopes(4), AUTHORITY, null);
        var builder = new VisioPackageBuilder();
        byte[] bundleBytes = assertDoesNotThrow(() -> builder.buildBundle(document));
        var bundle = VisioHandoffContractTest.bytes(bundleBytes);
        var parts = VisioHandoffContractTest.parts(bundle.get("diagram.vsdx"));
        var embedded = JSON.readTree(parts.get("taxonomy/manifest.json"));
        var outer = JSON.readTree(bundle.get("manifest.json"));
        assertEquals(embedded, outer.path("handoff"));
        assertEquals(VisioHandoffProfile.sha256(bundle.get("diagram.vsdx")), outer.at("/artifact/sha256").asText());
        int nativeCopies = 0;
        for (int p = 0; p < document.getPages().size(); p++) {
            var page = document.getPages().get(p);
            if (page.getConnects().isEmpty()) continue;
            nativeCopies++;
            assertEquals(1, page.getConnects().size());
            JsonNode fields = embedded.path("pages").get(p).path("relationships").get(0).path("properties");
            assertTrue(fields.size() <= 64);
            assertEquals("a", fields.at("/taxonomy.sourceId/value").asText());
            assertEquals("b", fields.at("/taxonomy.targetId/value").asText());
            assertEquals("REJECTED", fields.at("/taxonomy.reviewStatus/value").asText());
            assertEquals("human reviewer", fields.at("/taxonomy.decisionBy/value").asText());
            assertEquals("0.4", fields.at("/taxonomy.confidence/value").asText());
            assertEquals("0.75", fields.at("/taxonomy.provenanceConfidence/value").asText());
            var nativeRows = nativeRows(parts.get("visio/pages/page" + (p + 1) + ".xml"));
            for (int i = 1; i <= 4; i++) {
                String record = fields.path("taxonomy.evidence" + i + "Record").path("value").textValue();
                assertNotNull(record);
                assertEquals(expected(i), JSON.readTree(record));
                assertEquals(record, nativeRows.get("taxonomy.evidence" + i + "Record"));
            }
        }
        assertEquals(3, nativeCopies, "overview, impact and detail copies");
        String visible = document.getPages().stream().filter(VisioPage::isEvidencePage)
                .flatMap(page -> page.getShapes().stream()).map(VisioShape::getText)
                .collect(java.util.stream.Collectors.joining(" "));
        for (int i = 1; i <= 4; i++) assertTrue(visible.contains("rationale " + i));
        assertTrue(document.getPages().getFirst().getConnects().getFirst().getProperties().containsKey("taxonomy.evidencePage"));
    }

    /** Decode the canonical row names rather than any localized display labels. */
    private static Map<String, String> nativeRows(String xml) throws Exception {
        var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var page = factory.newDocumentBuilder().parse(new org.xml.sax.InputSource(new java.io.StringReader(xml)));
        var rows = new java.util.HashMap<String, String>();
        var nodes = page.getElementsByTagName("Row");
        for (int i = 0; i < nodes.getLength(); i++) {
            var row = (org.w3c.dom.Element) nodes.item(i);
            if (!((org.w3c.dom.Element) row.getParentNode()).getAttribute("N").equals("Property")) continue;
            String name = new String(java.util.HexFormat.of().parseHex(row.getAttribute("N").substring(1)),
                    java.nio.charset.StandardCharsets.UTF_8);
            var cells = row.getElementsByTagName("Cell");
            for (int c = 0; c < cells.getLength(); c++) {
                var cell = (org.w3c.dom.Element) cells.item(c);
                if (cell.getAttribute("N").equals("Value")) {
                    assertFalse(cell.hasAttribute("F"), "Shape Data values must be literal");
                    rows.put(name, cell.getAttribute("V"));
                }
            }
        }
        return rows;
    }

    @Test void decisionDrawingRetainsEvidenceWithoutAnAppendix() throws Exception {
        var document = drawing(scopes(4), AUTHORITY, VisioDrawingOptions.screen(true));
        assertFalse(document.getPages().stream().anyMatch(VisioPage::isEvidencePage));
        var parts = VisioHandoffContractTest.parts(new VisioPackageBuilder().build(document));
        var fields = nativeRows(parts.get("visio/pages/page1.xml"));
        for (int i = 1; i <= 4; i++)
            assertEquals(expected(i), JSON.readTree(fields.get("taxonomy.evidence" + i + "Record")));
        assertEquals("REJECTED", fields.get("taxonomy.reviewStatus"));
        assertFalse(fields.containsKey("taxonomy.evidencePage"));
    }

    @Test void originalsMustBeLegalBeforeEncoding() {
        for (String invalid : List.of("bad" + (char) 1, "bad" + (char) 0xD800, "x".repeat(32768))) {
            var entries = scopes(4);
            entries.set(0, scope(1, invalid));
            var error = assertThrows(IllegalArgumentException.class,
                    () -> drawing(entries, AUTHORITY, VisioDrawingOptions.screen(false)));
            assertTrue(error.getMessage().contains("taxonomy.evidence1quote"), error.getMessage());
        }
    }

    @Test void longLegalScalarKeepsItsOwnRowWhenPeerScopesCanFit() throws Exception {
        var entries = scopes(4);
        String longQuote = "x".repeat(32767);
        entries.set(0, scope(1, longQuote));
        var document = drawing(entries, AUTHORITY, VisioDrawingOptions.screen(false));
        var parts = VisioHandoffContractTest.parts(new VisioPackageBuilder().build(document));
        var fields = nativeRows(parts.get("visio/pages/page1.xml"));
        assertEquals(longQuote, fields.get("taxonomy.evidence1quote"));
        assertFalse(fields.containsKey("taxonomy.evidence1Record"));
        assertEquals(expected(4), JSON.readTree(fields.get("taxonomy.evidence4Record")));
    }

    @Test void exhaustedDenseCapacityAndCollisionsFailExplicitly() {
        var options = VisioDrawingOptions.screen(false);
        var capacity = assertThrows(IllegalArgumentException.class, () -> drawing(scopes(65), AUTHORITY, options));
        assertTrue(capacity.getMessage().contains("64-property capacity"), capacity.getMessage());
        for (String reserved : List.of("taxonomy.evidence1quote", "taxonomy.evidence4Record")) {
            var error = assertThrows(IllegalArgumentException.class, () -> drawing(scopes(4),
                    Map.of(reserved, VisioProperty.text("authority")), options));
            assertTrue(error.getMessage().contains("collision: " + reserved), error.getMessage());
        }
    }

    @Test void genericMapsStillHaveExactly64Slots() {
        var document = drawing(List.of(), Map.of(), VisioDrawingOptions.screen(false));
        var properties = document.getPages().getFirst().getConnects().getFirst().getProperties();
        for (int i = 0; properties.size() < 64; i++) properties.put("taxonomy.custom" + i, VisioProperty.text("value"));
        assertDoesNotThrow(() -> VisioPackageValidator.validate(document));
        properties.put("taxonomy.evidence1Record", VisioProperty.text("{}"));
        assertThrows(IllegalArgumentException.class, () -> new VisioPackageBuilder().build(document));
    }

    @Test void carriesQuestionOwnershipAndRejectsUnsupportedPreparedApplicability() throws Exception {
        var entries = scopes(4);
        var original = entries.getFirst();
        var decision = original.evidence();
        var owned = new Decision(decision.targetId(), decision.outcome(), decision.contribution(), decision.quote(),
                decision.necessity(), decision.condition(), decision.alternativeGroup(), decision.rationale(), decision.question(),
                List.of(), com.taxonomy.dto.QuestionOwner.ARCHITECTURE);
        entries.set(0, new Edge(original.contribution(), original.target(), original.type(), original.direction(), owned));
        var document = drawing(entries, AUTHORITY, VisioDrawingOptions.screen(false));
        var row = document.getPages().getFirst().getConnects().getFirst().getProperties().get("taxonomy.evidence1Record");
        assertEquals("ARCHITECTURE", JSON.readTree(row.value()).path("questionOwner").textValue());

        var hypothesis = new com.taxonomy.dto.PreparedRelationGraph.Hypothesis("h", "a", null, "b", null, "USES",
                List.of(), List.of("literal condition"), "rationale", "preparation", "catalogue", "model", "policy");
        var prepared = new PreparedEvidence(hypothesis, List.of(new ConditionAssessment(0, Applicability.OPEN, "", "verify")));
        entries.set(0, new Edge(original.contribution(), original.target(), original.type(), original.direction(),
                owned.withPreparedEvidence(List.of(prepared))));
        var retained = drawing(entries, AUTHORITY, VisioDrawingOptions.screen(false)).getPages().getFirst()
                .getConnects().getFirst().getProperties().get("taxonomy.evidence1Record");
        var applicability = JSON.readTree(JSON.readTree(retained.value()).path("preparedEvidence").textValue()).get(0);
        assertEquals("OPEN", applicability.path("applicability").get(0).path("disposition").textValue());
        assertEquals("h", applicability.path("hypothesis").path("id").textValue());
    }

    private static JsonNode expected(int i) {
        var record = JSON.createObjectNode();
        record.put("sourceId", "a").put("targetId", "b").put("type", "USES")
                .put("direction", i % 2 == 0 ? "INCOMING" : "OUTGOING").put("contribution", "meaning " + i)
                .put("quote", quote(i)).put("condition", i == 1 ? "" : "if " + i)
                .put("outcome", "UNRESOLVED").put("necessity", "ALTERNATIVE")
                .put("decisionContribution", "decision " + i).put("decisionQuote", "decision quote " + i)
                .put("decisionCondition", "decision condition " + i).put("alternativeGroup", "alternative " + i)
                .put("rationale", "rationale " + i);
        if (i != 2) record.put("question", "question " + i);
        return record;
    }
}
