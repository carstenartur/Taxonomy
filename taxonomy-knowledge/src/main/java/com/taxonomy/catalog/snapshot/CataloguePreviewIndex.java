package com.taxonomy.catalog.snapshot;

import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.CatalogueAnalysisPreview.Ranking;
import com.taxonomy.dto.TaxonomyNodeDto;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.LowerCaseFilter;
import org.apache.lucene.analysis.StopFilter;
import org.apache.lucene.analysis.de.GermanAnalyzer;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.en.EnglishPossessiveFilter;
import org.apache.lucene.analysis.en.KStemFilter;
import org.apache.lucene.analysis.standard.StandardTokenizer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.analysis.tokenattributes.OffsetAttribute;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Read-only, requirement-independent index of one captured catalogue revision. */
public final class CataloguePreviewIndex {
    public record Match(String code, String root, String parentCode, String nameEn, String nameDe, double score,
                        String analysisRole, boolean architectureCandidate, Integer sourceOrder) {}
    /** Undirected vocabulary overlap between two directly matched nodes, with catalogue title terms as evidence. */
    public record Association(String sourceCode, String targetCode, List<String> sharedTerms) {}
    public record Result(List<Match> matches, List<Match> ancestors, List<Association> associations) {}

    private static final int MATCHES_PER_ROOT = 12;
    private static final int MAX_CANDIDATES_PER_ROOT = 256;
    private static final int FUSION_RANK_CONSTANT = 60;
    private static final double LIVE_MIN_WORD_COVERAGE = 30.0;
    // Raw positive cosine × 100. Only lexical corroboration may use the lower threshold.
    private static final double SEMANTIC_CORROBORATION = 25.0;
    private static final double SEMANTIC_ONLY_FLOOR = 40.0;
    private static final double SEMANTIC_PEAK_FRACTION = 0.85;
    private static final double SEMANTIC_DEVIATIONS = 4.0;
    private static final int MAX_ASSOCIATIONS = 24;
    private static final Comparator<Match> RANK = Comparator.comparingDouble(Match::score).reversed()
            .thenComparing(Match::code);
    private final Set<String> roots;
    private final Map<String, RootCatalogueSnapshot.Node> nodes = new HashMap<>();
    private final Set<String> navigationOnly;
    private final CatalogueSearchContext context;
    private final ArchitectureSearchTerms guidance;
    private final Map<String, String> scopeNotes = new HashMap<>();
    private final LanguageIndex english = new LanguageIndex();
    private final LanguageIndex german = new LanguageIndex();

    private final Map<String, com.taxonomy.dto.CatalogueTerm> glossary = new HashMap<>();
    com.taxonomy.dto.CatalogueTerm term(String code) { return glossary.get(code); }

    RootCatalogueSnapshot.Node node(String code) {
        return nodes.get(code);
    }

    Map<String, String> scopeNotes(Set<String> admittedCodes) {
        var selected = new TreeMap<String, String>();
        for (String code : admittedCodes) {
            String note = scopeNotes.get(code);
            if (note != null) selected.put(code, note);
        }
        return Map.copyOf(selected);
    }

    boolean architectureCandidate(String code) {
        return nodes.containsKey(code) && !navigationOnly.contains(code);
    }

    /**
     * Keep the offered order. A complete title, alias or usage cue in the cited clause can
     * corroborate a proposed contribution. Retrieval rank and descriptive prose cannot.
     */
    public List<String> sourceReviewCandidates(String passage, List<String> codes) {
        if (codes.isEmpty()) return List.of();
        var supported = new HashSet<String>();
        String wording = com.taxonomy.dto.DeferredDesignChoice.catalogueWording(passage);
        for (String clause : CatalogueSearchContext.reviewClauses(wording)) {
            var terms = queryTerms(clause);
            var local = new HashSet<>(terms.context().supported());
            english.corroborate(terms.english(), false, local);
            german.corroborate(terms.german(), true, local);
            local.removeAll(terms.context().excluded());
            supported.addAll(local);
        }
        return codes.stream().filter(supported::contains).filter(this::architectureCandidate).toList();
    }

    /** Retain the direct leader and any corroborated candidates ahead of review-only leads. */
    Ranking forReview(Ranking ranking, String text, Set<String> roots, int limit) {
        String wording = com.taxonomy.dto.DeferredDesignChoice.catalogueWording(text);
        var hints = context.reviewHints(wording).stream().filter(this::architectureCandidate)
                .filter(code -> roots.isEmpty() || roots.contains(nodes.get(code).taxonomyRoot())).toList();
        if (hints.isEmpty()) return ranking;
        var direct = ranking.nodes().stream().filter(Node::architectureCandidate)
                .map(Node::code).toList();
        return CatalogueCandidateExpansion.withReviewHints(ranking, nodes, limit, hints,
                Set.copyOf(sourceReviewCandidates(wording, direct)));
    }

    public CataloguePreviewIndex(List<RootCatalogueSnapshot> snapshots) {
        this(snapshots, true);
    }

    /** Paired measurement can disable only the extra retrieval fields on exactly the same source. */
    public CataloguePreviewIndex(List<RootCatalogueSnapshot> snapshots, boolean useSearchVocabulary) {
        if (snapshots.isEmpty()) throw new IllegalArgumentException("Catalogue snapshots are required");
        roots = snapshots.stream().map(RootCatalogueSnapshot::rootCode).collect(Collectors.toUnmodifiableSet());
        new FrozenCatalogueView(snapshots.getFirst().source(), roots, snapshots);
        var vocabularySources = useSearchVocabulary ? snapshots : List.<RootCatalogueSnapshot>of();
        context = new CatalogueSearchContext(vocabularySources);
        guidance = ArchitectureSearchTerms.bind(vocabularySources);
        try (var en = new PreviewEnglishAnalyzer(); var de = new GermanAnalyzer()) {
            for (var snapshot : snapshots) {
                for (var node : snapshot.nodes()) {
                    nodes.put(node.code(), node);
                    boolean hasEnglish = english.add(node.code(), node.nameEn(), node.descriptionEn(), en);
                    boolean hasGerman = german.add(node.code(), node.nameDe(), node.descriptionDe(), de);
                    var glossaryTerm = com.taxonomy.dto.CatalogueTerm.described(node.nameEn(), node.nameDe(), node.descriptionEn(), node.descriptionDe());
                    if (node.level() > 0 && glossaryTerm != null) glossary.put(node.code(), glossaryTerm);
                    if (!useSearchVocabulary) continue;
                    var contextual = CatalogueSearchContext.lookup(snapshot, node);
                    var base = CatalogueSearchVocabulary.base(snapshot, node.code(), node.uuid(), node.nameEn(), node.taxonomyRoot());
                    CatalogueSearchVocabulary.combined(base, contextual).ifPresent(entry -> {
                        if (node.level() > 0) glossary.put(node.code(), new com.taxonomy.dto.CatalogueTerm(node.nameEn(), node.nameDe(),
                                node.descriptionEn(), node.descriptionDe(), entry.english().aliases(), entry.german().aliases()));
                        scopeNotes.put(node.code(), entry.english().distinction());
                    });
                    base.ifPresent(entry -> {
                        english.addHints(node.code(), entry.english(), entry.references(), true, hasEnglish, en, false);
                        german.addHints(node.code(), entry.german(), entry.references(), false, hasGerman, de, false);
                    });
                    if (contextual != null) {
                        english.addHints(node.code(), contextual.english(), List.of(), true, hasEnglish || base.isPresent(), en, true);
                        german.addHints(node.code(), contextual.german(), List.of(), false, hasGerman || base.isPresent(), de, true);
                    }
                }
            }
        }
        guidance.includeReferences(scopeNotes);
        navigationOnly = navigationOnly(nodes);
        english.indexTopics(nodes);
        german.indexTopics(nodes);
    }

    /**
     * Scores express weighted query-term coverage, not model probabilities. A term in a description
     * contributes 65% of its title weight. A complete alias, usage cue or external reference cue
     * contributes 90%, 78% or 74%. Each query term awards at most its strongest field weight per
     * official host, including when several reference siblings hit. Rarer terms carry more weight, including unmatched terms
     * in the denominator. The better independently evaluated language wins. Path-only nodes have zero weight.
     * An explicit contextual phrase has priority over incidental overlaps without inflating its coverage.
     */
    public Result query(String text, Set<String> selectedRoots) {
        return query(text, selectedRoots, MATCHES_PER_ROOT, false);
    }

    public Result query(String text, Set<String> selectedRoots, int limitPerRoot, boolean substantiveOnly) {
        var terms = queryTerms(text);
        return project(lexicalScores(terms), selectedRoots, terms, limitPerRoot, substantiveOnly);
    }

    /**
     * Fuse full rankings before truncation: a deep exact term remains eligible even when the
     * embedding prefers another topic. Reciprocal rank scores are local retrieval signals,
     * never requirement assessments. Each root receives its own independent candidate budget.
     */
    public Result hybrid(String text, Set<String> selectedRoots, Map<String, Double> semanticScores,
                         int limitPerRoot, boolean substantiveOnly) {
        var terms = queryTerms(text);
        return hybrid(lexicalScores(terms), semanticScores, selectedRoots, terms, limitPerRoot, substantiveOnly);
    }

    private Result hybrid(Map<String, Double> lexical, Map<String, Double> semanticScores, Set<String> selectedRoots,
                          QueryTerms terms, int limitPerRoot, boolean substantiveOnly) {
        var fused = new HashMap<String, Double>();
        addRanks(grouped(lexical, selectedRoots, substantiveOnly, terms.context().excluded()), fused);
        var semantic = grouped(semanticScores, selectedRoots, substantiveOnly, terms.context().excluded());
        filterSemantic(semantic, fused.keySet());
        addRanks(semantic, fused);
        return project(fused, selectedRoots, terms, limitPerRoot, substantiveOnly);
    }

    /** Pin lexical evidence to the complete requirement. Passage turns can reorder these rows,
     * but a short sentence containing one incidental word cannot introduce a new diagram card. */
    final class LiveQuery {
        private final String wording;
        private final QueryTerms terms;
        private final Map<String, Double> qualifying = new HashMap<>();
        private final boolean exactCode;

        private LiveQuery(String text) {
            wording = text;
            terms = queryTerms(text);
            // A standalone identifier selects one retained node. A code inside prose is not evidence.
            String key = text == null ? "" : text.strip();
            var exact = nodes.get(key);
            if (exact == null && !key.contains(" ")) exact = nodes.get(key.toUpperCase(Locale.ROOT));
            exactCode = exact != null;
            if (exactCode) {
                qualifying.put(exact.code(), 100d);
                return;
            }
            english.score(terms.english(), qualifying, false, true, terms.context().supported());
            german.score(terms.german(), qualifying, true, true, terms.context().supported());
            mergeGuidance(terms, qualifying);
            qualifying.keySet().removeAll(terms.context().excluded());
        }

        boolean exactCode() { return exactCode; }

        Result whole(Set<String> roots, int limit, java.util.Optional<Map<String, Double>> semantic) {
            if (exactCode || semantic.isEmpty()) return project(qualifying, roots, terms, limit, true);
            Result result = hybrid(qualifying, semantic.get(), roots, terms, limit, true);
            if (!result.matches().isEmpty()) return result;

            // A long requirement can dilute a clear title cue below global word coverage.
            // Admit only an unambiguous semantic leader corroborated within one affirmative
            // clause. Keep the original one-channel score and the ordinary passage filter.
            var leaders = grouped(semantic.get(), roots, true, terms.context().excluded()).values().stream()
                    .flatMap(List::stream).sorted(RANK).limit(2).toList();
            if (leaders.isEmpty() || leaders.getFirst().score() < SEMANTIC_ONLY_FLOOR
                    || leaders.size() > 1 && leaders.getFirst().score() == leaders.getLast().score()) return result;
            Match leader = leaders.getFirst();
            var clauses = CatalogueSearchContext.reviewClauses(wording);
            if (clauses.size() < 2) return result;
            for (String clause : clauses) {
                var local = queryTerms(clause);
                if (local.context().excluded().contains(leader.code())) continue;
                if (!english.rareTitle(local.english(), leader.code()) && !german.rareTitle(local.german(), leader.code()))
                    continue;
                if (lexicalScores(local).getOrDefault(leader.code(), 0d) < LIVE_MIN_WORD_COVERAGE) continue;
                var scores = new HashMap<String, Double>();
                addRanks(Map.of(leader.root(), new ArrayList<>(List.of(leader))), scores);
                return project(scores, roots, terms, limit, true);
            }
            return result;
        }

        Result passage(String text, Set<String> roots, int limit) {
            var passageTerms = queryTerms(text);
            var scores = lexicalScores(passageTerms);
            scores.keySet().retainAll(qualifying.keySet());
            return project(scores, roots, passageTerms, limit, true);
        }
    }

    LiveQuery liveQuery(String text) {
        return new LiveQuery(text);
    }

    private Map<String, Double> lexicalScores(QueryTerms terms) {
        var scores = new HashMap<String, Double>();
        english.score(terms.english(), scores, false, false, terms.context().supported());
        german.score(terms.german(), scores, true, false, terms.context().supported());
        mergeGuidance(terms, scores);
        return scores;
    }

    /**
     * Reciprocal rank alone awards the best of a weak field 50 points, even at near-zero cosine.
     * A semantic-only proposal must be both close to the leading match and exceptional in the
     * positive similarities of this admitted scope. Never estimate a separate baseline per root:
     * unrelated roots would then each contribute their own winner. Small samples cannot support
     * a four-deviation test, so keep the absolute and relative floors for those.
     */
    private static void filterSemantic(Map<String, List<Match>> semantic, Set<String> corroborated) {
        double mean = 0;
        double squares = 0;
        double peak = 0;
        int count = 0;
        for (var group : semantic.values()) for (var match : group) {
            double value = match.score();
            peak = Math.max(peak, value);
            double delta = value - mean;
            mean += delta / ++count;
            squares += delta * (value - mean);
        }
        double floor = Math.max(SEMANTIC_ONLY_FLOOR, SEMANTIC_PEAK_FRACTION * peak);
        double exceptional = count < 32 ? 0 : mean + SEMANTIC_DEVIATIONS * Math.sqrt(squares / count);
        for (var group : semantic.values()) {
            group.removeIf(hit -> corroborated.contains(hit.code()) ? hit.score() < SEMANTIC_CORROBORATION
                    : hit.score() < floor || hit.score() <= exceptional);
        }
    }

    private static void addRanks(Map<String, List<Match>> groups, Map<String, Double> fused) {
        for (var group : groups.values()) {
            group.sort(RANK);
            for (int i = 0; i < group.size(); i++) {
                // A rank-one result in both channels is 100; a single channel contributes at most 50.
                double rankScore = 50.0 * (FUSION_RANK_CONSTANT + 1) / (FUSION_RANK_CONSTANT + i + 1);
                fused.merge(group.get(i).code(), rankScore, Double::sum);
            }
        }
    }

    Result project(Map<String, Double> scores, Set<String> selectedRoots, String text) {
        var terms = queryTerms(text);
        var semantic = grouped(scores, selectedRoots, false, terms.context().excluded());
        filterSemantic(semantic, Set.of());
        return project(semantic, terms, MATCHES_PER_ROOT);
    }

    private Map<String, List<Match>> grouped(Map<String, Double> scores, Set<String> selectedRoots, boolean substantiveOnly,
                                             Set<String> excluded) {
        if (!roots.containsAll(selectedRoots)) throw new IllegalArgumentException("Unknown preview taxonomy root");
        Map<String, List<Match>> byRoot = new TreeMap<>();
        scores.forEach((code, score) -> {
            var node = nodes.get(code);
            if (node != null && score != null && Double.isFinite(score) && score > 0 && !excluded.contains(code)
                    && (!substantiveOnly || !navigationOnly.contains(code))
                    && (selectedRoots.isEmpty() || selectedRoots.contains(node.taxonomyRoot()))) {
                byRoot.computeIfAbsent(node.taxonomyRoot(), ignored -> new ArrayList<>()).add(match(node, score));
            }
        });
        return byRoot;
    }

    private Result project(Map<String, Double> scores, Set<String> selectedRoots, QueryTerms terms,
                           int limitPerRoot, boolean substantiveOnly) {
        if (limitPerRoot < 1 || limitPerRoot > MAX_CANDIDATES_PER_ROOT)
            throw new IllegalArgumentException("Candidate limit must be between 1 and " + MAX_CANDIDATES_PER_ROOT);
        return project(grouped(scores, selectedRoots, substantiveOnly, terms.context().excluded()), terms, limitPerRoot);
    }

    private Result project(Map<String, List<Match>> byRoot, QueryTerms terms, int limitPerRoot) {
        var rank = terms.context().supported().isEmpty() ? RANK : Comparator.comparing(
                (Match match) -> !terms.context().supported().contains(match.code())).thenComparing(RANK);
        var matches = byRoot.values().stream().flatMap(group -> group.stream().sorted(rank).limit(limitPerRoot))
                .sorted(rank).toList();
        var matched = matches.stream().map(Match::code).collect(Collectors.toSet());
        Set<String> ancestors = new HashSet<>();
        for (var hit : matches) {
            String parent = hit.parentCode();
            while (parent != null && ancestors.add(parent)) parent = nodes.get(parent).parentCode();
        }
        ancestors.removeAll(matched);
        var path = ancestors.stream().map(nodes::get).sorted(Comparator.comparingInt(RootCatalogueSnapshot.Node::level)
                .thenComparing(RootCatalogueSnapshot.Node::code)).map(node -> match(node, 0)).toList();
        return new Result(matches, path, associations(matches, matched, terms));
    }

    private List<Association> associations(List<Match> hits, Set<String> matched, QueryTerms terms) {
        Map<Pair, Set<String>> pairs = new HashMap<>();
        for (var hit : hits) {
            english.collect(hit, matched, terms.english(), nodes, pairs);
            german.collect(hit, matched, terms.german(), nodes, pairs);
        }
        // Prefer more shared terms, then the weaker endpoint's own requirement fit, then stable IDs.
        Map<String, Double> score = hits.stream().collect(Collectors.toMap(Match::code, Match::score));
        return pairs.entrySet().stream()
                .map(entry -> new Association(entry.getKey().first(), entry.getKey().second(), List.copyOf(entry.getValue())))
                .sorted(Comparator.<Association>comparingInt(pair -> pair.sharedTerms().size()).reversed()
                        .thenComparing(Comparator.comparingDouble((Association pair) ->
                                Math.min(score.get(pair.sourceCode()), score.get(pair.targetCode()))).reversed())
                        .thenComparing(Association::sourceCode).thenComparing(Association::targetCode))
                .limit(MAX_ASSOCIATIONS).toList();
    }

    private record Pair(String first, String second) {}
    private record Topic(String stem, Map<String, String> titleForms) {}
    /** Dictionary-based English stemming preserves distinctions such as "emergency" versus "emergent". */
    private static final class PreviewEnglishAnalyzer extends Analyzer {
        @Override
        protected TokenStreamComponents createComponents(String field) {
            var source = new StandardTokenizer();
            var words = new LowerCaseFilter(new EnglishPossessiveFilter(source));
            return new TokenStreamComponents(source, new KStemFilter(new StopFilter(words, EnglishAnalyzer.getDefaultStopSet())));
        }
    }

    private record QueryTerms(Set<String> english, Set<String> german, CatalogueSearchContext.Evidence context,
                              Map<String, Double> guidance) {}

    // Keep these out of the evidence and IDF indexes. Overlapping aliases never stack.
    private static void mergeGuidance(QueryTerms terms, Map<String, Double> scores) {
        terms.guidance().forEach((code, score) -> scores.merge(code, score, Math::max));
    }

    private QueryTerms queryTerms(String text) {
        try (var en = new PreviewEnglishAnalyzer(); var de = new GermanAnalyzer()) {
            return new QueryTerms(LanguageIndex.terms(en, text).keySet(), LanguageIndex.terms(de, text).keySet(),
                    context.match(text), guidance.matches(text));
        }
    }

    // Assess wrapper identity once on the entire admitted hierarchy, before per-root top-k filtering.
    static Set<String> navigationOnly(Map<String, RootCatalogueSnapshot.Node> recorded) {
        var tree = new HashMap<String, TaxonomyNodeDto>();
        for (var node : recorded.values()) {
            var dto = new TaxonomyNodeDto();
            dto.setCode(node.code());
            dto.setParentCode(node.parentCode());
            dto.setTaxonomyRoot(node.taxonomyRoot());
            dto.setLevel(node.level());
            dto.setAnalysisRole(node.analysisRole());
            tree.put(node.code(), dto);
        }
        for (var node : tree.values()) {
            var parent = tree.get(node.getParentCode());
            if (parent != null) parent.getChildren().add(node);
        }
        return tree.values().stream().filter(node -> node.architectureNavigationOnly(tree.get(node.getParentCode())))
                .map(TaxonomyNodeDto::getCode).collect(Collectors.toUnmodifiableSet());
    }

    private Match match(RootCatalogueSnapshot.Node node, double score) {
        return new Match(node.code(), node.taxonomyRoot(), node.parentCode(), node.nameEn(), node.nameDe(), score,
                node.analysisRole(), !navigationOnly.contains(node.code()), node.sortOrder());
    }

    private static final class LanguageIndex {
        private enum CueKind {
            ALIAS(0.90), USAGE(0.78), REFERENCE(0.74);

            final double weight;
            CueKind(double weight) { this.weight = weight; }
        }

        private record Cue(String target, Set<String> terms, CueKind kind, boolean contextual) {}
        private final Map<String, List<Cue>> cuesByTerm = new HashMap<>();
        private final Map<String, Set<String>> additionalDocuments = new HashMap<>();

        private final Map<String, Map<String, Boolean>> postings = new HashMap<>();
        private final Map<String, Map<String, String>> titleForms = new HashMap<>();
        private final Map<String, List<Topic>> topics = new HashMap<>();
        private final Map<String, Integer> titleSizes = new HashMap<>();
        private int documents;

        boolean add(String code, String name, String description, Analyzer analyzer) {
            var title = terms(analyzer, name);
            var body = terms(analyzer, description);
            if (title.isEmpty() && body.isEmpty()) return false;
            documents++;
            if (!title.isEmpty()) titleSizes.put(code, title.size());
            for (String term : body.keySet()) postings.computeIfAbsent(term, key -> new HashMap<>()).put(code, false);
            title.forEach((term, form) -> {
                postings.computeIfAbsent(term, key -> new HashMap<>()).put(code, true);
                titleForms.computeIfAbsent(term, ignored -> new HashMap<>()).put(code, form);
            });
            return true;
        }

        void addHints(String code, CatalogueSearchVocabulary.Fields fields, List<CatalogueSearchVocabulary.Reference> references,
                      boolean isEnglish, boolean hasDocument, Analyzer analyzer, boolean contextual) {
            if (!hasDocument) documents++;
            for (String alias : fields.aliases()) addCue(code, alias, CueKind.ALIAS, analyzer, contextual);
            for (String example : fields.usage()) addCue(code, example, CueKind.USAGE, analyzer, contextual);
            for (var ref : references) {
                var phrases = isEnglish ? ref.english() : ref.german();
                for (String phrase : phrases) addCue(code, phrase, CueKind.REFERENCE, analyzer, contextual);
            }
        }

        private void addCue(String code, String phrase, CueKind kind, Analyzer analyzer, boolean contextual) {
            var tokens = Set.copyOf(terms(analyzer, phrase).keySet());
            if (tokens.isEmpty()) return;
            var cue = new Cue(code, tokens, kind, contextual);
            for (String token : tokens) {
                cuesByTerm.computeIfAbsent(token, ignored -> new ArrayList<>()).add(cue);
                if (!postings.getOrDefault(token, Map.of()).containsKey(code))
                    additionalDocuments.computeIfAbsent(token, ignored -> new HashSet<>()).add(code);
            }
        }

        /** Store cross-root topic groups once; common headings would produce uninformative dense networks. */
        void indexTopics(Map<String, RootCatalogueSnapshot.Node> nodes) {
            // Never expand a title shared by more than 24 nodes; use a stricter relative cap for small catalogues.
            int maxMembers = Math.min(24, Math.max(2, documents / 10));
            titleForms.forEach((stem, forms) -> {
                if (forms.size() < 2 || forms.size() > maxMembers) return;
                if (forms.keySet().stream().map(code -> nodes.get(code).taxonomyRoot()).distinct().limit(2).count() < 2) return;
                var topic = new Topic(stem, Map.copyOf(forms));
                for (String code : forms.keySet()) topics.computeIfAbsent(code, ignored -> new ArrayList<>()).add(topic);
            });
            titleForms.clear();
        }

        /** A previously unseen German compound is a weak hit only when both stems occur on one catalogue node. */
        private Set<String> compoundDocuments(String term, boolean completeTitle) {
            if (term.length() < 8 || term.length() > 48 || !term.chars().allMatch(Character::isLetter))
                return Set.of();
            var matches = new HashSet<String>();
            for (int cut = 4; cut <= term.length() - 4; cut++) {
                var left = postings.get(term.substring(0, cut));
                if (left == null) continue;
                intersectDocuments(left, postings.get(term.substring(cut)), matches, completeTitle);
                if (term.charAt(cut) == 's' && term.length() - cut > 4)
                    intersectDocuments(left, postings.get(term.substring(cut + 1)), matches, completeTitle);
            }
            return matches;
        }

        private void intersectDocuments(Map<String, Boolean> left, Map<String, Boolean> right, Set<String> matches,
                                        boolean completeTitle) {
            if (right == null) return;
            var smaller = left.size() <= right.size() ? left : right;
            var other = smaller == left ? right : left;
            for (var code : smaller.keySet()) {
                if (!other.containsKey(code)) continue;
                if (!completeTitle || left != right && left.get(code) && right.get(code) && titleSizes.get(code) == 2)
                    matches.add(code);
            }
        }

        private boolean uncommon(int frequency) {
            return frequency <= Math.max(1, documents / 200);
        }

        private boolean rareTitle(Set<String> terms, String code) {
            for (String term : terms) {
                var entries = postings.getOrDefault(term, Map.of());
                if (Boolean.TRUE.equals(entries.get(code))
                        && uncommon(entries.size() + additionalDocuments.getOrDefault(term, Set.of()).size())) return true;
            }
            return false;
        }

        /** The contextual phrases already underwent ordered matching and exclusion checks. */
        void corroborate(Set<String> terms, boolean germanCompounds, Set<String> supported) {
            var hits = new HashMap<String, Integer>();
            for (String term : terms) {
                var entries = postings.getOrDefault(term, Map.of());
                if (germanCompounds && entries.isEmpty() && !cuesByTerm.containsKey(term))
                    supported.addAll(compoundDocuments(term, true));
                boolean rare = uncommon(entries.size() + additionalDocuments.getOrDefault(term, Set.of()).size());
                entries.forEach((code, title) -> {
                    if (title && (rare || titleSizes.get(code) > 1)
                            && hits.merge(code, 1, Integer::sum).equals(titleSizes.get(code))) supported.add(code);
                });
                for (var cue : cuesByTerm.getOrDefault(term, List.of())) {
                    if (!cue.contextual() && cue.kind() != CueKind.REFERENCE && terms.containsAll(cue.terms())
                            && (cue.terms().size() >= 2 || rare && cue.kind() == CueKind.ALIAS)) supported.add(cue.target());
                }
            }
        }

        void score(Set<String> terms, Map<String, Double> scores, boolean germanCompounds, boolean live,
                   Set<String> contextualHits) {
            if (documents == 0) return;
            Map<String, Double> numerator = new HashMap<>();
            var titleHits = new HashMap<String, Integer>();
            var supported = new HashSet<String>();
            double denominator = 0;
            for (String term : terms) {
                var entries = postings.getOrDefault(term, Map.of());
                var compounds = germanCompounds && entries.isEmpty() && !cuesByTerm.containsKey(term)
                        ? compoundDocuments(term, false) : Set.<String>of();
                int frequency = entries.size() + additionalDocuments.getOrDefault(term, Set.of()).size() + compounds.size();
                double weight = 1 + Math.log((documents + 1.0) / (frequency + 1.0));
                denominator += weight;
                entries.forEach((code, title) -> numerator.merge(code, title ? weight : 0.65 * weight, Double::sum));
                if (live) entries.forEach((code, title) -> {
                    if (title) titleHits.merge(code, 1, Integer::sum);
                });
                // Both component terms together weigh less than a literal description hit (0.65).
                for (String code : compounds) numerator.merge(code, 0.55 * weight, Double::sum);
                var cues = cuesByTerm.get(term);
                if (cues == null) continue;
                var strongest = new HashMap<String, Double>();
                for (var cue : cues) {
                    if (cue.contextual() && !contextualHits.contains(cue.target())) continue;
                    if (terms.containsAll(cue.terms())) {
                        strongest.merge(cue.target(), cue.kind().weight, Math::max);
                        // A complete phrase or an uncommon explicit alias remains meaningful in
                        // a long requirement. Ordinary description words do not get this exemption.
                        if (live && (cue.terms().size() >= 2 || cue.kind() == CueKind.ALIAS
                                && uncommon(frequency))) supported.add(cue.target());
                    }
                }
                strongest.forEach((code, strength) -> {
                    // Replace the contribution already awarded for this host/term; aliases and siblings never stack.
                    Boolean title = entries.get(code);
                    double previous = title == null ? 0 : title ? 1 : 0.65;
                    if (strength > previous) numerator.merge(code, (strength - previous) * weight, Double::sum);
                });
            }
            double total = denominator;
            numerator.forEach((code, value) -> {
                double coverage = Math.min(100, 100 * value / total);
                int titleMatches = titleHits.getOrDefault(code, 0);
                // A compact direct search, a complete title or curated phrase, and a substantive
                // share of the requirement are independent ways to ground a lexical preview card.
                if (!live || terms.size() == 1 || supported.contains(code) || contextualHits.contains(code)
                        || titleMatches > 0 && titleMatches == titleSizes.getOrDefault(code, 0)
                        || coverage >= LIVE_MIN_WORD_COVERAGE) {
                    scores.merge(code, coverage, Math::max);
                }
            });
        }

        void collect(Match hit, Set<String> matched, Set<String> queryTerms, Map<String, RootCatalogueSnapshot.Node> nodes,
                     Map<Pair, Set<String>> pairs) {
            for (var topic : topics.getOrDefault(hit.code(), List.of())) {
                // Two on-topic endpoints can share a different, incidental subject. Require text evidence for the link itself.
                if (!queryTerms.contains(topic.stem())) continue;
                for (String peer : topic.titleForms().keySet()) {
                    if (hit.code().compareTo(peer) >= 0 || !matched.contains(peer)
                            || hit.root().equals(nodes.get(peer).taxonomyRoot())) continue;
                    String evidence = shorterForm(topic.titleForms().get(hit.code()), topic.titleForms().get(peer));
                    pairs.computeIfAbsent(new Pair(hit.code(), peer), ignored -> new TreeSet<>()).add(evidence);
                }
            }
        }

        private static String shorterForm(String a, String b) {
            if (a.length() != b.length()) return a.length() < b.length() ? a : b;
            return a.compareTo(b) < 0 ? a : b;
        }

        private static Map<String, String> terms(Analyzer analyzer, String text) {
            if (text == null || text.isBlank()) return Map.of();
            Map<String, String> terms = new LinkedHashMap<>();
            try (var stream = analyzer.tokenStream("text", text)) {
                var term = stream.addAttribute(CharTermAttribute.class);
                var offsets = stream.addAttribute(OffsetAttribute.class);
                stream.reset();
                while (stream.incrementToken()) {
                    var form = text.substring(offsets.startOffset(), offsets.endOffset()).toLowerCase(Locale.ROOT);
                    terms.putIfAbsent(term.toString(), form);
                }
                stream.end();
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
            return terms;
        }
    }
}
