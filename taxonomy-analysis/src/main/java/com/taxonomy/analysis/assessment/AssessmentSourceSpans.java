package com.taxonomy.analysis.assessment;

import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.identity.StableIdentityHash;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** A bounded offer of whole source sentences and numbered token boundaries on the exact request text. */
public final class AssessmentSourceSpans {
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+|[^\\p{javaWhitespace}]");
    private static final int MAX_TOKENS = 320;
    private static final Pattern TOKEN_RANGE = Pattern.compile("\\[([1-9][0-9]{0,2}),([1-9][0-9]{0,2})\\]");
    private final String source;
    private final String selectionId;
    private final List<Span> sentences;
    private final List<Span> tokens;
    private final List<String> labels;

    private record Span(int start, int end) {
        String text(String source) { return source.substring(start, end); }
    }

    private AssessmentSourceSpans(String source, List<Span> sentences, List<Span> tokens) {
        this.source = source;
        this.selectionId = StableIdentityHash.sha256("assessment-source-selection-v1\0" + source);
        this.sentences = List.copyOf(sentences);
        this.tokens = List.copyOf(tokens);
        this.labels = java.util.stream.IntStream.rangeClosed(1, sentences.size()).mapToObj(i -> "S" + i).toList();
    }

    public static AssessmentSourceSpans offer(String source) {
        if (source == null || source.isBlank() || source.length() > 4096) return null;
        var sentences = new ArrayList<Span>();
        var tokens = new ArrayList<Span>();
        var breaks = BreakIterator.getSentenceInstance(Locale.ROOT);
        breaks.setText(source);
        var matcher = TOKEN.matcher(source);
        for (int start = breaks.first(), end = breaks.next(); end != BreakIterator.DONE; start = end, end = breaks.next()) {
            matcher.region(start, end);
            int first = tokens.size();
            while (matcher.find()) {
                if (tokens.size() == MAX_TOKENS) return null;
                tokens.add(new Span(matcher.start(), matcher.end()));
            }
            if (first < tokens.size()) sentences.add(new Span(tokens.get(first).start(), tokens.getLast().end()));
        }
        return sentences.isEmpty() ? null : new AssessmentSourceSpans(source, sentences, tokens);
    }

    public String selectionId() { return selectionId; }
    public List<String> sentenceLabels() { return labels; }

    public static String prompt(String original) {
        var offer = offer(original);
        if (offer == null) return "";
        var table = new StringBuilder("\nSource selections for this requirement. sourceId=").append(offer.selectionId);
        int token = 0;
        for (int i = 0; i < offer.sentences.size(); i++) {
            var sentence = offer.sentences.get(i);
            table.append('\n').append(offer.labels.get(i)).append(":");
            while (token < offer.tokens.size() && offer.tokens.get(token).start() < sentence.end()) {
                var span = offer.tokens.get(token++);
                table.append(' ').append(token).append('=').append(span.text(original));
            }
        }
        return table.append('\n').toString();
    }

    public RequirementDuty.Claim claim(Map<?, ?> fields, RequirementDuty.Kind kind, String requiredEvidence) {
        if (!selectionId.equals(fields.get("sourceId"))) throw new IllegalArgumentException("Wrong duty source revision");
        Object label = fields.get("quote");
        int sentence = label instanceof String text ? labels.indexOf(text) : index(label, sentences.size());
        if (sentence < 0) throw new IllegalArgumentException("Unoffered sentence label");
        var quote = sentences.get(sentence);
        var actor = range(fields.get("actor"), quote);
        var object = range(fields.get("object"), quote);
        var condition = range(fields.get("condition"), quote);
        var selection = new RequirementDuty.Selection(StableIdentityHash.sha256(source), quote.start(),
                offset(actor), offset(object), offset(condition));
        return new RequirementDuty.Claim(quote.text(source), kind, text(actor), text(object), text(condition),
                requiredEvidence, selection);
    }

    private Span range(Object value, Span sentence) {
        if (value == null) return null;
        int first;
        int last;
        if (value instanceof String text) {
            var range = TOKEN_RANGE.matcher(text);
            if (!range.matches()) return exactField(text, sentence);
            first = index(Integer.valueOf(range.group(1)), tokens.size());
            last = index(Integer.valueOf(range.group(2)), tokens.size());
        } else if (value instanceof List<?> ends && ends.size() == 2) {
            // Previous prompts supplied a two-integer JSON array.
            first = index(ends.getFirst(), tokens.size());
            last = index(ends.getLast(), tokens.size());
        } else throw new IllegalArgumentException("Expected a source token range, exact source text or null");
        var span = new Span(tokens.get(first).start(), tokens.get(last).end());
        if (last < first || span.start() < sentence.start() || span.end() > sentence.end())
            throw new IllegalArgumentException("Range does not select ordered tokens in the offered sentence");
        return span;
    }

    private Span exactField(String text, Span sentence) {
        if (text.isBlank() || text.length() > com.taxonomy.dto.RequirementNodeAssessment.MAX_CONDITION_LENGTH
                || text.startsWith("[") || text.endsWith("]"))
            throw new IllegalArgumentException("Malformed source field selection");
        int start = source.indexOf(text, sentence.start(), sentence.end());
        if (start < 0 || source.indexOf(text, start + 1, sentence.end()) >= 0)
            throw new IllegalArgumentException("Field wording must occur exactly once within the selected sentence");
        int end = start + text.length();
        if (tokens.stream().noneMatch(token -> token.start() == start)
                || tokens.stream().noneMatch(token -> token.end() == end))
            throw new IllegalArgumentException("Field wording must start and end at offered token boundaries");
        return new Span(start, end);
    }

    private static int index(Object value, int size) {
        if (!(value instanceof Integer number) || number < 1 || number > size)
            throw new IllegalArgumentException("Invalid or unoffered source selection");
        return number - 1;
    }

    private String text(Span span) { return span == null ? "" : span.text(source); }
    private static Integer offset(Span span) { return span == null ? null : span.start(); }
}
