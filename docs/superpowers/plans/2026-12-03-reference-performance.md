# Reference Performance Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Execute the existing reference workflow and reduce measured retained-catalogue allocation without changing analysis results.

**Architecture:** Preserve the current analysis, model and snapshot contracts. Introduce a package-private defensive byte-array capture for already retained database payloads while continuing to verify every digest. Use the existing Maven test owners and an isolated live application for evidence.

**Tech Stack:** Java 25, Maven wrapper, Spring Boot, HSQLDB file profile, Firefox 159 through pinned Playwright 1.65.1, existing assistant completion relay. Chromium could not start in the execution environment because an AF_UNIX socket operation was denied; the application tests use ordinary Firefox execution instead.

**Spec:** `docs/superpowers/specs/2026-12-03-reference-performance-design.md`

## Global Constraints

- Keep the 64 MiB retained-input bound, sanitized failures and interrupt preservation.
- Copy caller-owned bytes before retaining or hashing them; parser and storage consumers cannot mutate retained content.
- Keep every database reference length and SHA-256 check, including warm accesses.
- Keep stream reading and its resource ownership unchanged.
- Add no production dependency and retain Maven as the verification entry point.
- Report raw samples and sample counts. Label synthetic, replayed and assistant-relay evidence separately from real model inference.

## Review Focus

- Same-length corruption after a successful read must still fail digest verification.
- Mutation of the caller's array or a parser's transfer buffer must not change retained evidence.
- Oversized inputs must fail before cloning; exact-bound and empty inputs remain supported.
- An interrupted caller must retain the interrupt flag and receive a sanitized interruption.
- Measured component savings must not be presented as whole-analysis speedups.

## Task 1: Remove redundant retained-source buffer growth

**Files:**
- Modify `taxonomy-knowledge/src/main/java/com/taxonomy/catalog/provenance/CatalogueSourceBytes.java`.
- Modify `taxonomy-knowledge/src/main/java/com/taxonomy/catalog/provenance/CatalogueSourceJournal.java`.
- Extend `taxonomy-knowledge/src/test/java/com/taxonomy/catalog/provenance/CatalogueSourceBytesTest.java`.
- Use existing `CatalogueSourceJournalIT`, `CatalogueSnapshotServiceTest`, `CataloguePreviewRelationIndexTest` and `CatalogueAnalysisPreviewControllerTest` coverage; add a targeted corruption case only if existing coverage does not exercise it.

**Interfaces:** package-private `static CatalogueSourceBytes copyOf(byte[] input) throws IOException`; existing public methods and serialized data remain unchanged.

- [x] Add behavior tests for owned bytes and digest after caller mutation, parser mutation isolation, empty/exact-limit/oversized input and interruption. Observe the missing path fail before implementation; do not add timing assertions to unit tests.
- [x] Implement the bounded owned-copy path and use it only in `CatalogueSourceJournal.verifiedBytes`; retain all existing reference validations.
- [x] Run `./mvnw -B -ntp -pl taxonomy-knowledge -am test -Dtest=CatalogueSourceBytesTest,CatalogueSnapshotServiceTest,CataloguePreviewRelationIndexTest -Dsurefire.failIfNoSpecifiedTests=false` and relevant app contracts through Maven. Record exact runtime settings and any environmental failure.
- [x] Repeat the full-workbook component comparison with raw timing/allocation samples and identical hashes. Review and commit the focused code/tests.

## Task 2: Execute and report the reference campaign

**Files:** existing `docs/testing/reference-architecture-playbook.md` and `reference-architecture-cases.json`; new `docs/qa/2026-12-03-reference-performance.md` for results.

- [x] Record baseline build and runtime identities; retain isolated catalogue/application state and exact original requirement hashes.
- [x] Exercise and report the available A–J application workflow with actual assistant-relay prompts, independent answerers and the original oracle kept separate. All three cases retain V1/S1/V2/S2; one native EA continuation retains a seventh snapshot. All seven results are partial. The report distinguishes successful operations, failed expectations and unexecuted variants.
- [x] Measure warm preview before/after under fixed conditions. Use existing Maven-owned UI contracts for recovery, focus, immutable context, partial status and exports. Preserve the complete 960-response equality check and the limits of the single JVM-pair measurement.
- [ ] **Explicitly deferred measurement:** a separate paired before/after benchmark of the architecture renderer. Native browser views and exports were inspected, but their timings do not establish renderer speed or dense-diagram performance. The original broader measurement item is retained here as unexecuted; only the measured preview and service/component paths support performance claims.
- [x] Inspect actual available result views and rendered exports. Seven snapshot sets contain 77 validated native downloads. Report unavailable consumers and unexecuted steps explicitly.
- [x] Record per-case stage, snapshots, quality findings, raw timing scope, all test outcomes and remaining limits. Submit the complete change for final review under the existing Push/PR/Merge authorization; release remains gated on that review and the current-head checks.

Execution disposition: the campaign is closed with explicit acceptance limits, not a blanket pass of the full UI/consumer matrix. The missing pre-run backup, partial architecture results, failed automatic EA synthesis, DR memory stop, remaining export/layout findings and unavailable live variants remain findings in the report. The code was externally merged as PR #1643 while the final campaign was finishing; the completed report is delivered as a documentation follow-up.

## Task 3: Avoid unused Git history in analysis admission

**Files:**
- Modify `taxonomy-workspace/src/main/java/com/taxonomy/editor/ArchitectureEditorService.java`.
- Modify `taxonomy-app/src/main/java/com/taxonomy/composition/analysis/SelectedArchitectureAdmissionModel.java`.
- Extend `taxonomy-workspace/src/test/java/com/taxonomy/editor/ArchitectureEditorServiceTest.java` and the existing admission model tests that stub the source read.
- Add an opt-in Maven-owned source-read benchmark only if needed for repeatable measurements.

**Interfaces:** public `Document readSource(RepositoryContext context, String commit, Long revision) throws IOException`; share the existing selection implementation with `read` and omit only `Document.versions` loading for the new path.

- [x] Add failing behavior tests proving that source reads never enumerate Git history, preserve the selected DSL/context/state/checkpoint/source and still reject an unreachable commit or an invalid semantic revision. Keep editor history and undo behavior tested through ordinary `read`.
- [x] Add `readSource`, sharing the existing selection body; change only the admission model's private read helper to call it. Preserve authorization, historical checkpoint lookup, workspace operation history and all source validation.
- [x] Run `./mvnw -B -ntp -pl taxonomy-workspace -am test -Dtest=ArchitectureEditorServiceTest -Dsurefire.failIfNoSpecifiedTests=false`, then the affected admission and preview app tests through Maven.
- [x] Repeat the same-head/source comparison at 1, 100 and 1,000 commits with raw samples and identical semantic outputs; keep timings informational. Review and commit the focused code/tests.

## Task 4: Correct concrete saved-result display findings

The real 35-second WQW probe stopped during node assessment. The saved `PARTIAL` snapshot carries the explicit native `TIME_LIMIT` diagnostic in `summary.errorMessage`, before any relationship search report exists. The German and English saved views showed only the raw English diagnostic. Separate computed-style and layout probes found 4.25:1 contrast for inactive detail tabs and a 3-pixel page overflow from the selected snapshot UUID at 320 CSS pixels.

- [x] Reproduce the early stop with actual model replies and preserve DE/EN initial, reload and direct-link evidence. Add a failing renderer contract using the actual diagnostic and no relationship report.
- [x] Show a localized saved-partial explanation only for an explicitly recorded partial time stop, preserve raw diagnostics, and avoid a duplicate relationship notice. Verify malformed prefixes and other statuses stay neutral.
- [x] Reuse the existing emphasized primary text color for inactive detail tabs and allow the selected snapshot identifier to wrap within its flex container.
- [x] Run the affected Maven-owned renderer/recovery contracts and independent code review. The initial 50-test run failed only the two new early-stop tests; the corrected 266-test run passed.
- [x] Package the reviewed sources and repeat native saved-snapshot browser reads with the actual retained early-stop data. All 18 DE/EN × 1280/390/320 × open/reload/direct states passed on the corrected package, with no page overflow and minimum tab contrast 12.768:1. Preserve earlier failed harness observations. Headless keyboard zoom is not counted as an actual 200/400-percent zoom test.
