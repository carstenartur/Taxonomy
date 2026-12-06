package com.taxonomy.catalog.service;

import com.taxonomy.dto.TaxonomyNodeDto;
import com.taxonomy.dto.TaxonomyRelationDto;
import com.taxonomy.model.RelationType;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.model.TaxonomyRelation;
import com.taxonomy.catalog.repository.TaxonomyNodeRepository;
import com.taxonomy.catalog.repository.TaxonomyRelationRepository;
import com.taxonomy.catalog.definition.WorkbookCatalogueDefinition;
import com.taxonomy.catalog.definition.BundledCatalogue;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.catalog.snapshot.CatalogueRuntimePolicy;
import com.taxonomy.catalog.snapshot.FrozenCatalogueContext;
import com.taxonomy.catalog.provenance.CatalogueSourceBytes;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.SourceUse;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

// Eagerly initialized even when spring.main.lazy-initialization=true so that
// @PostConstruct (sync init) and @EventListener(ApplicationReadyEvent) (async init) both fire.
@Service
@Lazy(false)
public class TaxonomyService {

    private static final Logger log = LoggerFactory.getLogger(TaxonomyService.class);

    private static final int BATCH_SIZE = 50;
    private static final List<String> LEGACY_COLUMNS = List.of("page", "uuid", "title", "description", "parent",
            "dataset", "external id", "source", "reference", "order", "state", "level");

    public static final String ROOT_ASSESSMENT_CONTEXT_POLICY = "root-catalogue-context-v1";

    private final TaxonomyNodeRepository repository;
    private final TaxonomyRelationRepository relationRepository;
    private final AppInitializationStateService stateService;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ResourceLoader resourceLoader;

    @Autowired
    private CatalogueOverlayService catalogueOverlayService;

    @Autowired
    private CatalogueSourceJournal catalogueSourceJournal;

    @Autowired
    private CatalogueIndexInitializer searchIndexRebuilder;

    @Autowired
    private CatalogueRuntimePolicy catalogueRuntimePolicy = CatalogueRuntimePolicy.fullCatalogue();

    /** Exact catalogue resource used both for loading and report provenance. */
    @Value("${taxonomy.catalogue.resource:" + BundledCatalogue.BILINGUAL_RESOURCE + "}")
    private String catalogueResource;

    /** Whether to load taxonomy asynchronously after the server starts. */
    @Value("${taxonomy.init.async:false}")
    private boolean asyncInit;

    /**
     * Explicit maintenance switch for replacing an already persisted catalogue.
     * Normal restarts reuse the database and its Hibernate Search index.
     */
    @Value("${taxonomy.init.reload-existing:false}")
    private boolean reloadExisting;

    // ── Startup readiness tracking ────────────────────────────────────────────
    private final AtomicBoolean initialized  = new AtomicBoolean(false);
    private final AtomicBoolean initializing = new AtomicBoolean(false);
    private ProductSourceParents productSourceParents;

    public TaxonomyService(TaxonomyNodeRepository repository,
                           TaxonomyRelationRepository relationRepository,
                           AppInitializationStateService stateService) {
        this.repository = repository;
        this.relationRepository = relationRepository;
        this.stateService = stateService;
    }

    /** Returns {@code true} once the taxonomy has been fully loaded and indexed. */
    public boolean isInitialized() {
        return stateService.isReady();
    }

    /** Whether live catalogue reads are available on this runtime. */
    public boolean isLiveCatalogueReady() {
        return isInitialized() && !catalogueRuntimePolicy.workerOnly();
    }

    /** Digest of the workbook actually applied to the live catalogue, including across a configuration change. */
    @Transactional(readOnly = true)
    public Optional<String> appliedWorkbookSha256() {
        var generation = catalogueSourceJournal.current();
        return generation == null || generation.workbook().use() != Use.APPLIED
                ? Optional.empty() : Optional.of(generation.workbook().sha256());
    }

    public record ProvisionalProductMapping(String productCode, String productTitle, String sourceParentReference,
            String proposedParentCode, List<String> secondaryClassificationCodes, double confidence,
            String analysisRole, String state, String sourceState, String justification) { }

    public record ProvisionalProductQueue(String catalogueRevision, Use workbookUse, String workbookSha256,
            String overlaySha256, String mappingVersion, List<ProvisionalProductMapping> mappings) { }

    /** Reads review evidence from one applied catalogue generation. */
    @Transactional(readOnly = true)
    public ProvisionalProductQueue provisionalInformationProducts(String filter) throws IOException {
        catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        var generation = catalogueSourceJournal.current();
        var overlay = catalogueOverlayService.getOverlayMetadata();
        Use expectedOverlayUse = overlay.enabled() ? Use.APPLIED : Use.NOT_USED;
        if (generation == null || generation.overlay().use() != expectedOverlayUse
                || !Objects.equals(generation.overlay().sha256(), overlay.sha256())) {
            throw new IllegalStateException("Applied catalogue overlay is unavailable");
        }
        var workbook = generation.workbook();
        List<ProvisionalProductMapping> mappings = new ArrayList<>();
        if (overlay.enabled()) {
            boolean retainedWorkbook = workbook.use() == Use.APPLIED;
            var sourceParents = retainedWorkbook ? sourceProductParents(workbook) : Map.<String, Optional<String>>of();
            String query = filter.strip().toLowerCase(Locale.ROOT);
            for (var node : repository.findByTaxonomyRootOrderByLevelAscNameEnAsc("IP")) {
                var metadata = catalogueOverlayService.getNodeMetadata(node.getCode());
                if (!metadata.reviewRequired() || (!node.getCode().toLowerCase(Locale.ROOT).contains(query)
                        && !node.getNameEn().toLowerCase(Locale.ROOT).contains(query))) continue;
                var sourceParent = sourceParents.get(node.getCode());
                if (retainedWorkbook && sourceParent == null)
                    throw new IllegalStateException("Mapping is missing from the retained workbook");
                mappings.add(new ProvisionalProductMapping(node.getCode(), node.getNameEn(),
                        sourceParent == null ? null : sourceParent.orElse(null), node.getParentCode(),
                        metadata.secondaryClassificationCodes(), metadata.confidence(), metadata.analysisRole(),
                        "PROVISIONAL", node.getState(), metadata.justification()));
            }
            mappings.sort(Comparator.comparing(ProvisionalProductMapping::productCode));
        }
        if (!catalogueSourceJournal.isCurrent(generation.id()))
            throw new IllegalStateException("Catalogue generation changed during the review read");
        return new ProvisionalProductQueue(generation.id(), workbook.use(), workbook.sha256(),
                overlay.sha256(), overlay.mappingVersion(), List.copyOf(mappings));
    }

    private record ProductSourceParents(String workbookSha256, Map<String, Optional<String>> parents) { }

    private synchronized Map<String, Optional<String>> sourceProductParents(CatalogueSourceJournal.InputReference reference)
            throws IOException {
        if (productSourceParents != null && productSourceParents.workbookSha256().equals(reference.sha256()))
            return productSourceParents.parents();
        var retained = catalogueSourceJournal.retainedWorkbook(reference);
        var rows = new LinkedHashMap<String, TaxonomyNode>();
        try (InputStream input = retained.openStream(); Workbook workbook = new XSSFWorkbook(input)) {
            var sheet = workbook.getSheet("Information Products");
            if (sheet != null) readSheet(sheet, "IP", rows, new HashMap<>());
        }
        var parents = new HashMap<String, Optional<String>>();
        rows.forEach((code, node) -> parents.put(code, Optional.ofNullable(node.getParentCode())));
        productSourceParents = new ProductSourceParents(reference.sha256(), Map.copyOf(parents));
        return productSourceParents.parents();
    }

    /**
     * Returns a human-readable initialization status for backward compatibility.
     * Delegates to {@link AppInitializationStateService} and maps the {@code State} enum
     * to the legacy string values: {@code pending}, {@code loading}, {@code ready}, or {@code error}.
     */
    public String getInitStatus() {
        return switch (stateService.getState()) {
            case READY -> "ready";
            case FAILED -> "error";
            case LOADING_TAXONOMY, BUILDING_INDEX -> "loading";
            case STARTING -> "pending";
        };
    }

    /** Returns the centralised initialisation state service. */
    public AppInitializationStateService getStateService() {
        return stateService;
    }

    /**
     * Called by Spring at context startup.
     * <ul>
     *   <li>When {@code taxonomy.init.async=false} (default): loads the taxonomy synchronously so
     *       the application is fully ready before the first HTTP request is served.  This is the
     *       preferred mode for local development and integration tests.</li>
     *   <li>When {@code taxonomy.init.async=true}: skips synchronous loading here; the actual work
     *       is deferred to {@link #onApplicationReady} which runs in a background thread AFTER
     *       Tomcat has opened its port.  This prevents Render from reporting "No open ports
     *       detected" during the 2+ minute startup.</li>
     * </ul>
     */
    @PostConstruct
    public void initOnStartup() {
        if (catalogueRuntimePolicy.workerOnly()) {
            initialized.set(true);
            stateService.update(AppInitializationStateService.State.READY,
                    "Catalogue worker is ready for exact-source root snapshots");
            return;
        }
        if (asyncInit) {
            log.info("Async taxonomy init enabled — taxonomy will load after server starts.");
        } else {
            // Synchronous path: load before the first request is served
            performInitialization();
        }
    }

    /**
     * Triggers asynchronous taxonomy loading AFTER the web server has opened its port.
     * Only active when {@code taxonomy.init.async=true}.
     *
     * <p>Combining {@code @EventListener} and {@code @Async} on the same method is supported
     * since Spring 4.2: the event infrastructure calls this via the bean proxy, so the
     * {@code @Async} interceptor fires correctly.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Async
    public void onApplicationReady(ApplicationReadyEvent event) {
        if (catalogueRuntimePolicy.workerOnly() || !asyncInit) {
            return;
        }
        if (initializing.compareAndSet(false, true)) {
            log.info("Application ready — starting async taxonomy initialization...");
            doInitialize(true);
        }
    }

    private void performInitialization() {
        if (!initializing.compareAndSet(false, true)) {
            return; // already in progress or done
        }
        doInitialize(false);
    }

    /**
     * Core initialization logic shared by the synchronous and asynchronous paths.
     *
     * @param async {@code true} when running on the async/background thread (affects log messages)
     */
    private void doInitialize(boolean async) {
        if (initialized.get()) {
            log.info("Taxonomy already initialized — skipping duplicate call.");
            return;
        }
        stateService.update(AppInitializationStateService.State.LOADING_TAXONOMY, "Loading taxonomy catalogue\u2026");
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                try {
                    doLoadTaxonomy();
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            searchIndexRebuilder.ensureCatalogueIndexes(stateService);
            initialized.set(true);
            stateService.update(AppInitializationStateService.State.READY, "Application is ready");
            if (async) {
                log.info("Async taxonomy initialization complete.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stateService.fail("Catalogue search indexing was interrupted", e);
            log.warn("Catalogue search indexing was interrupted (code=INITIALIZATION_INTERRUPTED)");
        } catch (RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            String msg = async ? "Async taxonomy initialization failed" : "Failed to load taxonomy catalogue";
            stateService.fail(msg, cause);
            log.error(msg, cause);
        }
    }

    private void doLoadTaxonomy() throws Exception {
        // The journal gate precedes every row read/write and survives batched EM clears.
        // Analysis can therefore freeze all roots from one committed import generation.
        catalogueSourceJournal.lockForMutation();
        long persistedNodeCount = repository.count();
        if (persistedNodeCount > 0 && !reloadExisting) {
            List<TaxonomyNode> persistedNodes = repository.findAll();
            Map<String, TaxonomyNode> persistedNodeMap = new LinkedHashMap<>();
            Map<String, String> persistedUuidToCode = new HashMap<>();
            for (TaxonomyNode node : persistedNodes) {
                persistedNodeMap.put(node.getCode(), node);
                if (node.getUuid() != null && !node.getUuid().isBlank()) {
                    persistedUuidToCode.put(node.getUuid(), node.getCode());
                }
            }
            CatalogueOverlayService.OverlayApplicationResult overlayResult =
                    catalogueOverlayService.applyAndValidate(
                            persistedNodeMap, persistedUuidToCode, catalogueResource);
            var translatedWorkbook = upgradeBundledTranslations(persistedNodeMap);
            catalogueSourceJournal.reconcileOverlay(overlayResult.sourceUse(), translatedWorkbook);
            entityManager.flush();
            entityManager.clear();
            log.info("Reconciled {} persisted taxonomy nodes with catalogue overlay {}; "
                            + "existing search indexes will be validated before reuse.",
                    persistedNodeCount, overlayResult.mappingVersion());
            return;
        }

        if (persistedNodeCount > 0) {
            log.warn("Forced taxonomy catalogue reload requested — replacing {} persisted nodes.",
                    persistedNodeCount);
            // Flush deletes before any identity-generated inserts. Without this explicit
            // ordering, HSQLDB can observe a new root insert before the old unique-key row
            // has been removed.
            relationRepository.deleteAll();
            entityManager.flush();
            repository.deleteAll();
            entityManager.flush();
            entityManager.clear();
        }

        CatalogueSourceBytes workbookInput = CatalogueSourceBytes.capture(
                () -> resourceLoader.getResource(catalogueResource).getInputStream());

        WorkbookNodes hierarchy;

        Optional<List<WorkbookRelation>> workbookRelations;

        try (InputStream is = workbookInput.openStream();
             Workbook workbook = new XSSFWorkbook(is)) {

            hierarchy = readWorkbookNodes(workbook);

            // 4a. Extract raw relation rows BEFORE closing the workbook so the workbook
            //     can be released from heap before the (memory-intensive) persist phase.
            workbookRelations = readWorkbookRelations(workbook);
        } // workbook closes here, releasing its heap memory

        var nodeMap = hierarchy.nodes();
        var virtualRoots = hierarchy.virtualRoots();
        var uuidToCode = hierarchy.uuidToCode();
        CatalogueOverlayService.OverlayApplicationResult overlayResult =
                catalogueOverlayService.applyAndValidate(nodeMap, uuidToCode, catalogueResource);
        log.info("Catalogue hierarchy prepared with overlay {} ({} products, {} product families).",
                overlayResult.mappingVersion(), overlayResult.productCount(),
                overlayResult.productFamilyCount());

        // 4b. Persist nodes in batches to limit Persistence Context size.
        //     Returns a code → database ID map for subsequent relation wiring.
        Map<String, Long> codeToId = persistNodesBatched(virtualRoots, nodeMap);
        log.info("Taxonomy loaded: {} nodes from {} sheets.",
                nodeMap.size(), virtualRoots.size());

        // 4c. Load relations using managed entity proxies (via codeToId)
        SourceUse relationsInput = SourceUse.notUsed();
        if (workbookRelations.isPresent()) {
            persistWorkbookRelations(workbookRelations.orElseThrow(), codeToId);
        } else {
            log.info("No 'Relations' sheet found in workbook — trying CSV fallback.");
            relationsInput = loadRelationsFromCsv(codeToId);
        }
        catalogueSourceJournal.initialize(workbookInput, overlayResult.sourceUse(), relationsInput);

        // 4d. Help GC by releasing the large in-memory maps
        nodeMap.clear();
        uuidToCode.clear();
        log.info("Cleared in-memory node maps to free heap.");

        // 5. Hibernate Search auto-indexes nodes on JPA persist; log the count.
        log.info("Catalogue import committed; validating the full-text indexes before catalogue readiness.");
    }

    /**
     * Persist all nodes in batches, flushing and clearing the Persistence Context every
     * {@value #BATCH_SIZE} inserts to keep its memory footprint small.
     *
     * @return a map of node code → generated database ID for subsequent FK wiring
     */
    private Map<String, Long> persistNodesBatched(List<TaxonomyNode> virtualRoots,
                                                   Map<String, TaxonomyNode> nodeMap) {
        Map<String, Long> codeToId = new HashMap<>();

        // Clear in-memory children lists so that individual entityManager.persist() calls
        // do NOT trigger CascadeType.ALL and accidentally persist the entire tree at once.
        // The nodeMap itself (and thus these entities) is discarded after the loading phase,
        // so mutating the transient children collections here has no runtime side effects.
        for (TaxonomyNode node : nodeMap.values()) {
            node.getChildren().clear();
        }

        // Persist level-0 (virtual root) nodes first; they have no parent FK to resolve.
        for (TaxonomyNode root : virtualRoots) {
            entityManager.persist(root);
            // For IDENTITY generation strategy the INSERT is executed immediately,
            // so the generated ID is available right after persist().
            codeToId.put(root.getCode(), root.getId());
        }
        entityManager.flush();
        entityManager.clear();

        // Collect non-root nodes and sort by level so that a parent is always persisted
        // before any of its children, regardless of the order in nodeMap.
        List<TaxonomyNode> nonRoots = new ArrayList<>();
        for (TaxonomyNode node : nodeMap.values()) {
            if (node.getLevel() > 0) {
                nonRoots.add(node);
            }
        }
        nonRoots.sort(Comparator.comparingInt(TaxonomyNode::getLevel)
                .thenComparing(TaxonomyNode::getCode));

        // The catalogue level is descriptive data and is not guaranteed to form a
        // strict persistence order. Persist only nodes whose actual parent has already
        // received an ID. This prevents a same-level child that precedes its parent in
        // the workbook from being inserted with a null parent_id.
        Map<String, TaxonomyNode> pending = new LinkedHashMap<>();
        for (TaxonomyNode node : nonRoots) {
            pending.put(node.getCode(), node);
        }

        int count = 0;
        while (!pending.isEmpty()) {
            boolean madeProgress = false;
            Iterator<Map.Entry<String, TaxonomyNode>> iterator =
                    pending.entrySet().iterator();
            while (iterator.hasNext()) {
                TaxonomyNode node = iterator.next().getValue();
                String parentCode = node.getParentCode();
                Long parentId = parentCode != null ? codeToId.get(parentCode) : null;
                if (parentId == null) {
                    continue;
                }

                node.setParent(entityManager.getReference(TaxonomyNode.class, parentId));
                entityManager.persist(node);
                codeToId.put(node.getCode(), node.getId());
                iterator.remove();
                madeProgress = true;
                count++;
                if (count % BATCH_SIZE == 0) {
                    entityManager.flush();
                    entityManager.clear();
                }
            }

            if (!madeProgress) {
                List<String> unresolvedParents = pending.values().stream()
                        .map(node -> node.getCode() + "->" + node.getParentCode())
                        .sorted()
                        .limit(20)
                        .toList();
                throw new IllegalStateException(
                        "Cannot persist taxonomy hierarchy; unresolved parent references: "
                                + unresolvedParents);
            }
        }
        entityManager.flush();
        entityManager.clear();

        return codeToId;
    }

    public record WorkbookRelation(String sourceCode, String targetCode, RelationType type, String description) { }

    /** Share the exact Relations worksheet interpretation with the retained catalogue preview. */
    public static Optional<List<WorkbookRelation>> readWorkbookRelations(Workbook workbook) {
        Sheet sheet = workbook.getSheet("Relations");
        if (sheet == null) return Optional.empty();
        List<WorkbookRelation> relations = new ArrayList<>();
        boolean first = true;
        for (Row row : sheet) {
            if (first) { first = false; continue; } // skip header
            String sourceCode  = cellString(row, 0);
            String targetCode  = cellString(row, 1);
            String typeStr     = cellString(row, 2);
            String description = cellString(row, 3);
            if (sourceCode == null || targetCode == null || typeStr == null) continue;
            try {
                RelationType type = RelationType.valueOf(typeStr.toUpperCase(Locale.ROOT));
                relations.add(new WorkbookRelation(sourceCode, targetCode, type, description));
            } catch (IllegalArgumentException invalid) {
                log.warn("Relations sheet: unknown relation type '{}' — skipping row.", typeStr);
            }
        }
        return Optional.of(List.copyOf(relations));
    }

    /** Persist workbook relation rows as TaxonomyRelation entities. */
    private void persistWorkbookRelations(List<WorkbookRelation> workbookRelations, Map<String, Long> codeToId) {
        List<TaxonomyRelation> relations = new ArrayList<>();
        for (WorkbookRelation row : workbookRelations) {
            String sourceCode = row.sourceCode();
            String targetCode = row.targetCode();

            Long sourceId = codeToId.get(sourceCode);
            Long targetId = codeToId.get(targetCode);
            if (sourceId == null) {
                log.warn("Relations sheet: source node '{}' not found — skipping row.", sourceCode);
                continue;
            }
            if (targetId == null) {
                log.warn("Relations sheet: target node '{}' not found — skipping row.", targetCode);
                continue;
            }

            TaxonomyRelation relation = new TaxonomyRelation();
            relation.setSourceNode(entityManager.getReference(TaxonomyNode.class, sourceId));
            relation.setTargetNode(entityManager.getReference(TaxonomyNode.class, targetId));
            relation.setRelationType(row.type());
            relation.setDescription(truncate(row.description(), 2000));
            relation.setProvenance("excel");
            relations.add(relation);
        }
        relationRepository.saveAll(relations);
        log.info("Relations sheet loaded: {} relations.", relations.size());
    }

    /** Load relations from the CSV fallback file when no Relations sheet is present in the workbook. */
    private SourceUse loadRelationsFromCsv(Map<String, Long> codeToId) throws IOException {
        CatalogueSourceBytes bytes;
        try {
            Resource csvResource = resourceLoader.getResource("classpath:data/relations.csv");
            if (!csvResource.exists()) {
                log.warn("CSV fallback not found — no relations loaded.");
                return SourceUse.notUsed();
            }
            bytes = CatalogueSourceBytes.capture(csvResource::getInputStream);
        } catch (InterruptedIOException failure) {
            Thread.currentThread().interrupt(); throw new InterruptedIOException("Catalogue source capture interrupted");
        } catch (IOException | RuntimeException failure) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Catalogue source capture interrupted");
            log.error("Cannot read optional relations CSV — no relations loaded and original input is unavailable.");
            return new SourceUse(null, Use.NOT_RETAINED);
        }
        List<com.taxonomy.dto.RelationSeedRow> seedRows;
        try (InputStream input = bytes.openStream()) {
            seedRows = RelationSeedParser.parse(input);
        } catch (IOException | RuntimeException failure) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Catalogue source capture interrupted");
            log.error("Failed to parse captured relations CSV — no relations loaded.");
            return SourceUse.rejected(bytes);
        }

        List<TaxonomyRelation> relations = new ArrayList<>(seedRows.size());
        for (com.taxonomy.dto.RelationSeedRow row : seedRows) {
            Long sourceId = codeToId.get(row.sourceCode());
            Long targetId = codeToId.get(row.targetCode());
            if (sourceId == null) {
                log.warn("CSV relations: source node '{}' not found — skipping row.", row.sourceCode());
                continue;
            }
            if (targetId == null) {
                log.warn("CSV relations: target node '{}' not found — skipping row.", row.targetCode());
                continue;
            }

            TaxonomyRelation relation = new TaxonomyRelation();
            relation.setSourceNode(entityManager.getReference(TaxonomyNode.class, sourceId));
            relation.setTargetNode(entityManager.getReference(TaxonomyNode.class, targetId));
            relation.setRelationType(row.relationType());
            relation.setDescription(truncate(row.description(), 2000));
            relation.setProvenance(row.toProvenance());
            relations.add(relation);
        }
        relationRepository.saveAll(relations);
        log.info("CSV relations loaded: {} relations.", relations.size());
        return SourceUse.applied(bytes);
    }

    /** Only upgrade an earlier shipped edition whose translations match the retained or packaged wording. */
    private CatalogueSourceBytes upgradeBundledTranslations(Map<String, TaxonomyNode> persisted) throws IOException {
        if (!BundledCatalogue.BILINGUAL_RESOURCE.equals(catalogueResource)) return null;
        var previous = catalogueSourceJournal.current();
        if (previous == null || previous.workbook().use() != Use.APPLIED
                || !BundledCatalogue.needsTranslationUpgrade(previous.workbook().sha256())) return null;
        Map<String, String> priorDescriptions = Map.of();
        if (BundledCatalogue.FIRST_BILINGUAL_SHA256.equals(previous.workbook().sha256())) {
            try (var input = catalogueSourceJournal.retainedWorkbook(previous.workbook()).openStream();
                 var workbook = new XSSFWorkbook(input)) {
                priorDescriptions = new HashMap<>();
                for (var node : readWorkbookNodes(workbook).nodes().values())
                    priorDescriptions.put(node.getCode(), node.getDescriptionDe());
            }
        }
        var bytes = CatalogueSourceBytes.capture(() -> resourceLoader.getResource(catalogueResource).getInputStream());
        try (var input = bytes.openStream(); var workbook = new XSSFWorkbook(input)) {
            var incoming = readWorkbookNodes(workbook).nodes();
            for (var candidate : incoming.values()) {
                var stored = persisted.get(candidate.getCode());
                if (stored == null || !Objects.equals(stored.getUuid(), candidate.getUuid())
                        || !Objects.equals(stored.getNameEn(), candidate.getNameEn())
                        || !Objects.equals(stored.getDescriptionEn(), candidate.getDescriptionEn())
                        || stored.getNameDe() != null && !stored.getNameDe().equals(candidate.getNameDe())
                        || !Objects.equals(stored.getDescriptionDe(), candidate.getDescriptionDe())
                                && !Objects.equals(stored.getDescriptionDe(), priorDescriptions.get(candidate.getCode()))) {
                    log.info("Retaining customized catalogue translations for existing generation {}", previous.id());
                    return null;
                }
            }
            incoming.forEach((code, translated) -> {
                var stored = persisted.get(code);
                stored.setNameDe(translated.getNameDe());
                stored.setDescriptionDe(translated.getDescriptionDe());
            });
        }
        return bytes;
    }

    public record WorkbookNodes(CatalogueDefinition definition, List<TaxonomyNode> virtualRoots,
                                Map<String, TaxonomyNode> nodes, Map<String, String> uuidToCode) { }

    /** The importer and exact-revision reads use the same worksheet and identifier interpretation. */
    public static WorkbookNodes readWorkbookNodes(Workbook workbook) {
        Map<String, TaxonomyNode> nodeMap = new LinkedHashMap<>();
        Map<String, String> uuidToCode = new HashMap<>();
        List<TaxonomyNode> virtualRoots = new ArrayList<>();
        var definition = WorkbookCatalogueDefinition.read(workbook);
        for (var sheetRoot : definition.roots()) {
            TaxonomyNode root = new TaxonomyNode();
            root.setCode(sheetRoot.code());
            root.setNameEn(sheetRoot.sheet());
            root.setDescriptionEn("C3 Taxonomy – " + sheetRoot.sheet());
            root.setTaxonomyRoot(sheetRoot.code());
            root.setLevel(0);
            nodeMap.put(root.getCode(), root);
            virtualRoots.add(root);
        }
        for (var sheetRoot : definition.roots()) {
            Sheet sheet = workbook.getSheet(sheetRoot.sheet());
            if (sheet == null) {
                log.warn("Sheet '{}' not found in workbook.", sheetRoot.sheet());
                continue;
            }
            readSheet(sheet, sheetRoot.code(), nodeMap, uuidToCode);
            var catalogueRoot = nodeMap.get(sheetRoot.code() + "-1000");
            if (catalogueRoot != null && catalogueRoot.getTaxonomyRoot().equals(sheetRoot.code())
                    && CatalogueDefinition.standard().roots().contains(sheetRoot)) {
                var root = nodeMap.get(sheetRoot.code());
                root.setNameDe(catalogueRoot.getNameDe());
                if (catalogueRoot.getNameDe() != null)
                    root.setDescriptionDe("C3-Taxonomie – " + catalogueRoot.getNameDe());
            }
        }

        return new WorkbookNodes(definition, virtualRoots, nodeMap, uuidToCode);
    }

    /** Read one sheet and populate nodeMap and uuidToCode. */
    private static void readSheet(Sheet sheet, String sheetPrefix, Map<String, TaxonomyNode> nodeMap,
                           Map<String, String> uuidToCode) {
        Iterator<Row> rows = sheet.iterator();
        if (!rows.hasNext()) return;
        // Named columns can be inserted anywhere. Legacy worksheets with positional headers stay readable.
        Map<String, Integer> columns = new HashMap<>();
        for (Cell cell : rows.next()) {
            if (cell.getCellType() == CellType.STRING) {
                columns.put(cell.getStringCellValue().strip().toLowerCase(Locale.ROOT), cell.getColumnIndex());
            }
        }
        if (!columns.containsKey("page") || !columns.containsKey("title")) {
            for (int i = 0; i < LEGACY_COLUMNS.size(); i++) columns.putIfAbsent(LEGACY_COLUMNS.get(i), i);
        }
        while (rows.hasNext()) {
            Row row = rows.next();
            String code        = cellString(row, columns.getOrDefault("page", -1));
            String uuid        = cellString(row, columns.getOrDefault("uuid", -1));
            String name        = cellString(row, columns.getOrDefault("title", -1));
            String description = cellString(row, columns.getOrDefault("description", -1), false);
            String parentCode  = cellString(row, columns.getOrDefault("parent", -1));
            String dataset     = cellString(row, columns.getOrDefault("dataset", -1));
            String externalId  = cellString(row, columns.getOrDefault("external id", -1));
            String source      = cellString(row, columns.getOrDefault("source", -1));
            String reference   = cellString(row, columns.getOrDefault("reference", -1), false);
            String orderStr    = cellString(row, columns.getOrDefault("order", -1));
            String state       = cellString(row, columns.getOrDefault("state", -1));
            String levelStr    = cellString(row, columns.getOrDefault("level", -1));

            if (code == null || name == null) continue;

            // Build UUID → code mapping for parent resolution fallback
            if (uuid != null) {
                uuidToCode.put(uuid, code);
            }

            int level = 1;
            if (levelStr != null) {
                try { level = Integer.parseInt(levelStr.trim()); } catch (NumberFormatException ignored) { }
            }

            Integer sortOrder = null;
            if (orderStr != null) {
                try { sortOrder = Integer.parseInt(orderStr.trim()); } catch (NumberFormatException ignored) { }
            }

            TaxonomyNode node = new TaxonomyNode();
            node.setCode(code);
            node.setUuid(uuid);
            node.setNameEn(name);
            if (columns.containsKey("title de")) node.setNameDe(truncate(cellString(row, columns.get("title de")), 255));
            if (columns.containsKey("description de"))
                node.setDescriptionDe(truncate(cellString(row, columns.get("description de"), false), 5000));
            node.setDescriptionEn(truncate(description, 5000));
            node.setParentCode(parentCode);
            node.setTaxonomyRoot(sheetPrefix);
            node.setLevel(level);
            node.setDataset(dataset);
            node.setExternalId(externalId);
            node.setSource(source);
            node.setReference(truncate(reference, 5000));
            node.setSortOrder(sortOrder);
            node.setState(state);
            nodeMap.put(code, node);
        }
    }

    private static String cellString(Row row, int col) {
        return cellString(row, col, true);
    }

    private static String cellString(Row row, int col, boolean trim) {
        if (col < 0) return null;
        Cell cell = row.getCell(col, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
        if (cell == null) return null;
        String val = switch (cell.getCellType()) {
            case STRING -> {
                RichTextString rts = cell.getRichStringCellValue();
                yield rts != null ? rts.getString() : cell.getStringCellValue();
            }
            case NUMERIC -> String.valueOf((long) cell.getNumericCellValue());
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> {
                try {
                    yield switch (cell.getCachedFormulaResultType()) {
                        case STRING -> {
                            RichTextString rts = cell.getRichStringCellValue();
                            yield rts != null ? rts.getString() : cell.getStringCellValue();
                        }
                        case NUMERIC -> String.valueOf((long) cell.getNumericCellValue());
                        case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
                        default -> cell.getCellFormula();
                    };
                } catch (Exception e) {
                    yield cell.getCellFormula();
                }
            }
            default -> null;
        };
        if (val == null || val.isBlank()) return null;
        return trim ? val.trim() : val.strip();
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) return null;
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }

    // ---- read-side methods ----

    @Transactional(readOnly = true)
    public List<TaxonomyNodeDto> getFullTree() {
        var frozen = FrozenCatalogueContext.current();
        if (frozen != null) {
            List<TaxonomyNodeDto> roots = new ArrayList<>();
            for (var root : frozen.rootNodes()) roots.add(toDtoEvidence(root));
            return roots;
        }
        catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        var nodes = repository.findAllInTreeOrder();
        Map<Long, TaxonomyNodeDto> byId = new HashMap<>();
        for (var row : nodes) {
            applyOverlayMetadata(row.node());
            byId.put(row.node().getId(), row.node());
        }
        List<TaxonomyNodeDto> roots = new ArrayList<>();
        for (var row : nodes) {
            if (row.parentId() == null) roots.add(row.node());
            else byId.get(row.parentId()).getChildren().add(row.node());
        }
        // The public catalogue carries the primary reference graph. Workspace relations have a separate read path.
        for (var relation : relationRepository.findCentralReferenceRelations()) {
            var source = byId.get(relation.getSourceNode().getId());
            var target = byId.get(relation.getTargetNode().getId());
            // A concurrently inserted node belongs to a later catalogue read.
            if (source != null && target != null) {
                source.getOutgoingRelations().add(relationToDto(relation, source.getCode(), source.getNameEn(),
                        target.getCode(), target.getNameEn()));
                target.getIncomingRelations().add(relationToDto(relation, source.getCode(), source.getNameEn(),
                        target.getCode(), target.getNameEn()));
            }
        }
        return roots;
    }

    /**
     * Reads fingerprint evidence in one bulk node query without traversing lazy associations.
     * There is deliberately no time-based cache: every invocation observes its transaction's
     * catalogue state. The returned tree contains only the existing fingerprint fields.
     */
    @Transactional(readOnly = true)
    public List<TaxonomyNodeDto> getFingerprintTree() {
        var frozen = FrozenCatalogueContext.current();
        if (frozen != null) return toFingerprintTree(frozen.allNodes());
        catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        return toFingerprintTree(repository.findAll());
    }

    /**
     * Reuses an already loaded node set, for example the hierarchy used to build a report.
     * Parent codes reconstruct the hierarchy without loading parent/child or relation entities.
     * Duplicate, orphaned and cyclic evidence is rejected instead of silently losing nodes.
     */
    public List<TaxonomyNodeDto> toFingerprintTree(Collection<TaxonomyNode> nodes) {
        Objects.requireNonNull(nodes, "nodes");
        var frozen = FrozenCatalogueContext.current();
        if (frozen != null) nodes = frozen.canonicalNodes(List.copyOf(nodes));
        else catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        Map<String, TaxonomyNodeDto> byCode = new TreeMap<>();
        for (TaxonomyNode node : nodes) {
            if (node == null || node.getCode() == null || node.getCode().isBlank()) {
                throw new IllegalArgumentException("Fingerprint evidence requires a node code");
            }
            TaxonomyNodeDto dto = new TaxonomyNodeDto();
            dto.setCode(node.getCode().strip());
            dto.setNameEn(node.getNameEn());
            dto.setDescriptionEn(node.getDescriptionEn());
            dto.setTaxonomyRoot(node.getTaxonomyRoot());
            dto.setLevel(node.getLevel());
            String parentCode = node.getParentCode();
            dto.setParentCode(parentCode == null ? null : parentCode.strip());
            dto.setAnalysisRole(catalogueOverlayService.getNodeMetadata(dto.getCode()).analysisRole());
            if (byCode.putIfAbsent(dto.getCode(), dto) != null) {
                throw new IllegalArgumentException("Duplicate fingerprint node code " + dto.getCode());
            }
        }
        List<TaxonomyNodeDto> roots = new ArrayList<>();
        for (TaxonomyNodeDto dto : byCode.values()) {
            String parentCode = dto.getParentCode();
            if (parentCode == null || parentCode.isBlank()) {
                roots.add(dto);
            } else {
                TaxonomyNodeDto parent = byCode.get(parentCode);
                if (parent == null) {
                    throw new IllegalArgumentException("Missing fingerprint parent for " + dto.getCode());
                }
                parent.getChildren().add(dto);
            }
        }
        // Every node has at most one parent. A component not reachable from a root is cyclic.
        int reached = 0;
        Deque<TaxonomyNodeDto> pending = new ArrayDeque<>(roots);
        while (!pending.isEmpty()) {
            reached++;
            pending.addAll(pending.removeFirst().getChildren());
        }
        if (reached != byCode.size()) {
            throw new IllegalArgumentException("Fingerprint hierarchy contains a cycle");
        }
        return List.copyOf(roots);
    }

    public TaxonomyNodeDto toDto(TaxonomyNode node) {
        var frozen = FrozenCatalogueContext.current();
        if (frozen != null) node = frozen.node(node.getCode());
        else catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        return toDtoEvidence(node);
    }

    private TaxonomyNodeDto toNodeDto(TaxonomyNode node) {
        TaxonomyNodeDto dto = new TaxonomyNodeDto();
        dto.setId(node.getId());
        dto.setCode(node.getCode());
        dto.setUuid(node.getUuid());
        dto.setNameEn(node.getNameEn());
        dto.setNameDe(node.getNameDe());
        dto.setDescriptionEn(node.getDescriptionEn());
        dto.setDescriptionDe(node.getDescriptionDe());
        dto.setParentCode(node.getParentCode());
        dto.setTaxonomyRoot(node.getTaxonomyRoot());
        dto.setLevel(node.getLevel());
        dto.setDataset(node.getDataset());
        dto.setExternalId(node.getExternalId());
        dto.setSource(node.getSource());
        dto.setReference(node.getReference());
        dto.setSortOrder(node.getSortOrder());
        dto.setState(node.getState());
        applyOverlayMetadata(dto);
        return dto;
    }

    private void applyOverlayMetadata(TaxonomyNodeDto dto) {
        CatalogueOverlayService.NodeMetadata overlayMetadata =
                catalogueOverlayService.getNodeMetadata(dto.getCode());
        dto.setAnalysisRole(overlayMetadata.analysisRole());
        dto.setSecondaryClassificationCodes(overlayMetadata.secondaryClassificationCodes());
        dto.setClassificationConfidence(overlayMetadata.confidence());
        dto.setClassificationReviewRequired(overlayMetadata.reviewRequired());
        dto.setClassificationJustification(overlayMetadata.justification());
    }

    private TaxonomyNodeDto toDtoEvidence(TaxonomyNode node) {
        TaxonomyNodeDto dto = toNodeDto(node);
        List<TaxonomyNodeDto> childDtos = new ArrayList<>();
        for (TaxonomyNode child : node.getChildren()) {
            childDtos.add(toDtoEvidence(child));
        }
        dto.setChildren(childDtos);
        List<TaxonomyRelationDto> outgoing = new ArrayList<>();
        for (TaxonomyRelation rel : node.getOutgoingRelations()) {
            outgoing.add(relationToDto(rel));
        }
        dto.setOutgoingRelations(outgoing);
        List<TaxonomyRelationDto> incoming = new ArrayList<>();
        for (TaxonomyRelation rel : node.getIncomingRelations()) {
            incoming.add(relationToDto(rel));
        }
        dto.setIncomingRelations(incoming);
        return dto;
    }

    private TaxonomyRelationDto relationToDto(TaxonomyRelation relation) {
        return relationToDto(relation, relation.getSourceNode().getCode(), relation.getSourceNode().getNameEn(),
                relation.getTargetNode().getCode(), relation.getTargetNode().getNameEn());
    }

    private TaxonomyRelationDto relationToDto(TaxonomyRelation relation, String sourceCode, String sourceName,
                                                String targetCode, String targetName) {
        TaxonomyRelationDto dto = new TaxonomyRelationDto();
        dto.setId(relation.getId());
        dto.setSourceCode(sourceCode);
        dto.setSourceName(sourceName);
        dto.setTargetCode(targetCode);
        dto.setTargetName(targetName);
        dto.setRelationType(relation.getRelationType().name());
        dto.setDescription(relation.getDescription());
        dto.setProvenance(relation.getProvenance());
        dto.setWeight(relation.getWeight());
        dto.setBidirectional(relation.isBidirectional());
        return dto;
    }

    @Transactional(readOnly = true)
    public List<TaxonomyNode> getRootNodes() {
        var frozen = FrozenCatalogueContext.current();
        if (frozen != null) return frozen.rootNodes();
        catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        return repository.findByParentIsNullOrderByCodeAsc();
    }

    /** Scalar catalogue boundary for validating a root selection without exposing entities. */
    @Transactional(readOnly = true)
    public Set<String> getRootCodes() {
        return getRootNodes().stream()
                .map(TaxonomyNode::getCode)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    @Transactional(readOnly = true)
    public List<TaxonomyNode> getChildrenOf(String parentCode) {
        var frozen = FrozenCatalogueContext.current();
        if (frozen != null) return frozen.children(parentCode);
        catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        return repository.findByParentCodeOrderByNameEnAsc(parentCode);
    }

    /**
     * Returns the node identified by {@code code}, or {@code null} if not found.
     */
    @Transactional(readOnly = true)
    public TaxonomyNode getNodeByCode(String code) {
        var frozen = FrozenCatalogueContext.current();
        if (frozen != null) return frozen.node(code);
        catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        return repository.findByCode(code).orElse(null);
    }

    /** Require a real catalogue identity to belong to one of the selected roots, without exposing entities. */
    @Transactional(readOnly = true)
    public void validateNodeRootMembership(String code, Set<String> selectedRoots) {
        TaxonomyNode node = getNodeByCode(code);
        if (node == null) throw new IllegalArgumentException("Unknown catalogue node: " + code);
        if (node.getTaxonomyRoot() == null || !selectedRoots.contains(node.getTaxonomyRoot()))
            throw new IllegalArgumentException("Catalogue node outside selected taxonomy roots: " + code);
    }

    /**
     * Returns the path from the root to the node identified by {@code code} (inclusive),
     * ordered from root to leaf. Returns an empty list if the node is not found.
     */
    @Transactional(readOnly = true)
    public List<TaxonomyNode> getPathToRoot(String code) {
        return resolveCataloguePath(code, false, new HashMap<>());
    }

    /**
     * The source-hierarchy suffix ending at this node, in root-to-leaf order.
     * An overlay parent assignment terminates inheritance, even when its deterministic
     * classification has reviewRequired=false. That flag is not source authority.
     * The ordinary navigation path remains available separately through getPathToRoot.
     */
    @Transactional(readOnly = true)
    public List<TaxonomyNode> getSemanticPathToRoot(String code) {
        return resolveCataloguePath(code, true, new HashMap<>());
    }

    private List<TaxonomyNode> resolveCataloguePath(String code, boolean semanticOnly,
                                                   Map<String, TaxonomyNode> resolved) {
        if (code == null || code.isBlank()) return List.of();
        TaxonomyNode current = resolved.computeIfAbsent(code, this::getNodeByCode);
        if (current == null) return List.of();
        String root = current.getTaxonomyRoot();
        LinkedList<TaxonomyNode> path = new LinkedList<>();
        Set<String> seen = new HashSet<>();
        while (current != null) {
            if (!seen.add(current.getCode())) {
                throw new IllegalStateException("Taxonomy path contains a cycle at " + current.getCode());
            }
            if (!Objects.equals(root, current.getTaxonomyRoot())) {
                throw new IllegalStateException("Taxonomy path crosses roots at " + current.getCode());
            }
            path.addFirst(current);
            String parent = current.getParentCode();
            if (parent == null || parent.isBlank()) break;
            if (semanticOnly && hasOverlayParent(current.getCode())) break;
            current = resolved.computeIfAbsent(parent, this::getNodeByCode);
            if (current == null) throw new IllegalStateException("Missing taxonomy parent " + parent);
        }
        return List.copyOf(path);
    }

    private boolean hasOverlayParent(String code) {
        return catalogueOverlayService != null && catalogueOverlayService.hasParentPatch(code);
    }

    /**
     * Shared scalar context for child assessment and relationship assessment. Resolves
     * each distinct ancestor at most once per batch; does not load lazy graph collections.
     * Mixed-parent batches keep per-candidate contexts. No source node is rewritten.
     */
    @Transactional(readOnly = true)
    public Map<String, String> getAssessmentDescriptions(List<TaxonomyNode> nodes) {
        var frozen = FrozenCatalogueContext.current();
        if (frozen != null) nodes = frozen.canonicalNodes(nodes);
        else catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        Map<String, String> contexts = getAssessmentContexts(nodes);
        Map<String, String> descriptions = new LinkedHashMap<>();
        for (TaxonomyNode node : nodes) {
            descriptions.put(node.getCode(), Objects.toString(node.getDescriptionEn(), "")
                    + contexts.get(node.getCode()));
        }
        return Collections.unmodifiableMap(descriptions);
    }

    /** Context only, so callers can transmit common sibling context once without parsing text. */
    @Transactional(readOnly = true)
    public Map<String, String> getAssessmentContexts(List<TaxonomyNode> nodes) {
        Objects.requireNonNull(nodes, "nodes");
        var frozen = FrozenCatalogueContext.current();
        if (frozen != null) nodes = frozen.canonicalNodes(nodes);
        else catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        Map<String, TaxonomyNode> resolved = new HashMap<>();
        for (TaxonomyNode node : nodes) {
            if (node == null || node.getCode() == null || node.getCode().isBlank()
                    || resolved.putIfAbsent(node.getCode(), node) != null) {
                throw new IllegalArgumentException("Assessment candidates require unique non-blank IDs");
            }
        }
        Map<String, String> descriptions = new LinkedHashMap<>();
        for (TaxonomyNode node : nodes) {
            List<TaxonomyNode> path = resolveCataloguePath(node.getCode(), true, resolved);
            descriptions.put(node.getCode(), node.getParentCode() == null || node.getParentCode().isBlank()
                    ? assessmentRootContext(node.getCode()) : assessmentHierarchyContext(path, false));
        }
        return Collections.unmodifiableMap(descriptions);
    }

    /** One source level gives virtual roots catalogue meaning without copying their whole branches. */
    private String assessmentRootContext(String rootCode) {
        List<TaxonomyNode> sources = getChildrenOf(rootCode).stream()
                .filter(node -> !hasOverlayParent(node.getCode()))
                .sorted(Comparator.comparing(TaxonomyNode::getCode)).toList();
        if (sources.isEmpty()) return "";
        StringBuilder text = new StringBuilder("\nRoot catalogue context (")
                .append(ROOT_ASSESSMENT_CONTEXT_POLICY)
                .append("; immediate source children, not additional candidates):\n");
        for (TaxonomyNode source : sources) {
            text.append("  ").append(source.getCode()).append(": ").append(source.getNameEn());
            if (source.getDescriptionEn() != null && !source.getDescriptionEn().isBlank())
                text.append(" - ").append(source.getDescriptionEn());
            text.append('\n');
        }
        return text.toString();
    }

    public record RelationAssessmentDescriptions(String full, String assessedSource, boolean navigationOnly) {
        public RelationAssessmentDescriptions(String full, String assessedSource) {
            this(full, assessedSource, false);
        }
    }

    /**
     * Capture both relation-phase representations from the same structured source
     * and semantic path. EXTRACT and offered targets retain full ancestor prose;
     * an already assessed source retains its whole own description and the exact
     * ancestor IDs/names. Overlay navigation is never inherited as source meaning.
     * No description is parsed, summarized, or shortened to fit a request limit.
     */
    @Transactional(readOnly = true)
    public Map<String, RelationAssessmentDescriptions> getRelationAssessmentDescriptions(List<TaxonomyNode> nodes) {
        Objects.requireNonNull(nodes, "nodes");
        var frozen = FrozenCatalogueContext.current();
        if (frozen != null) nodes = frozen.canonicalNodes(nodes);
        else catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        Map<String, TaxonomyNode> resolved = new HashMap<>();
        for (TaxonomyNode node : nodes) {
            if (node == null || node.getCode() == null || node.getCode().isBlank()
                    || resolved.putIfAbsent(node.getCode(), node) != null) {
                throw new IllegalArgumentException("Assessment candidates require unique non-blank IDs");
            }
        }
        Map<String, RelationAssessmentDescriptions> descriptions = new LinkedHashMap<>();
        for (TaxonomyNode node : nodes) {
            List<TaxonomyNode> path = resolveCataloguePath(node.getCode(), true, resolved);
            String own = Objects.toString(node.getDescriptionEn(), "");
            descriptions.put(node.getCode(), new RelationAssessmentDescriptions(
                    own + assessmentHierarchyContext(path, false), own + assessmentHierarchyContext(path, true),
                    relationNavigationOnly(node, path)));
        }
        return Collections.unmodifiableMap(descriptions);
    }

    private boolean relationNavigationOnly(TaxonomyNode node, List<TaxonomyNode> semanticPath) {
        if (node.getParentCode() == null || node.getParentCode().isBlank()) return true;
        // The original umbrella is the top-level branch under the virtual area.
        // A peer with no source children, such as BR-1220, can still be an endpoint.
        return semanticPath.size() == 2 && semanticPath.getFirst().getCode().equals(node.getTaxonomyRoot())
                && getChildrenOf(node.getCode()).stream().anyMatch(child -> !hasOverlayParent(child.getCode()));
    }

    private String assessmentHierarchyContext(List<TaxonomyNode> path, boolean assessedSource) {
        StringBuilder text = new StringBuilder();
        if (assessedSource) {
            text.append("\nAssessed source hierarchy (relation-source-context-v1; ancestor IDs and names are context, not additional candidates):\n");
        } else if (path.size() > 1) {
            text.append("\nSource hierarchy context (ancestors, not additional candidates):\n");
        }
        if (path.size() > 1) {
            for (TaxonomyNode ancestor : path.subList(0, path.size() - 1)) {
                text.append("  ").append(ancestor.getCode()).append(": ").append(ancestor.getNameEn());
                if (!assessedSource && ancestor.getDescriptionEn() != null && !ancestor.getDescriptionEn().isBlank())
                    text.append(" - ").append(ancestor.getDescriptionEn());
                text.append('\n');
            }
        }
        if (!path.isEmpty() && hasOverlayParent(path.getFirst().getCode())) {
            text.append("\nClassification/navigation only: the parent assignment above ")
                    .append(path.getFirst().getCode())
                    .append(" comes from an overlay, not established source hierarchy. ")
                    .append("Do not inherit restrictions or infer irrelevance from that assignment.");
        }
        return text.toString();
    }

    /**
     * Loads all taxonomy nodes once and builds a parent-code → sorted-children map.
     * Useful for bulk operations that need to walk the full hierarchy without
     * incurring N+1 per-node queries.
     *
     * @return map from parent code to sorted list of children
     */
    @Transactional(readOnly = true)
    public Map<String, List<TaxonomyNode>> getChildrenMap() {
        var frozen = FrozenCatalogueContext.current();
        if (frozen == null) catalogueRuntimePolicy.requireCurrentCatalogueAllowed();
        List<TaxonomyNode> allNodes = frozen == null ? repository.findAll() : frozen.allNodes();
        Map<String, List<TaxonomyNode>> map = new HashMap<>();
        for (TaxonomyNode node : allNodes) {
            String parentCode = node.getParentCode();
            if (parentCode != null && !parentCode.isBlank()) {
                map.computeIfAbsent(parentCode, k -> new ArrayList<>()).add(node);
            }
        }
        // Sort each child list by code for determinism
        map.values().forEach(list -> list.sort(Comparator.comparing(TaxonomyNode::getCode)));
        return map;
    }

    public TaxonomyNodeDto applyScores(TaxonomyNodeDto dto, Map<String, Double> scores) {
        if (scores.containsKey(dto.getCode())) {
            dto.setMatchPercentage(scores.get(dto.getCode()));
        }
        List<TaxonomyNodeDto> updatedChildren = new ArrayList<>();
        for (TaxonomyNodeDto child : dto.getChildren()) {
            updatedChildren.add(applyScores(child, scores));
        }
        dto.setChildren(updatedChildren);
        return dto;
    }
}
