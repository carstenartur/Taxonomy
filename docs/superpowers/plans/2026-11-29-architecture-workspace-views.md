# Architecture workspace and evidence perspectives — implementation plan

**Goal:** Implement the approved view improvements on top of PR #1620 with evidence-preserving interactions and measurable usability.

**Architecture:** Extend the existing shared SVG engine/Impact Map, adapt Graph Explorer to it, derive live perspectives in the immutable preview model, and use existing requirement-scoped snapshot APIs for saved perspectives. Keep Maven as test owner.

**Spec:** `docs/superpowers/specs/2026-11-29-architecture-workspace-views-design.md`.

## Global constraints

- Work on `feature/architecture-workspace-views`, initially based on `927bbb8`. The parent was externally squash-merged during implementation as `af0c519`, with an identical source tree; replay the new feature work onto that `main` base. Do not merge this follow-up.
- Preserve current IDs, source guards, zero/unknown semantics, sub-taxonomy bounds and typing scheduling. No new generative work on typing/filter changes.
- One owner per edited file. Independent implementation can proceed in parallel only within the ownership table; shared interface changes are communicated before consumption. Root owns integration, locale files, index template, source registration and workflow changes. Serialize Maven executions.
- Evidence/docs use the new plan-scoped SDD workspace, not the previous task ledger. Keep changed lines below 10,000.

## Task 1 — Shared readable diagram surface

Own `shared/architecture-diagram.js`, `shared/taxonomy-impact-map.js`, `css/taxonomy-impact-map.css`, and their two existing contract test files. Add opt-in readable framing and frame-by-node/layer controls, compact preview geometry and scale-aware captions without replacing interaction targets. Keep explicit full Fit and snapshot print geometry. Add Explorer presentation through `{explorer:true, originCode, onUseAsOrigin?}` on `TaxonomyImpactMap.render`. Preserve supplied null scores, hop distance and evidence; no preview/local-match labels or implicit global selection publication. Public return remains `{diagram, update, setActive, destroy}`. Prove camera/lifecycle/evidence contracts with focused tests.

## Task 2 — Graph Explorer adapter and navigation

Own `shared/taxonomy-graph.js`, Graph-specific tests in `ux-state-recovery.cjs`, design-token contract and saved-graph screenshot assertions. Replace only the force renderer with the shared Impact Map Explorer presentation from Task 1. Preserve Graph/Table fallback and evidence tuple guards. Add explicit affected-requirement entry and source return, honoring asynchronous `activatePage` guards. Suspend on hidden route/table; destroy before invalidation/replacement. Report needed locale keys to root. Root changes Graph page full width and removes its contradictory default draft context badge.

## Task 3 — Saved evidence questions and baseline comparison

Own `portfolio/requirement-detail.js`, an optional small dedicated saved-perspective module and its tests, requirement-detail template/CSS if needed, plus `PortfolioAnalysisPersistenceService` and focused same-requirement diff tests. Add readable open/conditional/changes question controls near saved architecture; compare against a requirement-scoped selected baseline and display concrete differences and basis changes. Unknown metadata and partial reports remain explicit. Affected-requirement action delegates to Task 2's scoped Graph entry from a selected/current saved element. Add server same-requirement check and client request/context identity fences. Existing request/generation/context infrastructure is authoritative. No arbitrary snapshot IDs from a URL/preset are trusted. Report locale/source-registration requirements to root.

## Task 4 — Integrated live requirement workspace and perspectives

Root owns `index.html`, `taxonomy.css`, EN/DE messages, `core/taxonomy-preview-model.js`, `core/taxonomy-analysis-preview.js`, model/UX tests and script registration. Keep one input and one live view; use a stable workspace placement that is accessible and restores the normal analysis/taxonomy layout when disabled. Compact descriptive text into help/evidence details. Add pure overview/open/conditional projections, typed review status and counts/unknown notes; all presentations use the same result. Add affected-requirement action through the Graph adapter when an origin is selected. Changes live on the saved analysis page with an honest saved-baseline entry point, not a fabricated local diff.

## Task 5 — Reproducible user-task and performance evidence

Reuse existing browser harnesses and retained flood fixtures; add a bounded fixture/helper and measured results under the new SDD workspace. Exercise representative 20/80/300-input cases with admitted/displayed counts, screen-space readability, layer/search/focus interactions and exact evidence. Document the five task procedures, independent oracle, provenance and measured/unmeasured dimensions. Use the existing benchmark/scenario infrastructure; no second framework. Register any new JS test source with Maven. Inspect a retained Archi install only if safe and useful; do not invent comparative timings or scores.

## Task 6 — Integration, review and publication

Run meaningful Maven-owned contracts and native usability checks (pinned browser) plus focused Java snapshot diff tests. Review each major ownership scope and one final entire diff; fix verified issues. Because the parent was externally merged during implementation, remove the provisional stacked-PR branch-filter expansion and publish a separate PR directly against `main`. Preserve all existing verification gates and assertions. Include exact measured evidence and clearly stated external comparison limits. Verify hosted checks for the final head. Leave this follow-up unmerged.
