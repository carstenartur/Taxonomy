package com.taxonomy.analysis.reformulation;

import com.taxonomy.analysis.service.AiPromptBudgetPolicy;
import com.taxonomy.analysis.service.AiTargetCatalogService;
import com.taxonomy.analysis.service.LlmProviderConfig;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.NodeSynthesisInput;
import com.taxonomy.reformulation.NodeSynthesisResult;
import com.taxonomy.reformulation.ReformulationBaseline;
import com.taxonomy.reformulation.Statement;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Lossless request encoding; the optional native cases measure saved inputs without model calls. */
class NodeDescriptionTableTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ORIGINAL = "Die Anwendung muss ihre Sicherungen vollständig erhalten.";

    @Test void repeatedDescriptionsRoundTripAllFieldsAndDoNotMutateFrozenEvidence() {
        String full = "Beschreibung: ä, 日本語, 🙂, \\\"Zitat\\\",\nSteuerzeichen:\u0000; Ende. ".repeat(80);
        var description = description(full, full);
        description.put("additionalEvidence", "Keep this exact field and its whitespace.  ");
        var input = input(JSON.writeValueAsString(description));
        String before = JSON.writeValueAsString(input);
        var data = data(new ReformulationPromptBuilder(JSON).build(input, null));
        assertTrue(data.path("nodeDescriptionTable").isObject(), "Repeated complete descriptions need one request-local table");
        assertEquals(1, data.path("nodeDescriptionTable").size());
        assertEquals(full, data.path("nodeDescriptionTable").properties().iterator().next().getValue().asText());
        assertEquals(JSON.reader().with(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readTree(input.nodeDescription()), expand(data), "All structured context values must survive exact reference expansion");
        assertEquals(before, JSON.writeValueAsString(input), "Encoding may not change the frozen domain input");
    }

    @Test void repairKeepsTheSameDescriptionTableAndReferences() {
        var input = input(JSON.writeValueAsString(description("complete description ".repeat(200), "complete description ".repeat(200))));
        var builder = new ReformulationPromptBuilder(JSON);
        var initial = data(builder.build(input, null));
        var repair = data(builder.build(input, "Preserve the original source span."));
        assertTrue(initial.has("nodeDescriptionTable"));
        assertEquals(initial, repair);
    }

    @Test void uniqueDescriptionsStayCompleteAndInline() {
        var description = description("unique A ".repeat(200), "unique B ".repeat(200));
        var input = input(JSON.writeValueAsString(description));
        var data = data(new ReformulationPromptBuilder(JSON).build(input, null));
        assertFalse(data.has("nodeDescriptionTable"));
        assertEquals(input.nodeDescription(), data.path("nodeDescription").asText());
    }

    @Test void dictionaryInstructionAndReferencesMustNotIncreaseSmallInputBudgets() {
        var description = description("x".repeat(129), "x".repeat(129));
        var input = input(JSON.writeValueAsString(description));
        var data = data(new ReformulationPromptBuilder(JSON).build(input, null));
        assertFalse(data.has("nodeDescriptionTable"), "Count the instruction and reference overhead before selecting the encoding");
        assertEquals(input.nodeDescription(), data.path("nodeDescription").asText());
    }

    @Test void unstructuredDescriptionsRemainByteExact() {
        for (String value : List.of("Free-form context: {not JSON}\nKeep the exact wording.  ", "[1,2,3]", "null")) {
            var data = data(new ReformulationPromptBuilder(JSON).build(input(value), null));
            assertFalse(data.has("nodeDescriptionTable"));
            assertEquals(value, data.path("nodeDescription").asText());
        }
    }

    @Test void aPreexistingReferenceFieldIsNeverOverwrittenOrReinterpreted() {
        var description = description("long original ".repeat(200), "long original ".repeat(200));
        ((ObjectNode)description.path("current")).put("descriptionRef", "original-reference");
        var data = data(new ReformulationPromptBuilder(JSON).build(input(JSON.writeValueAsString(description)), null));
        assertFalse(data.has("nodeDescriptionTable"));
        assertEquals(description, JSON.readTree(data.path("nodeDescription").asText()));
    }

    @Test void arbitraryNumericContextKeepsItsExactDecimalValue() {
        String exact = "1.2345678901234567890123456789";
        var description = description("full catalogue description ".repeat(200), "full catalogue description ".repeat(200));
        ((ObjectNode) description.path("current")).put("precisionEvidence", new java.math.BigDecimal(exact));
        var input = input(JSON.writeValueAsString(description));
        var encoded = data(new ReformulationPromptBuilder(JSON).build(input, null));
        assertTrue(encoded.has("nodeDescriptionTable"));
        String encodedDescription = encoded.path("nodeDescription").asText();
        assertTrue(encodedDescription.contains(exact), "Encoding must not round arbitrary numeric context through double precision");
        var expanded = JSON.reader().with(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readTree(encodedDescription);
        assertEquals(new java.math.BigDecimal(exact), expanded.at("/current/precisionEvidence").decimalValue());
    }

    @Test void duplicateJsonKeysKeepTheOriginalDescriptionOpaqueAndUnchanged() {
        String original = JSON.writeValueAsString(description("full catalogue description ".repeat(200), "full catalogue description ".repeat(200)))
                .replace("\"score\":89.5", "\"score\":89.5,\"score\":89.6");
        var encoded = data(new ReformulationPromptBuilder(JSON).build(input(original), null));
        assertFalse(encoded.has("nodeDescriptionTable"));
        assertEquals(original, encoded.path("nodeDescription").asText());
    }

    @Test void changedNodeExecutionDoesNotReuseOldCheckpointIdentities() {
        assertEquals("reformulation-input-bounded-parent-composition-v12", ReformulationPromptBuilder.INPUT_ENCODING_VERSION);
    }

    @Test void oneDescriptionTableRestoresTheWholePayloadAcrossInlineAndArchivedDiscoveries() {
        String shared = "日本語 🙂 quoted \"catalogue\"\n".repeat(90);
        var payload = JSON.createObjectNode();
        var top = description(shared, "top only");
        payload.put("nodeDescription", top.toString());
        var table = payload.putObject("discoveryContextTable");
        var archived = description("archived current", "archived direct");
        ((ObjectNode) archived.at("/terminalContributions/0")).put("description", shared);
        table.put("context-1", archived.toString());
        var open = payload.putArray("openDecisions").addObject().put("state", "DEFERRED");
        open.putArray("discoveries").addObject().put("contextRef", "context-1");
        var origin = open.putArray("origins").addObject().putArray("discoveries").addObject();
        origin.put("context", description(shared, "open origin only").toString());
        origin.putArray("sourceSpans").addObject().put("start", 1).put("end", 3).put("exactText", "🙂");
        var child = payload.putArray("children").addObject().putArray("questionProposals").addObject();
        child.putArray("discoveries").addObject().put("context", description("child current", shared).toString());
        var historical = payload.putArray("inheritedDecisionContext").addObject().putArray("questions").addObject();
        var context = description(shared, "historical only");
        context.put("decimal", new java.math.BigDecimal("1.2345678901234567890123456789"));
        historical.putArray("origins").addObject().putArray("discoveries").addObject().put("context", context.toString());
        historical.putArray("discoveries").addObject().put("contextRef", "context-1");

        var expected = expandedPayload(payload);
        assertTrue(NodeDescriptionTable.encode(JSON, payload));
        assertEquals(1, payload.path("nodeDescriptionTable").size());
        assertEquals(shared, payload.at("/nodeDescriptionTable/node-description-1").asText());
        for (String location : List.of("/nodeDescription", "/discoveryContextTable/context-1",
                "/openDecisions/0/origins/0/discoveries/0/context", "/children/0/questionProposals/0/discoveries/0/context",
                "/inheritedDecisionContext/0/questions/0/origins/0/discoveries/0/context")) {
            assertFalse(payload.at(location).asText().contains("日本語"), location);
        }
        assertEquals(expected, expandedPayload(payload));
    }

    @Test void repeatedCopiesOfOneDiscoveryDoNotMakeItsUniqueDescriptionEligible() {
        var payload = JSON.createObjectNode().put("nodeDescription", "plain top-level context");
        String discovery = description("unique frozen description ".repeat(100), "unique direct").toString();
        var discoveries = payload.putArray("openDecisions").addObject().putArray("discoveries");
        discoveries.addObject().put("context", discovery);
        discoveries.addObject().put("context", discovery);
        var before = payload.deepCopy();
        assertFalse(NodeDescriptionTable.encode(JSON, payload));
        assertEquals(before, payload);
    }

    @Test void opaqueAndUnchangedDiscoveryStringsSurviveWhenAnotherContextIsCompressed() {
        String full = "repeated description ".repeat(120);
        var payload = JSON.createObjectNode().put("nodeDescription", description(full, full).toString());
        var discoveries = payload.putArray("openDecisions").addObject().putArray("discoveries");
        String valid = description(full, full).toString();
        for (String opaque : List.of(valid + " {}", valid.replace("\"score\":89.5", "\"score\":89.5,\"score\":89.6"),
                "[1,2,3]", "{", "free text  ", "  {\"current\":{\"description\":false}}  ")) {
            discoveries.addObject().put("context", opaque);
        }
        var original = discoveries.deepCopy();
        assertTrue(NodeDescriptionTable.encode(JSON, payload));
        assertEquals(original, discoveries);
    }

    @Test void foreignDescriptionRefsInDiscoveriesCannotBeReboundToANewTable() {
        String full = "repeated description ".repeat(120);
        var payload = JSON.createObjectNode().put("nodeDescription", description(full, full).toString());
        var foreign = description(full, full);
        ((ObjectNode) foreign.path("current")).put("descriptionRef", "node-description-1");
        payload.putArray("openDecisions").addObject().putArray("discoveries").addObject().put("context", foreign.toString());
        var before = payload.deepCopy();
        assertFalse(NodeDescriptionTable.encode(JSON, payload));
        assertEquals(before, payload);
    }

    @Test void wholeContextInterningNeverRebindsForeignKeysInEitherPromptWorkflow() {
        String full = "repeated discovery context ".repeat(100);
        for (boolean hasTable : List.of(false, true)) {
            var payload = JSON.createObjectNode();
            var questions = payload.putArray("questions");
            var discoveries = questions.addObject().putArray("discoveries");
            discoveries.addObject().put("context", full);
            discoveries.addObject().put("context", full);
            if (hasTable) payload.putObject("discoveryContextTable").put("context-1", "preexisting evidence");
            else questions.addObject().putArray("origins").addObject().putArray("discoveries").addObject().put("contextRef", "context-1");
            var before = payload.deepCopy();
            DiscoveryContextTable.encode(JSON, payload, List.of(questions));
            assertEquals(before, payload);
        }
    }

    @Test void inheritedForeignContextRefCannotBeBoundByTheReconciliationPrompt() {
        var baseline = input("node").baseline();
        var history = JSON.createArrayNode();
        var discoveries = history.addObject().putArray("questions").addObject().putArray("discoveries");
        String repeated = "shared historical discovery ".repeat(100);
        discoveries.addObject().put("context", repeated);
        discoveries.addObject().put("context", repeated);
        discoveries.addObject().put("contextRef", "context-1");
        var frozen = new java.util.HashMap<>(baseline.frozenContext());
        frozen.put("inheritedDecisionContext", history.toString());
        frozen.putAll(ReconcilePromptBuilder.freeze(Map.of()));
        var inherited = new ReformulationBaseline(baseline.scope(), baseline.sourceVersionId(), baseline.originalText(),
                baseline.originalTextHash(), baseline.snapshotId(), baseline.snapshotPayload(), frozen,
                baseline.language(), baseline.algorithmVersion());
        var input = new com.taxonomy.reformulation.ReconciliationInput(inherited, 1, List.of(), List.of(),
                List.of(), List.of(), Map.of(), Map.of(), List.of());
        String prompt = new ReconcilePromptBuilder(JSON).build(input, null);
        var payload = JSON.readTree(prompt.split("\nRECONCILIATION_DATA_JSON\n", 2)[1]);
        assertFalse(payload.has("discoveryContextTable"));
        assertEquals(history, payload.path("inheritedDecisionContext"));
    }

    @Test void aByteSavingThatIncreasesCodePointsDoesNotSelectTheDescriptionEncoding() {
        String emoji = "🙂".repeat(250);
        var input = input(description(emoji, emoji).toString());
        var inline = (ObjectNode) JSON.valueToTree(input);
        var candidate = inline.deepCopy();
        assertTrue(NodeDescriptionTable.encode(JSON, candidate));
        String encoded = NodeDescriptionTable.INSTRUCTION + candidate;
        String original = inline.toString();
        assertTrue(encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                < original.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        assertTrue(encoded.codePointCount(0, encoded.length()) > original.codePointCount(0, original.length()));
        assertFalse(data(new ReformulationPromptBuilder(JSON).build(input, null)).has("nodeDescriptionTable"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "DR-001,7,28,124519,11544d58aba4ec2dbe9f3da219174e723badbae95f0bea67879f046e911d88e2,dfb33343648dcf0c9d83ee0b85acb41d0f6132b2dcea9ab66414278c76d6398a",
            "WQW-001,6,26,124325,606dbc52cca15629afcde403455ca9cb5faebee74b643b1cd233006e9ac77a49,96cabcd7cb273ea37549e2fa8577c2db6f4f0d5907040e654d90de9a0357ebf9",
            "EA-001,7,23,147693,62070b37c1bc7ea01d92b1856f82c22aa75872484c5c8ea724f9ecb7f1712900,1360a87204c874ec58cfcbd87b1fab634e2da17df483c1ff2c08d6574e6ab75a" })
    void actualR11AggregateFitsWithAllQuestionsEdgesAndSourceEvidence(String id, int questions, int edges,
            int oldSize, String sourceHash, String budgetHash) throws Exception {
        String directory = System.getProperty("taxonomy.reformulation.budget.r11Evidence");
        assumeTrue(directory != null, "Requires the separately retained R11 aggregates and v9 budget receipts");
        Path root = Path.of(directory);
        String source = checkedArtifact(root.resolve(id + "-aggregate-actual-input.json"), sourceHash);
        var input = JSON.readValue(source, NodeSynthesisInput.class);
        assertEquals(questions, input.openDecisions().size());
        assertEquals(edges, input.boundaryEdges().size());
        String current = budget(input);
        var builder = new ReformulationPromptBuilder(JSON);
        String repair = builder.build(input, "\u0000".repeat(256));
        assertEquals(ReformulationCompletion.node(input, 8192).budgetText(ReformulationCompletion.NODE_INSTRUCTION + repair), current);
        assertDoesNotThrow(() -> policy().requireWithinBudget(current, "CUSTOM_OPENAI"));
        String prior = checkedArtifact(root.resolve(id + "-aggregate-budget-text.txt"), budgetHash);
        assertEquals(oldSize, prior.codePointCount(0, prior.length()));
        var restoredRecords = new java.util.HashSet<String>();
        assertEquals(expandedPayload(data(prior)), expandedPayload(data(current), restoredRecords));
        if ("EA-001".equals(id)) assertEquals(20, restoredRecords.size(), "Every distinct native EA record expands exactly");
        var sent = data(builder.build(input, null));
        assertEquals(data(current), sent, "Gateway preflight and send must carry identical encoded evidence");
        assertEquals(input.baseline().originalText(), sent.at("/baseline/originalText").asText());
        assertEquals(JSON.valueToTree(input.sourceAnchors()), sent.path("sourceAnchors"));
        assertEquals(JSON.valueToTree(input.boundaryEdges()), sent.path("boundaryEdges"));
    }

    private static String checkedArtifact(Path file, String hash) throws Exception {
        String content = Files.readString(file);
        assertEquals(hash, StableIdentityHash.sha256(content));
        return content;
    }

    @Test void catalogueRecordTemplateRestoresExactStringsInTheirOriginalFieldOrder() {
        var a = catalogue("A", "保管 🙂 \"quoted\" ".repeat(120));
        var b = catalogue("B", "Prüfung mit eigenem Text. ".repeat(100));
        var source = description(a.toString(), b.toString());
        var encoded = data(new ReformulationPromptBuilder(JSON).build(input(source.toString()), null));
        assertTrue(encoded.has("catalogueRecordTemplate"));
        assertEquals("description", encoded.at("/catalogueRecordTemplate/copyFrom/descriptionEn").asText());
        assertEquals(new java.math.BigDecimal("1.2345678901234567890123456789"),
                encoded.at("/catalogueRecordTemplate/shared/confidence").decimalValue());
        assertEquals(a.toString(), expand(encoded).at("/current/description").asText());
        assertEquals(b.toString(), expand(encoded).at("/directParentContributions/0/description").asText());
    }

    @Test void sparseHeterogeneousAndNonCanonicalCatalogueEvidenceRemainsVerbatim() {
        String a = catalogue("A", "long catalogue discussion ".repeat(100)).toString();
        var different = catalogue("B", "other ".repeat(300));
        different.put("extra", "one extra field");
        for (String unsupported : List.of("opaque", " " + a, a + "{}", a.replace("\"code\":\"A\"", "\"code\":\"B\",\"code\":\"A\""),
                a.replace("1.2345678901234567890123456789", "-0.0"), different.toString())) {
            var context = description(a, unsupported);
            var payload = data(new ReformulationPromptBuilder(JSON).build(input(context.toString()), null));
            assertFalse(payload.has("catalogueRecordTemplate"));
            assertEquals(context.toString(), payload.get("nodeDescription").asText());
        }
        var few = description("{\"code\":\"A\",\"description\":\"a\",\"descriptionEn\":\"a\"}",
                "{\"code\":\"B\",\"description\":\"b\",\"descriptionEn\":\"b\"}");
        assertFalse(data(new ReformulationPromptBuilder(JSON).build(input(few.toString()), null)).has("catalogueRecordTemplate"));
    }

    @Test void aForeignCatalogueRecordWrapperIsNeverReinterpreted() {
        var context = description(catalogue("A", "large alpha ".repeat(150)).toString(),
                catalogue("B", "large beta ".repeat(150)).toString());
        ((ObjectNode) context.at("/terminalContributions/0")).putObject("description").putObject("catalogueRecord").put("code", "original");
        var payload = data(new ReformulationPromptBuilder(JSON).build(input(context.toString()), null));
        assertFalse(payload.has("catalogueRecordTemplate"));
        assertEquals(context.toString(), payload.get("nodeDescription").asText());
    }

    @Test void foreignRefsNoncanonicalNumbersAndOpaqueStringsStayInlineAlongsideTemplatedRecords() {
        var a = catalogue("A", "Öffentliches Archiv ".repeat(120));
        var b = catalogue("B", "保管 🙂 ".repeat(220));
        // BigDecimal considers these equal under compareTo; the original spellings must survive.
        a.put("scale", new java.math.BigDecimal("1.0"));
        b.put("scale", new java.math.BigDecimal("1.00"));
        var source = description(a.toString(), b.toString());
        var terminals = (tools.jackson.databind.node.ArrayNode) source.path("terminalContributions");
        var foreign = a.deepCopy().put("descriptionRef", "external-source-ref").toString();
        terminals.addObject().put("description", foreign);
        terminals.addObject().put("description", " " + a);
        terminals.addObject().put("description", a.toString().replace("1.2345678901234567890123456789", "-0.0"));
        var encoded = data(new ReformulationPromptBuilder(JSON).build(input(source.toString()), null));
        assertTrue(encoded.has("catalogueRecordTemplate"));
        assertFalse(encoded.at("/catalogueRecordTemplate/shared").has("scale"));
        assertEquals(JSON.reader().with(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readTree(source.toString()), expand(encoded));
        var fields = JSON.readTree(encoded.path("nodeDescription").asText()).path("terminalContributions");
        assertEquals(terminals, fields, "Every unsupported descriptor must remain verbatim");
    }

    private static ObjectNode catalogue(String code, String description) {
        var record = JSON.createObjectNode().put("descriptionEn", description).put("code", code);
        record.put("confidence", new java.math.BigDecimal("1.2345678901234567890123456789"));
        record.put("description", description).putNull("dataset").putArray("relations");
        record.put("state", "approved").put("locked", false);
        return record;
    }

    private static JsonNode expandedPayload(JsonNode payload) {
        return expandedPayload(payload, new java.util.HashSet<>());
    }

    private static JsonNode expandedPayload(JsonNode payload, java.util.Set<String> restoredRecords) {
        ObjectNode copy = (ObjectNode) payload.deepCopy();
        var contexts = copy.path("discoveryContextTable");
        var descriptions = copy.path("nodeDescriptionTable");
        copy.remove("discoveryContextTable");
        copy.remove("nodeDescriptionTable");
        var template = copy.remove("catalogueRecordTemplate");
        copy.set("nodeDescription", expandContext(copy.path("nodeDescription").asText(), descriptions, template, restoredRecords));
        for (var discovery : copy.findValues("discoveries")) {
            for (var value : discovery) {
                var object = (ObjectNode) value;
                var ref = object.remove("contextRef");
                String source = (ref == null ? object.path("context") : contexts.required(ref.asText())).asText();
                object.set("context", expandContext(source, descriptions, template, restoredRecords));
            }
        }
        return copy;
    }

    @Test void repeatedContextFitsCompleteGroupsUnderTheRealBudgetWithoutExternalEvidence() throws Exception {
        // Synthetic transport-size fixture, not native workflow output or model-quality evidence.
        String original = "a".repeat(1503);
        var source = new Statement("source", original, List.of(new Statement.SourceSpan(0, original.length(), original)),
                Statement.Provenance.ORIGINAL, List.of(), List.of(), null, Statement.EditingOrigin.SOURCE, "UNREVIEWED");
        var children = List.of(
                new NodeSynthesisResult("BP-first", "one ".repeat(9000), List.of(source), List.of(), List.of(), List.of(), List.of(), List.of()),
                new NodeSynthesisResult("BP-second", "two ".repeat(9000), List.of(source), List.of(), List.of(), List.of(), List.of(), List.of()));
        var baseline = new ReformulationBaseline(new ReformulationBaseline.Scope("repo", "workspace", "draft", 1, 1), 1,
                original, StableIdentityHash.sha256(original), "snapshot", "{}", Map.of(
                        "reformulationPrompt", "Preserve all supplied original and catalogue evidence.",
                        "reformulationPromptVersion", ReformulationPromptBuilder.INTERACTIVE_PROMPT_VERSION,
                        "reformulationCompletionVersion", ReformulationCompletion.VERSION), "en", "reformulation-v1");
        var input = new NodeSynthesisInput(baseline, "BP-parent", "BP", JSON.writeValueAsString(description("d".repeat(8388), "d".repeat(8388))),
                source.sourceSpans(), List.of(source), children, Map.of("directed-edge", "unique boundary evidence ".repeat(2500)),
                List.of(), List.of(), "Preserve the complete original, all children and directed boundary evidence.");
        String before = JSON.writeValueAsString(input);
        assertThrows(com.taxonomy.analysis.service.PromptBudgetExceededException.class,
                () -> policy().requireWithinBudget(budget(input), "CUSTOM_OPENAI"));
        var groups = new BoundedNodeSynthesis(JSON).partition(input, candidate -> {
            try { policy().requireWithinBudget(budget(candidate), "CUSTOM_OPENAI"); return true; }
            catch (com.taxonomy.analysis.service.PromptBudgetExceededException tooLarge) { return false; }
        });
        assertEquals(2, groups.size());
        assertEquals(input.children(), groups.stream().flatMap(group -> group.children().stream()).toList());
        for (var group : groups) {
            assertEquals(input.baseline(), group.baseline());assertEquals(input.boundaryEdges(), group.boundaryEdges());
            assertEquals(input.directContributions(), group.directContributions());assertEquals(input.sourceAnchors(), group.sourceAnchors());
            assertDoesNotThrow(() -> policy().requireWithinBudget(budget(group), "CUSTOM_OPENAI"));
            var encoded = data(new ReformulationPromptBuilder(JSON).build(group, null));
            assertTrue(encoded.has("nodeDescriptionTable"));
            assertEquals("/baseline/originalText", encoded.at("/directContributions/0/wordingRef").asText());
        }
        assertEquals(before, JSON.writeValueAsString(input));
    }

    @Test void actualDrParentCanBePartitionedWithoutChangingLimitsOrDroppingChildren() throws Exception {
        assertActualPartition("DR-001-failed-node-actual-input.json");
    }

    @Test void actualEaParentCanBePartitionedWithoutChangingLimitsOrDroppingChildren() throws Exception {
        assertActualPartition("EA-001-failed-node-actual-input.json");
    }

    @Test void actualWqwParentCanBePartitionedWithoutChangingLimitsOrDroppingChildren() throws Exception {
        assertActualPartition("WQW-001-failed-node-actual-input.json");
    }

    @Test void actualEaCompleteAggregateFitsTheUnchangedAdmissionBudget() throws Exception {
        var input = actualInput("EA-001-aggregate-actual-input.json");
        assertEquals(3, input.openDecisions().size(), "All real retained decisions remain in the aggregate");
        var before = StableIdentityHash.sha256Utf8(writer -> JSON.writeValue(writer, input));
        assertDoesNotThrow(() -> policy().requireWithinBudget(budget(input), "CUSTOM_OPENAI"));
        assertEquals(before, StableIdentityHash.sha256Utf8(writer -> JSON.writeValue(writer, input)));
    }

    private static void assertActualPartition(String name) throws Exception {
        var input = actualInput(name);
        var before = StableIdentityHash.sha256Utf8(writer -> JSON.writeValue(writer, input));
        try {
            policy().requireWithinBudget(budget(input), "CUSTOM_OPENAI");
            assertEquals(before, StableIdentityHash.sha256Utf8(writer -> JSON.writeValue(writer, input)));
            return; // Lossless encoding can also make the complete unsplit input admissible.
        } catch (com.taxonomy.analysis.service.PromptBudgetExceededException requiresGroups) { }
        var groups = new BoundedNodeSynthesis(JSON).partition(input, candidate -> {
            try { policy().requireWithinBudget(budget(candidate), "CUSTOM_OPENAI"); return true; }
            catch (com.taxonomy.analysis.service.PromptBudgetExceededException tooLarge) { return false; }
        });
        assertEquals(2, groups.size());
        assertEquals(input.children(), groups.stream().flatMap(group -> group.children().stream()).toList());
        for (var group : groups) {
            assertEquals(input.boundaryEdges(), group.boundaryEdges());
            assertEquals(input.baseline(), group.baseline());
            assertEquals(input.directContributions(), group.directContributions());
            assertDoesNotThrow(() -> policy().requireWithinBudget(budget(group), "CUSTOM_OPENAI"));
        }
        assertEquals(before, StableIdentityHash.sha256Utf8(writer -> JSON.writeValue(writer, input)));
    }

    private static NodeSynthesisInput actualInput(String name) throws Exception {
        String evidence = System.getProperty("taxonomy.reformulation.budget.evidence");
        assumeTrue(evidence != null, "Optional real-input regression requires the separately retained native QA evidence");
        Path directory = Path.of(evidence);
        var entries = JSON.readTree(Files.readString(directory.resolve("actual-input-index.json")));
        var entry = java.util.stream.StreamSupport.stream(entries.spliterator(), false)
                .filter(value -> Path.of(value.path("file").asText()).getFileName().toString().equals(name)).findFirst().orElseThrow();
        String source = Files.readString(directory.resolve(name));
        assertEquals(entry.path("sha256").asText(), StableIdentityHash.sha256(source), "The reconstructed native input must match its receipt");
        return JSON.readValue(source, NodeSynthesisInput.class);
    }

    private static LlmProviderConfig config() throws Exception {
        var config = new LlmProviderConfig((com.taxonomy.catalog.service.LocalEmbeddingService)null);
        for (var entry : Map.<String,Object>of("llmProviderConfig", "CUSTOM_OPENAI", "customLlmUrl", "http://127.0.0.1:1/disabled",
                "customLlmModel", "offline-budget-evidence", "customLlmContextWindowTokens", 65536, "customLlmMaxOutputTokens", 8192).entrySet()) {
            var field = LlmProviderConfig.class.getDeclaredField(entry.getKey());field.setAccessible(true);field.set(config, entry.getValue());
        }
        return config;
    }
    private static AiPromptBudgetPolicy policy() {
        try {
            var targets = new AiTargetCatalogService(config());
            var bounds = targets.describeProvider("CUSTOM_OPENAI").promptBudget();
            assertEquals(120000, bounds.maxInputCharacters());assertEquals(229376, bounds.maxInputBytes());assertEquals(30000, bounds.estimatedMaxInputTokens());
            return new AiPromptBudgetPolicy(targets);
        } catch (Exception failure) { throw new IllegalStateException(failure); }
    }
    private static String budget(NodeSynthesisInput input) {
        try {
            // Use the productive preflight, including the completion schema and repair reserve.
            var nodes = new NodeReformulationService(null, config(), JSON);
            var method = NodeReformulationService.class.getDeclaredMethod("nodeBudget", NodeSynthesisInput.class);
            method.setAccessible(true);return (String)method.invoke(nodes, input);
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        catch (Exception failure) { throw new IllegalStateException(failure); }
    }

    private static NodeSynthesisInput input(String description) {
        var scope = new ReformulationBaseline.Scope("repo", "workspace", "draft", 1, 1);
        var baseline = new ReformulationBaseline(scope, 1, ORIGINAL, StableIdentityHash.sha256(ORIGINAL), "snapshot", "{}",
                Map.of("reformulationPrompt", "Use the complete supplied context."), "de", "reformulation-v1");
        return new NodeSynthesisInput(baseline, "BP-parent", "BP", description, List.of(), List.of(), List.of(),
                Map.of("boundary", "{\"sourceCode\":\"BP-parent\",\"targetCode\":\"CP\",\"relationType\":\"supports\"}"),
                List.of(), List.of(), "Preserve every original field.");
    }
    private static ObjectNode description(String currentDescription, String directDescription) {
        var result = JSON.createObjectNode();
        var current = result.putObject("current");current.put("id", "BP-parent");current.putArray("parentIds").add("BP");
        current.put("description", currentDescription);current.put("score", 89.5);current.putNull("optional");
        result.putArray("terminalContributions").addObject().put("id", "BP-terminal").put("description", "Unique terminal evidence");
        var direct = current.deepCopy();direct.put("description", directDescription);result.putArray("directParentContributions").add(direct);
        return result;
    }
    private static JsonNode data(String prompt) {
        String value = prompt.split("\nINPUT_DATA_JSON\n", 2)[1].split("\nVALIDATION_ERRORS", 2)[0];
        return JSON.reader().with(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(value);
    }
    private static JsonNode expand(JsonNode data) {
        return expandContext(data.path("nodeDescription").asText(), data.path("nodeDescriptionTable"), data.get("catalogueRecordTemplate"), new java.util.HashSet<>());
    }

    private static JsonNode expandContext(String context, JsonNode descriptions, JsonNode template, java.util.Set<String> restoredRecords) {
        var result = JSON.reader().with(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readTree(context);
        var nodes = new ArrayList<JsonNode>();nodes.add(result.path("current"));
        result.path("terminalContributions").forEach(nodes::add);result.path("directParentContributions").forEach(nodes::add);
        for (var node : nodes) {
            if (!(node instanceof ObjectNode object)) continue;
            if (node.has("descriptionRef")) {
                var ref = object.remove("descriptionRef");
                object.set("description", descriptions.required(ref.asText()));
            }
            if (template != null && object.path("description").has("catalogueRecord")) {
                var local = object.at("/description/catalogueRecord");
                var record = JSON.createObjectNode();
                for (var field : template.path("fieldOrder")) {
                    String name = field.asText();
                    var alias = template.path("copyFrom").get(name);
                    String from = alias == null ? name : alias.asText();
                    var value = local.has(from) ? local.required(from) : template.path("shared").required(from);
                    record.set(name, value);
                }
                String restored = JSON.writeValueAsString(record);
                object.put("description", restored);
                restoredRecords.add(restored);
            }
        }
        return result;
    }
}
