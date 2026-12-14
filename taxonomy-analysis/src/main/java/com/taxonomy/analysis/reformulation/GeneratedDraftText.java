package com.taxonomy.analysis.reformulation;

import com.taxonomy.reformulation.DecisionAnswer;
import com.taxonomy.reformulation.DecisionQuestion;
import com.taxonomy.reformulation.DraftMarkers;
import com.taxonomy.reformulation.ReformulationBaseline;
import com.taxonomy.reformulation.Statement;
import com.taxonomy.reformulation.ValidationReport;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Editable generated text. Sections and source references carry the separate synthesis evidence. */
final class GeneratedDraftText {
    private static final Set<String> ABBREVIATED_TITLES = Set.of("dr", "prof", "dipl", "priv", "mr", "mrs", "ms", "jr", "sr", "lieut", "capt");

    private GeneratedDraftText() {}

    static String render(ReformulationBaseline baseline, Collection<Statement> statements, Collection<DecisionQuestion> questions,
                         List<DecisionAnswer> answers, List<ValidationReport.Finding> findings) {
        String original = baseline.originalText();
        boolean sourceRejected = originalRejected(original, statements);
        var provenance = baseline.frozenContext().containsKey("adoptedLineage")
                ? Statement.Provenance.ADOPTED_SOURCE : Statement.Provenance.ORIGINAL;
        boolean german = baseline.language().equals("de");
        var decisions = new LinkedHashMap<String, DecisionQuestion>();
        var ambiguousReferences = new HashSet<String>();
        questions.forEach(q -> q.referenceIds().forEach(id -> {
            var prior = decisions.put(id, q);
            if (prior != null && !prior.id().equals(q.id())) ambiguousReferences.add(id);
        }));
        var additions = new LinkedHashMap<ModelAddition, SharedParagraph>();
        var parts = new ArrayList<String>();
        if (!sourceRejected && !original.isEmpty()) parts.add(paragraphs(baseline));
        for (var statement : statements) {
            if (rejected(statement)) continue;
            boolean automatic = statement.editingOrigin() != Statement.EditingOrigin.HUMAN && unqualified(statement);
            if (sourceRejected && automatic && statement.wording().equals(original)) continue;
            if (!sourceRejected && automatic && statement.provenance() == provenance
                    && ("UNREVIEWED".equals(statement.reviewState()) || statement.wording().equals(original))
                    && exactQuote(statement, original)) continue;
            var text = new StringBuilder("[").append(DraftMarkers.provenance(statement.provenance(), german)).append("] ").append(statement.wording());
            if (statement.conditionalValidity() != null)
                text.append(german ? "\nBedingung: " : "\nCondition: ").append(statement.conditionalValidity());
            var addition = ModelAddition.from(statement, decisions, ambiguousReferences);
            var writtenDependencies = addition == null ? null : new HashSet<String>();
            for (String id : statement.questionDependencies()) {
                var question = decisions.get(id);
                if (writtenDependencies != null && !writtenDependencies.add(question.id())) continue;
                text.append(german ? "\nAbhängig von: " : "\nDepends on: ").append(question == null ? id : question.wording());
            }
            if (addition != null) {
                var paragraph = additions.get(addition);
                if (paragraph != null) {
                    paragraph.links.addAll(statement.architectureLinks());
                    paragraph.repeated = true;
                    continue;
                }
                additions.put(addition, new SharedParagraph(parts.size(), statement.architectureLinks()));
            }
            parts.add(text.toString());
        }
        for (var paragraph : additions.values()) {
            if (paragraph.repeated) {
                String scopes = (german ? "\nArchitekturbezug: " : "\nArchitecture scope: ") + String.join(", ", paragraph.links);
                parts.set(paragraph.index, parts.get(paragraph.index) + scopes);
            }
        }
        var activeAnswers = DecisionAnswer.active(answers);
        var positionsByReference = new HashMap<String, List<Integer>>();
        for (int position = 0; position < activeAnswers.size(); position++) {
            var answer = activeAnswers.get(position);
            if (!answer.values().isEmpty() || answer.otherText() != null && !answer.otherText().isBlank())
                positionsByReference.computeIfAbsent(answer.questionId(), id -> new ArrayList<>()).add(position);
        }
        for (var question : questions) {
            var text = new StringBuilder("[").append(DraftMarkers.state(question.state(), german)).append("] ").append(question.wording());
            if (question.state() == DecisionQuestion.State.OPEN && !question.answerSchema().options().isEmpty())
                text.append(" — ").append(String.join(" / ", question.answerSchema().options()));
            for (var resolution : question.sourceResolutions())
                text.append(" — Original: ").append(String.join(", ", resolution.values())).append(" (").append(resolution.rationale()).append(")");
            for (int position : answerPositions(question, positionsByReference)) {
                var answer = activeAnswers.get(position);
                text.append(german ? " — Fachentscheidung: " : " — Human decision: ").append(String.join(", ", answer.values()));
                if (answer.otherText() != null && !answer.otherText().isBlank()) {
                    if (!answer.values().isEmpty()) text.append(" — ");
                    text.append(answer.otherText());
                }
            }
            parts.add(text.toString());
        }
        // Preserve the full report for review. A conflict over wording removed from this
        // new draft belongs in its history, not in the next requirement's source.
        String body = String.join("\n\n", parts);
        var conflicts = findings.stream().filter(f -> f.kind() == ValidationReport.Kind.CONFLICT).distinct().toList();
        if (conflicts.isEmpty()) return body;
        var removed = ValidationReport.rejectedOutsideText(statements, body);
        conflicts.stream().filter(f -> !ValidationReport.historical(f, removed))
                .forEach(f -> parts.add("[" + DraftMarkers.state(DecisionQuestion.State.CONFLICT, german) + "] " + f.message()));
        return String.join("\n\n", parts);
    }

    private static List<Integer> answerPositions(DecisionQuestion question, Map<String, List<Integer>> positionsByReference) {
        if (positionsByReference.isEmpty()) return List.of();
        if (question.aliases().isEmpty()) return positionsByReference.getOrDefault(question.id(), List.of());
        var positions = new ArrayList<Integer>();
        for (String reference : question.referenceIds()) {
            var matching = positionsByReference.get(reference);
            if (matching != null) positions.addAll(matching);
        }
        // Answers to different historical aliases still appear in the original human history order.
        positions.sort(null);
        return positions;
    }

    static boolean originalRejected(String original, Collection<Statement> statements) {
        return statements.stream().anyMatch(s -> s.provenance().isSource() && unqualified(s)
                && rejected(s) && original.equals(s.wording()));
    }

    static boolean hasParagraphSource(ReformulationBaseline baseline, String body, Collection<Statement> statements) {
        String projection = paragraphs(baseline);
        return !projection.equals(baseline.originalText()) && !originalRejected(baseline.originalText(), statements)
                && (body.equals(projection) || body.startsWith(projection + "\n\n"));
    }

    // Group only unreviewed machine suggestions with identical evidence and the same resolved decisions.
    // Independent decisions can have identical wording. Their IDs keep those paragraphs separate.
    private record ModelAddition(String wording, String condition, List<Statement.SourceSpan> spans, List<String> decisions) {
        static ModelAddition from(Statement s, Map<String, DecisionQuestion> questions, Set<String> ambiguousReferences) {
            if (s.provenance() != Statement.Provenance.MODEL_ADDITION || s.editingOrigin() != Statement.EditingOrigin.MODEL
                    || !"UNREVIEWED".equals(s.reviewState()) || s.architectureLinks().isEmpty()
                    || !questions.keySet().containsAll(s.questionDependencies())
                    || s.questionDependencies().stream().anyMatch(ambiguousReferences::contains)) return null;
            return new ModelAddition(s.wording(), s.conditionalValidity(), s.sourceSpans(),
                    s.questionDependencies().stream().map(id -> questions.get(id).id()).distinct().sorted().toList());
        }
    }

    private static final class SharedParagraph {
        final int index;
        final LinkedHashSet<String> links;
        boolean repeated;
        SharedParagraph(int index, List<String> links) {
            this.index = index;
            this.links = new LinkedHashSet<>(links);
        }
    }

    private static boolean rejected(Statement statement) { return "REJECTED".equals(statement.reviewState()); }

    private static boolean unqualified(Statement statement) {
        return statement.conditionalValidity() == null && statement.questionDependencies().isEmpty();
    }

    private static boolean exactQuote(Statement statement, String source) {
        if (statement.sourceSpans().isEmpty()) return false;
        int start = statement.sourceSpans().getFirst().start();
        int end = start;
        for (var span : statement.sourceSpans()) {
            if (span.start() != end || !span.matches(source)) return false;
            end = span.end();
        }
        return statement.wording().equals(source.substring(start, end));
    }

    /** Only exchange one plain inline space at a complete sentence boundary for a paragraph break. */
    private static String paragraphs(ReformulationBaseline baseline) {
        String source = baseline.originalText();
        // An adopted requirement is already authored version evidence, including its layout.
        if (baseline.frozenContext().containsKey("adoptedLineage")) return source;
        if (source.isEmpty() || !Character.isLetter(source.codePointAt(0)) || source.chars().anyMatch(c ->
                c == '\n' || c == '\r' || c == '\t' || "|`<>=[]{}".indexOf(c) >= 0)) return source;
        var boundaries = BreakIterator.getSentenceInstance(Locale.forLanguageTag(baseline.language()));
        boundaries.setText(source);
        var text = new StringBuilder();
        int start = 0;
        for (int end = boundaries.next(); end != BreakIterator.DONE && end < source.length(); end = boundaries.next()) {
            if (end >= 2 && source.charAt(end - 1) == ' ' && ".!?".indexOf(source.charAt(end - 2)) >= 0
                    && Character.isUpperCase(source.codePointAt(end)) && !abbreviatedTitleOrInitial(source, end - 2)) {
                text.append(source, start, end - 1).append("\n\n");
                start = end;
            }
        }
        return text.append(source, start, source.length()).toString();
    }

    private static boolean abbreviatedTitleOrInitial(String source, int punctuation) {
        if (source.charAt(punctuation) != '.') return false;
        int start = punctuation;
        while (start > 0 && Character.isLetter(source.charAt(start - 1))) start--;
        if (start == punctuation) return false;
        // Sentence segmentation can treat Dr., Mrs. or an initial as a sentence end.
        return punctuation - start <= 3 && Character.isUpperCase(source.codePointAt(start))
                || ABBREVIATED_TITLES.contains(source.substring(start, punctuation).toLowerCase(Locale.ROOT));
    }
}
