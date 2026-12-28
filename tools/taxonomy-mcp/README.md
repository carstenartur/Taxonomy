# Read-only Taxonomy MCP adapter / Lesender MCP-Zugang

## English

Start one local stdio process per trusted user, repository, workspace and branch.
Requires Node.js 22+ and a Taxonomy instance with portfolio enabled and HTTP
Basic authentication. Use a dedicated least-privilege account. Inject the
password into the child process from the operator's secret store. Never put
credentials into prompts, source control, arguments, URLs or shared settings.
Run only with trusted clients and providers allowed to see the returned data.

Configure the client to run `node` with the absolute path to `stdio.mjs`.
Set the environment below for that process only. Copy the exact scope fields
from the selected lifecycle response. HTTPS is required except on literal
loopback. Redirects fail closed. There is no shared session or response cache.

| Environment | Meaning / Bedeutung |
| --- | --- |
| TAXONOMY_URL | Application root / Basisadresse, e.g. http://127.0.0.1:8080/ |
| TAXONOMY_ACTOR | Basic login and exact context.actor / Benutzerkennung |
| TAXONOMY_PASSWORD | Private credential / Zugangsdaten aus dem Secret Store |
| TAXONOMY_REPOSITORY | context.repositoryId |
| TAXONOMY_WORKSPACE | context.workspaceScopeKey |
| TAXONOMY_BRANCH | context.branch |
| TAXONOMY_ENABLE_PREVIEW | Optional, `1` enables preview / Nur `1` aktiviert die Vorschau |

The [stdio protocol](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports)
uses JSON-RPC messages, one per line. After initialization, call `tools/list`.
By default the adapter only issues GET requests against the existing architecture lifecycle
endpoint. Taxonomy authorizes each read. A mismatched actor, repository, workspace,
branch or requested commit rejects the entire result, including a partial comparison.

## Deutsch

Je Benutzer und Arbeitskopie einen eigenen Prozess konfigurieren. Die Zugangsdaten
gehören ausschließlich in die geschützte Umgebung des Prozesses. Die Werkzeuge
lesen den bereits gewählten Stand. Keine Modelländerung oder Freigabe ist möglich.

Beispiel mit einem importierten openDesk-Modell / Example with an imported openDesk model:

1. `architectureContext` — verify the revision / Stand prüfen.
2. `searchRequirements` with `{"query":"REQ-006"}` — verify the imported ID / ID kontrollieren.
3. `searchComponents` with `{"query":"W-AUTH"}` — locate emergency identity / Notfallidentität suchen.
4. `reviewImpact` with `{"requirementId":"REQ-006"}` — inspect recorded evidence / gespeicherte Abhängigkeiten prüfen.
5. `reviewFindings` — review incomplete or stale states / offene Prüfungen anzeigen.
6. `compareCheckpoints` — supply two reachable full commit IDs as `before` and `after`.
   Compare requirement text, version and review state / Text, Version und Prüfstatus vergleichen.

Search is literal. Impact distinguishes recorded evidence from candidate paths. An empty
list cannot establish independence. No model is called. No full model diff,
semantic retrieval, general validation or application of changes is
offered. The adapter returns at most 50 rows per list and reports truncation.

Die Suche ist eine Textsuche. Die Prüfung umfasst gespeicherte Nachweise. Eine
leere Liste belegt keine Unabhängigkeit. Es gibt keinen schreibenden Zugriff,
keine semantische Suche und keine vollständige Modelldifferenz.

## Git review / Git-Prüfung

`compareCheckpoints` accepts only historical read-only Git snapshots. A live
workspace at the same commit is rejected. Each changed requirement can carry
an `evidence` delta. `added` and `removed` identify changes to the reviewed
dependency set. `updated` indicates a different recorded hash for the same ID.
`staleBefore` and `staleAfter` list the dependencies that Taxonomy considered
outdated at each checkpoint. A changed dependency may require another review
even when the requirement text is identical.

Beispiel für openDesk mit zwei gespeicherten Prüfständen

1. Im ersten Stand ist `relation:chat USES auth` geprüft. Im zweiten Stand
   hat die Prüfung diese Beziehung durch `relation:backup USES auth` ersetzt.
2. Beide Commit-IDs als `before` und `after` übergeben. Bei unverändertem
   Text und Prüfstatus zeigt `evidence.removed` den früheren Nachweis und
   `evidence.added` den neuen. Dies beschreibt die Prüfung. Beide Beziehungen
   können weiterhin im Modell existieren.
3. `reviewImpact` zeigt die aktuell geprüften IDs in `recorded` und veraltete
   Nachweise in `changed`. Liefert der Server zusätzlich `impactPaths`,
   erscheinen mögliche Pfade getrennt in `candidatePaths`. Ein Pfad mit
   `includesUnacceptedRelation` enthält mindestens eine unbestätigte Beziehung.

Candidate paths never count as a decision. With older servers,
`candidatePaths.available` is false. When `truncated` is true the server
or adapter limited the list. The total counts only candidates received for
that requirement. An empty or partial result cannot rule out impact.

## Optional preview / Optionale Vorschau

With `TAXONOMY_ENABLE_PREVIEW=1`, a seventh tool checks the live lifecycle
view and sends one authenticated POST to
`/api/architecture/editor/change-sets/preview` with the exact revision in
`If-Match`. This requires edit permission on a clean, checkpointed workspace.
The endpoint validates the proposed element, directed relationship and mapping
without saving them. No MCP tool approves, applies or publishes a change.

Bei aktivierter Vorschau liest der Adapter den aktuellen Stand erneut.
Nur mit Bearbeitungsrecht und ohne ausstehende Änderungen kann die Vorschau
einen neuen Baustein mit einem vorhandenen verbinden und einer Anforderung
zuordnen. Der Server prüft den Vorschlag. Das Modell bleibt unverändert.

Example tool arguments / Beispiel für `prepareArchitectureChange`

```json
{
  "baseCommit": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
  "revision": 7,
  "requirementId": "REQ-1",
  "evidenceQuote": "Emergency chat",
  "elementId": "chat",
  "elementType": "Component",
  "title": "Emergency channel",
  "existingElement": "element:system",
  "direction": "fromExisting",
  "relationType": "CONTAINS",
  "rationale": "Communication during outages"
}
```

These values are fixtures. Replace the commit and revision with the values from
`architectureContext`, use an exact excerpt from `searchRequirements` and
the full `element:` ID from `searchComponents`. Use `toExisting` for the
reverse direction. The editor decides which links are valid. A returned
fingerprint identifies this preview only. It grants no approval.

Die Beispieldaten durch den aktuellen Commit, die Revision, die Anforderungs-ID,
ein wörtliches Zitat und die vollständige Baustein-ID aus den Suchergebnissen
ersetzen. `fromExisting` führt vom vorhandenen zum neuen Baustein,
`toExisting` in Gegenrichtung. Die Antwort enthält die Anforderungsversion,
den Inhaltshash, den Beleg und drei Ergänzungen mit Vorher- und Nachherwert.
Eine Freigabe oder Übernahme ist damit ausgeschlossen.

## Tests

```sh
node --test tools/taxonomy-mcp/session.test.mjs tools/taxonomy-mcp/stdio.test.mjs
```

These tests use a simulated reader and a loopback HTTP fixture with a real stdio child process. They do not prove a live
client connection, server permissions, or provider behavior. / Die Tests
verwenden simulierte Antworten und ersetzen keine Prüfung am echten Server.

## Maven / JUnit

The JUnit entry point runs the session tests, loopback transport and insecure-origin rejection.
Der reguläre Maven-Testlauf erfasst diese Prüfungen über `JavascriptContractTest`.

```sh
./mvnw -B -pl taxonomy-tooling -am test -Dsurefire.failIfNoSpecifiedTests=false \
  -Dtest=JavascriptSourceOwnershipTest,JavascriptContractTest \
  -Dtaxonomy.javascript.sources=.github/scripts/mcp-architecture.test.mjs
```
