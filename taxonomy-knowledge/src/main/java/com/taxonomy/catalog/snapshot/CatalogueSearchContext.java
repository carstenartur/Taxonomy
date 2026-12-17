package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.snapshot.CatalogueSearchVocabulary.Fields;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Additional, publication-bound search cues. These are retrieval hints, never catalogue assertions. */
final class CatalogueSearchContext {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern CLAUSE = Pattern.compile(
            "(?iuU)[.!;\\r\\n]+|(?<=\\?)|\\b(?:but|instead|however|aber|stattdessen|sondern|jedoch)\\b");
    private static final Pattern COORDINATION = Pattern.compile("(?iuU),\\s*(?:(?:and|und)\\s+)?|\\b(?:and|und)\\b");
    private static final Pattern REQUIRED = Pattern.compile("(?iuU)\\b(?:must|shall|muss|müssen)\\b");
    private static final Pattern INDEPENDENT = Pattern.compile(
            "(?iuU)\\b(?:local|independent|separate|lokal\\p{L}*|unabhängig\\p{L}*|eigenständig\\p{L}*|separat\\p{L}*|getrennt\\p{L}*)\\b");
    private static final Pattern UNCERTAIN = Pattern.compile(
            "(?iuU)\\b(?:may|might|could|would|perhaps|possibly|optional|uncertain|unknown"
            + "|könnte\\p{L}*|würde\\p{L}*|sollte\\p{L}*|vielleicht|möglicherweise|denkbar|eventuell|fraglich|unklar)\\b");
    private static final Pattern NEGATION = Pattern.compile("(?iuU)\\b(?:no|not|never|without|kein\\p{L}*|nicht|ohne|weder)\\b");
    private static final Pattern REVIEW_EXCLUSION = Pattern.compile(
            "(?iuU)\\b(?:cannot|forbidden|prohibited|excluded|unavailable|nie|niemals|unzulässig|verboten|ausgeschlossen|untersagt)\\b");
    private static final Pattern DEPENDENCY_CONDITION = Pattern.compile("(?iuU)\\b(?:without|ohne)\\b");
    private static final Pattern UNAVAILABLE = Pattern.compile(
            "(?iuU)\\b(?:unavailable|outage|offline|ausgefallen|ausfall|nicht\\s+(?:erreichbar|verfügbar))\\b");
    // @ stands for exactly the matched cue. Keep the negation attached to its own predicate.
    private static final Pattern PROHIBITED_USE = Pattern.compile(
            "(?:@ (?:must|shall) (?:not|never) be (?:used|employed|deployed)"
            + "|@ (?:darf|dürfen) (?:nicht|nie|niemals) (?:verwendet|eingesetzt|genutzt|benutzt) werden"
            + "|\\b(?:must|shall) (?:not|never) (?:use|employ|deploy)(?: (?:the|a|an|any))? @"
            + "|\\b(?:darf|dürfen) (?:kein(?:en|e|em|er|es)? @|(?:nicht|nie|niemals) (?:(?:den|die|das) )?@"
            + "|(?:(?:den|die|das) )?@ (?:nicht|nie|niemals)) (?:verwenden|einsetzen|nutzen|benutzen))$");
    private static final Set<String> TECHNICAL_ROOTS = Set.of("UA", "CR", "CI", "CO");
    // Only an unqualified, independent scope statement can turn off technical suggestions.
    private static final Pattern NO_SYSTEM = Pattern.compile(
            "(?iuU)(?:(?:es (?:wird|werden|soll|sollen) )?kein(?:e)? IT[- ]Systeme? "
            + "(?:(?:wird|werden|soll|sollen) )?(?:eingesetzt|benötigt|verwendet|genutzt)(?: werden)?"
            + "|no IT systems? (?:(?:is|are|shall be|will be|must be) )?(?:used|needed|required|involved))");
    private static final Pattern DIGITAL = Pattern.compile(
            "(?iuU)\\b(?:digital\\w*|elektronisch\\w*|electronic\\w*|online\\w*|computer\\w*|software\\w*|\\w*portal"
            + "|(?-i:IT)|\\w*systeme?|\\w*systems|web\\w*|\\w*anwendung\\w*|app|API|\\w*datenbank|database|server)\\b");
    private static final int MAX_SKIPPED_WORDS = 4;
    private static final Pack PACK = load();

    private record File(String source, Set<String> workbookSha256, List<Row> entries) {}
    record Row(String code, String uuid, String title, Fields english, Fields german, List<String> exclusions,
               ReviewHints reviewHints) {}
    record ReviewHints(List<String> english, List<String> german) {}
    private record Pack(String source, Set<String> digests, Map<String, Row> rows) {}
    private record Cue(String code, List<String> words, boolean exclusion, boolean unavailable, int gap) {
        int end(List<String> sentence, int start) {
            // Ordered terms in a short window, including stop words such as "no" and "without".
            int end = Math.min(sentence.size(), start + words.size() + gap);
            int next = 1, matchedEnd = start + 1;
            for (int i = start + 1; i < end && next < words.size(); i++) {
                if (words.get(next).equals(sentence.get(i))) { next++; matchedEnd = i + 1; }
            }
            return next == words.size() ? matchedEnd : -1;
        }
    }

    record Evidence(Set<String> supported, Set<String> excluded) {
        private static final Evidence EMPTY = new Evidence(Set.of(), Set.of());
    }
    private record Matches(Set<String> positive, Set<String> negative, Set<String> outages) {}

    private final Map<String, List<Cue>> byFirstWord = new HashMap<>();
    private final Map<String, List<Cue>> reviewByWord = new HashMap<>();
    private final Set<String> technicalCodes;

    CatalogueSearchContext(List<RootCatalogueSnapshot> snapshots) {
        var technical = new HashSet<String>();
        for (var snapshot : snapshots) {
            for (var node : snapshot.nodes()) {
                if (TECHNICAL_ROOTS.contains(snapshot.rootCode())
                        && CatalogueSearchVocabulary.pinned(snapshot, node.code(), node.taxonomyRoot(), PACK.digests()))
                    technical.add(node.code());
                var row = lookup(snapshot, node);
                if (row == null) continue;
                for (var fields : List.of(row.english(), row.german())) {
                    fields.aliases().forEach(phrase -> add(row.code(), phrase, false, 0));
                    fields.usage().forEach(phrase -> add(row.code(), phrase, false, MAX_SKIPPED_WORDS));
                }
                if (row.reviewHints() != null) {
                    for (var language : List.of(row.reviewHints().english(), row.reviewHints().german())) {
                        for (var phrase : language) {
                            var tokens = words(phrase);
                            reviewByWord.computeIfAbsent(tokens.getFirst(), unused -> new ArrayList<>())
                                    .add(new Cue(row.code(), tokens, false, false, tokens.size() >= 3 ? MAX_SKIPPED_WORDS : 0));
                        }
                    }
                }
                row.exclusions().forEach(phrase -> add(row.code(), phrase, true, MAX_SKIPPED_WORDS));
            }
        }
        technicalCodes = Set.copyOf(technical);
    }

    static Row lookup(RootCatalogueSnapshot snapshot, RootCatalogueSnapshot.Node node) {
        return lookup(snapshot, node.code(), node.uuid(), node.nameEn(), node.taxonomyRoot());
    }

    static Row lookup(RootCatalogueSnapshot snapshot, String code, String uuid, String title, String root) {
        var row = PACK.rows().get(code);
        return row != null && row.uuid().equals(uuid) && row.title().equals(title)
                && CatalogueSearchVocabulary.pinned(snapshot, code, root, PACK.digests()) ? row : null;
    }

    static String source() { return PACK.source(); }

    private void add(String code, String phrase, boolean exclusion, int gap) {
        var terms = words(phrase);
        if (terms.isEmpty() || exclusion && terms.size() < 2)
            throw new IllegalStateException("Invalid catalogue context phrase for " + code);
        var cue = new Cue(code, terms, exclusion, exclusion && UNAVAILABLE.matcher(phrase).find(), gap);
        byFirstWord.computeIfAbsent(terms.getFirst(), ignored -> new ArrayList<>()).add(cue);
    }

    /** Weaker hints only open a review. They never enter the alias, evidence or glossary index. */
    List<String> reviewHints(String text) {
        if (text == null || text.isBlank() || reviewByWord.isEmpty()) return List.of();
        var hints = new java.util.LinkedHashSet<String>();
        for (String clause : reviewClauses(text)) {
            var tokens = words(clause);
            for (int i = 0; i < tokens.size(); i++) {
                for (var cue : reviewByWord.getOrDefault(tokens.get(i), List.of())) {
                    if (cue.end(tokens, i) >= 0) hints.add(cue.code());
                }
            }
        }
        if (hints.isEmpty()) return List.of();
        var evidence = match(text);
        hints.removeAll(evidence.supported());
        hints.removeAll(evidence.excluded());
        return List.copyOf(hints);
    }

    Evidence match(String text) {
        if (text == null || text.isBlank() || byFirstWord.isEmpty() && technicalCodes.isEmpty()) return Evidence.EMPTY;
        var clauses = CLAUSE.split(text);
        boolean noSystem = false;
        var supported = new HashSet<String>();
        var excluded = new HashSet<String>();
        var affirmed = new HashSet<String>();
        for (String clause : clauses) {
            if (NO_SYSTEM.matcher(clause.strip()).matches()) {
                noSystem = true;
                continue;
            }
            var matches = matches(clause);
            var positive = new HashSet<>(matches.positive());
            // An outage in one scenario does not suppress a separately requested service in another.
            positive.removeAll(matches.negative());
            var definite = new HashSet<>(matches(affirmativePart(clause)).positive());
            definite.retainAll(positive);
            affirmed.addAll(definite);
            // A coordinated replacement has its own explicit duty; the failed primary is not reinstated.
            var replacements = replacements(clause, matches.outages());
            positive.addAll(replacements);
            affirmed.addAll(replacements);
            supported.addAll(positive);
            excluded.addAll(matches.negative());
        }
        excluded.removeAll(affirmed);
        if (noSystem && java.util.Collections.disjoint(supported, technicalCodes)
                && java.util.Arrays.stream(clauses).noneMatch(clause -> !NO_SYSTEM.matcher(clause.strip()).matches()
                    && DIGITAL.matcher(clause).find()))
            excluded.addAll(technicalCodes);
        supported.removeAll(excluded);
        return new Evidence(Set.copyOf(supported), Set.copyOf(excluded));
    }

    private Matches matches(String text) {
        var positive = new HashSet<String>();
        var negative = new HashSet<String>();
        var outages = new HashSet<String>();
        var prohibited = new HashSet<String>();
        var tokens = words(text);
        boolean asserted = text.indexOf('?') < 0 && !UNCERTAIN.matcher(text).find();
        for (int i = 0; i < tokens.size(); i++) {
            var cues = byFirstWord.get(tokens.get(i));
            if (cues == null) continue;
            for (var cue : cues) {
                int end = cue.end(tokens, i);
                if (end < 0) continue;
                if (cue.exclusion()) {
                    negative.add(cue.code());
                    (cue.unavailable() ? outages : prohibited).add(cue.code());
                } else if (asserted && prohibitedUse(tokens, i, end)) {
                    negative.add(cue.code());
                    prohibited.add(cue.code());
                } else {
                    positive.add(cue.code());
                }
            }
        }
        outages.removeAll(prohibited);
        return new Matches(positive, negative, outages);
    }

    private static boolean prohibitedUse(List<String> tokens, int start, int end) {
        // The longest direct predicate has four words on either side. A trailing guard
        // ("must not use chat without ...") is not a categorical ban on the application.
        int stop = end;
        while (stop < tokens.size() && !Set.of("and", "und").contains(tokens.get(stop))) {
            if (stop - end == 4) return false;
            stop++;
        }
        String before = String.join(" ", tokens.subList(Math.max(0, start - 4), start));
        String after = String.join(" ", tokens.subList(end, stop));
        return PROHIBITED_USE.matcher(before + " @" + (after.isEmpty() ? "" : " " + after)).find();
    }

    private Set<String> replacements(String clause, Set<String> outages) {
        if (outages.isEmpty() || clause.indexOf('?') >= 0) return Set.of();
        var result = new HashSet<String>();
        var boundary = COORDINATION.matcher(clause);
        while (boundary.find()) {
            String duty = affirmativePart(clause.substring(boundary.end()));
            if (!REQUIRED.matcher(duty).find() || !INDEPENDENT.matcher(duty).find()) continue;
            var matches = matches(duty);
            var positive = new HashSet<>(matches.positive());
            positive.removeAll(matches.negative());
            positive.retainAll(outages);
            result.addAll(positive);
        }
        return result;
    }

    /** A review needs a local affirmative clause. Never combine words across independent duties. */
    static List<String> reviewClauses(String passage) {
        return CLAUSE.splitAsStream(passage)
                .filter(clause -> !REVIEW_EXCLUSION.matcher(clause).find() && !UNCERTAIN.matcher(clause).find())
                // A trailing "without X" supplies no cue. A negated predicate after it still applies.
                .filter(clause -> !NEGATION.matcher(DEPENDENCY_CONDITION.matcher(clause).replaceAll(" ")).find())
                .map(CatalogueSearchContext::affirmativePart).filter(clause -> !clause.isBlank()).toList();
    }

    private static String affirmativePart(String clause) {
        if (clause.indexOf('?') >= 0) return "";
        // A trailing dependency condition does not negate the duty before it. Its own cues affirm nothing.
        var condition = DEPENDENCY_CONDITION.matcher(clause);
        String duty = condition.find() ? clause.substring(0, condition.start()) : clause;
        return UNCERTAIN.matcher(duty).find() || NEGATION.matcher(duty).find() ? "" : duty;
    }

    private static List<String> words(String text) {
        var matcher = WORD.matcher(text.toLowerCase(Locale.ROOT));
        var tokens = new ArrayList<String>();
        while (matcher.find()) tokens.add(matcher.group());
        return tokens;
    }

    private static Pack load() {
        try (var stream = Objects.requireNonNull(CatalogueSearchContext.class
                .getResourceAsStream("/data/catalogue-search-context-v1.json"))) {
            var file = new ObjectMapper().readValue(stream, File.class);
            var rows = new HashMap<String, Row>();
            for (var row : file.entries()) {
                if (rows.putIfAbsent(row.code(), row) != null)
                    throw new IllegalStateException("Duplicate catalogue context target " + row.code());
            }
            return new Pack(file.source(), Set.copyOf(file.workbookSha256()), Map.copyOf(rows));
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }
}
