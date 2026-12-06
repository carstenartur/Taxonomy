package com.taxonomy.acceptance;

import static com.taxonomy.acceptance.ScenarioProcurementQaTest.value;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import tools.jackson.databind.JsonNode;

/**
 * Checks the physical text and click targets in the delivered PDF, independently of its rendering
 * code.
 */
final class ProcurementPdfChecks {
  private static final DateTimeFormatter MINUTE =
      DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm 'UTC'").withZone(ZoneOffset.UTC);
  private static final Map<String, String> LABEL =
      Map.of("CONSUMES", "nutzt als Eingabe", "PRODUCES", "erzeugt");
  private static final Map<String, Set<Integer>> PASSAGES =
      Map.of(
          "BP-1101",
          Set.of(3),
          "BP-1964",
          Set.of(1, 4),
          "IP-1158",
          Set.of(3),
          "IP-2070",
          Set.of(3));
  private static final Map<Integer, String> START =
      Map.of(1, "Die Beschaffungsstelle", 3, "Es begründet", 4, "Erst die");

  private ProcurementPdfChecks() {}

  static void verify(byte[] bytes, JsonNode expected, String requirement) throws Exception {
    try (var pdf = Loader.loadPDF(bytes)) {
      var info = pdf.getDocumentInformation();
      assertThat(info.getCreator()).isNotBlank();
      assertThat(info.getTitle()).isNotBlank();
      assertThat(info.getAuthor()).isEqualTo(value(expected, "exportAccount"));
      assertThat(info.getCOSObject().getString("CreationDate")).matches("D:\\d{14}(?:Z|\\+00'00')");
      assertThat(pdf.getDocumentCatalog().getLanguage()).startsWith("de");
      var pages = readVisiblePages(pdf, requirement);
      String full = String.join(" ", pages.stream().map(p -> p.text).toList());
      assertThat(full)
          .contains(
              "Architektur",
              value(expected, "exportAccount"),
              value(expected, "storedBy"),
              value(expected, "projectKey"),
              value(expected, "requirementKey"),
              value(expected, "snapshotId"),
              "assistant-source-fragments",
              "Taxonomy",
              "Teilergebnis",
              MINUTE.format(Instant.parse(value(expected, "analysisStoredAt"))));
      var reg = expected.get("requirementEvidence");
      assertThat(full)
          .contains(
              reg.get("withEvidence").asInt() + " von " + reg.get("nonblankPassages").asInt(),
              "Im Entwurf offen " + value(reg, "openClause"))
          .doesNotContain(
              "Prüfhinweise (Fortsetzung) Dokumentherkunft",
              "Requirement-scoped contribution proposals",
              "SOURCE_ONLY:",
              "SOURCE_LIMIT",
              "RELATION_SEARCH_PARTIAL:",
              "Proposed, separately checked against requirement",
              "LLM_SUPPORTED",
              "OUTGOING",
              "VERIFIED",
              " | Conditions:",
              "Target contribution:",
              "Source contribution:",
              "Conditions: /",
              "| Frage:",
              "Bedingung: | Alternativgruppe:",
              "Exportinventar -",
              "\ufffd");
      for (var e : expected.get("edges"))
        assertThat(full)
            .contains(
                e.get(0).asString()
                    + " → "
                    + e.get(2).asString()
                    + " · "
                    + LABEL.get(e.get(1).asString()));
      var elements = expected.get("elements");
      for (String code : elements.propertyNames()) {
        var e = elements.get(code);
        assertThat(full).contains(code, value(e, "titleDe"));
        if (!value(e, "source").isEmpty()) {
          var source = clean(value(e, "source"));
          assertThat(full).contains(source, value(e, "reference"));
          var before =
              ScenarioProcurementQaTest.matches(
                  "\\b((?:BP|IP)-\\d{4})\\b", full.substring(0, full.indexOf(source)));
          assertThat(before.getLast()).isEqualTo(code);
        }
      }
      verifyLinks(pdf, pages, expected);
      String output = System.getProperty("taxonomy.procurement.renderTo");
      if (output != null) {
        var dir = Files.createDirectories(Path.of(output));
        var renderer = new PDFRenderer(pdf);
        for (int i = 0; i < pages.size(); i++)
          ImageIO.write(
              renderer.renderImageWithDPI(i, 125),
              "png",
              dir.resolve("seite-%02d.png".formatted(i + 1)).toFile());
      }
    }
  }

  static void verifyRerun(
      byte[] bytes, String requirement, JsonNode expected, String snapshot, String exporter)
      throws Exception {
    try (var pdf = Loader.loadPDF(bytes)) {
      var pages = readVisiblePages(pdf, requirement);
      var info = pdf.getDocumentInformation();
      assertThat(info.getAuthor()).isEqualTo(exporter);
      assertThat(info.getSubject()).contains(snapshot);
      assertThat(info.getProducer()).contains("Taxonomy Architecture Analyzer");
      assertThat(pdf.getDocumentCatalog().getLanguage()).startsWith("de");
      assertThat(pages.getFirst().text)
          .contains("Exportkonto " + info.getAuthor(), "Anforderung PROC-001 · Version 1");
      assertThat(String.join(" ", pages.stream().map(p -> p.text).toList()))
          .contains(
              "Mit dem Zuschlag trifft die zuständige Stelle die förmliche Entscheidung", snapshot);
      verifyLinks(pdf, pages, expected);
    }
  }

  private static List<Page> readVisiblePages(PDDocument pdf, String requirement)
      throws IOException {
    var pages = new ArrayList<Page>();
    for (int i = 0; i < pdf.getNumberOfPages(); i++) {
      var page = new Page(pdf, i);
      page.checkLayout(i);
      assertThat(page.text).contains("Seite " + (i + 1) + " von " + pdf.getNumberOfPages());
      pages.add(page);
    }
    assertThat(pages.getFirst().text)
        .contains(
            clean(requirement),
            "Erstellt am "
                + MINUTE.format(pdf.getDocumentInformation().getCreationDate().toInstant()))
        .doesNotContain("…", "...");
    return pages;
  }

  private static void verifyLinks(PDDocument pdf, List<Page> pages, JsonNode expected)
      throws Exception {
    var elements = expected.get("elements");
    var outline = pdf.getDocumentCatalog().getDocumentOutline();
    assertThat(outline).isNotNull();
    int glossary = -1;
    for (var item : outline.children())
      if (item.getTitle().equals("Glossar"))
        glossary = pdf.getPages().indexOf(item.findDestinationPage(pdf));
    assertThat(glossary).as("glossary outline destination").isBetween(1, pages.size() - 1);
    var terms = new HashMap<String, String>();
    var references = new HashMap<String, Set<String>>();
    var forwards = new HashMap<String, Set<Integer>>();
    for (String code : elements.propertyNames()) {
      terms.put(value(elements.get(code), "titleDe"), code);
      references.put(code, new LinkedHashSet<>());
      forwards.put(code, new LinkedHashSet<>());
    }
    String current = null;
    for (int i = 0; i < pages.size(); i++) {
      Page source = pages.get(i);
      if (i >= glossary)
        for (String title : terms.keySet()) {
          String heading = title + " · " + terms.get(title);
          assertThat(
                  pages.subList(glossary, pages.size()).stream()
                      .filter(p -> p.text.contains(heading))
                      .count())
              .as(heading)
              .isOne();
        }
      var links = new ArrayList<PDAnnotationLink>();
      for (var annotation : pdf.getPage(i).getAnnotations()) {
        assertThat(annotation).isInstanceOf(PDAnnotationLink.class);
        links.add((PDAnnotationLink) annotation);
      }
      links.sort(Comparator.comparingDouble(l -> -l.getRectangle().getUpperRightY()));
      for (var link : links) {
        var rect = link.getRectangle();
        var action = (PDActionGoTo) link.getAction();
        var target =
            (PDPageXYZDestination)
                (action == null ? link.getDestination() : action.getDestination());
        int n = target.retrievePageNumber();
        assertThat(n).isBetween(0, pages.size() - 1);
        var dest = pages.get(n);
        assertThat(
                source.box.contains(rect.getLowerLeftX(), rect.getLowerLeftY())
                    && source.box.contains(rect.getUpperRightX(), rect.getUpperRightY()))
            .isTrue();
        assertThat(dest.box.contains(target.getLeft(), target.getTop())).isTrue();
        String title = link.getContents();
        String line = dest.targetLine(target.getLeft(), dest.box.getHeight() - target.getTop());
        if (i < glossary) {
          String code = terms.get(title);
          assertThat(code).as(title).isNotNull();
          assertThat(n).isGreaterThanOrEqualTo(glossary);
          assertThat(line).as(title).startsWith(title + " · " + code);
          forwards.get(code).add(i);
        } else {
          float linkY = source.box.getHeight() - rect.getUpperRightY();
          var above = source.glyphs.stream().filter(g -> g.getYDirAdj() < linkY).toList();
          var headings = source.join(above);
          int latest = -1;
          for (var e : terms.entrySet()) {
            int found = headings.lastIndexOf(e.getKey() + " · " + e.getValue());
            if (found > latest) {
              latest = found;
              current = e.getValue();
            }
          }
          assertThat(current).as(title).isNotNull();
          assertThat(title).endsWith(" · S. " + (n + 1));
          assertThat(source.inRect(rect)).as("actual clickable wording").isEqualTo(title);
          String label = title.substring(0, title.lastIndexOf(" · S."));
          String wanted;
          if (label.equals("Architekturübersicht")) wanted = current;
          else if (label.equals("Elementbeschreibung"))
            wanted = value(elements.get(current), "titleDe");
          else if (label.startsWith("Anforderung, Textstelle "))
            wanted = START.get(Integer.parseInt(label.substring(label.lastIndexOf(' ') + 1)));
          else {
            assertThat(label).contains(current);
            wanted = label;
          }
          assertThat(line).as("%s / %s", current, title).startsWith(wanted);
          references.get(current).add(label);
        }
      }
    }
    for (String code : elements.propertyNames()) {
      var wanted = new LinkedHashSet<>(List.of("Architekturübersicht", "Elementbeschreibung"));
      PASSAGES.get(code).forEach(n -> wanted.add("Anforderung, Textstelle " + n));
      int n = 0;
      for (var e : expected.get("edges")) {
        n++;
        String from = e.get(0).asString(), to = e.get(2).asString();
        if (code.equals(from) || code.equals(to))
          wanted.add("e" + n + " · " + from + " → " + to + " · " + LABEL.get(e.get(1).asString()));
      }
      assertThat(forwards.get(code)).hasSizeGreaterThanOrEqualTo(2);
      assertThat(references.get(code)).isEqualTo(wanted);
    }
  }

  private static String clean(String text) {
    return text.replaceAll("(?U)\\s+", " ").strip();
  }

  private static final class Page {
    final List<TextPosition> glyphs = new ArrayList<>();
    final String text;
    final PDRectangle box;

    Page(PDDocument pdf, int index) throws IOException {
      box = pdf.getPage(index).getMediaBox();
      var stripper =
          new PDFTextStripper() {
            @Override
            protected void writeString(String s, List<TextPosition> positions) throws IOException {
              glyphs.addAll(positions);
              super.writeString(s, positions);
            }
          };
      stripper.setStartPage(index + 1);
      stripper.setEndPage(index + 1);
      text = clean(stripper.getText(pdf));
    }

    void checkLayout(int index) {
      assertThat(box.getWidth()).isCloseTo(595.28f, org.assertj.core.data.Offset.offset(1f));
      assertThat(box.getHeight()).isCloseTo(841.89f, org.assertj.core.data.Offset.offset(1f));
      assertThat(glyphs).isNotEmpty();
      for (var g : glyphs) {
        assertThat(g.getXDirAdj()).isGreaterThanOrEqualTo(0f);
        assertThat(g.getXDirAdj() + g.getWidthDirAdj()).isLessThanOrEqualTo(box.getWidth());
        assertThat(g.getYDirAdj() - g.getHeightDir()).isGreaterThanOrEqualTo(0f);
        assertThat(g.getYDirAdj()).isLessThanOrEqualTo(box.getHeight());
      }
      if (index == 0) assertThat(glyphs).anyMatch(g -> g.getFontSizeInPt() >= 18);
      else {
        var body =
            glyphs.stream()
                .filter(g -> g.getYDirAdj() > 48 && g.getYDirAdj() < box.getHeight() - 48)
                .toList();
        double lastBaseline =
            body.stream().mapToDouble(TextPosition::getYDirAdj).max().orElseThrow();
        String lastLine =
            join(body.stream().filter(g -> Math.abs(g.getYDirAdj() - lastBaseline) < 1).toList());
        assertThat(lastLine)
            .as("last body line on page %d", index + 1)
            .isNotIn(
                "Beziehungen und Nachweise",
                "Abdeckung der Anforderung",
                "Architekturelemente",
                "Dokumentherkunft",
                "Glossar",
                "Prüfhinweise");
        assertThat(body.size()).isGreaterThan(160);
        assertThat(body)
            .anyMatch(g -> g.getFontSizeInPt() >= 10 && !g.getFont().getName().contains("Bold"));
        assertThat(join(body).replaceFirst("^.*?\\(Fortsetzung\\)\\s*", ""))
            .doesNotStartWith("Beleg im Anforderungstext,");
      }
    }

    String targetLine(float left, float top) {
      var region =
          glyphs.stream()
              .filter(
                  g ->
                      g.getXDirAdj() >= left - 0.5f
                          && g.getYDirAdj() > top + 11
                          && g.getYDirAdj() < top + 35)
              .toList();
      float y = (float) region.stream().mapToDouble(TextPosition::getYDirAdj).min().orElseThrow();
      var line =
          glyphs.stream()
              .filter(g -> Math.abs(g.getYDirAdj() - y) < 1)
              .sorted(Comparator.comparingDouble(TextPosition::getXDirAdj))
              .toList();
      // A destination can fall in the last glyphs of the preceding word. Compare
      // complete words starting inside the target area, as a reader would see them.
      for (int i = 0; i < line.size(); i++) {
        var g = line.get(i);
        if (g.getXDirAdj() < left || g.getUnicode().isBlank()) continue;
        if (i == 0
            || line.get(i - 1).getUnicode().isBlank()
            || g.getXDirAdj() - line.get(i - 1).getEndX() > 1.7) {
          return join(line.subList(i, line.size()));
        }
      }
      throw new AssertionError("No target word at " + left + ", " + top);
    }

    String inRect(PDRectangle r) {
      return join(
          glyphs.stream()
              .filter(
                  g ->
                      r.contains(
                          g.getXDirAdj() + g.getWidthDirAdj() / 2,
                          box.getHeight() - g.getYDirAdj() + g.getHeightDir() / 2))
              .toList());
    }

    String join(List<TextPosition> positions) {
      var s = new StringBuilder();
      TextPosition last = null;
      for (var g : positions) {
        if (last != null
            && (Math.abs(g.getYDirAdj() - last.getYDirAdj()) > 1
                || g.getXDirAdj() - last.getEndX() > 1.7)) s.append(' ');
        s.append(g.getUnicode());
        last = g;
      }
      return clean(s.toString());
    }
  }
}
