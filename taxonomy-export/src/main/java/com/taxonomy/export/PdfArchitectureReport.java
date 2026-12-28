package com.taxonomy.export;

import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.diagram.DiagramSceneEdge;
import com.taxonomy.diagram.DiagramSceneNode;
import com.taxonomy.export.ArchitecturePdfRenderer.DocumentSource;
import com.taxonomy.export.ArchitecturePdfRenderer.SnapshotMetadata;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

import java.io.IOException;
import java.text.BreakIterator;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Reader-facing requirement report; the validated scene supplies every element and directed relationship. */
final class PdfArchitectureReport {
    record Source(SnapshotMetadata snapshot, String scope, String requirement, String status,
                  String provider, String model, String branch, String commit, List<String> warnings, DocumentSource document) { }
    private final PdfReportLayout paper;
    private final Source source;
    private final DiagramScene scene;
    private final PdfDiagramPages.Plan plan;
    private final ArchitecturePdfRenderer.Fonts fonts;
    private final DiagramLanguage language;
    private final ExportTheme theme;
    private final Instant exported;
    private final String version;
    private final Map<String, DiagramSceneNode> nodes;
    private final PdfGlossary glossary;
    private int firstDiagramPage;
    private final boolean hasDepth, hasRelevance;
    private final Set<String> connected = new HashSet<>();
    private final Set<String> editions = new LinkedHashSet<>();
    private final List<String> sentences = new ArrayList<>();
    private final Map<String,String> reasons;
    private final Map<String,Map<String,String>> edgeReasons;

    PdfArchitectureReport(PdfReportLayout paper, Source source, DiagramScene scene, PdfDiagramPages.Plan plan,
                          ArchitecturePdfRenderer.Fonts fonts, ExportTheme theme, DiagramLanguage language,
                          Instant exported, String version, Map<String,String> reasons, Map<String,Map<String,String>> edgeReasons) {
        this.paper = paper; this.source = source; this.scene = scene; this.plan = plan; this.fonts = fonts;
        this.language = language; this.glossary = new PdfGlossary(scene, language, source.document().profile() != FunctionalDesignSections.Profile.BRIEF); this.theme = theme; this.exported = exported; this.version = version;
        this.reasons = reasons == null ? Map.of() : reasons;
        this.edgeReasons = edgeReasons == null ? Map.of() : edgeReasons;
        hasDepth = scene.nodes().stream().anyMatch(DiagramSceneNode::depthRecorded);
        hasRelevance = scene.nodes().stream().anyMatch(DiagramSceneNode::relevanceRecorded);
        nodes = scene.nodes().stream().collect(Collectors.toMap(DiagramSceneNode::id, Function.identity()));
        for (var n : scene.nodes()) if (n.catalogueOrigin() != null && present(n.catalogueOrigin().edition()))
            editions.add(n.catalogueOrigin().edition());
        for (var edge : scene.edges()) { connected.add(edge.sourceId()); connected.add(edge.targetId()); }
        if (present(source.requirement())) {
            var iterator = BreakIterator.getSentenceInstance(Locale.forLanguageTag(language.tag()));
            iterator.setText(source.requirement());
            for (int a = iterator.first(), b = iterator.next(); b != BreakIterator.DONE; a = b, b = iterator.next())
                sentences.add(source.requirement().substring(a,b).strip());
        }
    }

    String title() {
        String human = source.document().requirementTitle();
        if (present(human) && !human.equals(source.snapshot() == null ? null : source.snapshot().requirementKey())) return human;
        if (source.snapshot() != null && present(source.snapshot().requirementKey()))
            return tr("Architecture report for ", "Architekturbericht zur Anforderung ") + source.snapshot().requirementKey();
        String view = viewTitle();
        return present(view) ? view : tr("Requirement architecture", "Anforderungsarchitektur");
    }

    private String viewTitle() {
        String stored = scene.title();
        if (stored != null && "PARTIAL".equals(source.status())) {
            for (String suffix : List.of(" — PARTIAL / TEILERGEBNIS", " — PARTIAL")) {
                if (stored.endsWith(suffix)) { stored = stored.substring(0, stored.length() - suffix.length()); break; }
            }
        }
        return DiagramExportContext.title(stored, Locale.forLanguageTag(language.tag()));
    }

    void draw() throws IOException {
        var d = source.document();
        paper.newPage();
        paper.eyebrow(tr("Architecture report", "Architekturbericht") + "   /   " + status());
        paper.primary(title());
        paper.body(tr("This report relates the requirement to the proposed architecture. It supports review of the elements, their connections and the evidence for each proposal.",
                "Dieser Bericht ordnet der Anforderung Architekturelemente und Beziehungen zu. Er dient der fachlichen Prüfung des Entwurfs und seiner Herleitung."));
        String date = date(exported);
        String by = present(d.exportedBy()) ? tr(" · export account ", " · Exportkonto ") + d.exportedBy() : "";
        paper.caption(tr("Exported ", "Erstellt am ") + date + by + " · Taxonomy" + (present(version) ? " " + version : ""));
        if (source.snapshot() != null) {
            String project = joinDistinct(d.projectTitle(), source.snapshot().projectKey());
            String req = source.snapshot().requirementKey();
            var ids = new ArrayList<String>();
            if (present(project)) ids.add(tr("Project ", "Projekt ") + project);
            if (present(req)) ids.add(tr("Requirement ", "Anforderung ") + req);
            if (d.requirementVersion() != null) ids.add(tr("Version ", "Version ") + d.requirementVersion());
            if (!ids.isEmpty()) paper.caption(String.join(" · ", ids));
        }
        boolean brief = d.profile() == FunctionalDesignSections.Profile.BRIEF;
        if (brief) paper.caption(tr("Full report available with the complete catalogue inventory, detail diagrams and individual evidence.",
                "Der Vollbericht enthält das vollständige Kataloginventar, Detaildiagramme und Einzelbelege."));
        if (brief || d.functionalDesign() != null) {
            for (var section : FunctionalDesignSections.from(d.functionalDesign(), source.requirement(), d.requirementEvidence(), language.german(), d.profile())) {
                paper.section(section.title(), false);
                for (String line : section.lines()) paper.body(line);
            }
        }
        if (brief) {
            guidance(d, true);
            var panels = diagram();
            var inventory = FunctionalDesignSections.catalogue(scene, source.requirement(), d.requirementEvidence(), language.german());
            paper.section(inventory.title(), false);
            for (String line : inventory.lines()) paper.body(line);
            PDPage relationshipIndex = paper.sectionPage();
            var notes = FunctionalDesignSections.reviewNotes(source.warnings(), language.german());
            if (!notes.lines().isEmpty()) {
                paper.section(notes.title(), false);
                for (String line : notes.lines()) paper.body(line);
            }
            paper.section(tr("Source requirement", "Ausgangsanforderung"), false);
            if (present(source.requirement())) paper.body(source.requirement());
            paper.section(tr("Document provenance", "Dokumentherkunft"), 185);
            briefProvenance();
            completeDiagrams(panels, relationshipIndex);
            paper.numberPages();
            return;
        }
        paper.section(tr("Source requirement", "Ausgangsanforderung"), false);
        if (present(source.requirement())) glossary.requirement(paper, source.requirement(), d.requirementEvidence());
        else paper.body(tr("This source contains no requirement text.", "Für diese Ansicht ist kein Anforderungstext hinterlegt."));
        var panels = diagram();
        var duties = PdfSnapshotEvidence.duties(d.requirementEvidence(), source.requirement(), language);
        if (!duties.isEmpty()) {
            paper.section(tr("Requirement coverage", "Abdeckung der Anforderung"), false);
            for (var duty : duties) paper.item(duty);
        }
        paper.section(tr("Architecture elements", "Architekturelemente"), duties.isEmpty());
        if (scene.nodes().stream().anyMatch(n -> n.catalogueOrigin() != null))
            paper.caption(tr("Catalogue sources document where the elements originate. The rules governing this specific project require a separate assessment.",
                    "Die Katalogquellen dokumentieren die Herkunft der Bausteine. Welche Vorgaben für das Vorhaben gelten, ist gesondert zu prüfen."));
        if (!hasRelevance) paper.caption(tr("The source records no relevance scores for this selection.",
                "Für diese Auswahl sind keine Relevanzbewertungen aufgezeichnet."));
        for (var node : scene.nodes()) node(node);
        paper.section(tr("Relationships and evidence", "Beziehungen und Nachweise"), false);
        if (scene.edges().isEmpty()) paper.body(tr("The exported view records no relationships.", "Die exportierte Sicht enthält keine Beziehungen."));
        for (var edge : scene.edges()) edge(edge);
        PDPage relationshipIndex = paper.sectionPage();
        guidance(d, false);
        var warnings = PdfSnapshotEvidence.warnings(source.warnings(), language);
        if (!warnings.isEmpty()) {
            paper.section(tr("Review notes", "Prüfhinweise"), false);
            for (var item : warnings) paper.body(item.text());
        }
        paper.section(tr("Document provenance", "Dokumentherkunft"), 320);
        provenance();
        completeDiagrams(panels, relationshipIndex);
        glossary.appendix(paper);
        paper.numberPages();
    }

    private void completeDiagrams(List<PDPage> panels, PDPage relationshipIndex) throws IOException {
        for (int i = 0; i < panels.size(); i++) {
            ArchitecturePdfRenderer.drawReportPanel(panels, i, paper.document, plan, nodes, relationshipIndex, theme, fonts, language,
                    glossary, firstDiagramPage + i);
        }
    }

    private List<PDPage> diagram() throws IOException {
        if (scene.nodes().isEmpty()) return List.of();
        var full = scene;
        double x = full.nodes().stream().mapToDouble(DiagramSceneNode::x).min().orElse(0);
        double y = full.nodes().stream().mapToDouble(DiagramSceneNode::y).min().orElse(0);
        double width = full.nodes().stream().mapToDouble(n -> n.x() + n.width()).max().orElse(x) - x;
        double height = full.nodes().stream().mapToDouble(n -> n.y() + n.height()).max().orElse(y) - y;
        // Reserve a gutter for routing bends outside the two end cards.
        float inset = 16;
        float scale = (float)Math.min(1.2, (PdfReportLayout.WIDTH - 2 * inset) / Math.max(1, width));
        float h = (float)height * scale + 2 * inset;
        boolean inline = plan.panels().size() == 1 && scale >= .66f && h < 380
                && full.nodes().stream().allMatch(n -> n.width() * scale >= 100 && n.height() * scale >= 43);
        paper.section(tr("Architecture overview", "Architekturübersicht"), false);
        String viewTitle = viewTitle();
        if (present(viewTitle) && !viewTitle.equals(title())) paper.caption(viewTitle);
        long proposals = scene.edges().stream().filter(e -> e.metadata() != null && e.metadata().proposed()).count();
        int isolated = nodes.size() - connected.size();
        paper.caption(tr("Elements: ", "Elemente: ") + nodes.size() + "    ·    "
                + tr("Relationships: ", "Beziehungen: ") + scene.edges().size() + "    ·    "
                + tr("Proposed: ", "Davon vorgeschlagen: ") + proposals);
        if (proposals > 0) paper.body(tr("Dashed arrows denote proposals for review. The diagram records no approval of these proposals. Additional steps required by the source text may remain open.",
                "Gestrichelte Pfeile kennzeichnen Vorschläge zur fachlichen Prüfung. Für diese Vorschläge ist im Diagramm keine Freigabe dokumentiert. Weitere Schritte aus der Anforderung können offen sein."));
        if (inline) {
            paper.ensure(h + 28);
            float top = paper.y() - inset + (float)y * scale;
            float start = PdfReportLayout.LEFT + (PdfReportLayout.WIDTH - (float)width * scale) / 2 - (float)x * scale;
            ArchitecturePdfRenderer.drawReportFigure(paper.stream(), scene, start, top, scale, theme, language, fonts);
            glossary.diagram(paper.page(), paper.document.getNumberOfPages(), scene, start, top, scale);
            paper.space(h + 4);
            if (!scene.edges().isEmpty() && scene.edges().size() <= 6) {
                for (var edge : scene.edges())
                    paper.caption(edge.id() + "   " + edge.sourceId() + " → " + edge.targetId()
                            + "   ·   " + PdfSnapshotEvidence.relation(edge.relationType(), language));
            }
        }
        if (isolated > 0) {
            String ids = scene.nodes().stream().filter(n -> !connected.contains(n.id())).limit(6).map(DiagramSceneNode::id).collect(Collectors.joining(", "));
            if (isolated > 6) ids += tr(" and ", " und ") + (isolated - 6) + tr(" more", " weitere");
            paper.caption(tr("Elements without a recorded connection: ", "Elemente ohne dokumentierte Verbindung: ") + ids + ".");
        }
        if (inline) return List.of();
        paper.body(tr("The following diagram sheets preserve the layout at a legible scale. Connections that continue on another sheet have a linked page reference.",
                "Die folgenden Diagrammblätter zeigen die Architektur in lesbarer Größe. Über Blattgrenzen hinweg führen Verweise zum jeweils anderen Ende einer Beziehung."));
        paper.close();
        var panels = new ArrayList<PDPage>();
        firstDiagramPage = paper.document.getNumberOfPages() + 1;
        for (int i = 0; i < plan.panels().size(); i++) {
            var page = new PDPage(new PDRectangle(PdfDiagramPages.PAGE_WIDTH, PdfDiagramPages.PAGE_HEIGHT));
            paper.document.addPage(page); panels.add(page);
        }
        return panels;
    }

    private void node(DiagramSceneNode n) throws IOException {
        var items = PdfSnapshotEvidence.node(DiagramPresentation.nodeReason(reasons.get(n.id()), n.fragmentProposal()),
                n.fragmentProposal() == null ? source.document().contributions().getOrDefault(n.id(), List.of()) : List.of(), language);
        float opening = items.isEmpty() ? 0 : Math.min(245, 90 + groupHeight(items, 0, groupEnd(items, 0)));
        paper.entry(n.fragmentProposal() == null ? n.label() : DiagramPresentation.nodeLabel(n, language.german()), n.id(), opening, glossary.element(paper, n.id()));
        paper.caption(n.id() + "   ·   " + PdfSnapshotEvidence.type(n.type(), language)
                + (plan.panels().size() > 1 ? "   ·   D" + plan.nodePages().get(n.id()) : "")
                + (n.container() ? tr("   ·   Container", "   ·   Gruppierung") : ""));
        var measurements = new ArrayList<String>();
        if (n.depthRecorded()) measurements.add(tr("Catalogue level ", "Ebene im Katalog ") + n.depth());
        else if (hasDepth) measurements.add(tr("Catalogue level unknown", "Katalogebene unbekannt"));
        if (n.relevanceRecorded()) measurements.add(tr("Relevance ", "Relevanz ") + language.score(n));
        else if (hasRelevance) measurements.add(tr("Relevance unrecorded", "Relevanz nicht aufgezeichnet"));
        if (present(n.parentId())) measurements.add(tr("Parent ", "Übergeordnet ") + n.parentId());
        if (!measurements.isEmpty()) paper.caption(String.join("   ·   ", measurements));
        for (var detail : DiagramPresentation.responsibilityDetails(n.responsibility(), language)) paper.caption(detail);
        for (int start = 0; start < items.size();) {
            int end = groupEnd(items, start);
            float size = groupHeight(items, start, end);
            if (size <= 260) paper.ensure(size);
            for (int i = start; i < end; i++) evidence(items.get(i));
            start = end;
        }
        if (n.catalogueOrigin() != null) {
            paper.paired(tr("Catalogue source", "Quelle im Katalog"), n.catalogueOrigin().source());
            paper.paired(tr("Original reference", "Originalreferenz"), n.catalogueOrigin().reference());
            if (editions.size() > 1) paper.paired(tr("Catalogue revision", "Katalogstand"), n.catalogueOrigin().edition());
        }
        if (!connected.contains(n.id())) paper.caption(tr("The analysis records no connection to another element in this view.",
                "Die Analyse weist in dieser Sicht keine Verbindung zu einem anderen Element aus."));
        paper.finishEntry();
    }

    private void edge(DiagramSceneEdge e) throws IOException {
        String relation = PdfSnapshotEvidence.relation(e.relationType(), language);
        var items = PdfSnapshotEvidence.edge(e, edgeReasons.getOrDefault(e.id(), Map.of()), language);
        float opening = Math.min(215, 83 + groupHeight(items, 0, Math.min(3, items.size())));
        paper.entry(nodes.get(e.sourceId()).label() + " → " + nodes.get(e.targetId()).label(), e.id(), opening, null);
        paper.caption(e.id() + "   ·   " + e.sourceId() + " → " + e.targetId() + "   ·   " + relation,
                glossary.relationship(paper, e, relation));
        var details = new ArrayList<String>();
        details.add(e.relevanceRecorded() ? tr("Relevance ", "Relevanz ") + language.score(e) : language.score(e));
        if (plan.panels().size() > 1) details.add("D" + plan.nodePages().get(e.sourceId()) + " → D" + plan.nodePages().get(e.targetId()));
        if (present(e.relationCategory())) details.add(switch (e.relationCategory()) {
            case "impact" -> tr("Impact relationship", "Wirkungsbeziehung");
            case "trace" -> tr("Trace relationship", "Herleitungsbeziehung");
            case "seed" -> tr("Catalogue relationship", "Katalogbeziehung");
            case "manual" -> tr("Manually captured", "Manuell erfasst");
            default -> e.relationCategory();
        });
        if (!details.isEmpty()) paper.caption(String.join("   ·   ", details));
        for (var item : items) evidence(item);
        paper.finishEntry();
    }

    private int groupEnd(List<PdfSnapshotEvidence.Item> items, int start) {
        int i = start + 1;
        while (i < items.size() && (items.get(i).quotation() || tr("When", "Bedingung").equals(items.get(i).label()))) i++;
        return i;
    }
    private float groupHeight(List<PdfSnapshotEvidence.Item> items, int start, int end) throws IOException {
        float size = 0;
        for (int i = start; i < end; i++) {
            var item = items.get(i);
            String reference = citation(item);
            size += reference == null ? paper.itemHeight(item) : paper.captionHeight(reference);
        }
        return size;
    }
    private void evidence(PdfSnapshotEvidence.Item item) throws IOException {
        String reference = citation(item);
        if (reference != null) paper.caption(reference); else paper.item(item);
    }

    private String citation(PdfSnapshotEvidence.Item item) {
        if (item.quotation() && present(item.text()) && !sentences.isEmpty()) {
            String value = item.text().strip();
            for (int i = 0; i < sentences.size(); i++) {
                if (!value.startsWith(sentences.get(i))) continue;
                var matched = new StringBuilder();
                for (int j = i; j < sentences.size() && matched.length() <= value.length(); j++) {
                    if (!matched.isEmpty()) matched.append(' ');
                    matched.append(sentences.get(j));
                    if (value.contentEquals(matched)) {
                        String location = i == j ? tr("sentence ", "Satz ") + (i + 1)
                                : tr("sentences ", "Sätze ") + (i + 1) + "–" + (j + 1);
                        return tr("Source requirement, ", "Beleg im Anforderungstext, ") + location + ".";
                    }
                }
            }
        }
        return null;
    }

    private void guidance(DocumentSource source, boolean brief) throws IOException {
        for (var section : GuidanceSections.from(source.guidance(), language.german(), brief)) {
            paper.section(section.title(), false);
            for (String line : section.lines()) paper.body(line);
        }
    }

    private void briefProvenance() throws IOException {
        var d = source.document();
        var context = new ArrayList<String>();
        context.add(source.scope());
        if (d.recordedReplay()) context.add(tr("Replay of saved analysis responses", "Wiedergabe gespeicherter Analyseantworten"));
        if (present(d.analysisLanguage())) context.add(Locale.forLanguageTag(d.analysisLanguage())
                .getDisplayLanguage(Locale.forLanguageTag(language.tag())));
        paper.body(String.join(" · ", context));
        if (source.snapshot() != null) paper.paired(tr("Snapshot", "Analysestand"), source.snapshot().snapshotId());
        var dates = new ArrayList<String>();
        if (d.requirementVersionCreatedAt() != null || present(d.requirementVersionCreatedBy()))
            dates.add(tr("Requirement version", "Anforderungsversion") + " · " + recorded(d.requirementVersionCreatedAt(), d.requirementVersionCreatedBy()));
        if (d.snapshotCreatedAt() != null || present(d.snapshotCreatedBy()))
            dates.add(tr("Analysis saved", "Analyse gespeichert") + " · " + recorded(d.snapshotCreatedAt(), d.snapshotCreatedBy()));
        if (!dates.isEmpty()) paper.body(String.join(" / ", dates));
        var model = java.util.stream.Stream.of(source.provider(), source.model(), source.branch(), source.commit())
                .filter(PdfArchitectureReport::present).collect(Collectors.joining(" · "));
        if (present(model)) paper.paired(tr("Model and revision", "Modell und Revision"), model);
        if (editions.size() == 1) paper.paired(tr("Catalogue revision", "Katalogstand"), editions.iterator().next());
        if (present(d.graphSha256())) paper.paired(tr("Graph SHA-256", "Graph-SHA-256"), d.graphSha256());
    }

    private String recorded(Instant time, String account) {
        return java.util.stream.Stream.of(time == null ? null : date(time), account)
                .filter(PdfArchitectureReport::present).collect(Collectors.joining(" · "));
    }

    private void provenance() throws IOException {
        var d = source.document();
        paper.paired(tr("Data source", "Datenbasis"), source.scope());
        if (present(d.analysisLanguage())) paper.paired(tr("Analysis language", "Analysesprache"),
                Locale.forLanguageTag(d.analysisLanguage()).getDisplayLanguage(Locale.forLanguageTag(language.tag())));
        paper.paired(tr("Generated on", "Exportzeitpunkt"), date(exported));
        paper.paired(tr("Exported by", "Exportiert durch"), present(d.exportedBy()) ? d.exportedBy()
                : tr("Exporting account not recorded", "Exportkonto nicht aufgezeichnet"));
        paper.paired(tr("Generator", "Erzeugende Software"), "Taxonomy Architecture Analyzer" + (present(version) ? " " + version : "")
                + tr(" · vector PDF export", " · PDF-Vektorexport"));
        if (d.recordedReplay()) paper.paired(tr("Execution", "Ausführung"),
                tr("Replay of recorded analysis responses", "Wiedergabe aufgezeichneter Analyseantworten"));
        if (d.requirementVersionCreatedAt() != null) paper.paired(tr("Requirement version created", "Anforderungsversion erstellt"), date(d.requirementVersionCreatedAt()));
        paper.paired(tr("Requirement version owner", "Erfassung der Anforderung"), present(d.requirementVersionCreatedBy())
                ? d.requirementVersionCreatedBy() : tr("Authorship of the requirement was not recorded.",
                        "Im gespeicherten Stand ist keine Verfasserin und kein Verfasser angegeben."));
        if (d.snapshotCreatedAt() != null) paper.paired(tr("Analysis saved", "Analyse gespeichert"), date(d.snapshotCreatedAt()));
        paper.paired(tr("Analysis stored by", "Analyse gespeichert durch"), d.snapshotCreatedBy());
        if (source.snapshot() != null) paper.paired(tr("Snapshot ID", "Kennung der Analyse"), source.snapshot().snapshotId());
        paper.paired(tr("Analysis provider", "Analyseschnittstelle"), "CUSTOM_OPENAI".equals(source.provider())
                ? tr("Custom OpenAI-compatible endpoint", "Eigener OpenAI-kompatibler Endpunkt") : source.provider());
        paper.paired(tr("Model identifier", "Modellkennung"), source.model());
        paper.paired(tr("Model branch", "Modellzweig"), source.branch());
        paper.paired(tr("Model commit", "Modellrevision (Git)"), source.commit());
        if (editions.size() == 1) paper.paired(tr("Catalogue revision", "Katalogstand"), editions.iterator().next());
    }

    private String date(Instant time) {
        return DateTimeFormatter.ofPattern(tr("dd MMM yyyy, HH:mm 'UTC'", "dd.MM.uuuu, HH:mm 'UTC'"),
                Locale.forLanguageTag(language.tag())).withZone(ZoneOffset.UTC).format(time);
    }
    private String status() {
        return switch (Objects.toString(source.status(), "")) {
            case "PARTIAL", "INCOMPLETE" -> tr("Partial result", "Teilergebnis");
            case "COMPLETE", "COMPLETED", "SUCCESS" -> tr("Completed analysis", "Abgeschlossene Analyse");
            case "PENDING", "QUEUED" -> tr("Pending analysis", "Ausstehende Analyse");
            case "RUNNING", "IN_PROGRESS" -> tr("Analysis in progress", "Laufende Analyse");
            case "PAUSED" -> tr("Paused analysis", "Unterbrochene Analyse");
            case "STOPPED", "CANCELLED" -> tr("Cancelled analysis", "Abgebrochene Analyse");
            case "FAILED" -> tr("Failed analysis", "Fehlgeschlagene Analyse");
            default -> present(source.status()) ? source.status() : tr("Working document", "Arbeitsdokument");
        };
    }
    private String tr(String en, String de) { return language.text(en, de); }
    private static boolean present(String text) { return text != null && !text.isBlank(); }
    private static String joinDistinct(String title, String id) {
        if (!present(title) || title.equals(id)) return id;
        return present(id) ? title + " (" + id + ")" : title;
    }
}
