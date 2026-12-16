package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.DeferredDesignChoice;
import com.taxonomy.dto.CatalogueAnalysisPreview.Association;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.CatalogueAnalysisPreview.Ranking;
import com.taxonomy.dto.CatalogueAnalysisPreview.Relationship;
import com.taxonomy.relations.service.AdmittedRelationRules;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reopens the retained archive for every caller. Passage search results are private to the admitted requirement and immutable index. */
@Service
public class RetainedCataloguePreview {
    public static final int PREVIEW_PER_ROOT = 12;
    private final CatalogueSnapshotService catalogues;
    private final SemanticCataloguePreview semantic;
    private record IndexIdentity(CatalogueSourceJournal.Snapshot provenance, CatalogueDefinition.Spec definition) {}
    private record PassageKey(CatalogueSourceIdentity source, String actor, long project, long requirement,
                              Long semanticRevision, Set<String> roots, int limit, Object rankingIdentity, String text) {}
    private static final class IndexedCatalogue {
        private final CataloguePreviewIndex index;
        private final Map<String, RootCatalogueSnapshot.Node> pinnedFragmentNodes;
        private final LinkedHashMap<PassageKey, Ranking> passages = new LinkedHashMap<>(16, 0.75f, true);

        private IndexedCatalogue(List<RootCatalogueSnapshot> roots) {
            index = new CataloguePreviewIndex(roots);
            pinnedFragmentNodes = ArchitectureFragmentLibrary.pinnedNodes(roots);
        }

        synchronized Ranking lookup(PassageKey key) { return passages.get(key); }

        synchronized void remember(PassageKey key, Ranking ranking) {
            // Limit both a single projection and the number held. Texts live only in this process.
            if (ranking.nodes().size() > 512) return;
            passages.put(key, ranking);
            if (passages.size() > 64) passages.pollFirstEntry();
        }
    }

    private final LinkedHashMap<IndexIdentity, IndexedCatalogue> indexes =
            new LinkedHashMap<>(4, 0.75f, true);

    public RetainedCataloguePreview(CatalogueSnapshotService catalogues, SemanticCataloguePreview semantic) {
        this.catalogues = catalogues;
        this.semantic = semantic;
    }

    public Selection open(CatalogueSourceIdentity source, String revision) {
        // A warm index must still pass the archive's availability and integrity checks.
        var roots = catalogues.captureRevision(source, revision, Set.of());
        if (roots.isEmpty() || !revision.equals(roots.getFirst().catalogueProvenance().id())) {
            throw new IllegalStateException("The retained catalogue does not match the selected revision");
        }
        return new Selection(index(roots), roots);
    }

    private synchronized IndexedCatalogue index(List<RootCatalogueSnapshot> roots) {
        var generation = new IndexIdentity(roots.getFirst().catalogueProvenance(), roots.getFirst().catalogueDefinition());
        var result = indexes.get(generation);
        if (result == null) {
            result = new IndexedCatalogue(roots);
            if (indexes.size() == 2) indexes.pollFirstEntry();
            indexes.put(generation, result);
        }
        return result;
    }

    /** Strict commissions admit only the catalogue's ordinary native candidate and relation paths. */
    public static boolean permitsArchitectureFragments(AnalysisModelBinding model) {
        return !AdmittedRelationRules.requiresAdmbwRelationDirections(model);
    }

    public final class Selection {
        private final CataloguePreviewIndex index;
        private final List<RootCatalogueSnapshot> snapshot;

        private final IndexedCatalogue catalogue;
        private final FragmentEvidence fragments;

        private record FragmentEvidence(List<ArchitectureFragmentLibrary.Lead> leads, AnalysisModelBinding model,
                                        CatalogueDefinition definition) { }

        private Selection(IndexedCatalogue catalogue, List<RootCatalogueSnapshot> snapshot) {
            this(catalogue, snapshot, null);
        }

        private Selection(IndexedCatalogue catalogue, List<RootCatalogueSnapshot> snapshot, FragmentEvidence fragments) {
            this.catalogue = catalogue;
            this.index = catalogue.index;
            this.snapshot = List.copyOf(snapshot);
            this.fragments = fragments;
        }

        /** One requirement-local evidence scan serves both candidate ranking and its final, scoped explanation. */
        public Selection prepareFragments(String original, AnalysisModelBinding model) {
            var declared = snapshot.getFirst().catalogueDefinition();
            var definition = declared == null ? CatalogueDefinition.standard() : declared.definition();
            return new Selection(catalogue, snapshot, new FragmentEvidence(
                    ArchitectureFragmentLibrary.recognize(original), model, definition));
        }

        public Ranking augmentForFragments(Ranking ranking, Set<String> roots, int limitPerRoot) {
            if (fragments == null || fragments.leads().isEmpty() || !permitsArchitectureFragments(fragments.model())) return ranking;
            return ArchitectureFragmentLibrary.augment(architectureFragments(catalogue.pinnedFragmentNodes.keySet(), List.of()),
                    this, ranking, roots, limitPerRoot);
        }

        public List<ArchitectureFragmentMatch> architectureFragments(Set<String> admittedCodes, List<Relationship> recorded) {
            if (fragments == null) return List.of();
            return ArchitectureFragmentLibrary.bind(fragments.leads(), catalogue.pinnedFragmentNodes, admittedCodes, recorded,
                    fragments.model(), fragments.definition());
        }

        public Ranking augmentForFragments(String original, AnalysisModelBinding model, Ranking ranking,
                Set<String> roots, int limitPerRoot) {
            return prepareFragments(original, model).augmentForFragments(ranking, roots, limitPerRoot);
        }

        public List<ArchitectureFragmentMatch> architectureFragments(String original, AnalysisModelBinding model,
                Set<String> admittedCodes, List<Relationship> recorded) {
            return prepareFragments(original, model).architectureFragments(admittedCodes, recorded);
        }

        public com.taxonomy.dto.CatalogueElementOrigin catalogueOrigin(String code, String root, String edition) {
            var row = index.node(code);
            return row == null || row.level() <= 0 || !row.taxonomyRoot().equals(root) ? null :
                    com.taxonomy.dto.CatalogueElementOrigin.of(row.source(), row.reference(), edition);
        }

        public com.taxonomy.dto.CatalogueTerm catalogueTerm(String code, String root) {
            var row = index.node(code);
            return row == null || !row.taxonomyRoot().equals(root) ? null : index.term(code);
        }

        RootCatalogueSnapshot.Node node(String code) {
            return index.node(code);
        }

        boolean architectureCandidate(String code) {
            return index.architectureCandidate(code);
        }

        public List<RootCatalogueSnapshot> snapshots() {
            return snapshot;
        }

        /** English review notes for admitted candidates of this exact frozen publication. */
        public Map<String, String> scopeNotes(Set<String> admittedCodes) {
            return index.scopeNotes(admittedCodes);
        }

        /** Restrict this passage's review to candidates corroborated by the same frozen catalogue. */
        public List<String> sourceReviewCandidates(String passage, List<String> codes) {
            return index.sourceReviewCandidates(passage, codes);
        }

        public void prepare() {
            semantic.prepare(index, snapshot);
        }

        public Ranking query(String businessText, Set<String> roots) {
            return interactiveQueries(businessText, roots).apply(businessText);
        }

        /** Every lexical lane shares the evidence from the exact wording in the editor. */
        public java.util.function.Function<String, Ranking> interactiveQueries(String original, Set<String> roots) {
            String wording = DeferredDesignChoice.catalogueWording(original);
            var query = index.liveQuery(wording);
            return passage -> {
                if (original.equals(passage)) {
                    var scores = wording.isBlank() || query.exactCode() ? java.util.Optional.<Map<String, Double>>empty()
                            : semantic.scores(index, snapshot, wording);
                    return projection(query.whole(roots, PREVIEW_PER_ROOT, scores), scores.isPresent());
                }
                return projection(query.passage(DeferredDesignChoice.catalogueWording(passage),
                        roots, PREVIEW_PER_ROOT), false);
            };
        }

        /** Direct, all-depth review candidates. Wrappers cannot consume the per-root review budget. */
        public Ranking candidates(String businessText, Set<String> roots, int limitPerRoot) {
            return rank(businessText, roots, limitPerRoot, true);
        }

        /** Admission-only expansion, deliberately outside the cached direct retrieval and the live view. */
        public Ranking forReview(Ranking ranking, String text, Set<String> roots, int limitPerRoot) {
            return index.forReview(ranking, text, roots, limitPerRoot);
        }

        /** Additional interactive preview lanes reuse postings without a separate model embedding for each duty. */
        public Ranking lexicalCandidates(String text, Set<String> roots, int limitPerRoot) {
            return projection(index.query(DeferredDesignChoice.catalogueWording(text), roots, limitPerRoot, true), false);
        }

        /** Reuse only direct passage retrieval. The complete requirement and prepared relation work
         * belong to the new admission and are computed against the current authorized selection. */
        public Ranking passageCandidates(String text, Set<String> roots, int limitPerRoot, String actor,
                long projectId, long requirementId, Long semanticRevision) {
            Object identity = semantic.rankingIdentity(index);
            if (identity == null || actor == null || actor.isBlank() || text.length() > 4096)
                return candidates(text, roots, limitPerRoot);
            var key = new PassageKey(snapshot.getFirst().source(), actor, projectId, requirementId,
                    semanticRevision, Set.copyOf(roots), limitPerRoot, identity, text);
            var cached = catalogue.lookup(key);
            if (cached != null) return cached;
            var result = candidates(text, roots, limitPerRoot);
            boolean lexical = "CATALOGUE_LEXICAL".equals(result.method());
            if (lexical == (identity == SemanticCataloguePreview.LEXICAL_ONLY)
                    && semantic.rankingIdentity(index) == identity)
                catalogue.remember(key, result);
            return result;
        }

        private Ranking rank(String businessText, Set<String> roots, int limitPerRoot, boolean substantiveOnly) {
            String wording = DeferredDesignChoice.catalogueWording(businessText);
            if (wording.isBlank()) return projection(index.query(wording, roots, limitPerRoot, substantiveOnly), false);
            var semanticScores = semantic.scores(index, snapshot, wording);
            var result = semanticScores.map(scores -> index.hybrid(wording, roots, scores, limitPerRoot, substantiveOnly))
                    .orElseGet(() -> index.query(wording, roots, limitPerRoot, substantiveOnly));
            return projection(result, semanticScores.isPresent());
        }

        private static Ranking projection(CataloguePreviewIndex.Result result, boolean hybrid) {
            var nodes = new ArrayList<Node>();
            result.ancestors().forEach(match -> nodes.add(node(match, null)));
            result.matches().forEach(match -> nodes.add(node(match, match.score())));
            var associations = result.associations().stream()
                    .map(pair -> new Association(pair.sourceCode(), pair.targetCode(), pair.sharedTerms())).toList();
            return new Ranking(hybrid ? "CATALOGUE_HYBRID" : "CATALOGUE_LEXICAL",
                    List.copyOf(nodes), associations);
        }

        private static Node node(CataloguePreviewIndex.Match match, Double score) {
            return new Node(match.code(), match.parentCode(), match.root(), match.nameEn(), match.nameDe(), score,
                    match.analysisRole(), score != null && match.architectureCandidate(), match.sourceOrder());
        }
    }
}
