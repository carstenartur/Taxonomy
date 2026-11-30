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
| Native shared and saved-view callbacks after final UI repairs | 41 passed | Rerun for shared diagrams, saved layer navigation and print, saved evidence and persisted-history reauthorization |
| Final correction Java/adoption tests | 23 passed | 14 admission-model cases, eight preview-controller cases and the existing unsaved-form/stale-read adoption contract |
| Complete unit inventory after CI fixture repairs | 3,848 passed | Unfiltered Maven JavaScript/ownership inventory; all 45 fixture failures reproduced before repair |
| Naming and mandatory architecture contracts | 230 passed | Five unchanged naming checks plus module graph, extraction, plugin boundary and selector synchronization |
| `SharedApplicationChromeBrowserIT` after the mobile toolbar repair | 61 passed | Entire real Thymeleaf chrome class rerun; existing desktop/tablet/mobile viewport limits retained and layer selector included in the 44 px touch-target check |
| `TaxonomyDesignTokenContractTest` | 2 passed | Shared view integration and design contracts |
| `CompleteCopilotResultUiContractTest` after the navigation-contract update | 6 passed | Snapshot selection is awaited before either destination tab is shown; both evidence-return and ordinary result routes retained |
| `SourceBootstrapBrowserContractTest` after the native-select fixture update | 33 passed | Seven snapshot-startup failures reproduced before repair; every existing source, hydration, cancellation and evidence assertion retained |
| Complete core unit batch selection with the existing CI shard profile | 331 passed | Includes the final native-select matcher correction and all 33 source-bootstrap cases; no failures, errors or skips |
| Previously blocked core feature batch selection | 469 application tests passed | The same Maven selection also passed 19 matching architecture-module cases; no failures, errors or skips in either module |
| Focused `PortfolioAnalysisCoverageRegressionTest` methods | 2 passed | Same-requirement comparison and rejection of a sibling requirement baseline |
| Native analysis UX after the high-zoom layout correction | 105 passed | Existing Chromium callbacks, including English/German live workspaces at 390, 781 and 1180 CSS px |
| Native saved-evidence cases after the CodeQL fixture repair | 8 passed | Existing saved-perspective, comparison, context and persisted-history assertions |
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

The first hosted run exposed 45 additional failures in older isolated test
fixtures: 11 lacked the native layer-selector API and 34 omitted the saved
perspective dependency that the production template already loads. The four
fixtures now model that surface and load the actual dependency; every assertion
is retained. The complete 3,848-test unit inventory passes. The naming check also
identified an original catalogue title duplicated in the new extract. Reusing
the existing reference bindings preserves all 300 resolved title/parent pairs
and passes the unchanged naming contract, with no policy exception added.

The hosted 400% profile then exposed a page-height regression after successful
analysis: 6,298 px at a 360 × 250 effective viewport exceeded the existing
25-viewport limit. The live-update instructions now live in the existing
preview help disclosure, with their text, ID and accessible description
reference preserved. The obsolete rule hiding that help text in live mode was
removed. The two-file source review approved the change without altering any
viewport, font size, assertion, threshold or default analysis-option state.

Both local canonical-profile attempts passed that layout gate at 5,853 px
(23.412 viewports). The first later crashed Chromium during the analysis-error
axe check; a Java-heap-bounded retry stalled later in the flow and was stopped.
Those are partial layout observations, not complete high-zoom profile passes.
The 105 existing native analysis UX callbacks subsequently passed. Complete
role-state acceptance is assessed by the hosted run for this PR.

The [push-triggered CodeQL scan][codeql-fixture] also found two high-severity
findings in the saved-evidence browser fixture's regex-based script removal.
That fixture now parses the checked-in template into a detached HTML document
and removes script elements structurally before mounting it and loading the
explicit test dependencies. All eight existing native cases pass with their
assertions unchanged. No CodeQL rule, baseline or policy exception was changed.
The application assets and retained renderer measurement are unchanged by this
fixture-only repair.

The later complete [browser application shard][mobile-workbench-failure] found
one mobile saved-workbench layout failure: at 390 × 844, the new layer selector
put the canvas top at 597.703125 px, exceeding the existing 590.8 px limit. The
unchanged test reproduced the exact geometry locally. Mobile toolbar gaps now
use 4 px and vertical padding 8 px, while all labels remain visible. The layer
selector also gets the same 44 px minimum height as the other touch controls.
The browser assertion now includes that selector without changing the existing
70% canvas-position or 44 px target-size limits. All 61 chrome cases and both
design-token contracts passed after the repair, followed by the 41 shared and
saved-view browser callbacks.

The [core reactor][core-contract-failure] separately found an obsolete static
source expectation for the previous single-argument snapshot-selection call.
Its replacement retains the returned element, both tab destinations and all
visible-navigation assertions, and adds an explicit selection-before-activation
order assertion. The six-test owner reproduced one failure before this update
and passed all six cases afterward. Neither repair changes a verification
policy. Aggregate coverage was skipped on that failed hosted attempt; a new
complete hosted run remains required. The renderer assets and retained timing
fixture below are unaffected by these workbench-style and test-contract repairs.

The subsequent [core run][source-bootstrap-failure] passed the six navigation
contracts and reached the next, 331-test unit batch. That batch exposed seven
snapshot cases in `SourceBootstrapBrowserContractTest`: its older VM fixture
created the layer selector without native `options`, `add`, an `Option`
constructor or the template's initial option. The workbench therefore failed
before its protected snapshot read. The unchanged 33-case owner reproduced all
seven failures locally. Its fixture now keeps option children from the actual
templates and models the native operations used by the controller. Attribute
matching distinguishes literal HTML attributes from Thymeleaf expressions.
Production code and every existing assertion are unchanged. The final local
331-test selection uses the original `ci-app-test-shards-core` profile and passes
without failures, errors or skips, including all 33 source-bootstrap cases.
The previously blocked feature selection then passes all 469 application tests
and 19 matching architecture-module tests with that same profile.

A preliminary local selection without that CI profile also admitted the
separate five-case `DatabaseSetupBrowserTest`; four cases stopped at its missing
local-driver preflight. That expanded selection is not counted as a successful
batch. The corrected selection uses the workflow's existing shard boundaries.

On the hosted `ca604887` run, all seven application shards and all six UI groups
passed. This includes all 307 browser-shard tests, the 61 chrome cases and all
six snapshot-navigation contracts. The source-bootstrap fixture was the only
remaining test failure; the final Maven lane gate failed consequently and
aggregate coverage was skipped. A complete hosted run with this fixture repair
is still required. Its renderer assets and retained measurements are unchanged.

## Measured rendering

The [raw result](benchmarks/2026-11-29-architecture-workspace.json) was captured
at `2026-11-30T00:01:58.614Z` with Chromium 149.0.7827.55, Playwright 1.61.1 and
Node 24.22.3 on Linux x64 / AMD EPYC 9V74. The [benchmark procedure][procedure]
defines the timer boundaries, provenance, assertions and reproduction command.

| Viewport | Input elements | Displayed cards | First-context render, ms | Warm median, ms | Warm maximum, ms |
|---|---:|---:|---:|---:|---:|
| 1280 × 900 | 20 | 20 | 123.5 | 54.9 | 59.6 |
| 1280 × 900 | 80 | 80 | 94.9 | 52.2 | 52.8 |
| 1280 × 900 | 300 | 80 | 91.4 | 54.1 | 59.0 |
| 390 × 844 | 20 | 20 | 67.1 | 59.3 | 60.3 |
| 390 × 844 | 80 | 80 | 83.5 | 50.9 | 52.8 |
| 390 × 844 | 300 | 80 | 128.2 | 52.8 | 54.3 |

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

The final measurement ran with the two template and stylesheet layout repairs
present but not yet committed. Its before/after working-tree manifests are
identical; no source changed during the run. All six loaded application assets
are individually digest-bound and match the delivered code, including the
corrected stylesheet. The record also binds the packaged D3 and Bootstrap
assets and the reused reference-title source. The retained result and this
report were updated after the measurement.

## External comparison limits

No timed operator session in Archi, LeanIX, Bizzdesign, Sparx or Lucid was run.
The documented tasks make a later comparison reproducible, but do not establish
competitive parity. Saved-version and export operator durations are likewise
unmeasured here; their documented procedures link to the existing application
and export contracts. Architecture quality and end-to-end model latency need
separate representative workload evaluation.

[procedure]: architecture-view-benchmark.md

[codeql-fixture]: https://github.com/carstenartur/Taxonomy/actions/runs/46326653860/job/141546896548

[mobile-workbench-failure]: https://github.com/carstenartur/Taxonomy/actions/runs/46327559059/job/141550102591
[core-contract-failure]: https://github.com/carstenartur/Taxonomy/actions/runs/46327559059/job/141550052551
[source-bootstrap-failure]: https://github.com/carstenartur/Taxonomy/actions/runs/46332186968/job/141564485823
