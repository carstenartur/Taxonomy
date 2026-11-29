# Live Decision Preview Implementation Plan

> **For agentic workers:** Use the existing subagent-driven-development workflow for the UI controller task and a focused independent review. The requested mode extends the already authorized preview; no further approval gate is needed.

**Goal:** Show a provisional decision tree while writing, refreshing at committed word/sentence boundaries through a visible optional control.

**Architecture:** Keep `taxonomy-analysis-preview.js` as the owner of disclosure state, scoped request lifetime and rendering. The new control mirrors that disclosure. Its scheduler flushes at boundaries, debounces other edits and retains a clearly stale same-context display while invalidating action authority.

**Tech Stack:** Existing Java 25/Maven application, vanilla JavaScript, existing scoped preview API and native-browser fixtures.

**Spec:** `docs/superpowers/specs/2026-11-29-live-decision-preview-design.md`

## Global Constraints

- No new runtime, framework, database, generative preview calls or automatic provider opt-in.
- Default off; live disclosure and checkbox agree. Ordinary debounce 300 ms; preview starts no more frequently than 150 ms.
- Selected roots and account/project/model source identities remain authoritative. Saved analysis remains separate.
- Do not submit composition intermediates. Never render a superseded reply as current.
- Preserve useful display during same-context updates; clear it on authority/source changes and blank input.

## Review Focus

- A trailing space has the same trimmed request key but must flush a pending word.
- Retained DOM must not expose usable stale import/refine buttons or old assessed labels.
- A response completing after a project/root/role switch must not restore prior evidence.
- IME completion, mobile line breaks and paste must not depend on keydown availability.
- Checkbox, manual disclosure, pending timers, background refinement and keyboard focus must remain coherent.

## Task 1: Scoped live scheduler and authority

**Files:** `taxonomy-app/src/main/resources/static/js/core/taxonomy-analysis-preview.js`; behavioral tests in `taxonomy-app/src/test/js/ux-state-recovery.cjs`.

**Interfaces:** Optional checkbox `analysisPreviewLive` with explanatory element `analysisPreviewLiveHint`; existing `analysisPreview`, API and lifecycle interfaces remain. Translation keys `analysis.preview.live`, `analysis.preview.liveHint`, `analysis.preview.updating` are owned by root.

- [x] Add failing behavioral regressions for the Review Focus and exact timing/duplication contract.
- [x] Implement boundary/composition scheduling and shared checkbox/disclosure state.
- [x] Retain same-context provisional display while clearing stale assessment/action authority; preserve source fences and scroll/focus.
- [x] Run selected JS regressions, inspect failures, commit only owned files and report.

## Task 2: Discoverable control, browser verification and delivery

**Files:** `taxonomy-app/src/main/resources/templates/index.html`, EN/DE messages, optional focused CSS, `.github/scripts/analysis-ux.browser.test.mjs`, `docs/dev/PROGRESSIVE_CATALOGUE_ANALYSIS.md`.

- [x] Add the visible, accessible checkbox and concise bilingual hint beside the requirement input.
- [x] Exercise EN/DE native input, tree updates, retained display, caret and responsive layout with the real template/scripts.
- [x] Run existing Maven JS ownership gate, inspect screenshots, and obtain an independent scoped review.
- [x] Prepare the bounded increment and current verification for existing PR #1620. Preserve the dedicated checkout and publish its exact tested tree; inspect current CI without unrelated changes or redundant builds.

## Verified result

The final gate passed 190 Maven-owned JavaScript cases and 12 native-browser cases. A delayed disclosure event race was reproduced, repaired and independently reviewed; the UX file now passes 114 cases. The separately reviewed prior CI inventory repair passes all 36 architecture rules. Four further integration cases verify the repaired API descriptions and workload instrumentation through the real child application. See `docs/testing/progressive-catalogue-analysis.md` for the exact checks and model/latency limits. Delivery targets the existing feature branch and PR; it does not merge or deploy the application.
