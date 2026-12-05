# Information Product catalogue overlay

> **Interpretation update (23 September 2026):** This page records the existing overlay and scoring implementation, not semantic approval of its inferred parent assignments. See the [IP rationale](../en/taxonomies/IP.md) ([Deutsch](../de/taxonomies/IP.md)) and [shared scoring contract](../en/TAXONOMY_SCORING.md). Title-only navigation proposals are not a completed semantic hierarchy; independent suitability and parent weighting do not establish conditional probabilities or product necessity.

## Decision

The checked-in C3 Excel workbook remains the baseline catalogue. Taxonomy applies
`taxonomy-knowledge/src/main/resources/data/nato-taxonomy.json` as a versioned, fail-closed overlay before
catalogue persistence or reconciliation.

The overlay does **not** copy titles, descriptions, UUIDs or source references. It contains only
reviewable corrections and analysis metadata:

- the primary parent of a node;
- whether the node is a concrete `PRODUCT` or a `PRODUCT_FAMILY`;
- optional secondary classifications;
- confidence, review status and a written justification;
- the expected source title and state, which detect baseline drift.

The effective catalogue fingerprint combines the SHA-256 digest of the Excel bytes, the overlay
bytes and the overlay mapping version.

## Why the overlay exists

The source workbook contains an approved Information Product hierarchy plus 866 draft entries.
Before this overlay, 853 concrete products had no parent and were attached to the virtual `IP` root;
13 additional draft product-family entries contained missing parents, a self-reference or invalid
level values. That produced an 863-candidate sibling group and an unbounded LLM request.

The checked-in overlay:

- classifies all 853 concrete draft products;
- repairs all 13 draft product families;
- reduces direct `IP` children to the single source root `IP-1000`;
- derives effective levels from the repaired parent graph instead of trusting inconsistent level
  cells;
- keeps ambiguous classifications visible with `reviewRequired=true` and secondary alternatives.

Of the 853 concrete-product mappings, 504 are currently accepted by the deterministic mapping
rules and 349 remain explicitly provisional for domain-expert review. Provisional mappings are
active primary parents so the hierarchy is usable, but their review metadata is exposed through the
API and must not be confused with an externally approved catalogue decision.
The actual domain review and its required version-bound decisions are tracked in
[EXT-09](../internal/TODO-EXTERNAL-INPUT.md#ext-09). The optional review-queue
implementation remains independently assignable in
[#920](https://github.com/carstenartur/Taxonomy/issues/920).

## Schema contract

The current schema is version 2 and uses `mode: OVERLAY`.

```json
{
  "schemaVersion": 2,
  "mode": "OVERLAY",
  "baseCatalogue": "C3_Taxonomy_Catalogue_25AUG2025.xlsx",
  "mappingVersion": "information-products-2026-08-28-v1",
  "validation": {
    "requireExplicitPatchForRoot": "IP",
    "requireExplicitPatchForState": "draft"
  },
  "nodePatches": [
    {
      "code": "IP-1659",
      "expectedTitle": "AEW Logistics Situation Reports",
      "expectedState": "draft",
      "parentCode": "IP-2139",
      "analysisRole": "PRODUCT",
      "secondaryClassificationCodes": ["IP-2175"],
      "confidence": 0.89,
      "reviewRequired": false,
      "justification": "..."
    }
  ]
}
```

Unknown nodes or parents, duplicate patches, cross-root relationships, self-references, cycles,
unpatched nodes covered by strict validation and source-title/state drift stop startup. The loader
never silently moves such nodes to a virtual root.

## Persisted databases

When catalogue rows already exist and `TAXONOMY_INIT_RELOAD_EXISTING=false`, startup loads those
rows, reapplies the overlay idempotently, updates changed parent/level values and preserves existing
relations. `TAXONOMY_INIT_RELOAD_EXISTING=true` remains the explicit destructive path for replacing
the complete Excel baseline.

## Analysis semantics

Category children retain hierarchical budget scoring: their integer percentages are normalized to
the parent score.

Concrete products use a different contract:

1. products are sorted by code;
2. they are sent in deterministic batches of at most ten (`TAXONOMY_ANALYSIS_PRODUCT_BATCH_SIZE`, default 10);
3. every product receives an independent 0–100 suitability score;
4. values are never normalized or forced to sum to a parent budget;
5. values below `TAXONOMY_ANALYSIS_PRODUCT_MIN_SCORE` become explicit zeroes;
6. when a relevant product family has no product above that threshold, the analysis returns a
   structured `productCoverageGaps` entry.

A failed or incomplete concrete-product batch makes the overall analysis `PARTIAL` and
adds an explicit warning. Its zero placeholders are not treated as evidence of an actual
catalogue gap, so no confirmed `productCoverageGaps` entry is emitted for that batch.
A failure in a separate category call still makes the overall result `PARTIAL`, but it
does not discard completed product evidence or suppress a product gap established by a
successfully completed concrete-product batch. Ad-hoc and immutable-snapshot decision reports
carry the validated structured gap, include it in the analysis fingerprint, and classify the
otherwise complete document as `FINAL_WITH_WARNINGS` rather than `DRAFT_INCOMPLETE`.

A parent may contain both category and product children. Categories are evaluated with the parent
budget, while direct product children are evaluated independently. This preserves a genuine source
hierarchy without inventing artificial groups solely to satisfy prompt-size limits.

## Review workflow

`TaxonomyNodeDto` exposes `analysisRole`, secondary classification codes, confidence,
`classificationReviewRequired` and the mapping justification. Low-confidence mappings therefore
remain usable as provisional primary parents while still being identifiable for expert review.

Technical administrators can read the provisional queue at
`GET /api/admin/catalogue/provisional-information-products`. The optional `q` filter matches a code
or title. The response identifies the applied catalogue generation and overlay version, and shows
the original parent reference from the retained workbook alongside the overlay parent. A workbook
status of `NOT_RETAINED` identifies older generations without recorded source parents. Technical administrators can accept, change or reject a provisional mapping in the administration tab.
Every decision takes the exact current catalogue revision, mapping version, overlay fingerprint and previous review commit.
The isolated review repository retains the original mapping, replacement, reviewer, timestamp and rationale.
History remains addressable by product code across catalogue remapping. A rejected decision carries no candidate.

For an acceptance or change, download the review record and candidate overlay from the same history entry.
Before opening a pull request, verify both files against the checked-out workbook and overlay.

```sh
tools/catalogue-overlay/generate.sh --verify-review /path/to/review.json --candidate /path/to/candidate.json
```

Verification checks both source fingerprints, the precise one-product change, the proposed version and the resulting hierarchy.
Copy the verified candidate to `taxonomy-knowledge/src/main/resources/data/nato-taxonomy.json` on a review branch.
Include the administrative review commit and candidate fingerprint in the pull request and run the overlay integrity tests.
The application continues to use its applied generation until the normal Git review and deployment take place.
The internal decision is distinct from the external semantic approval owned by EXT-09.

Changes to the overlay should include:

- an updated `mappingVersion`;
- an explanation in the pull request;
- overlay integrity tests;
- review of the largest product-family sibling groups;
- confirmation that the effective hierarchy remains acyclic and every `PRODUCT` is a leaf.

## Compare actual descendants across workbook versions

The offline comparison covers every catalogue sheet with the columns `Page`, `UUID`, `Title` and `Parent`. Supply the published base export first and the candidate detail export second. From the repository root run

```sh
./mvnw -pl taxonomy-tooling -am -DskipTests compile
java -cp taxonomy-tooling/target/classes com.taxonomy.tooling.TaxonomyTooling \
  compare-catalogue-leaves base.xlsx deeper.xlsx > leaf-comparison.json
```

The JSON records the input filenames and SHA-256 digests. `deeperRows` lists source IDs, UUIDs and parent paths. `MATCHED` requires a unique UUID on both sides and the same taxonomy root, derived from the source page prefix. An unchanged UUID can therefore connect a renamed or renumbered leaf. `NEW` identifies a unique source UUID absent from the base. Reused page IDs, duplicate or missing identities, and UUIDs that changed root have separate review statuses. Titles serve as display text.

`leafExpansions` lists descendants connected to a matched former leaf by explicit page or UUID parent references. Each entry gives the former leaf, its counterpart in the detail export, the descendant and its distance from that counterpart. A relocated existing concept is marked `MATCHED`. `newDescendantCount` counts each new source node once, including grandchildren. Rows with unresolved parent references or cycles retain a path status. A blank parent cell ends the recorded source path. The comparison reads the two workbooks and writes its report to standard output. The active overlay and architecture exporter are independent of this diagnostic.

The bundled English and bilingual C3 25AUG2025 files contain the same 2,564 source identities across eight sheets and yield zero expanded leaves. A release with additional source rows is needed to populate a real cross-version descendant list.
