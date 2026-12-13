# Git-Integration

Der Taxonomy Architecture Analyzer verwendet **JGit**, um eine vollständige Git-Versionskontrolle für Architecture-DSL-Dokumente bereitzustellen. Das Git-Repository wird in der Anwendungsdatenbank gespeichert (kein Dateisystem erforderlich), was Ihnen Branching, Commit-Historie, Diff, Merge und Cherry-Pick-Funktionen für Ihre Architekturmodelle bietet.

> **📌 Für die grafische Benutzerführung** zu Varianten, Merge und Versionsverlauf siehe [Arbeitsbereich & Versionierung](WORKSPACE_VERSIONING.md).

## Inhaltsverzeichnis

- [Überblick](#überblick)
- [Architekturdatei von GitHub öffnen](#architekturdatei-von-github-öffnen)
- [Datenmodell-Schichten](#datenmodell-schichten)
- [Repository-Architektur](#repository-architektur)
- [Branching](#branching)
- [Commit-Historie](#commit-historie)
- [Diff und Vergleich](#diff-und-vergleich)
- [Cherry-Pick](#cherry-pick)
- [Merge](#merge)
- [Konflikterkennung](#konflikterkennung)
- [Praxisnahe Workflow-Beispiele](#praxisnahe-workflow-beispiele)
- [Materialisierung](#materialisierung)
- [Veralterungsverfolgung](#veralterungsverfolgung)
- [Hypothesen-Lebenszyklus](#hypothesen-lebenszyklus)
- [Commit-Historie-Suche](#commit-historie-suche)
- [Taxonomie-Pflege](#taxonomie-pflege)
- [REST-API-Referenz (für Entwickler & Automatisierung)](#rest-api-referenz-für-entwickler--automatisierung)
- [Verwandte Dokumentation](#verwandte-dokumentation)

---

## Überblick

Architecture-DSL-Dokumente (`.taxdsl`-Dateien) werden in datenbankgestützten
JGit-Repositories versioniert. Eine gespeicherte semantische Editoroperation ist
eine dauerhafte Arbeitsbereichsrevision mit Akteur, Begründung und Gegenoperation;
sie erzeugt **nicht für jede Bearbeitung einen Git-Commit**. Auch Undo/Redo bleibt
nach einem Anwendungsneustart erhalten.

Ein Git-Checkpoint hält eine stabile Version des vollständigen Arbeitsstands fest.
Er wird ausdrücklich angelegt; Veröffentlichung, Merge und andere Versionsgrenzen
sichern ausstehende Änderungen entsprechend der [Editor-Anleitung](ARCHITECTURE_EDITOR.md).
Unveränderliche Analysesnapshots und gespeicherte Neuformulierungsrevisionen sind
separate Aufzeichnungen und werden nicht durch den aktuellen Arbeitsstand ersetzt.

Git-Verlauf und semantisches Operationsjournal beantworten unterschiedliche Fragen.
Ein Git-Log allein ist deshalb nicht die vollständige Historie einzelner
Editorentscheidungen.

Der Git-Zustand wird über die UI-Statusleiste und die REST-API bereitgestellt, sodass Sie den Zustand des Repositorys überwachen, veraltete Projektionen erkennen und Merge-/Cherry-Pick-Operationen vor der Ausführung in der Vorschau betrachten können.

![Kontextleiste](../images/44-context-bar.png)

---

## Architekturdatei von GitHub öffnen

Wählen Sie die lokale Architektur aus, mit der Sie arbeiten möchten. Öffnen Sie
**Ansicht → Modellquelltext (DSL)** und wählen Sie **Von GitHub öffnen…**. Dafür sind
Owner- oder Maintainer-Rechte an dieser lokalen Architektur erforderlich. Der
Dialog liest eine einzelne Datei, ohne eine Repository-Synchronisierung
einzurichten oder eine lokale Version anzulegen.

Geben Sie die Quelle in drei getrennten Feldern an:

| Feld | Beispiel | Bedeutung |
|---|---|---|
| Repository-URL | `https://github.com/example/architecture-reference` | Das GitHub-Repository ohne `/blob/`, Zugangsdaten, Abfrageparameter oder Dateiname. |
| Branch, Tag oder vollständige Commit-SHA | `refs/heads/feature/review` | Der vollständige Ref. Ein Branchname mit `/` bleibt vollständig in diesem Feld. `refs/heads/` und `refs/tags/` unterscheiden gleichnamige Branches und Tags. |
| Dateipfad innerhalb des Repositorys | `architecture/architecture.taxdsl` | Der exakte relative Pfad einschließlich der Verzeichnisse unterhalb des Repository-Roots. |

Die Beispiel-URL dient nur der Veranschaulichung. Wählen Sie **Dateivorschau laden**
und prüfen Sie Inhalt, aufgelösten Quell-Commit und SHA-256. Eine spätere Änderung
am Branch verändert die bereits geladene Vorschau nicht. **In Editor übernehmen**
kopiert diese Vorschau in den DSL-Editor. Enthält der Editor bereits Text, müssen
Sie das Ersetzen ausdrücklich bestätigen. Änderungen am Editorinhalt oder an der
ausgewählten Architektur machen die Vorschau ungültig; laden Sie vor der Übernahme
eine neue Vorschau. Beim Schließen wird deren geladener Inhalt verworfen.

Nach der Übernahme bleiben Commit, Pfad und Hash als Herkunft **zum Ladezeitpunkt**
sichtbar. Sie bezeichnen die Quelldatei und nicht spätere Bearbeitungen. Prüfen Sie
die DSL mit **Parsen** oder **Validieren**. Die vorhandenen Befehle **Commit** und
**Materialisieren** bleiben getrennte, ausdrückliche Schritte mit ihren bisherigen
Geltungsbereichen und Zugriffsregeln. Dieser Ablauf schreibt keine Änderungen nach
GitHub zurück.

Geladen wird eine reguläre UTF-8-Datei mit höchstens 4 MiB. Includes, Begleitdateien,
Submodule und symbolische Links werden nicht verfolgt. Wählen Sie ein in sich
vollständiges `.taxdsl`-Dokument; das Öffnen einer Repository-README erzeugt daraus
keine Architektur.

### Private Repositorys

Der Zugriff verwendet die vorhandenen **serverseitigen Zugangsdaten der
ausgewählten lokalen Architektur**. Die Administration richtet dafür die
repositoryspezifischen Geheimnisse
`taxonomy.dsl.git.remotes.<repositoryId>.username` und `.token` ein und bindet sie
mit `.url` oder den vorhandenen `externalUrl`-Metadaten an das vorgesehene
GitHub-Repository. Geheimnisse gehören in die Secret-Konfiguration des Deployments.
Der Dialog hat kein Tokenfeld; Zugangsdaten gehören auch nicht in die URL.

Das Öffnen einer Datei konfiguriert keinen Remote für das gesamte Repository und
ändert dessen Topologie nicht. Öffentliche Repositorys können ohne Zugangsdaten
gelesen werden. Bei privaten Repositorys können neben einer falschen Auswahl von
Repository, Ref oder Pfad auch fehlende Zugangsdaten oder GitHub-Zugriffsrechte der
Grund für eine nicht verfügbare Datei sein. Der Dialog meldet solche Fälle, ohne
Antworten des externen Dienstes oder Zugangsdaten offenzulegen.

Die rein lesende API ist `POST /api/workspace/external/document/preview` mit JSON
`{repositoryId, remoteUrl, ref, path}`. Die Antwort enthält `dsl`, die Quellauswahl,
`resolvedCommit`, `sha256`, `bytes` und `credentialConfigured`. Dabei wird weder ein
Commit angelegt noch das Dokument materialisiert.

## Datenmodell-Schichten

Das System unterscheidet zwischen **importierten kanonischen Taxonomie-Daten** (in normalen Workflows schreibgeschützt) und **benutzergesteuerten Architektur-Overlays** (frei bearbeitbar). Das Verständnis dieser Trennung ist für produktives Arbeiten wesentlich.

### Schicht 1 — Importierte Taxonomie-Basislinie (schreibgeschützt)

| Attribut | Beschreibung |
|---|---|
| **Knoten-Codes** | Hierarchische Kennungen aus dem C3 Taxonomy Catalogue (z. B. `CP-1023`, `CR-1047`) |
| **Titel** | Offizielle englische Namen gemäß Katalogsveröffentlichung |
| **Beschreibungen** | Offizielle Beschreibungen aus dem Katalog |
| **Hierarchie** | Eltern-Kind-Struktur und Ebenen-Zuordnungen |

Diese Attribute werden beim Anwendungsstart aus dem Excel-Arbeitsbuch geladen. **Normale Benutzer-Workflows ändern sie nicht.** Wenn Taxonomie-Elemente in DSL-Dokumenten erscheinen, spiegeln ihre Titel und Beschreibungen die kanonischen Katalogswerte wider.

### Schicht 2 — Architektur-Beziehungen, Zuordnungen, Ansichten, Nachweise (benutzerseitig änderbar)

| Blocktyp | Zweck | Beispiel |
|---|---|---|
| `relation` | Gerichtete Verknüpfungen zwischen Elementen | `relation CP-1023 REALIZES CR-1047 { status: accepted; }` |
| `mapping` | Anforderung-zu-Element-Verknüpfungen | `mapping REQ-001 -> CP-1023 { score: 92; }` |
| `view` | Benannte Teilmengen für Diagramme | `view "CIS Overview" { include: CP-1023, CR-1047; }` |
| `evidence` | Begründung für eine Beziehung | `evidence E-001 { relation: CP-1023 REALIZES CR-1047; text: "..."; }` |

Dies sind die primären Objekte, die Benutzer in ihrer täglichen Architekturarbeit erstellen, ändern und versionskontrollieren.

### Schicht 3 — Lokale Erweiterungen und Annotationen (benutzerseitig änderbar)

Erweiterungsattribute mit dem Präfix `x-` können zu jedem Element- oder Beziehungsblock hinzugefügt werden. Sie werden bei der Round-Trip-Serialisierung beibehalten, aber vom System nicht validiert.

```
element CP-1023 type Capability {
  title: "Secure Voice";                // ← kanonisch (nicht ändern)
  x-alias: "SecVoice";                  // ← lokale Annotation (benutzerdefiniert)
  x-owner: "CIS Division";             // ← lokale Metadaten (benutzerdefiniert)
  x-criticality: "high";               // ← lokale Metadaten (benutzerdefiniert)
}
```

Häufige Verwendungszwecke: projektspezifische Aliase, Zuständigkeitsannotationen, Kritikalitätsbewertungen, Prüfnotizen.

### Schicht 4 — Taxonomie-Pflege (eingeschränkt)

Das Ändern kanonischer Taxonomie-Daten (Titel, Beschreibungen, Hierarchie) ist eine privilegierte Operation, die Taxonomie-Administratoren vorbehalten ist. Siehe [Taxonomie-Pflege](#taxonomie-pflege) für Details.

---

## Repository-Architektur

```
┌─────────────────────┐
│  DslGitRepository    │   JGit-DFS-Repository
│  (datenbankgestützt) │   Tabellen: git_packs, git_reflog
├─────────────────────┤
│  Branches            │   draft (Standard), main, feature/*
│  Commits             │   Vollständiger SHA, Autor, Nachricht, Zeitstempel
│  Objekte             │   Git-Blobs, Trees, Commits in der DB gespeichert
└─────────────────────┘
         │
         ▼
┌─────────────────────┐
│  RepositoryStateService  │   Verfolgt Projektions-/Index-Veralterung
│  ConflictDetectionService│   Vorschau von Merge/Cherry-Pick
│  GitStateController      │   REST-API für Zustandsabfragen
└─────────────────────┘
```

Wichtige Methoden von `DslGitRepository`:

| Methode | Zweck |
|---|---|
| `commitDsl(content, message, author)` | Einen neuen Commit erstellen |
| `getDslAtHead(branch)` | Aktuellen DSL-Inhalt lesen |
| `getDslAtCommit(sha)` | DSL zu einem bestimmten Commit lesen |
| `getDslHistory(branch, limit)` | Commit-Historie auflisten |
| `listBranches()` | Alle Branch-Namen auflisten |
| `createBranch(name, startPoint)` | Einen neuen Branch erstellen |
| `diffBetween(fromSha, toSha)` | Semantischer Diff zwischen Commits |
| `diffBranches(from, to)` | Diff zwischen Branch-HEADs |
| `textDiff(fromSha, toSha)` | Unified-Text-Diff |
| `cherryPick(commitId, targetBranch)` | Einen einzelnen Commit portieren |
| `merge(fromBranch, intoBranch)` | Drei-Wege-Merge |

---

## Branching

Der Standard-Branch ist `draft`. Sie können Feature-Branches erstellen, um mit Architekturänderungen zu experimentieren, ohne den Haupt-Branch zu beeinflussen.

Navigieren Sie zu **Versionen → Varianten** und klicken Sie auf **🌿 Neue Variante**. Geben Sie den Namen ein (z.B. `feature/new-service`) und bestätigen Sie mit **Erstellen**.

![Varianten-Erstellung](../images/46-variant-creation-modal.png)

Das Varianten-Panel zeigt alle vorhandenen Varianten als Karten:

![Varianten-Browser](../images/47-variants-browser-tab.png)

Mit wachsendem Projekt existieren mehrere Branches nebeneinander — Feature-Branches, Review-Branches und Hotfix-Branches — jeder mit eigener Commit-Historie:

![Varianten-Browser mit mehreren Branches](../images/72-rich-variants-browser.png)

<details>
<summary>🔧 REST-API-Äquivalent (für Automatisierung)</summary>

```
POST /api/dsl/branches?name=feature/new-service&fromBranch=draft
```

</details>

Der ausgewählte Arbeitsbereich und dessen aktueller Branch bestimmen den Arbeitskontext. Der historische Einstellungsschlüssel `dsl.default-branch` wählt keinen Repository-Branch mehr aus (siehe [Einstellungen](PREFERENCES.md)).

---

## Commit-Historie

Ein Git-Checkpoint, nicht jede akzeptierte Editoroperation, erzeugt einen Commit mit:

- **SHA** — Eindeutiger Commit-Bezeichner
- **Autor** — Authentifizierter Benutzer, der die Änderung vorgenommen hat
- **Nachricht** — Beschreibung der Änderung
- **Zeitstempel** — Wann der Commit erstellt wurde

Navigieren Sie zu **Versionen → Verlauf**. Die Zeitleiste zeigt alle Commits mit Nachricht, Autor, Zeitstempel und Hash.

![Versionsverlauf-Zeitleiste](../images/66-versions-timeline.png)

In einem realen Projekt wächst die Zeitleiste, während sich die Architektur weiterentwickelt — mit Commits mehrerer Teammitglieder über verschiedene Branches hinweg. Der folgende Screenshot zeigt eine realistische Zeitleiste mit zahlreichen Commits für Architekturverfeinerung, Beziehungsreviews und Feature-Branches:

![Reichhaltige Versionsverlauf-Zeitleiste mit mehreren Branches](../images/71-rich-version-timeline.png)

<details>
<summary>🔧 REST-API-Äquivalent (für Automatisierung)</summary>

```
GET /api/dsl/history?branch=draft
```

</details>

---

## Diff und Vergleich

Zwei Diff-Modi stehen zur Verfügung:

Klicken Sie auf **🔍 Vergleichen** in der Kontextleiste oder im Verlauf. Die Vergleichsansicht zeigt drei Ebenen: Zusammenfassung, Drei-Spalten-Raster und DSL-Diff.

<details>
<summary>🔧 REST-API-Äquivalent (für Automatisierung)</summary>

| Modus | Endpunkt | Ausgabe |
|---|---|---|
| **Semantisch** | `GET /api/dsl/diff/{beforeId}/{afterId}` | Strukturiertes JSON mit hinzugefügten, entfernten und geänderten Elementen und Beziehungen |
| **Unified-Text** | `GET /api/dsl/diff/text/{beforeId}/{afterId}` | Standard-Unified-Diff-Format (Patch) |

Sie können auch zwischen Branches vergleichen:

```
POST /api/workspace/compare?leftBranch=draft&rightBranch=main
```

</details>

---

## Cherry-Pick

Einen bestimmten Commit von einem Branch auf einen anderen portieren:

Im **Versionsverlauf** wählen Sie den gewünschten Commit und klicken Sie auf die Übertragen-Aktion. Das System zeigt eine Vorschau mit Konfliktprüfung.

### Schritt für Schritt: Cherry-Pick eines Commits

**1. Vorher** — Der draft-Branch hat seine eigene Historie. Sie möchten einen bestimmten geprüften Commit aus dem `review`-Branch übernehmen:

![Zeitleiste vor Cherry-Pick](../images/73-cherry-pick-before.png)

**2. Vorschau** — Klicken Sie auf die Übertragen-Aktion beim gewünschten Commit. Das Vorschau-Modal zeigt, was sich ändert.

**3. Nachher** — Nach Bestätigung erscheint der cherry-gepickte Commit als neuer Commit auf dem draft-Branch:

![Zeitleiste nach Cherry-Pick](../images/74-cherry-pick-after.png)

<details>
<summary>🔧 REST-API-Äquivalent (für Automatisierung)</summary>

```
POST /api/dsl/cherry-pick?commitId={fullCommitSha}&targetBranch=draft&expectedTargetHead={reviewedTargetSha}
```

</details>

Übernehmen Sie die vollständige SHA aus `targetCommit` der [Cherry-Pick-Vorschau](#cherry-pick-vorschau) als `expectedTargetHead`. Wenn sich der Zielbranch inzwischen geändert hat, liefert der Aufruf HTTP 409. Öffnen Sie vor dem nächsten Versuch eine neue Vorschau.

---

## Merge

Zwei Branches mittels Drei-Wege-Merge zusammenführen:

Im **Varianten-Panel** klicken Sie auf **🔀 Integrieren** bei der gewünschten Variante. Ein Vorschau-Modal zeigt die Zusammenfassung der Änderungen.

Nach einer erfolgreichen Zusammenführung wird ein Bestätigungs-Toast angezeigt.

<details>
<summary>🔧 REST-API-Äquivalent (für Automatisierung)</summary>

```
POST /api/dsl/merge?fromBranch=feature/new-service&intoBranch=draft
```

</details>

Die Merge-Strategie ist RECURSIVE (Standard-Git-Verhalten). Fast-Forward-Merges werden durchgeführt, wenn der Ziel-Branch ein direkter Vorgänger des Quell-Branches ist.

---

## Konflikterkennung

Vor der Ausführung eines Merge oder Cherry-Pick können Sie die Operation in der Vorschau betrachten, um auf Konflikte zu prüfen:

Bei der Zusammenführung prüft das System automatisch auf Konflikte. Bei Konflikten öffnet sich der Konfliktlösungs-Dialog mit einer Seite-an-Seite-Ansicht der divergierenden Inhalte.

### Merge-Vorschau

<details>
<summary>🔧 REST-API-Äquivalent (für Automatisierung)</summary>

```
GET /api/dsl/merge/preview?from=feature/new-service&into=draft
```

Antwort:

```json
{
  "canMerge": true,
  "fromBranch": "feature/new-service",
  "intoBranch": "draft",
  "fromCommit": "abc1234...",
  "intoCommit": "def5678...",
  "alreadyMerged": false,
  "fastForwardable": true,
  "warnings": []
}
```

</details>

### Cherry-Pick-Vorschau

<details>
<summary>🔧 REST-API-Äquivalent (für Automatisierung)</summary>

```
GET /api/dsl/cherry-pick/preview?commitId={fullCommitSha}&targetBranch=draft
```

Antwort:

```json
{
  "canCherryPick": true,
  "commitId": "abc1234...",
  "targetBranch": "draft",
  "targetCommit": "def5678...",
  "warnings": []
}
```

</details>

### Sicherheitsprüfung für Operationen

<details>
<summary>🔧 REST-API-Äquivalent (für Automatisierung)</summary>

```
GET /api/dsl/operation/check?branch=draft&operationType=merge
```

</details>

Der `RepositoryStateGuard` prüft, ob eine Schreiboperation auf dem gegebenen Branch sicher ausgeführt werden kann.

---

## Praxisnahe Workflow-Beispiele

Die folgenden Beispiele zeigen typische Benutzer-Workflows. Beachten Sie, dass **kanonische Taxonomie-Titel unverändert bleiben** — Benutzer ändern Beziehungen, Zuordnungen, Ansichten, lokale Erweiterungen und Beziehungsstatus.

### Beispiel: Feature-Branch mit neuen Beziehungen

Ein Benutzer erstellt einen Feature-Branch, um neue Architektur-Beziehungen vorzuschlagen:

**Basis (draft-Branch):**
```
element CP-1023 type Capability {
  title: "Secure Voice";
  description: "Encrypted voice communication";
}

element CR-1047 type CoreService {
  title: "Core Communication Services";
}

relation CP-1023 REALIZES CR-1047 {
  status: accepted;
}
```

**Feature-Branch (feature/voice-gateway):**
```
element CP-1023 type Capability {
  title: "Secure Voice";
  description: "Encrypted voice communication";
  x-alias: "SecVoice";
}

element CR-1047 type CoreService {
  title: "Core Communication Services";
}

element CO-1011 type Component {
  title: "Voice Gateway";
  description: "SIP/RTP gateway for voice traffic";
}

relation CP-1023 REALIZES CR-1047 {
  status: accepted;
}

relation CO-1011 USES CR-1047 {
  status: proposed;
}
```

**Was sich geändert hat** (typische Diff-Ausgabe):
- ✅ Lokaler Alias `x-alias: "SecVoice"` zu CP-1023 hinzugefügt
- ✅ Neues Element CO-1011 (Voice Gateway) hinzugefügt
- ✅ Neue Beziehung CO-1011 → CR-1047 hinzugefügt
- ❌ Keine kanonischen Titel oder Beschreibungen wurden geändert

### Beispiel: Cherry-Pick einer Beziehungsstatus-Änderung

Ein Reviewer akzeptiert eine vorgeschlagene Beziehung auf dem `review`-Branch. Die Änderung wird per Cherry-Pick auf `draft` übertragen:

Der Reviewer öffnet den **Versionsverlauf** des review-Branches, findet den Commit `a3f8c2d` und überträgt ihn per Klick auf die Übertragen-Aktion in den `draft`-Branch.

Der Cherry-Pick-Commit ändert nur den Beziehungsstatus:
```diff
 relation CO-1011 USES CR-1047 {
-  status: proposed;
+  status: accepted;
 }
```

### Beispiel: Merge mit Konflikt beim Beziehungsstatus

Wenn zwei Branches denselben Beziehungsstatus ändern, tritt ein Konflikt auf:

- **Ours (draft):** `status: proposed;`
- **Theirs (feature-voice):** `status: accepted;`

Die Benutzeroberfläche zur Konfliktlösung ermöglicht die Auswahl des gewünschten Status oder die manuelle Erstellung des endgültigen Inhalts. Kanonische Taxonomie-Elementtitel sind in normalen Workflows nie Teil solcher Konflikte.

### Beispiel: Ansichts- und Zuordnungsänderungen

Benutzer ändern häufig Architekturansichten und Anforderungszuordnungen:

```diff
+view "CIS Architecture" {
+  include: CP-1023, CR-1047, CO-1011;
+  layout: hierarchical;
+}
+
+mapping REQ-001 -> CP-1023 {
+  score: 92;
+  rationale: "Core secure voice capability";
+}
```

---

## Materialisierung

DSL-Dokumente werden in die Anwendungsdatenbank **materialisiert**. Dadurch werden `TaxonomyRelation`-Entitäten aus DSL-Beziehungen erstellt, die im Graph Explorer, in den Beziehungsvorschlägen und in der Architekturansicht sichtbar werden.

Nach Änderungen zeigt die **Git-Statusleiste** den Status ‚Projektion veraltet'. Klicken Sie auf **Materialisieren** in der Statusleiste, um die Datenbank zu aktualisieren.

<details>
<summary>🔧 REST-API-Äquivalent (für Automatisierung)</summary>

Zwei Materialisierungsmodi stehen zur Verfügung:

| Modus | Endpunkt | Beschreibung |
|---|---|---|
| **Vollständig** | `POST /api/dsl/materialize` | Ersetzt alle Beziehungen durch DSL-Inhalte |
| **Inkrementell** | `POST /api/dsl/materialize-incremental` | Wendet nur das Delta zwischen zwei Versionen an |

</details>

Nach der Materialisierung zeichnet der `RepositoryStateService` den Projektions-Commit auf, um zu verfolgen, ob die Datenbank mit dem Git-HEAD synchron ist.

---

## Veralterungsverfolgung

Das System verfolgt, ob die Datenbankprojektion und der Suchindex mit dem Git-HEAD synchron sind:

Öffnen Sie **Status** in der Navigationsleiste, um die Git-Synchronisationsindikatoren einschließlich veralteter Projektion und Indizierung anzuzeigen.


| Feld | Bedeutung |
|---|---|
| `projectionStale` | Datenbankbeziehungen weichen vom Git-HEAD ab |
| `indexStale` | Suchindex weicht vom Git-HEAD ab |

**Veralterungslogik:** Wenn der SHA des zuletzt materialisierten Commits mit dem SHA des aktuellen HEAD-Commits übereinstimmt, ist die Projektion **nicht veraltet**. Andernfalls ist sie veraltet und sollte erneut materialisiert werden.

<details>
<summary>🔧 REST-API-Äquivalent (für Automatisierung)</summary>

Veralterung abfragen:

```
GET /api/git/stale?branch=draft
```

Antwort:

```json
{
  "projectionStale": false,
  "indexStale": false
}
```

</details>

Die Benutzeroberfläche pollt `/api/git/state` alle 10 Sekunden, um einen Statusindikator anzuzeigen, wenn die Projektion veraltet ist.

---

## Hypothesen-Lebenszyklus

Beziehungen, die während der LLM-Analyse generiert werden, werden als **Hypothesen** gespeichert — vorläufige Beziehungen, die eine menschliche Überprüfung erfordern, bevor sie dauerhaft werden:

```
PROVISIONAL  →  ACCEPTED  (erstellt TaxonomyRelation)
             →  REJECTED  (als abgelehnt markiert)
```

Das Flag `appliedInCurrentAnalysis` ermöglicht es, eine Hypothese für die
aktuelle Analyse wirksam werden zu lassen, **ohne** dadurch eine permanente
`TaxonomyRelation` zu erzeugen oder einen Accepted-Branch-Commit auszulösen.
Das Flag selbst wird zusammen mit der `RelationHypothesis` in der Datenbank
gespeichert, ist aber kein zusätzlicher Lebenszyklus-Status wie
PROVISIONAL/ACCEPTED/REJECTED.

`GET /api/dsl/hypotheses` liest den ausgewählten Git-Branch einmal und liefert zu jeder versionierten Hypothese die für den ausgewählten Bereich geprüfte ID, Endpunkte, Typ, Status und Konfidenz. Neu veröffentlichte Hypothesen tragen ihre Prüf-ID in Git. Ältere Analysesitzungen erfordern einen eindeutig passenden Prüfdatensatz für dieselbe Sitzung und Relation. `X-Taxonomy-Commit` bezeichnet den Quellstand. `Content-Location` enthält Repository, Arbeitsbereich, Branch, Commit und Statusfilter als wiederverwendbare URL. Der starke HTTP-`ETag` gilt für die gefilterte Liste. Zur Auswahl eines zentralen Standes dienen `workspaceId=`, `repositoryId` und `branch`. Sind mehrere zentrale Repositories zugänglich, ist eine explizite Auswahl erforderlich. Eine optionale vollständige `commitId` bindet die Anfrage an den aktuellen Branch-Kopf. Hat sich der Branch bewegt, den neuen Kopf prüfen und die Anfrage für den gewünschten Stand wiederholen. Bei fehlender oder mehrdeutiger Hypothesen-ID die gespeicherte Hypothese vor der Prüfung mit der versionierten Relation abgleichen. Zustand und Ursache liefern `X-Taxonomy-Relation-Projection-State` und `X-Taxonomy-Read-Problem`.

`?view=working` liefert gespeicherte Analysemetadaten, Sitzungsmarkierungen und noch nicht in Git versionierte DSL-Materialisierungen. Belege stehen unter `/{id}/evidence` am selben Endpunkt. Diese Arbeitsansichten tragen `X-Taxonomy-Relation-Read-Model: WORKING` und verwenden keine Git-Vorbedingung. Für eine Prüfentscheidung dient der starke Git-ETag aus `GET /api/dsl/hypotheses/head` als `If-Match`.

---

## Taxonomie-Pflege

Das Ändern kanonischer Taxonomie-Daten (Knotentitel, Beschreibungen, Hierarchiestruktur) ist eine **privilegierte administrative Operation**, die von normaler Architekturarbeit getrennt ist.

### Wann Taxonomie-Pflege erforderlich ist

- Korrektur eines Fehlers in einem importierten Katalogtitel
- Aktualisierung von Beschreibungen entsprechend einer neuen Katalogrevision
- Hinzufügen lokal definierter Erweiterungsknoten, die im veröffentlichten Katalog nicht vorhanden sind

### Unterschied zu normalen Workflows

| Aspekt | Normale Architekturarbeit | Taxonomie-Pflege |
|---|---|---|
| **Was sich ändert** | Beziehungen, Zuordnungen, Ansichten, Nachweise, lokale Erweiterungen | Knotentitel, Beschreibungen, Hierarchie |
| **Wer führt es durch** | Jeder Architekt oder Analyst | Taxonomie-Administrator |
| **Häufigkeit** | Täglich | Selten (pro Katalogrevision) |
| **Prüfprozess** | Standard-Branch-/Merge-Workflow | Administrative Prüfung erforderlich |
| **Umfang** | Benutzer-Arbeitsbereich oder Feature-Branch | Gemeinsame Basislinie für alle Benutzer |

### Empfohlener Prozess

1. Einen dedizierten Branch erstellen (z. B. `taxonomy-update/2026-q2`)
2. Element-Titel oder -Beschreibungen in der DSL ändern
3. Änderungen mit dem Taxonomie-Governance-Team prüfen
4. Nach Genehmigung in den gemeinsamen Branch zusammenführen
5. Erneut materialisieren, um Änderungen an alle Arbeitsbereiche zu propagieren

> **Wichtig:** Normale Benutzer-Workflows sollten `x-`-Erweiterungsattribute (z. B. `x-alias`, `x-note`) für lokale Anpassungen verwenden, anstatt kanonische Titel direkt zu ändern.

---

## Commit-Historie-Suche

Die Commit-Historie wird in Hibernate Search für die Volltextsuche indexiert. Sie können:

- Über alle Commit-Nachrichten und Änderungsinhalte suchen
- Alle Commits finden, die ein bestimmtes Element betroffen haben
- Alle Commits finden, die eine bestimmte Beziehung betroffen haben
- Aggregierte Änderungshistorie für ein Element anzeigen

---

## REST-API-Referenz (für Entwickler & Automatisierung)

Die folgenden Endpunkte sind für die programmatische Integration und Automatisierung gedacht. Für die tägliche Arbeit verwenden Sie die grafische Oberfläche (siehe [Arbeitsbereich & Versionierung](WORKSPACE_VERSIONING.md)).

### Git-Zustand

| Methode | Endpunkt | Beschreibung |
|---|---|---|
| `GET` | `/api/git/state?branch=draft` | Vollständiger Repository-Zustandsschnappschuss |
| `GET` | `/api/git/projection?branch=draft` | Aktualität von Projektion/Index |
| `GET` | `/api/git/branches?branch=draft` | Alle Branches mit HEAD-Commits |
| `GET` | `/api/git/stale?branch=draft` | Schnelle Veralterungsprüfung |

### DSL-Operationen

| Methode | Endpunkt | Beschreibung |
|---|---|---|
| `POST` | `/api/dsl/materialize` | Vollständige Materialisierung |
| `POST` | `/api/dsl/materialize-incremental` | Inkrementelle Materialisierung |
| `POST` | `/api/dsl/merge` | Branches zusammenführen |
| `POST` | `/api/dsl/cherry-pick` | Einen Commit cherry-picken |
| `GET` | `/api/dsl/merge/preview` | Merge-Ergebnis in der Vorschau anzeigen |
| `GET` | `/api/dsl/cherry-pick/preview` | Cherry-Pick-Ergebnis in der Vorschau anzeigen |
| `GET` | `/api/dsl/operation/check` | Sicherheitsprüfung für Schreiboperationen |
| `GET` | `/api/dsl/merge/conflicts?from=X&into=Y` | Merge-Konfliktdetails (DSL-Inhalt beider Seiten) |
| `POST` | `/api/dsl/merge/resolve?fromBranch=X&intoBranch=Y&expectedTargetHead=SHA` | Manuell aufgelösten Merge-Inhalt committen |
| `GET` | `/api/dsl/cherry-pick/conflicts?commitId=X&targetBranch=Y` | Cherry-Pick-Konfliktdetails |
| `POST` | `/api/dsl/cherry-pick/resolve?commitId=X&targetBranch=Y` | Manuell aufgelösten Cherry-Pick-Inhalt committen |
| `DELETE` | `/api/dsl/branch?name=X` | Einen Branch löschen (geschützte Branches: draft, accepted, main) |

Übergeben Sie den vollständigen `targetCommit` aus den Konfliktdetails als `expectedTargetHead`. Die manuelle Merge-Auflösung liefert HTTP 428 bei fehlender Vorbedingung und HTTP 409, wenn ein anderer Commit den Zielbranch inzwischen geändert hat. Öffnen Sie vor einer neuen Auflösung die Konfliktdetails erneut.

### Arbeitsbereich-Synchronisation

| Methode | Endpunkt | Beschreibung |
|---|---|---|
| `POST` | `/api/workspace/sync-from-shared?userBranch=X` | Gemeinsamen Branch in Benutzer-Branch zusammenführen (Pull) |
| `POST` | `/api/workspace/publish?userBranch=X` | Benutzer-Branch in gemeinsamen Branch zusammenführen (Push) |
| `GET` | `/api/workspace/sync-state` | Synchronisationsstatus abrufen (UP_TO_DATE, BEHIND, AHEAD, DIVERGED) |
| `POST` | `/api/workspace/resolve-diverged?strategy=X&userBranch=Y` | Divergierten Zustand auflösen (Strategien: MERGE, KEEP_MINE, TAKE_SHARED) |
| `POST` | `/api/workspace/external/fetch` | Alle Branches vom externen Remote abrufen (nur EXTERNAL_CANONICAL) |
| `POST` | `/api/workspace/external/push?branch=X` | Shared-Branch zum externen Remote pushen (nur EXTERNAL_CANONICAL) |
| `POST` | `/api/workspace/external/full-sync` | Vom externen Remote abrufen und in Shared-Branch zusammenführen (nur EXTERNAL_CANONICAL) |
| `GET` | `/api/workspace/external/status` | Externe Sync-Konfiguration und Zeitstempel abrufen |
| `PUT` | `/api/workspace/external/configure?externalUrl=X&topologyMode=Y` | Externe URL und Topologiemodus setzen (nur Admins) |

Siehe [API-Referenz](API_REFERENCE.md) für vollständige Anfrage-/Antwortschemata.

---

## Verwandte Dokumentation

- [Workspace- & Versionierungshandbuch](WORKSPACE_VERSIONING.md) — benutzerorientierter Leitfaden für die Workspace-UI (Kontextleiste, Verlauf, Varianten, Sync)
- [Repository-Topologie](REPOSITORY_TOPOLOGY.md) — Workspace-Provisionierungsmodell, Topologiemodi und Datenisolation
- [Benutzerhandbuch](USER_GUIDE.md) — Abschnitt Architecture DSL (§11g)
- [Architektur](ARCHITECTURE.md) — DSL-Speicherarchitektur
- [Konzepte](CONCEPTS.md) — DSL, Hypothesen und das kanonische Modell
- [Einstellungen](PREFERENCES.md) — Konfiguration von `dsl.default-branch` und Remote-Push-Einstellungen
- [Framework-Import](FRAMEWORK_IMPORT.md) — Wie importierte Dateien als DSL-Dokumente gespeichert werden
