package com.taxonomy.catalog.relations;

import com.taxonomy.catalog.relations.CatalogueRelationCandidates.Pair;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.PreparedRelationGraph.Evidence;
import com.taxonomy.dto.PreparedRelationGraph.Hypothesis;
import jakarta.persistence.*;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.function.ToIntFunction;

/** A claim admits one provider request. The database lock is released before the caller can issue it. */
@Service
public class CatalogueRelationPreparationStore {
    private static final int FORMAT_VERSION = 1;
    private static final int MAX_BATCH = 32;
    private static final int ASSESSMENT_QUERY_BATCH = 128;
    private static final long LEASE_MS = Duration.ofMinutes(15).toMillis();

    private final EntityManager em;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final CatalogueRelationCandidates candidates;

    public CatalogueRelationPreparationStore(EntityManagerFactory factory, PlatformTransactionManager transactions,
            ObjectMapper json, CatalogueRelationCandidates candidates) {
        this.em = SharedEntityManagerCreator.createSharedEntityManager(factory);
        this.tx = new TransactionTemplate(transactions);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.json = json;
        this.candidates = candidates;
    }

    public record Preparation(String id, String catalogueRevision, String definitionFingerprint, String providerId,
            String modelFingerprint, String policyFingerprint, Set<String> sourceRoots, int perSource, String status,
            int totalPairs, int completedPairs, int reusedPairs, int logicalRequests, String lastError,
            Map<String,Integer> outcomeCounts, Integer skippedPublishedPairs, Integer skippedInsufficientPairs) {
        public Preparation {
            sourceRoots = Set.copyOf(sourceRoots);
            outcomeCounts = Map.copyOf(outcomeCounts);
            skippedPublishedPairs = skippedPublishedPairs == null ? 0 : skippedPublishedPairs;
            skippedInsufficientPairs = skippedInsufficientPairs == null ? 0 : skippedInsufficientPairs;
        }

        Preparation update(String status, int completed, int reused, int requests, String error, Map<String,Integer> counts) {
            return new Preparation(id, catalogueRevision, definitionFingerprint, providerId, modelFingerprint, policyFingerprint,
                    sourceRoots, perSource, status, totalPairs, completed, reused, requests, error, counts, skippedPublishedPairs, skippedInsufficientPairs);
        }
    }

    public static final class ClaimLostException extends IllegalStateException {
        private ClaimLostException() { super("Preparation claim is no longer current"); }
    }

    public record ClaimedBatch(String token, List<Pair> pairs) {
        public ClaimedBatch { pairs = List.copyOf(pairs); }
    }

    public record Decision(String sourceCode, String targetCode, String outcome, String relationType,
            List<Evidence> evidence, List<String> conditions, String rationale) {
        public Decision {
            evidence = List.copyOf(evidence);
            conditions = List.copyOf(conditions);
        }
    }

    /** Deterministic identity deduplicates parallel create/resume. Candidate search occurs outside a transaction. */
    public Preparation create(List<RootCatalogueSnapshot> snapshots, Set<String> sourceRoots, int perSource,
            String providerId, String modelFingerprint, String policyFingerprint) {
        return create(snapshots, sourceRoots, perSource, providerId, modelFingerprint, policyFingerprint, false);
    }

    public Preparation create(List<RootCatalogueSnapshot> snapshots, Set<String> sourceRoots, int perSource,
            String providerId, String modelFingerprint, String policyFingerprint, boolean skipPublished) {
        return create(snapshots, sourceRoots, perSource, providerId, modelFingerprint, policyFingerprint, skipPublished, false);
    }

    public Preparation create(List<RootCatalogueSnapshot> snapshots, Set<String> sourceRoots, int perSource,
            String providerId, String modelFingerprint, String policyFingerprint, boolean skipPublished, boolean skipInsufficient) {
        var catalogue = RelationCatalogue.of(snapshots);
        if (snapshots.size() != catalogue.definition().rootCodes().size()) throw new IllegalArgumentException("Preparation requires all retained roots");
        for (String value : List.of(providerId, modelFingerprint, policyFingerprint))
            if (value.isBlank() || value.length() > 512) throw new IllegalArgumentException("Invalid provider configuration identity");
        var roots = new TreeSet<>(sourceRoots);
        if (roots.isEmpty()) roots.addAll(catalogue.definition().rootCodes());
        var retrieval = candidates.retrievalIdentity();
        String config = RelationCatalogue.hash(FORMAT_VERSION, providerId, modelFingerprint, policyFingerprint);
        var published = skipPublished || skipInsufficient ? BundledCatalogueRelations.read(snapshots) : Optional.<PreparedRelationGraph>empty();
        String planKey = RelationCatalogue.hash(config, catalogue.sourceFingerprint(), catalogue.definitionFingerprint(),
                CatalogueRelationCandidates.VERSION, retrieval, roots, perSource);
        var nodes = RelationCatalogue.nodes(snapshots);
        var review = skipInsufficient && published.isPresent() ? BundledCatalogueReview.read(nodes) : Optional.<BundledCatalogueReview>empty();
        String key = skipPublished && published.isPresent() ? RelationCatalogue.hash(planKey, published.get().preparationId()) : planKey;
        String id = uuid(review.isPresent() ? RelationCatalogue.hash(key, review.get().digest(), published.orElseThrow().preparationId()) : key);
        var found = existing(id);
        if (found.isPresent()) return found.get();
        var plan = candidates.select(snapshots, roots, perSource, retrieval);
        var alreadyPublished = new HashSet<DirectedPair>();
        if (skipPublished) published.ifPresent(graph -> graph.hypotheses().forEach(h -> alreadyPublished.add(new DirectedPair(h.sourceCode(), h.targetCode()))));
        var insufficient = review.map(BundledCatalogueReview::insufficient).orElse(Set.of());
        int skippedInsufficient = 0;
        var rows = new ArrayList<CataloguePairRecord>(plan.size());
        for (var pair : plan) {
            var direction = new DirectedPair(pair.sourceCode(), pair.targetCode());
            if (alreadyPublished.contains(direction)) continue;
            if (insufficient.contains(direction)) {
                skippedInsufficient++;
                continue;
            }
            var row = new CataloguePairRecord();
            row.id = uuid(id + ":" + rows.size());
            row.preparationId = id;
            row.position = rows.size();
            row.sourceCode = pair.sourceCode();
            row.targetCode = pair.targetCode();
            row.sourceUuid = nodes.get(row.sourceCode).uuid();
            row.targetUuid = nodes.get(row.targetCode).uuid();
            row.reuseKey = RelationCatalogue.hash(config, pair.fingerprint());
            row.pair = json.writeValueAsBytes(pair);
            rows.add(row);
        }
        var prep = new Preparation(id, catalogue.revision(), catalogue.definitionFingerprint(), providerId, modelFingerprint,
                policyFingerprint, roots, perSource, "READY", rows.size(), 0, 0, 0, null, Map.of(), plan.size() - rows.size() - skippedInsufficient, skippedInsufficient);
        try {
            return tx.execute(status -> {
                var record = new CataloguePreparationRecord();
                record.id = id;
                record.createdMs = System.currentTimeMillis();
                record.sourceKey = catalogue.sourceFingerprint();
                record.configKey = RelationCatalogue.hash(catalogue.definitionFingerprint(), config);
                record.progress = json.writeValueAsBytes(prep);
                em.persist(record);
                em.flush(); // Resolve competing creates before inserting any pair rows.
                var counts = new HashMap<String,Integer>();
                for (int start = 0; start < rows.size(); start += 256) {
                    var group = rows.subList(start, Math.min(rows.size(), start + 256));
                    var reuse = reusable(group);
                    for (var row : group) {
                        var old = reuse.get(row.reuseKey);
                        if (old != null) {
                            row.outcome = old.outcome;
                            row.decision = old.decision;
                            row.hypothesisId = old.hypothesisId;
                            counts.merge(row.outcome, 1, Integer::sum);
                        }
                        em.persist(row);
                    }
                }
                int reused = counts.values().stream().mapToInt(Integer::intValue).sum();
                return save(record, prep.update(reused == rows.size() ? "COMPLETE" : "READY", reused, reused, 0, null, counts));
            });
        } catch (RuntimeException race) {
            // A concurrent transaction may have created this exact immutable generation.
            return existing(id).orElseThrow(() -> race);
        }
    }

    private Map<String,CataloguePairRecord> reusable(List<CataloguePairRecord> group) {
        var existing = em.createQuery("""
                from CataloguePairRecord p where p.reuseKey in :keys and p.outcome is not null
                order by p.preparationId, p.position
                """, CataloguePairRecord.class).setParameter("keys", group.stream().map(row -> row.reuseKey).toList()).getResultList();
        var result = new HashMap<String,CataloguePairRecord>();
        for (var row : existing) result.putIfAbsent(row.reuseKey, row);
        return result;
    }

    public Preparation read(String id) { return existing(id).orElseThrow(() -> new NoSuchElementException("Unknown catalogue preparation")); }

    private Optional<Preparation> existing(String id) {
        return tx.execute(status -> Optional.ofNullable(em.find(CataloguePreparationRecord.class, id)).map(this::progress));
    }

    public Optional<Preparation> latest() {
        return tx.execute(status -> em.createQuery("from CataloguePreparationRecord order by createdMs desc,id desc",
                CataloguePreparationRecord.class).setMaxResults(1).getResultList().stream().findFirst().map(this::progress));
    }

    public Optional<ClaimedBatch> claim(String id, List<RootCatalogueSnapshot> snapshots, int batchSize) {
        return claim(id, snapshots, batchSize, List::size);
    }

    public Optional<ClaimedBatch> claim(String id, List<RootCatalogueSnapshot> snapshots, int batchSize,
            ToIntFunction<List<Pair>> selectPrefixSize) {
        if (batchSize < 1 || batchSize > MAX_BATCH) throw new IllegalArgumentException("Invalid preparation batch size");
        var catalogue = RelationCatalogue.of(snapshots);
        return tx.execute(status -> {
            var row = locked(id);
            var p = progress(row);
            requireSource(row, p, catalogue);
            if (p.completedPairs() == p.totalPairs() || row.leaseToken != null && row.leaseUntil > System.currentTimeMillis())
                return Optional.empty();
            var pending = pending(id, batchSize).stream().map(this::pair).toList();
            int count = selectPrefixSize.applyAsInt(pending);
            if (count == 0) throw new IllegalArgumentException("One catalogue pair exceeds the provider prompt budget");
            if (count < 0 || count > pending.size()) throw new IllegalArgumentException("Invalid selected preparation batch size");
            row.leaseToken = UUID.randomUUID().toString();
            row.leaseUntil = System.currentTimeMillis() + LEASE_MS;
            row.claimSize = count;
            save(row, p.update("RUNNING", p.completedPairs(), p.reusedPairs(), p.logicalRequests()+1, null, p.outcomeCounts()));
            return Optional.of(new ClaimedBatch(row.leaseToken, pending.subList(0, count)));
        });
    }

    public Preparation checkpoint(String id, String token, List<RootCatalogueSnapshot> snapshots, List<Decision> decisions) {
        if (token == null || decisions.isEmpty() || decisions.size() > MAX_BATCH) throw new IllegalArgumentException("Invalid checkpoint");
        var catalogue = RelationCatalogue.of(snapshots);
        var nodes = RelationCatalogue.nodes(snapshots);
        return tx.execute(status -> {
            var row = locked(id);
            var p = progress(row);
            requireSource(row, p, catalogue);
            var batch = token.equals(row.leaseToken) ? pending(id, row.claimSize) : completedByToken(id, token);
            if (batch.isEmpty()) throw new ClaimLostException();
            var byEndpoints = new HashMap<List<String>,Decision>();
            for (var decision : decisions) byEndpoints.put(List.of(decision.sourceCode(), decision.targetCode()), decision);
            if (batch.size() != decisions.size() || byEndpoints.size() != decisions.size())
                throw new IllegalArgumentException("One decision is required for each claimed pair");
            var counts = new HashMap<>(p.outcomeCounts());
            boolean replay = !token.equals(row.leaseToken);
            for (var result : batch) {
                var decision = byEndpoints.get(List.of(result.sourceCode, result.targetCode));
                if (decision == null) throw new IllegalArgumentException("Missing decision for a claimed pair");
                if (replay) {
                    if (!decision.equals(decision(result))) throw new IllegalStateException("Checkpoint already published with different decisions");
                } else {
                    CatalogueRelationValidator.validate(pair(result), nodes, decision);
                    result.decision = json.writeValueAsBytes(decision);
                    result.outcome = decision.outcome();
                    result.completedToken = token;
                    if ("SUPPORTED".equals(result.outcome)) result.hypothesisId = RelationCatalogue.hash(result.reuseKey, decision.relationType());
                    counts.merge(result.outcome, 1, Integer::sum);
                }
            }
            if (replay) return p;
            clearLease(row);
            int done = p.completedPairs() + batch.size();
            return save(row, p.update(done == p.totalPairs() ? "COMPLETE" : "READY", done, p.reusedPairs(), p.logicalRequests(), null, counts));
        });
    }

    public Preparation fail(String id, String token, String error) {
        return tx.execute(status -> {
            var row = locked(id);
            if (token == null || !token.equals(row.leaseToken)) throw new ClaimLostException();
            var p = progress(row);
            clearLease(row);
            var message = error == null ? "Preparation request failed" : error.substring(0, Math.min(error.length(), 1024));
            return save(row, p.update("FAILED", p.completedPairs(), p.reusedPairs(), p.logicalRequests(), message, p.outcomeCounts()));
        });
    }

    private static void clearLease(CataloguePreparationRecord row) {
        row.leaseToken = null;
        row.leaseUntil = 0;
        row.claimSize = 0;
    }

    private List<CataloguePairRecord> pending(String id, int max) {
        return em.createQuery("from CataloguePairRecord where preparationId=:id and outcome is null order by position",
                CataloguePairRecord.class).setParameter("id", id).setMaxResults(max).getResultList();
    }

    private List<CataloguePairRecord> completedByToken(String id, String token) {
        return em.createQuery("from CataloguePairRecord where preparationId=:id and completedToken=:token order by position",
                CataloguePairRecord.class).setParameter("id", id).setParameter("token", token).getResultList();
    }

    public List<Decision> outcomes(String id, String outcome, int offset, int limit) {
        if (offset < 0 || limit < 1 || limit > 256) throw new IllegalArgumentException("Invalid outcome page");
        return tx.execute(status -> em.createQuery("""
                from CataloguePairRecord where preparationId=:id and outcome=:outcome order by position
                """, CataloguePairRecord.class).setParameter("id", id).setParameter("outcome", outcome)
                .setFirstResult(offset).setMaxResults(limit).getResultList().stream().map(this::decision).toList());
    }

    public Optional<PreparedRelationGraph> readCurrent(List<RootCatalogueSnapshot> snapshots) { return graph(null, snapshots, null, null); }

    public Optional<PreparedRelationGraph> readCurrent(List<RootCatalogueSnapshot> snapshots, Set<String> incidentCodes) {
        if (incidentCodes.size() > 512) throw new IllegalArgumentException("Too many direct catalogue candidates");
        return graph(null, snapshots, Set.copyOf(incidentCodes), null);
    }

    public Optional<PreparedRelationGraph> readGraph(String id, List<RootCatalogueSnapshot> snapshots) {
        return graph(Objects.requireNonNull(id), snapshots, null, null);
    }

    public Optional<Hypothesis> find(String id, List<RootCatalogueSnapshot> snapshots, String hypothesisId) {
        Objects.requireNonNull(id);
        // A stale preview must not submit a packaged suggestion after a local assessment for that pair.
        return graph(BundledCatalogueRelations.owns(id) ? null : id, snapshots, null, Objects.requireNonNull(hypothesisId))
                .flatMap(graph -> graph.hypotheses().stream().filter(h -> id.equals(h.preparationId())).findFirst());
    }

    private Optional<PreparedRelationGraph> graph(String id, List<RootCatalogueSnapshot> snapshots, Set<String> incident, String hypothesisId) {
        var catalogue = RelationCatalogue.of(snapshots);
        if (id != null && BundledCatalogueRelations.owns(id)) return BundledCatalogueRelations.read(snapshots, incident, hypothesisId);
        Optional<PreparedRelationGraph> bundled = id == null ? BundledCatalogueRelations.read(snapshots, incident, hypothesisId) : Optional.empty();
        if (id == null && hypothesisId != null && bundled.isEmpty()) return Optional.empty();
        return tx.execute(status -> {
            var row = id == null ? em.createQuery("""
                    from CataloguePreparationRecord where sourceKey=:source order by createdMs desc,id desc
                    """, CataloguePreparationRecord.class).setParameter("source", catalogue.sourceFingerprint())
                    .setMaxResults(1).getResultList().stream().findFirst().orElse(null) : em.find(CataloguePreparationRecord.class, id);
            if (row == null) return bundled;
            var p = progress(row);
            if (!matches(row, p, catalogue)) return bundled;
            boolean complete = "COMPLETE".equals(p.status());
            if (id == null && complete) {
                // A completed narrow plan can share its graph with an earlier, unfinished broader plan.
                complete = em.createQuery("""
                        select r.id from CataloguePairRecord r join CataloguePreparationRecord g on g.id=r.preparationId
                        where g.sourceKey=:source and g.configKey=:config and r.outcome is null
                        """, String.class).setParameter("source", row.sourceKey).setParameter("config", row.configKey)
                        .setMaxResults(1).getResultList().isEmpty();
            }
            var seeds = bundled.map(PreparedRelationGraph::hypotheses).orElse(List.of());
            var hypotheses = hypotheses(row, p, id, incident, hypothesisId, seeds);
            return Optional.of(new PreparedRelationGraph(p.id(), p.catalogueRevision(), p.definitionFingerprint(),
                    p.modelFingerprint(), p.policyFingerprint(), complete, hypotheses));
        });
    }

    record DirectedPair(String source, String target) {}

    private List<Hypothesis> hypotheses(CataloguePreparationRecord row, Preparation p, String id, Set<String> incident,
            String hypothesisId, List<Hypothesis> seeds) {
        if (incident != null && incident.isEmpty()) return List.of();
        String selection = id == null ? "g.sourceKey=:source and g.configKey=:config" : "g.id=:id";
        String scope = incident != null ? " and (r.sourceCode in :codes or r.targetCode in :codes)"
                : hypothesisId != null ? " and r.hypothesisId=:hypothesis" : "";
        var query = em.createQuery("""
                select r from CataloguePairRecord r join CataloguePreparationRecord g on g.id=r.preparationId
                where r.outcome='SUPPORTED'
                """ + " and " + selection + scope
                + " order by g.createdMs desc, g.id desc, r.position", CataloguePairRecord.class);
        if (id == null) query.setParameter("source", row.sourceKey).setParameter("config", row.configKey);
        else query.setParameter("id", id);
        if (incident != null) query.setParameter("codes", incident);
        if (hypothesisId != null) query.setParameter("hypothesis", hypothesisId);
        var unique = new LinkedHashMap<String, Hypothesis>();
        for (var pair : query.getResultList()) {
            if (unique.containsKey(pair.hypothesisId)) continue;
            var decision = decision(pair);
            unique.put(pair.hypothesisId, new Hypothesis(pair.hypothesisId, pair.sourceCode, pair.sourceUuid, pair.targetCode,
                    pair.targetUuid, decision.relationType(), decision.evidence(), decision.conditions(), decision.rationale(),
                    pair.preparationId, p.catalogueRevision(), p.modelFingerprint(), p.policyFingerprint()));
        }
        var assessed = assessedSeeds(row, seeds);
        for (var seed : seeds) {
            if (!assessed.contains(new DirectedPair(seed.sourceCode(), seed.targetCode()))) unique.putIfAbsent(seed.id(), seed);
        }
        return List.copyOf(unique.values());
    }

    // Look up exact source/target tuples using existing indexes. Return only endpoint columns, even when
    // thousands of decisions carry evidence payloads. Batches also stay below database bind limits.
    private Set<DirectedPair> assessedSeeds(CataloguePreparationRecord row, List<Hypothesis> seeds) {
        var assessed = new HashSet<DirectedPair>();
        for (int start = 0; start < seeds.size(); start += ASSESSMENT_QUERY_BATCH) {
            var group = seeds.subList(start, Math.min(start + ASSESSMENT_QUERY_BATCH, seeds.size()));
            var targets = new LinkedHashMap<String, List<String>>();
            for (var edge : group) targets.computeIfAbsent(edge.sourceCode(), unused -> new ArrayList<>()).add(edge.targetCode());
            var terms = new StringJoiner(" or ");
            for (int i = 0; i < targets.size(); i++) terms.add("(r.sourceCode=:s" + i + " and r.targetCode in :t" + i + ")");
            var query = em.createQuery("""
                    select distinct r.sourceCode, r.targetCode from CataloguePairRecord r
                    join CataloguePreparationRecord g on g.id=r.preparationId
                    where g.sourceKey=:source and g.configKey=:config and r.outcome is not null and (
                    """ + terms + ")", Object[].class)
                    .setParameter("source", row.sourceKey).setParameter("config", row.configKey);
            int i = 0;
            for (var entry : targets.entrySet()) {
                query.setParameter("s" + i, entry.getKey()).setParameter("t" + i, entry.getValue());
                i++;
            }
            for (var result : query.getResultList()) assessed.add(new DirectedPair((String) result[0], (String) result[1]));
        }
        return assessed;
    }

    private CataloguePreparationRecord locked(String id) {
        // As in CatalogueSourceJournal, obtain physical row ownership before reading.
        // HSQL MVCC can return pre-wait contents from SELECT FOR UPDATE.
        int changed = em.createQuery("update CataloguePreparationRecord p set p.rowVersion=p.rowVersion+1 where p.id=:id")
                .setParameter("id", id).executeUpdate();
        if (changed == 0) throw new NoSuchElementException("Unknown catalogue preparation");
        var row = em.find(CataloguePreparationRecord.class, id);
        em.refresh(row);
        return row;
    }

    private static boolean matches(CataloguePreparationRecord row, Preparation p, RelationCatalogue catalogue) {
        return catalogue.sourceFingerprint().equals(row.sourceKey) && catalogue.definitionFingerprint().equals(p.definitionFingerprint())
                && catalogue.revision().equals(p.catalogueRevision());
    }

    private static void requireSource(CataloguePreparationRecord row, Preparation p, RelationCatalogue catalogue) {
        if (!matches(row, p, catalogue)) throw new IllegalStateException("Catalogue preparation source or definition has changed");
    }

    private Preparation save(CataloguePreparationRecord row, Preparation progress) {
        row.progress = json.writeValueAsBytes(progress);
        return progress;
    }

    private Preparation progress(CataloguePreparationRecord row) { return json.readValue(row.progress, Preparation.class); }
    private Pair pair(CataloguePairRecord row) { return json.readValue(row.pair, Pair.class); }
    private Decision decision(CataloguePairRecord row) { return json.readValue(row.decision, Decision.class); }
    private static String uuid(String key) { return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString(); }
}
