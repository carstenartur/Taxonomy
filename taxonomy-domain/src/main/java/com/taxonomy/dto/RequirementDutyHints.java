package com.taxonomy.dto;

import com.taxonomy.reformulation.Statement.SourceSpan;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Bounded navigation hints for retrieval and assessment. None of the cues asserts a duty or resolves a reference. */
public final class RequirementDutyHints {
    private static final int MAX_SOURCE = 8192;
    private static final int MAX_FRAGMENTS = 48;
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS;
    private static final Pattern SEGMENT_BREAK = Pattern.compile("[;\\r\\n]+");
    private static final Pattern AND = words("und|and");
    private static final Pattern SCOPE = words("bei Bedarf|erst nach|nur wenn|nur bei|auch wenn|wenn|sofern|falls|bei|nach|vor|"
            + "only if|only after|in case of|as long as|on request|if necessary|if|when|unless|after|before|upon|during");
    private static final Pattern NEGATION = words("nicht|kein(?:e|er|en|em|es)?|nie|niemals|weder|ohne|"
            + "no|not|never|neither|without|cannot|forbidden|prohibited");
    private static final Pattern UNCERTAIN_JOIN = words("oder|entweder|weder|noch|or|either|neither|nor|unless|"
            + "wenn|sofern|falls|except|if|when");
    private static final Pattern REFERENT = words("dies(?:e|en|em|es|er)?|dabei|hierbei|dafür|"
            + "derselben|demselben|desselben|those|that same|these|this|it|its|them|their");
    private static final Pattern DETERMINER_BEFORE = Pattern.compile(
            "\\b(?:der|die|das|dem|den|des|ein(?:e|en|em|es|er)?|seine[nmr]?|ihre[nmr]?|alle[nmr]?)\\s+$", FLAGS);
    private static final Pattern GERMAN = words("der|die|das|des|dem|ein|eine|einer|eines|muss|soll|müssen|können|"
            + "kann|sollen|darf|dürfen|werden|und");
    private static final Pattern GERMAN_WORD = Pattern.compile("(?<![\\p{L}\\p{M}])[a-zäöüß]++");
    private static final Set<String> GERMAN_AUXILIARIES = Set.of("können", "müssen", "sollen", "dürfen", "werden", "sein");
    private static final Pattern GERMAN_NON_ACTION = Pattern.compile(
            "deren|dessen|denen|ihren|ihnen|einen|einem|eines|allen|jedem|jeden|diesen|welchen|wurden|"
            + "[a-zäöüß]+(?:lichen|ischen|enden|ierten|igten|enen|erten)");
    private static final Pattern AUXILIARY_SEPARATOR = Pattern.compile("\\s++");
    private static final Pattern SENTENCE_END = Pattern.compile("[.,!?\\s]*+$");
    // Require an English predicate cue, rather than splitting noun lists after 'and'.
    private static final Pattern ENGLISH_MODAL = Pattern.compile(
            "\\b(?:must|shall|should|can|may|will)\\s+(?:(?:not|never)\\s+)?(?:be\\s+)?(?<verb>(?!(?:be|have|not)\\b)[a-z]+)\\b", FLAGS);
    private static final Pattern ENGLISH_COORDINATE = Pattern.compile(
            "^\\s*(?:(?:then|later|also|never)\\s+)?(?<verb>accept|allow|archive|check|collect|compare|create|"
            + "delete|display|download|export|fetch|find|generate|import|keep|log|maintain|monitor|notify|open|"
            + "persist|prevent|process|provide|publish|query|read|record|recover|reject|report|request|retain|"
            + "retrieve|return|save|search|send|show|store|submit|track|update|upload|validate|verify|view|write)\\b", FLAGS);

    private static final ScopedValue<Input> CURRENT = ScopedValue.newInstance();
    private static final RequirementDutyHints UNAVAILABLE = new RequirementDutyHints(List.of(), false);
    private final List<Fragment> fragments;
    private final boolean complete;

    private static Pattern words(String alternatives) {
        return Pattern.compile("\\b(?:" + alternatives + ")\\b", FLAGS);
    }

    /**
     * All positions use Java UTF-16 offsets into the unchanged input. The enclosing sentence retains
     * shared actors, modals and objects. A previous context is an invitation to read, never a resolved antecedent.
     * Condition and polarity entries are literal cue words; their complete semantic scope needs review.
     */
    public record Fragment(SourceSpan span, SourceSpan sentence, SourceSpan previousContext, SourceSpan action,
                           List<SourceSpan> conditionCues, List<SourceSpan> negationCues, boolean ambiguous) {
        public Fragment {
            conditionCues = List.copyOf(conditionCues);
            negationCues = List.copyOf(negationCues);
        }
        public int start() { return span.start(); }
        public int end() { return span.end(); }
        public String text() { return span.exactText(); }
    }

    private RequirementDutyHints(List<Fragment> fragments, boolean complete) {
        this.fragments = List.copyOf(fragments);
        this.complete = complete;
    }

    /** Empty and incomplete when the entire source cannot be indexed within the limits. Always retain full-source retrieval. */
    public List<Fragment> fragments() { return fragments; }
    public boolean isComplete() { return complete; }

    private static final class Input {
        private final String source;
        private RequirementDutyHints result;
        Input(String source) { this.source = source; }
        synchronized RequirementDutyHints get() {
            if (result == null) result = extract(source);
            return result;
        }
    }

    /** One lazy, immutable result for this traversal; concurrent or nested analyses keep independent lifetimes. */
    public static ScopedValue.Carrier scope(String source) {
        return ScopedValue.where(CURRENT, new Input(source));
    }

    public static RequirementDutyHints analyze(String source) {
        var input = CURRENT.isBound() ? CURRENT.get() : null;
        return input != null && Objects.equals(source, input.source) ? input.get() : extract(source);
    }

    private static RequirementDutyHints extract(String source) {
        if (source == null || source.length() > MAX_SOURCE || source.isBlank()) return UNAVAILABLE;
        var result = new ArrayList<Fragment>();
        var sentences = BreakIterator.getSentenceInstance(Locale.ROOT);
        sentences.setText(source);
        SourceSpan previous = null;
        for (int start = sentences.first(), end = sentences.next(); end != BreakIterator.DONE;
             start = end, end = sentences.next()) {
            int begin = start;
            var breaks = SEGMENT_BREAK.matcher(source).region(start, end);
            while (breaks.find()) {
                previous = addSentence(source, begin, breaks.start(), previous, result);
                if (result.size() > MAX_FRAGMENTS) return UNAVAILABLE;
                begin = breaks.end();
            }
            previous = addSentence(source, begin, end, previous, result);
            if (result.size() > MAX_FRAGMENTS) return UNAVAILABLE;
        }
        return result.isEmpty() ? UNAVAILABLE : new RequirementDutyHints(result, true);
    }

    private static SourceSpan addSentence(String source, int start, int end, SourceSpan previous, List<Fragment> result) {
        var sentence = trim(source, start, end);
        if (sentence == null) return previous;
        String text = sentence.exactText();
        var context = REFERENT.matcher(text).find() ? previous : null;
        var joins = AND.matcher(source).region(sentence.start(), sentence.end());
        int begin = sentence.start();
        boolean german = GERMAN.matcher(text).find();
        // Disjunction, nested syntax and shared restrictions are deliberately left for interpretation.
        boolean nested = AND.matcher(text).results().limit(13).count() > 12 || UNCERTAIN_JOIN.matcher(text).find() || text.indexOf('(') >= 0 || text.indexOf('"') >= 0;
        while (!nested && joins.find()) {
            var left = trim(source, begin, joins.start());
            var right = trim(source, joins.end(), sentence.end());
            if (left == null || right == null) continue;
            if (NEGATION.matcher(left.exactText()).find() || SCOPE.matcher(left.exactText()).find()) continue;
            var nextJoin = AND.matcher(source).region(right.start(), right.end());
            var immediate = nextJoin.find() ? trim(source, right.start(), nextJoin.start()) : right;
            var firstAction = predicate(source, left, german);
            var nextAction = immediate == null ? null : predicate(source, immediate, german);
            if (firstAction == null || nextAction == null) continue;
            addFragment(source, left, sentence, context, firstAction, result);
            if (result.size() > MAX_FRAGMENTS) return sentence;
            begin = right.start();
        }
        var last = trim(source, begin, sentence.end());
        addFragment(source, last, sentence, context, predicate(source, last, german), result);
        return sentence;
    }

    private static void addFragment(String source, SourceSpan span, SourceSpan sentence, SourceSpan context,
                                    SourceSpan action, List<Fragment> result) {
        boolean ambiguous = context != null || span.exactText().endsWith("?") || AND.matcher(span.exactText()).find()
                || UNCERTAIN_JOIN.matcher(span.exactText()).find();
        result.add(new Fragment(span, sentence, context, action, cues(source, span, SCOPE),
                cues(source, span, NEGATION), ambiguous));
    }

    private static SourceSpan predicate(String source, SourceSpan span, boolean german) {
        if (german) return germanPredicate(source, span);
        var verb = ENGLISH_MODAL.matcher(source).region(span.start(), span.end());
        if (!verb.find()) {
            verb = ENGLISH_COORDINATE.matcher(source).region(span.start(), span.end());
            if (!verb.find()) return null;
        }
        return exact(source, verb.start("verb"), verb.end("verb"));
    }

    private static SourceSpan germanPredicate(String source, SourceSpan span) {
        // Read each word once. A predicate may be followed only by space-separated auxiliaries.
        var words = GERMAN_WORD.matcher(source).region(span.start(), span.end());
        var spaces = AUXILIARY_SEPARATOR.matcher(source);
        int previousEnd = span.start();
        int actionStart = -1;
        int actionEnd = -1;
        while (words.find()) {
            String word = words.group();
            if (GERMAN_AUXILIARIES.contains(word)) {
                if (!spaces.region(previousEnd, words.start()).matches()) actionStart = -1;
            } else {
                actionStart = germanActionWord(word) ? words.start() : -1;
                actionEnd = words.end();
            }
            previousEnd = words.end();
        }
        if (actionStart < 0 || !SENTENCE_END.matcher(source).region(previousEnd, span.end()).lookingAt()
                || DETERMINER_BEFORE.matcher(source).region(span.start(), actionStart).find()) return null;
        return exact(source, actionStart, actionEnd);
    }

    private static boolean germanActionWord(String word) {
        int length = word.length();
        boolean infinitive = length >= 5 && word.endsWith("en")
                || length >= 6 && (word.endsWith("eln") || word.endsWith("ern"));
        int participlePrefix = word.indexOf("ge");
        boolean participle = word.endsWith("t") && participlePrefix >= 0 && participlePrefix <= length - 5;
        return (infinitive || participle) && !GERMAN_NON_ACTION.matcher(word).matches();
    }

    private static List<SourceSpan> cues(String source, SourceSpan span, Pattern expression) {
        var matcher = expression.matcher(source).region(span.start(), span.end());
        var result = new ArrayList<SourceSpan>();
        while (matcher.find()) result.add(exact(source, matcher.start(), matcher.end()));
        return result;
    }

    private static SourceSpan trim(String source, int start, int end) {
        while (start < end && Character.isWhitespace(source.charAt(start))) start++;
        while (end > start && Character.isWhitespace(source.charAt(end - 1))) end--;
        return start == end ? null : exact(source, start, end);
    }

    private static SourceSpan exact(String source, int start, int end) {
        return new SourceSpan(start, end, source.substring(start, end));
    }
}
