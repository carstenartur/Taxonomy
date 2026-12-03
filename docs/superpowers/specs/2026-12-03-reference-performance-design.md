# Reference playbook and retained-source performance

## Intent and scope

Execute the existing [reference architecture playbook](../../testing/reference-architecture-playbook.md) on a fresh, isolated Taxonomy runtime. Preserve the three canonical requirement texts, record each reached stage, and distinguish application processing, browser response and assistant-relay waiting time. The user's existing instruction authorizes running the playbook, correcting discovered weaknesses and publishing reviewed changes.

## Measured optimization

Every retained catalogue verification currently converts an already bounded database byte array through a growing `ByteArrayOutputStream`. A preliminary Java 25 probe using the shipped bilingual workbook found about 5.3 MB allocated per capture versus about 1.1 MB for an owned array copy and the same SHA-256 calculation. These are component measurements, not whole-analysis latency results.

### Approaches

- Keep stream capture for streams and add an owned-copy path for retained database arrays. This removes redundant buffer growth while preserving fresh integrity validation. This is the selected implementation choice.
- Cache an unverified array or digest across requests. This would complicate corruption detection and authority isolation and is outside this change.
- Change model budgets or omit analysis work to shorten a run. Such a configuration changes the workload and cannot demonstrate this optimization's effect.

## Required behavior

- Keep the 64 MiB retained-input bound, sanitized failures and interrupt preservation.
- Copy caller-owned bytes before retaining or hashing them; parser and storage consumers cannot mutate retained content.
- Keep every database reference length and SHA-256 check, including warm accesses.
- Keep stream reading and its resource ownership unchanged.
- Add no production dependency and retain Maven as the verification entry point.
- Report raw samples and sample counts. Label synthetic, replayed and assistant-relay evidence separately from real model inference.

## Additional measured source-read work

Analysis admission calls the editor's full read method, which eagerly reads the entire Git history although admission only consumes the selected source and its identity. A Java 25 probe of the real Git repository on a 1,000-commit in-memory branch found approximately 14.5–15.0 ms for head/history/source versus 0.13–0.14 ms for the same head/source. This isolates the Git calls and does not measure complete HTTP latency.

Add an explicit source read sharing the existing version-selection implementation and omit only the unused Git history. Keep the ordinary editor read, semantic history, undo targets, authorization, reachability, status and checkpoint checks unchanged. Do not introduce a cross-request source cache. The analysis admission consumer uses the new read; interactive editor consumers retain the full read.

## Acceptance

Focused native tests must prove immutable captures, boundary handling and cancellation. Existing retained-source, snapshot and preview regressions must pass. Repeat the component measurement against the implementation and compare authenticated warm preview requests where the runtime permits. Record all reference cases and export/UI checks with explicit results and limitations; an unfinished or partial architecture cannot be labeled fully accepted.
