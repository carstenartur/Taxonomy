package com.taxonomy.reformulation;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Flags literal values for human review. A matching literal alone cannot establish semantic support. */
public final class ModelValueReview {
    public static final String CODE = "MODEL_VALUE_REVIEW";
    private static final String NUMBER = "[+−-]?(?:[0-9]++(?:[.,][0-9]++)*+|[0-9]{1,3}(?:[\\h][0-9]{3})+(?:[.,][0-9]+)?)";
    private static final String SYMBOL = "(?:[kmcdµμun]?m[²³]?|[µμmk]?g|[kMGT]?i?B|[kMGT]?bit|[kM]?Hz|[mk]?W|[mh]?Pa|kPa|MPa|[mµμ]?s|min|h|d|[mcd]?[lL]|°[CF]|%|‰)";
    private static final String WORD = "(?i:minutes?|Minuten?|seconds?|Sekunden?|hours?|Stunden?|days?|Tag(?:e[n]?)?|weeks?|Wochen?|percent|Prozent)";
    private static final Pattern VALUE = Pattern.compile(
            "(?<![\\p{L}\\p{N}_.,])(?:(?<iso>[0-9]{4}-[0-9]{2}-[0-9]{2}(?:T[0-9]{2}:[0-9]{2}(?::[0-9]{2})?(?:Z|[+-][0-9]{2}:[0-9]{2})?)?)|(?<date>[0-9]{1,2}\\.[0-9]{1,2}\\.[0-9]{4})"
            + "|(?<clock>[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)|(?<number>" + NUMBER + ")\\h*(?<unit>" + SYMBOL
            + "(?:/" + SYMBOL + ")?|" + WORD + "))(?![\\p{L}\\p{N}_])");
    private static final Pattern HORIZONTAL_SPACE = Pattern.compile("\\h+");

    private ModelValueReview() {}

    public static ValidationReport update(ValidationReport existing, String source, String draft, List<Statement> statements,
                                          List<DecisionQuestion> questions, List<DecisionAnswer> answers) {
        var findings = new ArrayList<>(existing.findings().stream().filter(f -> !CODE.equals(f.code())).toList());
        var known = new HashSet<>(values(source).keySet());
        var answered = new HashMap<String, DecisionQuestion.AnswerSchema>();
        for (var question : questions) {
            if (question.state() == DecisionQuestion.State.ANSWERED) {
                question.referenceIds().forEach(id -> answered.put(id, question.answerSchema()));
            }
        }
        for (var answer : DecisionAnswer.active(answers)) {
            var schema = answered.get(answer.questionId());
            if (schema == null || answer.state() != DecisionQuestion.State.ANSWERED) continue;
            for (String value : answer.values()) {
                String evidence = schema.kind() == DecisionQuestion.AnswerSchema.Kind.NUMBER && schema.unit() != null
                        ? value + " " + schema.unit() : value;
                known.addAll(values(evidence).keySet());
            }
            known.addAll(values(answer.otherText()).keySet());
        }
        var draftValues = values(draft).keySet();
        for (var statement : statements) {
            if (statement.editingOrigin() != Statement.EditingOrigin.MODEL || "REJECTED".equals(statement.reviewState())) continue;
            var proposed = values(statement.wording());
            values(statement.conditionalValidity()).forEach(proposed::putIfAbsent);
            proposed.keySet().retainAll(draftValues);
            proposed.keySet().removeAll(known);
            if (!proposed.isEmpty()) {
                findings.add(new ValidationReport.Finding(ValidationReport.Kind.SEMANTIC_REVIEW, CODE,
                        String.join(" · ", proposed.values()), List.of(statement.id()), List.of()));
            }
        }
        return findings.equals(existing.findings()) ? existing : new ValidationReport(findings);
    }

    private static Map<String, String> values(String text) {
        var found = new LinkedHashMap<String, String>();
        if (text == null || text.isEmpty()) return found;
        var matcher = VALUE.matcher(text);
        while (matcher.find()) found.putIfAbsent(key(matcher), matcher.group());
        return found;
    }

    private static String key(Matcher match) {
        if (match.group("number") != null) {
            String raw = HORIZONTAL_SPACE.matcher(match.group("number")).replaceAll("");
            String number = raw.replace('−', '-');
            // A single separator before three digits can denote a decimal or a thousands group.
            if (number.length() <= 64 && (number.matches("[+\\-]?[0-9]+[.,](?:[0-9]{1,2}|[0-9]{4,})") || number.matches("[+\\-]?0[.,][0-9]+"))) {
                number = new BigDecimal(number.replace(',', '.')).stripTrailingZeros().toPlainString();
            }
            return number + " " + unit(match.group("unit"));
        }
        if (match.group("date") != null) {
            var parts = match.group("date").split("\\.");
            try {
                return LocalDate.of(Integer.parseInt(parts[2]), Integer.parseInt(parts[1]), Integer.parseInt(parts[0])).toString();
            } catch (DateTimeException invalid) {
                return match.group();
            }
        }
        if (match.group("clock") != null && match.group().indexOf(':') == 1) return "0" + match.group();
        return match.group();
    }

    private static String unit(String token) {
        return switch (token.toLowerCase(java.util.Locale.ROOT)) {
            case "minute", "minutes", "minuten" -> "min";
            case "second", "seconds", "sekunde", "sekunden" -> "s";
            case "hour", "hours", "stunde", "stunden" -> "h";
            case "day", "days", "tag", "tage", "tagen" -> "d";
            case "week", "weeks", "woche", "wochen" -> "week";
            case "percent", "prozent" -> "%";
            default -> token.replace('μ', 'µ');
        };
    }
}
