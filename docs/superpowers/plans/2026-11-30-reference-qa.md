# Reference architecture QA implementation plan

> For agentic workers: use the existing execution and debugging workflows. The user has authorized the complete review, defect correction and reusable test script; routine implementation decisions do not require another approval.

**Goal:** Exercise real requirement intake, analysis, refinement, saved architecture views and exports against independent public reference cases; correct reproduced defects and retain reusable acceptance criteria.

**Architecture:** Use the complete production catalogue and a separately running packaged application on the pinned baseline. The existing `InteractiveCompletionRelay` transports actual prompts to an isolated assistant responder; reference criteria are withheld from that responder. Use normal authenticated browser and HTTP interfaces, immutable snapshots and the existing Maven tests.

**Tech stack:** Java 25, Maven, Spring Boot, HSQLDB file profile, Chromium/Playwright for the live inspection, LibreOffice and Poppler for independent rendering.

**Spec:** User request dated 2026-11-30; reusable case specification and acceptance script in `docs/testing/reference-architecture-playbook.md`.

## Global constraints

- Pin the baseline to `d507868c077b077e9fc76dcc34901583a866bf5d`; record the tested fix commit separately.
- Retain the complete catalogue, original requirement versions, actual prompts/responses, operation identities, snapshots and timings.
- Do not inject scores, successful states, reference graphs or view HTML into the live application.
- Do not describe assistant relay timings as vLLM inference performance.
- Evaluate explicit standard versions and implemented profiles; no unsupported certification claim.
- Reuse Maven and existing product modules; scratch session tooling is not a new production dependency.
- Test semantic defects with focused regression cases before fixing them; visually recheck presentation changes.

## Review focus

1. A short or ambiguous requirement must retain unknown decisions instead of acquiring invented obligations.
2. A completed job with missing evidence must explain what exists and what the user should do next.
3. A refined version must be the version analyzed and exported, while its original stays retrievable.
4. Every view/export must identify the same snapshot, directed relationships and evidence scope.
5. Mobile, long labels, sparse graphs and empty results must retain readable controls and useful guidance.

## Tasks

- [x] Recover reusable local tooling and create an isolated current-main worktree.
- [x] Build the current packaged application with all six feature modules and the external Mermaid plugin.
- [x] Define independent public reference cases, explicit assumptions, required functions and forbidden unsupported additions.
- [ ] Run fresh live sessions through initial analysis, refinement/adoption and final analysis; measure stage and endpoint waiting times.
- [ ] Inspect all applicable saved-result views, responsive layouts, guidance, accessible control names and export formats.
- [ ] Reproduce each finding, identify its cause, add the smallest meaningful regression and fix it.
- [ ] Repeat affected live actions and render actual document exports; compare functional coverage and directed relationships to each reference.
- [ ] Run the relevant native Maven verification and one independent final code review.
- [ ] Publish a reviewable PR and deliver the reusable test script plus measured findings and limitations.

## Evidence ledger

- Baseline build: offline Maven reactor package, 20 modules successful, 22.038 seconds. Tests intentionally deferred to the verification tasks; this is build evidence only.
- Environment: initial workspace disk full; isolated worktree and runtime moved to available local space without deleting historical QA evidence.
- Runtime choices: one application, private file database, complete catalogue, no mock/replay, local embeddings disabled. Record processor/heap settings with performance evidence.

## Added finding: exact progress for a persisted requirement analysis

The live WQW-001 baseline still displayed `0 / 1` completed passes after more than ten minutes. Its existing authorized `/api/analysis-runs` observation already contained 103 assessed catalogue nodes, 782 excluded nodes, 1,687 open nodes and the active `CR-1038` request. The requirement Copilot did not consume this observation. Pass completion is not node, relationship or call progress.

The reserved snapshot UUID exists only in the executing worker until snapshot persistence. A running job item therefore cannot be safely joined to a live run using its final `snapshotId`; requirement/version/time matching is ambiguous when separate forced jobs analyze the same version.

- [x] Reproduce the missing binding with a regression that compares progress provenance against the real persisted job/item/attempt before snapshot persistence, including retry and independent-job cases.
- [x] Add optional `portfolioJobId`, `portfolioItemId` and `portfolioAttempt` to analysis provenance, retaining historical constructors and JSON compatibility. Populate them from the admitted WorkItem without a schema migration.
- [x] Add a separate passive requirement progress module. Read only the existing authorized observation endpoint and require an exact project/requirement/version/job/item/attempt match. Never infer missing or ambiguous bindings.
- [x] Show observed phases, current node, catalogue coverage, relationship work and logical assessment-call counts in German/English. Do not turn model relevance scores or budgets into completion percentages or provider-usage measurements.
- [x] Bound polling; fence stale responses and workspace/operation changes; stop on terminal operations, authorization failure and page departure. Preserve only previously matched observations as explicitly labelled last observations.
- [x] Run executable browser-module regressions and an independent targeted review: 32 progress tests and 277 integrated JavaScript tests pass. The review reproduced and then verified fixes for selected-source scoping, sequence preservation through missing observations, external authorization failure, terminal aborts and explicit waiting/error phases.
- [x] Complete the focused native regressions: 8 ProjectRequirementAnalysisService tests, 14 AnalysisProgressRegistry tests, 9 AnalysisProgressController tests and 32 JavaScript contract cases all pass in the Maven reactor (63 cases, no failures/errors, 49.596 seconds, completed 2026-11-30 04:45:23 UTC).
- [x] Inspect the integrated production view. The R3 desktop and 390-pixel mobile browser show an exactly bound current node, catalogue counts, active calls and elapsed observation time. Historical active runs without the new binding retain honest unavailable detail. Local live observations do not become durable checkpoints through this UI change.

Verification resource limits were material: the initial 384 MiB Maven compile was interrupted after prolonged test compilation (exit 130); a 768 MiB Maven retry compiled successfully but received an external SIGKILL when its 600 MiB Spring test JVM started (exit 137). Neither attempt is a passing test result. The final successful run reused the completed compilation with a 192 MiB Maven parent and a 600 MiB test JVM, each limited to two processors. The initial backend RED assertion, the review's JavaScript RED cases and each resource-limited attempt remain separate from the final GREEN log in the QA evidence directory.

## Live-run recovery and additional verified corrections

- The initial WQW analysis and the first three-case attempt were externally killed before snapshot completion. The second interruption occurred without concurrent Maven work, so Maven concurrency alone does not explain the failures. Both attempts are retained as interrupted; neither counts as a completed reference case.
- The application now runs with a 320 MiB Java heap, bounded direct/metaspace/code-cache settings and three normal portfolio workers. The assistant relay has a 32 MiB heap. The browser opens only for each QA command and is released while idle; browser commands have a separate watchdog and process observations. These are test-environment settings, not changes to production defaults.
- Copilot completion counts now require actual completed analysis results. Both an unstarted cancelled item and the interrupted WQW item retain zero completed passes. The focused native run passed 38 tests.
- Resume uncertainty and an in-flight cancellation retain the mutation lock independently of an older or newly polled operation state. The independent reviewer reran both original race reproductions and all 122 focused JavaScript cases successfully; a related combined run passed 225 cases.
- The actual R3 browser confirmed disabled competing analysis controls during execution, German routine status messages, exact progress binding, and no horizontal page overflow at 390 pixels.
- Diagram fitting and view-switch scroll isolation have focused regressions (92 cases) and related coverage (564 cases). A Chromium target crash during the first live fit probe remains separately recorded. A stepwise real-browser retest completed in 3.354 seconds with no page errors: fit took 50 ms and all subsequent geometry reads took 1–4 ms. This does not support a deterministic fit/observer loop; no speculative source change was added for that crash.

Overlapping test totals above describe separate executions and must not be summed as unique tests. Final reference quality, refinement/adoption, saved-result visual review, exports and end-to-end timings remain pending until their real outcomes are recorded.

## Presentation findings from the live relationship phase

The real DR-001 relationship observation at 05:41:56 UTC exposed the internal `RELATION_SEARCH` marker as a catalogue-node label and displayed a 29-minute run as `1746 s`. The 390-pixel screenshot also showed only the first three of the six requirement tabs until the user scrolled the tab strip sideways; the page itself had no horizontal overflow.

The source now omits the internal marker, avoids a dangling source/target arrow, formats observed elapsed time in seconds/minutes/hours, and lets the six requirement tabs wrap. The existing 32 progress regressions still pass. A separate read-only review covered 21 observable presentation boundaries. The rebuilt package was compared byte-for-byte with the changed frontend resources and the analysis feature artifact. Actual desktop and 390-pixel browser inspection confirmed the explicit restart label and disclosure, all six visible navigation destinations, no horizontal page overflow, and no browser errors. Live elapsed/relation formatting remains subject to the new run's actual progress states.

## Reproduced long-running claim failure

All three R3 analyses ended without a snapshot after roughly 35 minutes (`FAILED`, zero completed passes). The application and relay remained healthy; 190 actual R3 completion requests were delivered. The exact error was `409 CONFLICT: Operation no longer owns its execution claim`. `AnalysisContinuationStore` used a fixed 35-minute claim even though the normal runtime guard was configured for three hours. This is separate from the earlier external process kills.

The claim now follows the configured analysis limit plus the existing five-minute settlement reserve. It remains a fixed, bounded admission deadline; default behavior, cancellation, expiry and successor-token fences are retained. The native RED reproduces the real error with a 36-minute-aged claim under a configured three-hour runtime; the focused GREEN covers 65 cases without failures. This is regression evidence, not yet a successful full reference run.

The terminal failure also exposed a normal-start no-op: with unchanged inputs and `force=false`, the enabled full-analysis button returned the same failed idempotent operation. The UI now offers a clearly labelled new analysis for failed/cancelled executions without any usable snapshot, describes the additional calls/time/costs, and sends `force=true` only on that deliberate click. Existing uncertainty, cancellation and in-flight locks remain in force. Eleven new regression failures were reproduced before the fix; the focused run now passes 133 tests. Reusing uncertain or incompatible journal answers was not introduced. Fresh model work and the failed attempts will be accounted for separately.

R4 started on the rebuilt application at 07:48 UTC. The WQW case exercised the explicit restart button and created a distinct operation; a browser harness response observer missed the request because of its URL suffix, so the existing operation was reconciled read-only instead of submitting it twice. Its new-cycle start uses the observed server job creation timestamp, with no invented first-feedback duration. The other two cases were started through the ordinary API and acknowledged in 201 ms and 173 ms. All three retained their original intake and failed-attempt evidence. Full architecture completion, refinement/adoption, reference comparison, and actual exported-artifact validation remain pending.

## R9 continuation after execution-environment loss

The user explicitly requested another attempt. The published R8 tree is restored at `afa6442568e6547a666e93feb77cf2f098cc2c4b`. Evidence checkpoint v7 is immutable and remains the authority for historical results; its database/runtime and pending source changes were not retained. The next run uses new project/operation identities and fresh model responses. Historical elapsed time remains in the ledger.

- [x] Reconstruct and regression-test precise source-version labels and conditional OTHER-answer controls. R9: 100 focused/adjacent Node cases and four standalone contracts pass; independent source review passed; actual rebuilt UI verification remains separate.
- [x] Reconstruct versioned reformulation guidance that keeps delegated architectural decisions out of stakeholder questions, preserving frozen v3 behavior. R9: 53 analysis tests and 39 application tests pass; v4 retains question identities, full bounded evidence and independent analysis fingerprints. The original v3 resources remain byte-identical. New model-output quality remains to be assessed on fresh workflows.
- [x] Reproduce and fix SVG foreign-edge/caption and Visio same-column/card collisions, retaining editable connectors and relationship evidence. R9: 144 affected native tests passed; the final four-unit SVG caption spacing then passed all 16 SVG/routing tests in both edge orders. Independent source/geometry review passed; regenerated fixture inspected visually. Actual rebuilt HTTP exports remain a separate acceptance step.
- [x] Rebuild through Maven on Java 25, then verify fixes independently before starting inference.
- [x] Establish an application-supported backup/export or coherent stopped-state checkpoint and verify a restore before the first long run. Keep transient credentials out of the evidence deliverable.
- [ ] Start fresh reference workflows, retaining the complete production catalogue and explicit quality/termination conditions; do not treat resource/budget termination as successful completion.
- [ ] Complete requirements refinement, adoption, final architecture, actual view/export review and reference/standards assessment for all three cases.

Ruling: independent source areas may be implemented in parallel with exclusive file ownership; root alone owns Git integration and JVM/runtime scheduling. This minimizes recovery time without concurrent edits to shared files or concurrent heavy JVM workloads.

## R9 second interruption and concrete follow-up

The last retained application response before another runtime loss was at 19:20:24 UTC. Its exact cause and termination time are unknown. A verified online database checkpoint captured at 19:15:42–19:15:48 UTC had already been saved with exact runnable artifacts. The retained database was reopened through ordinary HSQLDB startup at 19:31 UTC, without changing job states or lease timestamps. Authenticated recovery GETs for all three original jobs returned HTTP 200 but correctly refused takeover while the old fixed claims remained valid. The runtime was stopped normally at 19:36:25 UTC before native verification. These cases still have no S1 or S2.

The following work is authorized by the original instruction to improve observed weaknesses:

- Replace long static liveness for newly admitted local analyses with a short, renewable, token-fenced lease while retaining the immutable maximum execution deadline. Existing NULL/legacy and distributed claims keep their admitted semantics. Renewal must not mutate semantic checkpoint revisions. An expired worker must not publish or fail an item; preserve normal explicit uncertain-call recovery. The native RED reproduced late completion after expiry before any observation revoked the old claim (one expected failure).
- Preserve typed ownership of new clarification questions. Internal endpoint refinement stays in architecture evidence. Known architecture-owned decisions must not enter the requirement-author questionnaire; unknown historical ownership stays visible. Retain the original question, evidence and historical proposals. Fresh strict prompts/schemas are versioned and historical contracts remain readable. Native RED reproduced both the catalogue-refinement leak and architecture-owner leak (two expected failures in five cases).
- Review bounded conditional root/wrapper navigation. A composite exchange must retain separately validated decisions, ordinary scheduling order, explicit retries and exact durable provenance. Existing physical-exchange budget units remain unchanged; logical visits remain coverage. An accepted wrapper becomes ordinary evidence only at its existing scheduled turn. Legacy admissions stay on the prior protocol. The first schema RED failed as expected. A model-quality/speed comparison is required before claiming a runtime benefit.
- Portfolio cards identify requirement/version and count actual retained results from complete item rows. Running cards remain indeterminate; empty or incomplete terminal jobs omit percentages; 100 percent requires every item to have a result. Permission-dependent recovery guidance uses the existing permission check. Root reran 276 focused Node cases successfully; actual restored-job desktop/mobile candidates passed with no page overflow or browser errors. Published source is distinct from the packaged R9 runtime.

Heavy JVM work remains sequential. Root owns Git, runtime lifecycle and native gates; source agents have explicit nonoverlapping ownership and coordinate their narrow protocol/store seams. Future fresh admissions after a changed provider artifact receive new identities; the interrupted R9 journal is never silently rebound to new code. All failed attempts and the original intake clock remain recorded.

### Verified source for the R10 attempt

The final focused native reactor passed 331 analysis cases, 20 portfolio cases and 16 restore migration cases. Its one mail failure came from an additional architecture-owned fixture row placed in an adjacent test that asserts an exact catalogue count. Moving that row into the intended author-question regression changed only the test fixture; the subsequent focused MailAnalysisProcessorTest run passed all 15 cases on 2026-11-30 at 20:14:14 UTC. The failed run remains in the evidence. The final combined frontend gate passed 305 cases with no failures or skips. These are scoped regression gates, not a claim that the entire repository test suite was run.

Independent reviews reproduced and then verified blocked-heartbeat isolation, late-worker settlement fencing, incomplete composite response rejection, zero-provider-attempt derived evidence accounting, exact persisted proof binding, and preservation of typed question ownership in local and cluster reconstruction. New local claims renew every 25 seconds under a 120-second liveness lease and the immutable admitted maximum deadline. Existing static claims remain unchanged.

R10 must package this verified source, attest the executable and feature resources, reopen the original database normally, and explicitly cancel the interrupted original operations before admitting new operations under the changed provider artifact. The original requirement IDs, text hashes and intake/campaign clocks remain authoritative. No R10 architecture quality, live speed improvement, S1/S2 completion or end-to-end duration is established by these source gates.

### CI follow-up and retained R10 recovery (1 December)

The user approved repairing and integrating PR #1622, resolving the remaining security finding, completing the three reference workflows and investigating Maven cache reuse. The follow-up keeps the existing acceptance limits and historical exchange-profile coverage.

- Empty-snapshot navigation now constructs a same-origin URL from the trusted application prefix and matched numeric identities. Real bootstrap tests include a `/projects` ingress collision, central/private scope pins and mismatched response identities. Local Fit retains both 16-pixel gutters; the real browser gate still requires at least 14 pixels.
- The authored scenario responder follows conditional root/wrapper navigation and current question ownership across extraction, ordinary navigation, paired navigation and verification. Separate verification, exact claim counts, negative decisions and call limits are unchanged. Historical ownership-off requests retain their old wire shape. Both ownership regressions failed before correction.
- The JavaScript registry includes the existing polling tests. Current Workbench evidence requires actual v4 exports while historical v3 tests remain. PostgreSQL histories include V69/V70 without migration SQL changes. Browser fixtures use the visible Other choice, deferred offer initialization and current job headings. Three README labels match recorded exporter output (`is realized by`). The standalone Mermaid test declares its Jackson annotation dependency; restore code uses Hibernate's replacement snake-case strategy.
- Fresh native Maven verification completed 80 tooling/JavaScript cases and 34 scenario playback cases with no failures. Related Node architecture suites completed 271 cases. Separately, 24 Workbench, eight driver-outcome, three Copilot UI and 141 module-graph cases passed; their enclosing build then exhausted its explicitly limited 600 MiB heap in the mandatory module-extraction gate. A local Spring showcase attempt was killed with signal 9 and is not a passing build. Full hosted, browser, database, installed-product and CodeQL gates remain required before merge.
- The observed hosted packaging job restored wrapper, dependency and module-output archives. It recorded 18 module lookups, four found entries and 14 missing checksums, consistent with the changed domain dependency chain. This is one job, not a general hit-rate estimate. The summary now separates cached executions from ordinary plugin skips and exposes lookup, miss and disable counts. Cache eligibility and publication policy are unchanged.

R10's last original assistant response was delivered at 21:04:39 UTC; observer heartbeats thereafter did not establish responder availability. Isolated responders resumed with the same model/effort and transport identity. During the interrupted local Spring check the execution environment stalled and the application lost settlement authority. At 23:07:57 UTC the ordinary API accepted four selected technical retries per original item and resumed the persisted Copilot orchestrations. Accepted answers, genuine open requirement decisions, original versions, prior attempts and elapsed time remain. No database states or lease timestamps were edited.

Runtime qualification: the first native compile regenerated and staged the independent Mermaid plugin before the ordinary package phase. Its staged SHA-256 changed from `b7faa507eac85568184c2ac3ed4002a744c011f9a74c765a770fbe95c806ef10` to `42d71d4550d0a732b0127321b662905cb0436286843adfa84dbf71d565beb97e`; all other retained artifacts matched. Unchanged source does not prove byte equivalence. Later checks disable staging and verify artifact hashes before/after execution. A new attested runtime is required before final export acceptance. At this source checkpoint none of the three cases has completed S1/refinement/S2 acceptance; no live architecture-quality or end-to-end performance conclusion is claimed.

### Second CI findings and isolated runtime restoration

Hosted checks on published head `8011d58bb8ca3221857fb44324ebe95297784c11` completed both Spring-context shards, all three database platforms, installed-product interoperability, full plugin packaging, Docker, constrained Kubernetes, documentation screenshots, security scanning and push CodeQL successfully. The remaining failures were investigated from their actual job logs; the aggregate Maven failure is not a separate passing gate.

- Four analysis test files still assumed the old owner projection, scalar query, default scheduler or diagnostic-text length. They now assert the current nine-field lease projection and single fresh state/deadline/lease read, compare cached and uncached executions under the same explicitly selected fair-intent scheduler, and distinguish an actual prepared prompt from its bounded diagnostic copy. Exact SQL counts, prompt/evidence ordering, call counts and the 8,192-character diagnostic cap remain. The focused native run passed 31 tests with no failures, errors or skips at 23:34:16 UTC. After the subsequent compact-instruction change, the same 31 tests passed again on the combined final source at 00:15:56 UTC on 1 December (13.035 seconds including the guard), with unchanged monitored runtime artifact hashes.
- The passive browser proof classifier still expected the old truncated job-ID heading. It now binds the actual requirement/human-version/status heading and full job/project/provider details to the original completed job response. All original-request, source, scope, lifecycle, history and error-veto checks remain. The two classifier suites passed 614 cases; the three actual browser cases passed with the repository-pinned Playwright 1.61.1 and Chrome 149.0.7827.55. Attempts using shared Playwright 1.62.1 did not observe the required page-departure evidence and remain failed attempts; no lifecycle predicate was relaxed.
- Native application-browser checks still assumed numeric progress during active work, immediate loading of deferred reformulation offers and horizontal scrolling of tabs that intentionally wrap. Their corrected contracts retain exact result counts, terminal percentages, real loading completion, all six readable/unobscured destinations and unchanged document scroll. Actual 390-pixel measurements confirmed four German and three English tab rows. Extending native arrow-key traversal exposed a real empty Decisions pane: focus and selection were correct, but its existing localized empty state had never been initialized. One `renderDecisions()` call in initial rendering fixes that omission. The unchanged strict pane, focus, selection, Home/End and scroll checks then passed all 22 selected native browser cases (18 shared-chrome and four layout cases), with no failures, errors or skips, on Chrome/ChromeDriver 149.0.7827.55. Separate existing JavaScript runs passed 57 progress cases and 75 initialization/version/reformulation cases; all eight saved-evidence browser cases also passed with the pinned Playwright/browser pair, including selected mappings, revoked snapshots, late responses and context changes. The earlier 192 MiB test-compilation failure and intermediate four pane timeouts remain recorded. Full hosted browser acceptance is still required.
- The full scenario exposed a real relation request of 16,517 characters against the unchanged 16,000-character ceiling. A captured, relation-only instruction variant removes duplicated guidance while preserving the entire input JSON, strict schema, question ownership and separate verification. The reproduced request is now 15,990 characters. Nine historical policy fingerprints remain exact, and saved full/owned/unowned variants retain their original contracts. Independent review found and corrected a custom-template schema-detection edge; regression coverage also exercises actual paired root/wrapper journal replay and its zero-attempt derived evidence. The final native gate passed 163 cases with no failures, errors or skips at 23:52:40 UTC. The full hosted scenario remains required on the next published head.
- Push CodeQL's JavaScript SARIF includes the `js/xss-through-exception` rule and reports no result for it on this head. This supports the repair of finding #360 on the branch; closure of the existing main-branch alert still requires verification after integration. Other SARIF results are not described as absent.
- The newer packaging job completed in 45.045 seconds. It restored both dependency and build-output archives, with 18 lookups, three found entries, 15 missing checksums, four explicitly disabled projects and 32 actual cached plugin executions. No restore rejection was observed. This is a second concrete job observation, not evidence of a general cache hit rate or a proven invalidation bug. Local reference runners explicitly disable the build cache.

These focused test totals describe separate executions and must not be added as a count of unique tests.

The original R10 execution environment stopped producing observations around 23:28 UTC; its exact termination cause and time remain unknown. Its original database, queues, logs, failed attempts and verified checkpoint archives were retained. Nine reproducible checkpoint extraction copies were removed only after checking archive hashes and restore receipts, freeing 2,322,054,886 bytes without deleting the recoverable archives.

A fresh runtime now uses an independent, immutable checkout of local baseline `07b2fa67bf363893d19d702b292ddae1659a4f54`, tree `c01baea64e486643bbaaf096b008a19d650c779f` (published equivalent `77c38d152dda5164f367d3a10b9e68a134026b40`). All 26 original build artifacts and the original Mermaid container bytes were verified. A separate comparison established that the previously restaged Mermaid archive had identical member names and byte-identical member contents; its different container hash remains recorded. This baseline runtime does not contain the newer PR repairs.

The restored application reopened an independent copy of the retained database through ordinary HSQLDB startup. Authenticated application reads verified the full 2,572-node/eight-root catalogue, original requirements and versions, operations and recoverable journals. A real browser preflight passed. The first readiness probe timed out before the 64.594-second startup completed and remains in the record. The new online backup and its read-only restore passed at 23:44:18 UTC. Exact binaries, that backup and the application restoration proof were saved durably; their publication record is dated 23:51:46 UTC, after the recovery actions described below.

At 23:48:23, 23:48:32 and 23:48:38 UTC respectively, the normal recovery API accepted one explicitly selected outcome-uncertain retry for WQW, DR and EA, followed by their normal Copilot resume actions. These are attempt 3 of the same jobs and original requirement versions. Accepted answers and genuine open questions were preserved; no prior command queue was replayed and no database status or lease timestamp was edited. The command transport is now inline rather than the old FIFO bridge; the provider identity, admitted model configuration and semantic prompts remain separately attested. Isolated model responders receive actual requests without the oracle, fixtures or prior answers.

These successful restoration and scoped regression checks do not complete a reference workflow. All three cases are still in their initial analyses: **0/3** have completed S1, refinement/adoption, S2, actual exports and independent evaluation. Original intake clocks, unavailable-worker intervals and interrupted attempts remain part of the campaign ledger. A later source/build admission must be explicit before final acceptance of the PR's changed behavior.
