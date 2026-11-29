# Prepared catalogue relationships

## Approved goal

Prepare additional, evidence-backed, directed relationship hypotheses from the retained bilingual catalogue before interactive analysis. Reuse them to find otherwise missed candidates and to focus requirement-specific relation assessment. Preserve fast preview, chosen sub-taxonomies, project decisions, and strict requirement evidence. The user approved this design in the conversation on 2026-11-29.

## Boundaries

- Java 25 and the existing Maven reactor; no new database, model runtime, or frontend framework.
- The source is an immutable retained catalogue generation, including its definition and DE/EN fields. Project architecture content, branch decisions and user requirements never enter the shared preparation.
- A prepared hypothesis is not a recorded architecture assertion. Keep separate API/UI channels and provenance. Similarity proposes pairs; it never proves a relationship.
- Allowed direction and relation type come from the catalogue definition and the admitted project profile. A hierarchy edge does not imply CONTAINS or inherited functional relationships.
- Use the existing LLM/provider, prompt-budget and proposal-review infrastructure. No generative calls during preview or automatic application startup.
- Preparation is explicitly started by an authorized administrator and advanced in bounded, durable batches. The UI reports progress and logical model requests. A failed/unfinished batch does not publish invented results or silently skip work.
- Evidence must be exact excerpts of named retained fields, with both endpoints supported. Conditions and source-quality findings survive storage and presentation. Model scores are not calibrated probabilities.
- A catalogue/configuration change cannot silently reuse stale evidence. A running analysis freezes its selected hypothesis payload, independent of later preparation changes.
- Selected roots and project rejections apply before neighbor expansion and again before relation projection. Expand before the candidate cohort is frozen.
- Keep direct all-depth retrieval; add a bounded one-hop neighborhood with explicit retrieval provenance and no invented local score. Use prepared typed pairs first and direct-candidate fallback for uncovered sources; do not declare broad coverage from a sparse graph.
- Ground generic hypotheses in the original requirement before strict VERIFY. Preserve original requirement quote checks, conditions/necessity and sameClaim verification.
- Keep changes reviewable below 10,000 added/deleted lines. Do not merge or modify unrelated PRs. Sync this feature branch with current main as needed.

## Architecture

Knowledge owns immutable catalogue-only capture, candidate pair generation, durable preparation state/results, evidence validation and bounded adjacency. Analysis owns the provider-driven preparation protocol and its administrator API. The existing preview/admission code consumes the prepared graph, and the existing requirement relation engine consumes frozen hints. Existing project proposal review imports a selected hypothesis explicitly with its evidence link and conditions.

The durable preparation is a resumable sequence of deterministic candidate pairs. A short transaction claims a batch and records a logical request admission; model I/O happens outside the database transaction; a second short transaction publishes validated outcomes under that claim. A generation may expose its completed hypotheses while still partial. Failed, unsupported and inconsistent pairs remain distinguishable. Successful checkpoints are idempotent. Content fingerprints make unchanged pair results reusable when rebuilding a changed catalogue; new or modified inputs are still searched for new candidates.

## User flow

An administrator opens catalogue relationship preparation from the existing relation area, chooses a bounded request budget and optionally source roots, creates or resumes a preparation, and sees counts/status/errors. Ordinary preview reads available prepared hypotheses without waiting for preparation. It labels graph-found candidates and suggested relationships. Users can inspect evidence and explicitly send a hypothesis through the existing project proposal review.

## Acceptance evidence

Meaningful Maven tests cover real storage/lease behavior, literal evidence validation, deterministic candidate selection, stale generations, root/profile/project rejection filtering, graph-only neighbors, frozen replay and exact requirement grounding. A real local OpenAI-compatible HTTP fixture exercises the preparation protocol and verifies reuse without additional calls; it is explicitly not a live vLLM quality or GPU latency benchmark. Browser/JS checks cover EN/DE status, evidence rendering and error recovery. Measure warm retrieval and logical relation-call reduction separately from model quality and complete architecture latency.

## Reviewed dependency inventory

The [usage-contract run for `2eb3736`](https://github.com/carstenartur/Taxonomy/actions/runs/46287859037) passed the usage-accounting suites and 35 architecture rules, but its exact dependency inventory still described the earlier implementation. Review of the ten reported edges found the service and input-record dependencies below. All package names start with `com.taxonomy.`; counts are distinct source/target class pairs, including nested records.

| From package | To package | Count | Reviewed purpose |
| --- | --- | ---: | --- |
| analysis.catalogue | catalog.provenance | 0 → 1 | `PrepareCatalogueRelationsUseCase` reads the immutable generation identity returned by catalogue capture. |
| analysis.catalogue | catalog.relations | 0 → 11 | The preparation use case, protocol and administrator controller consume the knowledge-owned candidate, claim, preparation and decision records; the protocol invokes the canonical evidence validator. |
| analysis.catalogue | catalog.snapshot | 0 → 5 | The use case captures catalogue-only snapshots through `CatalogueSnapshotService`; the protocol reads their retained nodes and named fields. |
| analysis.cluster | catalog.snapshot | 28 → 29 | `DurableClusterAnalysisExecution` reads frozen `RootCatalogueSnapshot.Node` codes to validate admitted candidate membership. |
| analysis.relations | relations.service | 2 → 6 | `RelationSearchDistribution`, `RelationTargetRoutes` and `RelationWorkPlan` reuse `RelationCompatibilityMatrix`; `RequirementRelationSearch` also checks the admitted profile restriction. |
| analysis.usecase | catalog.snapshot | 13 → 21 | Preview and candidate admission use the same bounded relationship index and its selection records; `PreviewAdmission` carries its public project-relation input record. |
| analysis.usecase | workspace.service | 10 → 11 | Candidate admission receives the existing authorized `WorkspaceContext` to bind the exact model and catalogue source. |
| composition.analysis | analysis.usecase | 5 → 6 | `SelectedArchitectureAdmissionModel` returns the combined `PreviewAdmission` binding and project assertions. |
| composition.analysis | catalog.snapshot | 0 → 1 | The composition adapter maps exact TaxDSL assertions to the public `ProjectRelation` input record, including source/target root and UUID identity. |
| relations.service | workspace.service | 85 → 86 | `PreparedCatalogueProposalImportService` accepts `RepositoryContext` for explicit project-local proposal review. |

These entries follow the existing Analysis → Knowledge/Workspace service boundaries and the composition adapter's existing catalogue-definition and editor readers. They introduce no module dependency or reverse dependency. Knowledge continues to own catalogue persistence and validation, and Workspace continues to own authorization and repository identity. No unused coupling was found; moving the public input records solely to conceal their measured edges would add an unrelated refactor.

Only these ten baseline entries are updated. Context classification, exact matchers, forbidden-dependency rules and all other inventory values remain unchanged. The ONNX REST integration test separately expects `CATALOGUE_HYBRID`, the method emitted when local semantic scores participate in lexical/semantic fusion; its pinned catalogue, requirement-sensitive rankings and scored-architecture assertions remain in place.

Verification on 2026-11-29: the focused Java 25 Maven reactor (`-pl taxonomy-app -am -Dtest=ArchitectureContextDependencyRatchetTest -Dsurefire.failIfNoSpecifiedTests=false test`) passed all **36 tests, zero failures, errors or skips**. Test compilation included the updated ONNX class. The model bundle was not provisioned locally, so its real-model execution remains a CI check; no model download was requested.
