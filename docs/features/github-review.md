# Review a Taxonomy requirement on GitHub

Use [the CLI](../../tools/github-review.mjs) from the repository root with Node.js 24.18+.
It reads the [lifecycle API](../en/PROJECT_PORTFOLIO_API.md) for a checkpointed
workspace. The selected requirement, proposed model dependencies, recorded
decision and its supporting evidence travel together. Taxonomy remains the place
to review and accept any change.

## Prepare locally

Use the repository ID, workspace ID and branch of the selected working copy.
Supply a full `Basic …` or `Bearer …` header for a user with read access to that
workspace. The following Bash example prompts privately. Substitute your own
coordinates and issue URL. Choose a new output directory outside version control.

```bash
read -rs -p 'Taxonomy Authorization header value: ' TAXONOMY_REVIEW_AUTHORIZATION
export TAXONOMY_REVIEW_AUTHORIZATION
review=(
  --base https://taxonomy.example.org
  --repository repo-123 --workspace workspace-456 --branch draft
  --project HISTORY --requirement REQ-1
  --issue https://github.com/example/design/issues/42
  --pr https://github.com/example/design/pull/57
  --propose element:exporter
  --out "$HOME/taxonomy-review-42"
)
node tools/github-review.mjs prepare "${review[@]}"
node tools/github-review.mjs check "${review[@]}"
```

Omit `--pr` if there is no related pull request. Repeat or omit `--propose`
to select dependency IDs from the checkpoint's `dependencies` array. The tool
labels these proposals separately from the recorded decision. It refuses
pending changes, invalid evidence, missing proposals and ambiguous requirements.

Inspect `review.html`, `review.json` and the optional PR comment draft `pr.md`.
The HTML and JSON include requirement text, version, SHA-256, full Taxonomy Git
commit, workspace revision, status, review rationale if present, affected
dependencies and links. Reviewers need Taxonomy access to open the checkpoint.
Each `check` fetches the latest workspace, reads its exact Git checkpoint and
compares all three files. A moved commit or model revision invalidates the package
even when the selected requirement is unchanged. Prepare a new directory and
review it again if a check fails.

## Publish only after review

Check the issue's audience and the sensitivity of the text, identifiers and
internal URLs before sharing. Authenticate GitHub CLI separately. Confirm
`gh issue artifact create --help` and `gh issue artifact list --help` work.
The [issue artifact commands](https://cli.github.com/manual/gh_issue_artifact)
are in preview. The bridge supports GitHub.com issues, with an optional PR in
the same repository.

```bash
node tools/github-review.mjs publish "${review[@]}"
node tools/github-review.mjs verify-remote "${review[@]}"
unset TAXONOMY_REVIEW_AUTHORIZATION
```

Only `publish` writes to GitHub. It rechecks the local package and
[creates](https://cli.github.com/manual/gh_issue_artifact_create) a generic
document containing JSON and a self-contained HTML document. Each name includes
the same content digest prefix. Both remote commands
[read back](https://cli.github.com/manual/gh_issue_artifact_list) names, types
and complete bodies and recheck Taxonomy. Sequential retries fill in missing
artifacts and reject altered or duplicate ones. Avoid concurrent publishers.
The two writes and the Taxonomy read are separate operations. If interrupted
or flagged stale, inspect the issue before retrying. Existing artifacts remain
visible until a human removes them.

To discuss the review on a PR, copy the checked `pr.md` draft into a comment.
Run `verify-remote` again before accepting a decision in Taxonomy. GitHub edits
and approvals never trigger a model edit or merge.

The `ArchitectureLifecycleServiceTest#githubReview*` integration test uses two
actual Taxonomy checkpoints, a loopback HTTP fixture and simulated GitHub CLI
responses. It requires no GitHub credentials or external writes.
