# Sparx Enterprise Architect exchange

Choose the route according to what you need to hand over. Acceptance in licensed Enterprise Architect and Pro Cloud Server is outstanding. [Product evidence](../qa/sparx-compatibility.json) · [Original delivery scope in #1075](https://github.com/carstenartur/Taxonomy/issues/1075)

| Task | Entry point and supported result |
|---|---|
| Give a modeller the architecture currently on screen | [Sparx EA / XMI under Export](../en/SPARX_CURRENT_VIEW_EXPORT.md) creates a fresh, independent copy. |
| Exchange changes repeatedly with the same EA model | In **Tool integrations**, create an XMI connection with a fixed profile version, GUID mappings and review of changes. `sparx-xmi-2.1@3` preserves the twelve declared Taxonomy relationship meanings, endpoints and direction. Stereotypes and tags identify the exact meaning even when a connector uses UML Association as its transport. |
| Read a native QEA or deliver a changed copy | The optional plugin reads with `sparx-qea@1`. Profile `sparx-qea@2` also delivers reviewed copies based on an empty template or the exact imported file. |
| Prepare ADMBw delivery views | The editor assesses a Git checkpoint. For native delivery, the plugin writes C1–S1 and R7 into a copy of the QEA containing the required catalogues. [Delivery and review](../en/ARCHITECTURE_EDITOR.md#prepare-an-admbw-delivery) |
| Read a configured PCS model | OSLC AM supports discovery, reading and reviewed pull. Publication to the production PCS provider is disabled. |

## From requirement review to EA handoff

Before exchanging a model, open the project portfolio matrices to find requirements that still need a catalogue or solution mapping. Select a requirement to inspect the wording and saved analysis. Its decision report can show a handoff stated in the text, the condition and recipient, and unresolved questions. A source passage can support the handoff even when the analysis yields no publishable architecture relationship. During export review, check the chosen GUIDs, connector direction and losses. The receiving modeller can then inspect those objects and diagrams in the delivered EA copy. [Portfolio guide](../en/PROJECT_REQUIREMENT_PORTFOLIO.md) · [Recorded library-service handoff example](../testing/administrative-architecture/bibliotheksauskunft-admbw.md)

## Optional QEA import plugin

The independent [Sparx QEA plugin](../../plugins/taxonomy-sparx-plugin/README.md)
adds the **Sparx EA QEA** profile (`sparx-qea@1`) to the same integrations UI.
It reads SQLite-based QEA snapshots. The current plugin requires Java 25 and host
SPI 1.5.0 or later within major version 1; its version 1 profile stays read-only.
Build and install it separately:

```bash
./mvnw -B -pl taxonomy-extension-api,taxonomy-sparx-mapping -am install
./mvnw -B -f plugins/taxonomy-sparx-plugin/pom.xml verify
```

Stop the host, copy the finished plugin JAR from the plugin's `target` directory
to `taxonomy.plugins.directory`, and restart. This trusted operator extension
runs in the host process, using the same STARTUP lifecycle as Alfabet and LeanIX.

1. In **Tool integrations**, create a `sparx-qea@1` connection using a stable
   external model identifier and **Import copy** authority.
2. Upload a consistent, closed QEA snapshot (at most 16 MiB through the host).
   Parsing is read-only. This profile always treats its projection as incomplete
   and does not infer deletions from missing objects.
3. Review types, relations, package moves and mapping losses. Unknown types need
   an explicit mapping or rejection. Diagram membership is independent of package
   membership.
4. Apply the selected changes with a rationale. Subsequent snapshots reuse the
   original external GUIDs; renaming an object does not create a new identity.

This first profile supports inbound reading. Diagram geometry and other EA details
may be retained as evidence without full native representation; consult the loss
report. Synthetic JUnit tests exercise the declared contract. Compatibility with
a real EA release remains unverified.

After replacing the plugin JAR, create a new preview for any outstanding review
(`INTEGRATION_PLUGIN_CHANGED`). Uninstalling the plugin retains previously applied
data and history. See the plugin README for schema, mapping, limits and provenance.

## Reviewed native QEA files: version 2

The same optional plugin adds `sparx-qea@2` for reviewed native QEA file delivery.
It implements the public `BASED_FILE_EXPORT_V1` contract alongside file import.
The host owns uploaded bases, frozen previews, decisions, immutable downloads and
history. The plugin reads a supplied SQLite basis and writes a separate copy;
the original file is never edited. Profile 1 keeps its existing inbound behavior.

| Mode | Required basis | Identity and result |
|---|---|---|
| `NEW_PROJECT` | An empty, consistent QEA template supplied by the operator | Creates an independent model and object GUID namespace, frozen before review. |
| `UPDATE_COPY` | The exact QEA snapshot previously imported into this connection | Updates a copy while keeping the imported model/object GUIDs, existing local IDs and untouched basis content. |

Use an empty project from an authorized EA installation or obtain a starter
directly from [Sparx's repository resources](https://sparxsystems.com/resources/repositories/).
No proprietary template is bundled with Taxonomy. Some empty starter files have
no `ProjectGUID`; the `NEW_PROJECT` path assigns the new model identity instead of
pretending the template is an imported model. Files uploaded through the host are
limited to 16 MiB. Close the source project and provide a consistent single-file
snapshot, including committed changes that might otherwise be left in a WAL.

1. Create a version 2 connection in **Tool integrations**. For an update, use
   **Import copy**, import the snapshot and apply its reviewed changes first.
   For an independent project, use a separate **Publish target** connection.
   The server exposes only the modes permitted by the connection and its history.
2. Select the desired file mode and upload its basis, or select an already retained
   basis belonging to this connection. An update requires the SHA-256 of the last
   imported snapshot; a different file cannot silently replace that baseline.
3. Preview the current canonical state. Review the changes, declared mappings and
   losses, including diagram-placement transformations. Supply explicit decisions
   and a rationale through the existing integration review.
4. Complete the reviewed file operation and download the resulting `.qea`. The
   download is bound to its operation, basis and installed plugin artifact.
5. Open and validate that copy in your authorized EA environment. Downloading it
   does not confirm that EA accepted it. Import a later observed snapshot when a
   new external baseline is needed.

### Supported native-file scope and losses

Version 2 covers supported elements, requirements, packages (`SPECIFICATION`),
views, package placements and diagram membership. Canonical element and relation
meaning uses the shared Sparx mapping library also used by XMI version 3. The 12
declared relation mappings are written with explicit tags where needed to preserve
their meaning; unsupported or contradictory mappings fail rather than guessing a
different transport type. Requirements retain the ordinary project and endpoint
review rules.

In `UPDATE_COPY`, unchanged tables, unrecognized columns, BLOBs and unrelated rows
remain in the copied basis. Existing diagram geometry and diagram links remain
unless a supported explicit change requires an update. Newly added diagram
members receive simple deterministic rectangles and a declared `TRANSFORMED`
loss. This is not an MDG or arbitrary EA layout round trip. Missing membership or
objects do not imply deletion. Unknown required schema shapes are rejected; the
writer does not manufacture a supposedly complete EA database schema.

The source/model GUID and the reviewed native object GUIDs are separate from local
SQLite row IDs and from per-diagram occurrences. Package ownership is independent
of diagram membership. A file export neither edits canonical architecture nor
advances the observed external/common synchronization checkpoint.

### Retention, restart and public API

The host persists binary bases and delivered files separately from operation JSON.
The overview lists retained `fileBases`; an operation's `fileExport` descriptor
records the mode, identity namespace, basis ID, SHA-256, media type and byte count,
model identifier, and after delivery the output file ID, SHA-256 and byte count.
Back up these database records with the rest of the integration state.

An exact operation retry reuses its frozen basis and identity namespace. A restart
can resume that review. A changed plugin artifact invalidates outstanding review
execution (`INTEGRATION_PLUGIN_CHANGED`); create a fresh preview. Removing the
plugin prevents new work but preserves completed files, canonical data, identities
and history. A completed download does not need a plugin callback.

API clients use multipart `POST /api/integrations/{connection}/export-previews`.
The JSON part `request` contains `operationId`, exact local `expected`,
`expectedExternalVersion`, `mode`, `mediaType` and optional `baseFileId`. Supply
exactly one basis: the optional binary part `file` or an existing `baseFileId`.
Review uses the existing JSON
`POST /api/integrations/{connection}/files` with `ReviewedChangeSet`; completed
bytes are available from
`GET /api/integrations/{connection}/operations/{operation}/file`.

The separate PCS connector remains read/pull until its exact provider has a
verified conditional-publication contract. A native file writer does not confer
PCS write guarantees. See [native QEA acceptance and operator evidence](../qa/sparx-qea-file-acceptance.md)
for the installed-JAR HTTP test, operator-template inputs and explicitly separate
EA evidence. Native EA/PCS execution remains `NOT_EXECUTED` unless an actual
product run is independently established; self-reading generated SQLite files is
not that proof.

## Use the reviewed XMI workflow

Open **Tool integrations**, select an authorized repository/workspace/branch,
and create a **Sparx EA XMI 2.1** connection. Use `SPARX` as the external system
and a stable repository/model identifier. Select a requirements project if the
exchange contains requirements. The profile/version is immutable for a connection.

1. Export the selected EA model/package as the documented XMI 2.1 subset, retaining
   GUIDs. Back up the EA model before testing this experimental integration.
2. Upload `.xmi` or `.xml`. Only mark **complete external scope** when the file
   authoritatively covers exactly the previously synchronized scope.
3. Inspect additions, property updates, moves, connectors, deletion candidates,
   conflicts and the loss report. The preview itself does not mutate the model.
4. Accept or reject each proposed change. Resolve supported field conflicts
   explicitly. Supply a rationale; deleted content is never accepted by the
   bulk nonconflicting-change button.
5. Apply against the displayed exact workspace revision. Reloading an operation
   retains its preview, decisions, identities, evidence and recovery status.
6. For the return path, preview the exact current export, review it, then download
   `taxonomy-sparx.xmi`. Use EA's import options with **diagram import disabled**
   and preserve GUIDs. Validate this procedure against a disposable copy first.
7. Export the reviewed EA state back to Taxonomy to establish the next observed
   baseline. Downloading a file alone never acknowledges an EA update or advances
   the synchronization checkpoint.

The existing integration page provides keyboard controls, filtering and pages of
40 changes. All labels and capability guidance are available in English/German.

## Exact v1 mapping

| EA/XMI construct | Canonical exchange representation | Native Taxonomy effect |
|---|---|---|
| `uml:Package` | `SPECIFICATION` plus stable placements | Reviewed exchange evidence; no fabricated component |
| Class, Component, Actor, Activity, UseCase, Interface, Node, Artifact | `ELEMENT` with explicit canonical type | Typed architecture create/update/delete commands |
| Requirement stereotype / EA Requirement type | `REQUIREMENT` | Versioned project requirement; explicit project required |
| Name and documentation | Title and plain description | Native editable fields |
| Stereotype | `stereotype` extension | Retained; recognized canonical names select the declared mapping |
| Tagged values | Unique `tag:<name>` attributes | Retained in versioned exchange evidence |
| `taxonomy.<property>` tags | `taxonomy:<property>` extensions | Declared editable architecture properties are applied |
| Dependency | `DEPENDS_ON` | Subject to native endpoint/type constraints |
| Realization | `REALIZES` | Subject to native endpoint/type constraints |
| InformationFlow | `COMMUNICATES_WITH` | Subject to native endpoint/type constraints |
| Usage | `CONSUMES` | Subject to native endpoint/type constraints |
| Association | `RELATED_TO` | Generic relationship |
| Composition | `CONTAINS` | Native containment constraints apply |
| Reverse connector direction | Original endpoints and direction retained | Native endpoints are reversed |
| Bidirectional connector / connector-end roles and multiplicities | Explicit unsupported loss | Bidirectional native apply requires rejection; end metadata is retained only in source evidence |
| Diagrams, coordinates and style | Explicit excluded-layout loss | No native view mutation and no diagram XML in export |
| Attributes, operations and other MDG/UML features | Explicit unsupported loss | Original upload stays in scoped source evidence; feature is not exported |

Default native types are Class/Component → Component, Actor → BusinessRole,
Activity → Process, UseCase → Capability, Interface → CoreService,
Node → System, Artifact → InformationProduct. A recognized stereotype or explicit
`taxonomy.elementType` tag refines that mapping. Unsupported types require review
and a supported remap; they are never silently converted to a generic component.

The XMI codec requires the supported EA transport type and its declared canonical
meaning to agree. A foreign transport type such as `ApplicationComponent` must
first pass through the native projection or an explicit remap. `Component` with
canonical `System` needs the corresponding stereotype or `taxonomy.elementType`
tag; contradictory connector/canonical types are rejected before export.

Version 1 preserves packages and hierarchy as exchange evidence. The current
native editor supports transport-neutral package creation, rename and placement;
this does not change frozen v1 exchange behavior. Version 2 adds native package
projection and explicit requirement-to-element mapping in
[native review](#native-version-2-review). Other endpoint combinations still require
an allowed projection or rejection; not every EA relationship is editable.

## Identity, conflicts and operation history

GUIDs are normalized across brace, `EAID_` and `EAPK_` forms. Renames and moves
retain those identities. The shared integration store binds them to native
business identities within organization/repository/workspace/branch scope.
Exports include `taxonomy.id` and `taxonomy.mappingProfile` metadata. Tagged IDs
are evidence, never authorization to target an unrelated native object.

The baseline is the last acknowledged integration state. Independent local and
remote property changes merge; competing changes require explicit review.
Reused internal identity metadata is rejected pending explicit identity repair,
including claims by another EA GUID and claims against removed historical mappings.
Incomplete listings cannot generate deletion candidates. Rejected objects remain
in the operation evidence. Exact local state checks also include the semantic
revision and project fingerprint, not just a Git SHA.

Accepted architecture edits enter the existing typed semantic journal. The
integration operation records actor, time, connection/scope, profile, before/after
values, external fingerprint and review rationale. Git remains the separately
retryable checkpoint layer. A restart resumes the frozen operation; retries do
not create another semantic operation or another requirement.

## Security and limits

The shared XML policy rejects DTDs, external entities and XInclude resolution;
it bounds input/output to 16 MiB, XML nesting to 96, XML elements to 250,000 and
semantic objects to 10,000. Reviewed native apply retains its existing command
limit. Unknown external XML never controls schemas or outbound hosts. Error
responses do not expose parser excerpts. The XMI path requires no credentials.

Back up the integration database and Git repository together: the database owns
previews, mappings, conflicts and checkpoints. Git alone cannot recover that state.
Do not change a connection's profile version to reinterpret existing mappings;
use an explicit migration/reconciliation after a future profile upgrade.

## PCS OSLC AM read and reviewed pull

The separate **Sparx PCS OSLC AM 2.0 read/pull** profile (`sparx-oslc-am-2.0@1`)
reuses the same review, identity mapping, native commands, journal and checkpoint.
It supports `LINK_ONLY`, `IMPORT_COPY` and `MIRROR_READ`. The generic OSLC RM
connector is not the EA AM connector. This implementation has contract tests;
compatibility with an actual PCS installation remains unverified.

An administrator binds a remote endpoint to the exact Taxonomy repository and
owner. Example (replace the nonsecret identities and endpoint):

```yaml
taxonomy:
  integrations:
    remotes:
      scenario-pcs:
        repository-id: <repository-id>
        organization-id: USER:<repository-owner>
        base-uri: https://pcs.example.org/model/oslc/am/
        credential-environment-variable: SCENARIO_PCS_TOKEN
        allow-private-networks: false
        allow-insecure-http: false
```

`SCENARIO_PCS_TOKEN` contains the PCS session GUID obtained using the model's
[documented login](https://sparxsystems.com/enterprise_architect_user_guide/17.2/the_model_repository/oslc_user_cred.html).
Login, SSO and token renewal are administrator responsibilities in this slice.
The transport sends `Authorization: OSLC <token>` and the required `useridentifier`
query parameter; it does not use Bearer authentication. Configure PCS/proxy access
logs to redact that credential parameter. Taxonomy stores only the profile key
and credential-free resource identities. Authentication failures retain a failed
operation that can be resumed after replacing the server-side credential.

On the integration page select the AM profile, an allowed authority and the key
`scenario-pcs`. **External repository identity must exactly equal `base-uri`**;
leave external configuration blank. Set a project when importing requirement
elements. Leave the remote resource blank for `sp/` discovery, or enter `qc/`.
Projected/filtered queries are rejected so a partial property list cannot silently
replace an existing object. Read the preview, inspect losses and decide each change;
then apply with a rationale. A changed collection produces `REMOTE_STALE`: cancel
that preview and fetch a fresh one. Already accepted operations replay without a
second read or another model mutation.

The reader follows an advertised AM query and every `oslc:nextPage`, bounded to
20 pages and 16 MiB total including discovery. It uses the common scoped HTTP/DNS
policy, rejects redirects, foreign endpoints, paging loops and credential reflection.
A failed page yields no partial preview. The collection fingerprint includes the
page identities, content and ETags. It is checked by reading again before apply;
it is **not an atomic PCS snapshot or conditional remote write guarantee**. Page
exhaustion never authorizes deletion of missing objects.

Version 1 imports package/element properties, descriptions, GUIDs and package
hierarchy, including requirement elements. A single inline stereotype is read
from the documented nested `ss:stereotypename/ss:name` RDF shape. Multiple or
unrecognized structured stereotypes produce a loss and require explicit remapping
before an element can be applied; no arbitrary canonical type is chosen. Connectors, tags, attributes, operations
and diagrams are not fetched; these exclusions appear in the loss report. XMI
remains the broader semantic exchange route. AM advertises no file export or live
write capability, and its selection validator is independent of publication.

## Remaining product acceptance and live writes

Sparx documents an AM-specific POST update endpoint and a model login token,
including token transport in GET query parameters or POST RDF. These differ from
the generic OSLC RM transport. The reviewed vendor update documentation does not
establish atomic expected-version writes or safe idempotent creation. A preflight
GET followed by unconditional POST cannot provide the issue's concurrency guarantee.
The shared conditional publication, item-level recovery and Push/Synchronize engine
is implemented and tested with a genuine test-only HTTP contract. Actual PCS
create/update/delete remain disabled pending a proven PCS contract or a Sparx-side
conditional adapter. The optional SBPI client design below is not an executed plugin.

Real EA acceptance must test native export → EA import → rename/move/tag/connector
edit → EA export → reviewed Taxonomy apply, including diagram preservation. Record
the evidence described in `docs/qa/sparx-compatibility.json`; do not change its
status to passed from synthetic fixture results.

References: [EA XMI exchange](https://sparxsystems.com/enterprise_architect_user_guide/17.2/model_exchange/importexport.html),
[OSLC AM capabilities](https://sparxsystems.com/enterprise_architect_user_guide/17.2/the_model_repository/info_accessed_via_oslcam.html),
[EA update protocol](https://sparxsystems.com/enterprise_architect_user_guide/17.2/the_model_repository/oslc_upd_resources.html),
[authentication](https://sparxsystems.com/enterprise_architect_user_guide/17.2/the_model_repository/oslc_user_cred.html),
[GUID prefixes](https://sparxsystems.com/enterprise_architect_user_guide/17.2/the_model_repository/guid_prefix_tables.html).

## Explicit version 2 semantic features

Choose `sparx-xmi-2.1@2` or `sparx-oslc-am-2.0@2` when creating a new connection.
The profile ID remains unchanged; version is a separate immutable value. An API
creation request without `profileVersion` selects `1`. Existing connections and
frozen reviews continue to dispatch their exact stored version.

Both v2 transports use one semantic assembler and the same EA GUID identities.
The fixtures are **synthetic contract fixtures, not EA exports or PCS captures**.
Native package editing and explicit requirement endpoint projection are available
as described in [native review](#native-version-2-review). Feature preservation
does not imply native UML authoring or live publication.

| V2 construct | Canonical representation | Preservation and review |
|---|---|---|
| Tagged value (`tv_`, `attv_`, `optv_`) | `FEATURE`, `tagged-value`, stable GUID, owner, name/value | Duplicate names remain distinct features; no owner value wins. Unique names also project to `tag:<name>`. |
| Attribute (`at_`) / `ownedAttribute` | `FEATURE`, `attribute` | Owner element, optional bounded position, scalar datatype/scope/default/multiplicity fields |
| Operation (`op_`) / `ownedOperation` | `FEATURE`, `operation` | Owner element, optional position and declared operation fields |
| Parameter (`pr_`) / `ownedParameter` | `FEATURE`, `parameter` | Owner operation, position, direction, datatype/default fields |
| Reified dynamic AM connector (`lt_`) | Same directed `Relation` meaning as XMI | Identical reports deduplicate; conflicting same-GUID reports fail. Native type rules still apply. |
| Endpoint outside queried roots | `FEATURE`, `external-connector`, preserved-only | Explicit `SPARX_AM_ENDPOINT_OUTSIDE_SCOPE`; no native relation or deletion inference |
| Unknown RDF property | `attribute:<predicate>` or `extensions.rdf:<predicate>` | `PRESERVED_EXTENSION`; linked/structured values stay bounded evidence and are never fetched |

The v2 XMI writer emits supported attributes, operations, parameters and
identity-bearing tags. A declared `evidence` extension retains remaining canonical
properties for this fixture profile; this is **not** a claim that EA preserves
Taxonomy extensions. Non-consumed feature-detail properties, including stereotypes,
remain in bounded evidence with `PRESERVED_EXTENSION` losses. Unsupported feature
children and external connectors cannot be silently delivered as a lossy XMI
feature. Reject those items before file export. Unauthored connector-end attributes
and subtrees receive connector/field-specific unsupported losses before delivery;
source/target identities and direction retain their existing meaning.

AM v2 exhausts root queries and every connector/tag/attribute/operation/parameter
collection, including attribute and operation tags. Traversal derives fixed paths
from validated kind-specific IDs. Every page uses the secured PCS transport;
arbitrary RDF links never become requests. All collections share these limits:

| Aggregate bound | Limit |
|---|---:|
| Enriched package/element roots | 250 |
| Pages in one collection | 20 |
| HTTP responses, including discovery | 1,024 |
| Response bytes, including discovery | 16 MiB |
| RDF statements | 100,000 |
| Objects | 10,000 |
| Properties per RDF object | 128 |
| Stereotypes per object | 32 |
| Successful read deadline | 30 seconds |

Any failed page or exceeded bound fails the complete fetch and leaves a durable
failed operation. The v2 fingerprint covers each endpoint kind, owner GUID,
sanitized URI, ETag and body hash, including discovery and feature pages. Reviewed
apply repeats the read, so changed features reject an otherwise unchanged-root
preview with `REMOTE_STALE`. Collection exhaustion is neither atomic nor an
authoritative deletion scope: AM v2 always returns `completeScope=false` and
`EXHAUSTED_COLLECTIONS_NOT_ATOMIC_OR_AUTHORITATIVE`.

## Native version 2 review

Version 2 projects packages into neutral native packages with stable IDs and EA
GUID mappings. Native package rename/move/placement edits appear in XMI delivery;
version 1 connections retain their original evidence-only package behavior.
Incomplete incoming scopes retain unmentioned native siblings. Requirement package
membership remains evidence (`SPARX_REQUIREMENT_PACKAGE_PRESERVED_ONLY`).

The review's **Native endpoint projection** chooses `ARCHITECTURE_RELATION`,
`REQUIREMENT_MAPPING`, or `PRESERVE_ONLY`. Source/target lists use durable native
identities supplied by the exact-state endpoint-options API, after direction
normalization. Requirement mappings require an explicit choice. Package endpoints,
requirement pairs and bidirectional connectors require preserve-only review or
rejection. Invalid mappings report `SPARX_ENDPOINT_KIND_UNMAPPED`,
`SPARX_ENDPOINT_MAPPING_REQUIRED` or `SPARX_DIRECTION_UNMAPPED` before native writes.

For example, a review includes:

```json
{"endpoints":{"change-id":{"sourceInternalIdentity":"PROJECT__REQ-1","targetInternalIdentity":"arch-reader","projection":"REQUIREMENT_MAPPING","canonicalType":null}}}
```

The pure complete plan resolves the exact `x-project-key`/`x-requirement-key` pair,
preserves existing canonical IDs and rejects sanitizer collisions with
`REQUIREMENT_IDENTITY_MISMATCH`. Requirement database writes join the transaction;
the real portfolio contribution precedes typed mapping commands and the final local
semantic journal. An analysis-owned mapping causes
`REQUIREMENT_MAPPING_OWNERSHIP_CONFLICT`. Old review JSON can omit `endpoints`.
The application and browser walkthrough uses contract fixtures; EA/PCS product
compatibility remains **NOT_EXECUTED**.

Endpoint choices confirm the exact normalized connector ends. Even same-kind retargeting to another native object is rejected with `SPARX_ENDPOINT_KIND_UNMAPPED`; projection/type choices remain supported. This keeps native meaning aligned with retained and exported endpoint evidence.

### Native package and endpoint controls

The native editor's package panel uses the existing preview, rationale and apply
workflow; a button does not bypass review. The empty package selection starts a
new package. Reload restores saved native package state.

| English control | German control | Behavior |
|---|---|---|
| Preview change | Änderung vorschauen | Previews package creation or title/description edits. |
| Preview deletion | Löschung vorschauen | Previews deletion of the selected package; native structural constraints still apply. |
| Move selected package | Ausgewähltes Paket verschieben | Previews placement under the selected parent at the requested sibling position. |
| Place selected element | Ausgewähltes Element zuordnen | Previews placing the selected native element under the selected parent package. |
| Detach selected element | Ausgewähltes Element lösen | Previews removal of package membership, retaining the element itself. |

In integration review, **Native endpoint projection / Native Endpunktprojektion**
and the source/target selects choose the supported native representation and exact
normalized identities. They are review fields, not immediate writes. Requirement
mapping and preserve-only rules are described above; changing a selection cannot
retarget an imported connector to an unrelated native object.

## Conditional publication and recovery

The shared application now supports reviewed **Push** (Taxonomy → external tool)
and **Synchronize** (reviewed changes in both directions). Availability is decided
by the server for the exact connector/profile version, provider configuration and
model/package scope. The production Sparx adapter remains disabled for writes
with `PUBLICATION_GUARANTEES_UNVERIFIED`. Filling in a scope or advertising a
capability cannot enable it. The genuine HTTP acceptance provider
`taxonomy-publication-contract-v1` is installed only by test configuration; its
screenshots and results are explicitly **TEST ONLY**, not PCS certification.

Select the model/package resource identity, the provider-defined subset and its
exact expected remote revision. The subset follows the adapter contract (the
fixture uses `all`); it is not an invented digest that the user must calculate.
Preview also freezes the current local revision/checkpoint. Missing exact state
is rejected; an explicitly different branch is rejected before publication effects.

| English control | German control | Behavior |
|---|---|---|
| Check publication availability | Veröffentlichungsmöglichkeit prüfen | Checks the selected scope against server-owned guarantees and authority; displays the concrete denial reason. |
| Preview Push to external tool | Push zum externen Werkzeug prüfen | Creates a directional preview; does not publish. |
| Preview Synchronize | Synchronisierung prüfen | Previews both directions against the frozen local and remote state. |
| Merge independent changes | Unabhängige Änderungen zusammenführen | Uses the merged proposal only when independent changes can be combined safely. |
| Keep local; publish to external tool | Lokal behalten; extern veröffentlichen | Chooses local content for the external target. |
| Take remote into Taxonomy | Externen Stand in Taxonomy übernehmen | Chooses remote content for the local target; available for Synchronize. |
| Skip; leave divergence visible | Überspringen; Abweichung bleibt sichtbar | Makes an explicit exclusion; does not claim complete convergence. |
| Merge visible independent changes | Sichtbare unabhängige Änderungen zusammenführen | Selects merge only for visible, nonconflicting items present on both sides; dependent/deletion choices still require review. |
| Skip visible changes | Sichtbare Änderungen überspringen | Explicitly skips the visible changes. |
| Publish reviewed decisions | Geprüfte Entscheidungen veröffentlichen | Accepts a complete directed review with rationale and freezes its plan before any effect. |
| Resume durable operation | Dauerhaften Vorgang fortsetzen | Resumes the same operation and exact saved requests; edited form values cannot replace the frozen plan. |
| Create linked reconciliation preview | Verknüpfte Abgleichvorschau erstellen | Creates a new linked review from current exact state only after unknown effects are resolved and the server permits it. |
| Cancel preview | Vorschau abbrechen | Cancels only when the server allows cancellation before effects. |
| Open predecessor operation | Vorgängervorgang öffnen | Opens the authorized original operation from a linked reconciliation preview. |

The review displays BASE local/remote values, LOCAL, REMOTE, the MERGED proposal,
changed fields, conflicts, dependencies and deletion requirements. Every changed
item needs an explicit decision; deletion needs a rationale. Requirement and
endpoint controls retain the existing exact normalized-identity/mapping rules.
Keyboard users can reach the labeled selects, review rationale and action buttons.
The operation URL can be reloaded to restore saved decisions, scope, expected
external revision, request fingerprint and item outcomes.

If a publication response or status reload is lost, review controls remain frozen
and the publish button says **Publication status unknown — reload status before
editing**. Use the existing **Refresh / Aktualisieren** button to read the saved
operation. Only a confirmed unaccepted preview allows revised bulk choices or
rationale; an accepted operation retains its saved review and uses **Resume durable
operation**. Opening another preview never submits the first preview's review.

A partial or ambiguous HTTP outcome is not a success. The page separately shows
acknowledged, unknown, remaining, stale, unattempted and proven-no-effect items.
Retry resolves unknown outcomes using durable receipt lookup and the same key;
it never starts a fresh operation silently. All selected writes can be acknowledged
while skipped divergence still prevents full synchronization. The local Git
checkpoint, last pull OBSERVATION and verified COMMON checkpoint are distinct.
COMMON is recorded only after full-scope remote verification, acknowledged effects,
completed local Git and an unchanged exact local state.

After a local edit, a no-effect item is resolved only when every SEND for that
item has its own saved no-effect response. Once all items are resolved, a linked
reconciliation preview is available. If an older
SEND remains uncertain, the reservation stays held and **Resume durable operation**
only looks up receipts; a repeated nonterminal receipt ends that invocation.
An authoritative terminal receipt can resolve that uncertainty. The old frozen
plan is never sent again after local movement. Receipt failure codes retain their
full validated value; codes longer than 64 characters use the receipt state as the
bounded history/item diagnostic.


### Authenticated API and optional SBPI client design

All paths below are under `/api/integrations/{connection}` and use the existing
authorized repository/workspace context and CSRF protection for session writes.
No credential belongs in a deep link. GET `/operations/{operation}` supplies the
original authorized local context; GET `/operations/{operation}/publication`
supplies bounded durable review, scope, expected revision and recovery state.
These schema-1 fields are additive; raw dispatch requests, claim leases and
credentials are not exposed. Publication does not use `/files` or inbound `/apply`.

| Proposed action from the EA user's viewpoint | Taxonomy direction and actual route |
|---|---|
| Pull from Taxonomy | Taxonomy **Push**: POST `/publication-previews` with mode `PUSH`, review, then POST `/publish`. Requires a server-verified remote provider; unavailable for current PCS. File export remains a separate reviewed download. |
| Push to Taxonomy | Taxonomy **Pull**: POST `/remote-previews` for configured AM retrieval, or multipart POST `/previews` for XMI, followed by explicit reviewed POST `/apply`. |
| Synchronize | POST `/publication-previews` with `SYNCHRONIZE`, then explicit reviewed POST `/publish`. |
| Preview / open conflicts | Open `/integrations?repositoryId=…&workspaceId=…&branch=…&connection=…&operation=…`; review in the existing UI. |
| Resume / reconcile | POST `/operations/{operation}/retry`; when permitted, POST `/operations/{operation}/reconciliation-previews` with new identity and exact state. |
| Open provenance | Authorized operation GET and GET `/operations/{operation}/events`, or the same integration deep link. |

This table is an optional client workflow design, not a compiled or executed SBPI
plugin. Taxonomy works without that plugin. Sparx documents custom integration
plugins and the optional SBPI Examples interfaces; their actual host/SDK must be
used for a real implementation. `GetMenuList` describes navigation, while
`GenericRequest` is reserved: neither establishes an arbitrary menu-action callback.
Notifications must not bypass explicit Taxonomy preview/review.
[Custom integration plugins](https://sparxsystems.com/enterprise_architect_user_guide/17.2/the_model_repository/pcs_integration_plugins_custom_write.html),
[SBPI interface](https://sparxsystems.com/enterprise_architect_user_guide/17.2/the_model_repository/sbpi_integration_plugin_interface.html).

Sparx OSLC supports write operations in principle. Its documented EA update flow
uses RDF/XML **POST** to a dedicated update URL. The existence of those endpoints
does not establish the atomic scope CAS, atomic create absence, durable same-key
idempotency and receipt lookup required here; that is the reason for Taxonomy's
current default denial. No speculative PUT/If-Match implementation is presented
as verified PCS support.
[OSLC AM operations](https://sparxsystems.com/enterprise_architect_user_guide/17.2/the_model_repository/info_accessed_via_oslcam.html),
[EA resource updates](https://sparxsystems.com/enterprise_architect_user_guide/17.2/the_model_repository/oslc_upd_resources.html).

See [completion evidence](../qa/1075-completion-evidence.md) and the separate
[real-product matrix](../qa/sparx-compatibility.json) for executed and unexecuted gates.

### Actual bilingual browser examples

[Open the seven EN/DE capture pairs](../qa/conditional-publication-browser.md) for
native package controls, endpoint projection, directed review, partial UNKNOWN,
durable recovery and enabled reconciliation with a linked successor. These are
controller-inspected bytes from actual CI, explicitly **TEST ONLY**, with exact
source and artifact hashes. They are not EA/PCS product acceptance.
