# Progressive catalogue analysis

The interactive requirement preview searches every depth of the selected retained catalogue. It can display a provisional architecture before a generative model is called. Its detailed action starts a bounded candidate review that bypasses the historical top-down relevance scoring pass.

Administrators can also [prepare additional evidence-backed catalogue relationships](PREPARED_CATALOGUE_RELATIONS.md). Preview reuses those hypotheses for bounded candidate expansion and shows their original evidence; detailed analysis grounds them in the current requirement.

## Using the preview

Enable **Live preview while typing** below the primary analysis commands in the Analyze page, select the required sub-taxonomies, and enter the requirement. Opening **Live architecture** enables the same mode; closing it or switching the control off stops the preview. The mode is off by default.

Choose **Tree**, **Graph** or **Layers** to inspect the same provisional model. Graph is the initial view; Layers remains available if the diagram runtime is unavailable. Switching views does not issue another analysis request. Tree includes unscored ancestor paths. Graph and Layers contain substantive component candidates; the graph shows recorded and prepared typed relationships between those candidates.

Selecting a graph relationship opens its source, decision status, rationale, conditions and literal catalogue evidence. A dashed line denotes a prepared-only hypothesis. Recorded and prepared assertions for the same directed relationship share one line with both evidence entries. Explicit bidirectional assertions have arrows at both endpoints. Prepared-only candidates retain an absent local score; neither local match scores nor unreviewed catalogue hypotheses imply an assessed requirement contribution.

Space, Enter, sentence-ending punctuation and paste refresh the local preview immediately, without the ordinary input debounce. Other edits, including deletion, update after a 300 ms pause. A 150 ms minimum between actual preview starts coalesces rapid input to its latest value; repeated trailing whitespace does not repeat an unchanged request. Intermediate IME composition text is withheld until composition commits. These are scheduling intervals, not a promise that retrieval and rendering finish within that time.

Shared title terms are shown separately as vocabulary associations. While the same-context text changes, the selected view stays visible with an updating notice; its old assessed labels and import/detail actions immediately lose authority. Caret position, tree scroll and surviving graph positions, selection and zoom are preserved. A successful zero-match response clears the graph contents and selection but retains its viewport for subsequent matches. Empty text, closing the preview, or changing the account, project, model or selected roots clears the previous display.

An immutable, source-bound projection drives all three views. Hidden graph updates wait until Graph is selected, and graph selection remains local to the preview. The existing diagram renderer limits the visible graph to 80 nodes and reports omissions; the layer view retains the complete admitted component set. Saved analysis, editor, matrices and exports continue to use their existing model authority.

Typing uses the local catalogue preview and does not invoke a generative model. Its response time still depends on source readiness, optional embedding inference and transport. Opening an empty preview starts preparation before the first requirement is submitted.

Select a generative provider for **Refine architecture**. The optional **Automatically refine after a pause** control is unchecked by default. When enabled, it waits 1.5 seconds after a successful current preview and checks provider availability before starting. An embedding-only `LOCAL_ONNX` provider cannot perform this review. A configured vLLM endpoint can use the existing `CUSTOM_OPENAI` transport.

Changing text or selection invalidates the preview-owned operation. An unchanged generated candidate result can be replaced by a later opted-in review; manually edited scores, reasons, and node assessments remain protected. Imported results without a matching saved execution do not authorize replacement.

## What is prepared and reused

| Prepared data | Identity and reuse |
| --- | --- |
| Parsed hierarchy and overlay semantics | Verified retained workbook and overlay digests; the parsed immutable hierarchy is reused |
| Bilingual lexical index | Retained catalogue generation and catalogue definition; all depths are indexed |
| ONNX document vectors | Same immutable catalogue documents and embedding model identity; optional persistent vector directory |
| Query vectors | Bounded to 16 texts per cached generation and partitioned by repository, workspace, branch, parent commit, and exact model digest |
| Typed catalogue relationships | Retained workbook or applied CSV, including original provenance and status |
| Project relationship adjacency | Exact selected TaxDSL revision and model digest, including unpublished and historical models |
| Prepared catalogue hypotheses | Exact bilingual endpoint/context and definition fingerprints, model and preparation policy; durable pair outcomes reused only when compatible |

A warm lookup still verifies the retained input availability, byte lengths, and digests. Cached catalogue content does not substitute for authorization or an exact source binding.

Lexical and complete semantic rankings are combined with reciprocal rank fusion before per-root truncation. Navigation wrappers cannot consume component slots. If embedding preparation is disabled, still running, or fails, lexical retrieval remains available. No ancestor needs a positive model assessment before a deeper node can become a candidate.

The existing embedding configuration controls local inference independently of the chat provider:

```properties
TAXONOMY_EMBEDDING_ENABLED=true
TAXONOMY_EMBEDDING_MODEL_DIR=/models/multilingual-minilm
TAXONOMY_EMBEDDING_MODEL_PROFILE=MULTILINGUAL_MINILM_L12
TAXONOMY_PREVIEW_VECTOR_DIRECTORY=/data/preview-vectors
```

The model directory must contain the artifacts required by the existing embedding service. Downloads remain disabled unless explicitly enabled through its existing configuration. Lexical preview works without these settings. Opening an empty preview can prepare the catalogue and start document-vector warmup before requirement text is submitted.

## API and evidence contract

`POST /api/analysis/preview/prepare` prepares the selected catalogue without requirement text. `POST /api/analysis/preview` returns `CATALOGUE_LEXICAL` or `CATALOGUE_HYBRID`, the admitted source revision, at most 12 substantive matches per root, their unscored ancestor paths, vocabulary `associations`, and recorded typed `relationships`.

For the existing analysis endpoint, `candidateReview: true` explicitly requests candidate review and requires `expectedCatalogueRevision`. The preview action supplies these along with the exact selected commit or semantic revision. A revision pin without the flag retains the historical hierarchical analysis contract. Clients cannot submit an authoritative candidate cohort: the server captures it from the exact retained catalogue.

Admission selects up to 16 candidates per selected root, with a bounded total cohort. It records the ordered IDs, retrieval method, and catalogue revision in the command and durable continuation. This shortlist can differ from the displayed preview, including if embeddings finish warming before admission. Retries retain the admitted list.

Historical detailed results use policy `candidate-review-v1`:

- A supported contribution must have validated requirement evidence from the source protocol.
- An explicit clarification stays open.
- A returned rejection is distinct from a candidate that received no valid answer.
- Search scores do not become assessed relevance scores. Path ancestors receive no invented numeric assessment.

`TAXONOMIES_ONLY` reviews source contributions without scheduling relationship-target work. `FULL` routes the admitted substantive target candidates through the existing relationship proposal and verification protocol. Selected-root limits apply to result trees, target grants, cancellation, and resumed results. Changing the root selection requires a new candidate review. An explicit source-only to FULL extension retains settled contributions and only reoffers the unresolved original subset.

The existing distributed machinery still persists prerequisite root tasks, but candidate mode avoids provider calls for hierarchical scoring. Existing cancellation, prompt budgets, checkpoint validation, and provider concurrency controls remain in force.

## Live review evidence and hybrid search

The operation monitor can carry a display-only `relationProgress.review` for the admitted candidate review. It contains source assessments and verified directed findings. It omits whole entries beyond 32 KiB per section and sets `truncated`. The current operation owns this projection. A final report replaces the interim evidence and can contain additional findings. The UI intersects both endpoints with the visible candidates. Incoming findings reverse the graph direction while keeping evidence bound to its original participant. The preview does not save these intermediate changes.

Hybrid search keeps the original rank when another hit also points to a direct hit. The shared `RelationNeighborhood` contract accepts one to five search hits and returns at most 256 links. It reads one extra record to flag truncation. An unavailable or inconsistent source clears indirect hits.

- `GET /api/relations/neighbors` checks the Git branch before and after the read. An aggregate validates the checkpoint count and row integrity across the branch. Only the selected neighbourhood is materialized in Java. All subsequent requests pin the first verified commit.
- `GET /api/relations/workspace-neighbors` takes the exact semantic revision. It uses the admission path, retained catalogue, project overrides and profile restrictions of the live preview. Batches must agree on the repository, workspace, branch, revision, model hash and catalogue. A shared Git parent alone cannot identify a draft.

The inspector uses the same indexed catalogue conditions and applicability records in interim and completed reviews. Keep both language variants in the same order. A relationship may qualify for the conditions view through these records alone. The 32 KiB relationship budget includes the checks, references and quotes.

### Extending assessment and recovery

Keep the existing public entry points for page actions. They compose the following components in `taxonomy-app/src/main/resources/static/js/core`. Choose the component that owns the change.

| Change | Owner | Invariant |
| --- | --- | --- |
| Calculate relevance, combine a batch or replace an assessment | `taxonomy-score-state.js` | Each instance works on its supplied state without the DOM. Validate the entire batch, including derived product scores, before changing evidence. |
| Start, resume or replace an operation | `taxonomy-analysis-execution.js` | Validate the saved input and source before switching observers. Late responses cannot update the new selection. |
| Present an interim or final assessment | `taxonomy-analysis-result.js`, `taxonomy-score-view.js`, `taxonomy-analysis-log.js` | New and reattached runs share the same progress projection. Only a final response updates the accepted assessment. |
| Add a display for assessed relationships | `taxonomy-assessment-view.js`, `taxonomy-assessment-reports.js`, `taxonomy-assessment-relations.js` | Bind commands and report visibility to the target draft. Clearing a report in one view leaves its source and other views intact. |
| Change live review behavior | `taxonomy-preview-query.js`, `taxonomy-preview-review.js`, `taxonomy-preview-refinement.js` | Keep catalogue identity, provisional decisions and scheduling separate from the preview view and workspace adapter. |
| Change progress or reconnection | `taxonomy-progress-*.js`, `taxonomy-recovery-*.js` | Detaching an observer ends its local reads. Only explicit cancellation asks the server to stop work. Adoption checks the workspace, source and local edits before using the shared score state. |

To test scoring without a page, instantiate `TaxonomyScoreState.create(state)` with a catalogue in `state.taxonomyData`. Use `begin()` for a new operation. For a continuation, keep the source and pass `true` as the second argument to `projectProgress(snapshot, accumulate)`. A complete snapshot also invalidates scores that disappeared. Apply the server result through `acceptResult(result, request)` after the caller validates ownership. The same transition is used for journal retrieval.

The page loads score state before starting the asynchronous session loader. The loader can fetch progress and recovery helpers concurrently while preserving execution order. Update the script groups in `.github/scripts/analysis-module-fixture.mjs` when adding a dependency. Run the following checks from the repository root.

```sh
node --test .github/scripts/analysis-session-startup.test.mjs .github/scripts/product-score-streaming.test.mjs \
  .github/scripts/analysis-cluster-recovery.test.mjs .github/scripts/analysis-recovery.test.mjs \
  .github/scripts/analysis-live-progress.test.mjs taxonomy-app/src/test/js/ux-state-recovery.cjs
```

### Extending a graph view

Use `TaxonomyPreviewModel.create` for catalogue candidates or `fromRankedHits` for a search list. Each returns immutable elements and directed relationships. Use `edgeKey` for deduplication and `hitKind` for classification. The latter distinguishes a scoreless direct hit from a neighbour.

The built-in profiles are `live`, `hybrid`, `analysis` and `explorer`. For another candidate source, pass a profile created by `TaxonomyImpactMap.candidateProfile`. This example displays a reference code as an additional reason.

```javascript
const profile = TaxonomyImpactMap.candidateProfile({
    reasons: node => [[referenceLabel, node.id]]
});
const view = TaxonomyArchitecturePreview.graph(host, {profile});
view.present(model, {sourceKey: revisionKey, fitIfUnchanged: true});
```

Keep the same view while results arrive. A change to the source key resets the camera and selection. Call `view.destroy()` when leaving the surface. The shared `fragments` view accepts a target and an optional source-selection callback so that read-only pages can render the same workflow evidence.

### Reusing the view outside the analysis panel

Choose the smallest part that meets the caller’s needs. The two data modules can run without a document, D3 or an active analysis session.

| Input | Reusable API | Responsibility |
|---|---|---|
| Saved architecture | `TaxonomyArchitectureProjection.projectArchitecture(view, options)` | Project the visible elements, directed links, anchors and layers. Use `hotspots` and `swimlanes` on this projection for extra detail. An absent score stays unknown and a recorded zero stays visible. |
| Graph data | `TaxonomyImpactMapModel.create({translate, hitKind, responsibleUnit})` | Select `candidate`, `analysis` or `explorer`. Call the adapter’s `project` for both initial data and updates. A diagram owns its layout slots. |
| Grouped preview link | `TaxonomyRelationshipEvidence.create(translate)` | Use `summary(edge)` for a short hint and `render(parent, edge)` for the full evidence. |
| List of preview links | `TaxonomyRelationshipEvidence.disclosures(host, {translate, label, include})` | Call `present(view)` on each snapshot. A directed link keeps its disclosure and keyboard focus while the content changes. A different source or text version resets the list. Call `clear()` on teardown. |

Keep a single grouped edge per direction and relation type. A reverse finding must produce its own row. The text view keeps hypotheses with no recorded or reviewed link in the dedicated preparation section, where readers can request project review. The browser fixtures use the same script order as the application and exercise the text view without the diagram scripts.

## Recorded relationships and limits

Both endpoints of a preview relationship must be matching substantive components within the selected taxonomies. Direction, compatibility rules, profile exclusions, source provenance, and decision status are preserved. A project rejection suppresses the corresponding catalogue assertion in that exact preview.

The bundled catalogue has 37 root-to-root CSV seeds and no workbook relation sheet. Those seeds do not establish leaf-to-leaf links. Recorded component links appear when an imported catalogue or the selected project model records them explicitly; absent links are not synthesized from shared terms. The separate prepared-hypothesis channel can suggest further component relationships from prior catalogue assessments. Both channels are available without a generative call during preview. Requirement-specific validation and discovery during FULL review remain model work.

The source protocol currently supplies functional contribution evidence. It does not implement every quality and constraint dimension of the richer requirement-node assessment model. Candidate review is not evidence that the whole selected taxonomy has been exhaustively assessed. The ordinary Analyze action retains its separate hierarchical strategy.

See [the verification and latency record](../testing/progressive-catalogue-analysis.md) for measured local performance and the limits of the exercised model transport.

## Source passage retrieval and scheduling

New candidate admissions record `CandidateCohort.retrievalPlan` and use
`candidate-review-v2/source-passages-v1`. Whole-source retrieval remains the
first query. Up to sixteen exact, nonblank source passages receive additional
local retrieval queries. Longer sources use evenly spaced passages including
the first and last; the frozen plan records the full passage count and every
queried UTF-16 span. Repeated exact queries share a run-local retrieval result,
but their separate source occurrences remain recorded. These navigation units
are not extracted functional obligations.

Each selected taxonomy retains its existing sixteen substantive-candidate
limit. At least one quarter of direct slots is reserved for whole-source
leaders, with remaining direct slots filled in passage rounds. Scores from
different queries are not treated as calibrated evidence. Existing prepared
relation expansion and project rejection checks still run on the resulting
cohort. The recorded query references contain only candidates that survived
that final admission. Ancestors are display context, never scored candidates.
No generative model request is added by this retrieval phase.

A standalone statement that explicitly defers a delivery method or file format remains
an open decision in the report. The retained catalogue omits such wording from lexical
and vector retrieval. An isolated deferred choice records its original source span and
an empty candidate list. The complete requirement still reaches the review model.
For example, a published table can lead the reviewer to tabular analysis while the
publication format remains open.

The full original source hash and exact passage boundaries are rechecked before
execution. Recovery and relations extensions preserve the recorded query plan;
a changed source cannot reuse it. Older cohorts omit the field and keep their
original serialized identity and scheduling policy.

For new cohorts, relation work balances uniquely attributable source passages
within the existing fair turns for sources. Prepared relation leads retain
their priority, and a promising concrete relationship is independently verified
before another unstarted route expands. Repeated, missing and cross-passage
quotes stay unclassified. The ordering neither changes route legality nor
establishes functional completeness. Existing checkpoints prevent accepted
concrete questions from being billed twice. Budget, cancellation and remaining
frontier evidence retain their original meaning.

## Reproduce the source inventory and curate another fragment

From the repository root, run the inventory against the English publication. Supply the digest of the workbook you intend to review.

```sh
./mvnw -q -pl taxonomy-tooling compile
java -Xmx128m -cp taxonomy-tooling/target/classes com.taxonomy.tooling.TaxonomyTooling \
  inventory-catalogue-sources taxonomy-knowledge/src/main/resources/data/C3_Taxonomy_Catalogue_25AUG2025.xlsx \
  6b19743eff1487a76ea3e5b788d90831ba1705da31790cf58f2d69a979b14130 > catalogue-sources.json
```

Each entry includes its worksheet, original row, catalogue code, UUID, title, state, source and reference. The two frequency maps count trimmed labels. The entries retain the cell wording. The August 2025 English edition has 2,564 catalogue rows. Both fields are present on 226 rows, only Source on 304 and only Reference on 271. The remaining 1,763 rows record neither. Use the [pilot crosswalk](../testing/fragment-reuse/source-pilots/workbook-crosswalk.json) to trace a pattern back to a physical row and distinguish its named publication, a later edition and supplementary guidance.

For a new publication, verify its edition and section, paraphrase the relevant design statement in both languages and bind it to a locally observable role. Record a project-specific question for decisions the publication leaves to the implementing organization. Add the pattern in a new fragment edition, then exercise a complete requirement, a missing prerequisite and a similar but unrelated text. The [source-pilot dossier](../testing/fragment-reuse/source-pilots/README.md) records the controls for v3.

## Grounded catalogue search and independent duty review

The preview indexes reviewed English and German aliases, usage phrases and a small
external reference branch from `/data/catalogue-search-vocabulary-v3.json`.
Each entry is bound to the workbook digest, catalogue definition, node UUID,
title and root. An external reference matches its local host candidate once,
irrespective of the number of matching child functions. The OAIS Ingest
crosswalk uses CCSDS 650.0-M-3 (December 2024), figure 4-2. Its entries help
find CR-1004 in the 25 August 2025 C3 publication. The exported architecture
continues to identify the admitted C3 node. See the offline
[workbook comparison procedure](INFORMATION_PRODUCT_OVERLAY.md) for inspecting
a more detailed C3 workbook on its own terms.

Profiles from `source-duty-candidates-v5` onward compact oversized requests. If a single target exceeds its wire budget, its navigation or verification
request uses shorter built-in instructions. The requirement, catalogue descriptions including ancestors, proposed claims,
phase instructions and response schema stay intact. A genuinely oversized input remains an explicit budget gap.
Earlier profiles keep their original envelopes on replay.

New reviews record `source-duty-candidates-v6`. An exact contribution quote can connect two
consecutive passages, for instance dispatch of a document and its signed receipt. When both
passages supply words to the unique quote and the frozen plan covers every passage, the
review orders already eligible targets by their best place in either passage's list.
Equal ranks retain cohort order. Quotes spanning more than two passages and ambiguous
occurrences keep the original cohort order. Navigation and independent verification
still use the complete original, their existing call budget and admissible directions.

Profiles v4 and v5 use the ranking for a single passage containing the unique quote;
cross-passage quotes keep cohort order. Earlier policies retain identifier-ordered target
batches. Older analyses retain their admitted policy on continuation.

The `source-duty-candidates-v3` and v4 profiles share source context. A source batch can transmit its
identical ancestor text once, retaining each candidate's complete description
and remaining ancestor text. Admitted counterparts that rank highly for the
same source passages receive priority in the handoff directory. The request
reserves room for the source wording within the configured prompt and schema
limit. Every relationship still requires independent navigation and verification.
Older reviews retain the source prompts and evidence keys of their recorded policy.

The `source-duty-candidates-v2` retrieval policy keeps
conditional clauses with their consequences and can split coordinated actions
when there are distinct predicate cues. If a bounded duty index cannot cover
the input, the passage strategy covers the full text. The complete requirement
always occupies a retrieval lane. The fast preview runs additional duty
queries against lexical postings while the initial whole-text query retains
hybrid retrieval when available. Candidate admission retains per-query methods,
original UTF-16 ranges and surviving candidate IDs. Earlier plans reopen
with their original segmentation.

Independent review attaches up to two short, verbatim wording suggestions per
offered node together with its catalogue scope when available. The model must
check the full original, including actor, condition and polarity, before
declaring an obligation. Hints are omitted when the wire envelope has no
remaining space. The task fits within the existing model exchange. Only
verified evidence enters the architecture.

The frozen bilingual retrieval benchmark in
`CatalogueVocabularyBenchmark` records per-root ranks and interleaved warm
timings. Its held-out strings cover asset tracking, archive ingest, repair requests,
German compounds and unrelated controls. Use the full catalogue and
report positive retrieval and irrelevant matches separately.

For an unknown German compound of 8 to 48 letters, the lexical index can use two
complete indexed stems of at least four letters each, optionally joined by a linking
‘s’. A node qualifies only if both stems occur in its German title or description.
A whole-word posting or curated search cue takes precedence. A compound contributes
at most 55% of its query weight, including when several decompositions reach the same
node. The lookup uses the existing postings and supplies a retrieval lead.

## Fachablauf aus dem Originaltext

Quellregister ab Version 7 enthalten bei erkannten Formulierungen eine eigene
`sourceProcessReview`. Sie ist auch bei null C3-Elementen in der Belegansicht
und im HTML- und Word-Entscheidungsbericht verfügbar. Bei einer ausgewählten
Teilansicht bezieht sie sich auf die gesamte ursprüngliche Anforderung.
Alle Fundstellen verwenden UTF-16-Positionen mit exklusivem Ende, bezogen auf
denselben Quellhash wie das Register.

Die Sicht gliedert explizit eingeleitete Bedingungen in Voraussetzung und Folge.
Ein unmittelbar folgender Satz mit „Andernfalls“ oder „Otherwise“ verweist auf
die vorherige eindeutig gegliederte Bedingung. Eine dazwischenliegende Aussage
oder eine verschachtelte Bedingung lässt den Bezug offen. Eine einfache aktive
Versandaussage kann Absender, Übergabeverb, Adressat und Gegenstand im
Originalwortlaut ausweisen. Der Adressat ist das im Text genannte Ziel. Eine
Klassifikation als Person, Organisation oder technische Komponente benötigt
eigene Belege.

Die Nummerierung bezeichnet die Textreihenfolge. Pfade, Ausführungsreihenfolge,
Implementierung und Vollständigkeit sind fachlich zu prüfen. Die Sicht erzeugt
keine Elemente, Kanten oder Erfüllungsurteile im Katalogmodell. Sie erkennt
begrenzte deutsche und englische Satzformen. Bei überlangen Einzelsätzen oder
nach 128 Einträgen zeigt die Ansicht die Zahl der noch manuell zu prüfenden
Sätze an. Frühere Quellregister behalten ihre ursprüngliche Darstellung.
