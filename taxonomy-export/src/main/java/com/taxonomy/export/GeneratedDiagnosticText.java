package com.taxonomy.export;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.stream.Collectors;
import com.taxonomy.dto.RequirementElementView;
import java.util.regex.Pattern;

/** Display translations for recognized generated diagnostics, never for original reasons or quotes. */
public final class GeneratedDiagnosticText {
    private static final Pattern DIRECT_ASSESSMENT_NOTICE = Pattern.compile("(?m)^" + Pattern.quote(
            "Directly assessed relevance; this alone does not establish a relationship or required implementation.") + "$");
    private static final Pattern SCOPED_CONTRIBUTION_HEADING = Pattern.compile("(?m)^" + Pattern.quote(
            "Requirement-scoped contribution proposals:"));

    private static final Map<String, String> EXACT = Map.ofEntries(
            Map.entry("Copilot reports were skipped because the analysis scope excludes taxonomy or relation work.",
                    "Der gewählte Analyseumfang umfasst nicht die gesamte Taxonomie- und Beziehungsprüfung. Deshalb wurden keine Copilot-Berichte erstellt."),
            Map.entry("Copilot reports were skipped because the retained analysis is partial or unavailable.",
                    "Die gespeicherte Analyse war unvollständig oder nicht verfügbar. Deshalb wurden keine Copilot-Berichte erstellt."),
            Map.entry("Requirement-scoped relation proposals; not accepted into the active architecture. Confidence has not been calibrated.",
                    "Beziehungsvorschläge zur Anforderung wurden noch nicht in die aktive Architektur übernommen. Die Konfidenz wurde nicht kalibriert."),
            Map.entry("No verified required relationships available; no score-product or catalogue-seed fallback was used.",
                    "Es liegen keine verifizierten erforderlichen Beziehungen vor. Es wurden keine Ersatzbeziehungen aus Bewertungsprodukten oder Katalogvorlagen erzeugt."),
            Map.entry("RELATION_PROFILE: relevance propagation follows the binding architecture rules.",
                    "RELATION_PROFILE: Die Relevanz wird entlang der im Architekturauftrag zugelassenen Beziehungsrichtungen weitergegeben."),
            Map.entry("RELATION_SEARCH_PARTIAL: see the analysis report for unassessed work, questions and budget limits.",
                    "RELATION_SEARCH_PARTIAL: Unbewertete Arbeit, offene Fragen und Budgetgrenzen sind im Analysebericht dokumentiert."),
            Map.entry("Review the stated conditions before selecting any conditional component proposal.",
                    "Bei bedingten Komponentenvorschlägen sind vor der Auswahl die genannten Voraussetzungen zu prüfen."),
            Map.entry("The underlying relational projection was marked stale when the report was generated.",
                    "Die zugrunde liegende relationale Projektion war bei der Berichterzeugung als veraltet markiert."));
    private static final Map<Pattern, String> FORMATS = formats();

    private GeneratedDiagnosticText() { }

    public static String display(String value, boolean german) {
        if (!german || value == null) return value;
        String exact = EXACT.get(value);
        if (exact != null) return exact;
        for (var format : FORMATS.entrySet()) {
            var match = format.getKey().matcher(value);
            if (match.matches()) return match.replaceFirst(format.getValue());
        }
        return value;
    }

    /** The three authored fields retained by a contribution. None are parsed or translated. */
    public record ContributionText(String text, String quote, String condition) {
        String stored() {
            return (condition == null || condition.isBlank() ? "" : "Condition: " + condition + " | ")
                    + text + " | Original: " + quote;
        }
    }

    private static final String CONTRIBUTION = "Requirement-scoped contribution: ";
    private static final String SCOPED = "Requirement-scoped contribution proposals: ";
    private static final String SOURCE_ONLY = "SOURCE_ONLY: quoted requirement contribution proposal; no verified required relationship is implied. ";
    private static final Pattern TECHNICAL = Pattern.compile("^(?:[A-Za-z0-9_-]+: )?TECHNICAL_ASSESSMENT_FAILURE: (.*)$", Pattern.DOTALL);
    private static final Pattern BUDGET = Pattern.compile("PROMPT_BUDGET: prompt/schema input size [0-9]+ exceeds ([0-9]+) "
            + Pattern.quote("(characters and UTF-8 bytes checked); catalogue evidence was not truncated"));

    /** Null identifies a business question. Equivalent budget failures form one review note in a brief. */
    public static String technicalReviewNote(String message, boolean de) {
        if (message == null) return null;
        var technical = TECHNICAL.matcher(message);
        if (!technical.matches()) return null;
        var budget = BUDGET.matcher(technical.group(1));
        if (budget.matches()) return (de
                ? "Die Modellanfrage überschritt die Eingabegrenze von %s (Zeichen und UTF-8-Bytes). Die Katalogbelege blieben vollständig. Die betroffenen Beziehungen sind ungeprüft."
                : "The model request exceeded the input limit of %s (characters and UTF-8 bytes). Catalogue evidence was retained. The affected relationships remain unassessed.").formatted(budget.group(1));
        return (de ? "Technischer Prüfhinweis: " : "Technical review note: ") + technical.group(1);
    }

    /** Localize generated notices while preserving original statements and their punctuation. */
    public static String nodeReason(String value, boolean german) {
        return nodeReason(value, null, List.of(), german);
    }

    public static String nodeReason(String value, String source, List<ContributionText> contributions, boolean de) {
        if (value == null) return null;
        if (value.startsWith(CONTRIBUTION)) {
            // The projection records the same statement as both presence reason and inclusion reason.
            String statement = value.substring(CONTRIBUTION.length());
            int separator = statement.indexOf("\n\n");
            if (separator > 0 && statement.substring(0, separator).equals(statement.substring(separator + 2)))
                statement = statement.substring(0, separator);
            return (de ? "Beitrag zur Anforderung: " : CONTRIBUTION) + statement;
        }
        for (String heading : List.of(RequirementElementView.CONDITIONAL_HEADING, SCOPED, SOURCE_ONLY)) {
            int boundary = value.indexOf("\n\n" + heading);
            if (!value.startsWith(heading) && boundary < 0) continue;
            int start = value.startsWith(heading) ? 0 : boundary + 2;
            String introduction = localizedNotice(value.substring(0, start), de);
            String title = !de ? heading : heading.equals(RequirementElementView.CONDITIONAL_HEADING)
                    ? "Bedingter Beitragsvorschlag. Voraussetzungen vor einer Übernahme prüfen. "
                    : heading.equals(SCOPED) ? "Beitragsvorschläge zur Anforderung: "
                    : "Vorgeschlagener Beitrag aus der Anforderung. Eine erforderliche Verbindung ist noch offen. ";
            // Match the complete generated projection (including its legacy length limit) before
            // replacing it. Pipes and field-like text inside original quotes are ordinary text.
            if (!contributions.isEmpty()) {
                String stored = heading + contributions.stream().map(ContributionText::stored).collect(Collectors.joining(" | "));
                if (RequirementElementView.boundedReason(stored).equals(value.substring(start))) {
                    return introduction + title + contributions.stream().map(c -> c.text()
                            + (c.condition() == null || c.condition().isBlank() ? "" : (de ? " · Bedingung: " : " · Condition: ") + c.condition())
                            + sourceReference(source, c.quote(), de)).collect(Collectors.joining("\n"));
                }
            }
            String body = value.substring(start + heading.length());
            // Historical reports may lack the typed list. Only a verifiable terminal quotation
            // can be abbreviated. Unrecognised or ambiguous prose is preserved.
            String marker = " | Original: ";
            for (int i = body.indexOf(marker); source != null && i >= 0; i = body.indexOf(marker, i + marker.length())) {
                String quote = body.substring(i + marker.length());
                if (!quote.isBlank() && source.contains(quote)) {
                    body = body.substring(0, i) + sourceReference(source, quote, de);
                    break;
                }
            }
            if (de && body.startsWith("Condition: ")) body = "Bedingung: " + body.substring("Condition: ".length());
            return introduction + title + body;
        }
        return localizedNotice(value, de);
    }

    private static String localizedNotice(String value, boolean de) {
        if (!de) return value;
        String localized = DIRECT_ASSESSMENT_NOTICE.matcher(value).replaceAll(
                "Diese Bewertung betrifft ausschließlich die Relevanz. Beziehungen und Umsetzungsbedarf erfordern eigene Nachweise.");
        return SCOPED_CONTRIBUTION_HEADING.matcher(localized).replaceAll("Beitragsvorschläge zur Anforderung:");
    }

    public static String sourceReference(String source, String quote, boolean de) {
        if (quote == null || quote.isBlank()) return "";
        int start = source == null ? -1 : source.indexOf(quote);
        if (start >= 0 && source.indexOf(quote, start + 1) < 0)
            return (de ? " · Quelltext [%d, %d)" : " · Source text [%d, %d)").formatted(start, start + quote.length());
        return (de ? " · Quellzitat: " : " · Source quote: ") + quote;
    }

    /** Call only when the source explicitly identifies a deterministic fallback reason. */
    public static String deterministicReason(String value, boolean german) {
        if (!german || value == null) return value;
        return switch (value) {
            case "The node was evaluated, scored 0%, and was therefore not pursued in this path." ->
                    "Der Knoten wurde bewertet, erhielt 0 % und wurde deshalb in diesem Pfad nicht weiter verfolgt.";
            case "No separate AI reason was available for this positive score. Inclusion in the report follows only from the stored value and taxonomy hierarchy." ->
                    "Für diesen positiven Bewertungswert lag keine separate KI-Einzelbegründung vor. Die Aufnahme in den Bericht folgt ausschließlich aus dem gespeicherten Wert und der Taxonomiehierarchie.";
            default -> value;
        };
    }

    private static Map<Pattern, String> formats() {
        var result = new LinkedHashMap<Pattern, String>();
        result.put(Pattern.compile("Incomplete analysis for ([A-Za-z0-9_-]+): Failed to parse LLM response: Requirement quote must occur verbatim in the original analysed text"),
                "Unvollständige Analyse für $1: Das vom Modell angegebene Zitat wurde im Anforderungstext nicht wörtlich gefunden.");
        result.put(Pattern.compile("RELATION_SEARCH_PARTIAL: (\\d+)/(\\d+) evaluation attempts; (\\d+) unfinished search batches\\. (\\d+) unassessed sources; (\\d+) pending and (\\d+) unresolved source/target searches\\.(.*)", Pattern.DOTALL),
                "RELATION_SEARCH_PARTIAL: $1/$2 Bewertungsversuche; $3 nicht abgeschlossene Suchpakete. $4 unbewertete Quellen; $5 ausstehende und $6 ungeklärte Suchen nach Quell-/Zielpaaren.$7");
        result.put(Pattern.compile("RELATION_SEARCH_PARTIAL: (\\d+)/(\\d+) evaluation attempts; (\\d+) unfinished search batches\\.(.*)", Pattern.DOTALL),
                "RELATION_SEARCH_PARTIAL: $1/$2 Bewertungsversuche; $3 nicht abgeschlossene Suchpakete.$4");
        result.put(Pattern.compile("ROOT_SOURCE_UNRESOLVED (BP|BR|CP|CI|CO|CR|IP|UA): identify a concrete required contribution below this catalogue container\\.(.*)", Pattern.DOTALL),
                "ROOT_SOURCE_UNRESOLVED $1: Einen konkreten erforderlichen Beitrag unterhalb dieses Katalogcontainers bestimmen.$2");
        result.put(Pattern.compile("SOURCE_LIMIT: (\\d+) sources remain unassessed\\.(.*)", Pattern.DOTALL),
                "SOURCE_LIMIT: $1 Quellen sind noch unbewertet.$2");
        result.put(Pattern.compile("SOURCE_ONLY: (\\d+) quoted contribution proposals retained without verified required relationships; review their open dependencies\\.(.*)", Pattern.DOTALL),
                "SOURCE_ONLY: $1 zitierte Beitragsvorschläge bleiben ohne verifizierte erforderliche Beziehungen erhalten. Ihre offenen Abhängigkeiten sind zu prüfen.$2");
        result.put(Pattern.compile("GENERIC_RELATION_CONTEXT: (\\d+) automatic relationships used a taxonomy container\\. See retained analysis evidence for context\\.(.*)", Pattern.DOTALL),
                "GENERIC_RELATION_CONTEXT: $1 automatisch ermittelte Beziehungen verwendeten einen Taxonomiecontainer. Der Kontext ist in der gespeicherten Analyseevidenz dokumentiert.$2");
        result.put(Pattern.compile("DECISIONS_PENDING: (\\d+) optional/alternative contexts remain unaccepted in structured evidence; no optional-only edge is included in the required view\\.(.*)", Pattern.DOTALL),
                "DECISIONS_PENDING: $1 optionale oder alternative Kontexte sind in der strukturierten Evidenz noch nicht angenommen. Rein optionale Beziehungen sind nicht in der erforderlichen Sicht enthalten.$2");
        result.put(Pattern.compile("NODE_LIMIT: (\\d+) relations omitted from this view; complete evidence is unchanged in the analysis report\\.(.*)", Pattern.DOTALL),
                "NODE_LIMIT: $1 Beziehungen sind in dieser Sicht ausgelassen. Die vollständige Evidenz bleibt im Analysebericht unverändert.$2");
        result.put(Pattern.compile("NODE_LIMIT: (\\d+) source contribution proposals omitted from this view; full source evidence is retained in the report\\.(.*)", Pattern.DOTALL),
                "NODE_LIMIT: $1 Beitragsvorschläge von Quellen sind in dieser Sicht ausgelassen. Die vollständige Quellevidenz bleibt im Bericht erhalten.$2");
        result.put(Pattern.compile("PARTIAL ANALYSIS / TEILANALYSE: (\\d+) unassessed question\\(s\\); missing assessments are not negative findings\\.(.*)", Pattern.DOTALL),
                "PARTIAL ANALYSIS / TEILANALYSE: Offene Fragen ohne Bewertung: $1. Fehlende Bewertungen sind keine negativen Befunde.$2");
        result.put(Pattern.compile("The analysis status is (PARTIAL|ERROR|SUCCESS|PENDING|RUNNING|CANCELLED|FAILED); the result must not be treated as complete without review\\.(.*)", Pattern.DOTALL),
                "Der Analysezustand lautet $1; das Ergebnis darf nicht ohne Prüfung als vollständig behandelt werden.$2");
        result.put(Pattern.compile("((?:[A-Z]{2}-\\d+ · )?)The product family is relevant, but none of its (\\d+) catalogued products reached the suitability threshold of (\\d+(?:\\.\\d+)?)\\.(.*)", Pattern.DOTALL),
                "$1Die Produktfamilie ist relevant, aber keines ihrer $2 katalogisierten Produkte erreichte die Eignungsschwelle von $3.$4");
        result.put(Pattern.compile("Product coverage gap for (.+) \\((.+), (\\d+(?:\\.\\d+)?)%\\): None of the (\\d+) fully evaluated catalogue products reached the suitability threshold( \\(\\d+(?:\\.\\d+)? %\\))?\\. Candidates: (.*)", Pattern.DOTALL),
                "Produktabdeckungslücke für $1 ($2, $3 %): Keines der $4 vollständig bewerteten Katalogprodukte erreichte den Eignungsschwellenwert$5. Kandidaten: $6");
        result.put(Pattern.compile("RELATION_PROFILE: omitted a relationship outside the binding architecture rules: (.+)\\.", Pattern.DOTALL),
                "RELATION_PROFILE: Diese Beziehung ist durch den Architekturauftrag nicht zugelassen und wurde ausgelassen: $1.");
        return java.util.Collections.unmodifiableMap(result);
    }
}
