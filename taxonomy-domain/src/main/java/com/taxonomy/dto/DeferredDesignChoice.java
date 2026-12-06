package com.taxonomy.dto;

import java.text.BreakIterator;
import java.util.Locale;
import java.util.regex.Pattern;

/** An explicit, standalone deferral can be reported without using it to choose a catalogue element. */
public final class DeferredDesignChoice {
    private DeferredDesignChoice() {}

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern MARKER = Pattern.compile("offen|ungeklärt|festgelegt|später|open|undecided|chosen|selected|specified", FLAGS);
    private static final String WORD = "[\\p{L}\\p{M}-]++";
    // Keep both the subject and the predicate narrow. A physical opening, a duty to choose,
    // an independent action or a conditional clause must still reach catalogue retrieval.
    private static final Pattern GERMAN = Pattern.compile(
            "(?:(?:der|die|das|ein|eine)\\s+)?"
            + "(?:[\\p{L}-]*format|(?:benachrichtigungs|zustell|versand|übermittlungs|übertragungs)weg|versandart)"
            + "(?:\\s+(?:für|der|des|zur|zum)\\s+(?:(?:die|den|das|eine|einen|ein)\\s+)?" + WORD + "){0,2}"
            + "\\s+(?:(?:ist|bleibt)\\s+(?:noch offen|(?:noch )?ungeklärt|(?:noch )?nicht festgelegt)"
            + "|wird (?:erst )?später (?:gewählt|ausgewählt|festgelegt))[.!]?", FLAGS);
    private static final Pattern ENGLISH = Pattern.compile(
            "(?:the |a )?(?:(?:delivery|notification|publication|file|export|output) (?:format|method|channel))"
            + "(?: (?:for|of) (?:the |a |an )?" + WORD + "){0,2}"
            + " (?:(?:is|remains) (?:still )?undecided|(?:is |has )?not (?:yet )?(?:been )?(?:chosen|selected|specified)"
            + "|will be (?:chosen|selected|specified) later)[.!]?", FLAGS);

    static boolean matches(String sentence) {
        String wording = sentence.strip();
        return GERMAN.matcher(wording).matches() || ENGLISH.matcher(wording).matches();
    }

    /** Preserve exact substantive wording; original text and offsets are retained separately by the caller. */
    public static String catalogueWording(String original) {
        if (original == null) return "";
        if (!MARKER.matcher(original).find()) return original;
        var sentences = BreakIterator.getSentenceInstance(Locale.ROOT);
        sentences.setText(original);
        StringBuilder retained = null;
        int copied = 0;
        for (int start = sentences.first(), end = sentences.next(); end != BreakIterator.DONE; start = end, end = sentences.next()) {
            if (matches(original.substring(start, end))) {
                if (retained == null) retained = new StringBuilder(original.length());
                retained.append(original, copied, start);
                copied = end;
            }
        }
        return retained == null ? original : retained.append(original, copied, original.length()).toString().strip();
    }
}
