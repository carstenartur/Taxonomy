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

- [ ] Add failing behavioral regressions for the Review Focus and exact timing/duplication contract.
- [ ] Implement boundary/composition scheduling and shared checkbox/disclosure state.
- [ ] Retain same-context provisional display while clearing stale assessment/action authority; preserve source fences and scroll/focus.
- [ ] Run selected JS regressions, inspect failures, commit only owned files and report.

## Task 2: Discoverable control, browser verification and delivery

**Files:** `taxonomy-app/src/main/resources/templates/index.html`, EN/DE messages, optional focused CSS, `.github/scripts/analysis-ux.browser.test.mjs`, `docs/dev/PROGRESSIVE_CATALOGUE_ANALYSIS.md`.

- [ ] Add the visible, accessible checkbox and concise bilingual hint beside the requirement input.
- [ ] Exercise EN/DE native input, tree updates, retained display, caret and responsive layout with the real template/scripts.
- [ ] Run existing Maven JS ownership gate, inspect screenshots, and obtain an independent scoped review.
- [ ] Update existing PR #1620 with one bounded feature increment and current verification. Preserve the dedicated checkout; inspect current CI without unrelated changes or redundant builds.
