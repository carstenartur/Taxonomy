# GitHub Architecture Document Implementation Plan

**Goal:** Open a selected TaxDSL file from a GitHub repository subdirectory through a reviewed editor workflow.

**Architecture:** Add one bounded preview service/controller and reuse the existing DSL editor adoption and commit paths. Keep repository-wide Git synchronization and internal DSL storage unchanged.

**Tech Stack:** Java 25, Spring, existing server-side credentials, browser JavaScript and Maven-owned tests.

**Spec:** `docs/superpowers/specs/2026-12-13-github-architecture-document-design.md`

## Global constraints

- Explicit local repository authorization and remote credential target binding.
- Private case material stays outside this public application repository.
- No token entry, persistence or URL transport in the browser.
- No implicit commit, materialization, Git sync configuration or remote write.
- Preserve existing local drafts unless the user explicitly adopts a fresh preview.

## Review focus

- A configured token must never read another private repository on a caller's behalf.
- An upstream redirect or oversized/chunked response must not escape request limits.
- A malformed UTF-8 blob, symlink or traversal path must fail before editor adoption.
- A local draft or repository context changed after preview must invalidate adoption.
- Branch names containing slashes must not be interpreted as a file path.

## Tasks

- [x] Implement and test the bounded GitHub preview service and controller, including authorization and target binding.
- [x] Add the explicit GUI action, preview/provenance display, guarded adoption, localization and Maven-owned JavaScript tests.
- [x] Run focused Java and GUI contract tests; review the combined change independently; fix material findings.
- [ ] Commit the generic feature and open a reviewable pull request with precise validation evidence.

## Execution record

The user authorized implementation after reviewing the proposed reference-project
design. The native developer selected a fresh shallow checkout and the branch
`feat/github-architecture-workspaces`. Backend and frontend implementation are
delegated with disjoint file ownership. Verification is coordinated to avoid
concurrent Maven writes to the same build directories.

## Verification at implementation handoff

- Workspace focus: 82 tests passed, including streaming HTTP limits, redirects,
  UTF-8/blob integrity, credential binding and existing sync regression cases.
- App authorization contract: 9 tests passed; the 20-module reactor compiled.
- UI contracts: 141 tests passed across the new document-open suite and existing
  editor read/command-feedback suites. A fixture CustomEvent incompatibility was
  corrected after an observed failure; the domain-error expectation was retained.
- Independent review: one case-insensitive `.git` normalization mismatch was
  corrected and regression-covered; no unresolved P1/P2 finding.
- Native browser suite: four cases added using the production template, scripts
  and CodeMirror with HTTP stubs. Local execution was blocked by a missing browser
  binary and an explicit HTTP 403 download restriction. These cases are registered
  for the existing CI browser job; no successful native-browser run is claimed.

The focused checks do not replace the required repository CI or demonstrate an
end-to-end read of a private repository from a deployed application.
