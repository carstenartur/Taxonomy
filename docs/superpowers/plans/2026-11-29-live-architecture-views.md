# Live Architecture Views Implementation Plan

> **For agentic workers:** Use the established subagent-driven-development workflow. The user explicitly authorized the preceding proposed extension and red-PR repair; no additional approval gate is needed.

**Goal:** Present one live provisional architecture as a graph or layer cards, retaining truthful evidence and fixing the existing viewport regressions.

**Architecture:** An immutable preview projection is owned by the scoped preview controller. The existing impact-map source adapter gains preview presentation, update and disposal; the common SVG engine remains the single renderer. Existing keyed cards provide the layer view.

**Tech Stack:** Java 25/Maven, current vanilla JavaScript, D3/shared diagram runtime, native browser fixtures.

**Spec:** `docs/superpowers/specs/2026-11-29-live-architecture-views-design.md`

## Global Constraints

- Preserve 150 ms actual-start spacing, 300 ms debounce, source/account/root fences and no generative calls from typing or view switching.
- Keep local score 0–100, assessed relevance 0–1 or null and explicit assessment captions distinct.
- Preview selection, model and rendering must not write assessed analysis/editor/export state.
- One existing SVG engine, no dependencies or framework; EN/DE controls and keyboard access.
- Source changes dispose; same-context updates retain survivors' viewport, positions and selection.
- Keep existing tests' assertions; repair causes. Serialize Maven builds across workers.

## Review Focus

- A prepared-only unscored candidate is never presented as 0% relevant in any card, inspector, tooltip or ARIA text.
- Selection of a preview node/edge cannot change the saved analysis or active editor selection.
- Reordered scores/membership and focus toggles retain surviving positions and viewport.
- Retained text-edit display loses old assessments in both layer cards and graph; late responses cannot restore them.
- Scoped endpoints, literal evidence, bidirectional arrows and shared recorded/prepared triples retain exact meaning.

## Task 0: Repair current red CI geometry

**Owner:** CI diagnosis worker. **Files:** `templates/index.html`, minimal CSS only if evidence requires it.

- [x] Reproduce exact-head failing viewport assertions with existing native Java browser tests.
- [x] Move existing live switch/disclosure below primary commands and warnings, before secondary settings; retain IDs and tab order.
- [x] Run `SharedApplicationChromeBrowserIT` unchanged, inspect exact-head remaining failed checks, commit owned files and release template/Maven to root.

## Task 1: Persistent preview presentation in the existing diagram adapter

**Owner:** Adapter worker. **Files:** `static/js/shared/taxonomy-impact-map.js`, optional minimal `static/js/shared/architecture-diagram.js`, `.github/scripts/taxonomy-impact-map.test.mjs`, `.github/scripts/architecture-diagram.test.mjs` if engine changes.

**Interface:** `TaxonomyImpactMap.render(container, nodes, edges, {preview:true, ...existingOptions})` continues to return `diagram` and additionally returns `update(nodes, edges)` and `destroy()`. Preview nodes use existing `nodeCode`, `title`, `taxonomySheet`, `sourceOrder`, plus nullable `localMatchScore`, nullable `assessedRelevance`, `assessmentLabel`, `retrievalProvenance`. Edges use stable `id`, existing endpoint/type fields, `bidirectional`, and `previewEvidence` array; entries have `kind` (`RECORDED`/`PREPARED`), `provenance`, `status`, `rationale`, `conditions` and `evidence` (literal code/field/quote records).

- [x] Write failing adapter regressions for every nullable display surface, stable update positions/identity, preview selection isolation and retained edge evidence/direction.
- [x] Add preview-only normalization/presentation; keep assessed-mode behavior and interface compatible.
- [x] Add persistent update/dispose; use the existing diagram session and stable preview layout slots, clear stale inspector captions, and retain explicit omitted counts.
- [x] Use existing translation keys where available (`analysis.preview.localScore`, `preparedOrigin`, `reviewUnassessed`, `recordedLinks`, `preparedLinks`, `preparedConditions`). Add required new keys to the report for root-owned EN/DE bundles. Keep DOM text insertion safe.
- [x] Run focused Node tests, commit only owned files and write task-1-report.md. Do not run Maven or browser suites; root owns final combined gates.

## Task 2: Shared model, graph/layer integration and delivery

**Owner:** Root. **Files:** new `static/js/core/taxonomy-preview-model.js`, `taxonomy-analysis-preview.js`, released `templates/index.html`, EN/DE messages, minimal CSS, new `.github/scripts/analysis-preview-model.test.mjs`, existing UX/native fixtures and developer/verification docs.

**Interface:** `TaxonomyPreviewModel.create(data, {roots,sourceKey,textVersion})` returns the immutable admitted projection (`nodes`, `relationships`, `preparedFocus`, `associations`, `includedElements`, `includedRelationships`, `sourceKey`, `textVersion`). `withAssessments(model, assessments)` returns a new projection using per-code `{label,relevance}` records; missing records are unassessed. Renderer input uses Task 1's exact node/edge fields.

- [x] Add failing meaningful projection/controller tests for scope, graph-only candidates, merged evidence, exact identity and shared invalidation.
- [x] Implement the immutable projection and load it before the controller; all existing preview surfaces consume it.
- [x] Add scoped Tree/Graph/Layers controls, default graph with working fallback, general live copy and visible provisional/evidence description. Use the existing component region for Layers. Use the adapter handle's `setActive(boolean)` to queue hidden updates until Graph is selected.
- [x] Mount/update/dispose Task 1's adapter only through the controller's admitted lifetime; forward assessment updates and clears, pause hidden graph work, preserve input focus.
- [x] Extend real-template EN/DE native cases with SVG, edge evidence, view switching, stable positions/zoom and request-count checks. Preserve previous preview regressions.
- [ ] Run Maven-owned focused JS gates, native cases and required application layout gate; inspect screenshots and obtain independent review of the combined increment.
- [ ] Update docs, publish the exact tested tree to existing PR once, and verify exact-head CI. Do not merge or deploy without session authorization.
