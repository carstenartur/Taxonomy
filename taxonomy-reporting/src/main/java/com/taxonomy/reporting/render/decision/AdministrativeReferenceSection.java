package com.taxonomy.reporting.render.decision;

import com.taxonomy.reporting.api.decision.AdministrativeReferenceAppendix.Entry;
import com.taxonomy.reporting.api.decision.AdministrativeReferenceAppendix;
import com.taxonomy.reporting.render.document.WordDocumentWriter;
import org.springframework.web.util.HtmlUtils;
import java.util.ArrayList;
import java.util.List;

/** All fields originate in the already-authorized frozen snapshot. A subset of C3 roots only limits model rows. */
final class AdministrativeReferenceSection {
    private AdministrativeReferenceSection() {}
    private static String heading(boolean de) {
        return de ? "Verwaltungsquellen zur Anforderung" : "Administrative sources for the requirement";
    }
    private static String scope(AdministrativeReferenceAppendix appendix, boolean de) {
        return (de ? "Kontext der gesamten gespeicherten Anforderung. Katalogstand " :
                "Context for the entire saved requirement. Catalogue revision ") + appendix.catalogueRevision();
    }
    private static String empty(boolean de) {
        return de ? "Für diesen Stand wurden keine Quellenhinweise festgehalten." : "No source matches were recorded for this revision.";
    }
    private static List<String> lines(Entry source, boolean de) {
        var lines = new ArrayList<String>();
        lines.add(source.scheme() + " · " + source.externalId() + " · " + (de ? "Fassung " : "Version ")
                + (source.version() == null ? (de ? "ohne Versionsangabe" : "unversioned source") : source.version()));
        lines.add(source.publisher() + " · " + source.jurisdiction() + " · " + (de ? "Freigabestatus " : "Release status ") + source.releaseStatus());
        if (!source.matchedTerms().isEmpty())
            lines.add((de ? "Gefundene Suchbegriffe · " : "Matched terms · ") + String.join(", ", source.matchedTerms()));
        lines.add(source.sourceUri());
        if (source.model() != null) {
            var names = new java.util.HashMap<String, String>();
            for (var node : source.model().nodes()) {
                names.put(node.id(), node.name());
                lines.add(node.name() + " · " + node.type() + " · " + node.id());
            }
            for (var edge : source.model().edges()) {
                var details = new ArrayList<String>();
                details.add(names.get(edge.source()));
                details.add(edge.type());
                details.add(names.get(edge.target()));
                new java.util.TreeMap<>(edge.qualifiers()).forEach((key, value) -> details.add(key + "=" + value));
                details.add(edge.id());
                lines.add(String.join(" · ", details));
            }
        }
        return lines;
    }
    static void html(StringBuilder out, AdministrativeReferenceAppendix appendix, boolean de) {
        if (appendix == null) return;
        out.append("<section><h2>").append(heading(de)).append("</h2><p>")
                .append(HtmlUtils.htmlEscape(scope(appendix, de))).append("</p>");
        if (appendix.sources().isEmpty()) out.append("<p>").append(empty(de)).append("</p>");
        for (var match : appendix.sources()) {
            out.append("<h3>").append(HtmlUtils.htmlEscape(match.title())).append("</h3>");
            for (var line : lines(match, de))
                out.append("<p>").append(HtmlUtils.htmlEscape(line)).append("</p>");
        }
        out.append("</section>");
    }
    static void word(WordDocumentWriter writer, AdministrativeReferenceAppendix appendix, boolean de) {
        if (appendix == null) return;
        writer.heading(heading(de), 1, null);
        writer.paragraph(scope(appendix, de));
        if (appendix.sources().isEmpty()) writer.paragraph(empty(de));
        for (var match : appendix.sources()) {
            writer.heading(match.title(), 2, null);
            for (var line : lines(match, de)) writer.paragraph(line);
        }
    }
}
