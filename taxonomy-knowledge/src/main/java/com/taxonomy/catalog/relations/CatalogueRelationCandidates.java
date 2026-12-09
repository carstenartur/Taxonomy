package com.taxonomy.catalog.relations;

import com.taxonomy.catalog.service.EmbeddingRuntimeInformation.State;
import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot.Node;
import com.taxonomy.dsl.model.CatalogueDefinition;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.document.*;
import org.apache.lucene.index.*;
import org.apache.lucene.search.*;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.util.BytesRef;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.util.*;

/** Ephemeral search index of retained text only. Search ranks candidate pairs; it produces no relationship assertion. */
@Component
public class CatalogueRelationCandidates {
    static final String VERSION = "retained-bilingual-bm25-knn-v1";
    static final int MAX_PER_SOURCE = 12;
    private final LocalEmbeddingService embeddings;

    public CatalogueRelationCandidates() { this(null); }
    @Autowired public CatalogueRelationCandidates(LocalEmbeddingService embeddings) { this.embeddings = embeddings; }

    public record Pair(String sourceCode, String targetCode, List<String> allowedTypes, String fingerprint) {
        public Pair { allowedTypes = List.copyOf(allowedTypes); }
    }

    String retrievalIdentity() {
        if (embeddings != null) {
            var runtime = embeddings.runtimeInformation();
            if (runtime.state() == State.READY) return runtime.loadedArtifact().inferenceIdentity();
        }
        return "lexical";
    }

    public List<Pair> select(List<RootCatalogueSnapshot> snapshots, Set<String> sourceRoots, int perSource) {
        return select(snapshots, sourceRoots, perSource, retrievalIdentity());
    }

    List<Pair> select(List<RootCatalogueSnapshot> snapshots, Set<String> sourceRoots, int perSource, String retrieval) {
        var catalogue = RelationCatalogue.of(snapshots);
        if (perSource < 1 || perSource > MAX_PER_SOURCE || !catalogue.definition().rootCodes().containsAll(sourceRoots))
            throw new IllegalArgumentException("Invalid source roots or candidate limit");
        var records = retainedEntries(snapshots);
        var domains = domains(catalogue.definition());
        if (perSource == BundledCandidateRanks.PER_SOURCE && "lexical".equals(retrieval)) {
            var workbook = snapshots.getFirst().catalogueProvenance().workbook().sha256();
            var table = BundledCandidateRanks.read(workbook, catalogue.definitionFingerprint(), records, domains);
            if (table.isPresent()) {
                var selected = new ArrayList<Pair>();
                for (var source : records.values()) {
                    String root = source.node.taxonomyRoot();
                    if (!sourceRoots.isEmpty() && !sourceRoots.contains(root)) continue;
                    for (String code : table.get().getOrDefault(source.node.code(), List.of())) {
                        var target = records.get(code);
                        selected.add(pair(catalogue, source, target, domains.get(root).get(target.node.taxonomyRoot())));
                    }
                }
                return List.copyOf(selected);
            }
        }
        return rank(catalogue, records, domains, sourceRoots, perSource, retrieval);
    }

    private static Map<String, Entry> retainedEntries(List<RootCatalogueSnapshot> snapshots) {
        var nodes = RelationCatalogue.nodes(snapshots);
        var records = new LinkedHashMap<String,Entry>();
        // Keep deterministic insertion order for tied Lucene hits. Virtual roots have no retained UUID.
        for (var node : nodes.values()) {
            if (node.parentCode() == null || node.uuid() == null || node.uuid().isBlank()) continue;
            var lineage = new ArrayList<List<String>>();
            for (String code = node.parentCode(); code != null; ) {
                var parent = nodes.get(code);
                code = parent.parentCode();
                lineage.add(Arrays.asList(parent.code(), parent.uuid(), parent.nameEn(), parent.nameDe(),
                        parent.descriptionEn(), parent.descriptionDe()));
            }
            var context = new StringJoiner(" ");
            lineage.forEach(ancestor -> {
                if (ancestor.get(2) != null) context.add(ancestor.get(2));
                if (ancestor.get(3) != null) context.add(ancestor.get(3));
            });
            // Exclude row ids and operation-specific projections from reusable endpoint identity.
            var endpoint = RelationCatalogue.hash(node.code(), node.uuid(), node.taxonomyRoot(), node.nameEn(), node.nameDe(),
                    node.descriptionEn(), node.descriptionDe(), node.dataset(), node.externalId(), node.source(), node.reference(),
                    node.state(), node.level(), node.metadata(), node.parentPatch(), lineage);
            records.put(node.code(), new Entry(node, text(node.nameEn(), node.nameDe(), node.descriptionEn(), node.descriptionDe()),
                    context.toString(), endpoint));
        }
        return records;
    }

    /** Independent release and audit path. Always computes Lucene ranks from the full retained catalogue. */
    List<Pair> computeLexicalPlan(List<RootCatalogueSnapshot> snapshots) {
        var catalogue = RelationCatalogue.of(snapshots);
        return rank(catalogue, retainedEntries(snapshots), domains(catalogue.definition()),
                Set.of(), BundledCandidateRanks.PER_SOURCE, "lexical");
    }

    static String lexicalInputDigest(List<RootCatalogueSnapshot> snapshots) {
        return BundledCandidateRanks.inputDigest(RelationCatalogue.of(snapshots).definitionFingerprint(), retainedEntries(snapshots));
    }

    private List<Pair> rank(RelationCatalogue catalogue, Map<String, Entry> records,
                            Map<String, Map<String, List<String>>> domains, Set<String> sourceRoots,
                            int perSource, String retrieval) {
        try (var directory = new ByteBuffersDirectory(); var analyzer = new StandardAnalyzer()) {
            boolean semantic = !"lexical".equals(retrieval);
            var vectors = new HashMap<String,float[]>();
            try (var writer = new IndexWriter(directory, new IndexWriterConfig(analyzer))) {
                for (var entry : records.values()) {
                    var doc = new Document();
                    doc.add(new StringField("code", entry.node.code(), Field.Store.YES));
                    doc.add(new StringField("root", entry.node.taxonomyRoot(), Field.Store.NO));
                    doc.add(new TextField("content", entry.content, Field.Store.NO));
                    doc.add(new TextField("hierarchy", entry.context, Field.Store.NO));
                    if (semantic) {
                        var vector = embeddings.embedDocument(entry.content);
                        vectors.put(entry.node.code(), vector);
                        doc.add(new KnnFloatVectorField("vector", vector, VectorSimilarityFunction.COSINE));
                    }
                    writer.addDocument(doc);
                }
            }
            var result = new ArrayList<Pair>();
            try (var reader = DirectoryReader.open(directory)) {
                var searcher = new IndexSearcher(reader);
                for (var source : records.values()) {
                    String root = source.node.taxonomyRoot();
                    if (!sourceRoots.isEmpty() && !sourceRoots.contains(root)) continue;
                    var admissible = domains.get(root);
                    if (admissible.isEmpty()) continue;
                    var filter = new BooleanQuery.Builder()
                            .add(new TermInSetQuery("root", admissible.keySet().stream().map(BytesRef::new).toList()), BooleanClause.Occur.FILTER)
                            .add(new TermQuery(new Term("code", source.node.code())), BooleanClause.Occur.MUST_NOT).build();
                    var lexical = new BooleanQuery.Builder();
                    addTerms(lexical, analyzer, source.content, "content", 1f);
                    addTerms(lexical, analyzer, source.context, "hierarchy", .15f);
                    var query = new BooleanQuery.Builder().add(filter, BooleanClause.Occur.FILTER)
                            .add(lexical.build(), BooleanClause.Occur.MUST).build();
                    var scores = new HashMap<String,Double>();
                    ranked(searcher, query, perSource * 2, scores);
                    if (semantic) ranked(searcher, new KnnFloatVectorQuery("vector", vectors.get(source.node.code()),
                            perSource * 2, filter), perSource * 2, scores);
                    scores.entrySet().stream().sorted(Map.Entry.<String,Double>comparingByValue().reversed()
                                    .thenComparing(Map.Entry.comparingByKey())).limit(perSource).forEach(hit -> {
                        var target = records.get(hit.getKey());
                        var types = admissible.get(target.node.taxonomyRoot());
                        result.add(pair(catalogue, source, target, types));
                    });
                }
            }
            if (semantic && !retrieval.equals(retrievalIdentity())) throw new IllegalStateException("Local retrieval model changed during preparation");
            return List.copyOf(result);
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot prepare candidate pairs from retained catalogue text", failure);
        }
    }

    private static Pair pair(RelationCatalogue catalogue, Entry source, Entry target, List<String> types) {
        return new Pair(source.node.code(), target.node.code(), types,
                RelationCatalogue.hash(catalogue.definitionFingerprint(), source.fingerprint, target.fingerprint, types));
    }

    record Entry(Node node, String content, String context, String fingerprint) {}

    private static Map<String,Map<String,List<String>>> domains(CatalogueDefinition definition) {
        var domains = new HashMap<String,Map<String,List<String>>>();
        for (String source : definition.rootCodes()) {
            var targets = new TreeMap<String,List<String>>();
            for (String target : definition.rootCodes()) {
                var types = definition.relationDomains().keySet().stream().filter(type -> !type.equals("RELATED_TO")
                        && definition.allows(source, type, target)).sorted().toList();
                if (!types.isEmpty()) targets.put(target, types);
            }
            domains.put(source, targets);
        }
        return domains;
    }

    private static String text(String... values) {
        var joined = new StringJoiner(" ");
        for (var value : values) if (value != null) joined.add(value);
        return joined.toString();
    }

    private static void addTerms(BooleanQuery.Builder query, StandardAnalyzer analyzer, String text, String field, float weight)
            throws IOException {
        var terms = new LinkedHashSet<String>();
        try (var tokens = analyzer.tokenStream(field, text)) {
            var attribute = tokens.addAttribute(CharTermAttribute.class);
            tokens.reset();
            while (tokens.incrementToken() && terms.size() < 192) {
                if (attribute.length() > 2) terms.add(attribute.toString());
            }
            tokens.end();
        }
        for (var term : terms) query.add(new BoostQuery(new TermQuery(new Term(field, term)), weight), BooleanClause.Occur.SHOULD);
    }

    private static void ranked(IndexSearcher searcher, Query query, int limit, Map<String,Double> scores) throws IOException {
        int rank = 0;
        var fields = searcher.storedFields();
        for (var hit : searcher.search(query, limit).scoreDocs) {
            String code = fields.document(hit.doc).get("code");
            scores.merge(code, 1.0 / (60 + (++rank)), Double::sum);
        }
    }
}
