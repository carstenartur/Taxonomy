# Progressive catalogue analysis verification

Verification date: 2026-11-29. The initial progressive-preview base was `6e20f282d9b3bc64e6b84923be7aece0d4fb715b`. The prepared-relationship increment incorporates main at `3837fd19c316d4b24177bbe28d27211b24382dcf`.

## Live architecture views verification

The graph/layers increment extends published head `9539a07404bbe5269fa816bb6e6f43ee7d77f2ab`. One immutable, source-bound projection supplies Tree, Graph, Layers and the existing relation lists. The shared diagram renderer receives explicit preview fields; local match scores, assessed relevance and prepared evidence remain distinct from saved analysis state.

The combined Maven/JUnit gate passed **275 JavaScript callbacks and two source-ownership checks**, with zero failures, errors or skips. It includes 121 UX cases, five projection cases and 73 adapter/engine cases, plus existing navigation and localization contracts. The new projection fixture is registered with the repository's explicit JUnit source inventory. Regressions were observed failing before fixes for empty snapshot lifetime, stale numeric assessment captions and inspector keyboard focus. The final review also reproduced small positive matches displayed as zero, overlapping parallel-edge captions and missing unreviewed captions; their fixes have separate regression coverage.

```bash
./mvnw -B -ntp -pl taxonomy-tooling -am \
  -Dtest=JavascriptContractTest,JavascriptSourceOwnershipTest -Dsurefire.failIfNoSpecifiedTests=false \
  -Dtaxonomy.javascript.sources=taxonomy-app/src/test/js/ux-state-recovery.cjs,.github/scripts/analysis-preview-model.test.mjs,.github/scripts/taxonomy-impact-map.test.mjs,.github/scripts/architecture-diagram.test.mjs,.github/scripts/navigation-poll-lifecycle.test.mjs,.github/scripts/ui-localization-regression.test.mjs test
```

The **12-case native-browser gate** below passed in EN/DE at 390/1180 pixels with the actual template, translations, styles, D3 and shared SVG renderer. It checks Tree/Graph/Layers switching without another request, unscored prepared candidates, literal relationship quotes and conditions, bidirectional arrows, non-overlapping reciprocal relationship labels, small positive scores distinct from zero, explicit unreviewed captions, retained caret/scroll, stable graph positions and zoom, and no global selection or generative calls. A match → zero matches → match sequence retains the graph instance and viewport while clearing the removed selection. Wide English and narrow German screenshots were inspected. The existing prepared-origin assertion now matches the equivalent clearer German caption.

Two red jobs on the published head shared one layout cause: the live switch and disclosure pushed the primary commands below the initial viewport. Moving those controls below the commands retained all viewport assertions. The unchanged complete `SharedApplicationChromeBrowserIT` passed **61 cases**. Against the packaged app with the final template, the authoritative `primary-admin-chromium` scenario and its `UiScenarioIT` inventory check both passed, including the original 1366×768, 1024×768 and 390×844 layout checks. Local native verification used the workflow's Playwright 1.61.1 and Chrome 149.0.7827.55 with Node 24.22.3; hosted UI CI specifies Node 24.18.0.

The independent adapter review found the empty-result lifetime and inspector-focus defects; both were repaired and accepted in the scoped re-review. Full current-head CI remains the delivery check. The prior published head's ONNX reference evaluation subsequently passed with its actual model bundle, as did the separate scenario architecture acceptance workflow. Local browser fixtures establish rendering and ownership behavior; they do not measure deployed retrieval or vLLM latency.

## Live decision preview verification

The live-typing increment extends published base `2eb37369699e227e539cc6a52f707cf5ef06db37`. The optional switch below the requirement field mirrors the preview disclosure. Committed word/sentence boundaries flush pending input; other edits use 300 ms debounce, and actual preview starts are separated by at least 150 ms. A retained same-context tree is marked updating while prior assessment and action authority are revoked.

The final Maven/JUnit JavaScript gate passed **190 tests**, with zero failures, errors or skips, across state recovery, navigation/poll lifecycle and localization. The UX file contains **114 passing cases**, including eleven added live-preview regressions. They cover trimmed-equal whitespace, Enter/punctuation/paste, deletion, asynchronous source readiness, burst coalescing, IME, stale responses, retained DOM and hard source/permission clears.

The native-browser gate passed **12 cases**: four new live-typing cases and eight existing progressive/prepared-preview regressions, in EN/DE at 390 and 1180 pixels. Actual template, styles, messages and controller scripts verify switch/disclosure synchronization, requirement-dependent tree replacement, retained scroll, caret/focus, disabled stale refinement, zero generative calls, and responsive layout without overflow or page errors. The API fixture supplies deterministic responses; it does not measure deployed retrieval or model latency. Screenshots were inspected, including German property-escape decoding in the fixture.

```bash
node --test --test-name-pattern='progressive architecture keeps|prepared catalogue evidence and bounded preparation|live decision preview follows committed typing' \
  .github/scripts/analysis-ux.browser.test.mjs
```

Native verification exposed a delayed disclosure event that could flush a partial word after enabling the switch. A deterministic regression reproduced an unwanted `Reco` request at 20 ms. The repaired handler acknowledges an already mirrored disclosure state without flushing subsequent typing, while preserving immediate manual opening. The independent scoped review reran that regression and found no remaining correctness issue. The Maven and 12-case browser gates above ran after this repair.

Existing PR CI contracts were also corrected: the ONNX integration expectation now matches the production `CATALOGUE_HYBRID` method, and exactly ten reviewed dependency inventory entries describe the approved catalogue implementation. The focused architecture reactor passed **36 tests**, with zero failures, errors or skips. The ONNX test compiled; its model bundle was unavailable locally, so real-model execution remains with CI. See the [reviewed dependency rationale](../superpowers/specs/2026-11-29-prepared-catalogue-relations-design.md#reviewed-dependency-inventory).

The completed core CI report identified two further maintenance gaps: five preparation operations had summaries but lacked required descriptions, and two private-method workload probes still expected four parameters after candidate selection added a fifth. Only the descriptions and exact probe arities were changed; all strict workload counters remain. The combined Java 25 reactor for `AutomaticCatalogueWorkloadTest,RestApiDocumentationTest` passed **four tests**, with zero failures, errors or skips. It ran the real child application to completion and checked documentation for all **529 REST methods**. Both repairs received a separate scoped review.

The scheduling intervals are not end-to-end latency guarantees. These checks establish interaction, request ownership and isolation; live ONNX/vLLM timing and real requirement quality still need deployment measurements.

## Prepared relationship verification

The preparation workflow uses the production MVC endpoint, LlmService, OpenAI-compatible HTTP gateway and HSQL persistence against a deterministic local HTTP server. The fixture exercises a malformed first response, durable failure and retry, bounded input/output admission, model-configuration drift, and unchanged pair reuse under a changed catalogue revision without another generation call. It verifies transport and state behavior; the server supplies test replies and runs no model weights.

Storage regressions exercise a file-backed database restart, competing workers after lease expiry, rejected stale publishers, idempotent checkpoint replay, exact DE/EN quotes, original endpoint identity, and preservation of previously completed hypotheses when a later plan selects fewer source roots. Candidate selection has a vector-only retrieval fixture in addition to lexical selection. Catalogue-only capture checks retained workbook, overlay and optional relation bytes on cold and warm access.

The backend review repair gate passed **41 tests**: 11 knowledge, 21 analysis and nine application export cases. It verifies conservative aggregate completion while an older compatible plan remains partial; outcome-specific evidence requirements; non-reuse of a persisted weak v1 decision under policy v2; exact portable export of prepared-proposal payloads longer than the legacy rationale limit; absent-field compatibility for older portable records; and decoded evidence retained through explicit acceptance and DSL serialization. The production restore support matrix was not broadened. An earlier 20-case application gate passed staged schema restoration and migration checks. The PostgreSQL Testcontainers migration test compiled, but Docker was unavailable for execution.

The final focused online reactor passed **286 tests**: eight knowledge, 21 architecture, 247 analysis and ten application tests, with zero failures, errors or skips:

```bash
./mvnw -B -ntp -pl taxonomy-app -am \
  -Dtest=CataloguePreviewRelationIndexTest,CatalogueAnalysisPreviewControllerTest,CandidateRelationReviewTest,DistributedRelationSearchTest,RelationSearchPerformanceTest,RelationSearchEvidenceTest,RelationSearchIntegrationTest,FrozenClusterRelationComputationTest,FrozenClusterContinuationTest,RelationsExtensionTest,ClusterAnalysisBackupRestoreTest,EvidenceRelationProjectionTest,SmallModelRelationRecoveryTest,PreparedRelationTransportSchemaTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

This gate covers graph-only component candidates and ancestor restoration, selected roots, explicit project rejections in both focused and fallback routing, incoming canonical direction, original requirement quotations, same-claim verification, source-only-to-FULL extension, replacement of the live prepared graph after admission, and frozen profile restrictions on a different worker. A regression observed two phantom pending routes before the admitted direction set was retained with a restricted profile.

An independent review reproduced loss of a generic consent condition after an unconditional model reply. The repaired case returns no verified edge and reports the unassessed condition. A separate original requirement explicitly granting consent produces a verified edge whose original hypothesis, condition, applicability rationale and exact requirement quote survive actual architecture projection. Both long and compact VERIFY replies must independently resolve the condition; omitted, open, contradicted, foreign or changed resolutions cannot settle the claim. Historical decision JSON without prepared evidence remains compatible. Code checks quote identity and preservation; whether the quote establishes applicability remains model judgment, checked in both phases.

The actual strict response schema was also exercised through RequirementRelationSearchService, the production HTTP gateway, frozen-plan JSON and worker evaluation. A deterministic local provider rejects replies that do not fit the schema in the HTTP request. The regression first failed because the old schema prohibited applicability; the corrected scoped schema permits conditioned positives, ordinary targets and negative decisions in mixed batches. Both compact VERIFY and incoming direction are covered, and unconditioned schemas retain their prior shape.

The UI contract gate passed **179 tests** through the existing Maven JUnit bridge across state recovery, navigation/poll lifecycle and localization. Focused regressions were observed red before their repairs for changing outcome filters during a pending read, resuming another worker's batch, restoring a saved failure reason, and changing projects while a prepared-proposal import waited for canonical workspace readiness. The import race test uses the production API boundary and transport and verifies that no write is admitted into the newly selected project.

```bash
./mvnw -B -ntp -pl taxonomy-tooling -am \
  -Dtest=JavascriptContractTest -Dsurefire.failIfNoSpecifiedTests=false \
  -Dtaxonomy.javascript.sources=taxonomy-app/src/test/js/ux-state-recovery.cjs,.github/scripts/navigation-poll-lifecycle.test.mjs,.github/scripts/ui-localization-regression.test.mjs test
```

Four new native-browser cases passed in English and German at 390 and 1180 pixels. They load the actual template, CSS, messages and UI scripts, display a graph-only component, inspect literal evidence and applicability conditions, import a pending proposal, enforce a one-request preparation budget, and inspect saved source conflicts. Preview and import cause zero preparation-model advances. Responsive screenshots were inspected; no horizontal overflow or page errors were observed.

```bash
node --test --test-name-pattern='prepared catalogue evidence and bounded preparation' \
  .github/scripts/analysis-ux.browser.test.mjs
```

### Measured preparation and focused work

On the shipped bilingual catalogue, a single cold lexical planning run selected **8,958 directed candidate pairs from 1,493 eligible source nodes**, with a limit of six targets per source. The catalogue contained 2,572 nodes in eight roots, of which 2,564 had UUIDs. Lucene construction and candidate selection took **4,365.6 ms** on this host. This is one offline-planning observation, not a latency distribution; workbook capture, database writes, embeddings and generative inference were outside the timing boundary. It does not count established relationships.

A deterministic three-candidate requirement fixture with an unconditioned prepared hypothesis compared direct and prepared routing. The direct path used **eight logical requests**; the prepared path used **seven**, and both verified the same one relationship. The saved request was a `CONSUMES` navigation assessment of a second information-product candidate. That candidate was explicitly reported as unassessed for `CONSUMES`; its ordinary `PRODUCES` assessment remained present. This example demonstrates bounded routing and honest partial coverage. It does not establish an equal-coverage speedup, catalogue-wide recall, better model judgement, or live inference latency.

A separate warm probe used the shipped catalogue, an HSQLDB MVCC store with all 8,958 planned pairs, **256 synthetic supported decisions for timing only**, and 16 precomputed direct seeds. After 15 warmup iterations, 50 measurements in one JVM produced:

| Measured stage | Median | p95 | Observed output |
| --- | ---: | ---: | --- |
| Indexed incident-hypothesis read | 3.77 ms | 24.46 ms | 96 incident hypotheses |
| Selection expansion, including its own indexed read | 4.31 ms | 23.09 ms | 47 graph-only nodes and 50 frozen hypotheses |

The expansion timer includes admitted filtering, one-hop expansion and relationship projection. These are separate measurement series, so their percentiles need not be ordered. Preparation, initial direct retrieval, workbook capture, HTTP and generation are excluded. Synthetic supported decisions establish a representative amount of stored work; they establish neither real relationship correctness nor the quality of the resulting architecture. This one-host probe is not a service-level latency guarantee.

The warm lexical numbers below predate the prepared-graph increment and exclude database graph lookup and projection. They must not be presented as end-to-end measurements of the new path. A deployment benchmark still needs the actual database, retained sources, mounted embedding model, vLLM configuration, network and browser.

## Initial progressive-preview gates

The final selected Maven reactor gate passed **324 tests in 20 classes**, with zero failures, errors, or skips. It covers knowledge retrieval and retained-source validation, independent source review, typed relation scheduling, API compatibility, saved continuations, backup restoration, scoped extension, exact historical model admission, and the existing CSV importer.

```bash
./mvnw -B -ntp -pl taxonomy-app -am \
  -Dtest=RetainedCatalogueHybridTest,SemanticCataloguePreviewTest,CataloguePreviewIndexTest,PreviewVectorStoreTest,RetainedHierarchyReuseTest,CataloguePreviewRelationIndexTest,CatalogueSnapshotServiceTest,RelationSearchIntegrationTest,DistributedRelationSearchTest,CandidateRelationReviewTest,AnalysisContinuationAuthoritySecurityTest,FrozenClusterContinuationTest,FrozenClusterAnalysisComputationTest,ClusterAnalysisBackupRestoreTest,TaxonomyExtensionHttpTest,TaxonomyExtensionClusterTest,AnalysisApiControllerTest,SelectedArchitectureAdmissionModelTest,CatalogueAnalysisPreviewControllerTest,CsvRelationsIntegrationTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

The execution environment used cached Maven dependencies offline and JDK 25.0.5, with a 512 MiB Maven heap, 512 MiB test heap, and two active processors. The pinned frontend installer was skipped in the Java reactor because downloads were unavailable; the JavaScript and native-browser gates ran separately against the actual checked-out resources.

The final JavaScript gate passed **409 tests**, including managed operation ownership, stale responses, opt-in scheduling, strategy changes in both directions, and manual qualitative evidence after an empty failed source report:

```bash
node --test taxonomy-app/src/test/js/ux-state-recovery.cjs \
  .github/scripts/analysis-readiness.test.mjs \
  .github/scripts/analysis-recovery.test.mjs \
  .github/scripts/ui-localization-regression.test.mjs
```

The native Playwright gate passed **four responsive cases**, English and German at 390 and 1180 pixels. The cases exercise recorded relationship presentation, candidate review outcomes, component positions, keyboard focus, overflow, and opening the assessed architecture. Generated screenshots were inspected.

```bash
node --test --test-name-pattern='progressive architecture keeps' \
  .github/scripts/analysis-ux.browser.test.mjs
```

Regression tests were observed failing before their fixes for hybrid retrieval/cache reuse, legacy pinned-request compatibility, a contradictory exact model digest, and candidate scope changes from one root to all roots or another root. An independent source review found and rechecked the source/scope, evidence retention, and strategy compatibility corrections. It reported no remaining material issue after the final corrections. `git diff --check` passed.

The resumable HTTP fixture uses the production OpenAI-compatible provider path with deterministic model replies. It proves that a selected-root source-only candidate review can reach the durable result without hierarchical scoring or relationship-target work. It does **not** measure a live vLLM model, GPU serving, or model judgement quality. Distributed relationship planning/evaluation tests cover the FULL path separately.

## Local lexical performance

The bundled bilingual workbook and default NATO overlay contain **2,572 nodes in eight roots**, with a maximum level of five. The workbook SHA-256 was `000b695bcd09a2ec7aff889cf62b2f83929861a3f147eaa3c2b60e2bf77b7f9d`.

Three fresh JVMs per mode ran on shared Linux x86_64 infrastructure with AMD EPYC 9V74, pinned to two logical CPUs, JDK 25.0.5, `-Xmx512m`, and `-XX:ActiveProcessorCount=2`. Each warm scope has 384 measured observations: 128 distinct deterministic English/German texts per JVM, after three warmup passes. Scope ordering alternated; percentiles use nearest rank.

| Warm stage | All roots p50 | All roots p95 | CP only p50 | CP only p95 |
| --- | ---: | ---: | ---: | ---: |
| Lexical ranking | 0.529 ms | 1.678 ms | 0.210 ms | 1.368 ms |
| Retained archive open and ranking | 2.615 ms | 7.467 ms | 2.261 ms | 6.214 ms |

The first lexical index constructor on already frozen snapshots took **425.682 ms median** (418.045–457.665 ms). The first retained archive open and query took **1,811.332 ms median** (1,697.700–1,845.272 ms). These are separate fresh-JVM modes; the first archive open includes parsing, hierarchy validation, and index construction.

Every retained measurement exercised production `CatalogueSourceJournal` length and SHA-256 checks and `CatalogueSnapshotService.captureRevision`. The archive entity boundary was in memory. A second open was checked to reuse the immutable node data. The ranking timer includes bilingual lexical scoring, substantive candidate filtering, ancestor projection, vocabulary associations, and the preview ranking DTO. All measured responses were `CATALOGUE_LEXICAL`.

Database round trips, exact architecture model admission, typed relationship projection, HTTP, browser work, and ONNX or generative inference were outside this timing boundary. These results establish a fast warm lexical service path for this corpus; they are not an end-to-end latency guarantee or a before/after speedup measurement.

The demonstration requirement “Emergency medical evacuation, patient transport and field hospital coordination” found **BP-1709 Medical Evacuation at level five**, rank three across all roots and rank one within BP. The German requirement “Medizinische Evakuierung, Patiententransport und Koordination von Feldlazaretten” found the same node at rank two in both scopes. Ancestors were navigation context rather than routing prerequisites.

Cold setup remains relevant. Opening an empty preview can move catalogue and vector preparation ahead of the user's query; the warm measurement is not a claim that a newly started process has completed preparation.

## Remaining evaluation boundaries

- Measure the complete browser-to-service path with the deployment's database, selected model size, concurrency, and network.
- Benchmark the actual mounted bilingual embedding model and vLLM configuration; neither model's latency is inferred from the lexical figures.
- Evaluate candidate recall and grounded judgement quality on representative project requirements, including exclusions, ambiguous terms, and custom catalogues.
- The current source protocol expresses functional contributions; the richer quality/constraint assessment dimensions remain a separate extension.

See [the implementation and configuration guide](../dev/PROGRESSIVE_CATALOGUE_ANALYSIS.md).
