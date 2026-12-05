# Public administration references

On the Analyze page, **Administrative sources** selects an immutable edition. The default is Off. Open **Browse sources by administrative level** to see each source under its administrative level, scheme and kind. An element can appear under more than one level. Open an element for its external identifier, authority, jurisdiction, version, responsibilities and source link. Selecting a revision adds separate matching references to the live preview and full analysis. For a published ADMBw profile these remain external evidence. The selected authority, C3 ranking, generated elements and allowed connector directions continue to govern the model.

## Downloading references for a saved requirement

In a project requirement, open the saved analysis and export its decision report. HTML and Word include **Administrative sources for the requirement**. JSON records the edition and the references under `administrativeReferences`. CSV and XLSX include one `administrative_context` row for the selected edition and one `administrative_source` row per saved match. Each entry identifies its scheme, external identifier, source version and original URI. These references belong to the complete requirement even when the report covers selected C3 roots. A selected edition with zero matches appears explicitly. Historical analyses without a selected edition retain their original report shape. All five exports read the sources stored with the snapshot.

## Contents of bundled-1

The edition includes 15 records. The Hannover room enquiry identifies municipal service 1283. Its source describes how the facility checks an enquiry and concludes a rental agreement. A synthetic requirement for queue priority, cancellation or a waiting list retains its own rules. The Niedersachsen 2027 Produktrahmen is a municipal *budget classification* issued at state level. Six named functional components belong to the five D-Stack basic services in IT Planning Council decision B-2026/40-IT. FITKO supplies an ArchiMate reference architecture. CPSV-AP and EIRA provide European vocabulary and architecture references. Four further records project factual identifiers and metadata from the FIM Portal.

| Source | Official publication |
| --- | --- |
| Municipal service | [Landeshauptstadt Hannover, Raumanfrage](https://hannover.gov.de/buergerservice/dienstleistungen/raumanfrage-in-einer-stadtteilkultureinrichtung-1283-0.html?myMedium=1) |
| State budget classification | [Landesamt für Statistik Niedersachsen, Haushaltsjahr 2027](https://www.statistik.niedersachsen.de/startseite/themen/finanzen_steuern_personal/finanzen_in_niedersachsen/kommunale_haushaltssystematik_in_niedersachsen/kommunale-haushaltssystematik-in-niedersachsen-87725.html) |
| Federal and state reference architecture | [B-2026/40-IT, 25 November 2026](https://www.it-planungsrat.de/beschluss/b-2026-40-it) · [FITKO, 25 September 2025](https://docs.fitko.de/fit/fit-referenz/dokumentation_refarc/inanspruchnahme/archimate_inanspruchnahme/) |
| EU vocabulary and architecture | [CPSV-AP](https://interoperable-europe.ec.europa.eu/collection/semic-support-centre/solution/core-vocabularies/core-public-service-vocabulary-application-profile) · [EIRA 7.0.0](https://interoperable-europe.ec.europa.eu/collection/interoperability-architecture-solutions/solution/eira/release/700) |

The Authentifizierung row has a project-authored `skos:relatedMatch` proposal to the 25 August 2025 C3 workbook's *Authentication Services*, CR-1006. The source record carries its rationale, target UUID, workbook SHA-256 and mapping edition. Review this as a correspondence between vocabularies. Its target is the exact identified upstream workbook. The catalogue does not automatically apply a correspondence to project-specific C3 variants. Source publication and an editorial mapping have separate authorities.

## Import and replay

An architect can download a FIM Portal JSON file and import it while a private writable workspace and branch are selected. **Import into selected private workspace** sends the file as bytes, retains the input hash and returns an immutable revision. Select the corresponding FIM option for preview or full analysis. Imports merge the supplied records into the workspace's administrative collection. They supplement the bundled edition and override its FIM entries by scheme and external key. Opening an older revision restores its former source metadata. Refresh the catalogue browser to list up to 50 recent import revisions for the selected workspace branch. Older exact pins are accepted by the API. The analysis service performs the match offline. For an uploaded file, the source URI identifies the corresponding official endpoint and the SHA-256 identifies the bytes submitted by the workspace user. Confirming the publisher of those bytes requires checking the source release separately.

Supported upstream representations are the JSON objects or `items` pages of these three published endpoints. The bundled examples are small factual projections of the JSON retrieved on 5 December 2026. Their source hashes refer to the original received response.

| FIM kind | Example | Captured SHA-256 |
| --- | --- | --- |
| Service, regulation at federal level with state or municipal implementation | [Wohngeld Feststellung 99107023037000](https://fimportal.de/api/v1/leistung-steckbriefe/99107023037000) | `b4dde5bd8b4e5358bbe33878022e1c21272e80e4c862af9d22a6de4c2d067eba` |
| Service, federal regulation and execution | [Reisepass Ausstellung im Ausland 99085001012012](https://fimportal.de/api/v1/leistung-steckbriefe/99085001012012) | `f54743b1b6253fdd012eaf6f2d39cb3a82fb63677b1092aa8af42bd045d04117` |
| Process, version, detail and jurisdiction identify the original | [Abmeldung Abholung Bioabfälle, MV](https://fimportal.de/api/v0/processes/99001056070000/01.00.00/101/13) | `8a4be678bfc7da041ed96f724abfab95b078db6c55e60e0995a827c9c324c95f` |
| Reusable field in the Baukasten namespace | [F00000000008, version 1.3.0](https://fimportal.de/api/v1/fields/F00000000008/1.3.0) | `38cfe95c1cb3df5535d8b344d558e037b900b920756c1756d74692845656d238` |

Classification follows the published [FIM type semantics](https://docs.fitko.de/fim/docs/leistungen_neu/fachkonzept/leistungstypisierung/) and [release codes](https://docs.fitko.de/fim/docs/leistungen_neu/klickpfad/erlaeuterungen/status-katalogeintrag/). Released codes 4–6 can match. Drafts, retired entries, pending deletions, records carrying successors and explicitly superseded process/field versions are available for inspection. For FIM types without a competence assertion, the record carries its original type and leaves the authority roles empty. The importer accepts up to 200 records per page, 2 MiB per file, and 1,000 distinct workspace records total. Unknown formats, ambiguous duplicates, backwards versions and conflicting heads fail atomically.

Authenticated API clients use `GET /api/analysis/administrative-catalogues` for the available heads and `GET /api/analysis/administrative-catalogues/{revision}` for the typed records. Post the original JSON bytes to `/api/integrations/fim/administrative-catalogues?expectedHead=...` with `Content-Type: application/json` and the selected repository/workspace/branch. Reading requires `architecture:read`. Writing requires `integration:import`, a writable private workspace and, for browser sessions, a CSRF token. A technical administrator role alone cannot import.
The first import uses 40 zeroes as the expected head. Source commits use an independent Git ref. The architecture branch, its history and its DSL content receive no import commits.

This is a bounded reference collection. The third parties' original texts, graphical models, administrative databases and workbooks retain their publishers' terms. The edition links to the official publications and carries factual projections and project-authored search terms. FITKO's [architecture documentation](https://docs.fitko.de/fit/fit-referenz/dokumentation_refarc/inanspruchnahme/archimate_inanspruchnahme/) specifies CC BY 4.0 for that site unless indicated otherwise. Upstream FIM schemas and access information are available through the [Portal OpenAPI document](https://fimportal.de/openapi.json) and [FITKO FIM data-source documentation](https://docs.fitko.de/fim/docs/quer/fimportal/fim_portal_sources/). This edition asserts no blanket licence for third-party texts or uploaded files.

## Browser verification

On a disposable local installation, sign in with an account that can run analysis, import integrations and create a private working copy of the selected repository. Open Analyze in a fresh private workspace. Expand the source browser and choose a JSON input under **FIM Portal JSON**. The following two sample files are supplied in `taxonomy-knowledge/src/main/resources/catalogue/administration/`.

1. Import `fim-99107023037000.json` and then `fim-process.json`. Each successful submission selects its newly returned revision.
2. Reload the page, expand the source browser, and choose the earlier revision. Enable live preview and enter `Wohngeld 99107023037000`. The sources section displays the service from that exact edition.
3. Compare the process entry across the two editions. The earlier edition retains the source hash of the bundled full response. The later edition records the hash of the exact input file.
4. Switch to a different private working copy. Its source selector loads that copy's available revisions. Requesting the first workspace's import pin there returns HTTP 404.

The Chromium smoke test exercises this flow using the visible file input, import button, dropdown and live preview. From the project root, run `node .github/scripts/administrative-fim-import-pilot.mjs` with `TAXONOMY_QA_BASE_URL`, `TAXONOMY_QA_USER` and `TAXONOMY_QA_PASSWORD` set for the local test installation. If needed, point `CHROMIUM_EXECUTABLE` to an installed Chromium binary. The test creates a private working copy and reports the two observed revisions.
