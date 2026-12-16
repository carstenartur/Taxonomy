# CALL_BUDGET result and continuation contracts

## Scope and source binding

This focused follow-up is based on the clean local checkpoint `62c3fd6454c7989ba83c61bfe8efe633c223fd27`, on branch `fix/call-budget-result-contracts`. The previous checkpoints remain intact. Before changing sources, all 16 inspected production/test files were compared by Git blob against public product `028a647b6fc3ba109ecb5ee045983858fb0c2959`, tree `d77403bec75b4f5a23cf9ded2c17ce97ccaf6331`; every file matched exactly.

The public Core job `151562038142` and JGit transport job `151561212465` reported the same two analysis failures. Their scoped evidence is in `qa/diagnostics/combined-028a-failures/failure-summary.json` outside the worktree. No public CI rerun, push, merge, hosted execution, application run, or model inference was performed for this follow-up.

## Confirmed defects and correction

### Preserve the existing relation-allocation diagnostic

The relation procedure already used a bare `CALL_BUDGET` report code before it became an `AnalysisStoppedException.Reason`. Iteration over every enum value in `primaryRelationDiagnostic` therefore began replacing the established `RELATION_SEARCH_PARTIAL: 2/2 ... CALL_BUDGET` progress diagnostic with a generic execution-stop message. The existing `AnalyzeRequirementUseCaseTest` correctly caught the change.

The helper now returns the supplied relation summary for a **bare** `CALL_BUDGET`. A detailed `CALL_BUDGET:` transport-stop diagnostic remains primary. When no summary is supplied, the existing canonical normalization remains available: `AnalysisContinuationStore.resetRelationAttempt` uses that result to recognize and clear a previously stored generic budget diagnostic when the next relation attempt is authorized. The fix does not suppress source questions, change their status, or alter the stored relation ledger.

### Admit the typed stop through the strict DAG contract

`LlmService` correctly forwarded the newly supported cooperative stop through `AnalysisMessageFactory`, but the finite stop-reason whitelist rejected `CALL_BUDGET`. That threw an exception instead of returning the partial product assessment, including its family-weighted score semantics.

The shared whitelist now includes exactly this additional code. It is used by `SubtaxonomyAnalysisCompleted`, `RelationAnalysisCompleted`, and `AnalysisCancellationEvent`. Unknown reason strings remain invalid; completion reasons are still required exactly for STOPPED outcomes. No JSON field, schema version, score formula, or execution status rule changed.

Only **two production files** changed: `AnalysisStoppedException.java` and `SubtaxonomyAnalysisCompleted.java`. The original two failing test classes were not edited or narrowed.

## Regression evidence

Logs and the exact pre-edit blob comparison are retained under `/workspace/scratch/99b1edd59a51/qa/reviews/call-budget-result-contracts/` outside Git.

| Evidence | Result |
| --- | --- |
| `public-blob-equality.json` | All 16 inspected local blobs match the public d774 tree. |
| `existing-regressions-red.log` | The two unchanged CI test methods reproduce the exact failures: 7 parameters, 1 assertion failure and 1 invalid-stop-reason error. |
| `contract-regressions-red-corrected-fixture.log` | New bare/detail/null and DAG round-trip probes reproduce the same two defects; the real SQL reset probe already passes before the production fix. |
| `focused-green.log` | **198 tests passed**, zero failures/errors/skips, final BUILD SUCCESS. |

The first attempt at the new SQL fixture used an explicitly assigned optimistic-lock version; Hibernate advanced that version during persistence, and the production claim guard correctly rejected it with HTTP 409. The fixture now reads the actual committed version before calling `begin`. That initial fixture-only error remains recorded in `contract-regressions-red.log`; no claim validation was weakened.

The green cohort comprises:

| Test class | Passed |
| --- | ---: |
| `AnalyzeRequirementUseCaseTest` | 29 |
| `LlmServiceBranchCoverageTest` | 51 |
| `AnalysisMessageValidationTest` | 21 |
| `AnalysisStoppedEvidenceTest` | 6 |
| `RecoveryCheckpointPersistenceTest` | 30 |
| `InProcessAnalysisOperationTest` | 6 |
| `ClusterRelationServiceTest` | 5 |
| `ProjectAnalysisContinuationPolicyTest` | 47 |
| `ProjectAnalysisBudgetContinuationTest` — shared functional/relation envelope | 3 |

The new SQL probe resumes an already stored relation run through the real `AnalysisContinuationStore.begin` claim/reset path. It verifies that the old canonical budget error clears while the source's PARTIAL status, question warning, scores, reasons, and previous relation report remain intact. This is a store/claim regression, not a substitute for project eligibility testing; the latter is covered separately by the 47 policy cases and the three continuation lifecycles.

The three gateway/HTTP continuation variants retain the existing 24-request ceiling: unchanged retained questions use 0F+24R, genuine unfinished functional work uses 2F+22R, and a pure-question design uses 0F+24R. They also cover another authorized continuation. These tests exercise the real gateway request path with a local mock HTTP endpoint; they make no external model calls. The relation ledger remains relation-only.

## Review and remaining gate

The independent reviewer inspected both production changes, the four test-file deltas, the real claim-reset boundary, the corrected red evidence, and all nine green class totals. No further production consumer inconsistency was found. No optional broad test suite, executable fat JAR, application lifecycle, or external download was run.

The local targeted regression is complete. Root will combine this patch with any other confirmed CI fixes, publish the successor product revision, and require the official CI gates before merge or live reference qualification. The prepared private runner pin is not automatically updated or published by this task.
