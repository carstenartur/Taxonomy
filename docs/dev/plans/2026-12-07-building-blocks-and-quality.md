# Versioned architecture building blocks and functional-path completion

## Accepted scope

The 7 December 2026 instruction continues the ordinary integration of #1663 and
#1664 and requests implementation of the remaining reuse steps and help assessing
functional architecture quality. Existing repository permissions, review gates,
strict ADMBw directions and independent reference criteria remain authoritative.

## Building-block lifecycle

1. Select existing elements, directed relationships and explicitly named interface
   elements in the architecture editor. Save the frozen block definition as one
   undoable semantic change. Publish it through the existing checkpoint and central
   repository workflow.
2. Discover only repositories the current actor can read. A consumer selects an
   exact source repository, branch, reachable commit, block version and content
   digest. Reading a private working copy does not publish it.
3. Bind each interface to a compatible existing target element. Preview the entire
   subgraph using the ordinary editor's exact target revision and active profile.
   New relationships remain proposals for project review.
4. Reauthorize and reconstruct the frozen source when accepting the preview. Keep
   deterministic instance identities and the source pin in the target document.
   Retrying the same command identity must not add another instance or revision.
5. Updating an instance explicitly selects another pinned source. Preserve
   unrelated target work, detect changes to installed members and refuse unsafe
   deletion or overwrite. Show the conflicts before acceptance.
6. Resolve explicit PREFER, REQUIRE and EXCLUDE rules for the target organisation
   through its ancestor chain, scoped by source repository and block identity.
   Missing requirements are visible obligations; they never create a graph or
   provide evidence by themselves.

The framework-free DSL owns definition/instance validation and semantic commands.
The existing workspace editor owns exact revisions, audit, undo and checkpoints.
The application composition service owns cross-repository authorization and
immutable source resolution. The browser owns selection and review, never the
authoritative source graph.

## Functional quality

The current evaluator distinguishes individual checked transfers from connected
paths. A confirmed END transfer must also be usable as a bounded search frontier
for a missing predecessor. It must not be accepted as a complete path merely
because a final outcome is mentioned. Reuse normal independent relationship
verification, exact source anchors, states, conditions and provider call budgets.

Expose the reason a path remains incomplete: missing start/end, unconfirmed
transfers, disconnected boundaries, unresolved or conflicting conditions, and
absence of a functional transfer. Existing connected-path results retain their
meaning and serialized checkpoints remain compatible.

## Verification

- Start from the exact integration parent `4611e693727b7dd114466f152184f99828bdae53`.
  Keep the original PR repairs and each new feature in separate worktrees.
- Run focused Maven regressions for publication, source/target authority, replay,
  stale previews, interface typing, profile directions, local-change conflicts,
  organisation inheritance and missing required blocks.
- Exercise the new editor in a real browser, including changed input after
  preview, revoked source permission, historical versions and narrow layout.
- Use the native portfolio APIs and the assistant completion relay. Give the
  responder only the actual application requests. Keep the predeclared oracle and
  the independently inspected saved snapshot with the evaluator.
- Record partial and failed outcomes, consumed calls, source hashes and observed
  elapsed time. Do not equate transport time with model inference performance.
- Validate exported documents and graph handoffs against the same saved result.
  Native proprietary-product and human domain acceptance remain separately
  identified external evidence when those environments or reviewers are absent.
- Complete the required CI before ordinary merges; verify the new main afterwards.

## Work ownership

The domain change, browser change and functional-search change are developed in
separate worktrees. The integration branch owns application endpoints, security,
end-to-end execution, source review and the final evidence report. No public
reference criteria or existing quality threshold is relaxed to improve a result.

## Recorded implementation and review

The lifecycle, editor, authorization, diagnostics and bounded missing-start search
are implemented. Independent review additionally repaired removal of direct
policies after source-access loss and persisted interface-contract checks for
REQUIRE and safe updates. Legacy interface bindings without a recorded contract
remain readable and require a reviewed replacement; no automatic migration was
introduced.

The [implementation and quality report](../../testing/building-blocks-and-quality-2026-12-07/README.md)
contains the final focused verification, six original native captures, 96 fresh
responder deliveries, independent criterion reviews, paired evaluations and
export evidence. No complete reference main/exception pair was supported within
the observed 16-call budget. The report preserves that limitation and the excluded
setup attempts. Required main-target CI and ordinary integration remain tracked
by the linked pull requests.
