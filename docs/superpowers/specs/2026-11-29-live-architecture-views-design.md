# Live architecture views

## Intent and authorization

The user asks to implement the proposed extension beyond the decision tree and fix the red existing PR. The agreed next increment is a live architecture graph and layer view sharing the provisional model, with a general live-preview label. Existing lists already cover recorded/prepared relationships. Portfolio matrices, authoring DSL and exports describe saved project state and remain later explicitly scoped consumers; they are not silently repurposed by typing.

## Approach

Use the existing `TaxonomyImpactMap` adapter and shared `TaxonomyArchitectureDiagram` SVG engine. Add a preview presentation mode and an in-place adapter update operation. Reuse the existing keyed component cards for Layers. A small immutable preview projection supplies the tree, cards, graph and relation lists from one admitted response and text generation.

Directly writing preview scores to `currentArchView` would authorize saved-analysis actions and mislabel local matches as assessed relevance. A separate SVG renderer would duplicate existing layout, keyboard and viewport work. The chosen source adapter keeps current assessed views compatible and gives the provisional source its own presentation and lifetime.

## Contract

- Keep the existing 150 ms actual-start limit, 300 ms ordinary debounce, IME protection, selected roots and source/account fences. View changes make no API/provider request.
- General switch copy: EN `Live preview while typing`; DE `Live-Vorschau beim Schreiben`.
- Place the switch/disclosure below primary analysis commands so initial primary actions stay in the viewport. This repairs the failing native layout gates without relaxing assertions.
- Tree, Graph and Layers switch within the current preview, keeping one primary presentation visible so the tree does not push the graph out of view. Graph is the default when its existing runtime is available; otherwise Layers remains usable with an explanatory message. Controls expose their current state and scoped targets.
- All views derive from a single immutable response projection carrying source identity and text generation. Navigation ancestors remain in the tree; architecture views contain only substantive candidates. Filter relationships and hypotheses to admitted endpoints and selected roots.
- Keep `localMatchScore` (0–100), nullable `assessedRelevance` (0–1), and an assessment caption separate. A prepared-only candidate has no numeric local score and appears as unassessed, never 0% relevant. Existing source-review updates and invalidation update graph captions too.
- Graph edges retain type, direction, source kind and evidence. Recorded assertions and prepared hypotheses remain distinguishable. Equal directed triples can carry both kinds of evidence. Bidirectional assertions must have two arrowheads and explicit direction metadata.
- Graph selection and inspection stay local to the preview. They must not publish assessed-workspace selection or navigate the global Graph Explorer. No saved scores, editable DSL, portfolio data or export authority changes from typing.
- Mount once per exact source/context, update in place and retain surviving selection, zoom and node positions. Allocate positions before focus/context filtering. Removed candidates disappear; newly admitted candidates occupy free slots without moving survivors. Display existing omission counts if the shared graph cap applies.
- Same-context edits retain the old provisional display with updating status while revoking assessment/action authority. Hard clears dispose graph observers/listeners. Reopening starts a fresh source lifetime; hidden graph work is paused.
- Preserve Java/Maven ownership, existing runtime/dependencies and EN/DE accessibility. Keep the aggregate PR below 10,000 changed lines; split reviewable work if needed rather than truncate scope or weaken tests.

## Verification

Pure projection regressions cover scope, path wrappers, unscored prepared neighbors, literal evidence and stable edge identity. Adapter tests cover nullable presentation, update/lifetime, stable layout, bidirectionality and selection isolation. Controller tests cover shared generation, retained updates and hard clearing. Native EN/DE at narrow/wide sizes checks actual SVG graph, Layers, evidence inspection, caret/zoom/position retention and no extra requests on view switches. The original full-application viewport gate must pass unchanged. A scoped independent review checks the combined increment and each CI repair before publication.
