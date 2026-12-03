# Preserve completed node work when a parent review exceeds the provider budget

## Intent and authority

The authorized reference-workflow task requires real fresh model work, faithful source preservation, reviewed changed requirement versions and truthful acceptance evidence before merge. R12 produced two completed proposals. Its fresh EA run failed after 24 node results and two complete CR-1000 group results because the joint aggregate input exceeded the unchanged provider budget. Those completed outputs must not disappear or be represented as a joint model review that did not happen.

This design is the implementer's bounded repair choice under the existing instruction to continue, fix, review, push and merge. It is not a claim that the user separately selected this implementation. The original limits, human adoption boundary and final workflow gate remain in force.

## Evidence

The offline probe uses the frozen R12 engine and matches all 26 actual checkpoint fingerprints. The CR-1000 direct input measures 130,301 code points; its two admitted groups measure 106,007 and 83,361. Their actual complete outputs produce an aggregate of 123,672 code points, 124,544 UTF-8 bytes and 30,918 estimated tokens. The limits remain 120,000 / 229,376 / 30,000, inclusive of instructions, schema and repair reserve.

Existing partitioning repeats complete decisions and directed boundary evidence. Its aggregate fixed context already measures 115,686 code points; one actual group raises that above the limit. Recursive reuse of the current partitioner therefore does not establish progress. Preserving both group summaries verbatim advances the actual reconstruction to the next node, CR: that node has one completed child, no terminal contributions and a 120,191-code-point input. Its own recorded parent context still requires explicit review.

## Approaches considered

1. Additional lossless tables preserve every byte and reduce the measured aggregate to roughly 112,000 code points. Four complementary encodings introduce additional protocol machinery, and future generated output can still consume their finite headroom. This remains a useful optimization option, but does not address the demonstrated non-progress rule.
2. New model overview/detail views with a dependency-closed evidence ledger could perform more bounded model review. The product already has this pattern for reconciliation. Applying it to node synthesis would introduce a larger planning and parsing contract than is needed to retain completed work here.
3. Reuse the existing strict result-combination machinery for explicitly unreviewed parent composition. Keep all actual group outputs and their exact summaries, retain original/child evidence and reference closure, and add a persistent semantic-review finding. A narrowly defined unary-parent case prevents the next actual ancestor from failing for the same reason. This is the selected repair because the proposal/adoption contract already distinguishes structural retention from semantic approval.

## Selected behavior

### Oversized joint aggregate

The normal path remains unchanged when the aggregate fits. When all admitted sibling groups have completed but the complete aggregate cannot be admitted, compose their actual results deterministically using the existing strict combination rules. The summary contains each complete group summary verbatim in stable order with explicit group labels. It must say that a joint parent model review was not performed.

Preserve every statement, question, discovery, source reference, conflict and preserved-reference set. Continue rejecting conflicting statement identities and divergent question contracts. Add a stable `SEMANTIC_REVIEW` finding distinguishing bounded composition from a model-reviewed aggregate. Keep the existing grouped-synthesis finding where it is accurate. Do not invoke or record a successful `NODE_AGGREGATE` model step, fabricate usage, shorten a summary or remove a question to force admission. The enclosing node checkpoint may retain the composed result with its explicit findings.

### Oversized unary ancestor

For an oversized parent with exactly one completed child and a provably empty terminal-contribution set in the known node-context shape, propagate the complete child result under the actual parent identity, using the same strict preservation and closure machinery. Retain the child's complete summary with an explicit label. Persist a semantic-review finding that the parent's own recorded context and cross-level interpretation were not newly reviewed by a model.

The fallback must not silently infer that parent evidence was reviewed by the child. Malformed or unsupported context, terminal contributions requiring their own model work, incomplete child/reference closure, identity conflicts and unsupported shapes must fail closed. Leaves or irreducible unsupported inputs still fail visibly. This is not a promise that every arbitrary finite input can be processed within a fixed budget.

### Downstream truthfulness

The frozen original, catalogue, relations, answers and completed child checkpoints remain the evidence authority. Later engine normalization must preserve complete actual questions, states, contracts and source statements. Reconciliation still runs and carries the new review findings. Proposal publication is an unapproved offer, and adoption still requires root semantic review and explicit acknowledgment of its actual warnings. No result is described as full cross-group semantic verification merely because structural composition succeeded.

Use a new checkpoint/execution protocol fingerprint for the changed behavior. If the existing input-version constant is the shared fingerprint boundary, document that the version also invalidates cached node-execution behavior; do not claim that unchanged wire encoding itself has become a different compression scheme.

## Verification

- Record red against the current hard-failure aggregate and unary behavior, then green for the selected cases.
- Prove exact union and verbatim summary preservation, stable ordering, conflict rejection and no provider call or aggregate-step record on a deterministic fallback.
- Preserve all existing admission checks, transaction guards, repair limits and failure behavior for unsupported/irreducible inputs.
- Reconstruct the actual EA group and unary boundaries using source-pinned native artifacts. Prove complete original text, source anchors, all actual questions and answers, directed relation evidence, and warning propagation survive. Keep the original live R12 run FAILED.
- Obtain independent source/semantic review, a combined build and exact-head CI before a new runtime is admitted. Only fresh real provider work in the successor can satisfy the remaining EA workflow; an offline reconstruction is not a successful live run.
