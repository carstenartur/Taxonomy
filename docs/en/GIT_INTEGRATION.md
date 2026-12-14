# Git Integration

The Taxonomy Architecture Analyzer uses **JGit** to provide full Git version control for Architecture DSL documents. The Git repository is stored in the application database (no filesystem required), giving you branching, commit history, diff, merge, and cherry-pick capabilities for your architecture models.

> **📌 For GUI-based guidance** on variants, merge, and version history, see [Workspace & Versioning](WORKSPACE_VERSIONING.md).

## Table of Contents

- [Overview](#overview)
- [Open an architecture file from GitHub](#open-an-architecture-file-from-github)
- [Data Model Layers](#data-model-layers)
- [Repository Architecture](#repository-architecture)
- [Branching](#branching)
- [Commit History](#commit-history)
- [Diff and Comparison](#diff-and-comparison)
- [Cherry-Pick](#cherry-pick)
- [Merge](#merge)
- [Conflict Detection](#conflict-detection)
- [Realistic Workflow Examples](#realistic-workflow-examples)
- [Materialization](#materialization)
- [Staleness Tracking](#staleness-tracking)
- [Hypotheses Lifecycle](#hypotheses-lifecycle)
- [Commit History Search](#commit-history-search)
- [Taxonomy Maintenance](#taxonomy-maintenance)
- [REST API Reference (for Developers & Automation)](#rest-api-reference-for-developers--automation)
- [Related Documentation](#related-documentation)

---

## Overview

Architecture DSL documents (`.taxdsl` files) are versioned in database-backed
JGit repositories. A saved semantic editor operation is a durable workspace
revision with its actor, rationale and inverse data; it is **not one Git commit
per edit**. Its undo/redo history survives application restart.

A Git checkpoint records a stable version of the complete working content.
Checkpoint creation is explicit, while publication, merge and other version
boundaries checkpoint pending edits as described in the [editor guide](ARCHITECTURE_EDITOR.md).
Immutable analysis snapshots and saved reformulation revisions remain separate
records; neither is silently replaced by the current workspace.

To share a requirement at a checkpoint and verify that the review still matches
the working copy, see [Review a Taxonomy requirement on GitHub](../features/github-review.md).

The Git commit history and the semantic operation journal answer different
questions. Review them together; a Git log alone is not the complete history of
individual editor decisions.

The Git state is exposed through the UI status bar and REST API, allowing you to monitor repository health, detect stale projections, and preview merge/cherry-pick operations before executing them.

![Context bar](../images/44-context-bar.png)

---

## Open an architecture file from GitHub

Select the local architecture you want to work with, open **View → Model source
(DSL)**, and choose **Open from GitHub…**. You need owner or maintainer access to
that local architecture. The dialog reads one file without configuring repository
synchronization or creating a local version.

Enter the source as three separate values:

| Field | Example | Meaning |
|---|---|---|
| Repository URL | `https://github.com/example/architecture-reference` | The GitHub repository, without `/blob/`, credentials, query parameters or a filename. |
| Branch, tag or full commit SHA | `refs/heads/feature/review` | The complete ref. Branch names containing `/` stay in this field. Use `refs/heads/` or `refs/tags/` to disambiguate a name. |
| File path within the repository | `architecture/architecture.taxdsl` | The exact relative path, including any directories below the repository root. |

The example URL is illustrative. Choose **Preview file**, then review the contents,
resolved source commit and SHA-256. A moved branch does not change this already
downloaded preview. **Load into editor** copies that preview into the DSL editor.
If the editor already contains text, first select the explicit replacement
confirmation. A changed editor document or selected architecture invalidates the
preview; load another preview before accepting it. Closing the dialog discards its
downloaded contents.

After loading, the source commit, path and hash remain visible as provenance **at
load time**. They describe the original source file, not later edits. Use **Parse**
or **Validate** to check the loaded DSL. The existing **Commit** and
**Materialize** commands remain separate, explicit operations with their existing
scope and access rules. This workflow does not push changes back to GitHub.

Only a regular UTF-8 file of up to 4 MiB is loaded. Includes, companion files,
submodules and symbolic links are not followed. Select a self-contained `.taxdsl`
document; opening a repository's README does not turn it into an architecture.

### Private repositories

Access uses the existing **server-side credentials of the selected local
architecture**. Ask the administrator to configure the repository-specific
`taxonomy.dsl.git.remotes.<repositoryId>.username` and `.token` secrets and bind
them to the intended GitHub repository with `.url` (or its existing `externalUrl`
metadata). Keep secrets in the deployment's secret configuration. There is no
token field in the dialog, and credentials must not be put into a URL.

Opening a file does not configure a whole-repository remote or change its topology.
Unconfigured public repositories can be read anonymously. For a private repository,
an unavailable file may indicate missing credentials or insufficient GitHub access
as well as an incorrect repository, ref or path. The dialog reports these cases
without revealing upstream responses or credential values.

The read-only API is `POST /api/workspace/external/document/preview`, with JSON
`{repositoryId, remoteUrl, ref, path}`. Its result includes `dsl`, the source
selection, `resolvedCommit`, `sha256`, `bytes` and `credentialConfigured`. It does
not create a commit or materialize the document.

## Data Model Layers

The system distinguishes between **imported canonical taxonomy data** (read-only in normal workflows) and **user-managed architecture overlays** (freely editable). Understanding this separation is essential for productive use.

### Layer 1 — Imported Taxonomy Baseline (read-only)

| Attribute | Description |
|---|---|
| **Node codes** | Hierarchical identifiers from the C3 Taxonomy Catalogue (e.g. `CP-1023`, `CR-1047`) |
| **Titles** | Official English names as published in the catalogue |
| **Descriptions** | Official descriptions from the catalogue |
| **Hierarchy** | Parent–child structure and level assignments |

These attributes are loaded from the Excel workbook at application startup. **Normal user workflows do not modify them.** When taxonomy elements appear in DSL documents, their titles and descriptions reflect the canonical catalogue values.

### Layer 2 — Architecture Relations, Mappings, Views, Evidence (user-mutable)

| Block type | Purpose | Example |
|---|---|---|
| `relation` | Directed links between elements | `relation CP-1023 REALIZES CR-1047 { status: accepted; }` |
| `mapping` | Requirement-to-element links | `mapping REQ-001 -> CP-1023 { score: 92; }` |
| `view` | Named subsets for diagrams | `view "CIS Overview" { include: CP-1023, CR-1047; }` |
| `evidence` | Justification for a relation | `evidence E-001 { relation: CP-1023 REALIZES CR-1047; text: "..."; }` |

These are the primary objects that users create, modify, and version-control in their daily architecture work.

### Layer 3 — Local Extensions and Annotations (user-mutable)

Extension attributes prefixed with `x-` can be added to any element or relation block. They are preserved during round-trip serialization but not validated by the system.

```
element CP-1023 type Capability {
  title: "Secure Voice";                // ← canonical (do not modify)
  x-alias: "SecVoice";                  // ← local annotation (user-defined)
  x-owner: "CIS Division";             // ← local metadata (user-defined)
  x-criticality: "high";               // ← local metadata (user-defined)
}
```

Common uses: project-specific aliases, ownership annotations, criticality ratings, review notes.

### Layer 4 — Taxonomy Maintenance (restricted)

Modifying canonical taxonomy data (titles, descriptions, hierarchy) is a privileged operation reserved for taxonomy administrators. See [Taxonomy Maintenance](#taxonomy-maintenance) for details.

---

## Repository Architecture

```
┌─────────────────────┐
│  DslGitRepository    │   JGit DFS repository
│  (database-backed)   │   Tables: git_packs, git_reflog
├─────────────────────┤
│  Branches            │   draft (default), main, feature/*
│  Commits             │   Full SHA, author, message, timestamp
│  Objects             │   Git blobs, trees, commits stored in DB
└─────────────────────┘
         │
         ▼
┌─────────────────────┐
│  RepositoryStateService  │   Tracks projection/index staleness
│  ConflictDetectionService│   Previews merge/cherry-pick
│  GitStateController      │   REST API for state queries
└─────────────────────┘
```

Key methods on `DslGitRepository`:

| Method | Purpose |
|---|---|
| `commitDsl(content, message, author)` | Create a new commit |
| `getDslAtHead(branch)` | Read current DSL content |
| `getDslAtCommit(sha)` | Read DSL at a specific commit |
| `getDslHistory(branch, limit)` | List commit history |
| `listBranches()` | List all branch names |
| `createBranch(name, startPoint)` | Create a new branch |
| `diffBetween(fromSha, toSha)` | Semantic diff between commits |
| `diffBranches(from, to)` | Diff between branch HEADs |
| `textDiff(fromSha, toSha)` | Unified text diff |
| `cherryPick(commitId, targetBranch)` | Port a single commit |
| `merge(fromBranch, intoBranch)` | Three-way merge |

---

## Branching

The default branch is `draft`. You can create feature branches to experiment with architecture changes without affecting the main branch.

Navigate to **Versions → Variants** and click **🌿 New Variant**. Enter the name (e.g. `feature/new-service`) and confirm with **Create**.

![Variant creation](../images/46-variant-creation-modal.png)

The variants panel shows all existing variants as cards:

![Variants browser](../images/47-variants-browser-tab.png)

As the project grows, multiple branches coexist — feature branches, review branches, and hotfix branches — each with their own commit history:

![Rich variants browser with multiple branches](../images/72-rich-variants-browser.png)

<details>
<summary>🔧 REST API equivalent (for automation)</summary>

```
POST /api/dsl/branches?name=feature/new-service&fromBranch=draft
```

</details>

The selected workspace and its current branch determine the working context. The historical `dsl.default-branch` preference no longer selects a repository branch (see [Preferences](PREFERENCES.md)).

---

## Commit History

A Git checkpoint, rather than each accepted editor operation, creates a commit with:

- **SHA** — Unique commit identifier
- **Author** — Authenticated user who made the change
- **Message** — Description of the change
- **Timestamp** — When the commit was created

Navigate to **Versions → History**. The timeline shows all commits with message, author, timestamp, and hash.

![Version history timeline](../images/66-versions-timeline.png)

In a real project, the timeline grows as the architecture evolves — with commits from multiple team members across different branches. The screenshot below shows a realistic timeline with dozens of commits spanning architecture refinement, relation reviews, and feature branches:

![Rich version timeline with multiple branches](../images/71-rich-version-timeline.png)

<details>
<summary>🔧 REST API equivalent (for automation)</summary>

```
GET /api/dsl/history?branch=draft
```

</details>

---

## Diff and Comparison

Two diff modes are available:

Click **🔍 Compare** in the context bar or history view. The comparison view shows three levels: summary, three-column grid, and DSL diff.

<details>
<summary>🔧 REST API equivalent (for automation)</summary>

| Mode | Endpoint | Output |
|---|---|---|
| **Semantic** | `GET /api/dsl/diff/{beforeId}/{afterId}` | Structured JSON showing added, removed, and changed elements and relations |
| **Unified text** | `GET /api/dsl/diff/text/{beforeId}/{afterId}` | Standard unified diff format (patch) |

You can also diff between branches:

```
POST /api/workspace/compare?leftBranch=draft&rightBranch=main
```

</details>

---

## Cherry-Pick

Port a specific commit from one branch to another:

In the **Version History**, select the desired commit and click the transfer action. The system shows a preview with conflict checking.

### Step-by-step: Cherry-picking a commit

**1. Before** — The draft branch has its own history. You want to bring a specific reviewed commit from the `review` branch:

![Timeline before cherry-pick](../images/73-cherry-pick-before.png)

**2. Preview** — Click the transfer action on the desired commit. The preview modal shows what will change.

**3. After** — Once confirmed, the cherry-picked commit appears as a new commit on the draft branch:

![Timeline after cherry-pick](../images/74-cherry-pick-after.png)

<details>
<summary>🔧 REST API equivalent (for automation)</summary>

```
POST /api/dsl/cherry-pick?commitId={fullCommitSha}&targetBranch=draft&expectedTargetHead={reviewedTargetSha}
```

</details>

Read `targetCommit` from the [cherry-pick preview](#cherry-pick-preview) and send that full SHA as `expectedTargetHead`. If the target branch has moved, the request returns HTTP 409. Open a new preview before trying again.

---

## Merge

Combine two branches using three-way merge:

In the **Variants Panel**, click **🔀 Integrate** on the desired variant. A preview modal shows the change summary.

After a successful merge, a confirmation toast is displayed.

<details>
<summary>🔧 REST API equivalent (for automation)</summary>

```
POST /api/dsl/merge?fromBranch=feature/new-service&intoBranch=draft
```

</details>

The merge strategy is RECURSIVE (standard Git behaviour). Fast-forward merges are performed when the target branch is a direct ancestor of the source.

---

## Conflict Detection

Before executing a merge or cherry-pick, you can preview the operation to check for conflicts:

During merge, the system automatically checks for conflicts. If conflicts are found, the conflict resolution dialog opens with a side-by-side view of the diverging content.

### Merge Preview

<details>
<summary>🔧 REST API equivalent (for automation)</summary>

```
GET /api/dsl/merge/preview?from=feature/new-service&into=draft
```

Response:

```json
{
  "canMerge": true,
  "fromBranch": "feature/new-service",
  "intoBranch": "draft",
  "fromCommit": "abc1234...",
  "intoCommit": "def5678...",
  "alreadyMerged": false,
  "fastForwardable": true,
  "warnings": []
}
```

</details>

### Cherry-Pick Preview

<details>
<summary>🔧 REST API equivalent (for automation)</summary>

```
GET /api/dsl/cherry-pick/preview?commitId={fullCommitSha}&targetBranch=draft
```

Response:

```json
{
  "canCherryPick": true,
  "commitId": "abc1234...",
  "targetBranch": "draft",
  "targetCommit": "def5678...",
  "warnings": []
}
```

</details>

### Operation Safety Check

<details>
<summary>🔧 REST API equivalent (for automation)</summary>

```
GET /api/dsl/operation/check?branch=draft&operationType=merge
```

</details>

The `RepositoryStateGuard` checks whether a write operation is safe to proceed on the given branch.

---

## Realistic Workflow Examples

The following examples show typical user workflows. Notice that **canonical taxonomy titles remain unchanged** — users modify relations, mappings, views, local extensions, and relation statuses.

### Example: Feature Branch with New Relations

A user creates a feature branch to propose new architecture relations:

**Base (draft branch):**
```
element CP-1023 type Capability {
  title: "Secure Voice";
  description: "Encrypted voice communication";
}

element CR-1047 type CoreService {
  title: "Core Communication Services";
}

relation CP-1023 REALIZES CR-1047 {
  status: accepted;
}
```

**Feature branch (feature/voice-gateway):**
```
element CP-1023 type Capability {
  title: "Secure Voice";
  description: "Encrypted voice communication";
  x-alias: "SecVoice";
}

element CR-1047 type CoreService {
  title: "Core Communication Services";
}

element CO-1011 type Component {
  title: "Voice Gateway";
  description: "SIP/RTP gateway for voice traffic";
}

relation CP-1023 REALIZES CR-1047 {
  status: accepted;
}

relation CO-1011 USES CR-1047 {
  status: proposed;
}
```

**What changed** (typical diff output):
- ✅ Added local alias `x-alias: "SecVoice"` to CP-1023
- ✅ Added new element CO-1011 (Voice Gateway)
- ✅ Added new relation CO-1011 → CR-1047
- ❌ No canonical titles or descriptions were modified

### Example: Cherry-Pick a Relation Status Change

A reviewer accepts a proposed relation on the `review` branch. The change is cherry-picked to `draft`:

The reviewer opens the **Version History** of the review branch, finds commit `a3f8c2d`, and transfers it to the `draft` branch using the transfer action.

The cherry-picked commit changes only the relation status:
```diff
 relation CO-1011 USES CR-1047 {
-  status: proposed;
+  status: accepted;
 }
```

### Example: Merge with Conflict on Relation Status

When two branches modify the same relation status, a conflict occurs:

- **Ours (draft):** `status: proposed;`
- **Theirs (feature-voice):** `status: accepted;`

The conflict resolution UI lets the user choose which status to keep, or manually compose the final content. Canonical taxonomy element titles are never part of such conflicts in normal workflows.

### Example: View and Mapping Changes

Users commonly modify architecture views and requirement mappings:

```diff
+view "CIS Architecture" {
+  include: CP-1023, CR-1047, CO-1011;
+  layout: hierarchical;
+}
+
+mapping REQ-001 -> CP-1023 {
+  score: 92;
+  rationale: "Core secure voice capability";
+}
```

---

## Materialization

DSL documents are **materialized** into the application database. This creates `TaxonomyRelation` entities from DSL relations, making them visible in the Graph Explorer, Relation Proposals, and Architecture View.

After changes, the **Git status bar** shows the status 'Projection stale'. Click **Materialize** in the status bar to update the database.

<details>
<summary>🔧 REST API equivalent (for automation)</summary>

Two materialization modes are available:

| Mode | Endpoint | Description |
|---|---|---|
| **Full** | `POST /api/dsl/materialize` | Replaces all relations with DSL content |
| **Incremental** | `POST /api/dsl/materialize-incremental` | Applies only the delta between two versions |

</details>

After materialization, the `RepositoryStateService` records the projection commit to track whether the database is in sync with the Git HEAD.

---

## Staleness Tracking

The system tracks whether the database projection and search index are in sync with the Git HEAD:

Open **Status** in the navigation bar to inspect the Git synchronization indicators, including projection/index staleness.


| Field | Meaning |
|---|---|
| `projectionStale` | Database relations differ from Git HEAD |
| `indexStale` | Search index differs from Git HEAD |

**Staleness logic:** If the last materialized commit SHA matches the current HEAD commit SHA, the projection is **not stale**. Otherwise, it is stale and should be re-materialized.

<details>
<summary>🔧 REST API equivalent (for automation)</summary>

Query staleness:

```
GET /api/git/stale?branch=draft
```

Response:

```json
{
  "projectionStale": false,
  "indexStale": false
}
```

</details>

The UI polls `/api/git/state` every 10 seconds to display a status indicator when the projection is stale.

---

## Hypotheses Lifecycle

Relations generated during LLM analysis are stored as **hypotheses** — provisional relations that require human review before becoming permanent:

```
PROVISIONAL  →  ACCEPTED  (creates TaxonomyRelation)
             →  REJECTED  (marked as rejected)
```

The `appliedInCurrentAnalysis` flag controls applying a hypothesis in the
current analysis without creating a permanent `TaxonomyRelation` or
accepted-branch commit. The flag itself is persisted on the
`RelationHypothesis` entity for auditing and reuse, but it is not a
lifecycle status like PROVISIONAL/ACCEPTED/REJECTED.

`GET /api/dsl/hypotheses` reads the selected Git branch once and returns each committed hypothesis with its scope-checked review ID, endpoints, type, decision and confidence. Newly published hypotheses carry the review ID in Git. Older analysis-session records require one matching review row for the same session and relation. Its `X-Taxonomy-Commit` header identifies the source. `Content-Location` carries the repository, workspace, branch, commit and any status filter as a reusable URL. The strong HTTP `ETag` covers the filtered list. For a central selection, send `workspaceId=`, `repositoryId` and `branch`. When several central repositories are accessible, choose one explicitly. A full optional `commitId` requires that revision to be the selected branch head. On a moved branch, read the new head and repeat with the intended commit. A missing or ambiguous review identity requires reconciling the retained hypothesis with the committed relation before review. The response reports the state and reason in `X-Taxonomy-Relation-Projection-State` and `X-Taxonomy-Read-Problem`.

Use `?view=working` for retained analysis metadata, session flags and uncommitted DSL materializations. Supporting evidence is available at `/{id}/evidence` under the same endpoint. These working reads carry `X-Taxonomy-Relation-Read-Model: WORKING` and have no Git precondition. For a review command, use the strong Git ETag from `GET /api/dsl/hypotheses/head` as its `If-Match` value.

---

## Taxonomy Maintenance

Modifying canonical taxonomy data (node titles, descriptions, hierarchy structure) is a **privileged administrative operation** that is separate from normal architecture work.

### When Taxonomy Maintenance is Needed

- Correcting an error in an imported catalogue title
- Updating descriptions to match a new catalogue revision
- Adding locally-defined extension nodes not present in the published catalogue

### How it Differs from Normal Workflows

| Aspect | Normal Architecture Work | Taxonomy Maintenance |
|---|---|---|
| **What changes** | Relations, mappings, views, evidence, local extensions | Node titles, descriptions, hierarchy |
| **Who performs it** | Any architect or analyst | Taxonomy administrator |
| **Frequency** | Daily | Rare (per catalogue revision) |
| **Review process** | Standard branch/merge workflow | Administrative review required |
| **Scope** | User workspace or feature branch | Shared baseline for all users |

### Recommended Process

1. Create a dedicated branch (e.g. `taxonomy-update/2026-q2`)
2. Modify element titles or descriptions in the DSL
3. Review changes with the taxonomy governance team
4. Merge into the shared branch after approval
5. Re-materialize to propagate changes to all workspaces

> **Important:** Normal user workflows should use `x-` extension attributes (e.g. `x-alias`, `x-note`) for local customizations rather than modifying canonical titles directly.

---

## Commit History Search

Commit history is indexed into Hibernate Search for full-text search. You can:

- Search across all commit messages and change content
- Find all commits that affected a specific element
- Find all commits that affected a specific relation
- View aggregated change history for an element

---

## REST API Reference (for Developers & Automation)

The following endpoints are intended for programmatic integration and automation. For daily work, use the graphical user interface (see [Workspace & Versioning](WORKSPACE_VERSIONING.md)).

### Git State

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/api/git/state?branch=draft` | Full repository state snapshot |
| `GET` | `/api/git/projection?branch=draft` | Projection/index freshness |
| `GET` | `/api/git/branches?branch=draft` | All branches with HEAD commits |
| `GET` | `/api/git/stale?branch=draft` | Quick staleness check |

### DSL Operations

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/dsl/materialize` | Full materialization |
| `POST` | `/api/dsl/materialize-incremental` | Incremental materialization |
| `POST` | `/api/dsl/merge` | Merge branches |
| `POST` | `/api/dsl/cherry-pick` | Cherry-pick a commit |
| `GET` | `/api/dsl/merge/preview` | Preview merge result |
| `GET` | `/api/dsl/cherry-pick/preview` | Preview cherry-pick result |
| `GET` | `/api/dsl/operation/check` | Safety check for write operations |
| `GET` | `/api/dsl/merge/conflicts?from=X&into=Y` | Merge conflict details (DSL content from both sides) |
| `POST` | `/api/dsl/merge/resolve?fromBranch=X&intoBranch=Y&expectedTargetHead=SHA` | Commit manually resolved merge content |
| `GET` | `/api/dsl/cherry-pick/conflicts?commitId=X&targetBranch=Y` | Cherry-pick conflict details |
| `POST` | `/api/dsl/cherry-pick/resolve?commitId=X&targetBranch=Y` | Commit manually resolved cherry-pick content |
| `DELETE` | `/api/dsl/branch?name=X` | Delete a branch (protected branches: draft, accepted, main) |

Pass the full `targetCommit` from the conflict details as `expectedTargetHead`. Manual merge resolution returns HTTP 428 when the precondition is missing and HTTP 409 when another commit has advanced the target. Reopen the conflict details before submitting a new resolution.

### Workspace Sync

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/workspace/sync-from-shared?userBranch=X` | Merge shared branch into user branch (pull) |
| `POST` | `/api/workspace/publish?userBranch=X` | Merge user branch into shared branch (push) |
| `GET` | `/api/workspace/sync-state` | Get sync status (UP_TO_DATE, BEHIND, AHEAD, DIVERGED) |
| `POST` | `/api/workspace/resolve-diverged?strategy=X&userBranch=Y` | Resolve diverged state (strategies: MERGE, KEEP_MINE, TAKE_SHARED) |
| `POST` | `/api/workspace/external/fetch` | Fetch all branches from external remote (EXTERNAL_CANONICAL only) |
| `POST` | `/api/workspace/external/push?branch=X` | Push shared branch to external remote (EXTERNAL_CANONICAL only) |
| `POST` | `/api/workspace/external/full-sync` | Fetch from external remote and merge into shared branch (EXTERNAL_CANONICAL only) |
| `GET` | `/api/workspace/external/status` | Get external sync configuration and timestamps |
| `PUT` | `/api/workspace/external/configure?externalUrl=X&topologyMode=Y` | Set external URL and topology mode (admin only) |

See [API Reference](API_REFERENCE.md) for full request/response schemas.

---

## Related Documentation

- [Workspace & Versioning Guide](WORKSPACE_VERSIONING.md) — user-facing guide for the workspace UI (context bar, history, variants, sync)
- [Repository Topology](REPOSITORY_TOPOLOGY.md) — workspace provisioning model, topology modes, and data isolation
- [User Guide](USER_GUIDE.md) — Architecture DSL section (§11g)
- [Architecture](ARCHITECTURE.md) — DSL storage architecture
- [Concepts](CONCEPTS.md) — DSL, hypotheses, and the canonical model
- [Preferences](PREFERENCES.md) — Configuring `dsl.default-branch` and remote push settings
- [Framework Import](FRAMEWORK_IMPORT.md) — How imported files are stored as DSL documents
