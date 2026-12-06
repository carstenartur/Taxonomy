package com.taxonomy.acceptance;

import static com.taxonomy.acceptance.ScenarioExportQa.unzip;
import static com.taxonomy.acceptance.ScenarioProcurementQaTest.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.structurizr.dsl.StructurizrDslParser;
import java.nio.charset.StandardCharsets;
import java.util.*;
import tools.jackson.databind.JsonNode;

/** Read each model using its own exchange representation, independently of the renderers. */
record ProcurementModelChecks(ScenarioProcurementQaTest sample) {
  void verify() throws Exception {
    archimate("modell.archimate.xml");
    archimate("archi/returned.xml");
    visio();
    sparx();
    diagrams();
    var parser = new StructurizrDslParser();
    parser.parse(sample.text("modell.dsl"));
    var model = parser.getWorkspace().getModel();
    assertThat(model.getElements())
        .extracting(e -> e.getProperties().get("taxonomy.id"))
        .containsExactlyInAnyOrderElementsOf(sample.codes);
    model
        .getElements()
        .forEach(
            e ->
                properties(
                    e.getProperties().get("taxonomy.id"), e.getProperties(), "taxonomy.catalogue"));
    sample.assertEdges(
        model.getRelationships().stream()
            .map(
                r ->
                    List.of(
                        r.getSource().getProperties().get("taxonomy.id"),
                        r.getDescription(),
                        r.getDestination().getProperties().get("taxonomy.id")))
            .toList());
  }

  private void archimate(String file) {
    var root = xml(sample.files.get(file));
    Map<String, String> defs = new HashMap<>(), ids = new HashMap<>();
    root.select("propertyDefinition")
        .forEach(d -> defs.put(d.attr("identifier"), d.selectFirst("name").text()));
    for (var n : root.select("elements > element")) {
      var props = new HashMap<String, String>();
      n.select("properties > property")
          .forEach(
              p ->
                  props.put(
                      defs.get(p.attr("propertyDefinitionRef")),
                      p.selectFirst("value").wholeText()));
      String code = props.get("taxonomy.id");
      ids.put(n.attr("identifier"), code);
      properties(code, props, "taxonomy.catalogue");
      assertThat(props.get("taxonomy.catalogueUuid"))
          .isEqualTo(value(sample.elements.get(code), "uuid"));
    }
    assertThat(ids.values()).containsExactlyInAnyOrderElementsOf(sample.codes);
    var edges = new ArrayList<List<String>>();
    for (var r : root.select("relationships > relationship")) {
      var type = r.selectFirst("name").text();
      assertThat(r.attr("accessType"))
          .isEqualTo(Map.of("CONSUMES", "Read", "PRODUCES", "Write").get(type));
      edges.add(List.of(ids.get(r.attr("source")), type, ids.get(r.attr("target"))));
    }
    sample.assertEdges(edges);
    var view =
        root.select("view").stream()
            .filter(v -> v.attr("identifier").endsWith("6c617965726564"))
            .findFirst()
            .orElseThrow();
    assertThat(view.select("> node")).hasSize(sample.codes.size());
    assertThat(view.select("> connection")).hasSize(edges.size());
  }

  private void visio() throws Exception {
    var page = xml(unzip(sample.files.get("modell.vsdx")).get("visio/pages/page1.xml"));
    Map<String, String> nodes = new HashMap<>();
    Map<String, Map<String, String>> connectors = new HashMap<>();
    for (var shape : page.select("Shape")) {
      var fields = new HashMap<String, String>();
      for (var r : shape.select("> Section[N=Property] > Row")) {
        String name =
            new String(HexFormat.of().parseHex(r.attr("N").substring(1)), StandardCharsets.UTF_8);
        fields.put(name, r.selectFirst("Cell[N=Value]").attr("V"));
      }
      String code = fields.get("taxonomy.id");
      if (code != null && sample.codes.contains(code)) {
        nodes.put(shape.attr("ID"), code);
        properties(code, fields, "taxonomy.catalogue");
      } else if (fields.containsKey("taxonomy.sourceId")) connectors.put(shape.attr("ID"), fields);
    }
    assertThat(nodes.values()).containsExactlyInAnyOrderElementsOf(sample.codes);
    var edges = new ArrayList<List<String>>();
    connectors.forEach(
        (id, fields) -> {
          var endpoints = new HashMap<String, String>();
          page.select("Connect").stream()
              .filter(c -> id.equals(c.attr("FromSheet")))
              .forEach(c -> endpoints.put(c.attr("FromCell"), nodes.get(c.attr("ToSheet"))));
          assertThat(endpoints)
              .isEqualTo(
                  Map.of(
                      "BeginX",
                      fields.get("taxonomy.sourceId"),
                      "EndX",
                      fields.get("taxonomy.targetId")));
          edges.add(
              List.of(endpoints.get("BeginX"), fields.get("taxonomy.type"), endpoints.get("EndX")));
        });
    sample.assertEdges(edges);
  }

  private void sparx() throws Exception {
    var bundle = unzip(sample.files.get("modell.sparx.zip"));
    var manifest = JSON.readTree(bundle.get("manifest.json"));
    var xmi = xml(bundle.get("architecture.xmi"));
    var found = new ArrayList<String>();
    for (var tags : xmi.select("elements > element > tags")) {
      Map<String, String> props = new HashMap<>();
      for (var tag : tags.children()) props.put(tag.attr("name"), tag.attr("value"));
      var code = props.get("taxonomy.sourceId");
      if (code != null && sample.codes.contains(code)) {
        properties(code, props, "taxonomy.catalogue");
        found.add(code);
      }
    }
    assertThat(found).containsExactlyInAnyOrderElementsOf(sample.codes);
    var records = manifest.get("elements").valueStream().toList();
    assertThat(records)
        .extracting(n -> value(n, "sourceId"))
        .containsExactlyInAnyOrderElementsOf(sample.codes);
    for (var n : records) {
      var p = new HashMap<String, String>();
      n.get("attributes").properties().forEach(e -> p.put(e.getKey(), e.getValue().asString()));
      properties(value(n, "sourceId"), p, "tag:taxonomy.catalogue");
    }
    sample.assertEdges(
        manifest
            .get("relations")
            .valueStream()
            .map(r -> List.of(value(r, "source"), value(r, "sourceType"), value(r, "target")))
            .toList());
  }

  private void diagrams() {
    var svg = xml(sample.files.get("modell.svg"));
    var nodes = svg.select("[data-evidence-kind=node]");
    assertThat(new LinkedHashSet<>(nodes.eachAttr("data-evidence-id")))
        .containsExactlyInAnyOrderElementsOf(sample.codes);
    for (var group : nodes) {
      String code = group.attr("data-evidence-id");
      for (var key : ORIGIN)
        assertThat(group.text().replaceAll("\\s+", ""))
            .contains(value(sample.elements.get(code), key).replaceAll("\\s+", ""));
    }
    var terms = new LinkedHashSet<String>();
    var origins = new HashMap<String, JsonNode>();
    var edges = new ArrayList<List<String>>();
    for (var s : sample.text("modell.mmd").lines().map(String::strip).toList()) {
      if (!s.startsWith("%% ") || !s.contains(" {")) continue;
      var entry = JSON.readTree(s.substring(s.indexOf('{')));
      if (s.startsWith("%% glossary ")) {
        String code = value(entry, "element");
        assertThat(terms.add(code)).as(code).isTrue();
        sample.verifyTerm(code, entry.get("term"));
      } else if (s.startsWith("%% catalogue "))
        origins.put(value(entry, "element"), entry.get("origin"));
      else if (s.startsWith("%% relationship "))
        edges.add(
            List.of(
                value(entry, "sourceId"), value(entry, "relationType"), value(entry, "targetId")));
    }
    assertThat(terms).containsExactlyInAnyOrderElementsOf(sample.codes);
    for (String code : sample.codes) {
      var origin = origins.getOrDefault(code, JSON.createObjectNode());
      sample.verifyOrigin(code, ORIGIN.stream().map(k -> value(origin, k)).toList());
    }
    sample.assertEdges(edges);
  }

  private void properties(String code, Map<String, String> values, String prefix) {
    assertThat(sample.codes).contains(code);
    sample.verifyOrigin(
        code,
        ORIGIN.stream()
            .map(
                k ->
                    values.getOrDefault(
                        prefix + Character.toUpperCase(k.charAt(0)) + k.substring(1), ""))
            .toList());
  }
}
