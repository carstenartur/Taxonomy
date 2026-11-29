# Progressive catalogue analysis implementation

Approved design: [progressive catalogue analysis](../specs/2026-11-29-progressive-catalogue-analysis-design.md).
Base: `6e20f282d9b3bc64e6b84923be7aece0d4fb715b`.
Branch: `feature/progressive-catalogue-analysis`.

## Task 1: local candidate retrieval

- Fuse bilingual lexical evidence and complete semantic rankings before top-k projection.
- Exclude navigation wrappers before filling detailed candidate slots.
- Expose immutable retained snapshots for the relation adapter.
- Reuse bounded query embeddings by source, text, and model generation.
- Test deep disjoint lexical/semantic matches, lexical fallback, cache isolation, and selected-root limits.

## Task 2: prepared recorded relationships

- Cache parsed immutable catalogue hierarchy and recorded relation sources while retaining archive checks.
- Read the exact retained CSV or workbook and the exact selected canonical TaxDSL model.
- Build revision-bound typed adjacency; preserve provenance, status, direction, and scope.
- Append a compatible relationships field to the preview DTO, separately from vocabulary associations.
- Test stale/missing sources, historical/project identity, root templates, rejected decisions, and endpoint filtering.

## Task 3: candidate-specific detailed refinement

- At admission, freeze a server-selected cohort from the exact preview revision.
- Skip hierarchical relevance calls in this path.
- Review candidates directly through the source evidence protocol; reuse evidence projection with no invented numeric scores.
- Limit relation targets to admitted candidate cohorts and selected roots.
- Preserve source-only mode and durable distributed continuation semantics.
- Test no hierarchical calls, source evidence, target scope, resume identity, and legacy compatibility.

## Task 4: progressive preview interaction

- Render typed recorded relationships separately from hierarchy and vocabulary overlap.
- Render candidate review outcomes from the exact completed operation's report.
- Add an unchecked automatic refinement control and a 1.5-second stable-input delay.
- Require an available configured generative provider; cancel invalidated pending work.
- Prevent EXTEND across narrowed scopes.
- Verify contracts and English/German desktop/mobile browser fixtures.

## Task 5: integration and delivery

- Integrate API contracts and run targeted reactor tests plus existing browser gates.
- Request an independent whole-change review and resolve material findings.
- Document measured behavior and limitations.
- Commit, push the isolated branch, and create a reviewable pull request. Do not merge or deploy as part of this task.

## Execution notes

Independent implementers own disjoint task areas and share one isolated feature checkout. Root owns retrieval and integration. Maven runs are serialized and memory bounded. The initial executor exhausted its workspace and restarted after the working copy was temporarily moved; replayed changes are now checkpointed after every edit batch. Environmental failures do not count as red/green feature evidence.
