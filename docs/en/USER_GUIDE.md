# Taxonomy Architecture Analyzer — User Guide

> **This guide covers the primary way to use the Taxonomy Architecture Analyzer: the web-based GUI.**
> Browser workflows come first. Explicitly labelled API operations do not imply that a corresponding GUI control exists.
> For automation and scripting, see the [API Reference](API_REFERENCE.md).

The screenshots use deterministic mock or declared demo data. The [capture record](../images/documentation-screenshots.json) identifies their exact source revision and image hashes; example scores do not assess a live provider's quality.

## Fastest Path — Your First Analysis in 5 Steps

| Step | Action | Where |
|:---:|---|---|
| **1** | Sign in with your assigned account; use the documented bootstrap procedure only for initial local administration | Login page at `http://localhost:8080` |
| **2** | Enter the need you want to assess | Open **Requirement** and type in the business requirement text area. |
| **3** | Generate the analysis and architecture view | Select **Architecture View**, then **Analyze with AI**. |
| **4** | Inspect the results | In **Requirement**, open a scored taxonomy node. In **Architecture**, select **Current analysis** to review the proposed elements and relationships. |
| **5** | Export the displayed result | In **Architecture**, keep **Current analysis** selected, open **Export**, and choose a format such as SVG or PDF. |

> **Security:** There is no reusable default password. Use your assigned account. For initial local-administrator setup, follow the configured password or owner-only bootstrap-file procedure. Production local login and Keycloak/OIDC have different setup requirements; see [Security](SECURITY.md) and [Keycloak setup](KEYCLOAK_SETUP.md).

> **Example requirement:** _"Provide an integrated communication platform for hospital staff, enabling real-time voice and data exchange between departments."_

The system evaluates the selected taxonomy scope hierarchically and preserves partial results, explanations and progress. Assessed, excluded, open and unselected nodes are distinct; not every catalogue node receives an independent model assessment. A full run can propose typed architecture relationships for review and export.

![Scored User Applications branch with deterministic mock values](../images/15-scored-taxonomy-tree.png)

**Ready for more?** Continue reading for the full guide, or jump to [Architecture View](#7-architecture-view) to understand how the architecture is generated.

> 💡 **New users:** Start with the core workflow (Analyze → Architecture → Export).
> Continue with [requirement clarification](#requirement-clarification-workflow) to turn questions into recorded decisions, and [analysis scope and progress](#analysis-scope-and-progress) to control the work.

<a id="architecture-source-context"></a>
## Keep the source while moving between architecture views

The shared navigation keeps analysis, projects, requirement detail, architecture
workbench, editor and versioning connected. The context identifies the architecture,
project and requirement with readable names and business keys. The current text
version, source version and selected model stand have separate meanings.

The project overview and analysis initially collapse this context on all screen sizes.
The summary keeps the selected stand and read-only, pending publication, conflict or
review indicators visible. Open the line showing the architecture title and current selection to reveal the
context and **Requirements, realization and history**. Without an architecture context,
the line uses **Selected context**. Requirement detail, the saved architecture
workbench, editor and versioning show the context expanded.

Inside the context, expand **Technical details** for exact repository/workspace
identities, the full commit and available snapshot/version IDs. Existing contextual help links explain the
currently selected workflow.

| View | Which source or stand it represents |
|---|---|
| Analysis | The active analysis draft or the explicitly loaded saved result; opening it does not create a project requirement. |
| Projects | The selected project's current portfolio in its workspace. The architecture can also serve later projects. |
| Requirement detail | The stable requirement and its current text version, with earlier versions and separately selected snapshots. |
| Architecture workbench | The frozen analysis snapshot and its original requirement version. |
| Architecture editor | The current working model or explicitly selected semantic revision/Git checkpoint; it may differ from the source snapshot. |
| Versioning | The selected architecture's branches, checkpoints and integration state. |

The current requirement header may show version 2 while a selected historical
model contains version 1. Historical selection does not rewrite the current text
or the snapshot source. **Show current working state**, **Refresh** and browser
Back/Forward keep editor, lifecycle and context on the same loaded model. Earlier
revisions and Git checkpoints are read-only, without today's portfolio overlay.

The saved architecture workbench identifies the project, requirement and analysis.
**Requirement and evidence** returns to that exact analysis; **Clarify requirement**
opens its clarification area. **Project portfolio** selects the corresponding
project. These links retain the explicitly selected workspace, including a shared
workspace, instead of relying on another tab's active selection.

**Open architecture working state** opens the recorded repository and branch's
current editor state. It does not import the analysis result into the editor or
edit the immutable snapshot. The editor retains **Return to source analysis**,
even after a private workspace is created. If the source repository or branch
is missing, the workbench explains why this editor action is unavailable.

**Preview adopting this snapshot** starts an explicit frozen-analysis handoff. Create
an editable private copy when required, then choose **Preview snapshot adoption**.
The preview identifies the independent source and target revision and lists added
and reused elements/relations. Existing names, descriptions, ownership and relation
review decisions are preserved; differing recorded values are shown for comparison.
Type or source-identity collisions block acceptance. New relations stay proposed.

**Adopt this frozen snapshot** records one undoable editor operation. The named
canonical view retains the exact recorded relation membership and source provenance,
including the original requirement version; later requirement edits do not replace
that evidence. Select **Full editable architecture** to work across the entire model.
Opening the same adopted source again reuses its existing view. Its source link still
returns to the original repository, workspace and branch after creating a copy.

Accepted editor changes are durable operations with their own undo/redo history.
Use **Create checkpoint/version** to record a Git version. The element and history
lists scroll independently and can be focused with the keyboard.

Open **Catalogue responsibilities** in the analysis view to import or export Excel assignments.
The export writes one row per direct assignment. Descendants continue to inherit their parent's
responsibility when you reimport the workbook.

Choose an `.xlsx` file to see a preview of the first worksheet. Select the taxonomy ID column
and the organizational unit column, then indicate whether the first row contains headings.
For example, `bp-1000 Business process` matches `BP-1000`. Use a unique organization name,
an existing organization ID, or a path such as `Administration / Personnel`. Review the
proposed new units and any row errors before applying all changes together. Empty organization
cells are skipped.

If some IDs are absent from the selected catalogue, enable **Skip unknown taxonomy IDs**
and preview the assignments again. The preview lists the count and original Excel row
numbers of all skipped assignments. Only valid assignments are applied; skipped rows
do not create organizational units. The import does not infer a parent node or a replacement
responsibility from an unknown ID. Ambiguous IDs or organization names and conflicting
assignments still require correction. If no changes remain, applying the import stays
disabled. The option starts unchecked whenever you select a new file.

<a id="analysis-requirement-promotion"></a>
## Save an analysis as a project requirement

From the analysis page, enter text and select **Analyze with AI** to analyze a draft. **Review in an existing project** opens the intake, where you can create a requirement, link an existing one, or propose a new text version. **Create a project with this text** carries the text into a new project. On the requirement detail page, choose a text version and click **Analyze selected version**. When the job finishes, that version stays selected for another run. The queued job and its retries use the version you selected, even if another tab edits the requirement.

When an analysis starts, it records the selected model, the analysis scope and the rules from the architecture brief. If an older model has no catalogue reference, its historical catalogue remains unknown. A new analysis records the catalogue generation used for that run separately. When an explicitly referenced generation cannot be read, the start returns a conflict.

Saving a working analysis into a project is an explicit action. Review the incoming
text and choose `NEW`, `CHANGE` or `LINK` in the
[intake workflow](PROJECT_REQUIREMENT_PORTFOLIO.md#requirement-intake). Candidate
suggestions do not silently create a requirement or replace an existing version.

To save a new version of an existing requirement, the loaded analysis context must
identify its original requirement version. A missing or now outdated source version
produces an explicit notice. Open the requirement details, compare the current
version and decide again; the action does not silently retarget the newest text.

If you type more while saving, the submitted text and newer draft remain separate.
The submitted version can be saved successfully while the form stays open with your
newer edits. **Open saved requirement** opens the saved result in a new tab; it does
not discard the later draft. `LINK` also retains your entered text because linking
does not replace the stored requirement wording. A pending Git checkpoint retains
the exact operation for retry; check publication state before treating the saved
contribution as a completed Git version.

<a id="requirement-clarification-workflow"></a>
## Clarify a requirement through architecture and decisions

The architecture remains available after a project ends. A later project can
contribute a new requirement, a new version of an original requirement or a link to
it. Use the [intake review](PROJECT_REQUIREMENT_PORTFOLIO.md#requirement-intake) to
choose `NEW`, `CHANGE` or `LINK` explicitly. The original identity and later project
contribution remain traceable.

In **Requirements, realization and history**, compare **Text version in selected stand**
with the reviewed version. Partial/complete realization is a human review against
exact architecture dependencies. Changed text or evidence requires renewed review;
an analysis score is not implementation progress. See the
[lifecycle guide](PROJECT_REQUIREMENT_PORTFOLIO.md#architecture-lifecycle),
[Git history](PROJECT_REQUIREMENT_PORTFOLIO.md#requirement-history) and
[conflict reconciliation](ARCHITECTURE_EDITOR.md#editor-version-reconciliation).

Use **Projects** and the requirement detail page for a saved, reviewable workflow,
rather than treating an exported diagram as the end of the analysis.

| Stage | What you do | What remains separate |
|---|---|---|
| Establish the source | Save/import the requirement and select its version and analysis snapshot. | Original wording and earlier versions are retained. |
| Inspect the proposal | Request a reformulation offer and inspect its text, architecture references and questions. | A stored initial draft or a completed run is not approval. |
| Resolve decisions | Answer, defer or mark questions not applicable; review conflicts and edit proposed statements. | The model does not answer on your behalf; manual drafts are protected. |
| Review adoption | Review the exact saved final text and warnings, provide a rationale and explicitly confirm. | Adoption creates/activates a requirement draft, not an approved architecture. |
| Analyse again | Separately request a new analysis of the adopted version. | Earlier evidence is retained; inherited decisions keep their origins. |
| Preserve the rationale | Export a saved revision or adoption receipt and create an explicit checkpoint when needed. | Unsaved browser text is not included in a historical export. |

A saved analysis may already contain questions for the architect. In the requirement detail page, open the desired snapshot under **Analyses** and choose **Answer analysis questions…**. Record your decision and select **Reword affected sections**. Review the proposed changes before adopting and analysing the new requirement version. In the training portal example, this lets you decide who may read audit logs while preserving the separate rule on instructors viewing learner progress.

**Illustrative example, not a recorded model result:** “Staff must be able to
record working hours on mobile devices” may require a decision about offline
capture or who may correct entries. The benefit is not just a rewritten sentence:
you review the architecture context of a question, retain your answer and carry
that decision into the next explicitly adopted requirement version.

Historical proposal reports use the source and architecture evidence frozen for
that record, not today's catalogue. Traceability does not certify semantic
completeness or guarantee that a later model call will reproduce the same answer.
See [Project portfolio](PROJECT_REQUIREMENT_PORTFOLIO.md) and the
[architecture editor](ARCHITECTURE_EDITOR.md) for the corresponding saved workflows.

### Return after closing the browser

Once the server accepts the analysis, you can close your browser. Sign in with
the same account and open the same workspace, repository and branch to see the
current progress or the saved result. For targeted reviews the last saved live
view reopens. Open an element or a relationship to inspect its rationale. Direct
and indirect matches remain distinct from the subsequent assessment.

Signing in does not start a second analysis. Paused assessments wait for your
decision under **Details / Continue**. **Cancel run** explicitly stops the work.
Unsent edits and interactive questions that need an answer still require your
attention. **Projects** also shows your active and recently finished analysis
jobs after a browser change.

### Resume stored project Copilot work

Opening a requirement, refreshing its status or restoring the page only reads the saved operation. To resume interrupted processing, choose **Resume processing** in the project Copilot panel. It uses that operation's recorded settings, even if defaults have since changed, and can finish pending result processing. Business editing and analysis execution permissions are both required. Cancelled operations cannot be resumed. If the response is uncertain, refresh the saved status before deciding whether to retry; the browser does not automatically repeat the POST.

After a memory stop with an uncertain provider request, open **Check saved analysis state**. The [job centre guide](PROJECT_REQUIREMENT_PORTFOLIO.md#portfolio-journal-recovery) explains how to retry or skip individual questions.

<a id="analysis-scope-and-progress"></a>
## Select scope and interpret progress

For automatic analysis and Copilot, choose the taxonomy roots and either the
full mode or **Node assessment only**. The choice is frozen with the run and retained
through compatible retry/continuation and JSON exchange. Changing the controls
for a future run does not reinterpret an earlier result.

**Add more taxonomies:** Keep the requirement unchanged, select additional areas
or **All taxonomies**, then click **Copilot** or **Analyze with AI** again. Both
actions retain the saved assessments and explanations and process only new or
unfinished work within the current selection. Completed assessments, including
validly excluded branches, do not cause another provider request. If the selection
is already fully assessed and the mode and architecture-view option are unchanged,
the existing result is shown.

The selection controls the next work; **Result scope** shows the complete retained
result. For example, selecting CP after a partly completed BP analysis adds CP while
keeping the unfinished BP areas open. **All taxonomies** also includes the unfinished
BP assessments. If a run is active, paused or its outcome is unknown, starting again
opens its analysis status. Your new selection is retained without starting a second run.

A changed requirement, provider selection, analysis language or model basis starts
a new analysis. Locally edited assessments and explanations are not silently
overwritten: analysis status lets you load the saved result or explicitly start a
new analysis. If an extension is rejected because its saved basis changed, for
example the server's default provider, the previous results remain available and
analysis status offers **Start a new analysis
with the current selection**. The same action is available after a confirmed
cancellation; the partial result remains visible until you choose it. That explicit
choice replaces the visible results.

Selected roots limit scoring and relationship sources. In full mode, compatible
relationship targets in other taxonomies can still be searched. Taxonomies-only
mode does not perform relationship discovery or relationship-dependent architecture
derivation; it must not be presented as a completed full architecture analysis.

After a saved **Node assessment only** run, **Add relationship search** adds the relationships while retaining the existing scores and explanations. This step uses the original requirement, taxonomy and provider selection. It remains available in the same workspace after reload. Changed inputs, edited or independently extended assessments and explanations, and older imports without a matching saved run receive an explanation; start a new node assessment in that case. A paused relationship search or one completed with open assessments can be continued through those assessments.

Once an extension is accepted, its result supplies the architecture view and
relationship report. An earlier view for a smaller scope does not describe the
extended result. **Node assessment only** has no relationship view; the previous
result remains visible until acceptance or if the extension is rejected.

Each selected taxonomy keeps the same position and node bar throughout node assessment and relationship search. The list is initially expanded and can be collapsed. No fixed percentage is shown until the work scope is known.

| Display | Meaning |
|---|---|
| Taxonomy metrics | Total nodes, processed nodes, nodes with a score above zero, and percentages already allocated to leaves. Processed includes direct assessments and descendants excluded by a valid parent decision. Leaf allocation does not count parent budgets or independent product suitability scores again. |
| Node bar | Open, excluded, zero-scored and positive nodes have distinct colours. Older results without positive-node counts use a neutral colour and identify that count as unknown. |
| Relationship search | In the same bar, fully checked positive source nodes turn green and unresolved sources turn orange. A border marks the current search scope. A completed source assessment need not find a relationship. The separate total bar counts search tasks; a single source can require several tasks. |
| Relationships found | The number of search results; this is not a measure of work progress or human approval. |

Cancellation or failure does not fill the remaining bars. Status codes, memory figures and connection details are available under **Technical details**. **Hide** closes the display while work continues. Reopen it through the **Analysis status** button in the requirement workspace.

Directly assessed nodes, descendants excluded by a valid zero assessment, open
nodes and unselected nodes are different. A budget stop, a failed answer or an
unvisited branch is not a negative finding. Validated answers can be reused when
resuming compatible work. “All planned tasks completed” concerns the configured
plan, not proof that every possible relationship has been found.

Scores are relevance weights/suitability or embedding similarity under their
respective contracts, not calibrated probabilities or proof of necessity.
Local ONNX supplies embeddings for search/scoring, not generative relationship
assessment or reformulation. Language quality depends on the selected provider
and model; German and English interface support does not establish equal model
quality. See [Grouping and scoring](TAXONOMY_SCORING.md).

---

## Table of Contents

[Requirement clarification](#requirement-clarification-workflow) · [Analysis scope and progress](#analysis-scope-and-progress)

1. [Overview](#1-overview)
2. [Getting Started](#2-getting-started)
3. [Understanding the Interface](#3-understanding-the-interface)
4. [Analyzing a Business Requirement](#4-analyzing-a-business-requirement)
5. [Exploring the Taxonomy](#5-exploring-the-taxonomy)
6. [Working with Analysis Results](#6-working-with-analysis-results)
7. [Architecture View](#7-architecture-view)
8. [Using the Graph Explorer](#8-using-the-graph-explorer)
9. [Working with Relation Proposals](#9-working-with-relation-proposals)
10. [Exporting Results](#10-exporting-results)
    - [Generating Reports (MD/HTML/DOCX)](#10a-generating-reports-mdhtmldocx)
    - [Configure a decision report (Word/HTML/JSON/Visio)](#configurable-decision-report)
11. [Search](#11-search)
    - [Quality Dashboard](#11a-quality-dashboard)
    - [Relations Browser](#11b-relations-browser)
    - [Requirement Coverage](#11c-requirement-coverage)
    - [Architecture Gap Analysis](#11d-architecture-gap-analysis)
    - [Architecture Recommendation](#11e-architecture-recommendation)
    - [Architecture Pattern Detection](#11f-architecture-pattern-detection)
    - [Architecture DSL](#11g-architecture-dsl)
12. [Versions Tab](#12-versions-tab)
13. [Git Status and Context Bar](#13-git-status-and-context-bar)
14. [Administration](#14-administration)
15. [Relation Types Reference](#15-relation-types-reference)
16. [Tips and Best Practices](#16-tips-and-best-practices)
17. [Glossary](#17-glossary)
18. [Troubleshooting](#18-troubleshooting)

---

<a id="guide-section-1"></a>
## 1. Overview

The **Taxonomy Architecture Analyzer** helps architects, analysts and requirements engineers in public administration and enterprises turn natural-language requirements into reviewable architecture proposals using the C3 Taxonomy catalogue. It connects catalogue analysis, decision questions, explicit requirement adoption, separate reanalysis and historical evidence. Supported input languages and result quality depend on the configured provider/model, not just the interface language.

**Who is this guide for?**

- **Requirements Engineers** who need to classify and map requirements to architecture elements.
- **Architects and Capability Planners** who build and review catalogue-based architecture prototypes and cross-layer dependencies.
- **Analysts** exploring the taxonomy structure and reviewing AI-generated relation proposals.

**What you can do with the application:**

| Task | Where to find it |
|---|---|
| Analyze a requirement and see matching taxonomy nodes | Right panel → Business Requirement Analysis card |
| Browse the taxonomy in different visual layouts | Left panel → view switcher buttons |
| Drill into why a node scored highly | Click 📋 on any scored node |
| Search for taxonomy nodes (full-text, semantic, hybrid, graph) | Right panel → 🔍 Search Taxonomy panel |
| Find semantically similar nodes | Click 🔍 Similar on any taxonomy node |
| Trace upstream/downstream dependencies | **Graph** tab → Graph Explorer |
| Run requirement impact analysis | Graph Explorer → 🎯 Req. Impact button |
| Identify architecture gaps | API: `POST /api/gap/analyze` (§11d) |
| Get architecture recommendations | API: `POST /api/recommend` (§11e) |
| Detect architecture patterns | API: `GET /api/patterns/detect` (§11f) |
| Enriched failure impact with requirement correlation | **Graph → Enriched Impact** (§8) |
| Review and accept or reject AI-generated relation proposals | Right panel → Relation Proposals panel |
| View quality metrics for relation proposals | Right panel → 📊 Quality Dashboard panel |
| Record and analyse requirement coverage | Right panel → 📋 Requirement Coverage panel |
| Browse, create, or delete taxonomy relations | Right panel → 🔗 Relations Browser panel |
| Export a diagram or scoresheet | **Architecture → Export** (formats depend on available results/capabilities) |
| Save analysis as JSON | **Architecture → Export → JSON** |
| Load a saved analysis | **Architecture → Export → Load Scores** |
| Manage user accounts or server settings | Open **Tools → Administration / Server settings**; administrator entries depend on server capabilities |

> For the REST API reference used by developers and integrators, see [API Reference](API_REFERENCE.md).

In the [decision report](DECISION_RATIONALE_REPORT.md#source-process-review), you can read handoffs against the original passages and compare them with the model evidence for the same duty.

---

<a id="guide-section-2"></a>
## 2. Getting Started

### Opening the Application

Open your web browser and navigate to the application URL (for example `http://localhost:8080` when running locally, or the deployed URL provided by your administrator).

Sign in using the installation's configured local login or Keycloak/OIDC. Ordinary users use their assigned accounts. The local bootstrap password is for initial administration, not a shared user credential. Available actions depend on your role and workspace authority; opening an admin panel does not grant additional server permissions.

> **Security:** Keep application access behind the documented HTTPS and authorization configuration. Initial local-administrator and Keycloak setup are separate paths; follow [Security](SECURITY.md) and [Keycloak setup](KEYCLOAK_SETUP.md).

**First-time users** will see a **Welcome overlay** with a 3-step guide explaining how to get started:
1. Describe your requirement in the text area
2. Click **Analyze with AI**
3. Explore the results

Click **Got it — let's start!** to dismiss the overlay. The overlay will not appear again on subsequent visits (stored in your browser's localStorage). To reset the onboarding, open the browser console and run `TaxonomyOnboarding.reset()`.


### Checking AI Availability

Expand **System status** below the work-area navigation to inspect provider readiness:

- 🟢 **Green badge** — provider readiness is reported. Check capability support: local embeddings do not enable generative relationships or wording synthesis.
- 🔴 **Red badge** — no LLM provider is configured; analysis is unavailable. Contact your administrator.

Open **Help → About this application** on the analysis page and find **AI and models**. The local encoder shows its status and the expected model under **Configured embedding profile**. After loading, **Loaded embedding artifact** shows the model and tokenizer checksums and the inference identity. **Verified upstream bundle** means the loaded files match the pinned bundle, whose origin, license and revision are shown. Other loaded bundles are marked **Custom or unknown origin**.

**Server-configured analysis provider** shows the installation's default provider and execution mode. A particular analysis uses the provider selected for that run.

---

<a id="guide-section-3"></a>
## 3. Understanding the Interface

The application is divided into two main panels side by side.

![Analysis workspace before the first run, with commands, work areas and collapsed status/context details](../images/01-full-page-layout.png)

### Left Panel — Taxonomy Tree

The left panel (wider column) displays the **Taxonomy Tree**. This is the full catalogue of C3 capabilities, services, roles, and information products.

At the top of the left panel you will find:

- **View switcher buttons:** 📋 List | 📑 Tabs | 🔆 Sunburst | 🌳 Tree | 🏆 Decision | 📋 Summary — switch between different visualisations of the taxonomy.
- **Expand All / Collapse All** — expand or collapse all nodes in the current view.
- **Taxonomy root selector** (Tree view only) — choose which taxonomy root to display.
- **Descriptions toggle switch** — show or hide the description text for each node.

The legend directly above the results explains the colours in the selected view.

![Match colours for the list view](../images/10-match-legend.png)

Each taxonomy node row shows:
- The **node name** and its hierarchical code.
- A **score bar** and percentage (visible after analysis).
- **Node actions (⋯)** — open a node's available actions, including its explanation and graph tools.

![Left panel — taxonomy tree in List view](../images/02-left-panel-list-view.png)

Exports and saved-analysis import are in **Architecture → Export**. **Load Scores** is available within that section even without existing scores.

### Right Panel — Analysis and Tools

The right panel (narrower column) contains all interactive tools:

- **Business Requirement Analysis card** — the main textarea where you type a requirement and run the analysis.
- **Analysis status** — inline progress and warnings; hide it without cancelling the run, then reopen it from the **Analysis status** button in the requirement workspace.
- **System status** — expand operational and provider status details; warnings do not open the disclosure automatically.
- **Analysis Log** (collapsible) — step-by-step log of the scoring process.
- **Architecture View Panel** — appears after analysis when the Architecture View checkbox is enabled.
- **Graph tab** — opens Graph Explorer; enter a node code and run upstream, downstream, or failure-impact queries.
- **Relation Proposals Panel** — review, accept, or reject AI-generated relation proposals.
- **LLM Communication Log** (admin only, collapsible) — raw prompt and response log.
- **LLM Diagnostics Panel** (admin only, collapsible) — connection test and statistics.
- **Prompt Templates Editor** (admin only, collapsible) — view and edit the LLM prompt templates.


### Navigation Bar

The header combines commands and work navigation in one compact toolbar. Its five command menus are:

| Menu | Commands |
|---|---|
| **File** | Open a requirement, start/cancel an analysis, save its draft, create an architecture version, print and export |
| **Edit** | Undo/redo and create/delete architecture elements |
| **View** | Version history, model source (DSL), zoom and taxonomy catalogue views |
| **Tools** | Graph Explorer, integrations, appearance, interface language and authorized administration/server settings |
| **Help** | Help for the current view, the user manual and About on the analysis/workspace page |

On the same toolbar, **Projects**, **Requirement** and **Architecture** select the work area. Projects opens the existing project overview; Requirement opens the current analysis workspace. History and source are views of the architecture. Contextual actions remain beside their requirement or diagram. Unavailable commands are disabled and invoke the same feature operation as their toolbar counterparts when enabled.

Below 1024 CSS pixels, **Menu** contains the same five command groups; on the narrowest screens its button shows **☰**. The three work areas remain available on the same toolbar. Escape closes the active group and returns focus to its launcher; a second Escape closes the compact Menu. Left/right arrows move between command groups, up/down arrows traverse enabled commands. Work navigation uses ordinary links with Tab and Enter.

**System status** and its warning/readiness text remain outside the command menus. Analysis progress and the **Analysis status** button belong to the requirement workspace.

![Tools menu with appearance, language and authorized administration entries](../images/14-navbar-settings.png)

### Dark Mode

Choose **Tools → Use dark appearance** or **Use light appearance**. The browser remembers the preference across work areas and standalone pages. Choose **Tools → English / German** to change the interface language.

---

<a id="guide-section-4"></a>
## 4. Analyzing a Business Requirement

### Writing a Good Requirement

In the **Business Requirement Analysis** card on the right panel, you will see a large textarea labelled something like *"Enter your business requirement…"*.

Type your requirement as a clear, imperative sentence. For example:

> *"Provide an integrated communication platform for hospital staff, enabling real-time voice and data exchange between departments."*

Tips for good requirements:
- Use the terminology of your actual domain and explain ambiguous terms. Do not rewrite a requirement merely to match catalogue labels.
- Be specific about the function or outcome you need.
- Keep the requirement focused, but retain conditions, exceptions and dependencies. Respect the displayed input limits; a fixed word count is not a guarantee of accuracy.

![Business Requirement Analysis card](../images/04-analysis-panel-empty.png)

### AI explanation and document languages

**AI response language** offers **Follow interface**, **German** and **English**. The default follows the interface. The choice is captured when a new analysis starts; running, paused and resumed analyses retain that language. For example, an English interface can generate German explanations.

**Document language** is separate: **Follow analysis** (default), **Follow interface**, **German** or **English**. The decision-report dialog also exposes this selection; the architecture workbench offers it as **Word report language** in its export area. Both personal preferences are saved for your account in this browser.

Document language controls generated headings and labels in Word, HTML and Markdown reports. Saved explanations retain their original wording; SVG, PDF and Visio diagrams keep their existing diagram labels. For new reports entirely in German, choose German AI output before analysis and follow the analysis language when exporting. For older results without recorded language, document headings follow the interface; the original language is not inferred or backfilled.

### Standard Analysis

Enable **Live preview while typing** in the requirement form and select one or more taxonomy roots. Try “We need an application for payroll” and replace “payroll” with “email”. After a pause in typing, local matching on the application server updates the **Provisional decision tree** and **Provisional architecture components**. The tree shows up to twelve matches per selected root with their paths. The preview reports its method, using catalogue terms when local vectors are unavailable and ONNX similarity when they are ready. **Shared vocabulary across taxonomies** identifies independently matched entries that share a title term from the requirement.

In **Live architecture**, choose **Refine architecture** next to **Tree**, **Graph** and **Layers**. This requires a writable workspace and a generative provider in automatic mode. The review updates the visible draft while retaining selection and zoom. If the run produces a separate architecture, open it with **View assessed architecture**.

1. Type your requirement in the textarea.
2. Select the taxonomy roots and full or **Node assessment only** mode. Leave **Interactive Mode** unchecked for an automatic hierarchical run. [Analysis scope and progress](#analysis-scope-and-progress)
3. Click the **Analyze with AI** button.
4. Progress appears in the inline analysis status. The taxonomy tree in the left panel starts showing colour-coded score bars as results arrive.
5. When analysis is complete, the inline analysis status shows a summary and the export buttons become available.

![Scored User Applications branch with deterministic mock values](../images/15-scored-taxonomy-tree.png)

### Starting over, cancelling, and saving the working draft

The **File** menu provides explicit lifecycle commands for the ad-hoc analysis workspace:

| Command | Effect | What is preserved |
|---|---|---|
| **New analysis** | Stops any running analysis, replaces the shared working draft with an empty versioned state, clears the requirement text and every derived view, and focuses the text area. A confirmation is shown when the draft contains work. | Saved projects, requirement versions, and confirmed relations |
| **Cancel running analysis** | Stops the current streaming request, Copilot sequence, or derived analysis request. | The requirement text and all results already received |
| **Save draft now** | Saves the current text, scores, options, and derived working state immediately instead of waiting for autosave. | The complete current working draft |

The same **Cancel** command is available directly next to **Analyze with AI** and **Copilot** while work is running. Cancelling is different from starting over: cancellation preserves the current text and partial results, whereas **New analysis** deliberately clears the working draft.

A working draft is shared by the same user and workspace across browser tabs or devices. **New analysis** therefore creates an explicit empty revision rather than merely deleting local browser state. This makes the command repeatable and prevents an older tab from silently restoring discarded requirement text. A stale tab may still show a conflict when it tries to save old content; reload the current draft or use **File → New analysis** to establish a new empty state deliberately.

### Recovering a paused ad-hoc Copilot analysis

If a provider question fails, the run pauses and shows the affected question in the **Copilot** recovery dialog. Already completed answers and valid scores remain saved. Choose **Retry question and continue** to ask that question again, or **Leave area unassessed and continue** to keep its nodes open and proceed with the other work. A retry may cause another provider request; when the outcome is uncertain, the dialog warns that the provider may already have processed or billed the previous request. **Refresh status** reads the saved operation without repeating the question. After a reload, reopen the saved run in the same workspace and review its status before deciding.

If an older draft contains different local evidence, the dialog identifies that difference and offers **Load saved server result**. This replaces the local result with the saved server result without another AI request. Until you choose it, your local evidence remains visible. Portable JSON exports retain the Copilot findings; report exports for unchanged saved analyses use those saved findings, including partial or skipped assessments.

A partial result marks failed, skipped and dependent nodes **Unassessed**. Unknown is not a measured zero or evidence that a capability is irrelevant. Gap, pattern and recommendation conclusions remain open until the missing areas are assessed. **Cancel run** preserves completed results; **New analysis** clears the working draft as described above. This recovery dialog belongs to the ad-hoc analysis workspace; persisted project analysis jobs have their own job-centre retry workflow.

<a id="root-relevance-clarification"></a>

### Relevant, excluded and unresolved roots

Generative root assessment distinguishes three outcomes:

| Outcome | Meaning | Display and next steps |
|---|---|---|
| **Relevant** | The requirement supports a functional contribution from this domain. A needed existing or shared service also qualifies. | Positive score; matching descendants are assessed next. |
| **Not relevant** | The requirement and catalogue support exclusion or a functional mismatch. | Explicitly assessed zero; hierarchical assessment does not descend into this branch. |
| **Clarification needed** | A material fact is missing, preventing a supported relevance or exclusion decision. | No numeric score. The root shows the reason and question; assessment continues in other domains. |

For example, “time tracking” may leave communication between devices open.
Explicitly required online terminals need a communications contribution even
when an existing network already supplies it. That does not establish a particular
IP version, a VPN or a new network procurement. A supported general service keeps
its positive assessment when the requirement supports none of its more specific
children.

A requirement question is not a technical provider failure. Partial results
remain usable without a completely successful analysis. Add a missing
decision to the requirement and analyse the updated text or version. Repeating
the same unchanged question does not automatically resolve the ambiguity. A root
score also does not confirm an architecture relationship; relationship target
search can inspect other taxonomy domains independently of that score.

![CO marked “Clarification needed”, with its full question and other domains' retained scores](../images/root-relevance-clarification-en.png)

*Running-application capture: the saved product-demo R0 partial result was exported
and loaded unchanged through the normal file import. CO shows a question without
a numeric score; BP 40%, CR 45% and UA 70% remain available. These are declared
demo replies. The English interface preserves the original German explanation.
[Open the screenshot directly](../images/root-relevance-clarification-en.png) ·
[Source and capture evidence](../images/documentation-screenshots.json).*

Expanding a scored branch shows its retained scores at each displayed level:

> **Detail view** — this mock analysis shows the User Applications branch through Unified Communication Applications. Open a node's explanation to inspect the saved justification.

![Expanded User Applications branch with deterministic mock scores](../images/35-scored-bp-tree-expanded.png)

### Interactive Mode

A new working state starts with the complete hierarchical analysis of the selected scope. You do not need to open individual taxonomies to begin their assessment. An explicitly saved preference for interactive mode remains effective.

Each taxonomy heading shows its recorded area relevance as a number and colour. It also summarizes assessed entries, positive matches and their highest relevance, including entries in collapsed branches. Missing area assessments and unassessed entries are identified explicitly. Result updates retain manually opened or closed branches and the selected tab.

Tick **Interactive Mode** before starting an analysis when you want to control assessment level by level.

In Interactive Mode:

- Areas awaiting their first assessment are labelled accordingly.
- Open a taxonomy to assess its first level.
- Open further branches to request assessment of their children.
- Read existing recorded reasons without another provider request.

This mode is useful for very large taxonomies or when you want to focus on one branch.

![Interactive Mode](../images/16-interactive-mode.png)

### Architecture View Checkbox

Select **Architecture View** to inspect the full analysis as a diagram. The default search selects elements and directed relationships using evidence for this requirement. A high node score alone does not establish a relationship. [Architecture view](#7-architecture-view)

### Understanding Scores and the Colour Legend

The legend sits beside the taxonomy results. In **List**, **Tabs**, **Sunburst** and **Tree**, swatches at 0, 25, 50, 75 and 100 percent show the match scale. Stronger green indicates greater relevance. An assessed zero carries a 0% label. An unassessed node has no numerical score.

In **Decision**, gold, silver and bronze identify the three highest-ranked matches. Blue identifies other positive matches and grey marks context. The top three use the thickest lines. Line width for the remaining matches increases with the target node's score. In **Summary**, colour identifies the taxonomy layer, a star marks a direct match and the percentage gives its relevance.

![Compact match legend remains visible beside scored results](../images/17-match-legend-with-scores.png)

### The Analysis Log

The collapsible **Analysis Log** section records each step of the scoring process: which LLM phases ran, how many nodes were scored, and any warnings. Click the log header to expand or collapse it.

### Streaming Progress Indicator

During analysis (especially in Interactive Mode), the inline analysis status shows real-time progress messages. Each message corresponds to a phase in the LLM processing pipeline:

| Phase Message | Meaning |
|---|---|
| *"Analyzing root taxonomies…"* | The LLM is scoring the top-level taxonomy categories |
| *"Expanding [Name]…"* | The LLM is drilling into the children of a matched node |
| *"Scoring level N…"* | The LLM is processing taxonomy nodes at depth N |
| *"Building architecture view…"* | The relation-aware architecture view is being assembled |
| *"Analysis complete"* | The configured work plan has reached its reported outcome; inspect unresolved work and scope before interpreting completeness |

The progress panel keeps the same node bars and metrics from assessment through relationship search. Their colours also show completed and unresolved source assessments, while the relationship total bar counts individual search tasks. Leaf allocation percentages do not measure relationship completion. See the [metric explanations](#analysis-scope-and-progress) for these different units.

### Error Handling During Analysis

If the LLM encounters an error during analysis, the application handles it gracefully:

| Error | What You See | What to Do |
|---|---|---|
| **Connection timeout** | Status shows "LLM connection timed out" with partial scores | Retry — the LLM server may be temporarily overloaded |
| **Rate limit (HTTP 429)** | Status shows "Rate limit exceeded" | Retry after the number of seconds given by the `Retry-After` response header |
| **Invalid API key** | Status shows "Authentication failed" | Check your API key in environment variables |
| **Partial failure** | Some roots scored, others show warnings | Review the warnings in the Analysis Log; scores for completed roots are still valid |

Partial results are preserved when possible — if 7 of the 8 catalogue roots were scored before a timeout, those scores are displayed and only the failed roots are flagged with warnings.

The incoming LLM quota is counted per stable authenticated identity and application instance, separately from provider quotas and authentication/WebDAV brute-force lockouts. Follow `Retry-After`, not a fixed delay, and never share an API key in a bug report.

### Export Button Visibility

Recorded analysis scores enable the score-dependent export group, including recorded zero scores. The available formats depend on the installed capabilities and the data required by each export; architecture-specific downloads additionally require a current Architecture View with elements. Without recorded scores, score-dependent exports show **"📋 Analyze first to enable exports"**. Within **Architecture → Export**, **📤 Load Scores** is available even without existing scores and can restore a previous analysis.

---

<a id="guide-section-5"></a>
## 5. Exploring the Taxonomy

The left panel displays the taxonomy in six different views. Switch between them using the buttons at the top: **📋 List | 📑 Tabs | 🔆 Sunburst | 🌳 Tree | 🏆 Decision | 📋 Summary**.

### Sub-taxonomies and catalogue entries

A sub-taxonomy such as **BP – Business Processes** or **BR – Business Roles** defines an area. List and Tabs display it as a group heading; the actual tree begins with the original entry, for example **BP-1000** or **BR-1000**. Taxonomy diagrams use an area label without drawing an additional catalogue node. An empty sub-taxonomy displays a message explaining that it contains no catalogue entries.

An area's assessment appears separately as **Area relevance** beside its heading. It does not participate in the Decision Map's best-match list or rank markers. Original top-level entries such as BP-1000 remain ordinary catalogue entries and can appear there. In List and Tabs, the group heading expands or collapses its content; in interactive analysis mode, opening it for the first time still assesses the entries immediately below it.

DOT and Mermaid tree exports represent areas as groups. CSV exports retain their values, leave their rank blank and identify them with `true` in the `TaxonomyContainer` column. Original entries have `false`; codes missing from the loaded catalogue have an empty value. Saved analyses and JSON evidence retain the complete hierarchy and recorded assessments.

<a id="taxonomy-view-list"></a>
### List View (Default)

The default view shows all taxonomy nodes as a flat, indented list. Each row contains the node name, its code, and — after analysis — a score bar and percentage.

- Click any node name to expand or collapse its children.
- Use **Expand All** to open the entire tree, or **Collapse All** to close it.
- Toggle the **Descriptions** switch to show or hide the description text beneath each node name.

![List view with descriptions visible](../images/09-list-view-descriptions.png)

<a id="taxonomy-view-tabs"></a>
### Tabs View

The Tabs view groups taxonomy nodes under tab headers for each top-level category. Click a tab to display only the nodes in that branch.

![Tabs view](../images/05-tabs-view.png)

<a id="taxonomy-view-sunburst"></a>
### Sunburst View

The Sunburst view renders the taxonomy as a radial sunburst chart where the centre is the root and each ring is a deeper level. After analysis, segments are coloured by their score.

- Hover over a segment to see the node name and score.
- Click a segment to zoom into that subtree.

![Sunburst view](../images/06-sunburst-view.png)

After running an analysis, the sunburst chart displays heat-mapped colour gradients reflecting the scores:

![Scored sunburst view](../images/39-scored-sunburst.png)

List, Tabs, Sunburst, Tree, Decision and Summary share the same relevance selector. **All nodes** shows the available view; **Hide zero relevance** removes measured zeroes while retaining unknown or pending evaluations; **Score > 0** retains positive results and their ancestor paths. The selection also applies to diagram printing. An ancestor retained for orientation is not an additional positive result. Stored scores and the complete catalogue remain intact. Explicitly selecting a hidden search result switches to **All nodes** so that the selected entry is reachable. A new manual assessment also begins with all nodes.

During an analysis, Sunburst, Tree and Decision retain their reading position when new results arrive: zoom, pan, scroll position and manually opened or closed branches are restored. Sunburst remembers its focused subtree. Each view and selected tree taxonomy has its own state, including when the tree switches between SVG and Canvas rendering. If filtering removes the selected node, a surviving ancestor becomes the selection. **Fit diagram** and **Reset zoom** explicitly change the viewport. A new analysis or a newly loaded requirement draft begins with a fresh view state.

<a id="taxonomy-view-tree"></a>
### Tree View

**Only relevant nodes (> 0)** is available directly in the diagram toolbar and applies to the view and printout. The shared relevance selector additionally distinguishes measured zeroes from unknown scores.

The Tree view renders the taxonomy as an interactive node-link diagram. Use the **Taxonomy root selector** dropdown to choose which root to display when there are multiple taxonomy roots.

Tree and Decision offer **Expand all** and **Collapse all**. **Reason** shows the selected node’s complete saved explanation. **Print diagram** includes the complete selected taxonomy with the current relevance filter, including collapsed and offscreen branches. Numeric percentages remain visible; numbered references lead to full explanations in the printout. **Print layout** and **Paper size** are separate settings, described below. Both SVG and large Canvas trees use complete vector graphics for printing.

![Tree view](../images/07-tree-view.png)

<a id="taxonomy-view-decision"></a>
### Decision Map View

The decision map follows the reviewed requirement text. A numeric analysis offers relevance filters. In a candidate review, **Review findings** shows the reviewed catalogue nodes in their hierarchy. Choose **With contribution** for contributions or **Open source questions** for questions about a reviewed candidate. Open relationship questions appear in the relation search report. Ancestors provide navigation context. Open a node’s reason to read its recorded quotations and conditions. A relationship reference identifies the direction and kind of a link, for example which process produces a report.

**Reasons in the live architecture**

**Direct** marks entries found by local retrieval. **Indirect** marks candidates from a fragment or prepared relationship. Clear **Show indirect hits** to hide them. The local match score remains separate from the requirement assessment.

Hover over a card or connection for a short explanation. Select it with a click, tap or Enter, then choose **Reason for …** below the diagram for the available origin, rationale, source passages, conditions and open questions. In Tree and Layers, open **Reason** beside an entry.

In **Tree** or **Layers**, expand **Relationships and evidence**. Under **Relationships in this draft**, open **Reason** for a connection. A review can also add new connections. The arrow shows the direction. If the catalogue and the review identify the same connection, you can compare both sources in a single disclosure. It stays open as you switch views.

An ellipsis marks a provisional assessment. Full analysis can add verified relationships between displayed elements. Dashed connections show prepared hypotheses. Emphasised connections carry evidence from the requirement review. The final report replaces the interim findings. The working architecture stays unchanged.

**Open the reviewed decision tree** switches from the live preview to the decision map for that version. You can also turn off the live switch yourself. If you edit the wording, the previous assessment belongs to the earlier version. Start a detailed review for the edited text to obtain reasons for that version.

Taxonomies occupy separate areas. Spacing accounts for complete wrapped node names and remains clear when branches expand or collapse. **Reason** at a node opens its saved analysis reason and a separately labelled catalogue description. The action also works with a keyboard or touchscreen; **Close** or Escape returns focus to the node.

Already recorded analysis reasons travel with live scores. A reason arriving later refreshes the view even when its numerical score is unchanged. While an analysis is running, the dialog explicitly identifies a reason not yet included in the received results. **No reason was recorded for this assessment** describes missing reasons in completed or imported results. Opening the dialog does not trigger a new model request or invent an explanation.

Use **Print diagram** in the diagram toolbar to open a separate print view. It contains the branches selected by the relevance filter, independently of zoom and collapsed screen branches. Three print layouts are available:

- **A4 pages** distributes extensive trees across readable A4 landscape pages. Headings and references identify continued connections.
- **One large sheet** places all selected taxonomies on one sheet with continuous parent-child connections.
- **One sheet per subtaxonomy** gives each selected area its own sheet. Filtered-out areas do not receive an empty page.

Decision starts with **One sheet per subtaxonomy** and **A1** paper. For the two full-sheet layouts, **Paper size** offers A4, A3, A2, A1 and A0. Orientation and scale follow the complete content. Result updates retain the settings. All layouts include percentages and the complete recorded reasons for selected nodes. For extensive trees, larger paper or A4 sections give the text more room.

![Decision map print options for one A0 sheet per subtaxonomy](../images/diagram-print-controls-en.png)

*Application capture after a deterministic mock analysis in Decision view. [Capture source](../images/documentation-screenshots.json); [verification scope](../testing/stable-diagrams-and-print.md).*

Choose a printer supporting the selected paper size or **Save as PDF** in the browser. The print view specifies physical sheet dimensions, such as 594 × 841 mm for A1 and 841 × 1189 mm for A0; the print dialog must not override them with A4. Printing leaves the screen view and stored results intact. If the browser blocks the print window, allow pop-ups for this application and select **Print diagram** again.

![Decision Map view (scored)](../images/69-decision-map-scored.png)

> **Note:** Before running an analysis, the Decision Map shows an empty state prompting you to run an analysis first.
>
> ![Decision Map — empty state](../images/08-decision-map-view.png)

<a id="taxonomy-view-summary"></a>
### Summary View (📋 Summary)

The Summary view appears automatically after running an analysis with the **Architecture View** checkbox enabled. It presents a layered architecture overview of your analysis results, grouping elements by their taxonomy category:

- **🔵 Capabilities** — Top-level capability nodes
- **🟢 Business Processes / Business Roles** — Operational processes and organisational roles
- **🟠 Services** — Core, COI, and general service nodes
- **🟣 Applications** — User-facing application elements
- **🔷 Information Products** — Data and information artefacts
- **🔴 Communications Services** — Network and communications infrastructure

Each element shows its node code, name, relevance percentage, and an anchor marker (★) if it was a direct match. Arrows between layers indicate the predominant relationship types (e.g., SUPPORTS, REALIZES).

**Clicking any element** in the Summary view switches to the List view and scrolls to that node, highlighting it briefly.

The Summary button appears in the view switcher only after a successful analysis with Architecture View enabled.

### Switching Between Views

Click any of the view switcher buttons (📋 List | 📑 Tabs | 🔆 Sunburst | 🌳 Tree | 🏆 Decision | 📋 Summary) at any time. Your analysis scores are preserved across view switches.

### Using Expand All / Collapse All

The **Expand All** and **Collapse All** buttons are only active in views that support hierarchical expansion (List and Tabs). They open or close all nodes simultaneously.

### Showing/Hiding Descriptions

The **Descriptions** toggle switch (above the tree, below the view buttons) controls whether the description text is shown beneath each node name. Turn it on to read what each taxonomy element covers; turn it off for a more compact view.

---

<a id="guide-section-6"></a>
## 6. Working with Analysis Results

### Reading the Score Colours

After analysis, assessed nodes show score bars. Unselected, unvisited and unassessed nodes must be read using their recorded status, not inferred from colour alone. Refer to the **Match Legend** on the right panel:

- **No colour** — check status: a valid assessed zero differs from an unvisited, unselected or failed assessment.
- **Light green → dark green** — increasing relevance.
- **Bright/full green** — maximum relevance.

Use the colour as orientation, then inspect the rationale, assessment status and hierarchy. Child weights may divide a parent budget; low absolute weights must not be discarded automatically.

### Requesting a Leaf Justification (📋 button)

For any leaf node (a node with no children) that has a non-zero score, you can ask the AI to explain in plain English **why** that node matched your requirement.

1. Find the node in the taxonomy tree.
2. Click the **📋** button on that node's row.
3. A **Leaf Justification Modal** opens, displaying the LLM-generated explanation.
4. Read the explanation and close the modal when done.

![Leaf Justification modal](../images/18-leaf-justification-modal.png)

### Stale Results Warning

If you edit your requirement text after a completed analysis, the application detects that the displayed scores no longer match the current text and shows a **stale-results warning**:

1. The **textarea** gets a **yellow border** with a soft yellow glow.
2. A **warning message** appears in the status area: *"⚠️ Business text has changed — previous results are no longer valid."*
3. A **Reset Results** button appears, allowing you to clear the stale scores.

The warning triggers after a 300 ms debounce when you type in the business text area — it does not trigger immediately to avoid flickering.

**To resolve the warning:**
- Click **Reset Results** to clear the old scores, then re-run the analysis, or
- Click **Analyze with AI** again to replace the stale scores with fresh results.

![Stale results warning](../images/19-stale-results-warning.png)

---

<a id="7-architecture-view"></a>
<a id="guide-section-7"></a>
## 7. Architecture View — Requirement Impact Map

**Architecture** has one shared main-navigation entry. Choose its source under
**Displayed architecture**:

| Source | Purpose and available work |
|---|---|
| **Current analysis** | Inspect the current analysis architecture while retaining the input text, diagram variants, details and analysis exports. |
| **Saved analysis snapshot** | Inspect an immutable snapshot with its requirement version and provenance, investigate with the lens, print or export that exact source. |
| **Working architecture** | Edit elements, relationships and packages through preview and acceptance; undo changes, create checkpoints and inspect historical versions. |

The lens investigates the displayed source in this workspace. Investigating saved
analysis does not change it. Adoption into the working architecture remains an
explicit reviewed preview-and-accept action. Inputs and retained drafts survive
view changes. Existing editor and workbench links open this shared workspace with
their exact source coordinates. See [Architecture editor and focus lens](ARCHITECTURE_EDITOR.md).

Select **Check reusable C3 architecture fragments** to compare a requirement with four published patterns: application and decision, evidence retrieval and assignment, waiting-list offers and confirmed resource bookings. Expand a match to see which roles have supporting text, which remain open and which are negated. **Show in requirement** selects the quoted passage in the input, even when the same words appear elsewhere. Catalogue candidates include their names and C3 codes. Full analysis evaluates them against the selected model and its relationship rules. The strict ADMBw profile suppresses fragment activation. Select **Download editable reference model (ArchiMate XML)** to inspect its elements and directed relationships. Use the integration import preview to review a copy in your workspace. [Catalogue, examples and verification](../testing/fragment-reuse/README.md)

Working copies start private. Their owner can enable [shared editing](ARCHITECTURE_EDITOR.md#shared-editing)
and share the exact link with authorized contributors.

**Current analysis** shows the selected elements and relationships for the analysed requirement. Inspect whether a relationship is inferred, imported or human-confirmed; displaying it does not make it an accepted decision. It provides a **Requirement Impact Map** — a layered visualization of the architecture elements that are relevant to your requirement.

### Enabling the Architecture View Checkbox

Before running analysis, tick the **Architecture View** checkbox in the Business Requirement Analysis card. After analysis completes, the **Requirement Impact Map** will appear in the right panel.

### What Appears in the Impact Map

The panel shows three areas:

| Area | Contents |
|---|---|
| **Impact Summary Bar** | A compact KPI row: direct matches, affected elements, relations, layers, and change hotspots |
| **Policy Title & Legend** | A title showing the active diagram policy (e.g. "Architecture Impact View") and small rule-badges describing active filters (e.g. "Root nodes suppressed"). This updates automatically when you switch the `diagram.policy` preference. |
| **Interactive Impact Graph** | A stable architecture-layer layout with readable element cards, search, context filtering, focus mode, zoom, and a detail area. Toggle to "🏗️ Layer View" for the compact swimlane representation. |
| **Detail Tables** | Collapsible tables listing all elements and relationships with full metadata (expand via the 📋 summary line) |

### Understanding the Visualization

The main visualization is a **stable impact graph arranged by architecture layer**. Capabilities, processes, services, applications, information products, and communications services remain in the same columns on every render, making result versions and relationship paths easier to compare.

- **Element cards** show the node code, readable title, relevance, architecture layer, and whether the element is a direct match or a propagated hop. Long titles wrap instead of overlapping other nodes.
- **★ Direct matches** use a highlighted border and appear first within their layer. These are the elements derived directly from the requirement analysis.
- **⚠️ Hotspots** identify areas of high change impact, such as shared dependencies or direct matches with several outgoing relationships.
- **Directed connections** show source, target, and relationship type. Selecting an element highlights its connected paths and de-emphasises unrelated elements.
- Open **Architecture lens** beside the diagram to inspect a selected element. The adjacent checkbox enables investigation on hover.
- Use **search** to find elements by code, title, or layer. Press Enter to move to the first match.
- The **Context nodes** switch shows or hides propagated elements while preserving direct matches.
- Switch between **Overview** and **Focus**. Focus mode shows the selected element and its immediate neighbours; double-clicking a card also activates it. **Unfocus** in the toolbar or element details restores the overview while retaining the selected element and other filters.
- Use **Fit**, **zoom**, canvas panning, and **fullscreen** to inspect small or extensive results. On initial display, the complete graph is fitted inside the canvas. Responsive resizing repeats that fit until you zoom or pan manually; use **Fit** to restore the complete overview.
- **Click** an element card or connection to view its relevance, distance, inclusion reason, and connected elements in the detail area. From there you can open the element in Graph Explorer.
- Toggle to **"🏗️ Layer View"** for the compact swimlane representation grouped by architecture layer.

For a persisted result, see the [architecture workbench](COPILOT_AUTOPILOT.md#persisted-architecture-workbench).

---

<a id="guide-section-8"></a>
## 8. Using the Graph Explorer

Graph results are bounded by stored relationships, selected types, permissions and traversal limits. They identify potential impacts for review, not every real-world dependency.

The Graph Explorer traces stored relationships in the primary catalogue around a selected node. Its dependency queries follow `SUPPORTS`, `REALIZES` and `USES`. The result heading identifies a node query or an impact query using the current requirement scores and shows its catalogue source. Starting a query replaces the previous result. To inspect the architecture produced by the current analysis, use the Architecture View; that is a separate result.

### Selecting a Node

Open **Tools → Graph Explorer** to display the Graph Explorer.

1. From a taxonomy node, open its actions and choose **Graph**, or select **Open in Graph Explorer** in the Architecture View's element details. The application switches to **Graph**, fills and focuses **Node Code**, and immediately runs an **Upstream** query for that node. The result or its loading, empty, or error message appears in the visible panel.

2. You can also enter a code directly in **Node Code**, then choose **Upstream**, **Downstream**, **Failure Impact**, or **Enriched Impact**. An empty code shows a prompt; enter a valid catalogue code and retry if the server rejects it.
3. Set **Max Hops** to limit traversal depth (1–5; default: 2), then run the desired query again. Changing the value alone does not refresh the result.

Selecting a node in the left List, Tabs, Sunburst, Tree, Decision or Summary view also updates an already open Graph Explorer. The last node query (Upstream, Downstream, Failure Impact or Enriched Impact) and hop depth are retained; keyboard focus stays in the left view. If Graph is hidden, the selection is remembered and its query starts when you open Graph.

A new query replaces the previous result. A response arriving late from an older query cannot replace the current selection. An empty result means no matching stored relationships were returned within the selected scope; an error is displayed separately and does not establish that no dependencies exist.

![Graph entry — visible upstream result for BP-1000 in the German interface](../images/graph-entry-current-de.png)

*German interface: choosing **Graph** at node `BP-1000` opens its upstream result. This example returned no connected elements. [Source revision and capture record](../images/documentation-screenshots.json).*

### Upstream Query — "What feeds into this?"

Click **⬆️ Upstream** to find all nodes that feed into the selected node: the nodes it depends on or that realise it. The result offers graph and table views with the returned nodes, relationships, and traversal information.

### Downstream Query — "What depends on this?"

Click **⬇️ Downstream** to find all nodes that depend on the selected node.

### Failure Impact Query — "What breaks if this fails?"

Click **⚠️ Failure Impact** to find all nodes that would be disrupted if the selected node failed or was removed. This is useful for change-impact analysis and risk assessment.

### Enriched Failure Impact — "Which requirements are affected?"

The **enriched failure impact** extends the standard failure impact analysis by correlating each affected node with its requirement coverage data. For every impacted element, you can see:

- **Which requirements** cover that element (by requirement ID)
- **How many requirements** are affected
- An aggregated **risk score** that combines the number of affected requirements with the relevance of each element

Enter a node code and choose **📈 Enriched Impact** in the Graph toolbar to display this result. The same operation is available via the REST API at `GET /api/graph/node/{code}/enriched-failure-impact?maxHops=3`. See the [API Reference](API_REFERENCE.md#failure-impact-analysis) for full details.

> **Tip:** Use enriched failure impact together with the Requirement Coverage panel (§11c) to prioritise which failures carry the highest business risk.

### Understanding the Results Table

The results are presented with a **Graph/Table toggle**:

- **🔗 Graph view** (default) — an interactive force-directed node-link diagram built with D3.js. Nodes are coloured by taxonomy category, and the origin node is highlighted with a thick border. You can drag nodes to rearrange the layout and hover for details. Clicking a graph node fills **Node Code**; then choose the desired query button in the toolbar.
- **📊 Table view** — lists the returned elements and relationships. A node-code link fills **Node Code** for your next toolbar query.

The table/graph shows:

| Column | Meaning |
|---|---|
| Node code | The unique identifier of the related node |
| Node name | Human-readable label |
| Relation type | The type of relationship (e.g., REALIZES, DEPENDS_ON) |
| Hops | Distance from the starting node |
| Relevance | Impact score or similarity indicator |

![Graph Explorer upstream query for BP-1327 returning no connected catalogue elements](../images/21-graph-explorer-upstream.png)

> **Failure Impact example:** This query for `BP-1327` returned no connected catalogue elements. It is an empty result within the selected query scope; it does not establish that the current analysis architecture has no dependencies.

![Graph Explorer failure-impact query for BP-1327 with an empty catalogue result](../images/22-graph-explorer-failure.png)

Accepted proposals belong to the selected workspace's relation projection. The Graph Explorer queries the primary catalogue; accepting a workspace proposal does not automatically add an edge to this catalogue query. Review the decision in the selected workspace's relation view (see [Section 9](#9-working-with-relation-proposals)).

---

<a id="guide-section-9"></a>
## 9. Working with Relation Proposals

The system can automatically propose new relations between taxonomy nodes using AI. These proposals are stored in a review queue where you can accept or reject them.

<a id="triggering-proposals--button-on-a-node"></a>
### Triggering Proposals

1. Find a taxonomy node in the left panel that you believe should be related to other nodes.
2. Open the **⋯** actions menu on that node’s row and choose **Propose Relations**.
3. The **Propose Relations Modal** opens.

![Propose Relations modal](../images/13-propose-relations-modal.png)

### Choosing a Relation Type

In the Propose Relations Modal:

1. Confirm or note the **Node Code** displayed at the top.
2. Use the **Relation Type** dropdown to select the type of relation you want the AI to propose (e.g., REALIZES, SUPPORTS, DEPENDS_ON).
3. Click **Generate Proposals**.
4. The system will search for candidate nodes and create PENDING proposals. The modal closes after the proposals are generated.

<a id="reviewing-proposals-pending--all--accepted--rejected-filters"></a>
### Reviewing Saved Proposals

Under **Relationship proposals**, choose **Saved proposals** to review the stored queue. The filter buttons show proposals by status:

- **Pending** — proposals awaiting your decision.
- **All** — all proposals regardless of status.
- **Accepted** — approved proposals. This filter includes local and shared-repository decisions.
- **Rejected** — proposals you have declined.

The proposals table shows:
- Source node and target node (with names and codes)
- Proposed relation type
- Confidence score (0–100 %) — how confident the AI is in the proposal
- AI-generated rationale explaining why this relation was suggested

![Relation Proposals panel](../images/12-relation-proposals-panel.png)

Choose **All** to see saved proposals in every status. The example queue is empty.

![Proposal Review Queue — all proposals](../images/28-proposal-review-queue.png)

Open the working architecture for the target branch. Under **Pending**, accepted proposals from the shared repository appear in a separate section above the editor. **All** shows those proposals alongside the other decisions. When viewing the current analysis, you can find the same list under **Architecture → Relations**. For each visible proposal, the preview shows the affected relation and the selected target revision. The acceptance link opens the verified source checkpoint in a new tab, focused on the source element. If the proposal was accepted on `main` and its relation is missing on `draft`, you can adopt that relation on `draft`. The preview also shows when the target already contains the decision or has a conflicting relation. The shared inbox counts the original acceptance once.

### Accepting or Rejecting a Proposal

For each row in the proposals table:

- Click **Accept** to approve the relation in the selected workspace. The decision is saved in that workspace scope and the proposal status changes to ACCEPTED.
- Click **Reject** to decline the relation. The proposal status changes to REJECTED.

A green **Accepted** badge records the decision for the local workspace shown below. For an accepted proposal from the shared repository, **Check adoption** lets you inspect the selected target branch. Catalogue Graph queries use a separate scope and do not automatically include this workspace decision.

![Accepted proposal](../images/36-proposal-accepted.png)

After each accept or reject action, an **Undo toast notification** appears in the bottom-right corner for 8 seconds. Click **↩️ Undo** to revert the proposal back to PENDING status (and, if it was accepted, delete the created relation). Undo checks the proposal ID, review provenance and decision at the selected Git head. If another edit or branch supplies a different decision for the same relation, reload the review in the branch where it was recorded.

### Bulk Actions

When viewing pending proposals, a **checkbox column** appears on the left and a **bulk actions bar** appears above the table:

1. Use the **Select All** checkbox in the header to toggle all proposals, or select individual rows.
2. Click **✅ Accept Selected** to accept all selected proposals at once.
3. Click **❌ Reject Selected** to reject all selected proposals at once.
4. The undo toast after a bulk action lets you revert all affected proposals in one click.

### Understanding Confidence Scores and Rationale

The **Confidence** column shows how strongly the AI believes the proposed relation is correct. A higher score means a more confident proposal. The **Rationale** column shows the AI's reasoning in plain text. Use both together to decide whether to accept or reject.

---

<a id="guide-section-10"></a>
## 10. Exporting Results

Open **Architecture → Export** for diagram, tree, data and report outputs. Score-dependent formats become available when analysis scores are present; installed capabilities and the selected result determine the available formats.

![Export groups with score-dependent controls locked in the captured state](../images/23-export-buttons.png)

This capture shows the installed groups and support labels. Score-dependent controls are locked because this view has no loaded analysis scores. Open **Architecture → Export** to inspect the capabilities of your installation.

The Export tab provides a dedicated panel with all available export formats organised by category (diagrams, data, reports) and import options:

![Export tab — full view](../images/33-export-tab.png)

Export from **Current analysis** uses the loaded working view. For a new analysis, enable **Architecture View**. For a saved result, select its snapshot in the project workbench. See [Configure a decision report](#configurable-decision-report) below for the shared decision-report dialog.

The [scenario reference workflow](https://github.com/carstenartur/Taxonomy/blob/main/docs/testing/scenario-acceptance.md) explains Copilot and Workbench controls using a sourced flood-information requirement and describes the corresponding export QA (German guide).

> **Support boundary:** Browser/SVG/vector-PDF views are human-readable views of the selected result. Mermaid and JSON are special-purpose projections. ArchiMate 3.1 and Visio 2012 downloads are experimental bounded subsets; named-tool interoperability and Microsoft Visio desktop open/edit/save/reopen behavior are not certified. These controls do not by themselves prove equivalence with a persisted snapshot; use an explicitly snapshot-bound Architecture Workbench endpoint for that authority. See the [Architecture export support boundary](FEATURE_MATRIX.md#architecture-export-support-boundary), [#965](https://github.com/carstenartur/Taxonomy/issues/965), [#966](https://github.com/carstenartur/Taxonomy/issues/966), and [#967](https://github.com/carstenartur/Taxonomy/issues/967).

For a handoff to Sparx EA, the direct XMI export creates an independent copy. To keep an existing model’s identity mappings across deliveries, use a reviewed connection in the architecture editor. With the optional Sparx plugin, that connection can deliver an updated native QEA copy. [Working-view Sparx export](SPARX_CURRENT_VIEW_EXPORT.md) · [Sparx tool integrations](../features/sparx-integration.md)

### SVG Export

Click **📥 SVG** in the main Export tab to download the complete selected diagram model as scalable vector graphics, including collapsed and offscreen branches. Viewport capture is a separate action. The SVG is suitable for embedding in documents or editing in vector graphics software.

### PNG Export

Click **📥 PNG** in the main Export tab to rasterise the same complete selected model used by SVG. The resolution selector controls the pixel scale. Verify the resulting dimensions and legibility, especially for large diagrams; viewport capture is a separate action.

### PDF (Print)

Click **📥 PDF** in the main Export tab to download a vector PDF from the complete selected diagram model. **Print diagram** and whole-page browser printing are separate actions with their own page layout and scope.

### CSV (Scores)

Click **📥 CSV** to download recorded node codes, names and effective relevance as a comma-separated file. `Score` is effective relevance; the optional `Reason` column contains an assessment diagnostic. Use saved analysis JSON for the complete recorded scoring rationale and assessment history.

The `AnalysisTaxonomies` and `AnalysisMode` columns identify the recorded analysis scope. They remain empty for older results without that information. Selection in the decision-report dialog applies to its Word/HTML/JSON report; CSV continues to use its own export action.

### Experimental Visio 2012 VSDX Subset

Click **📥 Visio 2012 subset** to download the experimental bounded Visio 2012 VSDX subset representing the Architecture View. The package includes anchor nodes, related elements, and labelled relationships. The package has technical validation. The Microsoft Visio desktop check for open, edit, save and reopen is outstanding. [External acceptance EXT-04](../internal/TODO-EXTERNAL-INPUT.md#ext-04)

For an exact persisted result, open the **Architecture Workbench**, select its snapshot and review the snapshot/commit and `visio-2012-opc-supported-subset-v3` profile shown before download. **Download Visio + manifest** returns a ZIP with `diagram.vsdx`, `mapping-profile.json` and `manifest.json`. The VSDX also embeds the same handoff/profile data. Stable Taxonomy identities, original types, scores, selection flags and authorized human review data are preserved as typed Shape Data; the manifest records every declared mapping and omission and binds the VSDX/profile bytes with SHA-256.

The primary page contains the complete selected graph; a second page shows a nonempty proper anchor/impact subset. The file embeds reusable native block, process, role, application, information, service, container and connector shapes. Connectors attach to explicit boundary points; the selected side does not switch automatically. Recorded container memberships are native and remain outside the semantic graph. The generated layout can differ from the browser. Limits apply together: 10,000 input elements, 30,000 relationships, 32 diagram pages plus 128 evidence/requirement pages, 20,000 rendered node occurrences including text blocks, 60,000 connectors and 32 MiB of uncompressed package data; individual text values are limited to 32,767 characters. Unsupported self-loops or dangling endpoints fail without a partial download.

Diagram pages display the requirement, its historical version author/date, the snapshot time, and the export actor/time/software version. Additional **Requirement** pages contain long original texts in full, with the diagram excerpt explicitly labeled. The saved historical version remains authoritative even if the requirement has since changed. Actual export creation time `exportedAt` is separate from snapshot time, so separate exports of the same content can have different timestamps and checksums. Unsaved working views identify their captured analysis input as working source and do not invent missing historical fields.

If the public Taxonomy address is configured through `TAXONOMY_EXPORT_PUBLIC_BASE_URL`, a saved export includes a clickable link to that exact requirement's editing page. The link contains no credentials and still requires normal sign-in and authorization. Select the workspace and branch shown in the file if necessary. Missing configuration or an unsaved working view produces an explanation of why no link is available. The link opens the current editing state; the version ID printed in the export identifies its original source.

Dense diagrams add native relationship detail pages with at most six endpoints and six relationships each. Compact `R…` relationship and `N…` node keys map back to canonical IDs in Shape Data; each detail caption identifies source → target and the full type where it fits. Captions stay upright, and opaque nodes cover crossing strokes. Long display labels may wrap or end with an ellipsis; the complete saved label remains in `taxonomy.label` and truncation is recorded. The manifest reports detail counts and covered key ranges if page, shape, connector or package-byte capacity is exhausted. The complete overview remains available; use native Shape Data or the report inventory for remaining relationships. Detail pages and connectors remain editable.

Complete recorded node and relationship explanations also appear on visible evidence pages. The `N…`/`R…` keys connect compact diagram shapes to these wrapped original texts. Required explanations are never silently dropped when an export limit is exceeded.

Use the VSDX for visual editing. Changes stay in the edited file. Use ArchiMate Exchange for model handoff with type mappings and a loss report. [VSDX profile and acceptance procedure](../dev/VISIO_HANDOFF_PROFILE.md)

If a Visio download fails, record the build commit, exact error and downloaded file if available. The application checks for login pages and incomplete ZIP responses before download.

### Experimental ArchiMate 3.1 Subset

Click **📥 ArchiMate 3.1 subset** to download the experimental bounded ArchiMate 3.1 subset. Every file is validated against the pinned 3.1 XSD set. In the snapshot workbench, **Download ArchiMate + manifest** includes the XML, versioned mapping profile and machine-readable loss report. Stable IDs, typed properties and view membership survive the supported Taxonomy reader round trip. New workbench exports use profile v4. Independent-tool interoperability evidence covers specific example files. For an Archi return, the preview uses the original and returned files to report observed representation changes. General product certification is outstanding. [Profile and limits](../dev/ARCHIMATE_EXCHANGE_PROFILE.md) · [Archi return](../features/standards-interoperability.md#bounded-archi-return-to-catalogue-relations)

### Mermaid Flowchart Export

Click **📥 Mermaid** to download the Architecture View as a Mermaid flowchart text file (`.mmd`). The generated diagram uses:

- **Subgraphs** for each taxonomy layer (Capabilities, Processes, Services, etc.)
- **Colour-coded class definitions** matching the layer colour scheme
- **Labelled edges** showing relationship types (REALIZES, SUPPORTS, etc.)
- **Anchor markers** (★) and relevance percentages

The Mermaid file can be embedded directly in GitHub READMEs, Confluence pages, and any Markdown renderer that supports Mermaid syntax. Simply paste the content inside a ` ```mermaid ` code block.

### JSON Scores Export

Click **📥 JSON** (in the export group, visible after a successful analysis) to download the current analysis result as a `SavedAnalysis` JSON file. The file contains:

- The business requirement text
- All scored node codes and their scores (0–100)
- The reasons/explanations for each scored node
- The LLM provider name and a timestamp

For a candidate review, JSON file format 5 also records the candidate cohort size and the available review report with its reasons, contributions, quotations and relationships. This works for reviews with no numeric scores.

Use **📤 Load Scores** to reopen the result or share the file with colleagues. In the live view, **Open the imported decision tree** opens the reasons recorded in the file. Loading the file does not start a model call.

> **Semantic distinction:** Interpret numeric scores together with the saved assessment status, selected scope and coverage. An absent score is not a negative finding; a zero from an old or partial import alone does not prove a successful assessment. Preserve supplied status/provenance when loading results.

### Loading a Saved Analysis (Import)

Open **Architecture → Export → 📤 Load Scores** (available there without existing scores) to load a previously exported `SavedAnalysis` JSON file. After selecting the file:

1. The business requirement text is restored in the text area.
2. The tree shows the recorded assessments. A candidate review file restores its qualitative findings.
3. The export buttons become visible.
4. A status message confirms how many nodes were scored and reports any warnings (e.g. node codes not present in the current taxonomy version).

This enables **offline review** and **reproducibility** — you can share a scored result with a colleague who can open it without needing an API key.

> 📖 For importing architecture models from external frameworks (UAF, APQC, C4/Structurizr), see **[Framework Import](FRAMEWORK_IMPORT.md)**.

### When Export Buttons Appear

JSON export is also available for a candidate review without numeric scores. Score-dependent export buttons become available when a valid recorded score is present; a recorded zero also qualifies. Navigation or reload does not by itself prove that saved work is lost. Reopen the saved working draft or project snapshot in the same context and check the recorded status before repeating model calls. A hint message **"📋 Analyze first to enable exports"** is shown when exports are unavailable. Re-run the analysis or use **📤 Load Scores** to restore the export buttons.

---

### 10a. Generating Reports (MD/HTML/DOCX)

The Export tab includes a **📄 Full Report** section with three buttons that generate a comprehensive architecture analysis report in different formats:

![Export tab with report buttons](../images/23-export-buttons.png)

| Button | Format | Output |
|---|---|---|
| **📄 Report (.md)** | Markdown | A `.md` file viewable in any Markdown editor or repository (GitHub, GitLab) |
| **📄 Report (.html)** | HTML | A self-contained `.html` file that opens in any browser |
| **📄 Report (.docx)** | Word | A `.docx` file for Microsoft Word or LibreOffice Writer |

#### How to Generate a Report

1. Run an analysis on the **Analyze** tab (scores must be present).
2. Switch to the **Export** tab.
3. Scroll to **📄 Full Report** and click the desired format button.
4. The report is generated server-side and downloaded automatically.

#### What the Report Contains

Each report includes:

- The original **business requirement** text.
- A scored taxonomy tree showing all nodes with a score ≥ 20.
- **Architectural recommendations** derived from the analysis.
- Summary statistics (total nodes scored, top categories).

> **Note:** The report buttons only appear when analysis scores are available — the same condition as the other export buttons (see [When Export Buttons Appear](#when-export-buttons-appear)).

<a id="configurable-decision-report"></a>
### 10b. Configure a decision report (Word/HTML/JSON/Visio)

Open **Decision report …** under **Decision Evidence** in the Export tab, on a saved requirement's detail page or in its architecture view. These entry points share the same dialog. Opening it from a single-tree view preselects that taxonomy. For a saved result, both the choices and the report belong to the selected analysis snapshot.

The **Decision brief** is the default for Word and HTML. It includes the original requirement, recorded and conditional contributions, open questions and provenance. Long lists show up to five entries per section and the number of additional entries. Select **Full** for the decision tree, individual assessments and detailed evidence. Direct snapshot downloads accept `profile=FULL` for the detailed report.

#### Explore a Visio drawing or print a wall chart

Choose **Visio (.vsdx)** to work with individual shapes and connectors. Select a node and open **Shape Data** in Visio to read its recorded score and reason, where available. Choose **Visio PDF (.pdf)** to read, share or print fixed drawing pages. The PDF option appears when this renderer is enabled.

| Drawing layout | When to use it |
|---|---|
| **Explore on screen** (default) | Zoom and follow the decision trees for the selected taxonomies. A saved architecture, when available, has its own drawing. In VSDX you can move and edit shapes. |
| **Print as a wall chart** | Choose A4, A3, A2, A1 or A0 landscape. The default is **A1** (841 × 594 mm). Enable **Show short reasons on the drawing** to print a short version of recorded explanations alongside the nodes. |

**Show responsibilities** is selected in both layouts. Recorded organizational assignments appear on the corresponding nodes. Clear this option to hide them. **Include report appendix** is switched off by default. Select it to add supporting pages, including the full requirement text when available.

For a wall chart, check the paper dimensions and selected taxonomy codes in the dialog. For A1 or A0, select matching media in the large-format printer driver. When **Generate print preview** is available, select it, then **Open print preview (new tab)** to inspect the PDF rendered from this selection. Changing the paper size, taxonomies or another option clears the preview. Generate it again before printing. If the PDF renderer is unavailable, download the VSDX and open its print preview in Visio.

#### Create a Word report with an overview and reasons

1. Open the required analysis result, then **Decision report …**.
2. Keep **Word (.docx)** and the default **Standard** content. Choose **Compact** when you only need a shorter overview. Also check **Document language**; **Follow analysis** uses the recorded analysis language.
3. Under **Taxonomies in this report**, select the required taxonomy, such as **CP**. Select several for a small collection. At least one must remain selected.
4. Check the source reference and **recorded analysis** scope. Taxonomies outside that scope cannot be selected.
5. Open **More options** if needed. Choose **Short — main sections** or **None** for contents, and **Automatic (landscape)** for the decision tree.
6. Click **Download**. The export uses existing scores and reasons; it does not start another analysis.

The following illustrations show the current dialog component with labelled example input.

![Decision report: Word, Standard content and selected CP taxonomy; IP is outside the analysis scope](../images/decision-export-dialog-en.png)

#### Content and more options

| Content | Default sections |
|---|---|
| **Compact** | Short summary with essential recorded reasons for each selected taxonomy and its complete saved decision tree; no cover; complete original reasons remain accessible through the node keys |
| **Standard** | Adds decision reasoning and available saved architecture |
| **Full** | Also includes a cover and detailed evidence |

The dialog starts with **Standard**, short contents and **Automatic (landscape)**. Changing content depth preserves the selected tree layout and contents. A full report therefore keeps its graphical overview; **Table** remains available as an explicit choice.

Under **More options**, select individual sections. Contents can cover the main sections, show detailed entries or be omitted. The saved-architecture section is disabled for a taxonomies-only analysis. Available source references, status and warnings remain visible in a short report.

The Word report begins with an overview of every selected taxonomy: area relevance, assessment status, a principal decision path and its recorded reason. Areas without positive matches or completed assessments also appear. Connected tree figures then show parent-child relationships, numeric scores and relevance bars. For printed pages, nodes are arranged vertically with indentation for each taxonomy; this differs from the spatial layout of the shared browser view. A clickable node key below each figure leads to the complete reason, with a return link to its tree. Decision chapters and reasons precede exhaustive architecture and provenance material.

Export uses the recorded reasons. To request fuller reasons, select **Preferences → LLM Configuration → Explanation Length → Detailed** before starting a new analysis. The report profiles **Compact**, **Standard** and **Full** control which sections are included; they do not generate additional model responses.

![More export options: short contents, A4 landscape and individual report sections](../images/decision-export-options-en.png)

**Automatic (landscape)** places a small tree on one A4 landscape page, uses A3 when needed and divides larger trees into complete, readable continuation pages. **A4 landscape — one page** and **A3 landscape — one page** apply separately to each selected taxonomy. A message explains when the complete tree cannot fit legibly. Then choose **Automatic**, **A3** or **Table**. With several taxonomies, each tree has its own page area. The short introduction can occupy an additional portrait page.

The tree preserves saved decisions, including rejected and open alternatives. A collapsed browser branch does not shorten the report. Selecting a successful part does not make an incomplete source analysis complete; its status and warnings remain visible.

#### Other formats, narrow screens and retry

**HTML** uses the selected content and displays the tree as a vector graphic or table. Printed page layout depends on the browser. **JSON** includes the complete structured evidence for the selected taxonomies; content-profile and page-layout controls are hidden for that format. Decision-report JSON is a separate export alongside the existing action for saving analysis scores.

The same dialog is available on narrow screens. Common choices appear first; open **More options** for additional settings.

![Decision export on a narrow screen with format, content, taxonomy selection and download action](../images/decision-export-mobile-en.png)

If a download fails, your settings remain in the open dialog. Read the message, adjust the page layout if needed and click **Download** again. If the saved scope could not be loaded, use **Retry loading**. **Cancel** or Escape closes the dialog while no download is running.

### Look up the original source of an architecture element

Select an element in the architecture view. For catalogue rows that carry a citation, the element details show the original **Source** and **Reference** values. The catalogue revision identifies the taxonomy retained for the analysis. A historical result can recover its citations from its own saved catalogue tree.

Visio exposes the citation in Shape Data and Archi in the element properties. Use the element ID to find its entry in the Word or PDF inventory. Mermaid displays a short citation on the node and keeps the complete entry in the diagram source. Use the export menu in the analysis or the saved architecture to download the elements and directed relationships in Excel or CSV format. The Excel workbook contains a separate worksheet for each. [Verified example files and visual comparison](../testing/fragment-reuse/source-pilots/export-formats/README.md)

See the [export contracts and verification evidence](https://github.com/carstenartur/Taxonomy/blob/main/docs/testing/contextual-exports.md) for source handling, format limits and screenshot provenance.

---

<a id="guide-section-11"></a>
## 11. Search

The **Search Taxonomy** panel in the taxonomy catalogue (collapsible, above the tree) provides four search modes to find taxonomy nodes. Open it by clicking the **🔍 Search Taxonomy** summary.

### Search Modes

| Mode | Description | Requires Embeddings? |
|---|---|---|
| **Full-text** | Lucene-based keyword search across node names and descriptions | No |
| **Semantic** | KNN vector similarity using sentence embeddings | Yes |
| **Hybrid** | Reciprocal Rank Fusion combining full-text and semantic results | Yes |
| **Graph** | Graph-semantic search including relation-aware results | Yes |

### Using the Search Panel

The input example and visible help change with the selected mode. **Full-text** accepts keywords or a full or partial node code, such as `BP-1000`. **Semantic** accepts natural language, such as “How can we record working time securely?”; no special query syntax is required. **Hybrid** accepts keywords or natural language and combines both kinds of matches. **Graph** accepts a natural-language topic and requires a supported, ready selected branch, as described below.

1. Select a **search mode** from the dropdown and read its input guidance.
2. Type your query into the **search input** field.
3. Choose the **max results** count (10, 20, or 50).
4. Click **🔍 Search** or press Enter.
5. Results appear as a clickable list. Click any result to highlight the node in the taxonomy tree.

For **Hybrid**, choose **Show architecture** to open the same graph as the live preview. The number on each direct hit is its rank in the reference catalogue results. Indirect hits are one recorded relationship away in the selected model. For an unpublished draft the graph uses the exact workspace revision and its catalogue. For Git it verifies the projection against the selected commit. **Load more relationships** checks the next five direct hits. If the version cannot be verified, the direct hits remain available. **Back to results** returns to the original search.

Activating a result by mouse or keyboard also selects its node in **Graph Explorer**, retaining the current query mode and hop limit. **Previous** and **Next** use the same linked selection. The architecture diagram retains its selection, focus mode, filters and viewport. Your current work area, architecture source and editor drafts are preserved.

Search-mode illustrations:

![Full-text search results](../images/29-search-fulltext.png)

![Semantic search results](../images/30-search-semantic.png)

![Hybrid search results](../images/31-search-hybrid.png)

Graph Explorer node queries are a separate operation from graph-semantic search.

Graph mode checks the selected repository, workspace and branch. For a branch with projected relations, the search uses the published node and relation vectors for that branch’s current commit and embedding model. The Graph option becomes available when that index is ready, including while the global index is still being built. When you change branches, the search keeps your query and clears results from the previous source.

### Embedding Status

The **🧠 Embeddings** badge in the expanded **System status** shows whether semantic embeddings are available:

- **🧠 Embeddings: N nodes** (blue) — embeddings are loaded; mode availability also depends on index readiness, and Graph checks the selected scope on each request.
- **🧠 Embeddings: unavailable** (grey) — the global semantic index is unavailable. Graph search has its own readiness check for the selected branch.

When the embedding model itself is unavailable, the Semantic, Hybrid, and Graph options are greyed out.

### Find Similar Nodes

Each taxonomy node row includes a **🔍 Similar** button. Clicking it opens the Search Panel and lists the 10 most semantically similar nodes (requires embeddings).

---

<a id="guide-section-12"></a>
## 11a. Quality Dashboard

The **📊 Quality Dashboard** panel (right column, collapsible) displays metrics about relation proposal quality. Open it by clicking the summary; metrics are loaded automatically.

The dashboard counts the retained proposal inbox for the selected repository. A personal workspace also sees central proposals in that repository. Sibling workspace and other repository reviews are excluded. Other branches in the same workspace see the same inbox history. Totals, type breakdown and rejected examples are calculated from one observation. Accepting or undoing a review targets the selected Git branch and requires its current head. The inbox cannot be retrieved at an old Git commit.

### Summary Metrics

| Metric | Description |
|---|---|
| **Total** | Total number of proposals generated |
| **Accepted** | Proposals accepted and converted to relations |
| **Rejected** | Proposals rejected by a reviewer |
| **Pending** | Proposals awaiting review |
| **Rate** | Acceptance rate (accepted ÷ total, as a percentage) |

### By Relation Type

A breakdown table shows how many proposals of each relation type were proposed, accepted, rejected, and the acceptance rate for that type.

### Top Rejected

The table lists the most-confident proposals that were rejected (highest confidence false positives). Hover over a row to see the rejection rationale.

Click **🔄 Refresh** to reload the dashboard at any time.

---

<a id="guide-section-13"></a>
## 11b. Relations Browser

The **🔗 Relations Browser** panel (right column, collapsible) lets you browse, create, and delete confirmed taxonomy relations.

### Browsing Relations

1. Open the **🔗 Relations Browser** panel.
2. Optionally filter by relation type using the dropdown.
3. A table lists all matching relations showing source, target, type, and provenance.

If the relation view has not been built or is out of date, the panel shows its repository, workspace, branch and Git revision. Use **Rebuild relation view** to rebuild this derived view from the current saved revision. This requires the existing rebuild permission. Once the view is ready, the table reloads automatically.

### Creating a Relation

1. Click **➕ New Relation** to open the Create Relation modal.
2. Enter the **Source Node Code** and **Target Node Code**.
3. Select the **Relation Type**.
4. Optionally add a **Description**.
5. Click **Create**.

### Deleting a Relation

Click the **✖** button on any relation row and confirm the deletion.

### Requirement Impact Analysis

The **🎯 Req. Impact** button in the Graph Explorer panel runs a transitive impact analysis based on the current analysis scores. It shows which taxonomy elements are indirectly affected through the relation graph.

1. First, run an analysis (see [Section 4](#4-analyzing-a-business-requirement)).
2. Click **🎯 Req. Impact** in the Graph Explorer.
3. The results show impacted elements and the relationships traversed.

To revisit the evidence from a saved requirement analysis, open the requirement's
**Analyses** tab and select the saved result. **Impact analysis evidence** opens
the requirement version used for that result. Its architecture link opens the
recorded Git checkpoint or the exact retained model revision when the analysis
used a working revision with no verified checkpoint.

---

<a id="guide-section-14"></a>
## 11c. Requirement Coverage

The **📋 Requirement Coverage** panel (right column, collapsible) tracks which taxonomy
nodes are covered by your recorded requirements, and highlights nodes that have not yet
been covered by any requirement (gap candidates).

### Opening the Panel

Click the **📋 Requirement Coverage** summary in the right column. Coverage statistics
are loaded automatically from the database.

<img src="../images/26-coverage-dashboard-empty.png" alt="Coverage Dashboard — empty state" width="600">

### Summary Metrics

| Metric | Description |
|---|---|
| **Total nodes** | Total number of taxonomy nodes |
| **Covered** | Nodes covered by at least one requirement |
| **Uncovered** | Nodes with no requirement coverage (gap candidates) |
| **Coverage %** | Percentage of nodes that have coverage |
| **Requirements** | Distinct requirement IDs that have been recorded |
| **Avg req/node** | Average number of requirements per covered node |

### Top Covered Nodes

A table showing the 10 nodes covered by the most requirements. Click a node code to
view the list of requirements that cover it, together with scores and analysis timestamps.

### Gap Candidates

Coverage records and diagram thresholds are view-specific policies, not a universal relevance cutoff or proof of implementation. An unrecorded catalogue node may be outside the requirement scope. Review unresolved assessments and the actual need before declaring a functional gap.

A table shows up to 10 nodes without recorded coverage in this view. They are review candidates, not proven functional gaps: a catalogue entry may be outside the requirement scope or excluded by the recording threshold.

<img src="../images/27-coverage-dashboard-data.png" alt="Coverage Dashboard — after recording an analysis" width="600">

### Recording an Analysis

1. Run a requirement analysis in the main panel (enter your business text and click **Analyse**).
2. Open the **📋 Requirement Coverage** panel.
3. Click **📥 Record Current Analysis**.
4. Enter a short requirement identifier (e.g. `REQ-101`) when prompted.
5. The analysis scores are sent to the server; nodes scoring ≥ 50 are recorded as covered
   by that requirement.

Click **🔄 Refresh** to reload coverage statistics after recording new analyses.

> **Tip:** Use descriptive requirement IDs (e.g. `REQ-001-COMMS`, `SPRINT-3-SEC`) to
> build up a requirement register over time and track architecture coverage per sprint or
> release.

---

<a id="guide-section-15"></a>
## 11d. Architecture Gap Analysis

The **Architecture Gap Analysis** identifies missing architectural relations by comparing
what *should* exist (according to the compatibility matrix) with what *actually* exists in
the knowledge base.

### What It Does

For each high-scoring node from a requirement analysis, the gap analysis checks:

1. **Expected outgoing relations** — which relation types should this node's taxonomy root have? (e.g., a Capability should `REALIZES` a Core Service)
2. **Actual relations** — which of those expected relations actually exist in the knowledge base?
3. **Missing relations** — the difference: expected minus actual.

### Using the API

Send a `POST` request to `/api/gap/analyze` with the scores from a requirement analysis:

```json
{
  "scores":       { "CP": 85, "BP": 72 },
  "businessText": "Secure voice communications",
  "minScore":     50
}
```

The response contains:

| Field | Description |
|---|---|
| **Missing relations** | Expected but absent relations (e.g., "CP has no REALIZES to any CR node") |
| **Incomplete patterns** | Relation chains with at least one missing step |
| **Coverage gaps** | Nodes with high scores but missing expected architectural neighbours |

### Interpreting Results

- **Missing relations** flag absent compatible links for review. Compatibility does not establish that a link is required; review requirement scope and unresolved assessments before adding it.
- **Incomplete patterns** show *which chain of relations is broken* and where.
- **Coverage gaps** highlight nodes that are important for the requirement but architecturally isolated.

> **Tip:** After running a gap analysis, use the Relation Proposals feature (§9) to propose new relations that fill the identified gaps.

See the [API Reference](API_REFERENCE.md#gap-analysis) for full request/response documentation.

---

<a id="guide-section-16"></a>
## 11e. Architecture Recommendation

The **Architecture Recommendation** feature combines requirement scoring, gap analysis, and semantic search into an automated pipeline that produces architecture recommendations for a business requirement.

### What It Does

The recommendation pipeline executes four steps:

1. **Confirm elements** — the deterministic recommendation view labels nodes above its configured threshold (for example ≥ 70) as confirmed candidates. This is not human approval and does not prove that a low-weight dependency is unnecessary.
2. **Gap analysis** — identifies missing architectural links (see §11d).
3. **Candidate proposal** — for each gap, proposes candidate nodes from the missing taxonomy root, ranked by semantic similarity to the business requirement when the embedding model is available.
4. **Relation suggestion** — suggests relations that would fill the identified gaps.

### Using the API

Send a `POST` request to `/api/recommend`:

```json
{
  "scores":       { "CP": 85, "BP": 72 },
  "businessText": "Secure voice communications",
  "minScore":     50
}
```

The response contains:

| Field | Description |
|---|---|
| **Confirmed elements** | High-confidence matched nodes (score ≥ 70) |
| **Proposed elements** | AI-suggested nodes to fill gaps |
| **Suggested relations** | Relations that would complete the architecture |
| **Confidence** | Overall confidence percentage |
| **Reasoning** | Step-by-step log of the recommendation pipeline |

### Interpreting Results

- **Confidence** reflects how complete the existing architecture is for the given requirement: `confirmed / (confirmed + gaps) × 100%`.
- **Proposed elements** are suggestions — they should be reviewed by an architect before being accepted.
- **Suggested relations** can be created manually via the Relations Browser (§11b) or by accepting proposals (§9).

> **Tip:** Use the recommendation pipeline after an initial analysis to get a comprehensive view of what exists, what is missing, and what to do about it.

See the [API Reference](API_REFERENCE.md#recommendations) for full request/response documentation.

---

<a id="guide-section-17"></a>
## 11f. Architecture Pattern Detection

The **Architecture Pattern Detection** feature checks whether standard architecture patterns
are present (complete or partially complete) in the relation graph.

### Pre-defined Patterns

The system checks the following architecture patterns:

| Pattern | Chain | Description |
|---|---|---|
| **Full Stack** | CP → REALIZES → CR → SUPPORTS → BP → CONSUMES → IP | A capability fully realised through services, processes, and information products |
| **App Chain** | UA → USES → CR → SUPPORTS → BP | A user application consuming services that support business processes |
| **Role Chain** | BR → ASSIGNED_TO → BP → CONSUMES → IP | A business role assigned to a process that consumes information products |

### Using the API

**For a specific node:**

```
GET /api/patterns/detect?nodeCode=CP
```

**For scored nodes from an analysis:**

```json
POST /api/patterns/detect
{
  "scores": { "CP": 85, "BP": 72 },
  "minScore": 50
}
```

### Interpreting Results

The response shows:

| Field | Description |
|---|---|
| **Matched patterns** | Patterns that are 100% complete |
| **Incomplete patterns** | Patterns where at least one step is present but some are missing |
| **Pattern coverage** | Percentage of detected patterns that are fully matched |

For each pattern, you can see:
- **Expected steps** — all the steps the pattern requires
- **Present steps** — steps that exist in the graph
- **Missing steps** — steps that are absent
- **Completeness** — percentage of steps present (0–100%)

> **Tip:** Incomplete patterns reveal specific architectural gaps. Use the missing steps
> to guide which relations to create next — either manually or via the Relation Proposals pipeline (§9).

See the [API Reference](API_REFERENCE.md#pattern-detection) for full request/response documentation.

---

<a id="guide-section-18"></a>
## 11g. Architecture DSL

The **Architecture DSL** is a text-based domain-specific language for describing architecture models as versionable, diff-friendly source files. It serves as the **single source of truth** for architecture definitions — changes are committed to a Git-backed repository, can be reviewed in pull requests, and are materialized into the application database.

### Why DSL?

| Traditional approach | DSL approach |
|---|---|
| Architecture stored in database only | Architecture stored as readable text files |
| Changes are invisible until compared | Changes are visible as Git diffs |
| No review process for architecture changes | Changes can be reviewed before merging |
| Hard to reproduce past states | Full version history via Git |
| Database-dependent | Portable text format |

### DSL Format Overview

DSL documents use the `.taxdsl` format. A document consists of an optional `meta` block followed by brace-delimited blocks for elements, relations, requirements, mappings, views, and evidence. Blocks use `{` `}` delimiters and properties use `key: value;` syntax.

**Example document:**

```
meta {
  language: "taxdsl";
  version: "2.0";
  namespace: "mission.hospital-comms";
}

element CP-1023 type Capability {
  title: "Communication and Information System Capabilities";
  description: "Ability to provide communication and information systems";
  taxonomy: "Capabilities";

  x-owner: "CIS";
  x-criticality: "high";
}

element BP-1327 type Process {
  title: "Enable";
  description: "Enablement of operations";
  taxonomy: "Business Processes";
}

relation CP-1023 REALIZES BP-1327 {
  status: accepted;
  confidence: 0.83;
  provenance: "manual";
}

requirement REQ-001 {
  title: "Integrated communication platform for clinical staff";
  text: "Provide integrated communication and information services for hospital staff across all departments";
}

mapping REQ-001 -> CP-1023 {
  score: 0.92;
  source: "llm";
}

view hospital-comms-overview {
  title: "Hospital Communications Architecture Overview";
  include: CP-1023;
  include: BP-1327;
  layout: layered;
}
```

### Block Types

| Block | Header syntax | Description |
|---|---|---|
| `meta` | `meta {` | Document metadata: language, version, namespace |
| `element` | `element <ID> type <TypeName> {` | Architecture element; ID must be a valid taxonomy code from the workbook |
| `relation` | `relation <SourceID> <RelType> <TargetID> {` | Directed relation between two elements |
| `requirement` | `requirement <ID> {` | Business requirement text |
| `mapping` | `mapping <ReqID> -> <ElementID> {` | Requirement-to-element mapping with score |
| `view` | `view <ID> {` | Named subset of elements for diagram generation |
| `evidence` | `evidence <ID> {` | Supporting evidence for a relation; target specified via `for-relation` property |
| `source` | `source <ID> {` | Source artifact identity (regulation, document, etc.) |
| `sourceVersion` | `sourceVersion <ID> {` | Concrete version/snapshot of a source |
| `sourceFragment` | `sourceFragment <ID> {` | Traceable fragment within a source version |
| `requirementSourceLink` | `requirementSourceLink <ID> {` | Links a requirement to its source(s) |

### Element Types

| Type name | Taxonomy root | Description |
|---|---|---|
| `Capability` | CP | A bounded, outcome-oriented ability |
| `Process` | BP | Business process |
| `CoreService` | CR | Core service (SOA) |
| `COIService` | CI | Community of Interest service |
| `CommunicationsService` | CO | Communications infrastructure |
| `UserApplication` | UA | User-facing application |
| `InformationProduct` | IP | Structured information output |
| `BusinessRole` | BR | Organisational role |

### Relation Types

See [§15 Relation Types Reference](#15-relation-types-reference) for the full list of 12 relation types and their compatibility rules.

### Source Provenance in the DSL

Requirements can be linked to their origin using provenance blocks.  This
enables traceability from architecture decisions back to the original source
material.

#### Source Artifact

```text
source SRC-001 {
  type: "REGULATION";
  title: "Verwaltungsvorschrift Beispiel";
  canonicalIdentifier: "VV-2026-001";
  canonicalUrl: "https://example.gov/vv/2026/001";
  originSystem: "gov-portal";
  language: "de";
}
```

Supported `type` values: `BUSINESS_REQUEST`, `REGULATION`, `FIM_ENTRY`,
`UPLOADED_DOCUMENT`, `EMAIL`, `MEETING_NOTE`, `WEB_RESOURCE`, `MANUAL_ENTRY`,
`LEGACY_IMPORT`.

#### Source Version

```text
sourceVersion SRCV-001 {
  source: "SRC-001";
  versionLabel: "2026-04-01";
  retrievedAt: "2026-04-15T09:32:00Z";
  effectiveDate: "2026-04-01";
  mimeType: "application/pdf";
  contentHash: "sha256:abc123...";
}
```

#### Source Fragment

```text
sourceFragment SFR-001 {
  sourceVersion: "SRCV-001";
  sectionPath: "Kapitel 2 > Abschnitt 2.1";
  paragraphRef: "§ 4 Abs. 2";
  pageFrom: 3;
  pageTo: 3;
  text: "Die Behörde muss sicherstellen, dass ...";
  fragmentHash: "sha256:def456...";
}
```

#### Requirement Source Link

```text
requirementSourceLink RSL-001 {
  requirement: "REQ-001";
  source: "SRC-001";
  sourceVersion: "SRCV-001";
  sourceFragment: "SFR-001";
  linkType: "EXTRACTED_FROM";
  confidence: 0.91;
  note: "Automatically extracted from administrative regulation parser";
}
```

Supported `linkType` values: `IMPORTED_FROM`, `EXTRACTED_FROM`, `QUOTED_FROM`,
`DERIVED_FROM`, `CONFIRMED_BY`, `REFERENCES`.

### Extension Attributes

Any property starting with `x-` is treated as an **extension attribute**. Extensions are preserved across round-trips and are not validated — they provide a user-defined extensibility mechanism:

```
element CP-1023 type Capability {
  title: "Communication and Information System Capabilities";

  x-owner: "CIS";
  x-criticality: "high";
  x-lifecycle: "target";
}
```

### Serialization Guarantees

The DSL serializer produces **deterministic, Git-diff-friendly** output:

| Property | Guarantee |
|---|---|
| **Block ordering** | Sorted by kind (elements → relations → requirements → mappings → views → evidence), then by primary ID within each kind |
| **Property ordering** | Canonical order per block kind (e.g., title → description → taxonomy for elements) |
| **Extension ordering** | Alphabetically sorted after known properties, separated by a blank line |
| **Escape sequences** | `\"` and `\\` in quoted values for special characters |
| **Round-trip stability** | `parse → serialize → parse → serialize` always produces identical output |

These guarantees mean that **the same architecture always serializes to the same text**, regardless of the order in which elements were added. Git diffs show only actual semantic changes.

### DSL Editor Panel

The DSL Editor tab in the application provides a full-featured code editing experience powered by **CodeMirror 6**:

1. **Syntax highlighting** — DSL keywords (`element`, `relation`, `meta`, `view`), taxonomy codes, relation types, and property names are colour-coded for readability
2. **Autocompletion** — Context-aware suggestions appear as you type: block keywords, element types, relation types, and taxonomy codes
3. **Live validation** — Errors and warnings from the server-side validator are displayed inline with red/yellow markers in the gutter
4. **Load Current** opens the selected architecture, semantic revision or Git checkpoint as project DSL. The source includes explicitly adopted standalone elements, packages, views, mappings, evidence and extensions. **Export full catalogue** downloads the global catalogue in a separate file. Earlier revisions with an unknown catalogue keep that status. **Compare with current catalogue** adds its generation to the draft as a separate comparison. Commit the draft to keep that comparison.
5. **Edit** — Modify the DSL text directly in the editor
6. **Validate** — Check the DSL for errors and warnings
7. **Format** — Reformat DSL to canonical style (Shift+Alt+F)
8. **Commit** — Save changes to the Git-backed repository with a commit message
9. **Branch management** — Create branches, cherry-pick, and merge

#### Syntax Highlighting

The DSL editor uses colour-coded syntax highlighting for all token types in both light and dark mode:

| Element | Colour (Light) | Colour (Dark) | Example |
|---|---|---|---|
| Block keywords | **Purple** bold | Purple | `element`, `relation`, `meta` |
| Domain types | **Orange** | Yellow | `Capability`, `Service` |
| Relation types | **Red** bold | Red | `REALIZES`, `SUPPORTS` |
| Property names | **Teal** | Green | `title:`, `description:` |
| String values | **Green** | Green | `"Secure Voice"` |
| Taxonomy codes | **Blue** | Blue | `CP-1023`, `BP-1327` |
| Numbers | **Cyan** | Cyan | `0.85` |
| Status values | **Orange** | Orange | `accepted`, `proposed` |
| Comments | **Grey** italic | Grey | `# comment` |
| Brackets | **Slate** | Grey | `{`, `}` |

#### Autocompletion

Context-aware suggestions appear as you type:

| Context | Suggestions |
|---|---|
| Start of line | Block keywords: `element`, `relation`, `meta`, `view`, … |
| After `element <ID> type ` | Domain types: `Capability`, `Service`, `Process`, … |
| After `element ` | Taxonomy codes from the catalogue (fetched dynamically) |
| After `relation <ID> ` | Relation types: `REALIZES`, `SUPPORTS`, `USES`, … |
| Inside block body | Property keys: `title:`, `description:`, `status:`, … |
| After `status: ` | Status values: `accepted`, `proposed`, `provisional`, `rejected` |
| After `confidence: ` | Numeric suggestions: `0.0`, `0.1`, …, `1.0` |
| After `provenance: ` | Provenance values: `manual`, `llm-inferred`, `imported`, `propagated` |

Press **Ctrl+Space** to trigger autocompletion manually.

![DSL Editor panel](../images/34-dsl-editor-panel.png)

After accepting proposals, the exported DSL includes `relation` blocks alongside `element` blocks, showing the full architecture data model:

![DSL Editor with relations](../images/40-dsl-editor-with-relations.png)

### Version Control

The application maintains durable accepted editor operations separately from explicit **Git checkpoints**. Git objects and refs use the configured database-backed repository; an external Git server is optional. Unsaved typing, an accepted semantic operation, a Git commit and an immutable analysis snapshot are different states.

You interact with version control through the GUI — there is no need to use Git commands. The key concepts:

- **Branches** — Use branches to experiment with architecture changes without affecting the main version. You can switch branches, create new ones, and merge them.
- **Commits** — Every time you save a version or commit in the DSL Editor, a snapshot is recorded. You can browse, compare, restore, or undo commits at any time.
- **Undo / Restore** — In the Versions tab, branch-head Undo resets the selected branch to its parent. Personal editor Undo instead records an inverse semantic operation and preserves its journal; dependencies can block it. Restore creates a new checkpoint from selected earlier content. Review the context and confirmation; none is an installation-wide backup restore.

For details on how to use these features step by step, see [§12 Versions Tab](#12-versions-tab) below.

> 📖 For a comprehensive guide to branching, merge previews, conflict detection, staleness tracking, and the full Git REST API, see **[Git Integration](GIT_INTEGRATION.md)**.

### Materialization

**Scope:** Materialization updates the selected authorized repository/workspace projection, not every relation in an installation. Review the target and preview before applying changes; see [Architecture editor](ARCHITECTURE_EDITOR.md) for the semantic editor contract.

When you edit the DSL and commit changes, **materialization** builds the selected workspace view used by the Relations Browser. It does not populate the primary catalogue used by the Graph Explorer or change an existing immutable analysis snapshot.

- **Full materialization** replaces the relations of the selected authorized projection with the DSL content.
- **Incremental materialization** applies only the differences (delta) between the current database state and the DSL, which is faster for large models.

Both options are available in the DSL Editor panel. After materializing, the Git Status Bar at the top of the page will update to show the projection is **fresh** (in sync).

### Hypotheses

When the AI analyses a business requirement, it generates **hypotheses** — provisional relations that need your review before becoming permanent:

1. The AI proposes a relation (e.g., "CP-1023 REALIZES BP-1327").
2. You review it in the **Relations** tab using the Accept / Reject buttons.
3. **Accepted** hypotheses are saved as architecture relations in the selected workspace. Inspect that workspace context; the primary-catalogue Graph Explorer is a separate scope.
4. **Rejected** hypotheses are marked as rejected and excluded from future exports.

### Commit History Search

You can search through the full commit history directly in the Versions Tab. The search covers:

- **Commit messages** — Find commits by description (e.g., "review round 2").
- **Changed elements** — Find all commits that affected a specific element or relation.

See [§12 Versions Tab](#12-versions-tab) for how to use the search in the GUI.

---

<a id="guide-section-19"></a>
## 12. Versions Tab

The versions view provides a visual interface for browsing, managing, and reverting architecture versions. Choose **View → Version history** to open it.


### Branch Selector

At the top-right of the Versions tab, you will see a **Branch** dropdown. This shows all available branches in the architecture repository.

- **Select a branch** to view its commit history.
- The default branch is `draft` — this is where new architecture changes are saved.
- If you have created variant branches (e.g., for experimentation), you can switch between them here.

### History Timeline

The **🕓 History** sub-tab displays a timeline of all commits on the selected branch. Each entry shows:

- **Commit message** — What was changed (e.g., "Baseline after review round 2").
- **Timestamp and author** — When and by whom the change was made.
- **Short commit ID** — A 7-character identifier for the commit (e.g., `a3f8c2d`).

Each timeline entry has four action buttons:

| Button | Action |
|---|---|
| **👁 View** | Opens a modal showing the full DSL text at that version |
| **🔍 Compare** | Shows a diff between that version and the current HEAD |
| **↩ Restore** | Replaces the current state with that version (creates a new commit) |
| **❌ Revert** | Creates a new commit that undoes the changes introduced by that specific commit |

### Undo Last Change

At the top of the Versions tab, the **↩ Undo last change** button removes the most recent commit from the branch history. This is useful when you made a mistake and want to quickly go back one step.

- The text next to the button shows the message of the last commit, so you know what you are undoing.
- A confirmation dialog appears before the undo is executed.

### Saving a Named Version

Click the **💾 Save Version** sub-tab to create a named snapshot of the current architecture state.

![Versions Tab — Save Version](../images/42-versions-tab-save.png)

1. Enter a **Title** (required) — for example, "Baseline after review round 2".
2. Optionally add a **Description** with more detail about what changed.
3. Click **💾 Save Version**.
4. A success message with the commit ID confirms that the version was saved.

This is equivalent to making a Git commit with a descriptive message. You can later find this version in the History timeline and restore it if needed.

### Refreshing the Timeline

Click the **🔄 Refresh** button in the History card header to reload the timeline. This is useful if another user or process has made changes.

### Variants Browser

Click the **🔀 Variants** sub-tab to see all architecture variant branches. Each variant shows:

![Variants Browser Tab](../images/47-variants-browser-tab.png)

- **Branch name** — The name of the variant (e.g., `feature-voice-services`)
- **Latest commit** — The most recent change on that variant
- **Commit count** — How many commits exist on the variant

Available actions for each variant:

| Button | Action |
|---|---|
| **Switch** | Switch to that variant for editing (opens a new context) |
| **Compare** | Compare the variant with another branch (semantic diff) |
| **Merge** | Merge changes from that variant into the current branch |
| **🗑 Delete** | Delete the variant branch (protected branches `draft`, `accepted`, `main` cannot be deleted) |

To create a new variant, click **+ New Variant** in the card header. This opens a modal where you enter the variant name. The new variant is forked from the current branch.

![Variant Creation Modal](../images/46-variant-creation-modal.png)

### Review Branch Comparison Findings

Choose **Compare** in **Variants**. Select the source on the left and the target
on the right. Leave a commit field empty to compare that branch at its current
HEAD. The comparison shows the full IDs of the two Git commits it used.

Under **All** or **Relations**, a review finding shows when the target reverses
a relationship that supports a valid requirement review in the source commit. The finding
shows both directed relationships and the immutable requirement versions that
were reviewed. Expand **SHA-256 of the reviewed version** to see a version's
content hash. One reversed relationship produces one finding even if multiple
reviewed versions cite it.

Changes to formatting alone appear under **Show DSL Diff** and produce no
review finding.

### Deleting Variants

Non-protected variant branches can be deleted using the **🗑 Delete** button. A confirmation dialog appears before deletion. Protected branches (`draft`, `accepted`, `main`) cannot be deleted — the delete button does not appear for these.

### Copy Back (Read-Only Contexts)

When viewing a variant in **READ-ONLY** mode, a **📤 Copy Back** button appears in the Context Bar. This allows you to selectively transfer elements and relations from the read-only variant back to your editable workspace — useful for cherry-picking ideas from experimental branches.

### Merge Preview

Before any merge operation is executed, a **Merge Preview Modal** is displayed. This modal shows:
- The **source** and **target** branches
- Whether the merge would be a **fast-forward** (no conflicts possible)
- Whether **conflicts** are expected
- A **Proceed** button (if merge is safe) or a message explaining the conflict

This replaces the previous browser `confirm()` dialogs with a more informative Bootstrap modal.

### Cherry-Pick Preview

Similarly, before cherry-picking a commit, a **Cherry-Pick Preview Modal** shows:
- The **commit** being cherry-picked and the **target branch**
- Whether the operation would succeed cleanly
- A **Proceed** button or conflict warning

### Resolving Merge Conflicts

When a merge or cherry-pick cannot be completed automatically (both sides modified the same DSL content), the **Merge Conflict Resolution Modal** opens. It provides:

- **Side-by-side view**: "Ours" (target branch content) and "Theirs" (source branch/commit content)
- **Quick actions**: "Use Ours" and "Use Theirs" buttons to accept one side entirely
- **Manual editing**: A textarea where you compose the final resolved content
- **Resolve & Commit**: Commits the resolved content to the target branch

Cherry-pick conflicts use the same modal with a cherry-pick-specific title.

The cherry-pick preview shows the operation that will be performed.

After resolution, a success toast notification confirms the operation.

### Sync with Shared Repository

Click the **🔄 Sync** sub-tab to manage synchronization between your workspace and the shared team repository:

- **Sync from Shared** — Pulls the latest changes from the shared `draft` branch into your workspace branch. This is equivalent to `git merge` from the shared branch.
- **Publish to Shared** — Pushes your workspace changes to the shared branch. This is equivalent to `git merge` into the shared branch.

The sync state panel shows:
- **Sync status** — `UP_TO_DATE` (in sync), `BEHIND` (shared has newer changes), `AHEAD` (you have unpublished changes), or `DIVERGED` (both have changed)
- **Unpublished commit count** — Number of your commits not yet published to shared
- **Last sync/publish timestamps** — When you last synced or published

### Resolving Diverged State

When the sync status shows **DIVERGED**, a **Resolve…** button appears next to the status badge. Clicking it opens the **Sync Diverged Resolution Modal** with three strategies:

| Strategy | Description |
|---|---|
| **🔀 Merge** | Attempt to merge shared changes into your branch. May fail if conflicts exist. |
| **📤 Keep Mine** | Publish your version to shared, overwriting shared changes. |
| **📥 Take Shared** | Replace your branch with the shared version, discarding your changes. |

### Operation Result Notifications

All Git operations (merge, cherry-pick, publish, sync, branch delete) produce a **toast notification** in the bottom-right corner of the screen:
- **✅ Green** — Operation succeeded, with a summary message
- **❌ Red** — Operation failed, with error details
- **⚠️ Yellow** — Warning (e.g., conflict detected)

The toast automatically disappears after 5 seconds.

### Workspace User Badge

Expand **System status** below the work-area navigation to see the workspace/user badge. Its text
identifies the user; its tooltip names the workspace and current branch. The Git
and context details in the same disclosure identify the selected version and editing scope.

---

<a id="guide-section-20"></a>
## 13. Git Status and Context Bar

Expand **System status** below the work-area navigation to inspect the Git and context details for the current architecture state. These details are shown on demand.

### Git Status Bar

The **Git Status Bar** is inside **System status**. It displays:


| Indicator | Meaning |
|---|---|
| **🔀 Branch name** | The currently active branch (e.g., `draft`) |
| **Commit SHA** | The short ID of the latest commit (e.g., `a3f8c2d`) |
| **Projection: fresh / STALE** | Whether the database relations match the latest Git commit. A green dot means **fresh** (in sync); a red dot means **STALE** (you need to materialize). |
| **Index: fresh / STALE** | Whether the search index matches the latest Git commit |
| **N variants** | How many branches exist |
| **N versions** | Total number of commits on the current branch |
| **Sync: status** | Synchronisation state with the shared repository (synced / behind / ahead / diverged) |

When the projection shows **STALE**, it means the DSL has been changed but not yet materialized into the database. Go to the DSL Editor and click **Materialize** to update the selected workspace projection.

### Context Navigation Bar

The **Context Bar** appears inside expanded **System status** on the analysis/workspace page. This crop shows an editable working version, its branch and save time, plus **New Variant** and **Compare**. Historical or originating contexts can expose additional details and navigation actions.

![Context Bar showing an editable draft, save time, New Variant and Compare](../images/44-context-bar.png)

The Context Bar shows:

- **Mode badge** — Working version (green), read-only (yellow), or temporary (grey)
- **Branch name** and save time or commit ID — Which version you are currently viewing
- **Origin indicator** — If you navigated from another context, shows where you came from

Navigation buttons in the Context Bar:

| Button | Action |
|---|---|
| **← Back** | Go back to the previous context (like browser back, but for architecture versions) |
| **↺ Origin** | Jump directly back to where you started navigating |
| **📤 Copy Back** | Copy elements from a read-only context back to your editable workspace (only shown in READ-ONLY mode) |
| **+ Variant** | Create a new branch from the current context |
| **↔ Compare** | Open a comparison dialog to diff two branches or commits |

---

<a id="guide-section-21"></a>
## 14. Administration

Administration features require the appropriate server-side role. Standard users use their assigned accounts and do not share an administrator password.

> 📖 For a comprehensive guide to all AI providers, per-request provider override, mock mode, diagnostics API, and rate limiting, see **[AI Providers](AI_PROVIDERS.md)**.
> For runtime preference management (LLM settings, DSL config, size limits), see **[Preferences](PREFERENCES.md)**.

### AI Status Indicator (System status)

The badge in the expanded **System status** shows the reported provider readiness:

| Badge | State | Meaning |
|---|---|---|
| 🟢 **AI: [Provider Name]** | Available (green) | AI analysis and justification features are active. The badge shows the active provider (e.g. "Google Gemini"). |
| 🔴 **AI: Unavailable** | Unavailable (red) | No LLM API key is configured. The **Analyze with AI** button is disabled. An inline warning below the button explains which environment variables to set. |
| ⚠️ **AI: Unknown** | Error (yellow) | The status check failed (network error or server starting up). The badge refreshes automatically every 30 seconds. |

If you see a red badge, either:
- Set one of the LLM API keys (`GEMINI_API_KEY`, `OPENAI_API_KEY`, etc.) and restart the application, or
- `LLM_PROVIDER=LOCAL_ONNX` uses local embeddings for supported scoring/search, not generative relation assessment or reformulation. Offline operation also requires provisioned models, disabled downloads and verified network policy; see [AI Providers](AI_PROVIDERS.md).

When AI is unavailable, an **inline warning message** appears below the Analyze button listing the required environment variables.

### User management and administrator tools

Open **Tools → User management** to reach the existing account-management
page. If local account management is disabled, the entry explains that local
account creation must be enabled by the operator or that external accounts are
managed by the configured identity provider. This menu does not enable account
creation or change server authorization.

Other administrator tools appear only when the server reports the corresponding
administrator capabilities. There is no separate administrator password dialog.
If the account/status check fails, the interface stays locked rather than
assuming administrator access.

### LLM Communication Log

When available to your administrator role, the **LLM Communication Log** panel in
the right panel records prompts and responses for analysis operations. Expand it
to view the entries.

### LLM Diagnostics Panel

The **LLM Diagnostics Panel** (admin only, collapsible) shows statistics about LLM usage:

- Provider name and model version
- Total number of API calls
- Error count and error rate
- Average response latency

Click **Refresh** to update the statistics. Click **Test Connection** to send a test request to the LLM provider and confirm it is responding correctly.

![LLM Diagnostics panel](../images/24-llm-diagnostics.png)

### Prompt Template Editor

The **Prompt Templates Editor** (admin only, collapsible) allows you to customise the instructions sent to the LLM without redeploying the application.

1. Open **Prompt Templates** and select the instructions to change, for example **Requirement Reuse Review**.
2. Edit the displayed text and choose **Save**. The change applies across instances using the same database and survives a restart.
3. Choose **Reset to Default** to restore the shipped text for the selected template.

New reformulations capture the current instructions for synthesis and reconciliation.
A saved proposal keeps its captured instructions when you resume it.
See the [provider guide](AI_PROVIDERS.md#prompt-template-editor) for the editable operations and backup scope.

![Prompt Template Editor](../images/25-prompt-template-editor.png)

### Preferences Tab (⚙️)

The **Preferences** tab provides a graphical interface for managing all runtime application settings. This tab is visible only to administrators.

> All preferences are **☁️ system-wide** — they apply globally to all users and workspaces. For details on each setting, including scope and defaults, see **[Preferences](PREFERENCES.md)**.

The Preferences page is organized into three sections:

| Section | Settings | Scope |
|---|---|---|
| **🤖 LLM Configuration** | RPM limit, timeout, rate limit, reason length | ☁️ System-wide |
| **📈 Size Limits** | Max business text, default architecture-node count | ☁️ System-wide |
| **Diagram Configuration** | Architecture diagram selection policy | ☁️ System-wide |

**How to change a preference:**

1. Navigate to the **⚙️ Preferences** tab.
2. Modify the desired setting in the appropriate section.
3. Click **💾 Save** — the change applies to subsequent operations.
4. A success message confirms the save; the change is recorded in the audit trail.

**Reason length:** **Short** requests one sentence per decision, **Standard** one or two, and **Detailed** three to five substantive sentences explaining requirement relevance, assessment criteria and material uncertainty where applicable. Already admitted and resumed analyses retain their selected length. Existing texts remain unchanged; fuller new reasons require a new analysis. See [Analysis reason length](PREFERENCES.md#analysis-reason-length) for the precise instructions and REST API.

**Audit trail:** Expand the **📋 Preferences Change History** section at the bottom to see who changed what and when. Each change is persisted as a Git commit in the separate `taxonomy-preferences` repository.

**Reset:** Click **↩️ Reset to Defaults** to restore all settings to the values from `application.properties`.

---

<a id="guide-section-22"></a>
## 15. Relation Types Reference

The system uses 12 relation types, each corresponding to a specific relationship in the NATO Architecture Framework (NAF) or The Open Group Architecture Framework (TOGAF).

| Relation Type | Plain-Language Meaning | Standard |
|---|---|---|
| **REALIZES** | A capability is made real by a service | NAF NCV-2, TOGAF SBB |
| **SUPPORTS** | A service supports a business process | TOGAF Business Architecture |
| **CONSUMES** | A business process consumes an information product | TOGAF Data Architecture |
| **USES** | A user application uses a core service | NAF NSV-1 |
| **FULFILLS** | A COI service fulfills a capability | NAF NCV-5 |
| **ASSIGNED_TO** | A business role is assigned to a business process | TOGAF Org mapping |
| **DEPENDS_ON** | One service depends on another service to function | Technical dependency |
| **PRODUCES** | A business process produces an information product | Data flow |
| **COMMUNICATES_WITH** | A communications service communicates with a core service | NAF NSOV |
| **CONTAINS** | A system contains a component (structural containment) | C4 model |
| **REQUIRES** | A capability requires an information product to be delivered | TOGAF Data Architecture |
| **RELATED_TO** | A general relationship when no specific type applies | Generic fallback |

---

<a id="guide-section-23"></a>
## 15a. Document Import & Source Provenance

### Import Modes

The Document Import panel offers three modes:

| Mode | Icon | Best For | Uses AI? |
|------|------|----------|----------|
| **Extract Candidates** | 📝 | Quick paragraph extraction | ❌ Rule-based |
| **AI-Assisted Extraction** | 🤖 | Intelligent requirement detection | ✅ LLM |
| **Direct Architecture Mapping** | 🏛️ | Known regulations → architecture | ✅ LLM |

### Importing Documents

You can import requirements directly from PDF or DOCX documents:

1. In the **Analyze** tab, expand the **📄 Document Import** panel
2. Select an import mode using the radio buttons
3. Select a PDF or DOCX file (e.g. an administrative regulation)
4. Optionally set a title and source type
5. Click **📄 Upload & Extract** to process the document

#### Extract Candidates (Default)

Rule-based paragraph splitting. Fast, no API cost.
Best for exploring unfamiliar documents.

#### AI-Assisted Extraction

Uses a specialized LLM prompt to identify actual requirements.
Filters out boilerplate, headers, and non-requirement content.
Best when you want cleaner, fewer, more precise candidates.

#### Direct Architecture Mapping

Sends the regulation directly to the LLM along with the taxonomy.
Returns architecture node matches with confidence and paragraph references.
Best for well-known regulations where you want immediate architecture impact.

### Reviewing Extracted Candidates

After upload, the system shows extracted requirement candidates:

- Review each candidate paragraph
- Use **Select All** / **Deselect All** for batch operations
- Deselect irrelevant content (headers, footers, table of contents)
- Click **🔍 Analyze Selected** to transfer candidates to the analysis workflow

### Source Provenance

Every requirement tracks where it came from.  After importing a document, the
**🔗 Source Provenance** panel shows:

- Source document name and type
- Unique artifact identifier
- Number of candidates selected

For full details, see the [Document Import guide](DOCUMENT_IMPORT.md).

---

<a id="guide-section-24"></a>
## 16. Tips and Best Practices

### Writing Effective Requirements

- **Be specific:** Instead of *"communications"*, write *"integrated communication services for hospital staff enabling real-time data exchange between departments"*.
- **Use your domain vocabulary:** Explain ambiguous terms and retain the original need rather than optimizing wording for a catalogue match.
- **One requirement at a time:** Analyze one requirement per session for cleaner, more focused results.
- **Keep it focused:** Preserve required conditions, exclusions and dependencies; split independent needs without discarding their relationships.

### Interpreting Results

- Inspect the selected scope, assessed/unassessed status and reasons before ranking results.
- Distinguish independent root/product scores from child weights that share a parent budget.
- Do not apply a universal 25 % or 50 % cutoff; a low share can still identify a necessary dependency. Similarity or weight is not proof of necessity.
- Use **Leaf Justification** (📋) to understand *why* a specific node scored highly before including it in your architecture.

### Working with Proposals

- Run proposals soon after analysis while the context is fresh.
- Review the AI rationale before accepting; high confidence does not always mean correct.
- Reject proposals where the rationale does not make architectural sense, even if the confidence score is high.
- Accepted proposals are saved in the selected workspace. Review that workspace context; catalogue Graph queries do not automatically include its accepted proposals.

### Exporting

- Use **CSV** to share scores with colleagues who do not have access to the application.
- Use **JSON** to save a complete snapshot of the analysis result (scores + reasons + requirement text) that can be loaded back later with **📤 Load Scores**.
- Use **Visio** or **ArchiMate** export to integrate results into your enterprise architecture tooling.
- For a new working view, enable **Architecture View** before analysis. Export saved snapshots directly from the project workbench.

---

<a id="guide-section-25"></a>
## 17. Glossary

| Term | Definition |
|---|---|
| **Anchor node** | An element selected as a direct-match candidate and starting point for the Architecture View; not proof that the requirement is satisfied |
| **Architecture DSL** | A text-based domain-specific language (`.taxdsl` format) for describing architecture models as versionable, diff-friendly source files |
| **Architecture gap** | An expected relation (per the compatibility matrix) that is absent from the knowledge base |
| **Architecture pattern** | A predefined chain of relation types through the taxonomy (e.g. Full Stack, App Chain, Role Chain) |
| **Architecture recommendation** | An automated proposal combining confirmed elements, gap analysis, and candidate suggestions for a business requirement |
| **Architecture View** | A filtered subgraph of the taxonomy showing only the elements and relationships relevant to a given requirement |
| **ArchiMate** | An open standard modelling language for enterprise architecture, maintained by The Open Group |
| **C3** | Command, Control and Communications — the NATO functional area covered by this taxonomy |
| **Capability** | A bounded, outcome-oriented ability of an organisation or system (NAF, TOGAF) |
| **COI** | Community of Interest — a group that shares information under a common governance framework |
| **Compatibility matrix** | A rule set defining which relation types are valid between taxonomy root pairs |
| **Confidence score** | A 0–100 % value indicating how strongly the AI believes a proposed relation is correct |
| **Coverage gap** | A node that has requirement coverage but lacks expected architectural neighbours |
| **Enriched failure impact** | Failure impact analysis that includes requirement coverage data and risk scoring |
| **Graph Explorer** | The tool in the Graph tab for upstream, downstream, and failure-impact queries on stored relationships |
| **Hybrid search** | A retrieval strategy combining full-text and semantic search rankings (available via API) |
| **Hypothesis** | A provisional relation generated during LLM analysis, awaiting human review before becoming permanent |
| **Information Product** | A specific, structured output of a business process (TOGAF Data Architecture) |
| **Interactive Mode** | An analysis mode that scores one tree level at a time instead of the whole tree at once |
| **Leaf node** | A taxonomy node with no children; the most specific level of the taxonomy |
| **LLM** | Large Language Model — the AI component used for scoring, justification, and proposal generation |
| **Materialization** | Building the selected workspace read projection from its saved DSL model |
| **Match Legend** | The colour scale on the right panel showing what each shade of green corresponds to in terms of score |
| **NAF** | NATO Architecture Framework — the standard for describing NATO architectures |
| **Pattern detection** | Checking whether predefined architecture patterns are complete or partially present in the relation graph |
| **Projection** | A per-user materialized snapshot of the DSL model; becomes "stale" when HEAD advances beyond the snapshot commit |
| **Proposal** | An AI-generated candidate relation awaiting human review in the Relation Proposals panel |
| **Publish** | Merge your workspace branch into the shared integration branch, making your changes available to the team |
| **Relation** | A confirmed, directed link between two taxonomy nodes stored in the knowledge base |
| **Risk score** | An aggregated metric combining requirement count and relevance for failure-impact analysis |
| **Shared branch** | The canonical team-wide branch (called `draft` by default) that all users synchronize with |
| **Stale results** | Analysis scores that no longer correspond to the current requirement text (shown with a yellow warning) |
| **Sync** | Pull the latest changes from the shared branch into your workspace branch; the opposite of "Publish" |
| **Taxonomy node** | A single element in the C3 Taxonomy Catalogue (capability, service, role, information product, etc.) |
| **TOGAF** | The Open Group Architecture Framework — a widely used enterprise-architecture methodology |
| **Variant** | A named branch in the version-controlled DSL repository, used to explore alternative architecture designs without affecting the shared branch |
| **Workspace** | An isolated editing environment for each user, providing independent context navigation, projection tracking, and branch-level isolation |

---

<a id="guide-section-26"></a>
## 18. Troubleshooting

### The "Analyze with AI" button is disabled or greyed out

**Cause:** No LLM provider is configured or available. Expand **System status** to inspect the AI status badge and reported readiness.

**Action:** Contact your administrator to verify the LLM provider configuration (`GEMINI_API_KEY`, `OPENAI_API_KEY`, or `LLM_PROVIDER=LOCAL_ONNX`).

### Analysis runs but all scores are 0 %

**Cause:** The requirement text may not match any taxonomy nodes, or there may be a problem with the LLM response.

**Action:**
1. Check the **Analysis Log** (right panel, collapsible) for error messages.
2. Check selected scope, assessment status and model/language support. Clarify ambiguity without changing the actual need merely to match catalogue labels.
3. If your administrator role provides access, check the **LLM Communication Log** to see the recorded analysis details.

### Export buttons are not visible

**Cause:** Export buttons only appear after a completed analysis with non-zero scores.

**Action:** Run an analysis first, or use **📤 Load Scores** to import a previously saved JSON analysis file. If scores are present but buttons are still missing, try refreshing the page and re-running the analysis.

### The Visio or ArchiMate export file is empty or has no elements

**Cause:** The **Architecture View** checkbox was not enabled before running the analysis.

**Action:** Re-run the analysis with the **Architecture View** checkbox ticked.

### The taxonomy tree is not loading

**Cause:** The application server may be unavailable, or a network error occurred.

**Action:**
1. Refresh the browser page.
2. Check the browser console (F12) for error messages.
3. Verify the application URL is correct.
4. Contact your administrator if the problem persists.

### Scores from a previous analysis are still showing after I changed my requirement

**Cause:** Scores are not automatically cleared when you edit the requirement text.

**Action:** Click **Analyze with AI** again after editing your requirement to get fresh scores. The stale-results warning (yellow border) reminds you when displayed scores may be out of date.

### I cannot see the admin panels (LLM Diagnostics, Prompt Editor, etc.)

**Cause:** Your account does not have the required administrator capability, or its status could not be confirmed.

**Action:** Open **Tools** and check whether the administrator entry is available. If it is missing, contact your operator; do not use a separate administrator password.

### The Graph Explorer shows a "Failure Impact" result — is that an error?

**No.** The Failure Impact view (⚠️ button) is a deliberate feature, not an error state. It highlights all nodes that would be affected if the selected node failed or was removed. Use it for change-impact analysis and risk assessment. See [Section 8 — Graph Explorer](#8-using-the-graph-explorer) for full details.

![Failure Impact example returning no connected catalogue elements](../images/22-graph-explorer-failure.png)

<a id="guide-section-27"></a>
## Saved reformulation offers and decision questions

The analysis page shows **Next steps**, **Reformulate requirement…** and **Architecture focus lens**. The Architecture View also has a lens link. Partial results offer **Clarify open assessments**; edited text offers **Analyze current wording**. A finished run remains subject to evidence review and explicit acceptance.

Reformulation opens the saved project requirement and preserves an explicitly selected snapshot. For an ad hoc analysis, the action first opens **Add as requirement**; select or create a matching snapshot in that requirement afterward. Saving the text does not attach the ad hoc analysis to the new requirement. Unsaved analysis-page edits are not copied into an existing saved requirement. The lens opens the editor in the selected workspace; enable the existing investigation workflow there. Navigation saves the current analysis draft and stops if saving fails.

Open a saved requirement with an analysis snapshot and create a reformulation offer
for that source version. The original, proposal and questions are separate views;
on narrow screens use their tabs. Wait for the recorded synthesis result. A completed
run supplies a proposal for review and does not approve or activate it.

Answer each relevant question with the offered type, or explicitly defer it. Use
Other only with its explanation. Conditional follow-ups appear when their prerequisite
is satisfied. Questions with similar wording can concern different subjects or scopes.
Keep the original restriction visible when an answer conflicts with it. Save edits
before switching offers; status refresh preserves unsaved text. Regeneration after an
answer affects the relevant sections; protected manual edits remain separately
reviewable candidates. Compare a saved revision with its predecessor.

Use **Review adoption…** to inspect the exact text and unresolved questions. Confirm
the text, acknowledge warnings and provide a rationale to adopt it as a draft.
Closing the preview before sending does not adopt anything. After adoption, run a
new analysis when needed; the previous architecture is retained and marked stale.
A subsequent offer preserves the adopted decisions and their evidence.

Download a selected saved revision or adoption receipt as JSON, Markdown, HTML or
Word. Downloads exclude unsaved typing and retain the historical source, decisions
and architecture. Save a separate project checkpoint when you want portable Git
history. See the [complete workflow](https://github.com/carstenartur/Taxonomy/blob/main/docs/features/requirement-reformulation.md) and
[verification boundaries](https://github.com/carstenartur/Taxonomy/blob/main/docs/testing/requirement-reformulation.md).

### Distributed continuation

When Artemis execution is configured, resumable analysis uses the same durable workers as ordinary analysis. Saved validated answers are reused without another provider request. The original requirement, workspace branch and commit, catalogue generation and provider configuration remain bound to the saved operation; changed inputs require a new analysis. Closing the page does not cancel an admitted operation. Reconnect to its saved operation or choose **Refresh status** to read the current result.

If a worker stops after a question START was committed and before an outcome was accepted, the question is **Outcome uncertain**. Redelivery pauses rather than silently repeating the provider call. Choose **Retry LLM request and continue** to authorize that question again, or **Leave area unassessed and continue** to keep the area unknown. A changed revision requires refreshing before deciding. Cancellation preserves earlier accepted evidence and prevents late answers from restarting the operation. Restoring a backup retains evidence and requires review; it never restores worker leases or automatically resumes provider calls.
