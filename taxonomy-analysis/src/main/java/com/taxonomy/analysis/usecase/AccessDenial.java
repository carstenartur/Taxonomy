package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.FunctionalDesign.Step;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Only expand an unqualified reference to the objects of the immediately preceding access check. */
record AccessDenial(String actor, List<String> objects, List<Operation> operations) {
    enum Operation {
        READ("Lesen untersagt", "Reading prohibited", "lesen|liest|read|reads"),
        MODIFY("Ändern untersagt", "Modification prohibited", "ändern|ändert|bearbeiten|bearbeitet|edit|edits|modify|modifies|change|changes"),
        DELETE("Löschen untersagt", "Deletion prohibited", "löschen|löscht|delete|deletes");

        final String german, english;
        final Pattern action;
        Operation(String german, String english, String action) {
            this.german = german;
            this.english = english;
            this.action = Pattern.compile("(?iuU)\\b(?:" + action + ")\\b");
        }

        static Operation parse(String verb, boolean de) {
            return switch (verb.toLowerCase(Locale.ROOT)) {
                case "lesen" -> de ? READ : null;
                case "read" -> de ? null : READ;
                case "ändern", "bearbeiten" -> de ? MODIFY : null;
                case "modify", "edit", "change" -> de ? null : MODIFY;
                case "löschen" -> de ? DELETE : null;
                case "delete" -> de ? null : DELETE;
                default -> null;
            };
        }
    }

    private static final String WORD = "\\p{L}[\\p{L}\\p{M}\\p{N}-]*+";
    private static final String ACTOR = "(?<actor>" + WORD + "(?:\\s++" + WORD + "){0,3})";
    private static final Pattern ACCESS_DE = Pattern.compile("(?iuU)\\b(?:Prüfung des Zugriffs auf|Zugriffs(?:prüfung|kontrolle) für)\\s++");
    private static final Pattern ACCESS_EN = Pattern.compile("(?iuU)\\b(?:check access to|access checks? for|access control for)\\s++");
    private static final Pattern BAN_DE = Pattern.compile("(?iuU)" + ACTOR
            + " (?:darf|dürfen) (?<ref>diese Inhalte|diese Objekte|beide|diesen Inhalt|dieses Objekt|sie|es)"
            + " nicht (?<verbs>[\\p{L}, ]{1,80})\\.?");
    private static final Pattern BAN_EN = Pattern.compile("(?iuU)" + ACTOR
            + " (?:must|shall|may) not (?<verbs>[\\p{L}, ]{1,80}) (?<ref>these (?:items|contents|objects)|this (?:item|object)|them|it)\\.?");
    private static final Pattern SINGULAR = Pattern.compile("(?iuU)diesen Inhalt|dieses Objekt|es|this (?:item|object)|it");
    private static final Pattern QUALIFIER = Pattern.compile("(?iuU)\\b(?:if|unless|when|falls|sofern|wenn|außer|nur|only)\\b");
    private static final Pattern ARTICLE = Pattern.compile("(?iuU)^(?:eine?|der|die|das|den|a|an|the)\\s++");
    private static final Pattern NOUN = Pattern.compile("(?U)" + WORD + "(?:\\s++" + WORD + "){0,2}");
    private static final Pattern AMBIGUOUS = Pattern.compile(
            "(?iuU)\\b(?:und|and|oder|or|but|aber|für|for|mit|with|ohne|without|sie|es|them|it$)\\b");
    // A check can name the permission being verified, but cannot also perform the operation.
    private static final Pattern PERMISSION_CHECK = Pattern.compile(
            "(?iuU)(?:check|checks|verify|verifies) (?:the )?(?:read|edit|modify|change|delete) (?:access|permissions?|rights?)"
            + "|(?:die )?(?:Berechtigung|Erlaubnis) zum (?:Lesen|Ändern|Bearbeiten|Löschen) (?:prüfen|kontrollieren)");

    static Optional<AccessDenial> parse(String text) {
        int separator = text.indexOf(';');
        if (separator < 0 || separator != text.lastIndexOf(';') || QUALIFIER.matcher(text).find()) return Optional.empty();
        String check = text.substring(0, separator).strip();
        String denial = text.substring(separator + 1).strip();
        var ban = BAN_DE.matcher(denial);
        boolean de = ban.matches();
        if (!de) {
            ban = BAN_EN.matcher(denial);
            if (!ban.matches()) return Optional.empty();
        }
        var access = (de ? ACCESS_DE : ACCESS_EN).matcher(check);
        if (!access.find()) return Optional.empty();
        String targets = check.substring(access.end());
        // A subsequent instruction is not another target of the access check.
        if (StateHandoffs.SEQUENCE.matcher(targets).find()) return Optional.empty();
        if (de) targets = targets.replaceFirst("(?iuU) (?:vorsehen|durchführen|übernehmen|gewährleisten)$", "");

        var objects = new ArrayList<String>();
        for (String item : targets.split(de ? "(?iuU),|\\bund\\b" : "(?iuU),|\\band\\b", -1)) {
            String name = ARTICLE.matcher(item.strip()).replaceFirst("");
            if (objects.size() >= 4 || !NOUN.matcher(name).matches() || AMBIGUOUS.matcher(name).find()
                    || objects.stream().anyMatch(name::equalsIgnoreCase)) return Optional.empty();
            objects.add(name);
        }
        String reference = ban.group("ref");
        if (objects.size() != 1 && SINGULAR.matcher(reference).matches()
                || objects.size() != 2 && reference.equalsIgnoreCase("beide")) return Optional.empty();
        var operations = new ArrayList<Operation>();
        for (String word : ban.group("verbs").split(de ? "(?iuU),|\\boder\\b" : "(?iuU),|\\bor\\b", -1)) {
            var operation = Operation.parse(word.strip(), de);
            if (operation == null || operations.contains(operation)) return Optional.empty();
            operations.add(operation);
        }
        return Optional.of(new AccessDenial(ban.group("actor"), List.copyOf(objects), List.copyOf(operations)));
    }

    boolean contradicts(Step step) {
        // This actor may still check access or carry out a different operation on the same object.
        return ARTICLE.matcher(actor).replaceFirst("").equalsIgnoreCase(ARTICLE.matcher(step.actor()).replaceFirst(""))
                && objects.stream().anyMatch(ARTICLE.matcher(step.object()).replaceFirst("")::equalsIgnoreCase)
                && !PERMISSION_CHECK.matcher(step.action().strip()).matches()
                && operations.stream().anyMatch(operation -> operation.action.matcher(step.action()).find());
    }
}
