package com.taxonomy.export;

import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.diagram.DiagramSceneEdge;
import com.taxonomy.diagram.DiagramSceneNode;
import com.taxonomy.dto.GlossaryPassages;
import com.taxonomy.dto.RequirementEvidenceRegister;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination;

import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Destinations are recorded where the final renderer paints a source, element or relationship. */
final class PdfGlossary {
    private static final Pattern TOKEN = Pattern.compile("\\S+");
    private final DiagramLanguage language;
    private final Map<String, Term> terms = new LinkedHashMap<>();

    private final PDBorderStyleDictionary border = new PDBorderStyleDictionary();
    private final Map<PDPage, List<PDAnnotation>> annotations = new HashMap<>();
    private final Map<PDAnnotationLink, PDPageXYZDestination> forwardLinks = new LinkedHashMap<>();

    private record Location(PDPageXYZDestination target, int page, String label) { }
    private record Term(DiagramSceneNode node, PDPageXYZDestination definition, List<Location> uses) {
        Term(DiagramSceneNode node) { this(node, new PDPageXYZDestination(), new ArrayList<>()); }
    }

    PdfGlossary(DiagramScene scene, DiagramLanguage language) {
        this(scene, language, true);
    }

    PdfGlossary(DiagramScene scene, DiagramLanguage language, boolean includeGlossary) {
        this.language = language;
        if (!includeGlossary) return;
        border.setWidth(0);
        boolean german = language.german();
        var order = Collator.getInstance(Locale.forLanguageTag(language.tag()));
        scene.nodes().stream().filter(n -> n.catalogueTerm() != null && n.catalogueTerm().hasExplanation(german))
                .sorted(Comparator.comparing(this::name, order).thenComparing(DiagramSceneNode::id))
                .forEach(n -> terms.put(n.id(), new Term(n)));
    }

    boolean isEmpty() { return terms.isEmpty(); }

    private String name(DiagramSceneNode node) {
        String title = node.catalogueTerm().name(language.german());
        return present(title) ? title : node.label();
    }

    private static boolean present(String value) { return value != null && !value.isBlank(); }

    private static void locate(PDPageXYZDestination dest, PDPage page, float x, float top) {
        dest.setPage(page);
        dest.setLeft(Math.max(0, (int)x - 8));
        dest.setTop(Math.min((int)page.getMediaBox().getHeight(), (int)Math.ceil(top) + 10));
    }

    private Location location(PDPage page, int number, float x, float top, String label) {
        var dest = new PDPageXYZDestination();
        locate(dest, page, x, top);
        return new Location(dest, number, label);
    }

    private void annotate(PDPage page, PDRectangle bounds, PDPageXYZDestination destination, String title) throws IOException {
        var link = new PDAnnotationLink();
        link.setContents(title);
        if (destination.getPage() == null) forwardLinks.put(link, destination);
        else pointTo(link, destination);
        link.setBorderStyle(border);
        link.setRectangle(bounds);
        // getAnnotations() decodes existing annotations; retain the PDFBox live list for this page.
        var pageLinks = annotations.get(page);
        if (pageLinks == null) {
            pageLinks = page.getAnnotations();
            annotations.put(page, pageLinks);
        }
        pageLinks.add(link);
    }

    private static void pointTo(PDAnnotationLink link, PDPageXYZDestination destination) {
        var action = new PDActionGoTo();
        action.setDestination(destination);
        link.setAction(action);
    }

    private void link(PdfReportLayout paper, PdfReportLayout.PrintedLine line, int from, int to,
                      PDPageXYZDestination destination, String title) throws IOException {
        if (to <= from) return;
        float x = line.x() + line.width(line.text().substring(0, from));
        float width = line.width(line.text().substring(from, to));
        annotate(line.page(), new PDRectangle(x, line.top() - line.size() - 3, width, line.size() + 4), destination, title);
        paper.underline(x, x + width, line);
    }

    void diagram(PDPage page, int number, DiagramScene scene, float x, float top, float scale) throws IOException {
        for (var node : scene.nodes()) {
            var term = terms.get(node.id());
            if (term == null) continue;
            float left = x + (float)node.x() * scale, y = top - (float)node.y() * scale;
            var box = new PDRectangle(left, y - (float)node.height() * scale,
                    (float)node.width() * scale, (float)node.height() * scale);
            annotate(page, box, term.definition(), name(term.node()));
            term.uses().add(location(page, number, left, y, language.text("Diagram", "Architekturübersicht")));
        }
    }

    PdfReportLayout.LineAction element(PdfReportLayout paper, String id) {
        var term = terms.get(id);
        if (term == null) return null;
        return new PdfReportLayout.LineAction() {
            private boolean first = true;
            public void accept(PdfReportLayout.PrintedLine line) throws IOException {
                if (first) {
                    term.uses().add(location(line.page(), line.pageNumber(), line.x(), line.top(),
                            language.text("Element description", "Elementbeschreibung")));
                    first = false;
                }
                link(paper, line, 0, line.text().length(), term.definition(), name(term.node()));
            }
        };
    }

    PdfReportLayout.LineAction relationship(PdfReportLayout paper, DiagramSceneEdge edge, String relation) {
        var endpoints = new LinkedHashMap<String, Term>();
        for (String id : List.of(edge.sourceId(), edge.targetId())) if (terms.containsKey(id)) endpoints.put(id, terms.get(id));
        if (endpoints.isEmpty()) return null;
        return new PdfReportLayout.LineAction() {
            private boolean first = true;
            public void accept(PdfReportLayout.PrintedLine line) throws IOException {
                if (first) {
                    var use = location(line.page(), line.pageNumber(), line.x(), line.top(),
                            edge.id() + " · " + edge.sourceId() + " → " + edge.targetId() + " · " + relation);
                    endpoints.values().forEach(t -> t.uses().add(use));
                    first = false;
                }
                linkIds(paper, line, endpoints);
            }
        };
    }

    private void linkIds(PdfReportLayout paper, PdfReportLayout.PrintedLine line, Map<String, Term> ids) throws IOException {
        var words = TOKEN.matcher(line.text());
        while (words.find()) {
            var term = ids.get(words.group());
            if (term != null) link(paper, line, words.start(), words.end(), term.definition(), name(term.node()));
        }
    }

    void inventory(PDPage page, int number, float left, float baseline, PDFont font,
                   String line, String identifier, List<String> ids) throws IOException {
        var destination = location(page, number, left, baseline + 9, ids.size() == 1
                ? language.text("Element inventory", "Elementinventar")
                : language.text("Relationship ", "Beziehung ") + identifier + " · " + String.join(" → ", ids));
        for (String id : new java.util.LinkedHashSet<>(ids)) {
            var term = terms.get(id);
            if (term == null) continue;
            term.uses().add(destination);
            var words = TOKEN.matcher(line);
            while (words.find()) {
                if (!words.group().equals(id)) continue;
                float x = left + PdfDiagramText.width(font, 9, line.substring(0, words.start()));
                float width = PdfDiagramText.width(font, 9, id);
                annotate(page, new PDRectangle(x, baseline - 3, width, 13), term.definition(), name(term.node()));
            }
        }
    }

    void requirement(PdfReportLayout paper, String original, RequirementEvidenceRegister register) throws IOException {
        var spans = new TreeMap<Integer, List<Term>>();
        if (register != null && !terms.isEmpty()) {
            var recorded = GlossaryPassages.forText(register, original);
            for (var term : terms.values()) for (int index : recorded.getOrDefault(term.node().id(), List.of()))
                spans.computeIfAbsent(index, unused -> new ArrayList<>()).add(term);
        }
        if (spans.isEmpty()) { paper.body(original); return; }

        // Work in the same printable coordinate space as the PDF font. Preserve UTF-16 offsets even
        // for text containing tabs, unsupported Unicode glyphs and repeated quotations.
        record Mention(Term term, int start, int end) {}
        var marks = new TreeMap<Integer, List<Integer>>();
        var mentions = new ArrayList<Mention>();
        var spellingsById = new HashMap<String, Pattern>();
        for (var span : spans.entrySet()) {
            var text = register.passages().get(span.getKey()).span();
            int first = text.start() + text.exactText().length() - text.exactText().stripLeading().length();
            marks.computeIfAbsent(first, unused -> new ArrayList<>()).add(span.getKey());
            var found = new ArrayList<Mention>();
            for (var term : span.getValue()) {
                var pattern = spellingsById.computeIfAbsent(term.node().id(), id -> spellings(term));
                if (pattern == null) continue;
                var matcher = pattern.matcher(text.exactText());
                if (matcher.find()) found.add(new Mention(term, text.start() + matcher.start(), text.start() + matcher.end()));
            }
            // An ambiguous expression has several plausible glossary targets. Keep its unaltered wording
            // and put the distinct, evidenced element IDs in the source paragraph's navigation instead.
            found.sort(Comparator.comparingInt(Mention::start));
            for (int i = 0; i < found.size();) {
                int j = i + 1;
                int end = found.get(i).end();
                while (j < found.size() && found.get(j).start() < end) {
                    end = Math.max(end, found.get(j++).end());
                }
                if (j == i + 1) mentions.add(found.get(i));
                i = j;
            }
        }
        var boundaries = new TreeSet<>(marks.keySet());
        for (var match : mentions) { boundaries.add(match.start()); boundaries.add(match.end()); }
        var offsets = new TreeMap<Integer, Integer>();
        var prepared = new StringBuilder();
        int cursor = 0;
        for (int boundary : boundaries) {
            appendPrintable(paper, original, cursor, boundary, prepared);
            offsets.put(boundary, prepared.length());
            cursor = boundary;
        }
        appendPrintable(paper, original, cursor, original.length(), prepared);
        String searchable = prepared.toString();
        var positions = new TreeMap<Integer, List<Integer>>();
        marks.forEach((offset, indices) -> positions.put(offsets.get(offset), indices));
        var inline = mentions.stream().map(m -> new Mention(m.term(), offsets.get(m.start()), offsets.get(m.end())))
                .sorted(Comparator.comparingInt(Mention::start)).toList();
        var used = new LinkedHashMap<String,Term>();
        paper.body(original, new PdfReportLayout.LineAction() {
            private int next, firstMention;
            public void accept(PdfReportLayout.PrintedLine line) throws IOException {
                int begin = searchable.indexOf(line.text(), next);
                if (begin < 0) throw new IOException("Cannot locate rendered requirement line in the original text");
                next = begin + line.text().length();
                while (firstMention < inline.size() && inline.get(firstMention).end() <= begin) firstMention++;
                for (int i = firstMention; i < inline.size() && inline.get(i).start() < next; i++) {
                    var m = inline.get(i);
                    link(paper, line, Math.max(begin, m.start()) - begin, Math.min(next, m.end()) - begin,
                            m.term().definition(), name(m.term().node()));
                }
                while (!positions.isEmpty() && positions.firstKey() < next) {
                    var point = positions.pollFirstEntry();
                    float x = line.x() + line.width(line.text().substring(0, Math.max(0, point.getKey() - begin)));
                    for (int index : point.getValue()) {
                        var use = location(line.page(), line.pageNumber(), x, line.top(),
                                language.text("Requirement passage ", "Anforderung, Textstelle ") + (index + 1));
                        for (var term : spans.get(index)) {
                            term.uses().add(use);
                            used.putIfAbsent(term.node().id(), term);
                        }
                    }
                }
            }
        });
        if (!used.isEmpty()) paper.caption(language.text("Glossary · ", "Glossar · ") + String.join(" · ", used.keySet()),
                line -> linkIds(paper, line, used));
    }

    private Pattern spellings(Term term) {
        var names = new ArrayList<>(term.node().catalogueTerm().aliases(language.german()));
        names.add(name(term.node()));
        String words = names.stream().filter(PdfGlossary::present).distinct()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .map(Pattern::quote).collect(java.util.stream.Collectors.joining("|"));
        return words.isEmpty() ? null : Pattern.compile("(?iu)(?<![\\p{L}\\p{N}_])(?:" + words + ")(?![\\p{L}\\p{N}_])");
    }

    private static void appendPrintable(PdfReportLayout paper, String original, int from, int to, StringBuilder out) throws IOException {
        String piece = original.substring(from, to).replace('\t', ' ');
        try {
            paper.regularFont().encode(piece.replaceAll("\\R", " "));
            out.append(piece);
            return;
        } catch (IllegalArgumentException missing) {
            // PdfDiagramText preserves unsupported glyphs using printable code-point labels.
        }
        for (int i = 0; i < piece.length();) {
            int code = piece.codePointAt(i);
            if (Character.isWhitespace(code)) out.appendCodePoint(code);
            else {
                var glyph = Character.toString(code);
                try {
                    paper.regularFont().encode(glyph);
                    out.append(glyph);
                } catch (IllegalArgumentException missing) {
                    out.append(String.format(Locale.ROOT, "[U+%04X]", code));
                }
            }
            i += Character.charCount(code);
        }
    }

    private String backlinkLabel(Location use) {
        return use.label() + language.text(" · p. ", " · S. ") + use.page();
    }

    void appendix(PdfReportLayout paper) throws IOException {
        if (terms.isEmpty()) return;
        paper.section(language.text("Glossary", "Glossar"), true);
        paper.caption(language.text("Select a term in the report to read its catalogue entry. The links below return to its passages.",
                "Verlinkte Begriffe führen zum Katalogeintrag. Die Verweise unter jedem Begriff führen zu seinen Textstellen."));
        for (var term : terms.values()) {
            var node = term.node();
            var data = node.catalogueTerm();
            String description = data.description(language.german());
            String descriptionLabel = language.text("Catalogue description", "Katalogbeschreibung");
            String aliases = String.join(", ", data.aliases(language.german()));
            String aliasesLabel = language.text("Search terms", "Suchbegriffe");
            String sourceLabel = language.text("Catalogue source", "Quelle im Katalog");
            String referenceLabel = language.text("Original reference", "Originalreferenz");
            var origin = node.catalogueOrigin();
            // Keep ordinary entries together; long originals and high-degree terms flow across pages.
            if (term.uses().size() <= 12 && (description == null || description.length() <= 1500)) {
                float height = 56 + paper.pairHeight(aliasesLabel, aliases);
                if (present(description)) height += paper.itemHeight(new PdfSnapshotEvidence.Item(descriptionLabel, description, false));
                if (origin != null) height += paper.pairHeight(sourceLabel, origin.source()) + paper.pairHeight(referenceLabel, origin.reference());
                for (var use : term.uses()) height += paper.captionHeight(backlinkLabel(use));
                if (height < 630) paper.ensure(height);
            }
            paper.entry(name(node) + " · " + node.id(), node.id(), line -> {
                if (term.definition().getPage() == null) locate(term.definition(), line.page(), line.x(), line.top());
            });
            paper.field(descriptionLabel, description);
            paper.paired(aliasesLabel, aliases);
            if (origin != null) {
                paper.paired(sourceLabel, origin.source());
                paper.paired(referenceLabel, origin.reference());
            }
            for (var use : term.uses()) {
                String label = backlinkLabel(use);
                paper.caption(label, line -> link(paper, line, 0, line.text().length(), use.target(), label));
            }
            paper.finishEntry();
        }
        forwardLinks.forEach(PdfGlossary::pointTo);
        forwardLinks.clear();
    }
}
