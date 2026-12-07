package com.taxonomy.catalog.administration;

import com.taxonomy.dto.AdministrativeSourceMatch;
import com.taxonomy.dto.AdministrativeSourceMatch.Source;
import com.taxonomy.dto.AdministrativeSourceLookup;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import java.io.*;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

import static com.taxonomy.dto.AdministrativeSourceMatch.BUNDLED_REVISION;

@Service
public class AdministrativeCatalogueService implements AdministrativeSourceLookup {
    private static final Pattern WORDS = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Set<String> GENERIC = Set.of("einer","eines","einen","wegen","sowie","durch","leistungen",
            "leistung","beantragen","antrag","ausstellung","bewilligung","anderung","erteilung","feststellung");
    private static final String RESOURCE = "/catalogue/administration/";
    private final AdministrativeCatalogueStore store;
    record Entry(Source source, List<String> terms, int minimumTerms) {}
    private record Token(String original,String padded) {}
    private record IndexedEntry(Entry entry,List<Token> terms,String key) {
        IndexedEntry(Entry entry) {
            this(entry,entry.terms().stream().map(t -> new Token(t," " + normalize(t) + " ")).toList(),
                    " " + normalize(entry.source().externalId()) + " ");
        }
    }
    private final Map<String, List<IndexedEntry>> editions;
    private final Map<String,List<IndexedEntry>> indexes = Collections.synchronizedMap(new LinkedHashMap<>(16,0.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String,List<IndexedEntry>> oldest) { return size() > 8; }
    });

    public AdministrativeCatalogueService(AdministrativeCatalogueStore store, ObjectMapper mapper) throws IOException {
        this.store = store;
        var entries = new ArrayList<>(List.of(mapper.readValue(resource("references-v1.json"), Entry[].class)));
        // These are factual projections. The digest identifies the full official response before projection.
        addFim(entries, mapper, "99085001012012", "f54743b1b6253fdd012eaf6f2d39cb3a82fb63677b1092aa8af42bd045d04117");
        addFim(entries, mapper, "99107023037000", "b4dde5bd8b4e5358bbe33878022e1c21272e80e4c862af9d22a6de4c2d067eba");
        addFim(entries, mapper, "process", "8a4be678bfc7da041ed96f724abfab95b078db6c55e60e0995a827c9c324c95f");
        addFim(entries, mapper, "field", "38cfe95c1cb3df5535d8b344d558e037b900b920756c1756d74692845656d238");
        var first = entries.stream().map(IndexedEntry::new).toList();
        var current = new ArrayList<>(first);
        for (var view : PublicReferenceModelCatalogue.views()) current.add(new IndexedEntry(modelEntry(view)));
        this.editions = Map.of(AdministrativeSourceMatch.FIRST_BUNDLED_REVISION, first, BUNDLED_REVISION, List.copyOf(current));
    }

    private static byte[] resource(String name) throws IOException {
        try (var stream = AdministrativeCatalogueService.class.getResourceAsStream(RESOURCE + name)) {
            if (stream == null) throw new IOException("Missing administrative catalogue resource " + name);
            return stream.readAllBytes();
        }
    }

    private static void addFim(List<Entry> entries, ObjectMapper mapper, String key, String sha) throws IOException {
        entries.add(asEntry(FimServiceImporter.parse(mapper, resource("fim-" + key + ".json"), sha).getFirst()));
    }

    static Entry modelEntry(AdministrativeSourceMatch.ModelView view) {
        var levels = switch (view.jurisdiction()) {
            case "DE" -> List.of(AdministrativeSourceMatch.Level.FEDERAL, AdministrativeSourceMatch.Level.STATE);
            case "NL" -> List.of(AdministrativeSourceMatch.Level.MUNICIPAL);
            case "EU" -> List.of(AdministrativeSourceMatch.Level.EU);
            default -> throw new IllegalArgumentException("Unknown reference jurisdiction: " + view.jurisdiction());
        };
        var roles = levels.stream().map(level -> new AdministrativeSourceMatch.Responsibility(level,
                AdministrativeSourceMatch.Role.REFERENCE)).toList();
        var source = new Source(view.scheme(), view.externalId(), view.title(),
                AdministrativeSourceMatch.Kind.REFERENCE_ARCHITECTURE, view.publisher(), view.jurisdiction(),
                roles, view.sourceUri(), view.version(), "PUBLISHED", true, List.of(), view.sourceSha256(),
                Map.of(), List.of(), new AdministrativeSourceMatch.ModelExcerpt(view.nodes(), view.edges(), view.terms()));
        return new Entry(source, view.terms(), 1);
    }

    private static Entry asEntry(Source source) {
        if (source.model() != null) return new Entry(source, source.model().searchTerms(), 1);
        var terms = WORDS.matcher(source.title()).results().map(result -> result.group()).distinct()
                .filter(term -> term.length() >= 4 && !GENERIC.contains(normalize(term))).limit(32).toList();
        return new Entry(source, terms, Math.min(2, Math.max(1, terms.size())));
    }

    private List<IndexedEntry> entries(String revision, Scope context) {
        AdministrativeSourceMatch.checkRevision(revision);
        if (revision == null) return List.of();
        if (editions.containsKey(revision)) return editions.get(revision);
        try {
            var snapshot = store.read(revision, context);
            var cached = indexes.get(revision);
            if (cached != null) return cached;
            var entries = new LinkedHashMap<List<String>, IndexedEntry>();
            for (var e : editions.get(snapshot.bundledRevision())) entries.put(List.of(e.entry().source().scheme(),e.entry().source().externalId()),e);
            for (var s : snapshot.sources()) entries.put(List.of(s.scheme(),s.externalId()),new IndexedEntry(asEntry(s)));
            var indexed = List.copyOf(entries.values());
            indexes.put(revision,indexed);
            return indexed;
        } catch (IOException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Administrative catalogue unavailable", error);
        }
    }

    public List<Source> sources(String revision, Scope context) {
        return entries(revision, context).stream().map(e -> e.entry().source()).toList();
    }

    public List<AdministrativeSourceMatch> search(String revision, String requirement, Scope context) {
        if (revision == null) return List.of();
        String query = " " + normalize(requirement) + " ";
        var matches = new ArrayList<AdministrativeSourceMatch>();
        for (var indexed : entries(revision, context)) {
            var e = indexed.entry();
            if (!e.source().availableForMatching()) continue;
            var terms = indexed.terms().stream().filter(t -> query.contains(t.padded())).map(Token::original).toList();
            boolean exactKey = (e.source().model() != null || e.source().scheme().startsWith("FIM-"))
                    && query.contains(indexed.key());
            if (exactKey || terms.size() >= e.minimumTerms())
                matches.add(new AdministrativeSourceMatch(e.source(), exactKey ? List.of(e.source().externalId()) : terms));
        }
        return matches.stream().sorted(Comparator.<AdministrativeSourceMatch>comparingInt(m -> m.matchedTerms().size())
                .reversed().thenComparing(m -> m.source().scheme()).thenComparing(m -> m.source().externalId())).limit(12).toList();
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace("ß","ss").replaceAll("[^\\p{L}\\p{N}]+"," ").strip();
    }
}
