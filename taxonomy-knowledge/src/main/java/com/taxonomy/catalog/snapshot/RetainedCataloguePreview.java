package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.CatalogueAnalysisPreview.Association;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.CatalogueAnalysisPreview.Ranking;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/** Reopens the retained archive for every caller. Only derived, requirement-independent data are shared. */
@Service
public class RetainedCataloguePreview {
    public static final int PREVIEW_PER_ROOT = 12;
    private final CatalogueSnapshotService catalogues;
    private final SemanticCataloguePreview semantic;
    private record IndexIdentity(CatalogueSourceJournal.Snapshot provenance, CatalogueDefinition.Spec definition) {}
    private final LinkedHashMap<IndexIdentity, CataloguePreviewIndex> indexes =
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

    private synchronized CataloguePreviewIndex index(List<RootCatalogueSnapshot> roots) {
        var generation = new IndexIdentity(roots.getFirst().catalogueProvenance(), roots.getFirst().catalogueDefinition());
        var result = indexes.get(generation);
        if (result == null) {
            result = new CataloguePreviewIndex(roots);
            if (indexes.size() == 2) indexes.pollFirstEntry();
            indexes.put(generation, result);
        }
        return result;
    }

    public final class Selection {
        private final CataloguePreviewIndex index;
        private final List<RootCatalogueSnapshot> snapshot;

        private Selection(CataloguePreviewIndex index, List<RootCatalogueSnapshot> snapshot) {
            this.index = index;
            this.snapshot = List.copyOf(snapshot);
        }

        public List<RootCatalogueSnapshot> snapshots() {
            return snapshot;
        }

        public void prepare() {
            semantic.prepare(index, snapshot);
        }

        public Ranking query(String businessText, Set<String> roots) {
            return rank(businessText, roots, PREVIEW_PER_ROOT, true);
        }

        /** Direct, all-depth review candidates. Wrappers cannot consume the per-root review budget. */
        public Ranking candidates(String businessText, Set<String> roots, int limitPerRoot) {
            return rank(businessText, roots, limitPerRoot, true);
        }

        private Ranking rank(String businessText, Set<String> roots, int limitPerRoot, boolean substantiveOnly) {
            var semanticScores = semantic.scores(index, snapshot, businessText);
            var result = semanticScores.map(scores -> index.hybrid(businessText, roots, scores, limitPerRoot, substantiveOnly))
                    .orElseGet(() -> index.query(businessText, roots, limitPerRoot, substantiveOnly));
            var nodes = new ArrayList<Node>();
            result.ancestors().forEach(match -> nodes.add(node(match, null)));
            result.matches().forEach(match -> nodes.add(node(match, match.score())));
            var associations = result.associations().stream()
                    .map(pair -> new Association(pair.sourceCode(), pair.targetCode(), pair.sharedTerms())).toList();
            return new Ranking(semanticScores.isPresent() ? "CATALOGUE_HYBRID" : "CATALOGUE_LEXICAL",
                    List.copyOf(nodes), associations);
        }

        private static Node node(CataloguePreviewIndex.Match match, Double score) {
            return new Node(match.code(), match.parentCode(), match.root(), match.nameEn(), match.nameDe(), score,
                    match.analysisRole(), score != null && match.architectureCandidate(), match.sourceOrder());
        }
    }
}
