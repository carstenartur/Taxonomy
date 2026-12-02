# Bounded parent composition implementation plan

**Goal:** Preserve complete, valid child/group work when a joint parent request exceeds the unchanged provider budget, while explicitly retaining the missing parent model review as a semantic-review obligation.

**Architecture:** Keep the existing admitted single-call and grouped model paths. Extend the existing strict combination layer with a deterministic complete-group composition and a narrowly guarded unary-parent propagation. Reuse engine retention and reconciliation, preserve conflict rejection, and invalidate checkpoint execution fingerprints. No new provider, protocol codec, checkpoint kind or adoption path is required.

**Stack:** Java 25, Spring, Jackson, JUnit 5, the existing bounded synthesis driver and Maven reactor.

**Specification:** `docs/superpowers/specs/2026-12-02-bounded-node-composition-design.md`.

## Global constraints and ownership

- Edit only the isolated R13 worktree. R12 source, JARs, helpers, native runs and evidence remain immutable.
- Keep the 120,000-code-point, 229,376-byte and 30,000-estimated-token limits, complete schema/repair accounting and the preflight/send builder unchanged.
- No truncated summary, dropped source/question, semantic deduplication, invented model result, usage record or successful aggregate checkpoint.
- Preserve every exact question contract/discovery, source statement, answer, directed relation and preserved reference. Unknown or unsupported context and incomplete work fail closed.
- Root owns runtime, native mutations, Git publication, combined verification and final adoption. Task B owns only synthesis/encoding-boundary implementation and its tests; coordinate any expansion first. Maven is serialized; Task B may now acquire it.
- Review focus: exact preservation; accurate review provenance; fail-closed eligibility; no oversized provider call; no false aggregate/group claim; complete closure downstream; unchanged ordinary paths.

## Task 1: encode the contract as failing tests

- [ ] Inspect `NodeReformulationService.java`, `BoundedNodeSynthesis.java`, the input fingerprint definition, `BoundedNodeSynthesisTest.java` and `BoundedNodeSynthesisDriver.java` under `taxonomy-analysis`.
- [ ] Add meaningful tests for an oversized aggregate after all groups complete, preserving complete stable-order summaries and evidence with an explicit semantic-review finding and no `NODE_AGGREGATE` call.
- [ ] Add tests for the oversized known-shape unary parent with exactly one completed child and empty terminal contributions. Prove its own parent context is marked unreviewed and it does not falsely claim one sibling group.
- [ ] Add or retain negative cases for malformed/unsupported context, incomplete child/reference closure, pending terminal contributions, incompatible identities and irreducible leaves. Keep the ordinary single/aggregate path checks.
- [ ] Run focused red on unchanged production. Retain command, timestamps, exit code, log and Surefire reports under `.superpowers/sdd/2026-12-02-live-failures-followup/task-b/`.

## Task 2: implement the smallest strict composition

- [ ] Refactor the existing combination internals only as necessary to share complete union/conflict checks without forcing `GROUPED_SYNTHESIS` on a unary parent.
- [ ] Compose complete group summaries verbatim with stable labels and explicit absence of a joint model review. Add a durable `SEMANTIC_REVIEW` finding and keep truthful grouped provenance.
- [ ] Apply the unary fallback only when the known node-context structure proves eligibility and complete child/reference closure. Keep the full child summary and mark the actual parent's context unreviewed.
- [ ] Preserve normal single and model aggregate calls and all admission/transaction/repair checks.
- [ ] Increment the shared execution fingerprint boundary and document that it invalidates node-execution behavior without changing the existing lossless wire encoding.

## Task 3: green and actual-evidence reconstruction

- [ ] Run the same focused test selection green. Expand only to the existing reformulation/retention/reconciliation cases needed to cover this change.
- [ ] Use the retained actual EA group outputs and source-pinned inputs to reconstruct the aggregate and unary boundaries on the corrected implementation. Verify all eleven complete questions, original source, answers, directed relations, full group summaries and warning propagation. This is offline proof, not a new live run.
- [ ] Retain a complete patch including new tests, source pins, red/green receipts, actual-probe receipts and verification manifest. Leave the work uncommitted for independent review.

## Focused command

Run from the isolated R13 root with `JAVA_HOME=/workspace/scratch/a6b779775c59/toolchain/jdk-25.0.5.1+2` and `MAVEN_OPTS=-Xmx192m -XX:MaxMetaspaceSize=256m -XX:ActiveProcessorCount=2`:

```sh
/home/agent/.m2/wrapper/dists/apache-maven-3.9.16/9c464432/bin/mvn -B -o -pl taxonomy-analysis -am -Dtest=BoundedNodeSynthesisTest,NodeReformulationServiceTest -Dsurefire.failIfNoSpecifiedTests=false -Dtaxonomy.frontend.skip=true -Dmaven.build.cache.enabled=false -Dmaven.compiler.fork=true -Dmaven.compiler.meminitial=128m -Dmaven.compiler.maxmem=768m '-DargLine=-Xmx640m -XX:MaxMetaspaceSize=256m -XX:ActiveProcessorCount=2' test
```

If tests are placed in a new descriptive class, include that exact class in the recorded selection. Root later runs the combined graph/refinement build, publishes source, checks exact-head CI and admits a new runtime only after independent review.
