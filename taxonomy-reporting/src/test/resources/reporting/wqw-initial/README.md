# WQW-001 renderer regression inputs

These inputs are field-preserving projections of the actual initial PARTIAL export
from snapshot `896aa877-5608-4fbd-84da-657c2b8ce193` on 2026-11-30.
The source SHA-256 is recorded in `snapshot-slices.json`.

- Figure slices retain the actual nodes and edges e1/e10/e11/e12 and e13/e14/e15
  from the first two detail panels. Relationship provenance is omitted because
  it does not determine those layouts; IDs, endpoints, relation kinds and scores
  are unchanged.
- The HTML slice retains CR-1038 (unrecorded relevance), CR-1114 (recorded zero),
  and CR-1091 (17%). Missing-measurement flags are retained.
- Report order checks retain the original requirement, summary, warnings,
  provenance and PARTIAL status. Exhaustive chapters, reasons, assessments and
  score details are omitted to keep the renderer tests bounded; the root tree
  retains only the original root rows. No new analysis result is generated.
- The Java fixture builds a fresh digest for its reduced architecture graph. It
  never substitutes this digest for the immutable source export.

The original Word media show only 3 visible edge-ID groups for 4 first-panel
relations and 2 for 3 second-panel relations. Tests inspect actual rendered PNG
ink, not alt text alone. The original files remain in the independent audit.
