# Prepared Catalogue Relationships Implementation Plan

> **For agentic workers:** Use superpowers:subagent-driven-development for the bounded implementation tasks and independent review. Execute the user's approved design without another approval gate.

**Goal:** Persist evidence-backed catalogue relationship hypotheses, use them for bounded candidate expansion, and ground them in requirement-specific assessment.

**Architecture:** A catalogue-owned preparation store and deterministic pair generator feed a provider-backed batch use case. Immutable hypothesis DTOs are frozen into candidate cohorts and consumed by preview and relation routing. Existing project review remains the explicit promotion boundary.

**Tech Stack:** Java 25, Maven, Spring Boot, JPA, existing Flyway/database support, existing LLM gateways and JavaScript UI.

**Spec:** `docs/superpowers/specs/2026-11-29-prepared-catalogue-relations-design.md`

## Global Constraints

- Java 25 and the existing Maven reactor; no new database, model runtime, or frontend framework.
- Catalogue-only shared preparation; no project, branch or requirement data in shared model input or persisted hypotheses.
- Exact retained DE/EN evidence, admitted relation directions/types, explicit conditions, model/policy/source fingerprints.
- No generative calls in preview/startup. Explicit admin preparation with bounded logical requests and resumable checkpoints.
- Strict selected roots and project overrides before expansion and projection. No invented numeric score for graph-only candidates.
- Freeze selected hypotheses before assessment; retain original requirement quote and sameClaim verification.
- No automatic promotion to project edges. Reuse existing proposal review with preserved evidence and conditions.
- Keep meaningful tests in Maven and changes below 10,000 added/deleted lines.

## Review Focus

- A graph-only neighbor with no textual score remains an assessable component and has its ancestors restored.
- A rejected project edge, changed catalogue byte, or excluded root never reappears through the prepared graph.
- A crashed/concurrent batch cannot publish stale, duplicate or unoffered model results; failed requests remain visible.
- A continuation/worker uses the frozen hypotheses after the current preparation changes, including source-only to FULL extension.
- A generic catalogue excerpt cannot satisfy an original-requirement quote or convert a conditional possibility into a mandatory edge.

## Task 1: Catalogue preparation contracts, persistence and pair selection

**Files:** New focused classes under `taxonomy-knowledge/src/main/java/com/taxonomy/catalog/relations/`; DTOs under `taxonomy-domain/src/main/java/com/taxonomy/dto/`; catalogue-only capture in `CatalogueSnapshotService`; portable schema migration and backup inventory in `taxonomy-app`; corresponding knowledge/app tests.

**Interfaces:** Produce `PreparedRelationGraph` with immutable `Hypothesis` and `Evidence` records and a bounded `Focus` record for preview/cohort reuse. Each hypothesis includes stable identity, directed endpoints (code + UUID), type, exact evidence, conditions, rationale and generation provenance. Produce a catalogue-only capture method and `CatalogueRelationPreparationStore` with create/read/claim/checkpoint/read-current operations, plus a deterministic `CatalogueRelationCandidates` selector. Publish exact signatures in the task report before dependent implementation starts.

- [x] Write failing tests for invented evidence, illegal directions, stale source fingerprints, and completed-pair reuse.
- [x] Implement catalogue-only retained capture without consulting architecture rows or mutable taxonomy projections.
- [x] Implement typed pair selection from bilingual descriptions/hierarchy, using bounded lexical/local semantic retrieval, filtering allowed targets before limits. Preserve full source evidence.
- [x] Implement versioned durable preparation/checkpoints, immutable graph read model, short claim transactions and concurrency handling. Preserve negative/source-conflict outcomes.
- [x] Add portable schema/backup classification, verify real persistence/restart behavior and focused existing catalogue regressions.
- [x] Commit owned files and report exact API plus red/green evidence.

## Task 2: Provider preparation and explicit proposal import

**Files:** New focused classes under `taxonomy-analysis/src/main/java/com/taxonomy/analysis/catalogue/`; existing relation proposal services/controllers in knowledge; corresponding tests. Do not modify preview/routing files owned by Task 3.

**Consumes:** Task 1 capture, pair plan, evidence DTO and store APIs.
**Produces:** Administrator start/status/advance API with one bounded, durable model batch per advance. Existing proposal workflow gains explicit preparation/hypothesis import with source identity verification and complete evidence retention.

- [x] Write failing protocol/HTTP tests for valid conditional proposals, missing endpoints, hallucinated excerpts, duplicate/trailing JSON and unsupported types.
- [x] Build bounded prompts from offered pairs, original DE/EN descriptions and hierarchy context; use existing LlmService binding and prompt budget. Require explicit supported/unsupported/insufficient/conflicting outcomes.
- [x] Implement start/read/advance with provider/config pinning, logical admission counts, lease/checkpoint recovery and failure status. Model calls happen outside transactions.
- [x] Reuse unchanged pair results across source generation changes only when their full dependency/model/policy fingerprint matches; changed/new nodes still participate in candidate selection.
- [x] Import a selected prepared hypothesis into authorized existing proposal review; preserve provenance/evidence/conditions on read and accepted project output, without automatic acceptance.
- [x] Exercise a real local OpenAI-compatible HTTP fixture, retry/resume and no-extra-call reuse; commit owned files and report.

## Task 3: Preview expansion and frozen focused relation assessment

**Files:** `RetainedCataloguePreview`, `CataloguePreviewRelationIndex`, `CatalogueAnalysisPreview`, `CandidateCohort`, candidate admission/use cases, `RequirementRelationSearch`, protocol/distribution/work plan, continuation and cluster consumers; corresponding Java tests. Do not modify Task 1 store or Task 2 preparation files without coordinating the contract.

**Consumes:** Task 1 immutable current graph and focus DTO.
**Produces:** Separate prepared-hypothesis preview channel, retrieval provenance for graph-only nodes, bounded expanded cohorts, and frozen hints used by inline/durable relation routes.

- [x] Write failing tests for missing lexical neighbor, ancestor restoration, caps, root/profile restrictions and project rejection override.
- [x] Expand once before final cohort limits, preserving direct retrieval and no synthesized score. Filter prepared edges by exact admitted project context and recorded assertions.
- [x] Freeze selected hypotheses with candidate IDs; carry through source-only/FULL continuation, cluster plan and backup JSON with absent-field compatibility.
- [x] Use one typed directed route selector for availability, work counts, intents and worker reconstruction. Prioritize covered sources and retain direct-candidate fallback for uncovered sources.
- [x] Add prepared evidence to scoped model input while preserving SOURCES, NAVIGATE grounding, original quote checks and strict VERIFY/sameClaim.
- [x] Verify frozen replay after live graph changes, incomplete coverage/progress and fallback semantics; commit owned files and report.

## Task 4: User flow, integration verification and delivery

**Files:** Existing relation/preview templates and JavaScript, EN/DE messages, developer/testing docs and focused UI/integration tests.

- [x] Add preparation progress/budget/resume controls to the existing relation area, honoring current authorization and CSRF conventions.
- [x] Present prepared hypotheses and evidence distinctly from recorded edges; graph-only components are usable without displaying a fabricated score.
- [x] Exercise real catalogue examples and a representative requirement through preparation, preview and focused assessment. Report measured counts/latencies and fixture limitations accurately.
- [x] Run targeted Java/Maven, JS/browser and migration/backup gates; perform independent whole-change review and resolve material findings.
- [x] Update the existing feature PR with reviewable commits, concrete behavior, verification and limitations; inspect resulting checks and address attributable failures.

## Execution notes

The feature checkout is already isolated from the user's main working copy. Current main was merged locally before implementation. Independent files may be implemented concurrently once Task 1 contracts are published; shared Maven reactor writes remain serialized. This follows the active parallel-delegation instruction while avoiding file/build conflicts. Root coordinates shared DTO ownership, review and integration.
