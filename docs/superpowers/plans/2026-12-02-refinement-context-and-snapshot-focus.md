# Refinement context and snapshot focus implementation plan

> **For agentic workers:** Use `superpowers:subagent-driven-development` to implement and independently review the scoped tasks below. Root coordinates the actual application acceptance work.

**Goal:** Remove the reproduced lossless-encoding gaps in refinement aggregation, retain keyboard focus when opening saved snapshots, and export dense scoped Visio evidence without dropping data.

**Architecture:** Extend the existing request-local node description dictionary to the same structured catalogue descriptions inside discovery contexts. Keep complete source evidence, provider budgets and response semantics unchanged. Transfer focus from the initiating snapshot button to the selected snapshot tab only while that initiating button still owns focus.

**Tech stack:** Java 25, Jackson 3, Maven, JUnit, existing browser JavaScript and Node contract tests.

**Spec:** `docs/testing/reference-architecture-playbook.md`, especially preservation of complete requirements, real refinement/adoption, and keyboard focus through view changes. The actual acceptance run reproduced an aggregate of 124,519 code points against the existing 120,000 limit after six valid native checkpoints. Offline sizing found repeated complete catalogue descriptions inside three discovery contexts; replacing only their exact duplicates reduced the complete budget text to 118,011 code points. This sizing is evidence for the design, not a completed implementation.

## Global constraints

- Work only in the separate `fix/reference-workflow-r12` worktree based on `74986acacd862e06086ab574c81803cc7aff8358`.
- Preserve the running R11 checkout, JARs, database, helpers, requests, responses and all earlier failed attempts.
- Preserve original requirement text, source offsets, quotations, every question, relationship direction, condition and review status. Do not turn catalogue context into user intent.
- Preserve provider limits: 120,000 code points, 229,376 UTF-8 bytes and 30,000 estimated input tokens. Include instruction, repair and schema overhead in admission.
- Use one deterministic request encoding for preflight and dispatch. Increment the existing input encoding fingerprint to v10 so changed encodings do not reuse v9 checkpoints.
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

- [ ] Reconstruct the exact failed input and match every retained native checkpoint.
- [ ] Diagnose remaining repetition and choose a lossless bounded transformation from measured evidence.
- [ ] Review the concrete design before implementation; preserve all global constraints above.
- [ ] Reproduce the actual failure, implement and test complete semantic round trips and production admission on all available actual inputs.
- [ ] Obtain independent review, then complete fresh live refinement; offline sizing alone is not workflow acceptance.

### Task 3: Dense native Visio evidence

Native S1 export exposes two DR connectors with four scoped records each and 75 Shape Data rows, exceeding the unchanged 64-row limit. Direct VSDX and bundle return 409; the decision drawing returns 500.

- [ ] Reproduce overflow with independent recognizable scoped evidence and recorded human review metadata.
- [ ] For generated canonical connectors that exceed 64 rows, encode each eligible scope as a deterministic indexed literal JSON record of its exact projected fields. Preserve ordinary fields and human authority separately; reject collisions. Retain sparse flat mappings unchanged.
- [ ] Construct readable appendix/excerpt information before selecting dense native representation; appendix-off drawings must retain every scoped record on their native connectors.
- [ ] Validate original literal XML/text bounds before encoding, then encoded values and all original package limits. Retain valid flat scopes when a dense record is too long; fail explicitly if a complete representation cannot fit.
- [ ] Verify all native connector occurrences, directions, manifests, links, status/authority, absent versus empty values and invalid inputs. Preserve existing sparse fixture/profile checks. Supplied unsupported scoped fields must be explicitly represented or reported unsupported, never silently omitted by the new representation.
- [ ] Independently review the implementation and replay all three failed endpoints on the exact retained snapshot with the rebuilt application.

## Combined acceptance and publication

Root reviews both task diffs, builds the exact combined tree, updates PR #1624, checks its fresh hosted CI and completes the actual reference-workflow acceptance on the corrected build. Existing successful R11 observations remain attributed to R11. A failed or partial run is not relabeled as a completed architecture; V2 must be natively adopted and genuinely changed before S2. No release is part of this task.
