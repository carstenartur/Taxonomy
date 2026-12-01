# Current portfolio mapping reads

## Intent

Restore usable architecture-context and project-portfolio loading for projects with large stored analyses. The authorized R10 reference QA exposed a lifecycle request taking 34.535 seconds, beyond the browser's 30-second budget. Its pre-reset diagnostic stack showed HSQL CLOB extraction while `PortfolioGitService` loaded current mappings. Those original diagnostic files were lost with the temporary environment; this observation is transcript evidence, not a preserved native timing artifact. Reproduce the loading defect with a fresh native regression before changing production.

## Design

Use a constructor projection `CurrentPortfolioElementMappingRow` shared by the Git projection and portfolio aggregation. Its sixteen scalar fields preserve all values those readers currently consume. Keep the existing project/scope/current-snapshot conditions and ordering. Make aggregation use the same explicit scope. Leave entity relationships, storage, payload readers, compatibility repository methods, API output and browser timeout unchanged.

## Approaches considered

- A scalar repository projection is the implementation choice: it makes the required read shape explicit and avoids snapshot/entity hydration.
- Global fetch-mapping or bytecode-enhancement changes would affect unrelated persistence paths and cannot express this read contract as directly.
- Increasing the timeout would leave unnecessary CLOB work and memory allocation in place.

This is a routine repair under the user's existing authorization to fix QA findings and continue; no new product requirement or design approval is assumed.

## Acceptance

The actual Git and aggregation services must return current mapping values and provenance using real Hibernate/HSQL repositories without selecting any of the four snapshot payload columns or loading snapshot/mapping entities. Scope and project isolation, current snapshot selection, ordering, decimal/zero scores and retained decision metadata must hold. Existing portfolio/report and tenant-boundary checks must remain green. Hosted CI and a measured real browser/API check on the repaired artifact are separate gates; neither unit tests nor old-build QA constitute three completed reference workflows.
