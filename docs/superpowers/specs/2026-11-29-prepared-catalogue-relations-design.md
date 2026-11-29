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
