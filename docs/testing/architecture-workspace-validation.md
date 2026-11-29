# Architecture workspace validation

This change implements the view recommendations on top of PR #1620. It adds a
live requirement workspace, readable shared diagrams, evidence perspectives,
saved-version comparisons and a reproducible component benchmark. The parent
analysis pipeline remains the source of the admitted candidates and evidence.

## Delivered behavior

| Recommendation | Implementation | Verification |
|---|---|---|
| Keep requirement and architecture visible together | One existing requirement input beside the live diagram on desktop; stacked layout and navigation controls on small screens; normal layout restored when live mode is disabled | Native English/German scenarios at 390, 781 and 1180 px; application chrome integration at 390, 1024 and 1366 px |
| Make dense views readable | Initial readable framing, layer navigation, search and focus in live, Explorer and saved-workbench views; explicit whole-scene fit remains available | Shared camera contracts, native screen-space text and retained-selection checks, complete snapshot/print contracts |
| Answer evidence questions | Overview, open assessments and conditional relationships use the same admitted projection in Tree, Graph and Layers | Pure projection and native interaction contracts, including unknown versus zero and literal conditions |
| Explain saved-version changes | Explicit earlier baseline from the same requirement, workspace and branch; concrete element, directed relationship, score and analysis-basis differences | Java comparison guard, pure saved-perspective contracts and native saved-page tests |
| Inspect affected requirements consistently | Shared Graph Explorer, explicit enriched queries from a selected origin and proven equivalent checkpoint, source return and focus restoration | Published/unpublished revision, cold entry and mismatch tests; completed-result invalidation and history restoration |
| Measure rather than assume usability | Retained Flood fixture, five documented operator tasks and a 20/80/300-input browser benchmark | Three task answers automated, 36 measured component samples; remaining operator tasks explicitly unmeasured |

Perspective changes do not start a model call. The live scheduler and selected
sub-taxonomy boundary are preserved. Prepared relationships remain proposals;
an applicability condition does not imply approval. A pending or completed
proposal import cannot be submitted again by switching perspectives. Leaving
the authoritative source revokes its displayed evidence and navigation links.

The preview response carries the admission service's `publishedCheckpoint`
boolean. A Git parent SHA alone cannot authorize an impact handoff from an
unpublished semantic revision. Saved analyses require the recorded model binding
to prove publication and agree with the snapshot's repository, workspace, branch
and commit. This proof adds no typing or perspective request. On persisted
browser-history restoration, the saved page reacquires its authorized data and
selection while retaining the separate unsaved version form.

## Local verification

These are completed local Maven-owned runs; they do not assert a hosted CI
result. Counts from overlapping suites are intentionally not added together.

| Run | Result | Scope |
|---|---:|---|
| Integrated JavaScript contracts before final review | 330 passed | 328 selected callbacks plus two source-ownership checks: preview model, Graph/Impact Map, lifecycle, evidence, localization and workbench contracts |
| Integrated native browser callbacks before final review | 145 passed | Analysis UX, shared diagrams, saved evidence perspectives and cold checkpoint handoff |
| Final correction unit contracts through `JavascriptContractTest` | 235 passed | UX state recovery, saved evidence, shared diagram, requirement promotion and draft startup |
| Final correction native browser callbacks | 41 passed | Shared diagram, saved layer navigation and print, saved evidence and persisted-history reauthorization |
| Final correction Java/adoption tests | 23 passed | 14 admission-model cases, eight preview-controller cases and the existing unsaved-form/stale-read adoption contract |
| `SharedApplicationChromeBrowserIT` | 61 passed | Real Thymeleaf application chrome at existing desktop/tablet/mobile viewport assertions |
| `TaxonomyDesignTokenContractTest` | 2 passed | Shared view integration and design contracts |
| Focused `PortfolioAnalysisCoverageRegressionTest` methods | 2 passed | Same-requirement comparison and rejection of a sibling requirement baseline |
| Component benchmark through `JavascriptContractTest` | 1 passed | Six cases, each with one fresh-context sample and five warm remounts |

The two ownership-scope reviews found and prompted regressions for cold Graph
entry, completed-result invalidation, localized/current-entity saved links,
duplicate pending imports, saved-evidence revocation and basis-only comparison
wording. Their fix reviews approved those changes. The native run above also
includes the final cleanup of detached import controls.

The whole-branch review then identified the unpublished-revision checkpoint
ambiguity, missing saved-workbench layer control and persisted-history recovery.
The final correction selections reproduce those failures and exercise their
repairs. The history case uses persisted lifecycle events inside Chromium with
controlled server replies, including newly revoked snapshot access; it does not
claim that an ordinary headless Back navigation entered the browser cache.

## Measured rendering

The [raw result](benchmarks/2026-11-29-architecture-workspace.json) was captured
at `2026-11-29T23:20:27.807Z` with Chromium 149.0.7827.55, Playwright 1.61.1 and
Node 24.22.3 on Linux x64 / AMD EPYC 9V74. The [benchmark procedure][procedure]
defines the timer boundaries, provenance, assertions and reproduction command.

| Viewport | Input elements | Displayed cards | First-context render, ms | Warm median, ms | Warm maximum, ms |
|---|---:|---:|---:|---:|---:|
| 1280 × 900 | 20 | 20 | 137.9 | 52.8 | 58.9 |
| 1280 × 900 | 80 | 80 | 82.8 | 52.1 | 63.7 |
| 1280 × 900 | 300 | 80 | 85.6 | 53.5 | 55.6 |
| 390 × 844 | 20 | 20 | 61.5 | 60.1 | 60.4 |
| 390 × 844 | 80 | 80 | 91.6 | 49.5 | 52.4 |
| 390 × 844 | 300 | 80 | 84.4 | 54.5 | 63.6 |

Each fresh sample starts after dependencies are loaded. Warm values describe
five destroy/remount cycles in that case's page, not five independent machines.
The measurements include browser scheduling and an intervening paint opportunity.
There is no timing pass/fail threshold and these observations are not a latency
guarantee. Initial framing and layer navigation expose a visible title at
approximately 12 CSS px or larger. Whole-scene fit intentionally trades text
size for seeing all cards.

The 300-input case exercises the existing 80-card display limit. It is not a
claim that 300 cards are drawn or normally returned by the live preview endpoint.
Transport, retrieval, precomputation, inference, complete application startup
and end-to-end typing latency are outside this component measurement.

The final measurement ran on a clean, committed source tree. The raw record
retains its Git revision and identical before/after working-tree digests, with
zero changed files. All six renderer source assets are individually digest-bound
and their hashes match the implementation being delivered; the record also
binds the packaged D3 and Bootstrap assets. The retained result and this report
were updated after the measurement, without changing those renderer assets.

## External comparison limits

No timed operator session in Archi, LeanIX, Bizzdesign, Sparx or Lucid was run.
The documented tasks make a later comparison reproducible, but do not establish
competitive parity. Saved-version and export operator durations are likewise
unmeasured here; their documented procedures link to the existing application
and export contracts. Architecture quality and end-to-end model latency need
separate representative workload evaluation.

[procedure]: architecture-view-benchmark.md
