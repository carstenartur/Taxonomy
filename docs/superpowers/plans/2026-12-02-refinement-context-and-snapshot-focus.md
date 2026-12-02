# Refinement context and snapshot focus implementation plan

> **For agentic workers:** Use `superpowers:subagent-driven-development` to implement and independently review the scoped tasks below. Root coordinates the actual application acceptance work.

**Goal:** Remove the reproduced lossless-encoding gaps in refinement aggregation, retain keyboard focus when opening saved snapshots, and export dense scoped Visio evidence without dropping data.

**Architecture:** Extend the existing request-local node description dictionary to the same structured catalogue descriptions inside discovery contexts, then losslessly template canonical catalogue records with identical ordered fields. Keep complete source evidence, provider budgets and response semantics unchanged. Transfer focus from the initiating snapshot button to the selected snapshot tab only while that initiating button still owns focus. Retain dense Visio evidence as exact indexed records within the existing property limits.

**Tech stack:** Java 25, Jackson 3, Maven, JUnit, existing browser JavaScript and Node contract tests.

**Spec:** `docs/testing/reference-architecture-playbook.md`, especially preservation of complete requirements, real refinement/adoption, and keyboard focus through view changes. The actual acceptance run reproduced an aggregate of 124,519 code points against the existing 120,000 limit after six valid native checkpoints. Offline sizing found repeated complete catalogue descriptions inside three discovery contexts; replacing only their exact duplicates reduced the complete budget text to 118,011 code points. This sizing is evidence for the design, not a completed implementation.

## Global constraints

- Work only in the separate `fix/reference-workflow-r12` worktree based on `74986acacd862e06086ab574c81803cc7aff8358`.
- Preserve the R11 checkout, exact published JAR/database artifacts, helpers, requests, responses and all earlier failed attempts. Its terminal native checkpoint and orderly shutdown are retained before R12 starts.
- Preserve original requirement text, source offsets, quotations, every question, relationship direction, condition and review status. Do not turn catalogue context into user intent.
- Preserve provider limits: 120,000 code points, 229,376 UTF-8 bytes and 30,000 estimated input tokens. Include instruction, repair and schema overhead in admission.
- Use one deterministic request encoding for preflight and dispatch. Task 1 used v10; Task 1b advances the final input encoding fingerprint to v11 so changed encodings do not reuse earlier checkpoints.
- No invented model output, source answer, successful adoption, test result or analysis completion. Real HTTP acceptance remains a separate gate after source tests.
- The user has authorized push, PR and merge after review. Root publishes only the reviewed combined tree and merges only after the remaining acceptance checks.

## Review focus

- A discovery context with malformed JSON, duplicate keys, trailing content, or a pre-existing reference must remain opaque. Task 1 tests unchanged fallback.
- High precision numbers and Unicode within structured contexts must survive re-expansion. Task 1 tests exact string values and full parsed context equality.
- Repeated whole discovery contexts must not inflate the duplicate-description count or create ambiguous references. Task 1 tests inline, table and inherited question contexts.
- Dictionary overhead can exceed its savings for short or unique data. Task 1 tests that complete encoded prompts never grow in either budget measure when a candidate is selected.
- A person can move focus or change the selected project before an asynchronous snapshot read finishes. Task 2 tests that late completion does not steal focus or activate obsolete results.

## Task 1: Lossless descriptions inside discovery contexts

**Files:**
- Modify `taxonomy-analysis/src/main/java/com/taxonomy/analysis/reformulation/NodeDescriptionTable.java`.
- Reuse discovery collection and guard existing foreign context references in `DiscoveryContextTable.java`, including reconciliation.
- Modify `taxonomy-analysis/src/main/java/com/taxonomy/analysis/reformulation/ReformulationPromptBuilder.java`.
- Extend `taxonomy-analysis/src/test/java/com/taxonomy/analysis/reformulation/NodeDescriptionTableTest.java` and the existing real-input budget regression coverage as appropriate.
- Update existing fingerprint assertions that deliberately pin the encoding version.

**Interfaces:** Keep `NodeDescriptionTable.encode(ObjectMapper, ObjectNode)` and `INSTRUCTION`. It consumes a candidate request tree after selection of whole-discovery-context interning. It may replace only complete repeated description strings in known catalogue-context locations with references to one exact request-local table. `ReformulationPromptBuilder.build(NodeSynthesisInput, String)` still returns the complete prompt; result parsing and stored domain objects do not change.

- [x] Add a failing regression using the captured actual DR aggregate input; assert that the complete structured budget, including repair/schema overhead, satisfies all unchanged limits after encoding.
- [x] Add round-trip cases covering top-level descriptions, inline discoveries, dictionary discoveries and inherited questions; assert complete context equality after reference expansion, unchanged original/source spans and no changed unique evidence.
- [x] Add or extend negative cases for ambiguous references, malformed/duplicate/trailing JSON, high precision numbers, Unicode and non-saving inputs.
- [x] Run the focused tests and retain the actual failure before implementation.
- [x] Apply whole-context interning first, then one global exact-description pass over supported contexts. Count each unique context once, emit complete resolution instructions, retain strict parsing, and select the candidate only when both complete budget measures do not grow.
- [x] Set `INPUT_ENCODING_VERSION` to `reformulation-input-recorded-assessments-v10` and update the corresponding intentional assertions.
- [x] Run the focused regression suite, all existing reformulation tests and exact offline probes against the actual R11 inputs available at that time. Report any still-oversized input honestly.
- [x] Self-review and provide a narrowly scoped diff and test report for independent review. Do not modify runtime helpers or publish from this task.

## Task 2: Preserve focus when opening snapshot history

**Files:**
- Modify `taxonomy-app/src/main/resources/static/js/portfolio/taxonomy-portfolio.js`.
- Extend `taxonomy-app/src/test/resources/portfolio/form-actions-contract.cjs`.
- Register the new behavioral contract in `taxonomy-app/src/test/java/com/taxonomy/portfolio/PortfolioFormActionsTest.java`.

**Interfaces:** Keep the existing snapshot GET endpoints and `loadSnapshots(requirementId)` call contract. Accept the optional exact initiating control while preserving existing one-argument callers. Capture the active initiating snapshot control before the asynchronous read. Immediately before hiding its pane, determine whether it still owns focus. Only in that case move focus to the snapshot tab after selecting it; do not refocus after later detail reads.

- [x] Add a failing behavioral contract asserting that a focused snapshot action transfers focus to the selected snapshot tab after its successful read.
- [x] Cover a nonfocused activation, focus moving elsewhere while the read is pending, and an obsolete project response; assert no focus stealing and no writes.
- [x] Run the actual Node contract to observe its failure before implementation.
- [x] Implement the guarded focus transfer in the existing handler without changing endpoint, selection or mutation behavior.
- [x] Run the new and existing portfolio form-action contracts.
- [ ] Root repeats the keyboard action on the rebuilt application with settled scrolling and a focused screenshot.
- [x] Self-review and provide a narrowly scoped diff and test report for independent review. Do not publish from this task.

## Follow-up discovered during native acceptance

The reviewed Task 1 transformation passes 195 reformulation tests and the captured DR aggregate fits at 117,869 code points. The fresh WQW aggregate fits offline at 114,101. Fresh EA still fails at 134,320 against 120,000: the transformation is correct, but overall refinement acceptance remains incomplete. Keep this distinction explicit.

### Task 1b: Remaining EA aggregate capacity

- [x] Reconstruct the exact failed input and match every retained native checkpoint.
- [x] Diagnose remaining repetition and choose a lossless bounded transformation from measured evidence.
- [x] Review the concrete design before implementation; preserve all global constraints above.
- [x] Reproduce the actual failure, implement and test complete semantic round trips and production admission on all available actual inputs.
- [x] Obtain independent source review. The final pinned source passes 201 reformulation tests, including 28 focused cases, with no failures, errors or skips.
- [ ] Complete fresh live refinement; offline sizing alone is not workflow acceptance.

The v11 template retains the exact canonical catalogue strings, ordered field names, literal same-record aliases, null and empty values, and numeric spelling. Whole prompt expansion on all three actual aggregate inputs preserves their complete context. Production admission measures DR at 105,456 code points, WQW at 99,909 and EA at 113,001. EA's parent still requires the existing partitioning; both generated groups fit. A freshly compiled probe confirms v11 and all 12 retained measurements. The earlier probe output with an inlined v10 label is retained as superseded metadata, not relabeled.

### Task 3: Dense native Visio evidence

Native S1 export exposes two DR connectors with four scoped records each and 75 Shape Data rows, exceeding the unchanged 64-row limit. Direct VSDX and bundle return 409; the decision drawing returns 500.

- [x] Reproduce overflow with independent recognizable scoped evidence and recorded human review metadata.
- [x] For generated canonical connectors that exceed 64 rows, encode each eligible scope as a deterministic indexed literal JSON record of its exact projected fields. Preserve ordinary fields and human authority separately; reject collisions. Retain sparse flat mappings unchanged.
- [x] Construct readable appendix/excerpt information before selecting dense native representation; appendix-off drawings must retain every scoped record on their native connectors.
- [x] Validate original literal XML/text bounds before encoding, then encoded values and all original package limits. Retain valid flat scopes when a dense record is too long; fail explicitly if a complete representation cannot fit.
- [x] Verify native connector occurrences, directions, manifests, links, status/authority, absent versus empty values and invalid inputs in the focused source tests. Preserve existing sparse fixture/profile checks. Supplied unsupported scoped fields must be explicitly represented or reported unsupported, never silently omitted by the new representation.
- [x] Obtain independent source review. Specification and quality pass with no findings; the combined Task 3/3b focused run passes 55 tests without failures, errors or skips.
- [ ] Replay all three failed endpoints on the exact retained snapshot with the rebuilt application.

### Task 3b: Readable Visio relevance captions

Actual EA decision drawings expose binary floating-point tails in labels such as `1.3000000000000001%`. Use the existing localized percentage formatter for visible captions while retaining the exact numeric Shape Data value.

- [x] Reproduce the observed values and test English/German formatting, tiny positive values, and unchanged native numeric metadata.
- [x] Apply the existing formatter and independently review the narrow change.
- [ ] Verify the actual rebuilt drawing output.

## Combined acceptance and publication

Root builds the independently reviewed combined tree, updates PR #1624, checks its fresh hosted CI and completes the actual reference-workflow acceptance on the corrected build. The checked items above record source verification at this commit; subsequent native acceptance is recorded in the PR and retained checkpoint evidence. Existing successful R11 observations remain attributed to R11. A failed or partial run is not relabeled as a completed architecture; V2 must be natively adopted and genuinely changed before S2. No release is part of this task.
