package com.taxonomy.acceptance;

import static com.taxonomy.acceptance.ScenarioExportQa.sha256;
import static com.taxonomy.acceptance.ScenarioExportQa.unzip;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Independently open the published bytes. The oracle is the retained original, not the exporter.
 */
class ScenarioProcurementQaTest {
  static final Path ROOT = repositoryRoot();
  static final Path FIXTURE =
      ROOT.resolve("docs/testing/fragment-reuse/source-pilots/export-formats");
  static final ObjectMapper JSON = new ObjectMapper();
  static final List<String> ORIGIN = List.of("source", "reference", "edition");
  final JsonNode expected = JSON.readTree(FIXTURE.resolve("expected.json").toFile());
  final JsonNode elements = expected.get("elements");
  final Set<String> codes = Set.copyOf(elements.propertyNames());
  final Map<String, byte[]> files =
      unzip(
          Files.readAllBytes(
              Path.of(
                  System.getProperty(
                      "taxonomy.procurement.archive",
                      FIXTURE.resolve("exportbeispiele.zip").toString()))));

  ScenarioProcurementQaTest() throws Exception {}

  private static Path repositoryRoot() {
    var start = Path.of("").toAbsolutePath();
    for (var dir = start; dir != null; dir = dir.getParent())
      if (Files.isRegularFile(dir.resolve("docs/testing/reference-architecture-cases.json")))
        return dir;
    throw new IllegalStateException("Repository not found from " + start);
  }

  @Test
  void publishedDownloadsAndPdfMatchOriginalEvidence() throws Exception {
    JsonNode digests = JSON.readTree(FIXTURE.resolve("pruefung.json").toFile()).get("files");
    assertThat(files.keySet()).containsExactlyInAnyOrderElementsOf(digests.propertyNames());
    files.forEach(
        (name, bytes) ->
            assertThat(sha256(bytes)).as(name).isEqualTo(digests.get(name).asString()));
    byte[] direct =
        Files.readAllBytes(
            Path.of(
                System.getProperty(
                    "taxonomy.procurement.pdf", FIXTURE.resolve("architektur.pdf").toString())));
    assertThat(direct).isEqualTo(files.get("modell.pdf"));
    ProcurementPdfChecks.verify(
        direct,
        expected,
        Files.readString(FIXTURE.resolve(expected.get("requirementFile").asString())));
  }

  @Test
  void nativeRerunRetainsFullOriginalAndLinksToTheDisplayedPassages() throws Exception {
    String requirement =
        Files.readString(FIXTURE.resolve(expected.get("requirementFile").asString()));
    ProcurementPdfChecks.verifyRerun(
        Files.readAllBytes(FIXTURE.resolveSibling("PROC-001-neulauf.pdf")),
        requirement,
        expected,
        "ef5213eb-26bd-490c-b0c0-a0840d9a042c",
        "admin");
    var reviewed = expected.deepCopy();
    ((tools.jackson.databind.node.ObjectNode) reviewed.get("elements")).remove("IP-2070");
    ProcurementPdfChecks.verifyRerun(
        Files.readAllBytes(FIXTURE.resolveSibling("PROC-001-fachpruefung.pdf")),
        requirement,
        reviewed,
        "70c62324-493b-42be-94ee-672242ab39a9",
        "qa-export");
  }

  @Test
  void aLinkToTheWrongSentenceOnTheRightPageFailsTheReaderCheck() throws Exception {
    byte[] damaged;
    try (var pdf = org.apache.pdfbox.Loader.loadPDF(files.get("modell.pdf"));
        var buffer = new java.io.ByteArrayOutputStream()) {
      var link =
          pdf.getPage(6).getAnnotations().stream()
              .filter(a -> "Anforderung, Textstelle 3 · S. 1".equals(a.getContents()))
              .map(org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink.class::cast)
              .findFirst()
              .orElseThrow();
      var target =
          (org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination
                  .PDPageXYZDestination)
              ((org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo) link.getAction())
                  .getDestination();
      target.setLeft(48);
      pdf.save(buffer);
      damaged = buffer.toByteArray();
    }
    String requirement =
        Files.readString(FIXTURE.resolve(expected.get("requirementFile").asString()));
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> ProcurementPdfChecks.verify(damaged, expected, requirement))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("Es begründet");
  }

  @Test
  void nativeModelsRetainOriginalPropertiesAndDirections() throws Exception {
    new ProcurementModelChecks(this).verify();
  }

  @Test
  void reportTermsAndBookmarksResolveBothWays() throws Exception {
    JsonNode arch = JSON.readTree(files.get("entscheidung.json")).get("architecture");
    JsonNode glossary = arch.get("catalogueGlossary");
    assertThat(glossary.propertyNames()).containsExactlyInAnyOrderElementsOf(codes);
    var edges = new LinkedHashMap<String, JsonNode>();
    for (var e : arch.at("/diagram/edges")) edges.put(e.get("id").asString(), e);
    assertEdges(
        edges.values().stream()
            .map(e -> List.of(value(e, "sourceId"), value(e, "relationType"), value(e, "targetId")))
            .toList());
    var spans = new LinkedHashMap<String, JsonNode>();
    for (var p : arch.at("/requirementEvidence/passages")) spans.put(value(p, "id"), p.get("span"));
    for (var node : arch.at("/diagram/nodes")) {
      String code = value(node, "id");
      verifyTerm(code, node.get("catalogueTerm"));
      verifyOrigin(code, ORIGIN.stream().map(k -> value(node.path("catalogueOrigin"), k)).toList());
      assertThat(strings(glossary.get(code).get("relationshipIds")))
          .containsExactlyInAnyOrderElementsOf(
              edges.entrySet().stream()
                  .filter(
                      e ->
                          List.of(value(e.getValue(), "sourceId"), value(e.getValue(), "targetId"))
                              .contains(code))
                  .map(Map.Entry::getKey)
                  .toList());
      var witnesses =
          strings(glossary.get(code).get("passageIds")).stream().map(spans::get).toList();
      for (var span : witnesses)
        assertThat(
                arch.get("requirement")
                    .asString()
                    .substring(span.get("start").asInt(), span.get("end").asInt()))
            .isEqualTo(value(span, "exactText"));
      if ("IP-1158".equals(code))
        assertThat(witnesses).anyMatch(p -> value(p, "exactText").contains("Bewertungsbericht"));
    }
    for (var base : List.of("entscheidung", "architektur")) {
      var word = unzip(files.get(base + ".docx"));
      var xml = xml(word.get("word/document.xml"));
      verifyLinks(
          xml.getElementsByTag("w:hyperlink").eachAttr("w:anchor"),
          xml.getElementsByTag("w:bookmarkStart").eachAttr("w:name"));
      var html = Jsoup.parse(text(base + ".html"));
      verifyLinks(
          html.select("a[href^=#gl_]").eachAttr("href").stream().map(u -> u.substring(1)).toList(),
          html.select("[id]").eachAttr("id"));
      var rows =
          xml.getElementsByTag("w:tr").stream()
              .map(
                  row ->
                      row.getElementsByTag("w:tc").stream()
                          .map(cell -> String.join("", cell.getElementsByTag("w:t").eachText()))
                          .toList())
              .toList();
      verifyInventory(rows);
      verifyInventory(
          html.select("tr").stream().map(row -> row.select("td,th").eachText()).toList());
      assertEdges(
          rows.stream()
              .filter(r -> r.size() == 6 && codes.contains(r.get(1)) && codes.contains(r.get(2)))
              .map(r -> List.of(r.get(1), r.get(3), r.get(2)))
              .toList());
      if (base.equals("entscheidung")) {
        var figure =
            html.select("img").stream()
                .filter(img -> codes.stream().allMatch(img.attr("alt")::contains))
                .findFirst()
                .orElseThrow();
        var embedded = Base64.getDecoder().decode(figure.attr("src").split(",", 2)[1]);
        assertThat(unzip(files.get("architektur.docx")).entrySet())
            .anyMatch(
                e -> e.getKey().startsWith("word/media/") && Arrays.equals(embedded, e.getValue()));
      }
    }
    var markdown = text("architektur.md");
    verifyLinks(
        matches("\\]\\(#(gl_(?:term|use)_\\d+)\\)", markdown),
        matches("<a id=\"([^\"]+)\"></a>", markdown));
  }

  @Test
  void tabularDownloadsKeepExactRowsAndPhysicalCellLinks() throws Exception {
    for (String base : List.of("entscheidung", "modell")) {
      try (var csv =
          CSVFormat.DEFAULT
              .builder()
              .setHeader()
              .setSkipHeaderRecord(true)
              .get()
              .parse(new java.io.StringReader(text(base + ".csv").replaceFirst("^\ufeff", "")))) {
        verifyRows(csv.stream().map(org.apache.commons.csv.CSVRecord::toMap).toList());
      }
      try (var book = new XSSFWorkbook(new ByteArrayInputStream(files.get(base + ".xlsx")))) {
        assertThat(
                java.util.stream.IntStream.range(0, book.getNumberOfSheets())
                    .mapToObj(book::getSheetName)
                    .toList())
            .containsExactlyElementsOf(
                base.equals("modell")
                    ? List.of("Elemente", "Beziehungen", "Glossar")
                    : List.of("Requirement trace", "Glossar"));
        var records = new ArrayList<Map<String, String>>();
        int links = 0;
        for (var sheet : book) {
          if (base.equals("modell")) {
            assertThat(book.getSheet(sheet.getSheetName()).getCTWorksheet().isSetAutoFilter())
                .isTrue();
            assertThat(sheet.getPaneInformation().isFreezePane()).isTrue();
          }
          for (var row : sheet) {
            Map<String, String> record = new LinkedHashMap<>();
            for (var cell : row) {
              record.put(
                  sheet.getRow(0).getCell(cell.getColumnIndex()).toString(), cell.toString());
              if (cell.getHyperlink() != null) {
                var address = new CellReference(cell.getHyperlink().getAddress());
                assertThat(
                        book.getSheet(address.getSheetName())
                            .getRow(address.getRow())
                            .getCell(address.getCol())
                            .toString())
                    .isNotBlank();
                links++;
              }
            }
            if (row.getRowNum() > 0) records.add(record);
          }
        }
        assertThat(links).isEqualTo(30);
        verifyRows(records);
      }
    }
  }

  void verifyRows(List<Map<String, String>> records) {
    var nodes =
        records.stream().filter(r -> "architecture_element".equals(r.get("row_kind"))).toList();
    assertThat(nodes).extracting(r -> r.get("id")).containsExactlyInAnyOrderElementsOf(codes);
    for (var row : nodes) {
      String code = row.get("id");
      verifyOrigin(code, ORIGIN.stream().map(k -> row.getOrDefault("catalogue_" + k, "")).toList());
      for (String lang : List.of("En", "De"))
        verifyDescription(
            code, lang, row.get("catalogue_description_" + lang.toLowerCase(Locale.ROOT)));
      assertThat(row.get("catalogue_uuid")).isEqualTo(value(elements.get(code), "uuid"));
      assertThat(row.get("snapshot_id")).isEqualTo(value(expected, "snapshotId"));
    }
    assertThat(records)
        .anyMatch(
            r ->
                "glossary_use".equals(r.get("row_kind"))
                    && "IP-1158".equals(r.get("id"))
                    && "glossary_passage".equals(r.get("related_kind")));
    assertEdges(
        records.stream()
            .filter(r -> "architecture_relation".equals(r.get("row_kind")))
            .map(r -> List.of(r.get("catalogue_from"), r.get("relation"), r.get("catalogue_to")))
            .toList());
  }

  void verifyInventory(List<List<String>> rows) {
    for (String code : codes) {
      JsonNode node = elements.get(code);
      assertThat(rows)
          .anyMatch(
              r ->
                  r.contains(code)
                      && (r.contains(value(node, "title")) || r.contains(value(node, "titleDe"))));
      if (!value(node, "source").isBlank())
        assertThat(rows)
            .contains(
                List.of(
                    code, value(node, "source"), value(node, "reference"), value(node, "edition")));
    }
  }

  void verifyOrigin(String code, List<String> actual) {
    assertThat(actual)
        .as("original source, reference and edition for %s", code)
        .containsExactlyElementsOf(ORIGIN.stream().map(k -> value(elements.get(code), k)).toList());
  }

  void verifyDescription(String code, String lang, String text) {
    assertThat(sha256(text.getBytes(StandardCharsets.UTF_8)))
        .as("%s description %s", code, lang)
        .isEqualTo(value(elements.get(code), "description" + lang + "Sha256"));
  }

  void verifyTerm(String code, JsonNode term) {
    for (String lang : List.of("En", "De"))
      verifyDescription(code, lang, value(term, "description" + lang));
  }

  void assertEdges(List<List<String>> actual) {
    assertThat(actual)
        .containsExactlyInAnyOrderElementsOf(
            expected.get("edges").valueStream().map(ScenarioProcurementQaTest::strings).toList());
  }

  static List<String> strings(JsonNode array) {
    return array.valueStream().map(JsonNode::asString).toList();
  }

  static List<String> matches(String pattern, String text) {
    return Pattern.compile(pattern).matcher(text).results().map(m -> m.group(1)).toList();
  }

  static String value(JsonNode node, String key) {
    return node.path(key).asString("");
  }

  static Element xml(byte[] bytes) {
    return Jsoup.parse(new String(bytes, StandardCharsets.UTF_8), "", Parser.xmlParser());
  }

  String text(String name) {
    return new String(files.get(name), StandardCharsets.UTF_8);
  }

  private static void verifyLinks(List<String> links, List<String> destinations) {
    for (String prefix : List.of("gl_term_", "gl_use_")) {
      var selected = links.stream().filter(s -> s.startsWith(prefix)).toList();
      assertThat(selected).as(prefix).hasSize(13);
      for (String id : selected) assertThat(Collections.frequency(destinations, id)).as(id).isOne();
    }
  }
}
