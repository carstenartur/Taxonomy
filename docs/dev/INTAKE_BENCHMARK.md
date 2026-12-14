# Reuse benchmark and architecture impact

Run from the root with Java 25. The [50-case English corpus](MAVEN_VERIFICATION.md#requirement-and-architecture-reuse-evaluation)
contains fixed requirement versions, a canonical architecture and independently labelled passages.
Production discovery and matching run with isolated persistence fixtures. No project data is sent.

## Offline checks

```bash
./mvnw -B -pl taxonomy-portfolio -am test -Dsurefire.failIfNoSpecifiedTests=false \
  -Dtest=RequirementIntakeCorpusTest,RequirementChangeImpactCorpusTest,IntakeBenchmarkTest
```

In `taxonomy-portfolio/target/intake-evaluation/`, `offline.csv` measures discovery and
exact-text fallback. `impact.json` measures nine changes against three previously
reviewed requirements. It checks the semantic diff and which decisions must be reopened
when text, a relation or a shared endpoint changes. The unchanged and formatting controls
must remain clean. This is a measurement of **recorded dependencies**. It does not show
whether a model would discover missing dependencies.

## Compare two live models

Use the same checkout for both runs. Follow the [vLLM setup](custom-llm.md) or
use an existing compatible endpoint. Use distinct model IDs and record the serving
engine, model revision, quantisation, hardware, scheduling and decoding settings with
the results. Start with the five-case pilot. Omit the `liveCases` argument from
**all three** calls for the full 50. Full runs make many billable calls.
Check the provider's cost policy first.

```bash
root="$(mktemp -d)"
cases="duplicate-exact-alarm,negative-access,element-parking-permit-register,relation-building-case-number,relation-negative-subsidy-different-program"
run_intake_model() {
  LLM_PROVIDER=CUSTOM_OPENAI CUSTOM_LLM_MODEL="$2" CUSTOM_LLM_URL="$3" \
    ./mvnw -B -pl taxonomy-portfolio -am test -Dsurefire.failIfNoSpecifiedTests=false \
    -Dtest=RequirementIntakeCorpusTest -Dtaxonomy.intake.evaluateLive=true \
    -Dtaxonomy.intake.runDirectory="$root/$1" -Dtaxonomy.intake.liveCases="$cases"
}
run_intake_model baseline "$SMALL_MODEL" http://127.0.0.1:8000/v1/chat/completions
run_intake_model reference "$LARGE_MODEL" http://127.0.0.1:8001/v1/chat/completions

compare_intake_runs() {
  ./mvnw -B -pl taxonomy-portfolio -am test -Dsurefire.failIfNoSpecifiedTests=false \
    -Dtest=IntakeBenchmarkTest -Dtaxonomy.intake.compareDirectory="$root" \
    -Dtaxonomy.intake.liveCases="$cases"
}
compare_intake_runs
```

Every observation records the SHA-256 digest of the complete serialized corpus,
including the unselected cases, all candidate requirements and the source DSL.
Both runs must match the checkout's digest. Recapture older observations that
lack this field. Do not assign a digest after the fact.
The per-case files in `$root/{baseline,reference}/live/` include the exact
suggestions, quotes, IDs, model, input, recorded HTTP attempts, reported usage and
elapsed time. The adjacent `offline/` directory holds the 50 control cases.
Use a fresh directory per run. Existing observations cannot be overwritten.
Retain both directories for audit. Avoid publishing raw files without inspecting
provider-generated text. The ephemeral CSVs under `target` reflect the last invocation.

`taxonomy-portfolio/target/intake-evaluation/comparison.json` contains:

* Selected, completed and jointly completed case counts. The paired scores use only
  cases completed by both providers. Missing files, mixed models, replay attempts,
  inconsistent source identities and mismatched labels fail comparison. A complete
  set of files with failed responses still produces a report and a failing check.
* Top-1, top-3 and top-5 counts requiring the correct source and classification in
  display order. Supporting passages require the labelled text on both sides.
  Exact matches can use one shared quote. Results include the deterministic equality check.
* False suggestions of the labelled kind on hard negatives and the number of affected
  cases. No assessed negatives means an unknown count. Different kinds have different
  numbers of candidate batches.
* Nearest-rank median and p95 of whole-case latency. Calls and token usage cover
  every observed transport attempt, including retries. Incomplete usage leaves totals
  and costs unknown. Rates, when provided, are flat estimates in EUR per million input
  and output tokens. They omit discounts, hosting and energy.

## Record actual decisions separately

Inspect the matching case JSON for rationale, text, ID and version. Optionally add
`review.json` next to `live/` in each run, then repeat `compare_intake_runs`.
Use an empty decisions array for rates only. Omit rates if unknown.
Replace the example fields with actual reviewer decisions and applicable prices.

```json
{
  "rates": {"inputEurPerMillion": 1.0, "outputEurPerMillion": 2.0},
  "decisions": [{
    "sha256": "<sha256 of the live case file from comparison.json>",
    "candidateId": "requirement:2",
    "reviewer": "<reviewer ID>",
    "reviewedAt": "2026-12-14T08:00:00Z",
    "accepted": true,
    "reason": "<why the source can actually be reused>"
  }]
}
```

Each decision binds to one suggestion in an exact, completed response. Duplicates,
stale digests and unknown candidates are rejected. `humanReuse.accepted` is null
without decisions. Interpret accepted against reviewed and report review coverage
against suggested. The file records what reviewers attest. It cannot change a
Taxonomy project or prove that a later Git merge happened.

## Five-case pilot on 14 December 2026

The selection above ran against two self-hosted llama.cpp b13171 CPU servers
using Taxonomy's CUSTOM_OPENAI gateway. Both used one slot, two threads,
8192 context tokens, seed 12345, temperature 0 and a generation limit of 2048.
The live test method ran in a separate JVM with a 170 MB heap after compilation.
Maven then read the individual observations and verified the paired report.
These measurements cover Q4_K_M weights served by llama.cpp. They do not measure vLLM throughput.

| Qwen2.5 Instruct | Complete | Top 1 / 3 / 5 hits out of 3 | Supporting passages | False suggestions on 2 negatives | Input / output tokens | Median / p95 per case |
|---|---:|---:|---:|---:|---:|---:|
| 0.5B | 5/5 | 2 / 3 / 3 | 3/3 | 0 + 2 | 13,462 / 2,094 | 23.318 / 25.699 s |
| 1.5B | 5/5 | 2 / 3 / 3 | 3/3 | 6 + 4 | 13,462 / 4,864 | 76.145 / 81.752 s |

Both runs made 25 HTTP calls. Counts on negatives refer to `negative-access`
then `relation-negative-subsidy-different-program`. An interrupted run for
each model was discarded before repeating the entire selection. The small
sample includes an exact duplicate. Human acceptance and financial cost are
unmeasured. No general accuracy or performance claim follows from five cases.

| Input | SHA-256 |
|---|---|
| Serialized corpus | `c4ac5897b22adc7ee8499d681d57adaefdc04b4b078a7aca5f2fd04a4d91ffb0` |
| 0.5B weights | `74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db` |
| 1.5B weights | `6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e` |

### Separate CPU run with vLLM

The same five cases also completed with Qwen2.5-0.5B-Instruct BF16 revision
`7ae557604adf67be50417f59c2c2f167def9a775` on vLLM 0.18.0 and PyTorch
2.10.0+cpu. The model SHA-256 was
`fdf756fa7fcbe7404d5c60e26bff1a0c8b8aa1f72ced49e7dd0210fe288fb7fe`.
A local HTTP adapter passed Taxonomy's structured chat requests through vLLM's
request parser to `LLM.chat` in a single CPU process. The native multiprocess
server could not initialise its sockets in this environment.

All 25 HTTP calls succeeded. The three positive sources ranked 2, 2 and 3 with
supporting passages. The two negatives produced 4 and 2 false suggestions.
Median case latency was 34.892 s and p95 was 46.611 s, with 13,462 input and
2,007 output tokens. Both the serving engine and weight format differ from
the preceding measurements. The observed difference cannot be attributed
to either factor alone.

These three historical measurements used the capture format at `69f513c`,
before mandatory per-observation corpus digests. Preserve their original files.
The current comparison rejects that earlier format.
