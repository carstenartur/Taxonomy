# UI ergonomics correction plan

> **For agentic workers:** Use the existing Maven/JUnit JavaScript and browser owners. Keep independent fixes in disjoint files; review the combined change before publication.

**Goal:** Correct the concrete interaction, contrast, focus and localization defects identified in the December 3 ergonomics review.

**Architecture:** Reuse the existing analysis start plan, requirement evidence model, translation resources and browser fixtures. Keep source authority and review decisions unchanged. Improve the presentation and navigation of those existing states.

**Tech Stack:** Java 25, Maven, Spring/Thymeleaf, browser JavaScript, Bootstrap, JUnit-owned JavaScript and Playwright callbacks.

**Spec:** The reviewed findings and acceptance criteria in the current conversation, approved for implementation by the user. This plan records the implementation scope in the repository.

## Global constraints

- All verification remains runnable through Maven locally.
- Preserve role, workspace, version and snapshot authority, partial results and pending drafts.
- Opening a view or status must not initiate model work.
- Keep German and English behavior equivalent.
- Do not change analysis algorithms or impose an untested new page layout.
- Reproduce material behavioral defects before fixing them; use existing tests and real browser DOM where appropriate.

## Review focus

- Edited text while a run is paused, cancelled or unresolved must advertise the actual next action.
- A historical snapshot viewed alongside a newer requirement must not acquire authority over the current version.
- A delayed response must not steal focus after the user moves elsewhere.
- Dark/light resting, hover, focus and active button states must remain readable.
- Progress updates must preserve important announcements without repeating timer ticks.

## Task 1: Analysis guidance and progress

**Files:** `taxonomy-app/src/main/resources/static/js/core/taxonomy-analysis-guidance.js`, `taxonomy-analysis-progress.js`, `taxonomy-analysis-recovery.js`, relevant existing JavaScript tests.

**Interfaces:** Consume the existing `TaxonomyAnalysisRecovery.startPlan` and retained question/evidence types. Preserve all public entry points.

- [x] Reproduce incorrect OBSERVE labeling and broad live-region updates in existing fixtures.
- [x] Derive guidance, action visibility and label from the existing plan; use semantic author-question evidence where available and neutral guidance for technical uncertainty.
- [x] Restrict live announcements to deduplicated significant state transitions, keeping detailed progress readable.
- [x] Verify focused callbacks through the Maven JUnit owner and report the exact sources.

## Task 2: Contrast and localized graph headings

**Files:** `taxonomy-app/src/main/resources/static/css/taxonomy-ergonomics.css`, `static/js/shared/taxonomy-graph.js`, `i18n/messages*.properties`, existing contrast/localization tests.

**Interfaces:** Reuse Bootstrap button variables and existing translation keys; preserve safe text escaping.

- [x] Reproduce the outline-button contrast failure with computed browser styles.
- [x] Define theme-appropriate button colors and states without light-only overrides breaking dark mode.
- [x] Localize direct/indirect impact headings and render optional symbols independently of escaped text.
- [x] Verify contrast states and DE/EN output using the existing Maven-owned tests.

## Task 3: Saved requirement tasks and snapshot focus

**Files:** `taxonomy-app/src/main/resources/static/js/portfolio/requirement-detail.js`, relevant existing saved-evidence and relation-confidence tests.

**Interfaces:** Consume current requirement and selected authorized snapshot separately; preserve route and scope helpers.

- [x] Reproduce focus loss and ambiguous task context for current V2 with selected S1 to V1.
- [x] Preserve keyboard focus during snapshot-list replacement without stealing focus after delayed reads.
- [x] Render actionable tasks with explicit version/snapshot context using existing section targets and authorization.
- [x] Verify historical/current cases, actionable links and delayed focus behavior.

## Task 4: Local navigation and embedded landmarks

**Files:** `taxonomy-app/src/main/resources/templates/index.html`, `templates/architecture-workbench.html`, `static/js/versioning/taxonomy-versions.js`, `static/js/shared/taxonomy-utils.js`, and inventoried browser callbacks.

**Interfaces:** Preserve existing subview activation functions and links; use accessible local navigation with current-state indication.

- [x] Verify initial and switched architecture/version subviews and embedded/standalone landmarks.
- [x] Add meaningful local targets/current-state semantics and label associated panels.
- [x] Use a section for embedded workbench content while preserving the standalone main landmark.
- [x] Verify real DOM navigation and existing navigation workflows.

## Integration and verification

- [x] Run the existing Maven JUnit nonbrowser contract suite and affected browser callbacks.
- [x] Run relevant Java/template contract tests if required by changed templates.
- [x] Inspect browser screenshots for light/dark layouts and affected views.
- [x] Obtain an independent review, resolve material findings, and record any unexecuted checks accurately.
Publication: use a focused pull request; merge only with the required checks and existing authorization satisfied.

## Implementation decisions

- Architecture and version subviews use manually activated tabs. Arrow keys move focus; Enter or Space changes the selected view. Moving focus alone performs no view load.
- Retained cancellation status remains readable after the wording changes or is cleared. Workspace and execution ownership still apply; adopting a result, retrying and refreshing keep their wording guards. A new run requires an explicit action and valid input.
- An unresolved current-analysis pointer produces a neutral verification task. An authorized historical snapshot does not establish analysis coverage for the current version.
- Outline buttons inherit Bootstrap's theme variables for both text and filled states. The permanently dark Export popup declares its own theme.
- A pre-existing mobile diagram test now waits for the existing camera animation to satisfy its original visibility and readable-size assertion, instead of sampling before the transition completes.

## Independent review

The reviewer requested three corrections: exercise the real cancelled/empty recovery plan, retain a task for unresolved current-analysis references, and announce an unconfirmed cancellation separately from a lost status connection. The final regression run covers these corrections and the existing scope guards.

## Local verification

- Full Maven-owned JavaScript contract selection: **4,068 passed**, no failures, errors or skipped callbacks.
- Affected Chromium component selection: **259 passed**, no failures, errors or skipped callbacks. Sources: `subview-navigation`, `analysis-ux`, `analysis-navigation`, `application-chrome`, `architecture-diagram`, `saved-evidence-perspectives`, and `architecture-source-lens`.
- Selected Java/template contracts: **25 passed**. The reactor compiled application and test sources with Java 25. The final repeat disables the local Maven build cache because restored test-phase reactor entries lack the sibling JARs required for dependency resolution.
- Light/dark outline controls and the Export popup were inspected visually. The existing browser checks cover normal, hover, focus, active and checked states.
- Browser runtime for these local component checks: Chromium **149.0.7827.0**, selected explicitly; the repository's default runtime pin is unchanged. Bootstrap **5.3.9** came from the pinned Maven WebJar.
- This is component/regression evidence. A full production deployment, real-provider analysis run and manual screen-reader audit were not part of this change.

All JavaScript outcomes were scheduled by `JavascriptContractTest` through Maven; no new test runner or CI-only verification path was added.
