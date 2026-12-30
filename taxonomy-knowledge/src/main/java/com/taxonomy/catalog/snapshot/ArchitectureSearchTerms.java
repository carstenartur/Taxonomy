package com.taxonomy.catalog.snapshot;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Snapshot;
import com.taxonomy.catalog.relations.CatalogueDefinitionFingerprint;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.TaxonomyNodeDto;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Search-only references. Never change the relation ranks, vector texts or direct evidence vocabulary. */
public final class ArchitectureSearchTerms {
    private static final String RESOURCE = ArchitectureGuidanceProfiles.DEFAULT_RESOURCE;
    private static final Pattern BREAK = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Set<String> SEARCHABLE = Set.of("supported", "context");
    private static final String STANDARD = CatalogueDefinitionFingerprint.of(CatalogueDefinition.standard());

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Profile(String name, String edition, String framework, String workbookSha256,
                           String definitionFingerprint, List<Process> processes, List<Keyword> search) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Process(String code, String uuid, Original original, String status, Terms terms, List<Citation> citations) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Original(String source, String reference) {}
    private record Terms(List<String> de, List<String> en) {}
    private record Citation(String publication, String chapter, String section, String pages) {}
    private record Keyword(String term, List<String> codes) {}
    private record Phrase(String padded, int words, String code) {}
    private record Entry(Process row, String provenance) {
        boolean matches(String root, String uuid, String source, String reference) {
            return root != null && row.code().startsWith(root + "-") && row.uuid().equals(uuid)
                    && row.original().source().equals(source) && row.original().reference().equals(reference);
        }
    }

    private static final ArchitectureSearchTerms NONE = new ArchitectureSearchTerms(null, Map.of(), List.of());
    private static final ArchitectureSearchTerms BUNDLED = load();

    private final String workbook;
    private final Map<String, Entry> entries;
    private final List<Phrase> phrases;

    private ArchitectureSearchTerms(String workbook, Map<String, Entry> entries, List<Phrase> phrases) {
        this.workbook = workbook;
        this.entries = Map.copyOf(entries);
        this.phrases = List.copyOf(phrases);
    }

    private static ArchitectureSearchTerms load() {
        try (var input = ArchitectureSearchTerms.class.getResourceAsStream(RESOURCE)) {
            if (input == null) throw new IOException("Missing profile");
            var profile = new ObjectMapper().readValue(input, Profile.class);
            if (!STANDARD.equals(profile.definitionFingerprint())) return NONE;
            var rows = new HashMap<String, Entry>();
            for (var row : profile.processes()) {
                if (!SEARCHABLE.contains(row.status())) continue;
                if (row.uuid() == null || !java.util.UUID.fromString(row.uuid()).toString().equals(row.uuid())
                        || row.original().source().isBlank() || row.original().reference().isBlank())
                    throw new IllegalArgumentException("Invalid process identity");
                var ref = row.citations().stream().filter(c -> profile.framework().equals(c.publication()))
                        .findFirst().orElseThrow();
                String note = profile.name() + " (" + profile.edition() + ") " + ref.chapter() + " § "
                        + ref.section() + ", p. " + ref.pages() + " · " + row.status() + " · retrieval only";
                if (rows.putIfAbsent(row.code(), new Entry(row, note)) != null)
                    throw new IllegalArgumentException("Duplicate guidance code");
            }
            var terms = new ArrayList<Phrase>();
            for (var key : profile.search()) {
                String term = normalize(key.term());
                for (String code : key.codes()) {
                    var entry = rows.get(code);
                    if (entry == null || term.isBlank() || !term.equals(key.term()))
                        throw new IllegalArgumentException("Ineligible process reference");
                    var words = entry.row().terms();
                    if (java.util.stream.Stream.concat(words.en().stream(), words.de().stream())
                            .map(ArchitectureSearchTerms::normalize).noneMatch(term::equals))
                        throw new IllegalArgumentException("Unreviewed search phrase");
                    terms.add(new Phrase(" " + term + " ", term.split(" ").length, code));
                }
            }
            return new ArchitectureSearchTerms(profile.workbookSha256(), rows, terms);
        } catch (IOException | RuntimeException invalid) {
            LoggerFactory.getLogger(ArchitectureSearchTerms.class).warn("Architecture search profile unavailable: {}", RESOURCE);
            return NONE;
        }
    }

    public static ArchitectureSearchTerms bundled() {
        return BUNDLED;
    }

    public boolean supports(Snapshot generation, CatalogueDefinition definition) {
        return CatalogueDefinitionFingerprint.supportsStandardEdition(workbook, generation, definition);
    }

    /** Bind only the rows actually present in this authorized snapshot. */
    static ArchitectureSearchTerms bind(List<RootCatalogueSnapshot> roots) {
        if (roots.isEmpty() || BUNDLED == NONE) return NONE;
        var entries = new HashMap<String, Entry>();
        for (var root : roots) {
            var definition = root.catalogueDefinition() == null
                    ? CatalogueDefinition.standard() : root.catalogueDefinition().definition();
            if (!BUNDLED.supports(root.catalogueProvenance(), definition)) return NONE;
            for (var node : root.nodes()) {
                var entry = BUNDLED.entries.get(node.code());
                if (entry != null && entry.matches(node.taxonomyRoot(), node.uuid(), node.source(), node.reference()))
                    entries.put(node.code(), entry);
            }
        }
        if (entries.isEmpty()) return NONE;
        return new ArchitectureSearchTerms(BUNDLED.workbook, entries,
                BUNDLED.phrases.stream().filter(p -> entries.containsKey(p.code())).toList());
    }

    void includeReferences(Map<String, String> scopeNotes) {
        entries.forEach((code, entry) -> scopeNotes.merge(code, entry.provenance(), (a, b) -> a + " / " + b));
    }

    /** Keep authoritative Source and Reference intact. Only decorate a DTO created for this lookup. */
    public boolean bindAliases(TaxonomyNodeDto node) {
        if (node.getCode() == null) return false;
        var entry = entries.get(node.getCode());
        if (entry == null || !entry.matches(node.getTaxonomyRoot(), node.getUuid(), node.getSource(), node.getReference()))
            return false;
        node.setCatalogueAliasesDe(entry.row().terms().de());
        node.setCatalogueAliasesEn(entry.row().terms().en());
        return true;
    }

    /** Longest complete phrase per candidate, using the existing external reference weight.
     * No scores for word fragments or negated, speculative or disconnected clauses. */
    public Map<String, Double> matches(String text) {
        if (text == null || text.isBlank() || phrases.isEmpty()) return Map.of();
        var result = new LinkedHashMap<String, Double>();
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC);
        int words = normalize(normalized).split(" ").length;
        for (String clause : CatalogueSearchContext.reviewClauses(normalized)) {
            String value = " " + normalize(clause) + " ";
            for (var phrase : phrases) {
                if (value.contains(phrase.padded()))
                    result.merge(phrase.code(), 74.0 * phrase.words() / words, Math::max);
            }
        }
        return result;
    }

    private static String normalize(String text) {
        return BREAK.matcher(text.toLowerCase(Locale.ROOT)).replaceAll(" ").strip();
    }
}
