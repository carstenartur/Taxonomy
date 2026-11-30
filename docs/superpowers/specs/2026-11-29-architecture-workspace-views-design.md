# Architecture workspace and evidence perspectives

## Goal and authorization

Implement all improvements from the view competitiveness assessment: keep requirement editing and live architecture together, make dense diagrams readable, offer question-driven evidence perspectives, bring Graph Explorer onto the shared interaction surface, and provide reproducible task and performance evidence. The user approved this scope with “Kannst du alle empfohlenen Verbesserungen umsetzen?”. This is a follow-up to PR #1620 at `927bbb8`. During implementation that parent was externally squash-merged as `af0c519`, with the identical source tree; the separate follow-up now targets `main`.

## User experience

When live preview is enabled, the analysis page presents a dedicated workspace with the requirement controls and live architecture side by side on wide screens. The normal taxonomy/results area remains accessible. On narrow screens, the requirement remains immediately before the preview with compact help and expandable evidence sections. Keep the existing input, action, preview, source and status identities and their accessibility relationships. Keep Analyze/Copilot usable at existing tested viewport sizes.

Shared diagrams open at a readable scale. If fitting the complete scene would make titles smaller than 12 CSS pixels, frame a relevant card instead, with explicit full-scene Fit and taxonomy-layer navigation. The 80-node impact-map display limit stays visible and separate from candidate counts. Camera movement must not change selection, evidence, model identity or source authority. Existing snapshot printing retains complete geometry.

The live preview offers overview, open-assessment and conditional-relationship perspectives across Tree/Graph/Layers, derived from the same immutable admitted projection. Assessment status is typed, never inferred from translated text or a numeric score. Conditional views retain exact conditions and sources; missing metadata is unknown. Switching perspectives does not invoke a model or network request. Same-context text edits revoke assessments; a source/scope change revokes all evidence.

Saved requirement analyses offer questions about open assessments, conditional relationships and changes against a selected earlier snapshot. Changes show concrete added/removed elements and directed relationships and typed assessment changes, plus differences in taxonomy/prompt/provider basis. Baselines must belong to the same authorized requirement, project, workspace and branch. Both server and client enforce this. Affected-requirement navigation uses the existing scoped enriched failure-impact query and exposes incomplete correlation honestly.

Graph Explorer uses the shared diagram toolbar, search, selection, focus, inspector, camera and layer layout. Its node/edge adapter preserves traversal distance separately from relevance, original relationship direction, exact selected revision, origin semantics and node/edge provenance. A synthetic display-only origin has unknown relevance and membership. Inspection never launches a new query implicitly. Graph/Table and page changes suspend/resume one viewer; invalidation destroys it. An explicit return restores the source route without bypassing an unsaved-change guard.

## Boundaries

No new frontend framework, model, approximate score or relationship is introduced. No generative call is added to typing or perspective selection. Selected sub-taxonomies and all stale-response/source fences remain authoritative. Existing IDs and table fallback are preserved where consumer tests use them. Persist only presentation preferences, never evidence or authority.

The benchmark exercises the real shared renderers using retained catalogue/model fixtures at small, medium and bounded stress sizes. Record input, admitted and displayed counts; measure actual readable text and render/interaction latency. Do not label synthetic transport latency as endpoint or model performance. Document repeatable find/explain, impact, pending-review, version-difference and export tasks. Public competitor documentation and parser/import validation are not hands-on product task results; commercial comparisons remain explicitly unmeasured unless an actual accessible installation is exercised.

## Acceptance evidence

- Existing source/lifecycle/authority contract suites remain green.
- Native browser checks at desktop and mobile sizes show requirement and preview proximity, visible primary actions, readable initial diagram titles, reachable distant layers, exact edge evidence and stable camera across refreshes.
- Graph Explorer preserves direction, null/zero distinctions, origin handling, query provenance, navigation guards and table fallback.
- Snapshot comparison rejects cross-requirement IDs and stale context; filters retain unknown and incomplete states.
- The repeatable task benchmark produces machine-readable measured results and human-readable instructions without invented competitor rankings.
- Independent review and Maven-owned focused tests precede a separate, reviewable follow-up PR below 10,000 changed lines. No merge or deployment is included.
