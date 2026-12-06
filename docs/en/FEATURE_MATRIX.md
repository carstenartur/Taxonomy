# Feature Completeness Matrix

This matrix records implemented feature surfaces and the documentation evidence linked for them. It is not a button-by-button functional acceptance report. A ✅ records the indicated surface or explanation; current behavioral acceptance requires the linked test owner and a result for the relevant revision.

> See [Definition of Done](DEVELOPER_GUIDE.md#definition-of-done--user-facing-features)
> for the product rules.
>
> Architecture-export status is defined by the support boundary documented below.
> File generation and broad third-party interoperability are tracked separately.

## Connected workflows and their limits

The following distinguishes delivered behavior from quality claims and unfinished
integration. It does not turn technical tests or an older screenshot into a fresh
acceptance of the current application.

| Area | Delivered behavior / current state | Boundary |
|---|---|---|
| Reusable architecture fragments | Four Git-versioned C3 patterns expose source spans and catalogue candidates. Each suggested match offers an editable ArchiMate 3.1 reference view. [Patterns and recipient tests](../testing/fragment-reuse/README.md) | The relationships in each reference view need their own project evidence. |
| Architecture-guided requirement clarification | Saved proposals, typed questions, human decisions, adoption review, inherited decisions and historical exports | Explicit adoption is separate from approval and reanalysis; live-model semantic quality is not established by playback tests. |
| Selectable analysis and continuation | Selected roots, FULL/TAXONOMIES_ONLY modes, retained work plans and reuse of validated answers | Scope and errors remain visible; a completed plan is not proof of universal coverage. |
| Source process in the requirement | The v7 source register identifies supported handoffs, participants, objects and conditions at their original text positions. HTML and Word can show these even for an empty model. [Worked case](../testing/cross-sector-acceptance/source-process/README.md) | A claim of realization in C3 needs separate evidence. Ambiguous or nested conditions remain open for review. |
| Project matrices and job centre | Both requirement matrices include unmapped requirements. After a memory pause, an operator can explicitly retry or skip a provider call with uncertain outcome in the journal. [Portfolio guide](PROJECT_REQUIREMENT_PORTFOLIO.md) | A missing mapping leaves the assessment open. Resumption uses the reviewed journal revision. |
| Administrative references | Select a fixed edition or supported FIM Portal JSON for analysis and inspect its saved source references in the report. [Administration integration](VERWALTUNGSINTEGRATION.md) | Imports require a writable private workspace. A source match still needs separate implementation evidence. |
| Sparx exchange and ADMBw | Export a selected view as XMI, optionally import QEA or produce reviewed native copies, and assess selected C1–S1/R7 delivery rules at a checkpoint. [Sparx guide](../features/sparx-integration.md) · [Delivery profile](../features/admbw-conformance-de.md) | The recipient still needs to verify the agreed EA version, MDG and delivery catalogue. |
| Semantic editing and Git checkpoints | Durable operations with rationale/inverse data and separate stable Git versions | Editor undo/redo and branch-head undo are different operations. |
| Local ONNX | Embedding search/scoring | Not a generative relationship or reformulation model; DE/EN interface support is not equal retrieval quality. |
| Planning profiles | Versioned planned go-live and standard/directive references | A date is not operational availability; a reference is not proof of compliance. |
| Portable backup and external contribution | Supporting capture/archive adapters and bounded stand-bundle work | Production capture, complete history/restore and reviewed reintegration are not a completed end-user workflow. |

See the [clarification workflow](PROJECT_REQUIREMENT_PORTFOLIO.md#requirement-clarification-workflow),
[scope/progress guide](PROJECT_REQUIREMENT_PORTFOLIO.md#analysis-scope-and-progress) and
[editor guide](ARCHITECTURE_EDITOR.md).

A missing screenshot reference means that this matrix does not provide that part
of its completion evidence. It must not silently count as a checked screenshot.
The [view and control inventory](../testing/ui-view-control-inventory.md) maps current templates and control groups to explanations, test owners, captures and remaining gaps. Source inspection and historical screenshots do not prove that every control works.

## End-User Features (GUI-first)

| Feature | GUI | REST | User Guide | Screenshot | Help/Tooltip | DE/EN i18n | Status |
|---|:---:|:---:|:---:|:---:|:---:|:---:|---|
| Architecture editor | ✅ | ✅ | ✅ [Editor guide](ARCHITECTURE_EDITOR.md) | [Editor](../images/architecture-editor-current-en.png) | See guide | ✅ | Implemented; capture shows one example workspace |
| Optional database setup assistant | ✅ | ✅ | ✅ [Database setup](DATABASE_SETUP.md) | [Connection step](../images/database-setup-current-en.png) | ✅ | ✅ | Implemented; configuration preparation does not switch or migrate the running database |
| Requirement analysis | ✅ | ✅ | ✅ §4 | #15–17 | ✅ | ✅ | Implemented |
| Scored tree exploration | ✅ | ✅ | ✅ §5 | #15, 35 | ✅ | ✅ | Implemented |
| View modes (6 modes) | ✅ | ✅ | ✅ §5 | #5–9, 39, 69 | ✅ | ✅ | Implemented |
| Architecture view | ✅ | ✅ | ✅ §7 | — | ✅ | ✅ | ⚠️ Implemented; #20/38 are retired seeded illustrations, not current evidence |
| Relation proposals (accept/reject) | ✅ | ✅ | ✅ §9 | #12, 13, 36 | ✅ | ✅ | Implemented |
| Snapshot-bound browser/SVG/vector PDF views | ✅ | ✅ | ✅ export boundary | [Workbench](../images/architecture-workbench-current-en.png) | ✅ | ✅ | ✅ Supported human-readable views of the selected persisted snapshot |
| Mermaid/JSON architecture projections | ✅ | ✅ | ✅ export boundary | #23, 33 | ✅ | ✅ | ⚠️ Special-purpose projections. Check the source and provenance of the particular download. |
| ArchiMate 3.1 export subset | ✅ | ✅ | ✅ export boundary | #23, 33 | ✅ | ✅ | ⚠️ Workbench profile v4 includes a loss manifest. Archi 5.11.0 retained the elements and directed relationships in the [four-element v4 fixture](../testing/fragment-reuse/README.md#archi). |
| Visio 2012 VSDX export subset | ✅ | ✅ | ✅ export boundary | #23, 33 | ✅ | ✅ | ⚠️ Experimental bounded subset; typed identities, authorized metadata and versioned loss manifests are implemented; Microsoft Visio desktop certification remains pending |
| Full-text search | ✅ | ✅ | ✅ §11 | #29 | ✅ | ✅ | Implemented |
| Semantic/Hybrid search | ✅ | ✅ | ✅ §11 | #30, 31 | ✅ | ✅ | Implemented |
| Graph exploration (upstream/downstream) | ✅ | ✅ | ✅ §8 | [Graph entry, DE](../images/graph-entry-current-de.png) | ✅ | ✅ | Implemented |
| Failure impact analysis | ✅ | ✅ | ✅ §8 | #22 | ✅ | ✅ | Implemented |
| Requirement coverage | ✅ | ✅ | ✅ §11c | #26, 27 | ✅ | ✅ | Implemented; deterministic mock coverage-dashboard captures |
| Gap analysis | ✅ | ✅ | ✅ §11d | — | ✅ | ✅ | ⚠️ Implemented; #26/27 show coverage, not gap analysis |
| Pattern detection | ✅ | ✅ | ✅ §11f | — | ✅ | ✅ | ⚠️ Implemented; screenshot not linked |
| Recommendations (Copilot) | ✅ | ✅ | ✅ §11e | — | ✅ | ✅ | ⚠️ Implemented; screenshot not linked |
| Reports (MD/HTML/DOCX) | ✅ | ✅ | ✅ §10a | #23 | ✅ | ✅ | Implemented |
| Workspace management | ✅ | ✅ | ✅ §13 | #43–45 | ✅ | ✅ | Implemented |
| Branch compare | ✅ | ✅ | ✅ §12 | — | ✅ | ✅ | ⚠️ Implemented; current screenshot missing |
| Context transfer (copy back) | ✅ | ✅ | ✅ §12 | — | ✅ | ✅ | ⚠️ Implemented; current screenshot missing |
| Variant creation | ✅ | ✅ | ✅ §12 | #46, 47 | ✅ | ✅ | Implemented |
| Merge (with conflict resolution) | ✅ | ✅ | ✅ §12 | — | ✅ | ✅ | ⚠️ Implemented; current screenshot missing |
| Cherry-pick (with conflict resolution) | ✅ | ✅ | ✅ §12 | — | ✅ | ✅ | ⚠️ Implemented; current screenshot missing |
| Branch delete | ✅ | ✅ | ✅ §12 | — | ✅ | ✅ | ⚠️ Implemented; current screenshot missing |
| DSL editor (syntax highlighting, autocompletion) | ✅ | ✅ | ✅ §11g | #34, 40 | ✅ | ✅ | Implemented |
| Version history (commits) | ✅ | ✅ | ✅ §12 | #41, 66 | ✅ | ✅ | Implemented |
| Sync from shared / Publish | ✅ | ✅ | ✅ §12 | — | ✅ | ✅ | ⚠️ Implemented; current screenshot missing |
| Leaf justification | ✅ | ✅ | ✅ §6 | #18 | ✅ | ✅ | Implemented |
| Document import (PDF/DOCX) | ✅ | ✅ | ✅ DOCUMENT_IMPORT | — | ✅ | ✅ | ⚠️ Implemented; screenshot evidence not linked here |
| Source provenance tracking | ✅ | ✅ | ✅ DOCUMENT_IMPORT | — | ✅ | ✅ | ⚠️ Implemented; screenshot evidence not linked here |
| AI-assisted requirement extraction | ✅ | ✅ | ✅ DOCUMENT_IMPORT | — | ✅ | ✅ | ⚠️ Implemented; screenshot evidence not linked here |
| Regulation-to-architecture mapping | ✅ | ✅ | ✅ DOCUMENT_IMPORT | — | ✅ | ✅ | ⚠️ Implemented; screenshot evidence not linked here |

## Architecture export support boundary

This boundary is deliberately narrower than the set of file extensions that the
application can generate.

### Export authority

The read-only Architecture Workbench serializes the explicitly selected persisted
architecture snapshot. The snapshot is authorized for the requested project,
workspace, branch, and commit before serialization. Downloading an existing
snapshot does not invoke the LLM, select a newer result, or rebuild the graph from
current preferences.

The browser view and snapshot-bound download paths therefore describe one reviewed
result. Export formats may still omit or transform semantics.

### Evidence by format

| Output | Current support boundary | Evidence already present | Evidence not claimed |
|---|---|---|---|
| Browser view, SVG, and vector PDF | Supported human-readable views of the selected persisted snapshot | One neutral server-side diagram scene and snapshot-bound rendering | General model interchange or editability in an external architecture tool |
| Mermaid and JSON architecture projections | Special-purpose text and data projections | Each endpoint and its input determine the source. | Check each route individually: do not infer snapshot equivalence without endpoint evidence. |
| **ArchiMate 3.1** | **Experimental bounded ArchiMate 3.1 subset** | Workbench profile v4, offline 3.1 XSD validation, snapshot ZIP and loss manifest. Archi 5.11.0 opened and re-exported v3 examples and two v4 files, the four-element fixture and the one-element MED-004 snapshot export. | **Independent-tool interoperability is not certified**. Reviewed Archi returns require the original export. The [recipient dossier](../testing/fragment-reuse/README.md#archi) also covers the four editable reference views, including geometry and language changes. [Profile and evidence](../dev/ARCHIMATE_EXCHANGE_PROFILE.md#consumer-evidence-and-remaining-acceptance) |
| **Visio 2012 VSDX** | **Experimental bounded Visio 2012 subset** | Deterministic OPC/VSDX package structure, relationship and content-type checks, masterless connector geometry, XMLBeans validation, and Apache POI technical-reader loading/rendering; the workbench download is bound to the selected snapshot | **Microsoft Visio desktop certification pending**: open, edit, save, and reopen behavior in a documented Microsoft Visio desktop version has not been certified; the versioned handoff/loss manifest and stable typed Shape Data are included |

### Required product wording

Use these descriptions consistently:

- **Experimental bounded ArchiMate 3.1 subset — mapping profile and loss manifest included; independent-tool acceptance pending.**
- **Experimental bounded Visio 2012 subset — Microsoft Visio desktop certification pending.**
- **Snapshot-bound export — downloading does not invoke the LLM.**

The historical implementation records are #964, #965, #966 and #967.
For a new delivery, use the evidence for the specific profile and recipient tool.
[Recorded interoperability checks](../qa/standards-interoperability.md)

## Admin/Automation Features (API-first — no GUI required)

| Feature | REST | API Docs | Status |
|---|:---:|:---:|---|
| User management (CRUD) | ✅ | ✅ | Implemented |
| LLM diagnostics | ✅ | ✅ | Implemented |
| Embedding status | ✅ | ✅ | Implemented |
| Startup status | ✅ | ✅ | Implemented |
| Workspace eviction (admin) | ✅ | ✅ | Implemented |

## Legend

| Symbol | Meaning |
|---|---|
| ✅ | Surface or explanation is present in this column; not a claim that every control or state was tested |
| ⚠️ | Partially done — needs verification or completion |
| 🔴 | Significant gap — GUI may exist but docs/help/screenshot missing, or REST-only |
| ❓ | Unknown — needs audit |

## Screenshot Index

The refreshed guide images are bound to their exact source, dimensions and hashes in the [Maven capture manifest](../images/documentation-screenshots.json), with visual findings in the [7 November review](../qa/2026-11-07-documentation-screenshots.md). They use several existing test owners and deterministic mock or authored example data. Captures #20, #37 and #38 relied on unsupported catalogue-relation seeding and are retired; they do not prove that catalogue Graph queries include accepted workspace proposals. Capture #32 is also retired: its graph-semantic search fixture did not establish a supported workspace relation projection and can return `409 NOT_BUILT`. Retired presentation fixtures #48–65 and #67–68 remain historical illustrations. See the [capture instructions and provenance](../../.github/copilot-ref-screenshots.md) and [view inventory](../testing/ui-view-control-inventory.md).

Reference format: `#NN` = `docs/images/NN-*.png`. User Guide section references: `§N` = USER_GUIDE.md section N.
