package com.taxonomy.dto;

import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.regex.Pattern;

/** Labelled lines or adjacent sentences with explicit order. Preserve UTF-16 offsets verbatim. */
record ExplicitObligation(String actor, String role, String action, boolean linked) {
    private static final Pattern ORDER = Pattern.compile("(?iu)^(?:then|next|danach|anschließend|zuletzt)\\h*+:\\h*+");
    private static final Pattern PROSE = Pattern.compile("(?iuU)(?:(then|afterwards),?|danach|anschließend)\\h++(?=\\p{L})");
    private static final String NOUN = "(?-i:\\p{Lu})[\\p{L}\\p{M}-]*+";
    private static final Pattern SUBJECT = Pattern.compile("(?iuU)(?:(?:the|an?)\\h++\\p{L}[\\p{L}-]*+"
            + "|(?:der|die|das|eine?)\\h++" + NOUN + "|" + NOUN + "(?:\\h++" + NOUN + ")?)");
    // Inversion places the actor after the modal. Require a clear noun boundary, never split a
    // genitive or multi-word actor by counting tokens.
    private static final Pattern INVERTED = Pattern.compile("(?iuU)(?:muss|müssen)\\h++((?:der|die|das)\\h++" + NOUN
            + ")\\h++((?:den|die|das|ein|eine|einen)\\h++" + NOUN + "\\h++(?-i:\\p{Ll}+(?:en|eln|ern)))");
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

    static ExplicitObligation parse(String text, boolean allowProseConnector) {
        if (text.isBlank() || text.length() > 1200) return null;
        var prefix = ORDER.matcher(text);
        var connector = PROSE.matcher(text);
        boolean prose = allowProseConnector && connector.lookingAt();
        int offset = prose ? connector.end() : prefix.find() ? prefix.end() : 0;
        String line = text.substring(offset, text.endsWith(".") ? text.length() - 1 : text.length());
        var modal = MODAL.matcher(line);
        if (!modal.find() || EXCLUDED.matcher(line).find() || CONDITION.matcher(line).find()) return null;
        if (prose && connector.group(1) == null) {
            var inverted = INVERTED.matcher(line);
            return inverted.matches() ? new ExplicitObligation(inverted.group(1), "", inverted.group(2), true) : null;
        }
        if (prose && !modal.group().equalsIgnoreCase("must") && !modal.group().equalsIgnoreCase("shall")) return null;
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
        return new ExplicitObligation(subject, role, action, offset > 0);
    }

    /** A prose chain starts at a line boundary. Never restart inside a quote or a conditional. */
    static boolean bounded(String original, SourceSpan span, String actor, boolean connected) {
        int left = span.start(), right = span.end();
        while (left > 0 && original.charAt(left - 1) != '\n' && Character.isWhitespace(original.charAt(left - 1))) left--;
        while (right < original.length() && original.charAt(right) != '\n' && Character.isWhitespace(original.charAt(right))) right++;
        boolean startsLine = left == 0 || original.charAt(left - 1) == '\n';
        boolean endsLine = right == original.length() || original.charAt(right) == '\n';
        boolean prose = PROSE.matcher(span.exactText()).lookingAt();
        // An older saved first line may include a leading "Then" in the actor itself.
        if (startsLine && endsLine) return !prose || !connected && span.exactText().startsWith(actor);
        if (!SUBJECT.matcher(actor).matches() || ORDER.matcher(span.exactText()).find()) return false;
        if (startsLine && prose) return false;
        if (!startsLine && !(prose && connected)) return false;
        return endsLine || span.exactText().endsWith(".") && right > span.end()
                && PROSE.matcher(original).region(right, original.length()).lookingAt();
    }

    static boolean adjacent(String original, SourceSpan from, SourceSpan to) {
        if (from.end() >= to.start()) return false;
        String separator = original.substring(from.end(), to.start());
        if (!separator.isBlank()) return false;
        if (PROSE.matcher(to.exactText()).lookingAt())
            return from.exactText().endsWith(".") && separator.chars().allMatch(c -> c == ' ' || c == '\t');
        return separator.indexOf('\n') >= 0 && separator.indexOf('\n') == separator.lastIndexOf('\n');
    }
}
