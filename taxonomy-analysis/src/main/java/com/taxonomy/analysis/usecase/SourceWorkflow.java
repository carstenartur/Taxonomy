package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.FunctionalDesign.Derivation;
import com.taxonomy.dto.FunctionalDesign.Origin;
import com.taxonomy.dto.FunctionalDesign.Step;
import com.taxonomy.dto.RequirementDuty.Kind;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Provisional decompositions for a single clear obligation without a matching catalogue workflow.
 * A proposed role is a question for the author. List order encodes neither control nor data flow. */
record SourceWorkflow(List<Action> actions, String question) {
    private static final Pattern RESTRICTED = words("only|except|when|but|instead|mustn['’]t|can['’]t|"
            + "nur|außer|jedoch|aber|anstatt|ausschließlich|solange|sobald|unter der Bedingung");
    // Exclusions can concern a dependency or explicitly prohibit a proposed action.
    private static final Pattern EXCLUDED_ACTION = words("reply|replying|responding|reading|saving|sending|receiving|"
            + "checking|verifying|reopening|opening|signing|antwort\\p{L}*|lesen|speichern|senden|empfangen|prüfen|"
            + "kontrollieren|öffnen|anmelden|anzumelden|berechtigungsprüfung");
    private static final Pattern UNAUTHORIZED = words("nicht berechtigt\\p{L}*|unberechtigt\\p{L}*|unauthori[sz]ed");
    private static final Pattern PARTICIPANTS = words(
            "zwei berechtigte (?:\\p{L}*konten|Personen|Nutzer|Mitglieder|Beschäftigte|Teilnehmende) müssen"
            + "|two authori[sz]ed (?:\\p{L}+ )?(?:accounts|users|people|members|participants|employees|staff) (?:must|shall)");
    private static final String SCOPE = "(?:im (?:[\\p{L}-]+ ){0,2}[\\p{L}-]+ |in (?:the )?[\\p{L}-]+ mode,? )?";
    private static final Pattern SESSION = Pattern.compile("(?iuU)" + SCOPE + "(?:"
            + "(?:muss (?:eine? )?berechtigte[rns]? \\p{L}+|(?:eine? )?berechtigte[rns]? \\p{L}+ muss)"
            + " (?:eine |die )?(?:neue )?(Sitzung) (?:beginnen|starten|eröffnen)(?: können)?"
            + "|(?:an? |the )?authori[sz]ed (?:user|users|person|member|members|staff) (?:must|shall) (?:be able to )?"
            + "(?:start|begin|open) (?:a |the )?(?:new )?(session))[.,!]?\\s*");
    private static final Pattern EXCHANGE = Pattern.compile("(?iuU) " + SCOPE + "(?:"
            + "(?:neue )?(\\p{L}*nachrichten) austauschen(?: können)?"
            + "|(?:be able to )?exchange (?:new )?(?:chat |instant )?(messages))[.,!]?\\s*");
    private static final Pattern DOCUMENT = Pattern.compile("(?iuU) (?:"
            + "(?:ein|das) (?:[\\p{L}-]+ ){0,3}\\p{L}*dokument lesen |(?:be able to )?read )");
    private static final Pattern DOCUMENTATION = Pattern.compile("(?iuU)(?:das Modell muss .+ (?:enthalten|zeigen|darstellen)"
            + "|the model (?:must|shall) (?:include|show|depict) .+)[.!]?");

    private static Pattern words(String pattern) {
        return Pattern.compile("(?iuU)\\b(?:" + pattern + ")\\b");
    }

    record Action(String actor, String role, String action, String object, String condition, Kind kind) {
        Step step(String id, SourceSpan span) {
            return step(id, span, new Derivation(Origin.PATTERN));
        }

        Step step(String id, SourceSpan span, Derivation derivation) {
            return new Step(id, actor, role, action, object, "", "", condition, kind, span, derivation);
        }
    }

    static SourceWorkflow propose(SourceSpan span, Locale language) {
        String text = span.exactText();
        if (!FragmentWorkflow.eligible(text)) return null;
        boolean de = language.getLanguage().equals("de");
        var list = ReviewList.propose(text, de);
        if (list != null) return list;
        if (RESTRICTED.matcher(text).find()) return null;
        int separator = text.indexOf(';');
        if (separator >= 0) {
            if (separator != text.lastIndexOf(';')) return null;
            if (!FragmentWorkflow.required(text.substring(0, separator))) return null;
            var ban = AccessDenial.parse(text).orElse(null);
            if (ban != null && UNAUTHORIZED.matcher(ban.actor()).find()) return denial(ban, de);
            // Only a separate documentation duty can follow an otherwise complete obligation.
            if (!DOCUMENTATION.matcher(text.substring(separator + 1).strip()).matches()
                    || !FragmentWorkflow.required(text.substring(separator + 1))) return null;
            text = text.substring(0, separator);
        }
        var without = FragmentWorkflow.WITHOUT.matcher(text);
        int boundary = without.find() ? without.start() : text.length();
        String duty = text.substring(0, boundary);
        if (!FragmentWorkflow.required(duty)) return null;
        String condition = text.substring(boundary);
        if (EXCLUDED_ACTION.matcher(condition).find()) return null;
        var session = SESSION.matcher(duty);
        if (session.matches()) {
            String object = session.group(1) == null ? session.group(2) : session.group(1);
            return new SourceWorkflow(List.of(
                    action(de, object, condition, "Anfragende Seite", "Requester", "Sitzung anfordern", "Request session"),
                    action(de, object, condition, "Zugangsprüfung", "Verifier", "Berechtigung prüfen", "Check eligibility"),
                    action(de, object, condition, "Anmeldung", "Sign-in", "Sitzung eröffnen", "Start session")),
                    de ? "Wer prüft vor der Anmeldung die Berechtigung und woran erkennt die Person den erfolgreichen Sitzungsbeginn?"
                       : "Who checks eligibility before sign-in and how can the user tell that the session has started?");
        }
        var participants = PARTICIPANTS.matcher(duty);
        if (!participants.lookingAt()) return null;
        String predicate = duty.substring(participants.end());
        var exchange = EXCHANGE.matcher(predicate);
        if (exchange.matches()) {
            String object = exchange.group(1) == null ? exchange.group(2) : exchange.group(1);
            return new SourceWorkflow(List.of(
                    action(de, object, condition, "Sendende Seite", "Sender", "Nachricht senden", "Send message"),
                    action(de, object, condition, "Empfangende Seite", "Recipient", "Nachricht empfangen", "Receive message"),
                    action(de, object, condition, "Empfangende Seite", "Recipient", "Auf Nachricht antworten", "Reply to message"),
                    action(de, object, condition, "Sendende Seite", "Sender", "Antwort lesen", "Read reply")),
                    de ? "Wer sendet die erste Nachricht, wer antwortet und wie lässt sich die Antwort demselben Gespräch zuordnen?"
                       : "Who initiates the exchange, who replies and how is the reply linked to the same conversation?");
        }
        if (!DOCUMENT.matcher(predicate).lookingAt()) return null;
        String object = FragmentWorkflow.sharedDocument(duty);
        if (object.isEmpty()) return null;
        return new SourceWorkflow(List.of(
                action(de, object, condition, "Lesende Seite", "Reader", "Dokumentstand lesen", "Read document version"),
                action(de, object, condition, "Bearbeitende Seite", "Editor", "Gemeinsame Änderung speichern", "Save shared change"),
                action(de, object, condition, "Prüfende Seite", "Verifier", "Gespeicherten Stand erneut öffnen", "Reopen saved version")),
                de ? "Wer speichert die Änderung und wer prüft beim erneuten Öffnen, ob beide denselben Stand sehen?"
                   : "Who saves the change and who checks whether both participants see the same version on reopening?");
    }

    private static Action action(boolean de, String object, String condition, String roleDe, String roleEn,
            String actionDe, String actionEn) {
        return new Action("", de ? roleDe : roleEn, de ? actionDe : actionEn, object, condition, Kind.FUNCTION);
    }

    private static SourceWorkflow denial(AccessDenial ban, boolean de) {
        var actions = new ArrayList<Action>();
        for (String object : ban.objects()) {
            for (var operation : ban.operations()) {
                actions.add(new Action(ban.actor(), de ? "Anfragende Seite" : "Requester",
                        de ? operation.german : operation.english, object, "", Kind.PROHIBITION));
            }
        }
        return new SourceWorkflow(List.copyOf(actions),
                de ? "Wer prüft die Berechtigung und wie wird die Ablehnung je Objekt und Vorgang nachgewiesen?"
                   : "Who checks permission and how is denial demonstrated for each object and operation?");
    }
}
