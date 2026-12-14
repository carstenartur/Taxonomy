# Prepared catalogue relationships

## Release preparation and external source evidence

The administration panel displays the active release's source coverage and offers its JSON indexes and editorial decision table for download. A new GUI preparation skips shipped hypotheses and previously reviewed directions with insufficient workbook evidence. Select **Include pairs already reviewed for this catalogue** to reassess both sets locally. API clients can request either exclusion independently on creation with `skipPublished` and `skipInsufficientEvidence`. Existing preparations keep their admitted queues. Reviewed text evidence concerns the catalogue. An installation can reassess a direction, and a compatible local result takes precedence.

The package contains 535 directed hypotheses. 86 directions cite external publications. Each cited relationship includes both workbook excerpts, bilingual rationale and applicability conditions. The source edition, SHA-256, URL and chapter or page locator accompany the hypothesis during preview, transfer to a pending proposal and freezing.

The source inventory covers every actual workbook node and every business process. An external reference in a cell supplies a research lead. The publication evidence count measures distinct processes that occur in a reviewed, externally supported direction. The separate FitSM inventory covers the input and output sections of all 14 processes in that publication. It exposes outstanding C3 mappings for subsequent editorial review. The source artifacts are prepared at release time. An installed application uses its bundled JSON resources without running extraction tools or contacting a model.

[Verifying and rebuilding the indexes locally](CATALOGUE_RELEASE_PREPARATION.md) · [Deutsche Anleitung mit Anwendungsfall](../de/KATALOGVORBEREITUNG.md)



Catalogue preparation derives reusable, directed relationship hypotheses from the retained bilingual taxonomy. Interactive preview reads those hypotheses, adds otherwise missed component candidates, and shows their evidence. Detailed analysis checks their applicability to the actual requirement using the existing relation verification protocol.

The preparation uses catalogue descriptions, names and hierarchy context. It never uses project requirements, workspace content or project decisions as shared training or preparation input. No model training is required. No generative provider is called when the application starts, when preview opens, or when a saved hypothesis is displayed.

## Relationships available on a fresh installation

The standard installation includes 535 directed hypotheses covering all eight C3 roots, with information products on the target side. Open the live preview, enter a requirement, and expand the evidence for a suggested relationship. **Shipped with the catalogue** identifies the source. For example, a request to publish blog posts through a content management system can bring up **Blog Applications (UA-1074) → USES → Content Management Services (CR-1016)**. Each entry carries two original English excerpts and its rationale and applicability conditions in German and English. Both endpoints must lie within the selected roots. A user can submit the hypothesis to project review without configuring a model or running a preparation.

The package is stored in [prepared-catalogue-relations-v1.json](../../taxonomy-knowledge/src/main/resources/data/prepared-catalogue-relations-v1.json). The knowledge module checks the retained workbook, the applied stock overlay, the applied relation source and the standard metamodel against the manifest. It also checks the concrete endpoint UUIDs, directed relation type and literal excerpts. Identical shipped inputs bind to each installation's own catalogue revision. A custom workbook, incompatible overlay or changed definition falls back to that installation's normal preview and local preparation. No application database rows are needed to install or upgrade the shipped selection.

Local preparation remains optional. Starting a preparation with a different provider keeps applicable package entries visible. Once the active local preparation has assessed a directed pair, its result takes precedence for that pair. A local negative assessment suppresses the corresponding package suggestion. Project decisions, root selection and active profile restrictions apply to both sources. Recorded project relationships and previously admitted analysis snapshots follow their existing lifecycle.

### Maintaining the selection

Edit the versioned JSON to include a well-supported directed pair. Check that each quoted field belongs to the stated endpoint in both shipped workbooks and explain when the relationship applies to a requirement. Keep the German and English condition lists aligned by index. An explicit use of another service is strong evidence. A description that merely compares similar types is insufficient. The workbook's *Software Development Applications* entry, for example, refers to *Software Factory Services* to discuss their overlapping scope. This pair is excluded. The workbook marks 66 of the 433 distinct referenced endpoints as draft. The audit includes these statuses alongside each original sheet and UUID. The 145 hypotheses involving a draft endpoint remain suggestions for project review.

The release plan contains the six highest-ranked directed lexical candidates for each of 1,493 eligible source nodes across all roots. This gives 8,958 pairs for each workbook. A fresh local preparation using the same inputs, settings and editorial exclusions can start with the open pairs.

| Workbook | Shipped hypotheses in plan | Insufficient workbook evidence | Open |
| --- | ---: | ---: | ---: |
| Bilingual | 325 | 788 | 7,845 (87.6%) |
| English | 311 | 437 | 8,210 (91.6%) |

Of the 535 hypotheses, 169 lie outside the top six for their source in both workbooks. For example, text communication can depend on DNS (CR-1060 → CR-1080) if delivery needs to resolve endpoint domain names. Directly configured IP addresses remove that reason for the dependency. The release plan download lists each ranked pair with source and target codes, English names, rank, editorial outcome and relation type where supported. The checked-in TSV and its JSON manifest are specific to the workbook. The runtime verifies the workbook identity and SHA-256 digests of the package, editorial ledger, lexical ranks and plan table before making the download available. The file describes the release. Read the preparation status endpoint for locally completed assessments.

With compatible inputs the local lexical planner can reuse the shipped ranks, including a selection of source roots. Different candidate limits, custom inputs or active embeddings can produce a different local queue. Analysis root selection, project decisions and active profile restrictions still apply when a suggestion is displayed. The release build instructions describe how to regenerate and check the tables. [Release preparation](CATALOGUE_RELEASE_PREPARATION.md)

`BundledCatalogueRelationsTest` checks every entry against both workbooks. `CatalogueRelationPreparationStoreTest` checks local precedence and frozen decisions. `BundledCataloguePreviewTest` exercises an installation without embeddings or a configured generation provider through the preview and proposal APIs. The admin workflow below can supply further candidates for an editorial review.

## Administrator workflow

Open **Admin → Prepare catalogue relationships**. The German label is **Katalogbeziehungen vorbereiten**. The section requires the existing `admin:configuration` permission.

1. Select a configured generative provider. An existing local vLLM endpoint can use `CUSTOM_OPENAI`; `LOCAL_ONNX` supplies embeddings and cannot generate relation assessments.
2. Optionally enter source taxonomy codes, such as `UA, CR`. An empty selection prepares sources from all retained roots. Targets can come from any root permitted by the catalogue's direction/type rules. This preparation selection is independent of each analysis's selected roots.
3. Choose 1–12 candidates per source. The GUI defaults to six. For a bounded run, choose a budget of 1–100 logical generation requests. The default is ten requests. One request can assess up to four pairs, and provider limits may reduce that number.
4. To process the entire local queue, select **Run the selected provider until all remaining pairs are processed (keep this tab open)** before starting or resuming. Choose **Start with these settings** to create the durable preparation. Planning itself needs no generative call. The open tab submits one bounded advance at a time. In this mode it continues past ten calls while each advance reports progress.
5. Use **Stop after this batch** to pause after the already admitted request. **Refresh status** reads the saved progress. **Resume preparation** continues the saved queue with its original catalogue, model and policy settings. A failed request, a batch already running in another worker, or a response without additional completed pairs stops automatic submission. Refresh status and resolve a provider error before resuming.

The logical request count includes admitted requests that fail. Transport retries can cause additional HTTP attempts. Local progress persists between browser sessions. Closing the tab ends the browser-driven sequence of submissions.

Saved progress distinguishes supported, unsupported, insufficient-evidence and source-conflict decisions. **Inspect saved assessments** displays their rationale and original field excerpts, with pagination. Failed preparations retain their pending work and a stable error code. Correct provider errors and resume; catalogue or model identity changes require a new preparation. Compatible unchanged pair assessments can be reused by that new preparation.

## What is prepared

| Stage | Persisted or reused work | Boundary |
| --- | --- | --- |
| Catalogue capture | Exact retained workbook, overlay, relation source and definition | Source byte lengths and digests remain verified |
| Candidate selection | Deterministic directed source/target pairs and legal relation types | Bilingual lexical retrieval, optional existing local embeddings, bounded targets per source |
| Model assessment | One explicit outcome per offered pair, original excerpts, conditions and rationale | Only offered pairs and legal directions/types are accepted |
| Durable checkpoint | Completed outcomes, pending pairs, claim identity and logical request count | Model I/O happens outside database transactions |
| Pair reuse | Prior positive and negative outcomes with identical input/configuration dependencies | Changed endpoint or hierarchy context, definition, model or policy invalidates reuse |
| Interactive read | Indexed incident hypotheses, then a bounded one-hop expansion | Project and selected-root filters are applied for each request |

Similarity selects candidates; it is not relationship evidence. Hierarchy names help discover candidates but a parent/child position does not automatically establish a functional relation or inherit a parent's relationships. General `RELATED_TO` links are excluded from the prepared functional pair selector.

Every supported hypothesis has a legal directed type and literal excerpts from both endpoints. Excerpts identify one of `nameEn`, `nameDe`, `descriptionEn` or `descriptionDe`. Conditions remain attached to the hypothesis. The parser rejects unknown pairs, duplicates, trailing JSON, invented excerpts and malformed responses before any checkpoint is published. The store validates the decisions again under the batch claim.

`UNSUPPORTED` requires original excerpts from both endpoints. `SOURCE_CONFLICT` requires at least two distinct original excerpts; both can belong to one endpoint, such as contradictory English and German descriptions. `INSUFFICIENT_EVIDENCE` may have no excerpt because it reports missing support. The evidence policy is versioned so earlier outcomes cannot silently bypass stronger validation through reuse.

There is no calibrated model probability. The UI presents catalogue evidence and conditions, and graph-found components have no invented local retrieval score.

## Fast preview and detailed analysis

Direct bilingual retrieval continues to search every depth of the selected catalogue. Prepared relationships add a bounded set of immediate neighbors before the final preview/cohort limits are applied. Their ancestors remain navigation context, and a graph-found component can be reviewed even when it has no textual match score.

Both endpoints must belong to the selected analysis roots and satisfy the admitted direction/profile rules. Project rejection overrides suppress the corresponding prepared hypotheses and are retained with the admitted cohort for later routing. An administrator preparing many roots never silently broadens a user's analysis selection.

The preview separates recorded relationships from **Prepared catalogue hypotheses**. Each hypothesis exposes its rationale, conditions and exact DE/EN evidence. Completed results from compatible preparations remain usable when a later preparation covers only a narrower set of source roots. Each displayed hypothesis retains the identity of the preparation that actually produced it.

Aggregate completion is conservative across compatible preparation plans. A newer completed narrow plan does not mark an older unfinished broad plan complete. Even when every planned pair is assessed, the result does not cover all possible catalogue relationships.

Detailed candidate review freezes the selected hypotheses and concrete node IDs with the exact catalogue and project context. Resumption, source-only-to-FULL extension and distributed workers reuse that frozen payload; a later preparation cannot silently change an admitted analysis.

In FULL review, prepared pairs focus the existing target routes by source, relation type, direction and target root. Other routes retain the concrete candidate fallback. The model must ground a proposed relation in the original requirement and the strict verification pass must confirm the same claim. Generic catalogue evidence alone cannot satisfy a requirement quotation check, make a conditional relation mandatory, or produce an accepted architecture edge.

For every nonempty catalogue condition, a positive answer must explicitly identify the hypothesis and condition index, establish applicability with an exact original-requirement quote, and give a rationale. VERIFY independently checks that same applicability claim. Missing support, an open condition or a contradicted condition leaves the relation unresolved. The assessed edge retains the full frozen hypothesis and the applicability assessments in `Decision.preparedEvidence`; both its structured evidence and projected explanation keep the original conditions. Requirement-specific conditions remain distinct from these catalogue conditions.

Focused routes can leave other admitted targets unassessed for that specific type and direction. The result reports `PREPARED_ROUTE_SUBSET` with the omitted target IDs and retains incomplete progress. This is an intentional bounded review, not an exhaustive relation search or a claim of equal coverage with fewer calls. Ordinary analysis remains available with its established strategy.

## Project proposal review

**Send to project proposal review** copies one prepared hypothesis into the existing project-scoped proposal workflow as `PENDING`. It does not accept a relation. The import verifies the retained catalogue revision, live endpoint UUIDs and writable selected project context. A project switch during command admission cancels the old action.

The proposal retains the entire hypothesis, including conditions, original excerpts and fingerprints. Human acceptance uses the normal Git-authoritative review command. Its TaxDSL relation carries `x-prepared-catalogue-hypothesis`; this import does not write an artificial numeric confidence value.

## API

All administrator routes below are under `/api/admin/catalogue-relations/preparations`. Responses disable caching.

| Method and suffix | Contract |
| --- | --- |
| `POST /` | `{sourceRoots?, perSource?, provider?, skipPublished?, skipInsufficientEvidence?}` creates or reopens the deterministic preparation. The API defaults to four candidates per source and includes both categories unless the corresponding flag is true. Planning requires no generation request. |
| `GET /release` | Read the matching release summary for the active catalogue. |
| `GET /release/index` | Download the release source index, including the process and NISP inventories. |
| `GET /release/fitsm` | Download all FitSM statements with their mapping status and editorial reasons. |
| `GET /release/plan` | Download the active workbook’s full ranked lexical release plan as UTF-8 TSV. Its outcome is `SUPPORTED`, `INSUFFICIENT_EVIDENCE` or `UNADJUDICATED`. Returns `404` if no verified plan matches. |
| `GET /release/decisions` | Download the editorial decisions with endpoint quotations and reasons as UTF-8 TSV. |
| `GET /` | Latest persisted preparation, or `204` if none exists. |
| `GET /{id}` | Exact persisted status and progress. |
| `POST /{id}/advance` | Advance one bounded batch with the pinned provider configuration. No request body. |
| `GET /{id}/outcomes?outcome=SOURCE_CONFLICT&offset=0&limit=25` | Read saved decisions and evidence. |

The progress DTO includes `id`, `catalogueRevision`, `definitionFingerprint`, `providerId`, `modelFingerprint`, `policyFingerprint`, `sourceRoots`, `perSource`, `status`, `totalPairs`, `completedPairs`, `reusedPairs`, `skippedPublishedPairs`, `skippedInsufficientPairs`, `logicalRequests`, `lastError` and `outcomeCounts`. Status is `READY`, `RUNNING`, `FAILED` or `COMPLETE`. Completion concerns the planned pairs, not every possible catalogue relationship.

`POST /api/proposals/from-prepared` accepts `{preparationId, hypothesisId, catalogueRevision}` in the existing selected repository/workspace context. The returned proposal includes `preparedHypothesis`. When preview combines several preparations, use the hypothesis's own `preparationId`, not the aggregate focus ID.

`POST /api/analysis/preview` adds the optional `preparedFocus` channel. A component reached through that graph has `retrievalProvenance: "PREPARED_RELATION"`, `architectureCandidate: true`, and a null local score. The separate `relationships` channel continues to describe recorded assertions.

## Persistence and operations

The existing application database stores preparations and indexed pair outcomes. Short transactions claim and checkpoint a batch. A claim token fences late workers after takeover; committed checkpoints are idempotent. A failed request keeps its pending pair subset available for retry.

The retained source identity and full endpoint/context fingerprints prevent stale evidence reuse. A source revision change still permits reuse of an unchanged pair when all relevant content, definition and configuration fingerprints match; changed or new nodes participate in new candidate planning. No project-specific filtering is cached in the shared graph.

The generation identity describes the configured provider/model and plugin settings. It cannot detect a remote server replacing weights behind an unchanged model name and endpoint. Give a changed served model a new configured identity when its earlier assessments should no longer be reused.

Preparation records are classified as rebuildable catalogue data. A portable backup can rebuild them from retained inputs and a configured provider. An explicitly imported project proposal owns a copy of its evidence; accepting that proposal must not depend on the continued existence of the preparation cache. Restore compatibility remains governed by the existing supported-owner/database matrix.

See [progressive analysis](PROGRESSIVE_CATALOGUE_ANALYSIS.md) for preview configuration and [verification](../testing/progressive-catalogue-analysis.md) for exercised paths and measurement boundaries.
