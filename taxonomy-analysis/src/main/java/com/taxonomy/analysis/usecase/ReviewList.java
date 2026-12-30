package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.RequirementDuty.Kind;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * A complete duty governs a list of objects. Unknown objects or a change of polarity
 * invalidate the whole list. The source language and the review language are independent.
 */
enum ReviewList {
    PHASES(Kind.CONSTRAINT,
            "(?:Das Modell|Der Plan|Der Entwurf|Das Prozessmodell) muss <items>"
            + "(?: (?<scope>mit Rollen(?: und (?:erforderlichen )?Freigaben)?))?"
            + " als (?:eigene|separate|getrennte) Schritte (?:zeigen|darstellen|abbilden)",
            "The (?:model|plan|design|process model) (?:must|shall) (?:show|represent|depict) <items>"
            + " as (?:separate|distinct) steps(?: (?<scope>with roles(?: and (?:required )?approvals)?))?"),
    DEPENDENCIES(Kind.CONSTRAINT,
            "(?:Der Vorschlag|Der Entwurf|Das Modell|Die Architektur) muss"
            + "(?: (?<scope>für (?:jede (?:gewählte )?(?:Nutzerfunktion|Funktion|Anwendung)|jeden Dienst)))?"
            + " <items> als (?:prüfbare )?Abhängigkeiten (?:ausweisen|auflisten|dokumentieren)",
            "The (?:proposal|design|model|architecture) (?:must|shall) (?:list|document|show) <items>"
            + " as (?:verifiable )?dependencies(?: (?<scope>for each (?:function|service|application)))?"),
    BASELINE(Kind.CONSTRAINT,
            "(?<scope>Vor (?:dem |einem )?(?:Start|Test|Betriebslauf|Testlauf|Einsatz)|Vor der (?:Abnahme|Installation))"
            + " müssen <items> (?:eindeutig )?(?:identifiziert|dokumentiert|festgehalten) werden",
            "(?<scope>Before (?:the )?(?:test|run|deployment|installation|acceptance|startup)),? <items>"
            + " (?:must|shall) be (?:uniquely )?(?:identified|documented|recorded)"),
    PERSISTENCE(Kind.QUALITY,
            "<items> müssen (?<scope>nach (?:einem |dem )?(?:geplanten )?Neustart"
            + "(?: der (?:zugehörigen )?Dienste| des Systems)?(?: im (?:gewählten )?(?:Laborstand|Testsystem))?) erhalten bleiben",
            "<items> (?:must|shall) (?:persist|be retained|remain available)"
            + " (?<scope>after (?:a |the )?(?:planned )?(?:system |service )?restart)"),
    RESTORE(Kind.FUNCTION,
            "(?:Das System|Die (?:Plattform|Anwendung)|(?:Eine|Die) (?:wiederhergestellte )?(?:Testumgebung|Umgebung))"
            + " muss <items>(?: (?<scope>nachvollziehbar|aus der Sicherung))? wiederherstellen",
            "The (?:system|platform|application|(?:restored )?(?:test )?environment) (?:must|shall) restore <items>"
            + "(?: (?<scope>from the backup))?"),
    MIGRATION(Kind.CONSTRAINT,
            "Für (?:die Migration|(?:den|einen) Wechsel (?:in eine|auf eine) (?:zweite |neue )?(?:Testumgebung|Umgebung|Plattform))"
            + " müssen <items> (?<scope>getrennt vom (?:Notfall-)?Wiederanlauf) (?:beschrieben|dokumentiert) werden",
            "For (?:the )?migration,? <items> (?:must|shall) be (?:described|documented)"
            + " (?<scope>separately from (?:disaster )?recovery)");

    private static final Pattern ADDITIVE_DE = pattern(", sondern auch ");
    private static final Pattern ADDITIVE_EN = pattern(" but also ");
    private static final Pattern SEPARATOR_DE = pattern(", +|(?<!-) (?:und|sowie) ");
    private static final Pattern SEPARATOR_EN = pattern(", (?:and )?| and ");
    private static final Pattern MODIFIER_DE = pattern("(?:(?:eine?|die|das|der) )?"
            + "(?:(?:erfolgreich )?bestätigte|spätere|verwendete|beobachtete|notwendige|erforderliche"
            + "|für den (?:(?:gewählten|ausgewählten) )?(?:Zugriff|Betrieb|Einsatz) (?:notwendigen|erforderlichen)) ");
    private static final Pattern MODIFIER_EN = pattern("(?:a |the )?(?:confirmed|subsequent|observed|necessary|required) ");
    private static final Map<ReviewList, Vocabulary> WORDS = load();
    private final Kind kind;
    private final Pattern german;
    private final Pattern english;

    ReviewList(Kind kind, String german, String english) {
        this.kind = kind;
        this.german = frame(german);
        this.english = frame(english);
    }

    private static Pattern pattern(String expression) {
        return Pattern.compile(expression, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static Pattern frame(String expression) {
        return pattern(expression.replace("<items>", "(?<items>[^.;:!?]{3,600}?)") + "\\.?");
    }

    private record Labels(List<String> terms, String role, String action, String question) {
        Labels {
            if (terms == null || terms.isEmpty() || terms.stream().anyMatch(String::isBlank)
                    || role.isBlank() || action.isBlank() || !question.endsWith("?"))
                throw new IllegalArgumentException("Invalid review list");
            terms = terms.stream().map(term -> term.toLowerCase(Locale.ROOT)).toList();
            if (new HashSet<>(terms).size() != terms.size())
                throw new IllegalArgumentException("Repeated review term");
        }
    }

    private record Vocabulary(Labels de, Labels en) {
        Vocabulary {
            Objects.requireNonNull(de);
            Objects.requireNonNull(en);
        }
        Labels select(boolean german) { return german ? de : en; }
    }

    private static Map<ReviewList, Vocabulary> load() {
        String path = "/catalogue/fragments/review-lists-v1.json";
        try (var input = Objects.requireNonNull(ReviewList.class.getResourceAsStream(path), path)) {
            Map<ReviewList, Vocabulary> words = JsonMapper.builder()
                    .enable(tools.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()
                    .readValue(input, new TypeReference<>() {});
            if (words.size() != values().length) throw new IllegalArgumentException("Missing review vocabulary");
            return Map.copyOf(words);
        } catch (IOException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    static boolean documentationOnly(String text) {
        if (!FragmentWorkflow.eligible(text)) return false;
        for (var rule : values()) {
            if (rule.kind == Kind.CONSTRAINT && rule.match(text, false) != null) return true;
        }
        return false;
    }

    static SourceWorkflow propose(String text, boolean germanOutput) {
        for (var rule : values()) {
            var result = rule.match(text, germanOutput);
            if (result != null) return result;
        }
        return null;
    }

    SourceWorkflow match(String text, boolean germanOutput) {
        var match = german.matcher(text);
        boolean de = match.matches();
        if (!de) {
            match = english.matcher(text);
            if (!match.matches()) return null;
        }
        String items = match.group("items");
        if (this == RESTORE) items = additive(items, de);
        var parts = (de ? SEPARATOR_DE : SEPARATOR_EN).split(items, -1);
        if (parts.length < 2 || parts.length > 12) return null;
        var terms = WORDS.get(this).select(de).terms();
        var labels = WORDS.get(this).select(germanOutput);
        var seen = new HashSet<String>();
        var actions = new ArrayList<SourceWorkflow.Action>();
        for (String part : parts) {
            String object = part.strip();
            var prefix = (de ? MODIFIER_DE : MODIFIER_EN).matcher(object);
            String key = (prefix.lookingAt() ? object.substring(prefix.end()) : object).toLowerCase(Locale.ROOT);
            if (!terms.contains(key) || !seen.add(key)) return null;
            actions.add(new SourceWorkflow.Action("", labels.role(), labels.action(), object,
                    Objects.toString(match.group("scope"), ""), kind));
        }
        return new SourceWorkflow(List.copyOf(actions), labels.question());
    }

    // Only the paired additive construction is affirmative. Normal negation remains unsupported.
    private static String additive(String items, boolean de) {
        String start = de ? "nicht nur " : "not only ";
        if (!items.regionMatches(true, 0, start, 0, start.length())) return items;
        var link = (de ? ADDITIVE_DE : ADDITIVE_EN).matcher(items);
        if (!link.find() || link.start() <= start.length()) return items;
        return items.substring(start.length(), link.start()) + ", " + items.substring(link.end());
    }
}
