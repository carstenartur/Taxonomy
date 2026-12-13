# GitHub architecture document opening

## Purpose

Open one TaxDSL architecture stored inside a mixed-content GitHub repository. The
repository may also contain requirements, source records and evaluation reports.
The user explicitly requested this capability while setting up a separate
initially private reference project. Case-specific content stays out of this
application repository.

## Design decision

Use a bounded, read-only GitHub document preview, then the existing DSL editor
adoption, commit and materialization workflow. Keep the internal
`architecture.taxdsl` storage format unchanged. The existing external Git sync
transfers whole repositories and is not appropriate for importing one file from a
subdirectory. A second import/journal implementation would duplicate existing
working-copy semantics. Targeted remote publication is a separate capability.

## Contract

`POST /api/workspace/external/document/preview` takes an explicit `repositoryId`,
`remoteUrl`, `ref` and repository-relative `path`. It returns `dsl`, the resolved
source coordinates, `resolvedCommit`, `sha256` and `credentialConfigured`.
The server resolves branches, tags or full commit IDs to an immutable commit,
reads only a regular UTF-8 TaxDSL file within a bounded response size and never
follows redirects or writes to GitHub. Paths cannot escape the repository or
traverse symbolic links or submodules. Credentials remain in the existing
server-side configuration, are bound to an authorized repository target, and
never appear in request payloads, URLs, logs or browser storage.

The GUI adds an explicit opening action to the existing model-source editor.
Preview and adoption are separate actions. Source commit/path/digest remain
visible. A context switch or a changed local draft invalidates adoption. Replacing
an existing draft requires an explicit confirmation. No remote configuration,
commit, materialization or publication occurs implicitly.

## Acceptance

- A nested file in a public repository can be previewed and adopted.
- A private repository uses only appropriately scoped configured credentials.
- A wrong target, path traversal, symlink, invalid UTF-8, oversized response and
  upstream failure produce bounded, sanitized failures.
- Branches with slashes, tags and immutable commit references remain unambiguous.
- Existing draft/context changes prevent stale adoption.
- The existing local commit/materialization behavior is reused unchanged.
- Unit and GUI contract tests exercise these boundaries; unexecuted tests are
  explicitly reported rather than inferred from a successful build.
