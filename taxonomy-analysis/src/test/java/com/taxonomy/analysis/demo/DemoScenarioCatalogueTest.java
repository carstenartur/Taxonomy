package com.taxonomy.analysis.demo;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.relations.RelationSearchProtocol;
import com.taxonomy.analysis.relations.RequirementRelationSearch;
import com.taxonomy.analysis.relations.RequirementRelationSearchService;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.RelationSearchModel.Limits;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

import static org.assertj.core.api.Assertions.*;

/** The scenario is checked against the application's actual catalogue workbook and overlay. */
class DemoScenarioCatalogueTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Map<String, TaxonomyNode> NODES = new TreeMap<>();
    private static final Map<String, List<String>> CHILDREN = new TreeMap<>();
    private static final Map<String, String> SHEETS = Map.of(
            "Business Processes", "BP", "Business Roles", "BR", "Capabilities", "CP", "COI Services", "CI",
            "Communications Services", "CO", "Core Services", "CR", "Information Products", "IP", "User Applications", "UA");

    @BeforeAll static void loadRealCatalogue() throws Exception {
        var uuids = new HashMap<String, String>();
        var formatter = new DataFormatter(Locale.ROOT);
        try (var in = new ClassPathResource("data/C3_Taxonomy_Catalogue_25AUG2025.xlsx").getInputStream();
             var book = new XSSFWorkbook(in)) {
            for (Sheet sheet : book) {
                String rootCode = SHEETS.get(sheet.getSheetName());
                if (rootCode == null) continue;
                var root = new TaxonomyNode();
                root.setCode(rootCode); root.setTaxonomyRoot(rootCode); root.setNameEn(sheet.getSheetName());
                root.setDescriptionEn("C3 Taxonomy – " + sheet.getSheetName());
                NODES.put(rootCode, root);
                for (Row row : sheet) {
                    if (row.getRowNum() == 0) continue;
                    String code = text(row, 0, formatter), title = text(row, 2, formatter);
                    if (code.isBlank() || title.isBlank()) continue;
                    var node = new TaxonomyNode();
                    node.setCode(code); node.setNameEn(title); node.setUuid(text(row, 1, formatter));
                    node.setDescriptionEn(text(row, 3, formatter)); node.setParentCode(text(row, 4, formatter));
                    node.setState(text(row, 10, formatter)); node.setTaxonomyRoot(rootCode);
                    int level = 1;
                    try { level = (int) Double.parseDouble(text(row, 11, formatter)); } catch (NumberFormatException ignored) { }
                    node.setLevel(Math.max(1, level));
                    NODES.put(code, node);
                    if (!node.getUuid().isBlank()) uuids.put(node.getUuid(), code);
                }
            }
        }
        new CatalogueOverlayService(JsonMapper.builder().build(), new DefaultResourceLoader(), true, "classpath:data/nato-taxonomy.json")
                .applyAndValidate(NODES, uuids, "classpath:data/C3_Taxonomy_Catalogue_25AUG2025.xlsx");
        for (var node : NODES.values()) {
            if (SHEETS.containsValue(node.getCode())) continue;
            String parent = node.getParentCode();
            if (parent != null && !NODES.containsKey(parent)) parent = uuids.get(parent);
            if (parent == null || parent.isBlank()) parent = node.getTaxonomyRoot();
            CHILDREN.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(node.getCode());
        }
    }

    private static String text(Row row, int col, DataFormatter formatter) {
        return formatter.formatCellValue(row.getCell(col)).strip();
    }

    private static DemoCatalogueValidator.CatalogueView view(Map<String, TaxonomyNode> nodes, Map<String, List<String>> children) {
        return new DemoCatalogueValidator.CatalogueView() {
            @Override public Optional<String> title(String code) {
                return Optional.ofNullable(nodes.get(code)).map(TaxonomyNode::getNameEn);
            }
            @Override public List<String> children(String code) { return children.getOrDefault(code, List.of()); }
        };
    }

    private final DemoScenario scenario = new DemoScenarioCatalog().defaultScenario();

    @Test void scenarioMatchesTheActualCatalogue() {
        assertThat(DemoCatalogueValidator.problems(scenario, view(NODES, CHILDREN))).isEmpty();
        // The surveillance mutation target is a real code that the replay never scores positively.
        assertThat(NODES).containsKey("CI-1121");
        for (var iteration : scenario.iterations().values())
            assertThat(iteration.declaredScores().getOrDefault("CI-1121", 0d)).isZero();
    }

    @Test void scenarioRejectsUnknownCodesAndMismatchedCatalogue() {
        var renamed = new TreeMap<>(NODES);
        var changed = new TaxonomyNode();
        changed.setCode("UA-1605"); changed.setNameEn("Renamed Applications");
        renamed.put("UA-1605", changed);
        assertThat(DemoCatalogueValidator.problems(scenario, view(renamed, CHILDREN)))
                .anySatisfy(p -> assertThat(p).contains("Catalogue mismatch for UA-1605"));

        var missing = new TreeMap<>(NODES);
        missing.remove("CR-1036");
        assertThat(DemoCatalogueValidator.problems(scenario, view(missing, CHILDREN)))
                .anySatisfy(p -> assertThat(p).contains("Unknown catalogue code CR-1036"));

        var moved = new TreeMap<String, List<String>>(CHILDREN);
        moved.put("UA-1253", List.of("UA-1604"));
        assertThatThrownBy(() -> DemoCatalogueValidator.validate(scenario, view(NODES, moved)))
                .hasMessageContaining("DEMO_SCENARIO_CATALOGUE_MISMATCH").hasMessageContaining("UA-1605 is not a catalogue child of UA-1253");
    }

    @Test void historicalRelationSourceKeepsItsOriginalWireFields() {
        var book = new DemoReplyBook(scenario, "R0");
        var source = scalar(NODES.get(scenario.iteration("R0").relations().getFirst().source()));
        String legacy = ReflectionTestUtils.invokeMethod(RelationSearchProtocol.class, "sourcePrompt",
                scenario.r0Text(), List.of(source), Map.of());
        var selection = JSON.readTree(book.reply(legacy)).at("/selections/0");
        assertThat(selection.propertyNames()).containsExactlyInAnyOrder("nodeId", "outcome", "contributions", "rationale", "question");
        assertThat(selection.at("/contributions/0/quote").asString()).isEqualTo(scenario.r0Text());
        assertThat(selection.at("/contributions/0").propertyNames()).containsExactlyInAnyOrder("text", "quote", "condition");
    }

    /** Small batches complete through continuation without increasing the per-run allowance. */
    @Test void relationSearchContinuesWithinDefaultBudgetForEveryIteration() {
        var limits = new Limits(24, 8, 3, 512);
        verifyContinuation(catalogue(false), new RequirementRelationSearch.Options(limits, 32), false);
        var service = new RequirementRelationSearchService(null, null, null, null);
        ReflectionTestUtils.setField(service, "promptTemplates", new PromptTemplateService());
        var options = new RequirementRelationSearch.Options(limits, 32, 16_000, null,
                RequirementRelationSearch.BatchSchedule.FAIR_INTENTS_ORDERED_DESCENT_V1, service.captureRelationTemplates());
        verifyContinuation(catalogue(true), options, true);
    }

    private static RequirementRelationSearch.InputCatalogue catalogue(boolean structuralWrappers) {
        return new RequirementRelationSearch.InputCatalogue() {
            @Override public com.taxonomy.dto.RelationSearchModel.Node find(String id) {
                return Optional.ofNullable(NODES.get(id)).map(node -> scalar(node, structuralWrappers)).orElse(null);
            }
            @Override public List<com.taxonomy.dto.RelationSearchModel.Node> roots() {
                return DemoScenario.ROOTS.stream().map(this::find).toList();
            }
            @Override public List<com.taxonomy.dto.RelationSearchModel.Node> children(com.taxonomy.dto.RelationSearchModel.Node node) {
                return CHILDREN.getOrDefault(node.id(), List.of()).stream().map(NODES::get)
                        .sorted(Comparator.comparing(TaxonomyNode::getNameEn)).map(child -> scalar(child, structuralWrappers)).toList();
            }
        };
    }

    private void verifyContinuation(RequirementRelationSearch.InputCatalogue catalogue, RequirementRelationSearch.Options options,
                                    boolean structured) {
        for (var iteration : scenario.iterations().values()) {
            var book = new DemoReplyBook(scenario, iteration.name());
            String text = iteration.name().equals("R0") ? scenario.r0Text()
                    : scenario.r0Text() + "\n" + String.join("\n", scenario.r1RequiredPhrases());
            var saved = new LinkedHashMap<String, com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint>();
            var previous = new java.util.concurrent.atomic.AtomicReference<com.taxonomy.dto.RelationSearchReport>();
            var schemas = new TreeSet<String>();
            var schemaMismatches = new TreeSet<String>();
            var derivedEvidence = new HashSet<String>();
            var journal = new com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Store() {
                public com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint prepare(
                        com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question) {
                    var checkpoint = saved.get(question.key());
                    return checkpoint == null || "READY".equals(checkpoint.state())
                            ? new com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint(question, "ATTEMPT", null) : checkpoint;
                }
                public void finish(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question,
                                   String state, com.taxonomy.dto.LlmCallDetail detail) {
                    saved.put(question.key(), new com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint(question, state, detail));
                }
                public void checkActive() { }
                public com.taxonomy.dto.RelationSearchReport previousRelations() { return previous.get(); }
                public boolean supportsDerivedRelationEvidence() { return structured; }
                public boolean hasRelationEvidence(AnalysisCheckpointSession.Question question) {
                    var checkpoint = saved.get(question.key());
                    return checkpoint != null && "SUCCESS".equals(checkpoint.state());
                }
                public boolean adoptRelationEvidence(AnalysisCheckpointSession.Question parent,
                        AnalysisCheckpointSession.Question child, String parentDigest, LlmCallDetail detail) {
                    var accepted = saved.get(parent.key());
                    assertThat(accepted.state()).isEqualTo("SUCCESS");
                    assertThat(AnalysisCheckpointSession.digest(accepted.detail().getRawResponse())).isEqualTo(parentDigest);
                    assertThat(RelationSearchProtocol.matchesDerivedWrapper(parent.prompt(), child.prompt(),
                            accepted.detail().getRawResponse(), detail.getRawResponse(), detail.getError())).isTrue();
                    var derived = AnalysisCheckpointSession.copy(detail);
                    derived.setDerivedRelationEvidence(new LlmCallDetail.DerivedRelationEvidence(parent.key(), parentDigest));
                    saved.putIfAbsent(child.key(), new AnalysisCheckpointSession.Checkpoint(child, "SUCCESS", derived, false));
                    derivedEvidence.add(child.key());
                    return true;
                }
            };
            int calls = 0;
            for (int pass = 0; pass < 16; pass++) {
                var actualCalls = new java.util.concurrent.atomic.AtomicInteger();
                try (var session = new com.taxonomy.analysis.recovery.AnalysisCheckpointSession(journal)) {
                    previous.set(new com.taxonomy.analysis.relations.RequirementRelationSearch(catalogue,
                            new com.taxonomy.relations.service.RelationCompatibilityMatrix(), prompt -> {
                        actualCalls.incrementAndGet();
                        String reply = book.reply(prompt);
                        if (structured) {
                            assertThat(prompt).startsWith("Relation ownership v2\n");
                            var completion = RelationSearchProtocol.completionOptions(prompt, 4096);
                            schemas.add(completion.schemaName());
                            if (!matchesSchema(JSON.valueToTree(completion.schema()), JSON.readTree(reply)))
                                schemaMismatches.add(completion.schemaName());
                        }
                        return reply;
                    }, () -> { }).search(text, iteration.declaredScores(), options));
                }
                assertThat(previous.get().totalCalls()).isEqualTo(actualCalls.get()).isLessThanOrEqualTo(24);
                calls += actualCalls.get();
                if (previous.get().isSearchExhausted()) break;
                assertThat(actualCalls.get()).as("continuation must make progress").isPositive();
                assertThat(previous.get().result().unfinished()).allSatisfy(unfinished ->
                        assertThat(unfinished.reason()).isIn("CALL_BUDGET", "SOURCE_LIMIT"));
            }
            var report = previous.get();
            assertThat(report.isSearchExhausted()).as("%s: %s calls, warnings %s, stop %s, unfinished %s", iteration.name(),
                    calls, report.warnings(), report.stopReason(), report.result().unfinished()).isTrue();
            var edges = report.result().edges().stream()
                    .map(e -> e.sourceId() + " " + e.type() + " " + e.targetId()).toList();
            for (var relation : iteration.relations())
                assertThat(edges).contains(relation.source() + " " + relation.type() + " " + relation.target());
            if (structured) {
                assertThat(schemaMismatches).as("Replay replies outside their requested strict schemas for %s", iteration.name()).isEmpty();
                assertThat(schemas).containsExactlyInAnyOrder("relation_sources_v2", "relation_navigate_v2",
                        "relation_verify_v2", "relation_navigate_root_wrapper_v1");
                assertThat(derivedEvidence).as("Retained wrapper decisions for %s", iteration.name()).isNotEmpty();
            }
        }
    }

    /** The schema subset emitted by the actual relation completion options for this authored corpus. */
    private static boolean matchesSchema(JsonNode schema, JsonNode value) {
        if (schema.has("anyOf")) return schema.path("anyOf").valueStream().anyMatch(variant -> matchesSchema(variant, value));
        if (schema.has("enum") && schema.path("enum").valueStream().noneMatch(value::equals)) return false;
        return switch (schema.path("type").asString()) {
            case "object" -> value.isObject() && !schema.path("additionalProperties").asBoolean(true)
                    && value.propertyNames().equals(new HashSet<>(schema.path("required").valueStream().map(JsonNode::asString).toList()))
                    && value.properties().stream().allMatch(field -> matchesSchema(schema.path("properties").path(field.getKey()), field.getValue()));
            case "array" -> value.isArray() && value.size() >= schema.path("minItems").asInt(0)
                    && value.size() <= schema.path("maxItems").asInt(Integer.MAX_VALUE)
                    && value.valueStream().allMatch(item -> matchesSchema(schema.path("items"), item));
            case "string" -> value.isString() && value.asString().codePointCount(0, value.asString().length()) >= schema.path("minLength").asInt(0)
                    && value.asString().codePointCount(0, value.asString().length()) <= schema.path("maxLength").asInt(Integer.MAX_VALUE);
            case "null" -> value.isNull();
            default -> false;
        };
    }

    private static com.taxonomy.dto.RelationSearchModel.Node scalar(TaxonomyNode node) {
        return scalar(node, false);
    }

    private static com.taxonomy.dto.RelationSearchModel.Node scalar(TaxonomyNode node, boolean structuralWrappers) {
        // The imported catalogue wires CR-1000 below virtual CR; the sole
        // umbrella is navigation-only in the current relation catalogue.
        boolean wrapper = structuralWrappers && node.getTaxonomyRoot().equals(node.getParentCode())
                && CHILDREN.getOrDefault(node.getTaxonomyRoot(), List.of()).equals(List.of(node.getCode()))
                && CHILDREN.containsKey(node.getCode());
        return new com.taxonomy.dto.RelationSearchModel.Node(node.getCode(), node.getTaxonomyRoot(), node.getNameEn(),
                node.getDescriptionEn(), wrapper || node.getParentCode() == null || node.getParentCode().isBlank());
    }
}
