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

The [stdio protocol](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports)
uses JSON-RPC messages, one per line. After initialization, call `tools/list`.
The adapter only issues GET requests against the existing architecture lifecycle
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

Search is literal. Impact covers recorded realization dependencies only. An empty
list cannot establish independence. No model is called. No full model diff,
semantic retrieval, general validation, preparation or application of changes is
offered. The adapter returns at most 50 rows per list and reports truncation.

Die Suche ist eine Textsuche. Die Prüfung umfasst gespeicherte Nachweise. Eine
leere Liste belegt keine Unabhängigkeit. Es gibt keinen schreibenden Zugriff,
keine semantische Suche und keine vollständige Modelldifferenz.

## Tests

```sh
node --test tools/taxonomy-mcp/session.test.mjs tools/taxonomy-mcp/stdio.test.mjs
```

These tests use a simulated reader and a loopback HTTP fixture with a real stdio child process. They do not prove a live
client connection, server permissions, or provider behavior. / Die Tests
verwenden simulierte Antworten und ersetzen keine Prüfung am echten Server.
