# Hierarchical Decision Rationale Report

The **Hierarchical Decision Rationale Report** documents how a requirement was routed through the taxonomy hierarchy and why the analysis ended at one or more concrete leaf nodes. It is a separate evidence artifact from the architecture report: the architecture report explains the resulting architecture view, while this report explains the hierarchy decisions that produced the classified leaf candidates.

## What the report contains

The report is available as DOCX, standalone HTML, and structured JSON. The selected content determines which sections appear. A full report contains:

- a title page with the requirement and document status, plus provenance covering the Taxonomy application version, build commit, taxonomy catalogue version, catalogue file SHA-256, loaded-data SHA-256, analysis-snapshot SHA-256, repository/workspace/branch/commit context, AI provider, generation timestamp, and generating account;
- an executive summary naming the highest-rated actual leaf node and showing the complete root-to-leaf decision path with a short reason for every step;
- one chapter for every actual parent node that has at least one directly scored child above 0%;
- a deterministic diagram in every chapter showing the parent and all direct children, including absolute relevance and path disposition; in Word, bars on a common scale illustrate relevance;
- a comparison table containing local share of the parent score, rank, leading-sibling marker, original AI reasons where available, and clearly marked deterministic fallback text otherwise;
- a ranked list of positively scored actual leaf nodes, warnings, completeness information, and evidence metadata;
- a footer on every page with generation time, generating account, Taxonomy version, taxonomy data version, and `Page X of Y` fields.

### Reading and navigating the Word report

The export dialog starts with **Standard**, short contents and **Automatic (landscape)**. Content depth and tree layout are independent: **Full** can also contain graphical trees. **Table** remains an explicit choice.

The opening comparison table covers every selected taxonomy with its recorded area relevance, assessment status, complete representative code path and short excerpts from its stored reasons. Linked destinations retain full names and original text. Areas scored 0%, unassessed areas and tied leading results remain identifiable. A summary of child entries does not substitute for a missing area assessment.

The following tree figures show hierarchy and effective relevance through numbers and bars. Long names wrap. Large trees continue completely across pages with parent context. The node key beside each figure, including in Compact reports, leads to the corresponding complete original reason, which links back to the taxonomy's tree. Equal text with the same source can share a reason block; each corresponding node code keeps its own link.

Individual decisions and reasons precede extensive architecture and provenance material. A brief source reference and notice of incomplete results remain visible at the front. Export uses saved results and does not call a model to create new reasons. The [user guide](USER_GUIDE.md#configurable-decision-report) explains section selection.

**Compact** includes the overview and trees together with their complete original reasons. Short card excerpts link to these texts even when decision chapters and detailed evidence are not selected. Brief source and status details remain before the trees.

<a id="source-process-review"></a>
## Check a handoff in the original text and in the model

When a saved evidence register from version 7 contains supported wording, **Business process in the original requirement** in the Word or HTML report shows who hands which object to whom. The sender, verb, object and recipient each refer to a passage in the saved text version. An immediately following “Otherwise” can point back to its condition. The JSON field `requirementEvidence.sourceProcessReview` records source references and UTF-16 offsets. Earlier frozen register versions retain their original contents.

First check the wording, condition and recipient. Then inspect the model elements and directed relationships that support the same duty in the architecture result. In the [sealed-sample case](../testing/cross-sector-acceptance/source-process/README.md), the text supported all three handoffs. Its partial snapshot contained zero C3 elements and zero verified model relationships. Ambiguous conditions and missing implementation evidence remain open for review.

## Document language

**Document language** offers **Follow analysis**, **Follow interface**, **German** and **English**. Without an explicit override, reports use the recorded analysis language; older results without that metadata use the request/interface locale. An explicit `language=de` or `language=en` takes precedence.

The selection localizes generated headings and labels. Saved AI explanations retain their original wording; export performs no translation or new scoring. The separate **AI response language** controls new analyses. `analysisLanguage` records provenance and stays absent for historical results with unknown language.

## Score semantics

The values are **relevance and allocation scores**, not statistical probabilities.

- Taxonomy root areas are scored independently on a 0–100 scale. Their values do not need to sum to 100.
- Below a parent node, the absolute child score is the relevance value carried to that child.
- The local share is calculated as `child score / parent score × 100` and explains the decision within the sibling group.
- A recorded `0` belongs to the assessment result. For products it can reflect the suitability threshold. Check the score kind, recorded reason and any warnings about the parent assessment.
- A missing score means that the node was not evaluated. Missing is never rendered as 0%.

## Completeness and status

A report is final only when all root areas were evaluated and every positive inner node has a score for each of its direct children. A positive parent whose children are missing, or whose analysis ended before reaching a real leaf, produces a clearly marked draft report. Positive parents whose evaluated children all scored zero are unresolved unless the analysis carries a validated structured `productCoverageGap`: in that case, the absence of a suitable concrete product is a completed finding and the report becomes `FINAL_WITH_WARNINGS` rather than an incomplete draft.

Possible statuses are:

- `FINAL`
- `FINAL_WITH_WARNINGS`
- `DRAFT_INCOMPLETE`
- `NO_RESULT`

## Traceability and reproducibility

Report generation does not ask an AI to reinterpret or change the completed analysis. The report reuses the original reasons returned during scoring, preserves all scores and hierarchy links, and identifies deterministic fallback descriptions as such. When a report is generated from an immutable project-analysis snapshot, the complete
taxonomy hierarchy serialized inside that snapshot is used. Current catalogue rows are
never combined silently with historical scores. Three independent SHA-256 fingerprints
are recorded:

1. the configured catalogue resource for ad-hoc reports, or an explicit note that the
   historical source file was not persisted separately in the snapshot;
2. the current or frozen taxonomy hierarchy actually used by the report;
3. the concrete analysis snapshot used to build the report.

The taxonomy fingerprint and prompt fingerprint recorded in the snapshot are shown as
separate evidence. A mismatch between the frozen hierarchy and the recorded taxonomy
fingerprint produces an explicit review warning.

The analysis fingerprint covers the requirement, provider, status, sorted scores, sorted reasons, discrepancies, and validated product coverage gaps. The same taxonomy and analysis snapshot therefore yield the same decision content; only generation metadata such as timestamp and account changes.

## Extension architecture

The feature is integrated as the report family `decision-rationale` through the existing
Spring-free `ReportRendererExtension` SPI. The report-renderer registry now addresses
renderers by the pair `(reportTypeId, formatId)`, so the existing architecture formats
remain `architecture/markdown`, `architecture/html`, `architecture/docx`, and
`architecture/json`, while this family registers:

- `decision-rationale/docx`
- `decision-rationale/html`
- `decision-rationale/json`

The registered extension IDs exposed by `/api/extensions` are
`decision-rationale:docx`, `decision-rationale:html`, and
`decision-rationale:json`. The controller contains no format-specific rendering logic;
it creates the trusted report model and delegates to the registry. A future format can
therefore be added as one additional renderer extension without changing the controller.

This is a classpath extension point, consistent with Taxonomy's existing extension
architecture. Taxonomy does not currently hot-load arbitrary external JARs at runtime.

## REST API

```http
GET  /api/decision-report/formats
POST /api/decision-report/docx
POST /api/decision-report/html
POST /api/decision-report/json
Content-Type: application/json
```

Example request:

```json
{
  "businessText": "Provide a secure integrated communication capability for operational teams.",
  "scores": {
    "CO": 90,
    "CO-1000": 70,
    "CO-1010": 55
  },
  "reasons": {
    "CO": "The requirement directly concerns communication services.",
    "CO-1000": "This category best captures the required service family.",
    "CO-1010": "This concrete service is the closest match to the stated need."
  },
  "provider": "GEMINI",
  "analysisStatus": "SUCCESS",
  "discrepancies": [],
  "productCoverageGaps": [],
  "language": "en"
}
```

The server derives the generating account and authoritative repository/workspace/branch/commit context from the authenticated request. Client-supplied identity or footer metadata is not accepted.

The response also contains these verification headers:

- `X-Taxonomy-Data-SHA256`
- `X-Taxonomy-Analysis-SHA256`


### Preferred path for fully processed requirements

For requirements managed in the project portfolio, generate the report directly from the
immutable analysis snapshot:

```http
GET /api/projects/{projectId}/snapshots/{snapshotId}/decision-report/formats
GET /api/projects/{projectId}/snapshots/{snapshotId}/decision-report/docx?language=en
GET /api/projects/{projectId}/snapshots/{snapshotId}/decision-report/html?language=en
GET /api/projects/{projectId}/snapshots/{snapshotId}/decision-report/json?language=en
```

This is preferred over the ad-hoc endpoint. The server loads the tenant-scoped stored
requirement text and version, original provider and model, scores, reasons, taxonomy and
prompt fingerprints, analysis author and timestamp, repository/workspace/branch/commit
provenance, and the complete hierarchy frozen in the analysis payload. A browser cannot
override this evidence. Snapshots that predate frozen hierarchy evidence are rejected with
a conflict instead of being rendered as if they were reproducible.

The requirement detail page exposes direct DOCX, HTML, and JSON download actions for the
selected snapshot. It uses the central `TaxonomyPortfolioApi` client instead of constructing
a separate project API path in the page module.

## User interface

After an analysis, the Export area offers:

- **Decision Report (.docx)**
- **Decision Report (.html)**
- **Decision Report (.json)**

For an ad-hoc export, the browser submits the score and reason maps held by the current analysis-session state. The report therefore states explicitly that it is not bound to an immutable project-analysis snapshot. Export remains available for imported saved analyses; missing provider or status metadata is then shown explicitly rather than invented.

## Operational configuration

```properties
taxonomy.catalogue.resource=classpath:data/C3_Taxonomy_Catalogue_25AUG2025.xlsx
taxonomy.report.time-zone=Europe/Berlin
git.commit.id=${GIT_COMMIT:${GITHUB_SHA:unknown}}
```

For released builds, `BuildProperties` supplies the application version and `GitProperties` or `git.commit.id` supplies the build commit. Unknown metadata is displayed as `unknown`; it is never silently replaced with a misleading value.

## Frozen snapshot Word reports

The architecture workbench offers **Architecture Word** and **Decision Word** for the selected saved analysis:

- `GET /api/projects/{projectId}/snapshots/{snapshotId}/architecture-report/docx?language=en`
- `GET /api/projects/{projectId}/snapshots/{snapshotId}/decision-report/docx?language=en`

Both use the saved requirement version, decision evidence and persisted architecture graph. They do not recalculate the graph using current catalogue selections, preferences or proposals. Both contain the architecture overview, bounded detail figures, complete element/relation inventories, recommendation, recorded gaps and provenance. Decision Word also includes every parent/alternative in a linked tree overview and the complete decision chapters; the report distinguishes a missing assessment from a stored zero.

`X-Taxonomy-Snapshot-Id` and `X-Taxonomy-Graph-SHA256` identify the common source. The same values are embedded as `taxonomy.snapshot.id` and `taxonomy.graph.sha256` custom properties. The graph digest includes all frozen node/relation semantics and container metadata; it excludes mutable display titles and is distinct from the exchange formats’ semantic-only digest.

Word headings, ready-to-read linked contents, repeating table headers, numbered captions and image descriptions are native OOXML structures. The export materializes the requested contents depth and internal chapter links without an empty TOC field or automatic field refresh on opening; it does not guess page numbers. Details cover every graph node and relation, with at most 12 nodes and 18 relations per panel, and a minimum 8pt node-label reading scale. The document policy rejects more than 500 nodes, 1,000 relations or 250 detail panels with HTTP 409; it never silently truncates a graph. Unsupported or conflicting frozen evidence also returns 409.

Use `language=de` for generated German labels. Saved evidence and administrator-authored template text remain unchanged. The decision DOCX continues through the current versioned DOTX body-marker/decorator path; existing custom styles, headers, footers, logos and template identity are preserved. `/api/report/docx` remains the typed, structured **ad-hoc/live** report endpoint and does not assert frozen snapshot provenance.

The scenario acceptance pipeline checks source parity and semantic completeness, and renders both Word artifacts with LibreOffice/Poppler. This is not Microsoft Word product certification.

The complete scenario fixture retains render QA ceilings of 74 decision pages and 12 standalone architecture pages. The checks also enforce semantic coverage, reading scale, empty-page and orphan-heading rules. Compact edge IDs may be omitted where they would cover nodes; native relation keys and inventories preserve every edge ID, source, target and type.

## Visio drawings as a PDF

Choose **Visio PDF (.pdf)** in the decision-report dialog to export the selected decision trees and any saved snapshot architecture as fixed drawing pages. **Visio (.vsdx)** provides the same drawings with editable shapes and connectors. Both formats use the selected report language and captured data.

With **Explore on screen**, each page is sized for its drawing. **Print as a wall chart** uses one paper size for all pages, from A4 to A0 landscape (A1 by default). Both layouts start without a report appendix. Select **Include report appendix** to add supporting pages. For paper selection and print preview, see the [user guide](USER_GUIDE.md#configurable-decision-report).

To enable the PDF format, install LibreOffice Draw and the Poppler commands `pdfunite` and `pdfinfo` on the application host. Make `soffice`, `pdfunite` and `pdfinfo` available on the service account's PATH. Set `taxonomy.reporting.visio-pdf.enabled=true` and restart. The default is off. Each application instance renders one request at a time, in a private temporary profile. A busy converter returns HTTP 503 and the download can be retried. The render processes share a 90-second deadline. The converter supports the full native export of 32 diagram pages plus 128 evidence pages and up to 32 MiB of source XML. Conversion limits are 32 MiB for the input ZIP, 64 MiB after expansion and 512 MiB across the temporary single-page packages. The PDF output limit is 64 MiB.

A local Taxonomy VSDX export can also be converted on a workstation with a Java 25 JDK, LibreOffice Draw and Poppler. From the repository root run the following command with a new output filename.

```sh
java taxonomy-reporting/src/main/java/com/taxonomy/reporting/render/decision/VisioDrawingPdf.java decision.vsdx decision.pdf
```

## Visible context in diagram exports

Snapshot SVG and PDF exports display the recorded analysis status, unfinished-work warnings and source identity alongside the graph. Canonical architecture exports display repository, workspace and branch context plus the checkpoint, or an explicit uncheckpointed revision. Keep this context visible when reusing the drawing. A partial analysis does not become complete by exporting it.

Generated labels and recognized system diagnostics use the requested report language. Stored requirement text, original explanations and unknown diagnostic text retain their recorded wording. Built-in Word template cleanup applies to the bootstrap template; user-authored template content remains under its own versioned contract.


## Download the design evidence table

Choose CSV or Excel (XLSX) in the export dialog for the current report selection. The stable English column names are shared across languages. `row_kind` identifies duties, outcomes, selected steps, additional verified handoffs, external handoffs and open decisions or questions. `sequence` starts at 1 on the selected path. `witness_indices_zero_based` and `passage_index_zero_based` refer to the JSON report for the same selection. UTF-16 source positions use an exclusive end.

`source_sha256` identifies the source revision and `report_roots` lists the selected roots. Legacy snapshots can retain open duties without confirmed handoffs. Conditions and opposing decisions remain separate from duty status. Model evidence supports design review. Project acceptance is recorded separately.

CSV uses UTF-8, commas and quoted text fields. Formula-like values receive a protective leading apostrophe. `csv_escaped_columns` names the protected fields so their exact values can be recovered. Excel writes strings as text cells. Very long fields span consecutive parts of the same `logical_row`.
