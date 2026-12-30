package com.taxonomy.analysis.usecase;

import com.taxonomy.analysis.usecase.FragmentWorkflows.Rule;
import com.taxonomy.analysis.usecase.FragmentWorkflows.Template;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.ArchitectureFragmentMatch.Finding;
import com.taxonomy.dto.ArchitectureFragmentMatch.Status;
import com.taxonomy.dto.FunctionalDesign.*;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Source-bound proposals. A service dependency alone must never create a business step. */
final class FragmentWorkflow {
    private static Pattern words(String pattern) {
        return Pattern.compile("(?iuU)\\b(?:" + pattern + ")\\b");
    }

    private static final Pattern UNCERTAIN = words("nicht|nie|niemals|kein\\p{L}*|verboten|unberechtigt\\p{L}*|"
            + "weder|statt|falls|sofern|wenn|ggf|optional|unklar|offen|entfällt|entfallen|ausgeschlossen|"
            + "no|not|never|cannot|forbidden|prohibited|unauthori[sz]ed|unless|if|whether|excluded|might|may|should not");
    private static final Pattern REQUIRE = words("muss|müssen|soll|sollen|erforderlich|verpflichtend|must|shall|required|needs? to");
    private static final Pattern ALTERNATIVE = words("oder|or|alternativ|before|bevor");
    private static final Pattern SHARED_CONTEXT = words("Chat|Chatnachrichten|Sofortnachrichten|Notfall\\p{L}*|"
            + "Ausfall\\p{L}*|berechtigte[nrms]?|emergency|outage|contingency|instant|authori[sz]ed");
    private static final Pattern SESSION = words("Sitzung|session");
    private static final Pattern START = words("beginnen|starten|eröffnen|aufbauen|start|begin|open|establish");
    private static final Pattern MESSAGE = words("\\p{L}*nachrichten|messages");
    private static final Pattern EXCHANGE = words("austauschen|wechselseitig|exchange|interchange");
    private static final Pattern DOCUMENT = words("\\p{L}*dokument(?:e|en)?|documents?");
    private static final Pattern SINGLE_DOCUMENT = words("\\p{L}*dokument|document");
    private static final Pattern READ = words("lesen|read");
    private static final Pattern SAVE = words("speichern|sichern|save");
    private static final Pattern CHANGE = words("Änderung(?:en)?|Bearbeitung|changes?|edits?|revision");
    private static final Pattern CONVERSATION = words("(?:selben|gleichen|gemeinsamen) (?:Chat|Gespräch|Unterhaltung)|"
            + "(?:same|shared) (?:chat|conversation|thread)");
    private static final Pattern SAME_DOCUMENT = words("(?:demselben|dasselbe|desselben|selben|gleichen) Dokument(?:s|es)?|"
            + "same (?:shared )?document");
    private static final Pattern ARTICLE = Pattern.compile("(?iuU)^(?:the|das|die|den)\\s+");
    private static final Pattern DOCUMENT_REFERENCE = words(
            "(?:dieses|dasselbe|desselben|demselben|gleiche|selbe) Dokument(?:s|es)?(?: erneut| wieder)?|"
            + "(?:that|same) (?:shared )?document(?: again)?");
    private static final Pattern SAVED_VERSION = Pattern.compile("(?iuU)^(?:gespeicherte[nrms]? (?:Stand|Version|Änderung(?:en)?) "
            + "|saved (?:version|changes?) of (?:the )?)");
    private static final Pattern CLAUSE_BOUNDARY = Pattern.compile(
            "(?iuU)[,.;]|\\b(?:und|and)\\b|(" + StateHandoffs.SEQUENCE.pattern() + ")");
    private static final Pattern COORDINATED_CHANGE_DE = Pattern.compile("(?iuU)\\s+und\\s+"
            + "(?:(?:eine?|die)\\s+)?(?:neue[nrms]?\\s+)?gemeinsame[nrms]?\\s+");
    private static final Pattern COORDINATED_CHANGE_EN = Pattern.compile("(?iuU)\\s+"
            + "(?:(?:a|the|one)\\s+)?(?:new\\s+)?(?:shared|joint|common)\\s+");
    private static final Pattern NOUN_SCOPE = words("and|or|in|on|to|from|at|for|with|without|of|before|after");
    private static final Pattern DOCUMENTATION = words("dokumentieren|aufzeichnen|beschreiben|enthalten|"
            + "record|document|describe|contain|include");
    static final Pattern WITHOUT = Pattern.compile("(?iuU)\\b(?:ohne|without)\\b");
    private final boolean de;
    private final List<Step> steps = new ArrayList<>();
    private final List<Transfer> transfers = new ArrayList<>();
    private final List<String> gaps = new ArrayList<>();

    private FragmentWorkflow(Locale language) { de = "de".equals(language.getLanguage()); }
    List<Step> steps() { return steps; }
    List<Transfer> transfers() { return transfers; }
    List<String> gaps() { return gaps; }

    static FragmentWorkflow compose(List<ArchitectureFragmentMatch> matches, Locale language, List<SourceSpan> passages) {
        var result = new FragmentWorkflow(language);
        record Applied(ArchitectureFragmentMatch match, List<Rule> rules) {}
        var admitted = matches.stream().filter(match -> match.status() == Status.SUGGESTED && !match.candidates().isEmpty())
                .map(match -> new Applied(match, FragmentWorkflows.rules(match))).filter(item -> !item.rules().isEmpty()).toList();
        for (var passage : passages) {
            for (var item : admitted) {
                for (var rule : item.rules()) result.apply(item.match(), rule, passage);
            }
            if (result.steps.size() >= 32) break;
        }
        return result;
    }

    private String t(String german, String english) { return de ? german : english; }

    static boolean eligible(String text) {
        return text.length() <= 800 && !text.contains("?") && !text.contains("„") && !text.contains("\"")
                && !text.contains("“") && !text.contains("”") && !text.contains("«");
    }

    static boolean required(String text) {
        return REQUIRE.matcher(text).find() && !UNCERTAIN.matcher(text).find() && !ALTERNATIVE.matcher(text).find();
    }

    static String sharedDocument(String text) {
        var read = READ.matcher(text);
        var save = SAVE.matcher(text);
        return read.find() && save.find(read.end()) && coordinatedChange(text, read.start(), read.end(), save.start(), save.end())
                ? literal(DOCUMENT, text) : "";
    }

    private void apply(ArchitectureFragmentMatch match, Rule rule, SourceSpan passage) {
        var text = passage.exactText();
        if (!eligible(text)) return;
        var origin = new Derivation(Origin.FRAGMENT, match.id(), match.version());
        String role = rule.role();
        if (rule.template() == Template.REVIEW_AND_APPROVE) {
            if (direct(match, passage, role)) approval(rule, passage, origin);
            return;
        }
        if (rule.template() == Template.RECOVERY) {
            if (direct(match, passage, role)
                    && (REQUIRE.matcher(text).find() || explicitWorkflow(match, passage))) {
                var phases = ReviewList.PHASES.match(text, de);
                if (phases != null) {
                    for (var action : phases.actions()) steps.add(action.step(id(), passage, origin));
                    return;
                }
                if (UNCERTAIN.matcher(text).find()) {
                    review(passage, t("Welche Handlungen sind in dieser Wiederanlaufklausel erlaubt, ausgeschlossen oder noch bedingt?",
                            "Which actions in this recovery clause are permitted, excluded or still conditional?"));
                    return;
                }
                // Approval, comparison, documentation and execution are distinct duties. Retain the
                // complete clause, including its guards, instead of creating actions from its nouns.
                var kind = DOCUMENTATION.matcher(text).find() ? RequirementDuty.Kind.CONSTRAINT : RequirementDuty.Kind.FUNCTION;
                steps.add(new Step(id(), "", "", text, "", "", "", "", kind, passage, origin));
                review(passage, t("Die Schritte, Bedingungen und Übergaben dieser Wiederanlaufklausel müssen fachlich geprüft werden.",
                        "The steps, conditions and handoffs in this recovery clause need functional review."));
            }
            return;
        }
        // An exception is a retained constraint, never a source of positive actions.
        var without = WITHOUT.matcher(text);
        int boundary = without.find() ? without.start() : text.length();
        int separator = text.indexOf(';');
        String positive = text.substring(0, separator < 0 ? boundary : Math.min(separator, boundary));
        if (!REQUIRE.matcher(positive).find() || ALTERNATIVE.matcher(positive).find()) return;
        if (rule.template() == Template.ACCESS_DENIAL) {
            if (!direct(match, passage, role) || UNCERTAIN.matcher(positive).find()) return;
            AccessDenial.parse(text).ifPresent(denial -> {
                for (String object : denial.objects()) {
                    for (var operation : denial.operations()) {
                        steps.add(new Step(id(), denial.actor(), t("Anfragende Seite", "Requester"), t(operation.german, operation.english),
                                object, "", "", "", RequirementDuty.Kind.PROHIBITION, passage, origin));
                    }
                }
            });
            return;
        }
        if (UNCERTAIN.matcher(text.substring(0, boundary)).find()) return;
        String condition = text.substring(boundary);
        switch (rule.template()) {
            case SESSION -> {
                String object = literal(SESSION, positive);
                if (!object.isEmpty() && START.matcher(positive).find()
                        && (near(match, passage, role) || near(match, passage, rule.contextRole()))) {
                    pair(passage, origin, object, condition, "",
                            new Action("", t("Zugangsprüfung", "Access check"),
                                    t("Berechtigung für die Sitzung prüfen", "Check session eligibility"),
                                    t("Zugangsvoraussetzungen erfüllt", "access prerequisites met")),
                            new Action("", t("Anmeldung", "Sign-in"), t("Sitzung eröffnen", "Start session"),
                                    t("gestartet", "started")));
                }
            }
            case EXCHANGE -> {
                String object = literal(MESSAGE, positive);
                if (!object.isEmpty() && EXCHANGE.matcher(positive).find()
                        && near(match, passage, role)
                        && (direct(match, passage, role) || SHARED_CONTEXT.matcher(positive).find())) {
                    String context = literal(CONVERSATION, positive);
                    pair(passage, origin, object, condition, context,
                            new Action("", t("Sendende Seite", "Sender"),
                                    t("Nachrichten senden", "Send messages"), t("gesendet", "sent")),
                            new Action("", t("Empfangende Seite", "Recipient"),
                                    t("Nachrichten empfangen", "Receive messages"), t("empfangen", "received")));
                    if (context.isEmpty()) review(passage, t("Welcher Gesprächskontext verbindet die gesendeten und empfangenen Nachrichten?",
                            "Which conversation context connects the sent and received messages?"));
                }
            }
            case EDIT_DOCUMENT -> {
                String document = literal(DOCUMENT, positive);
                if (!document.isEmpty() && near(match, passage, role)
                        && (direct(match, passage, role) || SHARED_CONTEXT.matcher(positive).find())
                        && readsThenSaves(positive)) {
                    documents(passage, origin, document, condition, positive);
                }
            }
            default -> { }
        }
    }

    private void approval(Rule rule, SourceSpan source, Derivation origin) {
        for (var clause : rule.clauses()) {
            var match = clause.matcher(source.exactText());
            if (!match.matches()) continue;
            String object = match.group("object");
            String reviewer = match.group("reviewer");
            String approver = match.group("approver") == null ? reviewer : match.group("approver");
            pair(source, origin, object, "", "",
                    new Action(reviewer, t("Prüfung", "Review"), t("Dokument prüfen", "Review document"), t("geprüft", "reviewed")),
                    new Action(approver, t("Freigabe", "Approval"), t("Dokument freigeben", "Approve document"),
                            t("freigegeben", "approved")));
            return;
        }
    }

    private void documents(SourceSpan source, Derivation origin, String document, String condition, String text) {
        var read = READ.matcher(text); read.find();
        var save = SAVE.matcher(text); save.find(read.end());
        int saveEnd = save.end();
        var saving = predicate(text, read.end(), save);
        String change = literal(CHANGE, saving.argument());
        String context = saving.sequenced() && !change.isEmpty() ? literal(SAME_DOCUMENT, saving.argument()) : "";
        boolean coordinated = context.isEmpty() && coordinatedChange(text, read.start(), read.end(), save.start(), saveEnd);
        boolean connected = !context.isEmpty() || coordinated;
        if (coordinated) review(source, t("Wie wird die gemeinsame Änderung dem gelesenen Dokumentstand zugeordnet?",
                "How is the shared change associated with the document version that was read?"));
        if (!connected) {
            steps.add(new Step(id(), "", t("Lesende Seite", "Reader"), t("Dokumentstand lesen", "Read document version"),
                    document, "", "", condition, RequirementDuty.Kind.FUNCTION, source, origin));
            // A change elsewhere must not inherit the document's identity or version.
            steps.add(new Step(id(), "", t("Bearbeitende Seite", "Editor"), t("Änderung speichern", "Save change"),
                    change, "", "", condition, RequirementDuty.Kind.FUNCTION, source, origin));
            review(source, t("Bezieht sich die gespeicherte Änderung auf dasselbe Dokument? Welche Übergabe verbindet Lesen und Speichern?",
                    "Does the saved change belong to the same document? What handoff connects reading and saving?"));
        }
        Step saved = connected ? pair(source, origin, document, condition, context,
                new Action("", t("Lesende Seite", "Reader"), t("Dokumentstand lesen", "Read document version"), t("gelesen", "read")),
                new Action("", t("Bearbeitende Seite", "Editor"), t("Änderung speichern", "Save change"),
                        t("Änderung gespeichert", "change saved"))) : null;
        if (read.find(saveEnd)) {
            var reading = predicate(text, saveEnd, read);
            String object = ARTICLE.matcher(reading.argument()).replaceFirst("");
            var version = SAVED_VERSION.matcher(object);
            boolean explicitVersion = version.find();
            String reference = explicitVersion ? object.substring(version.end()) : object;
            if (!DOCUMENT_REFERENCE.matcher(reference).matches()) {
                steps.add(new Step(id(), "", t("Lesende Seite", "Reader"), t("Lesen", "Read"), object,
                        "", "", condition, RequirementDuty.Kind.FUNCTION, source, origin));
                if (object.isBlank()) review(source, t("Was soll gelesen werden?", "What should be read?"));
                return;
            }
            boolean sameVersion = connected && reading.sequenced() && explicitVersion;
            var reread = new Step(id(), "", t("Lesende Seite", "Reader"),
                    t("Dokumentstand erneut lesen", "Read document version again"), document,
                    sameVersion ? saved.outputState() : "", "", condition, RequirementDuty.Kind.FUNCTION, source, origin);
            steps.add(reread);
            if (sameVersion) transfers.add(new Transfer(saved.id(), reread.id(), document, saved.outputState(), source, "", origin));
            else review(source, t("Welcher gespeicherte Dokumentstand soll beim erneuten Lesen verfügbar sein?",
                    "Which saved document version must be available when it is read again?"));
        }
    }

    /** A coordinated shared change can refer to the sole document without repeating its name. */
    private static boolean coordinatedChange(String text, int readStart, int readEnd, int saveStart, int saveEnd) {
        var document = DOCUMENT.matcher(text);
        if (!document.find() || !SINGLE_DOCUMENT.matcher(document.group()).matches()) return false;
        int documentStart = document.start(), documentEnd = document.end();
        if (document.find() || READ.matcher(text).find(readEnd) || SAVE.matcher(text).find(saveEnd)) return false;
        var change = CHANGE.matcher(text);
        if (!change.find(readEnd)) return false;
        int changeStart = change.start(), changeEnd = change.end();
        if (change.find()) return false;
        if (documentEnd <= readStart && changeEnd <= saveStart) {
            return text.substring(documentEnd, readStart).isBlank()
                    && COORDINATED_CHANGE_DE.matcher(text.substring(readEnd, changeStart)).matches()
                    && text.substring(changeEnd, saveStart).isBlank()
                    && changeEnding(text, saveEnd, true);
        }
        if (readEnd <= documentStart && documentEnd <= saveStart && saveEnd <= changeStart) {
            String nounPhrase = text.substring(readEnd, documentStart);
            return nounPhrase.matches("(?iuU)\\s+(?:[\\p{L}\\p{M}-]+\\s+)*")
                    && !NOUN_SCOPE.matcher(nounPhrase).find()
                    && text.substring(documentEnd, saveStart).matches("(?iuU)\\s+and\\s+")
                    && COORDINATED_CHANGE_EN.matcher(text.substring(saveEnd, changeStart)).matches()
                    && changeEnding(text, changeEnd, false);
        }
        return false;
    }

    /** Scan forwards so whitespace is never partitioned by backtracking. */
    static boolean changeEnding(String text, int start, boolean german) {
        int next = endingWhitespace(text, start, german);
        String modal = "können";
        if (german && text.regionMatches(true, next, modal, 0, modal.length())) {
            next = endingWhitespace(text, next + modal.length(), true);
        }
        if (next < text.length() && ",.;".indexOf(text.charAt(next)) >= 0) next++;
        return endingWhitespace(text, next, german) == text.length();
    }

    private static int endingWhitespace(String text, int start, boolean german) {
        int next = start;
        while (next < text.length()) {
            char character = text.charAt(next);
            boolean ascii = character == ' ' || character >= '\t' && character <= '\r';
            // The German grammar used Unicode White_Space; the English grammar used ASCII whitespace.
            if (!ascii && !(german && (character == '\u0085' || Character.isSpaceChar(character)))) break;
            next++;
        }
        return next;
    }

    private record Predicate(String argument, boolean sequenced) { }

    /** In these modal clauses German objects precede the verb and English objects follow it.
     * A conjunction starts a separate predicate without establishing an order. */
    private static Predicate predicate(String text, int after, Matcher verb) {
        var boundary = CLAUSE_BOUNDARY.matcher(text).region(after, text.length());
        int start = after, end = text.length();
        boolean sequenced = false;
        while (boundary.find()) {
            if (boundary.start() >= verb.end()) { end = boundary.start(); break; }
            start = boundary.end();
            sequenced = boundary.group(1) != null;
        }
        boolean english = verb.group().equalsIgnoreCase("read") || verb.group().equalsIgnoreCase("save");
        String argument = english ? text.substring(verb.end(), end) : text.substring(start, verb.start());
        return new Predicate(argument.strip(), sequenced);
    }

    private static boolean explicitWorkflow(ArchitectureFragmentMatch match, SourceSpan passage) {
        return match.roles().stream().anyMatch(role -> role.reviewRole() != null && role.finding() == Finding.PRESENT
                && role.evidence().start() >= passage.start() && role.evidence().end() <= passage.end()
                && passage.exactText().contains(role.evidence().exactText()));
    }

    private static boolean readsThenSaves(String text) {
        var read = READ.matcher(text);
        return read.find() && CHANGE.matcher(text).find(read.end()) && SAVE.matcher(text).find(read.end());
    }

    private static boolean direct(ArchitectureFragmentMatch match, SourceSpan span, String role) {
        return match.roles().stream().anyMatch(r -> role.equals(r.id()) && r.finding() == Finding.PRESENT
                && r.evidence().start() < span.end() && r.evidence().end() > span.start());
    }

    // Repeated mentions often express the actual action a few clauses after its introduction.
    private static boolean near(ArchitectureFragmentMatch match, SourceSpan span, String role) {
        return match.roles().stream().anyMatch(r -> role.equals(r.id()) && r.finding() == Finding.PRESENT
                && r.evidence().start() < span.end() + 1200 && r.evidence().end() > span.start() - 1200);
    }

    private static String literal(Pattern pattern, String text) {
        var match = pattern.matcher(text);
        return match.find() ? match.group() : "";
    }

    private void review(SourceSpan source, String question) {
        gaps.add(t("Quelle [", "Source [") + source.start() + ", " + source.end() + "): “"
                + source.exactText() + "” · " + question);
    }

    private String id() { return "S" + (steps.size() + 1); }

    private record Action(String actor, String role, String name, String outcome) {}

    private Step pair(SourceSpan source, Derivation origin, String object, String condition, String context,
                      Action first, Action second) {
        String scopedObject = object + (context.isEmpty() ? "" : " · " + context);
        String state = scopedObject + " · " + first.outcome();
        var from = new Step(id(), first.actor(), first.role(), first.name(), object, "", state, condition,
                RequirementDuty.Kind.FUNCTION, source, origin);
        steps.add(from);
        var to = new Step(id(), second.actor(), second.role(), second.name(), object, state, scopedObject + " · " + second.outcome(),
                condition, RequirementDuty.Kind.FUNCTION, source, origin);
        steps.add(to);
        transfers.add(new Transfer(from.id(), to.id(), object, state, source, "", origin));
        return to;
    }
}
