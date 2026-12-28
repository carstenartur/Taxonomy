package com.taxonomy.dto;

import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.regex.Pattern;

/** One controlled obligation per physical line. Preserve the wording and UTF-16 offsets verbatim. */
record ExplicitObligation(String actor, String role, String action, boolean linked) {
    private static final Pattern ORDER = Pattern.compile("(?iu)^(?:then|next|danach|anschließend|zuletzt)\\h*+:\\h*+");
    private static final Pattern MODAL = Pattern.compile("(?iuU)\\b(?:must|shall|muss|müssen)\\b");
    private static final Pattern EXCLUDED = Pattern.compile(
            "(?iuU)\\b(?:no|not|never|unless|if|when|while|provided|until|without|only|except|before|after"
            + "|nicht|nie|niemals|ohne|kein\\w*|falls|wenn|sofern|solange|sobald|nur|außer|bevor|nachdem"
            + "|bei|soweit|vorausgesetzt|niemand|nichts|werden|worden|sein|nobody|nothing|neither|be|been"
            + "|oder|or|and|und|nor|weder|noch|but|aber|otherwise|sonst|darf|dürfen|may|should|soll|sollen)\\b");
    private static final Pattern CONDITION = Pattern.compile(
            "(?iuU)\\b(?:im\\h++falle?|im\\h++(?:notfall|ausfall|fehlerfall|bedarfsfall)|unter\\h++der\\h++bedingung|in\\h++case"
            + "|as\\h++(?:needed|required)|on\\h++request|in\\h++the\\h++event)\\b");
    private static final Pattern WORDS = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} \\t-]*+");

    static ExplicitObligation parse(String text) {
        if (text.isBlank() || text.length() > 1200) return null;
        var prefix = ORDER.matcher(text);
        boolean linked = prefix.find();
        String line = text.substring(linked ? prefix.end() : 0, text.endsWith(".") ? text.length() - 1 : text.length());
        var modal = MODAL.matcher(line);
        if (!modal.find() || EXCLUDED.matcher(line).find() || CONDITION.matcher(line).find()) return null;
        int left = modal.start(), right = modal.end();
        if (left == 0 || right == line.length() || !Character.isWhitespace(line.charAt(left - 1))
                || !Character.isWhitespace(line.charAt(right)) || modal.find()) return null;
        String subject = line.substring(0, left).strip();
        String action = line.substring(right).strip();
        String role = "";
        int at = subject.indexOf('(');
        if (at >= 0) {
            if (at == 0 || !Character.isWhitespace(subject.charAt(at - 1)) || !subject.endsWith(")")) return null;
            role = subject.substring(at + 1, subject.length() - 1).strip();
            if (!WORDS.matcher(role).matches()) return null;
            subject = subject.substring(0, at).strip();
        }
        if (!WORDS.matcher(subject).matches() || !WORDS.matcher(action).matches()) return null;
        return new ExplicitObligation(subject, role, action, linked);
    }

    static boolean wholeLine(String original, SourceSpan span) {
        int left = span.start(), right = span.end();
        while (left > 0 && original.charAt(left - 1) != '\n')
            if (!Character.isWhitespace(original.charAt(--left))) return false;
        while (right < original.length() && original.charAt(right) != '\n')
            if (!Character.isWhitespace(original.charAt(right++))) return false;
        return true;
    }

    static boolean adjacent(String original, SourceSpan from, SourceSpan to) {
        if (from.end() >= to.start()) return false;
        String separator = original.substring(from.end(), to.start());
        return separator.isBlank() && separator.indexOf('\n') >= 0 && separator.indexOf('\n') == separator.lastIndexOf('\n');
    }
}
