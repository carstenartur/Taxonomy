package com.taxonomy.reporting.render.document;

import org.apache.poi.xwpf.usermodel.XWPFParagraph;

import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Presentation-only bridge from imported catalogue markup to the existing report text renderer. */
public final class CatalogueReportText {
    private static final Pattern LIST_ITEM = Pattern.compile("(?m)^(\\*+)[ \\t]+(?=\\S)");
    private static final Pattern EMPHASIS = Pattern.compile("(?<!')('{2,3})(?!')(.+?)(?<!')'{2,3}(?!')");

    private CatalogueReportText() { }

    public static String html(String source) {
        return RequirementReportText.html(markdown(source));
    }

    public static void write(String source, Supplier<XWPFParagraph> paragraphs, int fontSize) {
        RequirementReportText.write(markdown(source), paragraphs, fontSize);
    }

    private static String markdown(String source) {
        String lists = LIST_ITEM.matcher(Objects.toString(source, "")).replaceAll(match ->
                "    ".repeat(match.group(1).length() - 1) + "- ");
        // Only the catalogue's wiki delimiters supply emphasis. Other stars and backslashes are content.
        String literal = lists.replace("\\", "\\\\").replace("*", "\\*");
        // Imported descriptions also contain paired three/two-apostrophe delimiters.
        // Single apostrophes and unmatched quotation markers remain literal text.
        return EMPHASIS.matcher(literal).replaceAll(match -> {
            String marker = match.group(1).length() == 3 ? "**" : "*";
            return java.util.regex.Matcher.quoteReplacement(marker + match.group(2) + marker);
        });
    }
}
