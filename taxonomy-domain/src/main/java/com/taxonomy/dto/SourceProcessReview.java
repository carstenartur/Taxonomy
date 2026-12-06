package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A reading of explicit source clauses, independent of the catalogue and any design evidence. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SourceProcessReview(String sourceSha256, List<Clause> clauses, int unexaminedSentences) {
    /** Absolute UTF-16 offsets into the same source revision, end exclusive. */
    public record Range(int start, int end) {
        public String text(String original) { return original.substring(start, end); }
    }
    public record Transfer(Range sender, Range verb, Range recipient, Range object) { }
    public enum Kind { TRANSFER, CONDITION, OTHERWISE }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Clause(Kind kind, Range span, Range condition, Range action, Integer alternativeTo, Transfer transfer) { }

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final String CONDITION_WORDS = "wenn|falls|sofern|sobald|im Falle|if|when|unless|once|in case of";
    private static final String OTHERWISE_WORDS = "andernfalls|sonst|otherwise";
    private static final Pattern CONDITIONAL = Pattern.compile("^(?:" + CONDITION_WORDS + ")\\b", FLAGS);
    // "Bei der Eingangsstelle" names a place. Only an explicit quantity threshold identifies this kind of decision.
    private static final Pattern QUANTIFIED = Pattern.compile(
            "^(?iu:bei)\\s+(?:(?iu:einem|einer|dem|der)\\s+\\p{Lu}[\\p{L}-]+\\s+(?:(?iu:von)\\s+)?)?"
                    + "(?iu:mehr als|weniger als|mindestens|höchstens|genau|unter|über)\\s+"
                    + "(?:[+−-]?\\d|(?iu:ein(?:s|e[nmrs]?)?|zwei|drei|vier|fünf|sechs|sieben|acht|neun|zehn|elf|zwölf)\\b)");
    private static final Pattern INVERSION = Pattern.compile(
            "^(?:ist|sind|liegt|liegen|fehlt|fehlen|stimmt|stimmen|erreicht|überschreitet|unterschreitet)\\b", FLAGS);
    private static final Pattern OTHERWISE = Pattern.compile("^(" + OTHERWISE_WORDS + ")\\b(,)?\\s*", FLAGS);
    private static final Pattern ENGLISH_SUBJECT = Pattern.compile("^(?:the|a|an|he|she|it|they|we|you|this|that)\\b", FLAGS);
    private static final Pattern EMBEDDED = Pattern.compile("\\b(?:" + CONDITION_WORDS + "|" + OTHERWISE_WORDS + ")\\b", FLAGS);
    private static final String DE_NOUN = "\\p{Lu}[\\p{L}-]*";
    private static final String DE_ACTOR = "(?<sender>(?i:der|die|das) " + DE_NOUN + ")";
    private static final String DE_VERB = "(?<verb>(?i:sendet|schickt|übergibt|übermittelt|liefert|meldet))";
    private static final String DE_REST = " (?<recipient>(?i:dem|der) " + DE_NOUN
            + ") (?<object>(?i:den|die|das|einen|eine|ein) " + DE_NOUN + ")[.!]?";
    private static final String DE_ADDRESSED = " (?<object>(?i:den|die|das|einen|eine|ein) " + DE_NOUN
            + ") (?i:an) (?<recipient>(?i:den|die|das) " + DE_NOUN + ")[.!]?";
    private static final Pattern GERMAN_ADDRESSED = Pattern.compile(DE_ACTOR + " " + DE_VERB + DE_ADDRESSED);
    private static final Pattern INVERTED_ADDRESSED = Pattern.compile(DE_VERB + " " + DE_ACTOR + DE_ADDRESSED);
    private static final Pattern GERMAN = Pattern.compile(DE_ACTOR + " " + DE_VERB + DE_REST);
    private static final Pattern INVERTED_GERMAN = Pattern.compile(DE_VERB + " " + DE_ACTOR + DE_REST);
    private static final Pattern ENGLISH = Pattern.compile(
            "(?<sender>the [\\p{L}-]+) (?<verb>sends|delivers|forwards|submits|returns|hands) "
                    + "(?<object>(?:the|a|an) [\\p{L}-]+) to (?<recipient>the [\\p{L}-]+)[.!]?", FLAGS);

    /** Coordinates and their original text share the same register and are kept together only during rendering. */
    public record Reading(String original, SourceProcessReview review) { }

    public static Reading read(RequirementEvidenceRegister register) {
        if (register.version() < 7 || register.passages().isEmpty()) return null;
        var original = register.sourceText();
        var sentences = BreakIterator.getSentenceInstance(Locale.ROOT);
        sentences.setText(original);
        var clauses = new ArrayList<Clause>();
        Clause previous = null;
        int unexamined = 0;
        for (int start = sentences.first(), end = sentences.next(); end != BreakIterator.DONE; start = end, end = sentences.next()) {
            if (clauses.size() >= 128 || end - start > 4096) {
                unexamined++;
                previous = null;
                continue;
            }
            var sentence = trim(original, start, end);
            var clause = read(original, sentence, previous);
            if (clause != null) clauses.add(clause);
            previous = clause; // An intervening sentence breaks the link, even when it contains no recognised wording.
        }
        return clauses.isEmpty() && unexamined == 0 ? null
                : new Reading(original, new SourceProcessReview(register.sourceSha256(), List.copyOf(clauses), unexamined));
    }

    private static Clause read(String original, Range sentence, Clause previous) {
        String text = sentence.text(original);
        if (text.isEmpty() || text.endsWith("?") || DeferredDesignChoice.matches(text)) return null;
        var otherwise = OTHERWISE.matcher(text);
        if (otherwise.find()) {
            var action = trim(original, sentence.start() + otherwise.end(), sentence.end());
            boolean nested = EMBEDDED.matcher(text).region(otherwise.end(), text.length()).find();
            if (!nested && "otherwise".equalsIgnoreCase(otherwise.group(1)) && otherwise.group(2) == null
                    && !ENGLISH_SUBJECT.matcher(action.text(original)).find()) return null;
            Integer preceding = !nested && previous != null && previous.kind() == Kind.CONDITION && previous.action() != null
                    ? previous.span().start() : null;
            return new Clause(Kind.OTHERWISE, sentence, null, action, preceding, transfer(original, action));
        }
        int comma = text.indexOf(',');
        if (CONDITIONAL.matcher(text).find() || QUANTIFIED.matcher(text).find() || comma > 0 && INVERSION.matcher(text).find()) {
            // Multiple delimiters, nested conditions, and unsigned nominal conditions need human interpretation.
            if (comma <= 0 || comma != text.lastIndexOf(',') || text.indexOf(';') >= 0
                    || EMBEDDED.matcher(text).region(1, text.length()).find())
                return new Clause(Kind.CONDITION, sentence, null, null, null, null);
            var guard = trim(original, sentence.start(), sentence.start() + comma);
            var action = trim(original, sentence.start() + comma + 1, sentence.end());
            if (action.start() == action.end()) return new Clause(Kind.CONDITION, sentence, null, null, null, null);
            return new Clause(Kind.CONDITION, sentence, guard, action, null, transfer(original, action));
        }
        var handoff = transfer(original, sentence);
        return handoff == null ? null : new Clause(Kind.TRANSFER, sentence, null, sentence, null, handoff);
    }

    private static Transfer transfer(String original, Range action) {
        for (var pattern : List.of(GERMAN, INVERTED_GERMAN, GERMAN_ADDRESSED, INVERTED_ADDRESSED, ENGLISH)) {
            var candidate = pattern.matcher(original).region(action.start(), action.end());
            if (candidate.matches()) return new Transfer(group(candidate, "sender"), group(candidate, "verb"),
                    group(candidate, "recipient"), group(candidate, "object"));
        }
        return null;
    }

    private static Range group(Matcher matcher, String name) { return new Range(matcher.start(name), matcher.end(name)); }

    private static Range trim(String original, int start, int end) {
        while (start < end && Character.isWhitespace(original.charAt(start))) start++;
        while (end > start && Character.isWhitespace(original.charAt(end - 1))) end--;
        return new Range(start, end);
    }
}
