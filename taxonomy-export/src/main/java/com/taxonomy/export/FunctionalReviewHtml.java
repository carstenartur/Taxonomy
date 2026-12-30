package com.taxonomy.export;

import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.reformulation.Statement.SourceSpan;

import java.util.LinkedHashMap;
import java.util.Map;

/** Script-free entry point for recipients who cannot open the native exchange file. */
final class FunctionalReviewHtml {
    private static final String STYLE = """
            *{box-sizing:border-box}html{font:100%/1.5 system-ui,sans-serif;color:#142d40;background:#f2f6f7}
            body{margin:0 auto;max-width:64rem;padding:clamp(.85rem,3vw,2.4rem);overflow-wrap:anywhere}
            header{background:#12354a;color:white;padding:1.55rem;border-radius:.65rem}
            h1,h2,h3{line-height:1.25;text-wrap:pretty;break-after:avoid}
            h1{font-size:clamp(1.45rem,3vw,2rem);margin:.35rem 0 1rem}
            h2{margin:1.8rem 0 .75rem;font-size:1.3rem}h3{margin:0;font-size:1.05rem}
            p{margin:.4rem 0}article,aside{background:white;border:1px solid #cad7df;border-radius:.45rem;
            margin:.6rem 0;padding:1rem;break-inside:avoid}
            article{border-inline-start:4px solid #087770}aside,.open{background:#fff7e2;border-color:#be8128}
            a{color:#005d72;text-underline-offset:.18em}header a{color:#a6f1e7}
            nav{display:flex;flex-wrap:wrap;gap:.45rem 1rem;margin-top:1rem;font-weight:600}
            .quote{white-space:pre-wrap}small{font-size:.875rem}:target{outline:3px solid #bf7620;outline-offset:2px}
            [id]{scroll-margin-top:1rem}footer{margin-top:1.5rem;font-size:.875rem}
            @media print{@page{size:A4;margin:16mm}html{font-size:10pt;background:white}body{padding:0}
            header,header a{background:white;color:#142d40}header{padding:0}nav{display:none}
            article,aside{padding:.75rem}a{color:inherit}p{orphans:3;widows:3}}
            """;
    private final boolean de;
    private final StringBuilder html = new StringBuilder();
    private final Map<SourceSpan, String> sources = new LinkedHashMap<>();

    FunctionalReviewHtml(boolean de) { this.de = de; }

    String render(FunctionalExchange.Target target, FunctionalDesign design, String original,
            RequirementEvidenceRegister register, String key, String title, String snapshot, boolean replay) {
        var sections = FunctionalDesignSections.details(design, original, register, de);
        sources.putAll(sections.sourceIds());
        String nativeFile = target == FunctionalExchange.Target.VISIO ? "diagram.vsdx" : "model.archimate.xml";
        String heading = key == null || key.isBlank() ? escape(title)
                : title == null || title.isBlank() || key.equalsIgnoreCase(title.strip()) ? escape(key)
                : escape(key) + " · " + escape(title);
        html.append("<!doctype html><html lang=\"").append(de ? "de" : "en").append("\"><meta charset=utf-8>")
                .append("<meta name=viewport content=\"width=device-width,initial-scale=1\">")
                .append("<meta http-equiv=Content-Security-Policy content=\"default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'\">")
                .append("<title>").append(heading).append("</title><style>").append(STYLE).append("</style><body>")
                .append("<header id=top><strong>Taxonomy · ").append(escape(sections.summary().title()))
                .append(replay ? " · DEMO" : "").append("</strong><h1>").append(heading).append("</h1>");
        sections.summary().lines().forEach(this::paragraph);
        html.append("<nav>").append(link(nativeFile, nativeFile)).append(link("functional-design.taxdsl", "TaxDSL"))
                .append(link("manifest.json", t("Prüfsummen und Verluste", "Checksums and losses"))).append("</nav></header>")
                .append("<nav>").append(link("#steps", design.steps().size() + t(" Schritte", " steps")))
                .append(link("#handoffs", design.transfers().size() + t(" Übergaben", " handoffs")));
        if (sections.questions() != null) html.append(link("#open", t("Offene Punkte", "Open issues")));
        if (sections.criteria() != null) html.append(link("#criteria", t("Prüfkriterien", "Criteria")));
        html.append(link("#sources", t("Belegstellen", "Sources"))).append(link("#original", t("Originaltext", "Original text")))
                .append("</nav><main>");
        if (sections.questions() != null) {
            html.append("<h2 id=open>").append(escape(sections.questions().title())).append("</h2><aside>");
            for (var review : design.reviewQuestions())
                html.append("<p>").append(escape(FunctionalDesignSections.reviewQuestion(review, de)))
                        .append(" · ").append(cite(review.source())).append("</p>");
            design.gaps().forEach(this::paragraph);
            for (var span : design.unassessedSources())
                html.append("<p>").append(t("Noch nicht geprüft · ", "Unassessed · ")).append(cite(span)).append("</p>");
            html.append("</aside>");
        }
        html.append("<h2 id=handoffs>").append(escape(sections.handoffs().title())).append("</h2>");
        if (design.transfers().isEmpty()) sections.handoffs().lines().forEach(this::paragraph);
        for (var transfer : design.transfers()) {
            html.append("<article><h3>").append(stepLink(transfer.fromStep())).append(" → ").append(stepLink(transfer.toStep()))
                    .append(" · ").append(escape(transfer.object())).append("</h3>");
            paragraph(transfer.state());
            if (transfer.derivation() != null) paragraph(FunctionalDesignSections.origin(transfer.derivation(), de));
            if (transfer.reference() != null && !transfer.reference().isBlank()) paragraph(transfer.reference());
            html.append(cite(transfer.source())).append("</article>");
        }
        html.append("<h2 id=steps>").append(t("Schritte und Vorgaben", "Steps and requirements")).append("</h2>");
        for (int i = 0; i < design.steps().size(); i++) {
            var step = design.steps().get(i);
            var section = sections.steps().get(i);
            html.append("<article id=\"").append(step.id()).append("\"");
            if (step.kind() == RequirementDuty.Kind.PROHIBITION) html.append(" class=open");
            html.append("><h3>").append(escape(section.title())).append("</h3>");
            for (String line : section.lines()) {
                if (!line.equals(t("Quelle ", "Source ") + sources.get(step.source()))) paragraph(line);
            }
            html.append(cite(step.source())).append("</article>");
        }
        if (sections.criteria() != null) {
            html.append("<h2 id=criteria>").append(escape(sections.criteria().title())).append("</h2>");
            for (var duty : register.duties()) {
                html.append("<article>").append(escape(FunctionalDesignSections.dutySummary(duty, de)))
                        .append(" · ").append(cite(duty.span())).append("</article>");
            }
        }
        html.append("<h2 id=sources>").append(t("Belegstellen im Originaltext", "Passages in the original text")).append("</h2>");
        paragraph(t("Positionen in UTF-16 ab 0, Ende jeweils ausschließlich.", "Zero-based UTF-16 positions with exclusive end offsets."));
        sources.forEach((span, id) -> html.append("<article id=").append(id).append("><strong>").append(id)
                .append(" [").append(span.start()).append(", ").append(span.end()).append(")</strong><p class=quote>")
                .append(original.equals(span.exactText()) ? link("#original", t("Gesamter Originaltext", "Full original text"))
                        : escape(span.exactText())).append("</p></article>"));
        html.append("<h2 id=original>").append(t("Ausgangsanforderung", "Source requirement")).append("</h2><p class=quote>")
                .append(escape(original)).append("</p></main><footer>Snapshot · ").append(escape(snapshot))
                .append("<br>SHA-256 · ").append(design.sourceSha256()).append("<p>")
                .append(link("#top", t("Zum Anfang", "Back to top"))).append("</p></footer></body></html>");
        return html.toString();
    }

    private String cite(SourceSpan span) {
        String id = java.util.Objects.requireNonNull(sources.get(span));
        return link("#" + id, t("Quelle ", "Source ") + id);
    }

    private String t(String german, String english) { return de ? german : english; }
    private void paragraph(String text) { html.append("<p>").append(escape(text)).append("</p>"); }
    private static String stepLink(String id) { return link("#" + id, id); }
    private static String link(String href, String text) {
        return "<a href=\"" + href + "\">" + escape(text) + "</a>";
    }
    private static String escape(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
