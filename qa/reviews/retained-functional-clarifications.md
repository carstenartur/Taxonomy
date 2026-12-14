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

## Gates still open at the WIP checkpoint

1. Run the existing `FunctionalDesignTableTest` and `ScenarioFunctionalPlaybackTest` against the current compiled modules.
2. Capture the real English Flood DTO from the unchanged authored playback via `FunctionalDesignAnalysis.completeBound`, with exactly two functional packets, six steps, and two typed questions. The capture goes directly to `/workspace/scratch/99b1edd59a51/qa/reviews/functional-clarification-capture.json` via an optional test parameter; no production capture path is added.
3. Run the actual local `ReformulationScenarioAcceptanceTest` application write/read lifecycle. Both API and browser scenarios use the same strengthened functional assertions; the browser execution itself has not been newly qualified here.
4. Let the document reviewer qualify the actual derived native documents and fingerprints. No new document hash exception or page/rendering threshold has been added.
5. Complete independent final review, then let Root combine/publish and assess public CI before a new reference inference run.

## Compatibility and remaining risks

There is no relational database schema migration. The new typed evidence is additive in JSON and DSL. Old empty clarification lists preserve their previous canonical JSON representation. A real new nonempty clarification list correctly changes the canonical model fingerprint; native output qualification is still required.

Human questions are retained as evidence, including after an explicit successful new extraction. There is no invented answer state. A changed original requirement invalidates the old source-bound design through the existing source identity checks. Legacy designs without typed evidence retain conservative review behavior.

The manual local continuation ceiling remains 24; automatic policy uses its existing remaining total allowance. Technical/provider failures are not reclassified as human questions, and invalid/unknown checkpoint evidence does not gain dispatch authority. Distributed continuation keeps its previous policy rather than receiving an unreviewed cross-worker ceiling.
