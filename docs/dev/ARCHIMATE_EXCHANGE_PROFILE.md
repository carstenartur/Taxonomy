# Experimental ArchiMate Exchange profile

Taxonomy exports the selected persisted architecture graph through **ArchiMate
Exchange 3.1**, using the unchanged namespace
`http://www.opengroup.org/xsd/archimate/3.0/`. The executable profile is
[`taxonomy-archimate-3.1-v4`](../../taxonomy-export/src/main/resources/archimate/profile-v4.tsv).
This is an experimental model projection. It is not standards-certified, a
lossless replacement for canonical persistence, or a certified handoff to a named
architecture product. The original implementation is documented in [#967](https://github.com/carstenartur/Taxonomy/issues/967). Current product evidence is scoped to the exact exchange profile and input files.

## Download and authority

The read-only architecture workbench shows the selected snapshot, commit and
mapping profile before enabling **Download ArchiMate + manifest**. The download is:

```text
GET /api/projects/{projectId}/architecture-workbench/{snapshotId}.archimate.zip
```

The package contains `model.archimate.xml`, `mapping-profile.tsv`, `manifest.json`,
`ORIGIN.md` and `LICENSE-EPL-2.0.txt`. When the saved design contains steps
bound to this requirement revision, the ZIP also includes `index.html` for offline
review and `functional-design.taxdsl` for editing. The manifest binds both files
by SHA-256. The ZIP and standalone `.archimate.xml` endpoints accept the same
optional `?language=de` or `?language=en` parameter. Both XML representations
embed the original identities, provenance and complete mapping/loss report
as standard ArchiMate properties. All authorization and exact-snapshot checks
run before serialization. No LLM, current catalogue lookup, or selection-policy
rerun is part of this export.

The manifest binds the XML and exact mapping-profile bytes with SHA-256. The
existing HTTP authority headers and artifact ETag also cover the ZIP bytes. The
canonical semantic graph hash remains independent of presentation and container
geometry. Human review properties are the authorized mapping decisions observed
at export; the artifact hash binds those values without treating a later decision
as a mutation of the immutable analysis graph.

| Preserved authority | Source |
| --- | --- |
| Project, requirement, immutable requirement version | Authorized snapshot projection |
| Snapshot ID, status and creation time | Persisted analysis snapshot |
| Repository, workspace, branch and authoritative commit | Authorized snapshot/workspace scope |
| Catalogue fingerprint | Stored snapshot fingerprint, when available |
| Exporter, ID and mapping-profile versions | Executable export contract |
| Canonical semantic graph hash | Exact persisted graph |

Older projections may lack a requirement-version, repository or catalogue
fingerprint. Each unavailable field is named as `OMITTED`. The original selection
profile fingerprint is not retained in the current snapshot projection; this is
reported explicitly. The exporter never substitutes the current catalogue or
current preference values for missing historical data.

## Mapping and properties

The UTF-8 TSV contains the supported Taxonomy element and relationship mappings and
the allowed native relationship types for each ordered pair of supported native
concepts. The `allowedRelationships` column is populated on `endpoints` rows.
The rules are derived from Archi’s ArchiMate 3.2 relationship matrix. The file
still uses the ArchiMate 3.1 XML schema for interchange. Matrix provenance and
the license for the endpoint rules are included with the resource.
[Endpoint rule sources](../../taxonomy-export/src/main/resources/archimate/ORIGIN.md)

Taxonomy retains the original relationship type in `taxonomy.type`. When a
native mapping is allowed, the report records `MAPPED`. `USES` and `DEPENDS_ON`
project to provider-to-consumer Serving, and `PART_OF` to whole-to-part
Composition. In v4, the passive Taxonomy `REALIZES` (the capability **is realized
by** the service) projects to native Realization from the realizing service to
the realized capability. These projections reverse the native edge and every
corresponding view connection, including its bendpoints. The reader restores
the original Taxonomy order and retains the original scoped relationship evidence.
The active `FULFILLS` and `IMPLEMENTS` projections keep their native endpoint order.
`PRODUCES` writes Access with qualifier Write and
`CONSUMES` writes Read if their endpoints admit Access.

When the primary mapping is unavailable for a particular pair, Taxonomy checks
whether the native endpoints allow an Association. It then emits a directed
Association in Taxonomy order and records `APPROXIMATED` with the omitted native
meaning and the affected endpoint types in the XML and ZIP manifest. For
example, Capability using TechnologyService takes this path. BusinessProcess
using TechnologyService can use Serving in the reverse direction. Unknown
source types or pairs without a declared projection fail export.

The reader continues to accept `taxonomy-archimate-3.1-v2` and
`taxonomy-archimate-3.1-v3` with their original type mappings, endpoint rules,
ordering and loss reports. Existing files and installed-product evidence keep
their historical meaning.

### v4 delta and migration boundary

The canonical [`RelationType.REALIZES`](../../taxonomy-domain/src/main/java/com/taxonomy/model/RelationType.java)
and [`RelationMetamodel`](../../taxonomy-dsl/src/main/java/com/taxonomy/dsl/validation/RelationMetamodel.java) retain the passive
Capability-to-Core-Service (`CP → CR`) direction. The neutral export also supports
the declared service category mappings; this does not add legal authoring pairs
to the canonical metamodel. Mermaid labels now state “is realized by” / “wird
realisiert durch” while keeping the original directed edge.

| Export profile | Passive Capability → TechnologyService input |
| --- | --- |
| v2 | Historical same-direction native Realization; retained when reading/re-exporting v2, without claiming endpoint-matrix conformance |
| v3 | Same-direction directed Association with an `APPROXIMATED` loss because the primary native direction is unavailable |
| v4 | TechnologyService → Capability native Realization, allowed by the pinned directed matrix; `MAPPED` with the direction transformation explained |

The v4 TSV retains the same 100 directed endpoint rules as v3. It changes the
profile identifier and the `REALIZES` projection rationale; only native
Realization for `REALIZES` gains the new reversal. An unavailable typed pair
still becomes a directed Association in original Taxonomy order with its
`APPROXIMATED` loss. A native type being permitted is a type-level validation;
it does not certify that the architecture is complete or that a proposed
relationship has been approved.

New exports from canonical diagrams declare `taxonomy-archimate-3.1-v4` and
`archimate-writer-v4`. Reading an existing v2/v3 artifact does not upgrade it.
Re-exporting its typed exchange model preserves the old profile and loss report.
To obtain v4 semantics, explicitly project the canonical graph into a new export;
changing an old XML profile marker alone is not a migration. Its XML and ZIP
artifact hashes will change, while canonical relationship IDs, endpoint order,
source evidence and semantic graph identity remain unchanged.

The generic exchange codec also restores the original endpoints for explicitly
declared workbench v4 artifacts. Foreign/unversioned models retain their existing
generic mapping behavior. This change does not alter the XML 3.1 schema, the
ArchiMate 3.2 language matrix, the generic codec profile version, or the Sparx
exchange profiles. Historical v2/v3 installed-consumer evidence is not v4
consumer acceptance; that remains a separate validation step.

| Scope | Standard exchange representation |
| --- | --- |
| Element and relationship identities | Deterministic XML identifiers plus `taxonomy.id` |
| Original element/relation type | String `taxonomy.type` |
| Relationship category and endpoint order | `taxonomy.relationCategory` and source/target references |
| Relevance and score meaning | Number `taxonomy.relevance`; explicit model score-semantics property |
| Anchor and impact selection | Boolean `taxonomy.anchor` / `taxonomy.selectedForImpact` |
| Hierarchy and layer | `taxonomy.parentId`, numeric depth/layer |
| Recorded relationship provenance and scoped evidence | Versioned typed `taxonomy.provenance.*` properties, including nullable confidence and exact relation IDs |
| Confidence, direct score, mapping origin | Typed, allowlisted snapshot properties where available |
| Human review, action status, actor/time, rationale, action evidence | Authorized decision properties where available |
| View membership and supported layout | Concrete element-backed nodes and relationship-backed connections |
| Functional review pages | Separate diagram-only `Label` nodes with step identifiers and source references |
| Original requirement | `taxonomy.requirementText` and `taxonomy.requirementSha256` when retained |

ArchiMate property definitions use `string`, `number` and `boolean`; values are
validated against the declared Taxonomy type when read. Properties are allowlisted
at the application boundary. Recorded neutral relationship origins, confidence,
reasons and scoped evidence are retained in versioned typed relationship properties;
absence stays distinct from explicit zero or an empty string. Raw prompt text,
provider/model response payloads, warnings and unscoped
model-level source evidence are not copied into exchange metadata. Omitted fields
are named in the report. Human decision comments and action evidence are intentionally part
of the authorized handoff.

Every selected object is either exported or individually accounted for by the
loss report. Visual-only containers and connections touching those containers are
`OMITTED`, with the original identity retained in the report. Original parent IDs
remain properties even when they point to an omitted visual container. The
manifest's field policy explains that properties extend the target model while
native type projections transform its semantics.

## Reading a functional design

Open the catalogue views for model concepts and directed relationships. The
separate review views use native ArchiMate Exchange 3.1 `Label` notes. The
model identifies this extension as `taxonomy.reviewViewProfile` =
`taxonomy-functional-notes-v1` and records `taxonomy.functionalDesignStatus`
and `taxonomy.functionalDesignSourceSha256`. A saved design must match both
the requirement hash and the cited passages. A mismatched design is omitted
and identified in the loss report. A design with steps can be exported even
when no catalogue elements were selected. In this case only review pages
appear and the exchange contains zero catalogue concepts and relationships.

- `functional-steps-*` lists proposed actions, participants, conditions, states
  and controls, including prohibitions. Position on a page conveys reading order.
- `functional-handoffs-*` groups each recorded source step, transfer and
  receiving step in one row. An arrow in the text identifies the direction.
  A handoff adds no ArchiMate relationship to the catalogue.
- `functional-questions-*` and `functional-criteria-*` identify outstanding
  questions and the evidence status of recorded criteria, when available.
- `functional-sources-*` resolves Q references to passages in the saved
  requirement. Offsets count UTF-16 code units from zero, with the end excluded.

Each group can use up to six views. Longer lists increase the canvas height.
The manifest identifies every note within its view. The strict reader preserves
note text, language, geometry and fill colour. The generic exchange codec keeps
the notes as visual extensions. Neither route turns note text back into an
approved requirement or an executable workflow. The paired return review
reports a removed note language marker and rejects missing or changed note text.
These are schema and software round-trip checks. Installed-product evidence
from earlier catalogue fixtures does not cover the new review pages.

## Identity, layout and validation

`length-prefixed-utf8-hex-v1` encodes each original identity component as four bytes
of UTF-8 byte length followed by those bytes, then hex-encodes the result. Separate
XML prefixes identify models, elements, relationships, views, nodes, connections
and property definitions. This is injective, independent of display names, and
does not perform lossy sanitization or truncate hashes. A node or connection ID
includes its view identity, so multiple occurrences in separate views cannot
collide. Snapshot-bound model IDs use the immutable snapshot identity.
Without snapshot authority, model IDs hash the sorted element identities and
original types together with relationship identities, directed endpoints and
original relationship types. Changes to this semantic graph produce a different
model ID; display names, scores, input ordering and layout do not affect it.

The typed model supports up to 32 views. Conversion creates a layered view and,
when it selects a nonempty proper subset, an anchor/impact view. Flat organization
groups organize elements by their original type. Supported layout includes node
position, size, fill color, line width, labels, connection membership and ordered
bendpoints. The German workbench export uses available recorded catalogue
translations when sizing and routing the diagram. `taxonomy.canonicalLabel`
retains the original name alongside `taxonomy.displayLabelDe` for exact
graph reconstruction. Missing translations keep the original label. The
reader supports the emitted German and English view names, notes, assessment
text and catalogue names and descriptions. Nested view nodes, arbitrary
vendor extensions, multilingual value lists and foreign view constructs
remain outside this profile.

Native routing reserves a conservative envelope for the consumer's middle-segment
relationship label. Later paths avoid earlier labels, and later labels avoid
earlier paths. If the initial corridor cannot satisfy the label and track
clearances, conversion widens the columns once and retries the bounded search.
Small models that already fit retain their coordinates. An unresolved searched
connector receives a separate `relationship` / `layout` / `APPROXIMATED` loss;
this does not replace its type-mapping evidence or change its semantic endpoints.
The existing routing bypass above 20,000 node-connection pairs remains unverified
and does not produce these fallback losses. Absence of a layout loss therefore
does not establish collision freedom for such large diagrams or all consumer
font metrics.

Every output is generated with StAX and validated against the complete pinned
model/view/diagram XSD set **before any bytes are returned**. Required concrete
`xsi:type` attributes appear on abstract node and connection declarations;
`diagrams/view` is already concrete in the schema. Styles use `lineWidth` as an
attribute. References and duplicate identities are checked before serialization;
connection endpoints must also agree with their relationship inside the same
view. Empty optional collections are omitted because present collections require
at least one child.

The schema set is packaged with the application for offline validation. Its
[origin, source commit, licence and checksums](../../taxonomy-export/src/main/resources/archimate-3.1/ORIGIN.md)
are retained; tests verify the original bytes. DTDs and external entities are
rejected, and schema resolution is restricted to the five pinned files. Input and
output are bounded to 32 MiB and XML nesting depth 128, 10,000 elements, 30,000 relationships, 32 views,
50,000 view nodes and 150,000 connections. Invalid XML 1.0 characters, lone
surrogates, malformed XML IDs, unknown types and unresolved references fail.

## Reimport boundaries

`ArchiMateExchangeReader` performs schema validation, decodes the original stable
identities, validates typed properties and the mapping/qualifier contract, and
reconstructs the canonical graph plus organizations, properties, views and the
loss report. Tests compare this semantic model and view membership across repeated
export/import, including duplicate display names, long Unicode labels, an XSD
default qualifier, and a 1,000-element model. Layout is compared as supported
structured data, independently of the graph hash.

The existing catalogue import/preview endpoint has a narrower purpose: it creates
catalogue relations. For a Taxonomy-profile artifact it now resolves exact node
codes and original relationship types and never falls back to label matching.
Missing identities are reported as unmatched. Repeated relation materialization
is idempotent in the selected repository/workspace. Generic third-party models
retain the explicitly heuristic catalogue matching path after XSD validation.

**Catalogue materialization does not restore an analysis snapshot, overwrite
catalogue labels, preserve an external relationship ID as a database primary key,
or persist imported review decisions/views.** Those omissions are returned in the
machine-readable import loss report. The clean exchange reader preserves these
values in its typed model. Treat the catalogue relation endpoint as an explicit
projection, not as the persistence inverse of an architecture snapshot.

## Independent relationship and diagram checks

The reference export can be checked with the EAM-Toolfamilie Python checker
(`eam-ai archimate-check --in model.archimate.xml --strict`). On the captured
v2 fixture it reports a Serving violation for Capability to TechnologyService.
On the v3 projection of the same three elements and two relations it reports
zero findings. It reports zero views for both XML files, although the XML
contains two; use the Taxonomy reader and diagram assertions to verify view
membership, occurrence endpoints, bends and layout.

The Java entry point `com.taxonomy.export.ArchiMateInteropFixtureTest <file.xml>
--all-pairs` on the Maven test classpath also emits the full cross-product for
external checking. The dated v3 endpoint rules cover ten native concepts and
fifteen relationship kinds: the independent EAM 3.2 checker accepted all 1,500
projected edges, including 932 explicit approximations. This synthetic case
exercises every pair and does not estimate a project’s approximation frequency.
[Checker revision](https://github.com/Mitchel85/EAM-Toolfamilie/blob/783c4c01753a2d168256bdb245cba58a76d8e275/packages/core/archimate_check.py)

## Consumer evidence and remaining acceptance

The existing Maven-owned installed-product lane now distinguishes the integration
profile `archimate-3.1/1` from this workbench profile. A passing integration-profile
fixture cannot satisfy the workbench outcome. The workbench case calls the actual
`ArchitectureSnapshotExportService`, retains its ZIP and manifest, and imports the
exact `model.archimate.xml` bytes into pinned Archi **5.11.0** before exporting them
again. Its authored frozen projection exercises model provenance, element and
relationship identities and names, exact property values, endpoints, two views,
labels, styles, language attributes and geometry.
It is not a live analysis or an authorization test.

The current product pin must satisfy the existing `taxonomy-archi-5.10-return-v1`
return profile and its exact comparison rules. Changing the installed product does
not change that versioned contract or establish compatibility; a passing report for
the current commit and product version is required.

The retained installed-Archi **5.10.0** pair from 2026-10-29 contains these observed
changes:

| Affected items | Observed transition |
| --- | --- |
| 8 property definitions | `number` or `boolean` becomes `string` |
| 96 property values | The emitted `en` language marker is omitted |
| 89 names | `en` is omitted from 83 property-definition names and 6 model/element/relationship/view names |
| 3 node labels | The complete label, including its `en` marker, is omitted |
| 2 node line widths | The emitted `lineWidth="3"` is omitted |
| 3 node styles | Fill alpha `100`, line RGBA `92/92/92/100`, and Sans `9` black font are added; original fill RGB stays exact |
| 1 connection style | A black line and Sans `9` black font are added |
| 2 source-type folders | The folders and their `en`-labelled names are omitted; element identities and diagram membership remain checked |

Each affected item receives a `mappingLosses` record: 204 records in this retained
pair. All 190 original language markers are accounted for: 185 omitted attributes
on surviving values/names, plus 3 removed node labels and 2 removed folder labels.
The 83 observed property-definition identifier rewrites are intentionally resolved
by unique semantic property name; product-owned declaration IDs are separate from
the names, values and declaration types being checked.

The workbench DOM comparison checks names, labels and complete style subtrees.
It accepts unchanged fields or only the exact observed transitions above; it does
not discard styles or all language attributes. Other type/language/style changes,
changed node labels or relationship names, changed values or provenance, missing
elements or relationships, changed endpoints, altered view membership, and unknown
geometry changes fail the check.
The existing straight-line attachment-to-midpoint conversion is also reported
when observed. A successful bounded check means that the declared content survives
with those reported losses. **It does not mean that Archi preserves the typed
Taxonomy profile.** The production `ArchiMateExchangeReader` remains strict and
rejects the returned type-erased contract.

Run the existing lane with Java 25 and its normal installed-product prerequisites:

```bash
./mvnw -B -f .github/ui-verification-pom.xml verify -Pinteroperability
```

The lane verifies the commit-bound application and feature JAR digests before
running either exporter. `target/interoperability-products/evidence.json` retains
the source commit/tree, application digest, exact product/profile versions,
fixture hashes, per-profile result and observed losses. The existing JUnit report
and CI artifacts retain separate outcomes for StrictDoc, integration ArchiMate,
and workbench ArchiMate. The existing evidence artifact includes the exact
`workbench.zip`, retaining its `manifest.json`, `mapping-profile.tsv` and source
XML alongside the separate input/returned XML files. The pinned Archi release SHA-256 is
`a13f4f058c16d8653c1307a145b9dd6bddd4226abc952f58c586c46d61db219e`, from the
[official 5.11.0 release](https://github.com/archimatetool/archi.io/releases/tag/5_11).

The November Archi 5.11.0 runs used v3 workbench examples. A separate December [v4 recipient check](../testing/fragment-reuse/README.md#archi) imported the four-element format fixture in Archi 5.11.0, re-exported it and compared the result with the original using the production return reader. Another installed Archi 5.11.0 run preserved the single element and geometry of the v4 MED-004 snapshot export. Across the four authored ArchiMate reference models, all 16 elements, 13 directed relationships and four views survived re-export. The installation returned English display names from bilingual inputs. [Five input/output comparisons](../testing/fragment-reuse/archi/reference-views.json). Separate comparisons with Archi 5.12.0 report changes to names, language tags and node labels for specific files. Record the exact consumer version, source commit, mapping profile, file hashes and observed losses for each new v4 acceptance run. The workbench download remains experimental. [Archi 5.11.0 results](../qa/standards-interoperability.md) · [Archi 5.12.0 comparison](../testing/administrative-architecture/README.md)

For comparison: VSDX is the experimental editable visual handoff; SVG/PDF are
human-readable views; Mermaid/Structurizr are special-purpose textual projections;
canonical JSON evidence retains the richer evidence model. ArchiMate Exchange
transports the declared model subset between tools; Git/DSL and semantic history
remain Taxonomy's canonical persistence layers.

### Scoped relationship evidence

Relationship provenance version 3 preserves a proposed handoff, its predecessor key, independent confirmation, responsible question owner and preparation/applicability checks where recorded. It is carried by typed Exchange properties and mirrored in the Sparx handoff's evidence tags. Properties for typed compound values use JSON. Older relationships keep provenance versions 1 or 2 and remain readable. The scoped decision report records the ordered operational path and the additional checked handoffs.
