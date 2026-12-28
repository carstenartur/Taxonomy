# Capability references and review evidence / Referenzen und Prüfnachweise

## Deutsch

Im Variantenvergleich kann neben `current` und `target` ein Katalog mit Name,
Version und maximal 10.000 IDs angegeben werden. Das folgende Beispiel ist
synthetisch. Die Mitgliedschaft bezieht sich ausschließlich auf diese Eingabe.
Es wird kein amtlicher Katalog abgefragt und keine Arbeitskopie geändert.

```json
{
  "catalogue": {"name": "Example", "version": "1", "ids": ["DA-1"]},
  "current": [{"organisation":"A","capability":"Login","service":"Local","owner":"IT","reference":"","prerequisites":[]}],
  "target": [{"organisation":"A","capability":"Login","service":"Recovery","owner":"IT","reference":"DA-2","prerequisites":[]}]
}
```

`POST /api/architecture/capability-comparison` liefert unter `references`
für den Ist-Stand MISSING und für das Ziel UNKNOWN. Mit DA-1 im Ziel ergibt
sich KNOWN. Ohne Katalog ist eine nicht leere ID UNCHECKED.

Die Architekturübersicht enthält zusätzlich `impactPaths.candidates`.
Bei einem 72-stündigen Ausfall der **primären** Identität bleibt die getrennte
Notfallidentität eine zu prüfende Voraussetzung. Beispiel aus openDesk:
REQ-006 ist einem Sendeschritt zugeordnet, W-CHAT unterstützt diesen Schritt
und nutzt W-AUTH. Das ist ein Prüfhinweis, kein Ausfall- oder Betriebsnachweis.
Der Weg wird erst durch ausdrückliche Auswahl der zugehörigen IDs im bestehenden
Prüfverfahren Teil einer Entscheidung. Ein anderer möglicher Weg ersetzt
keinen entfallenen geprüften Weg.

## English

Supply the optional snapshot above with the current and target assignments.
The read-only comparison checks exact ID membership in the supplied edition.
Missing, unchecked, unknown and known references are distinct. No authenticity
or suitability is implied. No snapshot is saved by this endpoint.

The architecture overview lists eligible mappings, direct USES edges, reverse
SUPPORTS edges and reverse SUPPORTS followed by USES. Each candidate contains
the dependency IDs for explicit review. Proposed relations are flagged by
`includesUnacceptedRelation`. Discovery never approves or writes anything.
The existing review command binds the selected blocks and their endpoints.
Unselected alternatives do not replace reviewed evidence. This is a bounded
policy, not arbitrary graph closure. If `truncated` is true the list is
incomplete (at most 2,000 candidates). An empty list cannot prove independence.

## Teilauswahl prüfen / Review selected services

```json
{
  "current": [],
  "target": [
    {"organisation":"A","capability":"Identity","service":"W-AUTH","owner":"IT","reference":"","prerequisites":[]},
    {"organisation":"A","capability":"Chat","service":"W-CHAT","owner":"IT","reference":"","prerequisites":["W-AUTH"]},
    {"organisation":"B","capability":"Delivery","service":"Send","owner":"IT","reference":"","prerequisites":["W-CHAT"]}
  ],
  "selectedServices": ["Send"]
}
```

Diesen synthetischen Auftrag an denselben Vergleichsendpunkt senden.
Unter `selection` steht nur Send in `requested`. W-CHAT ist direkt,
W-AUTH indirekt erforderlich. `missingSelections` enthält beide in
Migrationsreihenfolge. Für gemeinsam genutzte Dienste gelten die
Voraussetzungen aller beteiligten Organisationen. Auch bereits im Ist-Stand
vorhandene Voraussetzungen müssen in der Auswahl ausdrücklich enthalten sein.
Die Prüfung bestätigt keine Betriebsfähigkeit bei einem 72-stündigen
Identitätsausfall. Die Arbeitskopie bleibt unverändert.

Send this synthetic input to the same comparison endpoint. To review a
complete selection, repeat with `["Send","W-CHAT","W-AUTH"]`. The response
orders the requested steps as W-AUTH, W-CHAT, Send. A service reached both
directly and indirectly is listed as direct. `dependencyComplete` checks
only whether all target prerequisites were selected. It grants no approval,
creates no saved proposal and changes no branch. Omit `selectedServices`
for the original full comparison. Empty, duplicate or unknown selections
fail with HTTP 400. An absent, null or blank reference is MISSING.

## Auswirkung zwischen Git-Ständen / Impact between checkpoints

`GET /api/architecture/lifecycle/impact-comparison` compares a single requirement
at two full commit IDs reachable from the selected branch. The optional query
parameters `repositoryId`, `workspaceScopeKey` and `branch` must match the
authenticated context. A different branch cannot be selected through a query.
Use the architecture requirement ID from the lifecycle response, which may
differ from the business key. Use the same authenticated session for both calls.

```sh
# Set BASE, COOKIE_JAR, BEFORE, AFTER and REQUIREMENT_ID for the selected workspace.
curl --fail-with-body --silent --show-error --cookie "$COOKIE_JAR" --get \
  "$BASE/api/architecture/lifecycle/impact-comparison" \
  --data-urlencode "before=$BEFORE" --data-urlencode "after=$AFTER" \
  --data-urlencode "requirementId=$REQUIREMENT_ID"
```

Der Vergleich liest zwei gespeicherte Stände desselben Branches. Die Parameter
`before` und `after` sind vollständige Git-IDs. Bei `requirementId` die ID der
Anforderung im Architekturmodell einsetzen. Eine Anforderung darf in einem
der Stände fehlen. Fehlt sie in beiden, liefert die API HTTP 404.

Im Testfall REQ-006 benötigt der Notfallchat bei einem 72-stündigen Ausfall
der primären Anmeldung eine getrennte Identität. Der zweite Stand entfernt
die geprüfte Beziehung `chat USES emergencyIdentity`. Der Status wechselt von
`COMPLETE` zu `REVIEW_REQUIRED`. Eine unabhängige Änderung am Dashboard
gehört nicht zum Ergebnis. Die Entscheidung für REQ-007 bleibt gültig.

`recordedDependencies` names reviewed inputs. `changedDependencies` reports
which of those inputs are stale. `paths.candidates` lists possible paths,
including unreviewed ones. `modelChanges` contains the semantic before/after
diff of the related elements, mappings and relationships from either side.
A truncated path search can omit additional changes. The response may contain
model text and should be handled like the source model. This read-only
comparison does not select, transfer or apply changes across branches.

## Targeted checks / Gezielte Tests

```sh
./mvnw -B -pl taxonomy-dsl,taxonomy-architecture,taxonomy-app -am test \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dtest=CapabilityMigrationTest,CapabilityComparisonTest,RequirementRealizationTest,RequirementImpactPathsTest,ArchitectureLifecycleServiceTest
```

The synthetic review tests exercise a changed and an unrelated path. They do
not establish operational availability for 72 hours or perform a branch transfer.
