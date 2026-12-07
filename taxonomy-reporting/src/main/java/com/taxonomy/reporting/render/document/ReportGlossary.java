package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.ArchitectureReport;
import com.taxonomy.dto.CatalogueElementOrigin;
import com.taxonomy.dto.CatalogueTerm;
import com.taxonomy.dto.GlossaryPassages;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHyperlink;
import org.springframework.web.util.HtmlUtils;

import java.text.Collator;
import java.util.*;

/** Glossary references are registered by the renderer when the corresponding passage is actually written. */
public final class ReportGlossary {
    private record Reference(String anchor, String label) {}
    private record Entry(String code, String title, CatalogueTerm term, CatalogueElementOrigin origin,
                         String anchor, List<Reference> uses) {}

    private final DecisionReportLabels labels;
    private final Map<String, Entry> terms = new LinkedHashMap<>();
    private final Map<Integer, List<Entry>> passages = new TreeMap<>();
    private final Map<String, XWPFParagraph> wordTargets = new LinkedHashMap<>();
    private final List<CTHyperlink> wordLinks = new ArrayList<>();
    private int nextUse;

    private ReportGlossary(DecisionReportLabels labels) { this.labels = labels; }

    public static ReportGlossary from(ArchitectureReportDocument report, DecisionReportLabels labels) {
        var glossary = new ReportGlossary(labels);
        if (report != null && report.diagram() != null) {
            report.diagram().nodes().forEach(n -> glossary.add(n.id(), n.label(), n.catalogueTerm(), n.catalogueOrigin()));
        }
        return glossary;
    }

    static ReportGlossary from(ArchitectureReport report, DecisionReportLabels labels) {
        var glossary = new ReportGlossary(labels);
        if (report.getArchitectureView() != null) report.getArchitectureView().getIncludedElements()
                .forEach(n -> glossary.add(n.getNodeCode(), n.displayTitle(labels.german()), n.getCatalogueTerm(), n.getCatalogueOrigin()));
        return glossary;
    }

    private void add(String code, String label, CatalogueTerm term, CatalogueElementOrigin origin) {
        if (code == null || code.isBlank() || term == null || !term.hasExplanation(labels.german())) return;
        String title = term.name(labels.german());
        if (title == null || title.isBlank()) title = label == null || label.isBlank() ? code : label;
        terms.putIfAbsent(code, new Entry(code, title, term, origin, "gl_term_" + terms.size(), new ArrayList<>()));
    }

    public void selectPassages(RequirementEvidenceRegister register, String original) {
        if (terms.isEmpty()) return;
        var byCode = GlossaryPassages.forText(register, original);
        terms.values().forEach(term -> byCode.getOrDefault(term.code(), List.of())
                .forEach(i -> passages.computeIfAbsent(i, k -> new ArrayList<>()).add(term)));
        passages.values().forEach(entries -> entries.sort(Comparator.comparing(Entry::code)));
    }

    public String title() { return labels.german() ? "Glossar" : "Glossary"; }
    boolean contains(String code) { return terms.containsKey(code); }
    public boolean hasEntries() { return !terms.isEmpty(); }
    public String elementCaption() { return labels.german() ? "Elementbeschreibung" : "Element description"; }
    public String relationCaption(String source, String target, String type) {
        return (labels.german() ? "Beziehung " : "Relationship ") + source + " → " + target + " · " + com.taxonomy.export.DiagramPresentation.relationshipLabel(type, labels.german());
    }

    private List<Entry> sorted() {
        var order = Collator.getInstance(labels.german() ? Locale.GERMAN : Locale.ENGLISH);
        return terms.values().stream().filter(e -> !e.uses().isEmpty())
                .sorted(Comparator.comparing(Entry::title, order).thenComparing(Entry::code)).toList();
    }

    private Reference use(Entry term, String label) {
        var ref = new Reference("gl_use_" + nextUse++, label);
        term.uses().add(ref);
        return ref;
    }

    private Map<String, String> details(Entry entry) {
        var result = new LinkedHashMap<String, String>();
        if (entry.term() != null) {
            String description = entry.term().description(labels.german());
            if (description != null && !description.isBlank())
                result.put(labels.german() ? "Katalogbeschreibung" : "Catalogue description", description);
            var aliases = entry.term().aliases(labels.german());
            if (!aliases.isEmpty()) result.put(labels.german() ? "Suchbegriffe" : "Search terms", String.join(" · ", aliases));
        }
        if (entry.origin() != null) {
            if (entry.origin().source() != null) result.put(labels.catalogueSource(), entry.origin().source());
            if (entry.origin().reference() != null) result.put(labels.catalogueReference(), entry.origin().reference());
        }
        return result;
    }

    void wordCell(WordDocumentWriter writer, XWPFTable table, int row, int column, String code, String caption) {
        Entry entry = terms.get(code);
        if (entry == null) return;
        var paragraph = table.getRow(row).getCell(column).getParagraphs().getFirst();
        var ref = use(entry, caption);
        wordTargets.put(ref.anchor(), paragraph);
        while (!paragraph.getRuns().isEmpty()) paragraph.removeRun(0);
        wordLink(writer, paragraph, entry.anchor(), code);
    }

    void wordPassage(WordDocumentWriter writer, XWPFParagraph paragraph, int index) {
        for (var term : passages.getOrDefault(index, List.of())) {
            var ref = use(term, "Passage " + (index + 1));
            wordTargets.put(ref.anchor(), paragraph);
            paragraph.createRun().setText(" · ");
            wordLink(writer, paragraph, term.anchor(), term.code());
        }
    }

    private void wordLink(WordDocumentWriter writer, XWPFParagraph paragraph, String anchor, String text) {
        writer.appendLink(paragraph, anchor, text, 10);
        wordLinks.add(paragraph.getCTP().getHyperlinkList().getLast());
    }

    public void writeWord(WordDocumentWriter writer) {
        var entries = sorted();
        if (entries.isEmpty()) return;
        // Continue the report without forcing a mostly empty page before the glossary.
        writer.heading(title(), 1, null);
        for (Entry entry : entries) {
            var title = writer.paragraph(entry.title() + " · " + entry.code());
            title.setSpacingBefore(80);
            title.setSpacingAfter(40);
            title.setKeepNext(true);
            title.getRuns().forEach(run -> { run.setBold(true); run.setFontSize(12); });
            wordTargets.put(entry.anchor(), title);
            var fields = details(entry);
            fields.forEach((label, value) -> {
                var field = writer.paragraph("");
                // Keep the entry heading with its first field, but allow long entries to flow.
                field.setKeepNext(false);
                field.setSpacingAfter(40);
                var key = field.createRun();
                key.setBold(true);
                key.setText(label + ": ");
                WordDocumentWriter.writeLines(field.createRun(), value);
            });
            var references = writer.paragraph("");
            references.setSpacingAfter(40);
            for (Reference ref : entry.uses()) {
                if (!references.getCTP().getHyperlinkList().isEmpty()) references.createRun().setText(" · ");
                wordLink(writer, references, ref.anchor(), ref.label());
            }
        }
        var allocated = writer.glossaryBookmarks(wordTargets);
        wordLinks.forEach(link -> link.setAnchor(allocated.get(link.getAnchor())));
    }

    public String htmlUse(String code, String caption) {
        var term = terms.get(code);
        if (term == null) return html(code);
        var ref = use(term, caption);
        return "<a id=\"" + ref.anchor() + "\" href=\"#" + term.anchor() + "\">" + html(code) + "</a>";
    }

    String htmlPassage(int index) {
        var links = new StringBuilder();
        for (var term : passages.getOrDefault(index, List.of()))
            links.append(" · ").append(htmlUse(term.code(), "Passage " + (index + 1)));
        return links.toString();
    }

    public void writeHtml(StringBuilder out) {
        var entries = sorted();
        if (entries.isEmpty()) return;
        out.append("<section class=\"report-glossary\" id=\"report_architecture_glossary\"><h2>").append(title()).append("</h2>");
        for (var entry : entries) {
            out.append("<article><h3 id=\"").append(entry.anchor()).append("\">")
                    .append(html(entry.title())).append(" · ").append(html(entry.code())).append("</h3>");
            details(entry).forEach((key, value) -> out.append("<p><strong>").append(html(key)).append(": </strong>")
                    .append(html(value)).append("</p>"));
            var links = new StringJoiner(" · ");
            for (var ref : entry.uses()) links.add("<a href=\"#" + ref.anchor() + "\">" + html(ref.label()) + "</a>");
            out.append("<p>").append(links).append("</p></article>");
        }
        out.append("</section>");
    }

    private static String html(String value) { return HtmlUtils.htmlEscape(Objects.toString(value, ""), "UTF-8"); }

    String markdownUse(String code, String caption, String formattedCode) {
        var entry = terms.get(code);
        if (entry == null) return formattedCode;
        var ref = use(entry, caption);
        return "<a id=\"" + ref.anchor() + "\"></a>[" + formattedCode + "](#" + entry.anchor() + ")";
    }

    void writeMarkdown(StringBuilder out, RequirementEvidenceRegister register) {
        if (!passages.isEmpty()) {
            out.append("## ").append(labels.german() ? "Zugeordnete Textstellen" : "Attributed passages").append("\n\n");
            passages.forEach((index, entries) -> {
                out.append("**Passage ").append(index + 1).append("** · ").append(markdownText(register.passages().get(index).span().exactText()));
                for (Entry e : entries) out.append(" · ").append(markdownUse(e.code(), "Passage " + (index + 1), html(e.code())));
                out.append("\n\n");
            });
        }
        var entries = sorted();
        if (entries.isEmpty()) return;
        out.append("## ").append(title()).append("\n\n");
        for (var entry : entries) {
            out.append("<a id=\"").append(entry.anchor()).append("\"></a>\n\n### ")
                    .append(markdownText(entry.title())).append(" · ").append(markdownText(entry.code())).append("\n\n");
            details(entry).forEach((key, value) -> out.append("**").append(markdownText(key)).append(":** ")
                    .append(markdownText(value)).append("\n\n"));
            var links = new StringJoiner(" · ");
            for (var ref : entry.uses()) links.add("[" + markdownText(ref.label()) + "](#" + ref.anchor() + ")");
            out.append(links).append("\n\n");
        }
    }

    private static String markdownText(String value) {
        return html(value).replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]")
                .replace("*", "\\*").replace("_", "\\_").replace("`", "\\`").replaceAll("\\R", " ");
    }
}
