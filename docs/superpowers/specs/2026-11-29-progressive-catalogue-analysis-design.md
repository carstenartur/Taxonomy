# Progressive catalogue analysis

## Goal and approval

The existing top-down analysis can discard a whole branch before a specialized term in a deep node is seen. Carsten approved implementation of a global local retrieval stage followed by targeted generative refinement, with an immediate low-detail architecture prototype, reuse of catalogue relationships, and strict selection of individual sub-taxonomies.

The warm local preview should approach interactive latency (a sub-second target, not an established production guarantee). Detailed evaluation is allowed to take longer and must report its actual progress and uncertainty. No taxonomy training or generative call is required to display the local prototype.

## Architecture

1. Retain and verify the exact catalogue revision and architecture source identity at admission.
2. Prepare a bilingual lexical index, immutable hierarchy, optional ONNX document vectors, and typed relation adjacency from authoritative retained inputs. Reuse this requirement-independent work across edits.
3. Search every node in the selected roots. Fuse complete lexical and semantic candidate rankings before applying per-root limits. Do not make traversal depend on a parent's apparent requirement relevance.
4. Display substantive candidates plus unscored ancestors for orientation. Vocabulary overlap is an undirected association; it is never promoted into a typed architecture relationship.
5. An explicit `candidateReview: true` request freezes the admitted candidate cohort and retrieval method. A catalogue revision pin alone keeps its existing concurrency meaning. Detailed refinement uses the existing source-evidence protocol directly on these candidates, avoiding a second expensive hierarchy scoring pass.
6. In FULL mode, evaluate candidate relationships with the existing typed relation protocol. TAXONOMIES_ONLY reviews candidate source contributions without scheduling relation target work.
7. Preserve the managed operation, cancellation, source identity, continuation, and persistence mechanisms. Optional automatic refinement is unchecked by default, waits for a stable successful preview, and requires a configured generative provider.

## Evidence and semantics

- Local ranking scores are search signals. They are not probabilities, requirement necessity scores, or historical hierarchical relevance allocations.
- Parent/path nodes receive no invented assessment score.
- `candidate-review-v1` identifies the candidate-specific source-evidence policy. A source contribution is supported only by the validated response and an exact requirement excerpt. An explicit question stays unresolved; an absent source response stays unassessed.
- The existing SOURCES protocol provides functional contribution evidence. It does not yet implement every quality and constraint dimension of the richer requirement-node assessment model.
- Existing numerical hierarchical score semantics and legacy analysis behavior stay compatible.
- Relations preserve direction, type, source provenance, and proposed/accepted status. Rejected relations are excluded. A catalogue's root-level relation template does not justify an inferred leaf-level relationship.
- The bundled catalogue has sparse typed relationships; displaying few recorded links is an honest result. Do not import reference architecture answers as runtime relation evidence.

## Scope and isolation

- Candidate and relationship endpoints must both belong to selected roots and to the exact admitted catalogue/model revision.
- Empty root selection retains the established meaning of all admitted roots.
- Changing the selection cannot silently EXTEND a previous result that contains roots excluded by the new selection.
- The query embedding cache is bounded and partitioned by architecture source identity. Shared document indexes contain immutable catalogue content only.
- Retained-input availability and integrity are verified on each open, including warm caches. Cache identity includes catalogue definition and model identity where applicable.
- Continuations retain the original cohort so retries do not change when embeddings finish warming.
- Preview returns up to 12 substantive matches per root; admission independently selects up to 16 per root. Warmup can change the retrieval method between these stages. The admitted cohort is then fixed, and the UI describes this selection rather than promising an exact replay of the displayed shortlist.
- Candidate scope changes require a new review. The explicit source-only to FULL relationship extension preserves settled source answers and reviews the original unresolved subset with a stable retry identity.
- Ordinary hierarchical analysis and candidate review are distinct strategies in both API admission and UI recovery. Neither is reported as completed coverage for the other.

## User experience

The existing local preview remains the first visible result. It shows candidate components, paths, and genuinely recorded relationships, with provisional wording. The user can manually refine or opt in to automatic refinement after 1.5 seconds of stable input. Typing, source changes, or scope changes invalidate stale work through the existing operation controller. A local embedding-only provider cannot perform generative refinement.

## Validation

Test deep lexical matches surviving semantic retrieval, model warmup/failure fallback, cache isolation, navigation wrappers and scoped top-k limits, exact relation provenance, historical sources, source-only mode, durable candidate continuation, zero hierarchical provider calls, and scoped target work. Verify the frontend with its existing JavaScript contracts and responsive English/German browser fixtures. Report actual test and latency measurements without implying that a production vLLM server has been exercised unless it has.
