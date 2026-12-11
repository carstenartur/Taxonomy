# Taxonomy Architecture Analyzer — API-Referenz

> **📌 Diese Referenz richtet sich an Entwickler und Integratoren.** Für die tägliche Arbeit
> verwenden Sie die grafische Oberfläche (siehe [Benutzerhandbuch](USER_GUIDE.md)).

Geschützte API-Operationen verwenden die für die Bereitstellung konfigurierte
Authentifizierung. Nur durch unterstützte HTTP-Basic- oder Keycloak-Bearer-Zugangsdaten
authentifizierte Anfragen gelten als zustandslose Protokollaufrufe. Eine wiederhergestellte
Browser-Sitzung behält den CSRF-Schutz für Schreibzugriffe, auch mit einem ignorierten
`Authorization`-Header. `/api/**` ist keine pauschale CSRF-Ausnahme. Konfigurierte Zugangsdaten verwenden;
ein wiederverwendbares Standard-Administratorkennwort existiert nicht.
Profile und Berechtigungen beschreibt [Sicherheit](SECURITY.md).

Interaktive Dokumentation: [`/swagger-ui.html`](http://localhost:8080/swagger-ui.html) (wenn die Anwendung läuft).

> End-to-End-Workflow-Beispiele mit cURL finden Sie unter [cURL-Beispiele für Automatisierung & Integration](CURL_EXAMPLES.md).

---

## Inhaltsverzeichnis

- [Authentifizierung](#authentifizierung)
- [Architektur-Lifecycle](#architecture-lifecycle-api)
- [Analyse](#analyse)
- [Suche](#suche)
- [Graph-Exploration](#graph-exploration)
- [Beziehungen](#beziehungen)
- [Beziehungsvorschläge](#beziehungsvorschläge)
- [Export](#export)
- [Berichte](#berichte)
- [Lückenanalyse & Empfehlungen](#lückenanalyse--empfehlungen)
- [Architektur-DSL](#architektur-dsl)
- [Dokumentimport & Provenienz](#dokumentimport--provenienz)
- [Administration](#administration)
- [Fehlerantworten](#fehlerantworten)

---

## Authentifizierung

Für einen geschützten Endpunkt bei aktiviertem HTTP Basic:

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" http://localhost:8080/api/taxonomy
```

Verwenden Sie das über `TAXONOMY_ADMIN_PASSWORD` konfigurierte Passwort. Bleibt die Variable bei einem lokalen Nicht-Produktionsstart bewusst leer, verwenden Sie das einmalige Passwort aus der eigentümergeschützten Datei, deren Pfad beim Start protokolliert wird. Ein wiederverwendbares Standardpasswort gibt es nicht.

`READER`, `USER` (Analyst), `ARCHITECT` und `ADMIN` werden unabhängig vergeben.
Ein Bearer-Token muss die erforderlichen Rollengruppen **und** alle aufgeführten
OAuth-Scopes der Operation erfüllen. [Sicherheit](SECURITY.md) und
[Swagger UI](http://localhost:8080/swagger-ui.html) beschreiben Berechtigungen und Endpunktanforderungen.

---

<a id="architecture-lifecycle-api"></a>
## Architektur-Lifecycle

Eine Architektur behält ihre Repository-Identität über Projektabschluss und spätere
Projektbeiträge hinweg. Aktueller Anforderungstext, gewählter Architekturstand und
geprüfte Umsetzungsversion bleiben getrennt.

| Methode | Route | Zweck |
|---|---|---|
| GET | `/api/architecture/lifecycle` | Gewählter aktueller Workspace, historische semantische Revision oder Git-Checkpoint mit Umsetzungsstand. |
| GET | `/api/architecture/lifecycle/history` | Begrenzte berechtigte Suche in tatsächlich erreichbarer Git-Ancestry. |
| POST | `/api/architecture/lifecycle/intake-review` | Schreibfreie Kandidatenbewertung vor einer ausdrücklichen Anforderungsentscheidung. |
| POST | `/api/architecture/editor/requirements` | `NEW`, `CHANGE` oder `LINK` mit exakten Eingabe-/Versionsvorbedingungen und Veröffentlichungszustand. |
| POST | `/api/architecture/lifecycle/realizations/preview` | Exakte Textversions-/Abhängigkeitsprüfung vorschauen. |
| POST | `/api/architecture/lifecycle/realizations` | Exakte Prüfung annehmen und checkpointen. |

Die Übersicht akzeptiert `commit` oder semantische `revision`, niemals beide.
Frühere Revisionen und Git-Checkpoints sind schreibgeschützt und ohne Überblendung
durch das heutige Portfolio. Historischer Modelltext ersetzt weder aktuellen
Anforderungskopf noch eingefrorene Analysequelle. Schreibanfragen enthalten exakten
Kontext, stabile Befehlsidentität und `If-Match: "workspace-revision-N"`.
Veröffentlichungszustand prüfen: Ein erhaltener Beitrag mit `CHECKPOINT_PENDING`
oder `RECONCILIATION_REQUIRED` ist kein abgeschlossener Git-Checkpoint.

Der ausdrückliche Editorabgleich verwendet
`/api/architecture/editor/versions/reconciliation/preview` und `/accept`, beide POST,
mit vollständigen `LOCAL`-/`INCOMING`-Blockentscheidungen und erneut geprüftem
Ergebnis. Portfolio-Invarianten gelten weiterhin; Git-Auslassungen löschen keine
unveränderliche Fachhistorie. Der vollständige
[Lifecycle-/Intake-/Historienvertrag](PROJECT_PORTFOLIO_API.md#architecture-lifecycle-api)
und [Abgleichvertrag](PROJECT_PORTFOLIO_API.md#editor-version-reconciliation-api)
beschreiben DTOs, Berechtigung, Wiederholung, Abdeckung und Wiederherstellung.
Siehe den [Benutzerablauf](PROJECT_REQUIREMENT_PORTFOLIO.md#architecture-lifecycle).

## Analyse

### Taxonomie-Knoten gegen eine Anforderung bewerten

```
POST /api/analyze
```

**Anfrage:**

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/analyze \
  -H "Content-Type: application/json" \
  -d '{"businessText": "Provide integrated communication services for hospital staff", "includeArchitectureView": true}'
```

**Antwort (200):**

```json
{
  "scores": { "CP-1023": 92, "CO-1011": 88, "CR-1047": 81 },
  "reasons": { "CP-1023": "Directly relevant to communications capability" },
  "architectureView": {
    "layers": [ ... ],
    "relations": [ ... ]
  }
}
```

| Parameter | Typ | Erforderlich | Beschreibung |
|---|---|---|---|
| `businessText` | string | ✅ | Freitext-Anforderung zur Analyse |
| `includeArchitectureView` | boolean | — | Architekturansicht generieren (Standard: false) |
| `maxArchitectureNodes` | integer | aktuelle Einstellung `limits.max-architecture-nodes` | Maximale Anzahl von Knoten in der Architekturansicht; ein expliziter Request-Wert überschreibt die aktuelle Laufzeiteinstellung |

### Streaming-Analyse (Server-Sent Events)

```
GET /api/analyze-stream?businessText=voice+communications
```

Gibt Echtzeit-Fortschrittsereignisse als SSE zurück. Jedes Ereignis enthält Teilbewertungen.

### Echtzeit-Vorschau und Erläuterung

`POST /api/analysis/preview` liest den ausgewählten gespeicherten Katalog und liefert lokale Kandidaten mit ihren
Vorfahrenpfaden, aufgezeichneten Beziehungen und wirksamen Organisationszuordnungen (`nodes[].responsibility`). Die
Zuordnung enthält `unitId`, `name` und `sourceId`; bei einer geerbten Zuordnung bezeichnet `sourceId` den zuweisenden
Vorfahren. Lokale Trefferwerte sind keine LLM-Bewertungen. `POST /api/analysis/preview/prepare` bereitet dieselbe Quelle
ohne Anforderungstext vor.

`POST /api/analysis/preview/justify` fordert eine LLM-Erläuterung für ein angezeigtes Element an, ohne den ganzen Katalog
zu durchlaufen. Wie die Vorschau erfordert der Aufruf das Analyserecht und den ausgewählten Repository-, Workspace- und
Branch-Kontext. Der JSON-Body enthält `preview` (die ursprüngliche Vorschauanfrage mit `businessText`, `taxonomyRoots`,
`expectedCommit` und/oder `expectedSemanticRevision`), `nodeCode`, `expectedCatalogueRevision`, optional `provider` und
`analysisLanguage` (`de` oder `en`). Der Server liest den vollständigen Vorfahrenpfad aus genau dieser Generation und
prüft den Modellstand nach der Erzeugung erneut. Die Antwort enthält `nodeCode` und `justification` sowie
`Cache-Control: no-store`; eine ungültige Quelle oder Knotenkennung ergibt 400, ein geänderter Stand 409 und ein
fehlgeschlagener Modellaufruf 502; ein nicht verfügbarer Katalogstand ergibt 503. Die Erläuterung vergibt keine numerische Relevanz und speichert keine bestätigte
Architekturentscheidung. Bei einer Text- oder Quellenänderung verwirft die Oberfläche die Erläuterung. Prozentzahlen im
Echtzeit- und Prüfbaum bezeichnen ausdrücklich berechnete Anteile lokaler Treffergewichte oder dokumentierter Beiträge.

### Begründung eines bereits bewerteten Blatts

```
POST /api/justify-leaf
```

Generiert eine natürlichsprachliche Erklärung, warum ein bestimmter Blattknoten die jeweilige Bewertung erhalten hat.

**Anfrage:**

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/justify-leaf \
  -H "Content-Type: application/json" \
  -d '{"nodeCode": "CR-1047", "businessText": "Secure voice communications", "scores": {"CR-1047": 87}}'
```

---

## Suche

Volltext-, semantische, hybride und Ähnlichkeitssuche lesen den gemeinsamen Referenzkatalog. Erfolgreiche Antworten liefern `X-Taxonomy-Source-Scope: GLOBAL_REFERENCE` und eine ETag für das Ergebnis. Der gemeinsame Knotenindex und die Ähnlichkeitsabfrage verwenden den englischen Katalognamen und die Beschreibung. Die Graphsuche auf einem ausgewählten Branch verwendet dessen eigene Vektoren mit Relationskontext. Beim Upgrade baut der reguläre Start der lokalen ONNX-Indizierung die gemeinsamen Vektoren mit der neuen Kennung des Eingabeformats auf.

### Volltextsuche

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/search?q=voice+communications&maxResults=20"
```

### Semantische Suche (erfordert aktivierte Embeddings)

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/search/semantic?q=secure+communications&maxResults=20"
```

### Hybride Suche (Reciprocal Rank Fusion)

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/search/hybrid?q=voice+communications&maxResults=20"
```

### Graph-semantische Suche

Für einen Branch mit projizierten Beziehungen verwendet die Graph-Suche dessen veröffentlichte Vektorgeneration für Knoten und Beziehungen. Das Objekt `source` nennt Repository, Arbeitskopie, Branch, Git-Commit, Lesemodell der Beziehungen und Vektorquelle. Für `BRANCH_GENERATION` enthält es außerdem die Generations-ID, den Quellschlüssel und den Schlüssel des Embedding-Modells. Eine nachweislich leere Projektion verwendet den globalen Knotenindex und liefert leere Beziehungsstatistiken. Der primäre Standardbranch kann im Migrationsbetrieb auch seine bestehende Beziehungsquelle verwenden.

`GET /api/search/graph/readiness` prüft den ausgewählten Index für dasselbe Repository, dieselbe Arbeitskopie und denselben Branch. Die optionale vollständige `commitId` bindet die Suchanfrage an die erwartete aktuelle Revision. Eine veraltete Commit-ID oder eine mehrdeutige Repository-Auswahl führt zu HTTP 409. Ist der Index für eine Suche mit angeforderten Treffern nicht verfügbar, antwortet der Server mit HTTP 503. Erfolgreiche Antworten liefern den aktuellen Commit in `X-Taxonomy-Commit` und einen `ETag` für bedingte Lesezugriffe.

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/search/graph?q=communications&maxResults=20&repositoryId=${TAXONOMY_REPOSITORY_ID}&workspaceId=&branch=main"
```

### Ähnliche Knoten finden

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/search/similar/CR-1047?topK=5"
```

---

## Graph-Exploration

Jede Anfrage an `/api/graph/*` benötigt ein autorisiertes `repositoryId`, `branch`, eine vollständige 40-stellige `commitId` und ein ausdrückliches `workspaceId`. Eine leere Workspace-Angabe wählt den zentralen Kontext. `TAXONOMY_REPOSITORY_ID` und `TAXONOMY_MODEL_COMMIT` aus dem gespeicherten Modell im Editor bzw. der Lifecycle-API übernehmen; die Beispiele verwenden dessen Branch `main`.

Antworten nennen unter `evidence` die genaue Version, Datenquelle, Abfrageregel, Vollständigkeit und wirksamen Grenzen. Ein fehlender Pfad gilt nur innerhalb dieser Auswahl. Veraltete oder nicht bereite Projektionen führen zu einem Fehler statt zu einem erfolgreichen leeren Ergebnis. Siehe [Graphnachweise](../architecture/graph-query-evidence.md).

### Upstream-Nachbarn

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/graph/node/CR-1047/upstream?repositoryId=${TAXONOMY_REPOSITORY_ID}&workspaceId=&branch=main&commitId=${TAXONOMY_MODEL_COMMIT}&maxHops=2"
```

**Antwort (200):**

Die Antwort enthält `originNodeCode`, `direction`, `maxHops`, `neighbors`, `traversedRelationships`, Anzahlen, Hinweise und `evidence`. Knoten und Beziehungen behalten ihre Herkunft. Die APQC-Hierarchie liefert `{nodes, evidence}` im selben Kontext. Bei angereicherter Ausfallanalyse kann `riskScore` ohne Anforderungsnachweise null sein; dies bedeutet kein Nullrisiko.

### Downstream-Nachbarn

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/graph/node/CR-1047/downstream?repositoryId=${TAXONOMY_REPOSITORY_ID}&workspaceId=&branch=main&commitId=${TAXONOMY_MODEL_COMMIT}&maxHops=2"
```

### Ausfallwirkungsanalyse

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/graph/node/CR-1047/failure-impact?repositoryId=${TAXONOMY_REPOSITORY_ID}&workspaceId=&branch=main&commitId=${TAXONOMY_MODEL_COMMIT}&maxHops=3"
```

### Anforderungswirkungsanalyse

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST "http://localhost:8080/api/graph/impact?repositoryId=${TAXONOMY_REPOSITORY_ID}&workspaceId=&branch=main&commitId=${TAXONOMY_MODEL_COMMIT}" \
  -H "Content-Type: application/json" \
  -d '{"scores": {"CR-1047": 87, "CP-1023": 92}, "businessText": "Secure voice", "maxHops": 2}'
```

---

## Beziehungen

### Alle Beziehungen auflisten

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/relations"
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/relations?type=REALIZES"
```

### Beziehungen für einen Knoten abrufen

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/node/CP-1023/relations"
```

### Beziehung erstellen (erfordert ARCHITECT-Rolle)

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/relations \
  -H "Content-Type: application/json" \
  -d '{"sourceCode": "CP-1023", "targetCode": "CR-1047", "relationType": "REALIZES"}'
```

### Beziehung löschen (erfordert ARCHITECT-Rolle)

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X DELETE http://localhost:8080/api/relations/42
```

---

## Beziehungsvorschläge

### KI-Vorschläge generieren

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/proposals/propose \
  -H "Content-Type: application/json" \
  -d '{"sourceCode": "CR-1047", "relationType": "SUPPORTS"}'
```

### Ausstehende Vorschläge auflisten

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/proposals/pending"
```

### Akzeptieren / Ablehnen / Zurücksetzen

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/proposals/42/accept
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/proposals/42/reject
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/proposals/42/revert
```

### Massenaktion

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/proposals/bulk \
  -H "Content-Type: application/json" \
  -d '{"ids": [42, 43, 44], "action": "ACCEPT"}'
```

---

## Export

Die drei folgenden textbasierten Endpunkte benötigen `businessText` und können eine Analyse auslösen. Für eine bereits angezeigte Arbeitsarchitektur senden Sie das vollständige Objekt `RequirementArchitectureView` an `POST /api/diagram/current/{formatId}`. Für einen gespeicherten Analyse-Snapshot liefert `GET /api/projects/{projectId}/architecture-workbench/{snapshotId}.archimate.zip` die ArchiMate-Datei zusammen mit Profil und Verlustbericht. [Architekturexporte](FEATURE_MATRIX.md#unterstützungsgrenze-der-architekturexporte)

### ArchiMate-XML

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/diagram/archimate \
  -H "Content-Type: application/json" \
  -d '{"businessText": "Das Portal zeigt den Wasserstand für den gewählten Ort."}' \
  -o architecture.xml
```

### Visio (.vsdx)

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/diagram/visio \
  -H "Content-Type: application/json" \
  -d '{"businessText": "Das Portal zeigt den Wasserstand für den gewählten Ort."}' \
  -o architecture.vsdx
```

### Mermaid

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/diagram/mermaid \
  -H "Content-Type: application/json" \
  -d '{"businessText": "Das Portal zeigt den Wasserstand für den gewählten Ort."}'
```

### JSON (Analyse speichern/laden)

```bash
# Exportieren
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/scores/export \
  -H "Content-Type: application/json" \
  -d '{"requirement": "Secure voice comms", "scores": {"CP-1023": 92}}'

# Importieren
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/scores/import \
  -H "Content-Type: application/json" \
  -d @saved-analysis.json
```

---

## Berichte

> 💡 **GUI:** Klicken Sie auf die Export-Buttons (**📄 Markdown**, **🌐 HTML**, **📋 DOCX**) in der Architekturansicht.

Analyseergebnisse als formatierte Berichte exportieren:

```bash
# Markdown
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/report/markdown \
  -H "Content-Type: application/json" \
  -d '{"scores": {"CP-1023": 92}, "businessText": "Secure voice comms", "minScore": 50}'

# HTML
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/report/html ...

# DOCX
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/report/docx ... -o report.docx

# JSON
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/report/json ...
```

---

## Lückenanalyse & Empfehlungen

### Lückenanalyse

Profile mit `GET /api/gap/profiles` abrufen und die gewählte ID samt genauer Version senden. `compatibility` definiert keine fachlichen Pflichten; `service-support` ist eine ausdrücklich zu wählende fachliche Annahme. `evidenceCompleteness` bleibt `INCOMPLETE`, solange das gewählte Modell die für dieses Profil benötigten akzeptierten Nachweise nicht vollständig enthält.

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST "http://localhost:8080/api/gap/analyze?repositoryId=${TAXONOMY_REPOSITORY_ID}&workspaceId=&branch=main&commitId=${TAXONOMY_MODEL_COMMIT}" \
  -H "Content-Type: application/json" \
  -d '{"profileId":"service-support","profileVersion":"1.0.0","evidenceCompleteness":"INCOMPLETE","businessText":"Secure voice"}'
```

**Antwort:** Prüfprofil, Modellherkunft und `judgments` mit `SATISFIED`, `VIOLATED` oder `INCONCLUSIVE`. `totalGaps` zählt ausschließlich verletzte Pflichten. Null Verletzungen oder ein leeres Profil belegen keine vollständige Architektur. Siehe [Prüfprofile](../architecture/obligation-profiles.md).

### Empfehlungen

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST "http://localhost:8080/api/recommend?repositoryId=${TAXONOMY_REPOSITORY_ID}&workspaceId=&branch=main&commitId=${TAXONOMY_MODEL_COMMIT}" \
  -H "Content-Type: application/json" \
  -d '{"profileId":"service-support","profileVersion":"1.0.0","evidenceCompleteness":"INCOMPLETE","scores":{"CO-1056":88,"CR-1047":81},"businessText":"Satellite communications"}'
```

**Antwort:** Trennt `matchedElements` (gewichtete Treffer), `acceptedElements` (Elemente des gewählten Modells), `proposedElements` und `suggestedRelations`. Das nullable `meanRelevance` beschreibt eine Rangfolgestatistik, keine Architekturqualität. Vorschläge zu verletzten Pflichten bevorzugen geeignete vorhandene Modellelemente.

### Mustererkennung

Wie bei der Lückenanalyse ist die genaue gespeicherte Modellversion auszuwählen.
Die Erkennung verwendet deren deklarierte Elementtypen und akzeptierte Beziehungen;
Relevanzwerte wählen lediglich die Startknoten.

```bash
# Für einen einzelnen Knoten
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/patterns/detect?nodeCode=CP-1023&repositoryId=${TAXONOMY_REPOSITORY_ID}&workspaceId=&branch=main&commitId=${TAXONOMY_MODEL_COMMIT}"

# Für bewertete Knoten
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST "http://localhost:8080/api/patterns/detect?repositoryId=${TAXONOMY_REPOSITORY_ID}&workspaceId=&branch=main&commitId=${TAXONOMY_MODEL_COMMIT}" \
  -H "Content-Type: application/json" \
  -d '{"scores": {"CP-1023": 92, "CO-1011": 88}, "minScore": 50}'
```

**Antwort:** `evidence` bindet das genaue Modell, die Vorlagenversion, die
Relevanzschwelle und die begrenzte Vollständigkeit. `patternCoverage` ist null,
wenn keine anwendbare Vorlage ausgewertet wurde. Ein fehlendes Muster ist keine
fachliche Pflicht. Siehe [Modellnachweise](../architecture/graph-query-evidence.md#pattern-detection-uses-the-same-source-boundary).

---

## Architektur-DSL

### Aktuelle Architektur als DSL-Text exportieren

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/dsl/export"
```

### DSL-Text committen (erfordert ARCHITECT-Rolle)

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST "http://localhost:8080/api/dsl/commit?branch=draft&message=initial+architecture" \
  -H "Content-Type: text/plain" \
  -d 'meta { language: "taxdsl"; version: "2.0"; namespace: "example"; }
element CP-1023 type Capability { title: "CIS Capabilities"; }
relation CR-1011 SUPPORTS BP-1327 { status: proposed; }'
```

### Commit-Verlauf anzeigen

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/dsl/history?branch=draft"
```

### Diff zwischen Commits

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/dsl/diff/semantic/{beforeId}/{afterId}"
```

### Branch und Merge

```bash
# Branch erstellen
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST "http://localhost:8080/api/dsl/branches?name=review&fromBranch=draft"

# Zusammenführen
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST "http://localhost:8080/api/dsl/merge?fromBranch=review&intoBranch=accepted"
```

---

## Dokumentimport & Provenienz

PDF/DOCX-Dokumente hochladen und Anforderungen mit Quell-Provenienz-Tracking extrahieren.
Für die vollständige Feature-Beschreibung siehe [Dokumentimport](DOCUMENT_IMPORT.md).

### Dokument hochladen und parsen

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/documents/upload \
  -F "file=@vorschrift.pdf"
```

**Antwort (200):**

```json
{
  "title": "vorschrift.pdf",
  "format": "PDF",
  "pageCount": 12,
  "sections": [
    { "heading": "§1 Geltungsbereich", "content": "Diese Vorschrift gilt für..." },
    { "heading": "§2 Anforderungen", "content": "Das System soll..." }
  ],
  "candidates": [
    { "text": "Das System soll sichere Authentifizierung bereitstellen", "section": "§2 Anforderungen" }
  ]
}
```

Maximale Upload-Größe: 50 MB. Unterstützte Formate: PDF, DOCX.

### KI-gestützte Anforderungsextraktion

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/documents/extract-ai \
  -H "Content-Type: application/json" \
  -d '{"documentText": "Das System soll...", "title": "vorschrift.pdf"}'
```

Nutzt das konfigurierte LLM, um Anforderungen aus dem Dokumenttext zu identifizieren und zu strukturieren.

### Direkte Vorschriften-zu-Architektur-Zuordnung

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/documents/map-regulation \
  -H "Content-Type: application/json" \
  -d '{"documentText": "Das System soll...", "title": "VV Digitale Anträge"}'
```

Ordnet Vorschrifteninhalte direkt per KI-Analyse den Taxonomie-Knoten zu.

### Extrahierte Kandidaten bestätigen

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" -X POST http://localhost:8080/api/documents/confirm-candidates \
  -H "Content-Type: application/json" \
  -d '{"sourceTitle": "vorschrift.pdf", "sourceType": "REGULATION", "candidates": [{"text": "Sichere Authentifizierung", "section": "§2"}]}'
```

Verknüpft ausgewählte Anforderungskandidaten mit dem Quell-Provenienz-Modell.

### Quellartefakte auflisten

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/provenance/sources"
```

Gibt alle registrierten Quellartefakte zurück (hochgeladene Dokumente, Vorschriften usw.).

### Provenienz-Links für eine Anforderung abrufen

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/provenance/links/REQ-001"
```

Gibt alle Provenienz-Links zurück, die eine Anforderung mit ihren Quellartefakten verbinden.

---

## Administration

### Systemstatus

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/ai-status"
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/status/startup"
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/embedding/status"
```

### LLM-Diagnose (nur ADMIN)

```bash
curl -u "admin:${TAXONOMY_ADMIN_PASSWORD}" "http://localhost:8080/api/diagnostics"
```

---

## Fehlerantworten

| HTTP-Code | Bedeutung | Häufige Ursache |
|---|---|---|
| `200` | Erfolg | — |
| `400` | Ungültige Anfrage | Fehlender oder leerer `businessText`, ungültiger Knotencode |
| `401` | Nicht autorisiert | Fehlende oder falsche Anmeldedaten |
| `403` | Verboten | Unzureichende Rolle (z. B. USER versucht, eine Beziehung zu löschen) |
| `404` | Nicht gefunden | Ungültiger Knotencode oder Vorschlags-ID |
| `423` | Gesperrt | Zu viele fehlgeschlagene Anmeldeversuche — IP ist vorübergehend gesperrt |
| `429` | Zu viele Anfragen | Eingehendes LLM-Kontingent der stabilen authentifizierten Identität überschritten; nach dem Intervall aus `Retry-After` erneut versuchen |
| `503` | Dienst nicht verfügbar | Taxonomie wird noch geladen — `/api/status/startup` abfragen |
| `500` | Serverfehler | LLM-Timeout, Export-E/A-Fehler |

---

## Benutzerverwaltung (nur Admin)

Alle Benutzerverwaltungs-Endpunkte erfordern `ROLE_ADMIN` und verwenden HTTP-Basic-Authentifizierung.

### Benutzer auflisten

```bash
curl -u admin:password http://localhost:8080/api/admin/users
```

**Antwort:**
```json
[
  {
    "id": 1,
    "username": "admin",
    "displayName": "Administrator",
    "email": null,
    "enabled": true,
    "roles": ["ROLE_ADMIN", "ROLE_ARCHITECT", "ROLE_USER"]
  }
]
```

### Benutzer erstellen

```bash
curl -u admin:password -X POST http://localhost:8080/api/admin/users \
  -H "Content-Type: application/json" \
  -d '{"username":"alice","password":"securepass123","roles":["USER","ARCHITECT"],"displayName":"Alice","email":"alice@example.com"}'
```

### Benutzer aktualisieren

```bash
curl -u admin:password -X PUT http://localhost:8080/api/admin/users/2 \
  -H "Content-Type: application/json" \
  -d '{"displayName":"Alice Updated","roles":["USER","ARCHITECT","ADMIN"]}'
```

### Benutzerpasswort ändern

```bash
curl -u admin:password -X PUT http://localhost:8080/api/admin/users/2/password \
  -H "Content-Type: application/json" \
  -d '{"password":"newpass123"}'
```

### Benutzer deaktivieren (Soft Delete)

```bash
curl -u admin:password -X DELETE http://localhost:8080/api/admin/users/2
```

> **Sicherheitshinweis:** Der letzte verbleibende Admin-Benutzer kann nicht deaktiviert werden. Ein Versuch, dies zu tun, gibt HTTP 400 zurück.

---

## Workspace-Verwaltung

Alle Workspace-Endpunkte erfordern Authentifizierung. Beim ersten Zugriff entsteht ein automatischer Standard-Workspace. Für API-Aufrufe eines Tabs mit einem bestimmten Workspace senden Sie bei jeder Anfrage `X-Taxonomy-Workspace-Id: {workspaceId}`; ohne Pin gilt der aktive/standardmäßige Workspace des Benutzers, den eine weitere Sitzung wechseln kann. SSE-Transporte ohne eigene Header können `?workspaceId={workspaceId}` verwenden. Ein explizit leerer Workspace-Header wählt einen nur lesbaren zentralen Kontext; Workspace-gebundene Schreibzugriffe werden abgewiesen und `GET /api/workspace/current` antwortet dann mit 204.

### Aktuellen Workspace abrufen

```bash
curl -u alice:password http://localhost:8080/api/workspace/current
```

**Antwort (200):**
```json
{
  "workspaceId": "a1b2c3d4-...",
  "username": "alice",
  "displayName": "alice's workspace",
  "currentBranch": "draft",
  "baseBranch": "draft",
  "shared": false,
  "currentContext": { "branch": "draft", "mode": "EDITABLE" },
  "createdAt": "2026-03-15T10:00:00Z",
  "lastAccessedAt": "2026-03-15T12:00:00Z"
}
```

Beim ersten Start kann der automatische Standard-Workspace noch auf den ersten
Checkpoint seines Quell-Repositorys warten. Genau dieser Wartezustand liefert
**202 Accepted**, `Retry-After: 1` und `Cache-Control: no-store`:

```json
{ "state": "INITIAL_SOURCE_PENDING" }
```

Diese Antwort enthält einen Wartezustand, keine Workspace-Metadaten. Wiederholen
Sie diesen GET nach der angegebenen Wartezeit und geben Sie Workspace-abhängige
Operationen erst nach bestätigter Quelle frei. Eine 202-Antwort erlaubt keine
automatische Wiederholung von Projekt- oder Analyse-Schreibzugriffen. Explizit
gewählte Workspaces behalten ihre Metadaten- und Wiederherstellungspfade; der
zentrale Lesekontext liefert weiterhin 204. Andere Bereitstellungs- oder
Quellauswahlkonflikte liefern weiterhin 409.

### Aktive Workspaces auflisten (Admin)

```bash
curl -u admin:password http://localhost:8080/api/workspace/active
```

### Workspace-Statistiken

```bash
curl -u admin:password http://localhost:8080/api/workspace/stats
```

**Antwort:** `{ "activeWorkspaces": 3 }`

### Workspace entfernen (Admin)

```bash
curl -u admin:password -X POST "http://localhost:8080/api/workspace/evict?username=alice"
```

### Branches vergleichen

```bash
curl -u alice:password -X POST "http://localhost:8080/api/workspace/compare?leftBranch=draft&rightBranch=feature-x"
```

**Antwort:**
```json
{
  "left": { "branch": "draft", "mode": "EDITABLE" },
  "right": { "branch": "feature-x", "mode": "READ_ONLY" },
  "summary": {
    "elementsAdded": 2,
    "elementsChanged": 1,
    "elementsRemoved": 0,
    "relationsAdded": 1,
    "relationsChanged": 0,
    "relationsRemoved": 0
  },
  "changes": [
    {
      "changeType": "ADD",
      "objectType": "ELEMENT",
      "objectId": "CP-1023",
      "description": "Element CP-1023 added (Capability)",
      "before": null,
      "after": "Secure Voice Service"
    }
  ],
  "rawDslDiff": "..."
}
```

### Vom gemeinsamen Repository synchronisieren

```bash
curl -u alice:password -X POST "http://localhost:8080/api/workspace/sync-from-shared?userBranch=feature-x"
```

**Antwort:** `{ "success": true, "branch": "feature-x", "mergeCommit": "abc1234...", "syncedAt": "2026-03-15T10:00:00Z" }`

### Im gemeinsamen Repository veröffentlichen

```bash
curl -u alice:password -X POST "http://localhost:8080/api/workspace/publish?userBranch=feature-x"
```

**Antwort:** `{ "success": true, "branch": "feature-x", "mergeCommit": "def5678...", "publishedAt": "2026-03-15T10:05:00Z" }`

Eine persönliche Arbeitskopie liefert die Vorgangskennung in der Antwort und im Header `X-Operation-Id`. Verwenden Sie für die Wiederholung derselben Veröffentlichung denselben `Idempotency-Key` unter demselben Akteur, Repository, Workspace und Branch. Eine optionale UUID im Header `X-Causation-Id` ordnet den Vorgang dem auslösenden Auftrag zu. Ohne Schlüssel entsteht ein neuer Vorgang.

| Anfrage in der ausgewählten Arbeitskopie | Ergebnis |
| --- | --- |
| `GET /api/workspace/publications/{id}` | Zeigt Eingaben, Phase, Beobachtung des Quell-Refs, Ergebnis und Zeitpunkte. Ein vorbereiteter Commit erscheint als Ergebnis, sobald er am Quell-Ref nachgewiesen wurde. |
| `POST /api/workspace/publications/{id}/retry` | Prüft die ursprüngliche Identität und die aktuellen Schreibrechte erneut und setzt den gespeicherten Vorgang fort. Eine laufende Ausführung oder eine erforderliche Neuanmeldung lässt den Vorgang offen. |
| `DELETE /api/workspace/publications/{id}` | Archiviert einen abgeschlossenen Vorgang und versucht, dessen eigene private Git-Refs bedingt freizugeben. Bei aktiven Vorgängen folgt **409**. |

Veröffentlichung und Wiederaufnahme liefern **202** für ausstehende Arbeit, **403** nach Rechteentzug und **409**, wenn die ursprüngliche Quelle abgeglichen werden muss. Die Wiederholung der ursprünglichen Anfrage hält die laufende Wartefrist ein. Das Journal erfasst die Archivierung getrennt von der Veröffentlichung. Abgeschlossene Vorgänge werden nach 30 Tagen archiviert. Nach weiteren 90 Tagen und bestätigter Freigabe der privaten Git-Refs bleiben die Kennung und der ihrem ursprünglichen Kontext zugeordnete Nachweis erhalten. Eine erneute Veröffentlichung mit dem archivierten Schlüssel liefert **410**.

### Synchronisierungsstatus abrufen

```bash
curl -u alice:password http://localhost:8080/api/workspace/sync-state
```

Während der Bereitstellung liefert derselbe Lesezugriff HTTP 200 mit Repository, Arbeitskopie, Branch und dem aktuellen Zustand in `syncStatus` (`NOT_PROVISIONED`, `PROVISIONING` oder `FAILED`). Git-Beobachtungen und deren Zeitstempel bleiben leer. Das Öffnen der Statusansicht löst keine Bereitstellung aus.

**Antwort:**
```json
{
  "repositoryId": "architecture",
  "workspaceId": "alice-workspace",
  "branch": "feature-x",
  "observedAt": "2026-03-15T10:03:00Z",
  "syncStatus": "AHEAD",
  "unpublishedCommitCount": 3,
  "lastSyncTimestamp": "2026-03-15T10:00:00Z",
  "lastPublishTimestamp": null
}
```

Die Antwort nennt das ausgewählte Repository, die Arbeitskopie und den Branch für den angemeldeten Benutzer. Bei einem zentralen Branch ist `workspaceId` null. `observedAt` bezeichnet die jüngste gespeicherte Beobachtung. `lastSyncTimestamp` und `lastPublishTimestamp` enthalten die Zeitpunkte der jeweiligen Vorgänge. Ältere Zeilen ohne erfassten Branch bleiben als historische Datenbankeinträge erhalten.

### Navigationsverlauf abrufen

```bash
curl -u alice:password http://localhost:8080/api/workspace/history
```

### Lokale Änderungen abrufen

```bash
curl -u alice:password "http://localhost:8080/api/workspace/local-changes?branch=feature-x"
```

**Antwort:** `{ "branch": "feature-x", "changeCount": 3, "hasUnpublishedChanges": true }`

### Dirty-Status prüfen

```bash
curl -u alice:password http://localhost:8080/api/workspace/dirty
```

**Antwort:** `{ "username": "alice", "dirty": true, "syncStatus": "AHEAD" }`

### Projektionsstatus abrufen

```bash
curl -u alice:password http://localhost:8080/api/workspace/projection
```

**Antwort:**
```json
{
  "username": "alice",
  "lastProjectionCommit": "abc1234",
  "lastProjectionBranch": "draft",
  "lastProjectionTimestamp": "2026-03-15T10:00:00Z",
  "lastIndexCommit": "abc1234",
  "lastIndexTimestamp": "2026-03-15T10:00:00Z",
  "persistedProjectionCommit": "abc1234",
  "persistedProjectionBranch": "draft",
  "persistedProjectionTimestamp": "2026-03-15T10:00:00Z",
  "persistedIndexCommit": "abc1234",
  "persistedIndexTimestamp": "2026-03-15T10:00:00Z",
  "stale": false
}
```

### Arbeitsbereich-Bereitstellung & Topologie

**Bereitstellungsstatus abfragen:**
```bash
curl -u alice:password http://localhost:8080/api/workspace/provisioning-status
```

**Antwort:**
```json
{
  "status": "READY",
  "topologyMode": "INTERNAL_SHARED",
  "sourceRepository": "uuid-des-system-repos",
  "error": null
}
```

**Standard-Workspace bereitstellen (getrenntes Repository befüllen):**
```bash
curl -u alice:password -X POST http://localhost:8080/api/workspace/provision
```

**Antwort:**
```json
{
  "status": "READY",
  "branch": "draft",
  "baseBranch": "draft"
}
```

Der automatische Standard-Workspace beginnt auf `draft` im eigenen Repository `ws-{workspaceId}`. Ein separat erstellter Workspace beginnt normalerweise auf `main`. `alice/workspace/{workspaceId}` gilt nur für die alte gemeinsame Repository-Speicherung.

**Repository-Topologie abfragen:**
```bash
curl -u alice:password http://localhost:8080/api/workspace/topology
```

**Antwort:**
```json
{
  "mode": "INTERNAL_SHARED",
  "sharedBranch": "draft",
  "systemRepositoryId": "uuid-des-system-repos",
  "displayName": "Shared Architecture Repository"
}
```

---

## Weitere Referenzen

| Dokument | Inhalt |
|---|---|
| [cURL-Beispiele für Automatisierung](CURL_EXAMPLES.md) | Kopierbare cURL-Befehle für jeden Endpunkt |
| [Sicherheit](SECURITY.md) | Authentifizierung, Rollen, Deployment-Härtung |
| [Konfiguration](CONFIGURATION_REFERENCE.md) | Umgebungsvariablen und Einstellungen |
| [Swagger UI](http://localhost:8080/swagger-ui.html) | Interaktiver API-Explorer (wenn die Anwendung läuft) |
