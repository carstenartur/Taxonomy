# Architecture view benchmark

The FLOOD-001 benchmark uses the shipped preview model, Impact Map, shared SVG
renderer, styles and packaged D3 in Chromium. It times rendering and interactions
in an isolated browser component. The saved-version and export procedures use a
separate application session. No operator durations, preview endpoint latency,
analysis or LLM latency, or competing product task times were measured here.

The [workspace validation report](architecture-workspace-validation.md) records
the delivered behaviors, completed local verification and retained measurements.

## Run and interpret the benchmark

Run from the repository root with the pinned browser available to Playwright.
Maven owns the browser callback through the JavaScript source inventory and
`JavascriptContractTest`. To run this callback alone through the development
driver, use the browser and WebJar repositories provisioned for the normal test
suite. `MAVEN_REPO_LOCAL` may be omitted when using `~/.m2/repository`.

```bash
CHROMIUM_EXECUTABLE=/absolute/path/to/pinned/chrome-headless-shell \
MAVEN_REPO_LOCAL=/absolute/path/to/maven/repository \
TAXONOMY_UI_OUTPUT_ROOT="$PWD/target/ui-verification" \
node --test .github/scripts/architecture-workspace-benchmark.browser.test.mjs
```

`architecture-workspace-benchmark.json` contains browser/version, Node and
host details, the baseline Git revision, digests of the changed working-tree
files and of the exact renderer assets, fixture digests, viewport dimensions,
raw samples, and warm medians and maxima. The first sample for each case uses
a fresh browser context with dependencies already loaded. Five subsequent
samples destroy and remount the component in that same page. Chromium is shared
across cases. Both viewports use reduced motion. Render timing starts just before
the renderer call, after the input projection is built. Interaction timing starts
at capture of the specified input, key, click or change event. Each measurement
ends after its expected layout/DOM state is observed and two animation frames
provide an intervening paint opportunity. The result includes browser scheduling
and frame time. There are no pass/fail timing thresholds.

Title size is computed CSS `font-size` multiplied by the length of the first
screen transform column, `hypot(getScreenCTM().a, getScreenCTM().b)`. A measured
line must fit inside the intersection of the canvas and browser viewport. Each
initial frame and IP layer jump must show a title at approximately 12 CSS px or
larger, with 0.01 px floating-point tolerance. **Fit whole scene** must contain
all displayed cards in the SVG viewport. Its title size is recorded separately.
At high density use the fit view to orient yourself and use the layer control
or search to read a card. The SVG count includes cards outside the visible
camera frame.

## Fixture and admission

The retained [`complete-flood-v1`](../../taxonomy-tooling/src/test/resources/scenario-documents/complete-flood-v1)
architecture scene contains 50 elements and 36 directed relationships. Its
companion decision report contains 298 score details. The three smaller-to-larger
inputs start with the four task nodes, then use scene order, then add other
score-detail identities in code order. Only the 300-input case also adds two
unassessed workbook rows, `BP-1016` and `CO-1001`. The harness marks each input
as a candidate and puts its retained relevance in the assessment field when
available. It supplies no local retrieval score and adds no relationship.

| Input elements | Assessed fixture elements | Admitted elements | SVG cards | Admitted and SVG relationships |
|---:|---:|---:|---:|---:|
| 20 | 20 | 20 | 20 | 7 |
| 80 | 80 | 80 | 80 | 36 |
| 300 | 298 | 300 | 80 | 36 |

The 300-input case exercises the renderer’s 80-card display limit. The live
preview endpoint separately restricts candidates to at most 12 per root. The
benchmark supplies candidates directly to the client projection without HTTP
transport. The case sizes describe renderer work, independent of the counts a
normal preview returns.

All retained relationship review states are `PROPOSED`. The script labels its
local V2 review overlay and changes only the SMS relationship to `ACCEPTED` for
the comparison task. It reads conditions from structured `requirementEvidence`
records in each scene edge, including `contribution.condition` and
`evidence.condition`. The original requirement excerpts come from
`evidence.quote`. The fixture preserves verbatim conditions and distinct quoted
sources. The independently authored Flood reference identifies the relationship
directions and task semantics in R05 (warning consumption), R09 (SMS) and R10
(voice). [Flood reference](../../taxonomy-app/src/test/resources/scenarios/flood-quality-reference.json)

The compact [catalogue extract](../../.github/fixtures/flood-workspace-catalogue.json)
contains titles and workbook parent cells from `C3_Taxonomy_Catalogue_25AUG2025.xlsx`.
It reuses the 284 titles that exactly match the existing Flood reference's
`bindings` map instead of duplicating those original catalogue terms. A null
title cell means that explicit source reference; the loader verifies both source
digests and requires every resolved title to be present. The other 16 titles
remain in the extract. All 300 resolved title/parent pairs are unchanged.
For the eight score records that represent roots, it uses the worksheet names
and a null parent. Parent cells are retained as supplied by the workbook, since
some runtime parent assignments, including `IP-2130`, are repaired by a separate
catalogue overlay. This benchmark uses the parent fields as source context and
uses the root code for the SVG layer.

To regenerate the extract from the repository root, use Python with `openpyxl`.
The browser and Maven runs read the committed extract and verify the workbook
hash, so they do not require Python or `openpyxl`.

```python
from pathlib import Path
import gzip
import hashlib
import json
import openpyxl

workbook = Path('taxonomy-knowledge/src/main/resources/data/C3_Taxonomy_Catalogue_25AUG2025.xlsx')
bindings_path = Path('taxonomy-app/src/test/resources/scenarios/flood-information.json')
bindings = json.loads(bindings_path.read_text(encoding='utf-8'))['bindings']
scenario = Path('taxonomy-tooling/src/test/resources/scenario-documents/complete-flood-v1')
with gzip.open(scenario / 'decision.json.gz', 'rt', encoding='utf-8') as source:
    codes = set(json.load(source)['scoreDetails'])
codes.update(('BP-1016', 'CO-1001'))
roots = ('BP', 'BR', 'CP', 'CI', 'CO', 'CR', 'IP', 'UA')
rows = {}
with_workbook = openpyxl.load_workbook(workbook, read_only=True, data_only=True)
try:
    for root, sheet in zip(roots, with_workbook, strict=True):
        rows[root] = [sheet.title, None]
        for code, _, title, _, parent, *_ in sheet.values:
            if code in codes:
                rows[code] = [title, parent]
finally:
    with_workbook.close()
assert rows.keys() == codes
for code, row in rows.items():
    if bindings.get(code) == row[0]:
        row[0] = None  # Resolve this exact title from the retained source binding.
entries = ',\n'.join(f'    {json.dumps(code)}: {json.dumps(row, ensure_ascii=False)}'
                      for code, row in sorted(rows.items()))
sha = hashlib.sha256(workbook.read_bytes()).hexdigest()
Path('.github/fixtures/flood-workspace-catalogue.json').write_text(
    '{\n  "workbookSha256": ' + json.dumps(sha)
    + ',\n  "bindingsSha256": ' + json.dumps(hashlib.sha256(bindings_path.read_bytes()).hexdigest())
    + ',\n  "rows": {\n' + entries + '\n  }\n}\n',
    encoding='utf-8',
)
```

## Five repeatable tasks

For operator sessions, start each task with the viewport at its default zoom.
Record the selected snapshot, actions, answer and time from the first action to
the checked answer. Keep assisted retries and unsuccessful attempts in the log.
The interface automation records event-to-paint timings and verifies concrete
answers for the first three tasks.

| Task | Procedure | Check the answer |
|---|---|---|
| Find and explain a capability | In the standard overview, search **Short Messaging Access Services**, press Enter and open the `SUPPORTS` relationship to the dissemination process. | The element is `CO-1048`; the inspector gives `CO-1048 → BP-1535`, quotes F3 and identifies the exact text-channel choice. Text availability is required even though using it for any particular delivery is conditional. |
| Trace directed change impact | From that relationship select its target, `BP-1535`, then **Focus this element**. Inspect the relationship to `IP-2130`. Return to overview and use **Jump to layer** → IP to locate the information product. | `CO-1048` is an incoming support and `IP-2130` is the target of `BP-1535 CONSUMES IP-2130`. `IP-2130` supplies published warning content. The dispatch process does not issue warnings. Layer navigation preserves selection. |
| Distinguish accepted from pending | In fixture V2, compare the SMS and voice `SUPPORTS` relationships to `BP-1535`. Inspect their recorded statuses and conditions. | SMS is accepted **in V2**; voice `CO-1066` remains proposed and applies to phone-selected delivery. In the frozen reference both are proposed. An applicability condition is independent of a review status. |
| Explain a saved-version difference | Use a requirement with two saved analyses in the same project, requirement, workspace and branch. The regression fixture's older analysis uses `CP-1010 → BP-1000`; the newer uses `AP-2020 → TP-3000`. Open the newer snapshot, **What changed?**, and choose the older snapshot. | The changes identify removed `CP-1010`, added `AP-2020`, both directed relationship identities and changes to scores and the taxonomy/prompt/provider basis. A sibling requirement snapshot is ineligible. The [Java diff contract][version] exercises the saved data and the [JavaScript perspective contract][perspectives] exercises scope and stale-result rejection. The component benchmark does not time the saved-version UI. |
| Hand off an independently readable export | Open a saved FLOOD-001 workbench and download the architecture PDF and decision DOCX. Give them to a reader without the app or project context. Have the reader identify the requirement and snapshot, explain SMS direction and condition, and say whether unreviewed proposals are approved. | The exported files identify FLOOD-001 and the exact snapshot. The reader can explain the directed relationship and F3 condition and distinguish proposal from approval. Use the [scenario acceptance][scenario] steps for fixed source setup, save/reopen, export and the existing independent LibreOffice/Poppler verification. A fresh reader session and its duration are unmeasured here. |

For an external product run, record its exact version, license/access, import
preparation, initial view and what the operator could verify. An unavailable
feature or task remains recorded as unmeasured, with the reason. The available
Archi installation had no active display during this benchmark. Archi operator
tasks and commercial product comparisons were not run. The existing archive
round trips and parser checks cover [exchange interoperability][interop].

[version]: ../../taxonomy-app/src/test/java/com/taxonomy/portfolio/PortfolioAnalysisCoverageRegressionTest.java
[perspectives]: ../../taxonomy-app/src/test/js/saved-evidence-perspectives.cjs
[scenario]: scenario-acceptance.md
[interop]: ../qa/standards-interoperability.md
