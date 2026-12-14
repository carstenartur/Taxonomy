# Retained functional clarifications — local WIP checkpoint

## Status and authority

This is an explicitly unfinished, reviewable local checkpoint on `fix/retained-functional-clarifications`, based on `3099e7e1e14cf4c91528409b6dbe30b0e2e93d27` plus the pure playback contract cherry-pick `62379b1` (original `61d8e36d85dadc04ccfda998bba7ca3b79e66181`). It is not a claim that public CI, the application lifecycle, native documents, or a fresh model reference run are qualified.

No hosted run, model inference, push, PR, merge, or CI rerun was performed for this repair. The frozen `Taxonomy-reuse` product and original reference responses were not changed. Root requested this intermediate commit to preserve the work after the interrupted chat; publication and final combination remain with Root.

## Confirmed causes

The public continuation failure was a product issue: two unchanged, already accepted human questions (Flood passages 1 and 7) were prompted again because restoration represented them only as unassessed coverage. The relation-only allowance then admitted 24 further requests, giving **2 functional + 24 relation inference requests** instead of the existing maximum of 24. A genuinely unfinished functional source could incur the same overrun; suppressing only the two known questions would not fix the budget boundary.

The two reformulation failures had a different cause. The unchanged authored responses retain the six original source-bound functions and leave questions for the original title/assumption plus adopted review passages. An unconditional global `SUCCESS` assertion did not describe that actual result. The revised scenario assertion checks every retained step, source span, transfer, open passage, and exact question before accepting `PARTIAL`; it does not edit the authored responses or relax a numerical gate.

## Implemented behavior

- `FunctionalDesign.Clarification(SourceSpan, question)` stores validated per-source human questions separately from assessment coverage. The list is optional; missing/null becomes empty, and empty lists are omitted from JSON. The six-argument constructor remains available. Existing gaps, open sources, steps, transfers, status, and `fullyAssessed` semantics remain intact. Retention checks prevent loss of existing typed questions.
- Only a valid response envelope and an accepted bounded question establish new clarification evidence. Exact current passage equality and source hash/text binding are required before automatic continuation skips that source. Malformed envelopes and legacy free-text gaps do not authorize a skip.
- Explicitly reopened local `READY` packets retain their whole admitted passage selection, including accepted siblings. A pre-send cooperative stop leaves that decision ready for a later continuation. Terminal replacement and predecessor supersession share the current claim transaction; overlapping already covered packets are not dispatched again. Unselected questions are untouched.
- Validated functional progress is retained within the operation and shared by nested relation sessions. For an older typed-question result that could hide a newer committed answer after a crash, exact source/key-bound terminal F answers are reconstructed without provider calls before scheduling. Existing local seed order is preserved. Identical previously accepted steps replay idempotently; duplicate IDs within a raw response still invalidate their related transfers. Technical `UNASSESSED` responses still require an explicit retry decision.
- The new selection, supersession, and direct reconstruction are local only. The distributed adapter keeps its existing QuestionOwner/namespace replay planning and does not use the new clarification skip. A worker cannot supersede another namespace's ready F work. The new inference cap is not represented as a distributed grant policy.
- A shared local continuation allowance caps actual inference HTTP attempts, including transport retries, across functional preparation and relation work. Recorded replay and token-count requests do not spend inference allowance. The relation ledger remains relation-only. Captured work shares the same counter. Known exhaustion stops before quota/journal admission and before the Responses COUNT request; COUNT does not mark generation as sent. The final allowed answer is retained, and unsent work remains ready.
- Pure valid F clarifications can accompany independent project budget continuation only when reduced snapshot evidence agrees with the frozen source/result and every relevant actual journal row, prompt, local F key, input hash, valid envelope, and exact typed source/question pair. FAILED/UNASSESSED and forged display prefixes remain blocking. Scalar projections avoid lazy-entity field access in the begin transaction.
- Backup import recognizes F checkpoints without permitting node scores/reasons/assessments to leak from F rows. Typed source matching is checked. DSL exchange carries paired clarification span/question extensions. Root-reviewed UI and reporting changes keep architecture questions visible as open decisions and preserve the direct question/source association in tabular exports.

## Verification completed before this checkpoint

Raw local logs are retained outside the Git worktree under `/workspace/scratch/99b1edd59a51/qa/reviews/`; they were not copied wholesale into the repository or printed with environment information.

| Evidence | Result |
| --- | --- |
| `functional-clarification-red.log` | Original unchanged clarification replay reproduces two new F calls where zero are expected. |
| `functional-shared-budget-red-main-reused.log` | Correct request-count regression against the prior compiled implementation reproduces 26 versus 24; main compilation was explicitly skipped for this red comparison. |
| `functional-backup-red.log` | Valid F backup fails the old R-only namespace validator. |
| `functional-selected-retry-and-budget.log` | **117 tests passed**: 70 analysis/recovery/transport and 47 portfolio cases. Includes actual HTTP cases for 0F+24R, 2F+22R, pure valid questions with 0F+24R, and a further authorized continuation. |
| `functional-checkpoint-crash-red.log` | Real SQL finish-before-result-commit restart reproduces loss of six newly accepted steps. Four other selection cases pass; only the new crash case fails. |
| `functional-checkpoint-crash-green2.log` | Crash recovery, all 24 then-current persistence tests, 17 existing functional tests, 8 progress tests, 11 durability tests, 7 cluster tests, and 12 backup tests pass. The only failure is the new duplicate-replay test's overly strict Mockito assertion against the read-only `isMockMode()` call; its complete design equality assertion passes. That assertion was corrected to require no provider call. |
| `functional-checkpoint-wip-verification.log` | **37/37 passed on the checkpoint sources**: 25 recovery persistence cases (including crash, explicit retry with fully retained sibling steps, selected packets, and namespace isolation), 8 clarification/replay cases (including duplicate-ID transfer rejection), 3 actual shared-budget lifecycle cases, and 1 DSL round trip. |
| UI evidence from the authorized reviewer | Existing JS suite 40/40 passed, including four new architecture-only open-decision cases that were red before the UI change. |

The focused checkpoint verification completed successfully. No broad full build or executable fat JAR was generated.

## Follow-up after checkpoint 034e032

The last independent policy review found one overly broad condition: the presence of only functional questions could satisfy clauses intended for journaled relation questions. Those relation source/work/warning clauses now require actual R clarification evidence. Three negative cases were red against the checkpoint classes, then **50/50 tests passed** after the narrow correction (`ProjectAnalysisContinuationPolicyTest` 47 and the three real HTTP shared-budget lifecycles). Logs: `functional-relation-policy-red.log` and `functional-relation-policy-green.log`. Pure F questions with an otherwise valid budget remainder remain eligible for the strict live journal check.

The application test compile and compact document/capture tests completed: `FunctionalDesignTableTest` **4/4**, `ScenarioFunctionalPlaybackTest` **7/7**. The real English capture is a direct FunctionalDesign JSON, 3260 bytes, SHA256 `55a80ca4fe2511e602b07916c04ba5f4569959e75c2e0f4e9b972ce33fed56b6`, with six steps and two typed clarifications from exactly two unchanged authored packets. Capture/report classes remain pinned to `034e032`; the following policy-only change does not alter those classes or the document data.

The first real `ReformulationScenarioAcceptanceTest` application write process ended with **exit 137 after approximately 69 seconds**. It had already written the initial analysis snapshot. There was no final Java assertion/exception in its application log, and this was not the existing 240-second test timeout. This observation alone does not establish OOM. The failed run and database are retained under `taxonomy-app/target/reformulation-scenario-acceptance/run-d90beb42-1fb2-4f66-9d2a-8af00d653818`. Root reclaimed only unused null blocks while preserving byte length and hash. The environment's default Java maximum heap is 2.43 GiB; an authorized repeat will use a 1 GiB test JVM and four CPUs, record the child JVM settings, and retain the unchanged application budgets and timeout.

## Final source pin after the bounded application diagnosis

The completed bounded application run is `run-30729828-7305-42a5-9378-2cda37b03eef`, logged in `functional-clarification-app-lifecycle-bounded.log`. Its actual child startup flags confirm a 1,073,741,824-byte maximum heap and four active processors (`functional-clarification-app-jvm-settings.json`). The write phase reached real adoption and reanalysis before an assertion failed after approximately 118 seconds; the read phase was not started. A separate earlier observation wrapper was aborted by its own unavailable JVM-attach probe and is explicitly not counted as a product/test result (`functional-clarification-app-lifecycle-bounded-monitor-aborted.log`). The final run uses no attach or live observation loop.

The bounded run retained all six original functions and produced the expected ten source-bound open questions with zero playback contract failures. The new test assertion incorrectly required the original absolute source offsets to survive adoption formatting. The replacement assertion derives each expected source independently from the six original corpus passages: each literal must occur exactly once in the adopted requirement, must occupy its expected passage, and must preserve every step field including its derivation. Only the independently computed source offset changes. It still checks all 16 passages, the six exact actions, no transfers, all ten exact questions and unassessed sources, the source hash, and the partial design state.

The actual recorded decision order also differs: the earlier public scenario emitted DEFERRED, ANSWERED, OPEN; the bounded local run emitted OPEN, DEFERRED, ANSWERED. The assertion therefore compares exactly three complete decision blocks without imposing collection order. The answered block includes both the exact question and its exact human answer, so their association cannot be exchanged. The four preceding model-addition lines remain in their exact expected order. The corrected helper accepts the actual saved baseline/adopted result and rejects three separately corrupted copies (missing step, wrong source offset, missing typed question); see `functional-reformulation-rebase-check.log`. Authored playback answers are unchanged.

The last independent product review identified a narrow retention boundary: `retain` can run after the execution claim has paused or been superseded, whereas new pending-packet and direct-answer journal reads require a live claim. Those reads are now restricted to active `complete`/`completeBound`; evidence-only retention uses the already available claim/operation evidence. The strict checkpoint-owner validation is unchanged. Four real SQL variants (PAUSED and superseded token, each with partial and fully assessed coverage) were red with HTTP 409 before the guard. After it, **69/69 tests passed**: 29 recovery persistence, 8 clarification continuation, 17 functional analysis, 8 functional progress, and 7 cluster progress. The cohort retains the active crash-replay and explicit READY retry cases. Logs: `functional-retain-paused-red.log` and `functional-retain-paused-green.log`.

The old EN capture remains untouched. The final combined `ScenarioFunctionalPlaybackTest` and `ReformulationScenarioAcceptanceTest` run will write `functional-clarification-capture-final.json` separately and compare its exact bytes with the 034 capture. The native reviewer has finished rendering and static/visual checks from the original capture; final source-to-capture binding and the actual application write/read lifecycle remain pending at this source pin. No new native fingerprint exemption has been added here.

Root has preserved all three completed negative attempts in a verified archive with per-file hashes. Only closed large LOBs were moved out of the worktree; the corresponding `evidence-archive.json` records exact restoration, and JSON, script, and log evidence remains available. No negative result has been discarded or reclassified as green.

## Gates still open at the WIP checkpoint

1. **Completed after 034e032:** the existing `FunctionalDesignTableTest` and `ScenarioFunctionalPlaybackTest` against the pinned compiled modules.
2. **Completed after 034e032:** real English Flood DTO from unchanged authored playback via `FunctionalDesignAnalysis.completeBound`, with exactly two functional packets, six steps, and two typed questions. Capture: `/workspace/scratch/99b1edd59a51/qa/reviews/functional-clarification-capture.json`; no production capture path was added.
3. Run the actual local `ReformulationScenarioAcceptanceTest` application write/read lifecycle. Both API and browser scenarios use the same strengthened functional assertions; the browser execution itself has not been newly qualified here.
4. Let the document reviewer qualify the actual derived native documents and fingerprints. No new document hash exception or page/rendering threshold has been added.
5. Complete independent final review, then let Root combine/publish and assess public CI before a new reference inference run.

## Compatibility and remaining risks

There is no relational database schema migration. The new typed evidence is additive in JSON and DSL. Old empty clarification lists preserve their previous canonical JSON representation. A real new nonempty clarification list correctly changes the canonical model fingerprint; native output qualification is still required.

Human questions are retained as evidence, including after an explicit successful new extraction. There is no invented answer state. A changed original requirement invalidates the old source-bound design through the existing source identity checks. Legacy designs without typed evidence retain conservative review behavior.

The manual local continuation ceiling remains 24; automatic policy uses its existing remaining total allowance. Technical/provider failures are not reclassified as human questions, and invalid/unknown checkpoint evidence does not gain dispatch authority. Distributed continuation keeps its previous policy rather than receiving an unreviewed cross-worker ceiling.
