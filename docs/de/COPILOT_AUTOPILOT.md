# Copilot und Autopilot

Taxonomy unterscheidet zwischen einer ausdrücklich gestarteten **Copilot-Vollanalyse** und dem unbeaufsichtigten **Autopiloten**. Beide verwenden persistente, mandanten-, repository- und branchgebundene Portfolio-Analysejobs. Navigation oder Neuladen verliert eine Operation nicht.

Das kanonische Verzeichnis aller Anwendungseinstellungen steht in [CONFIGURATION_REFERENCE.md](CONFIGURATION_REFERENCE.md). Diese Seite erklärt die AI-Automatisierung im Nutzungskontext.

## Copilot in der allgemeinen Analyseansicht

Auch die allgemeine Analyseansicht erhält Lückenanalyse, Muster und Empfehlungen
als Bestandteil des serverseitigen Analyseergebnisses. Bei der dauerhaften
Artemis-Ausführung bleibt die Operation bis zur Speicherung dieser Berichte im
Abschlusszustand `FINALIZING`. Der Browser zeigt den gespeicherten Stand an und
stößt keine zusätzliche Kette von Copilot-Berechnungen an. Die Berichte verwenden
die bewahrten Knoten und Beziehungsnachweise; unbekannte oder nicht untersuchte
Beziehungen gelten nicht als nachgewiesene Lücken. Teilanalysen und eingeschränkte
Analyseumfänge werden entsprechend gekennzeichnet.

Die Anzeige nennt diese offenen Punkte **offene Kompatibilitätsprüfungen**.
Auch null offene Punkte beweisen keine vollständige Architektur. Bedingungen,
optionale Schritte und Alternativen bleiben in den Mustern sichtbar und erfordern
eine Prüfung ihrer Anwendbarkeit.

Ein rekonstruierbarer Analyseentwurf speichert nur einen Verweis auf den eigenen
serverseitigen Lauf sowie Eingabetext und Anzeigeoptionen. Dadurch muss der Browser
große Bewertungen, Begründungen und Relationsberichte nicht erneut hochladen.
Beim Wiederöffnen werden diese Daten berechtigt vom Server geladen; ein inzwischen
bearbeiteter Anforderungstext bleibt erhalten. Manuelle Änderungen und ältere
Entwürfe behalten ihre vollständige Darstellung, wenn sie nicht aus einem Lauf
rekonstruiert werden können. Für historische Ergebnisse ohne Copilot-Berichte
wird keine neue LLM-Analyse automatisch gestartet.

Die bestehende Entwurfsgrößengrenze gilt weiterhin für vollständige manuelle oder
historische Entwürfe; diese werden nicht verlustbehaftet gekürzt.

Die optionalen Artemis-Worker müssen weiterhin ausdrücklich konfiguriert sein.
Der Standardmodus `local` erhält dieselbe serverseitige Berichtserstellung, wird
dadurch aber nicht zu einer verteilten, restartfesten JMS-Installation. Siehe
[Analyseausführung](../dev/CLUSTER_ANALYSIS_EXECUTION.md).

## Manuelle Copilot-Vollanalyse

Eine gespeicherte unveränderliche Anforderungsversion durchläuft einen oder mehrere begrenzte Prüfdurchläufe. Eine abgeschlossene Operation erzeugt Taxonomiebewertungen mit Begründungen, eine relationsbezogene Architektursicht, Lücken- und Musteranalyse, eine Architekturempfehlung, unveränderliche Snapshots und—wenn aktiviert—deterministische Lösungs- und Produktvorschläge.

```text
POST /api/projects/{projectId}/requirements/{requirementId}/copilot
GET  /api/projects/{projectId}/requirements/{requirementId}/copilot/latest
GET  /api/projects/{projectId}/copilot-operations/{operationId}
POST /api/projects/{projectId}/copilot-operations/{operationId}/cancel
```

| Profil | Mindestdurchläufe | Lösungs-/Produktvorschläge |
|---|---:|---|
| `STANDARD` | 1 | deaktiviert |
| `FULL` | konfigurierter Copilot-Standard, mindestens 1 | aktiv, sofern die Anfrage sie nicht abschaltet |
| `EXHAUSTIVE` | mindestens 2 | aktiv, sofern die Anfrage sie nicht abschaltet |

Konfigurierte oder angeforderte Durchlaufzahlen müssen zwischen 1 und 3 liegen. Die Durchläufe einer Operation laufen nacheinander. Identischer Eingabestand und identische Einstellungen verwenden die persistierte Operation erneut, sofern nicht bewusst `force=true` angefordert wird.

Der manuelle Copilot benötigt einen bereiten Anbieter, aber **kein** `TAXONOMY_AI_COST_POLICY=UNMETERED`, weil jeder Lauf ausdrücklich durch einen Benutzer gestartet wird.

## Persistierte Architektur-Workbench

Jede erfolgreiche Copilot-Vollanalyse speichert einen unveränderlichen Architektursnapshot. Über **Architektur** im abgeschlossenen Lauf lässt sich genau dieses Ergebnis in einer schreibgeschützten Workbench untersuchen: mit Suche, Übersicht und Fokusmodus, Kontextfilter, Zoom, echtem Einpassen, Vollbild, Provenienz sowie Review- und Evidenzdetails.


Die Workbench-Bedienung bietet **Angezeigte Architektur**, eine Druckansicht und ein aufklappbares Exportmenü. SVG/PDF und verfügbare Berichts-/Modellexporte sind dort zusammengefasst. **Arbeitsarchitektur** öffnet das Arbeitsmodell; die Übernahme dieses unveränderlichen Snapshots bleibt ein ausdrücklicher Vorgang mit Vorschau und Annahme.

![Persistierte Architektur-Workbench — ausgewählter Beispiel-Snapshot](../images/architecture-workbench-current-de.png)

*Anwendungsaufnahme eines persistierten Beispiel-Snapshots mit dem Anbieter `MOCK`. Suche, Fokus und Zoom untersuchen diesen ausgewählten Stand; **Angezeigte Architektur** wählt dessen Quelle. [Quellstand und Bildprüfsummen](../images/documentation-screenshots.json). Das Bild ist keine Qualitätsprüfung eines realen KI-Anbieters und keine Abnahme aller Exportformate.*

Browseransicht, SVG-Download und PDF-Download verwenden dieselbe deterministische serverseitige Szene mit denselben Koordinaten. Die interaktiven Browserwerkzeuge verändern nur Sichtbarkeit, Auswahl und Bildausschnitt; sie berechnen oder verändern die persistierte Architektur nicht stillschweigend neu.

**Exportieren → Quellenabdeckung als JSON herunterladen** verbindet die erfassten Quellpassagen und die genaue Anforderungsversion des gewählten Snapshots mit menschlichen Mapping-Entscheidungen und deren semantischen Element-IDs in Git. Bei leerem Checkpoint-Feld gilt der beim Analyselauf erfasste Commit. Für spätere Prüfungen des aktuellen Snapshots verwenden Sie **Geprüften Stand committen** in der Portfolio-Versionierung, sobald die entsprechenden semantischen Elemente in Git stehen. Geben Sie die vollständige Commit-ID aus dem Branch des Snapshots ein. Das Manifest weist fehlende und veraltete Glieder mit Code und Referenz aus. Die Quellenangaben stammen aus der Anforderungsversion. Relationsprüfungen ohne Git-Entscheidungseintrag erscheinen als Lücken.

Über **Externes Prüfergebnis erfassen** können Architektinnen und Architekten im Detailbereich des Snapshots ein Ergebnis aus einem anderen Werkzeug erfassen. Geben Sie die vollständige geprüfte Commit-ID, die Modell-ID des zugeordneten Elements, das Ergebnis, den Werkzeugnamen und eine Referenz wie die Lauf-ID oder Berichts-URL ein. Am gewählten Commit im Arbeitsbranch müssen die genaue Anforderungsversion und ihre Zuordnung vorhanden sein. Das Ergebnis erscheint im JSON zur Quellenabdeckung unter `externalVerifications`.

Bei einer erfolgreichen oder teilweise abgeschlossenen Analyse ohne gespeichertes Diagramm stehen der Download der Quellenabdeckung und die Erfassung im berechtigten Arbeitsbereich in der Zusammenfassung zur Verfügung.

Am geprüften Stand enthält der Nachweis die ursprüngliche Anforderungsversion, Modell-ID und Commit-ID. Das historische Manifest lässt sich über dieselbe vollständige Commit-ID abrufen, solange dieser Commit in der Historie des gewählten Branches liegt. An einem späteren Stand erscheint der Nachweis bei geänderter oder entfernter Zuordnung sowie bei geänderter Anforderungsversion als `STALE`. Änderungen an unbeteiligten Modellelementen lassen den Status `CURRENT`. Das ursprüngliche Prüfergebnis bleibt unter `outcome` erhalten. Sicherungen der vollständigen Git-Historie erfassen die Git-Nachweise.

## Ergebnisoberfläche eines vollständigen Laufs

Nach einem autoritativ abgeschlossenen vollständigen Lauf lädt Taxonomy die Anforderung mit dem ausgewählten unveränderlichen Snapshot neu. Auf derselben Seite bleiben Operationsstatus, Anbieter, korrekte Endphase, abgeschlossene Prüfdurchläufe und letzter Serverkontakt oberhalb der Ergebnisregister sichtbar. Der ausgewählte Snapshot wird außerdem ausdrücklich angezeigt und bleibt über **Ergebnis öffnen** erreichbar. Snapshot-gebundene Links öffnen das geladene Ergebnis direkt im Register **Analysen**, statt es hinter dem standardmäßigen Textregister zu verbergen.

Die Ergebnisübersicht zeigt sechs Kennzahlen. Im englischsprachigen Beispiel wurde die Verpflichtungsbewertung nicht durchgeführt. Die Übersicht und der Abschnitt **Detected patterns** zeigen beide **0 %** gespeicherte Musterabdeckung. **App Chain** ist zu **50 %** vollständig. Dieser Wert bezieht sich auf die einzelne Kette. Prüfen Sie unter **Impact analysis evidence** die analysierte Anforderungsversion und den Git-Stand, bevor Sie die Befunde, erkannten Muster und die Empfehlung einordnen. Vollständige technische Nutzdaten bleiben im eingeklappten Diagnosebereich und im JSON-Bericht verfügbar, statt unformatiert in der Ergebnisansicht zu erscheinen.


![Ausgewählter unveränderlicher Snapshot einer Vollanalyse mit Ergebniskennzahlen und gemeinsamer Berichtsaktion](../images/72-complete-copilot-run-result.png)

*Persistiertes Ergebnis mit deterministischen `MOCK`-Antworten und englischer Oberfläche. **Decision rationale report …** öffnet den gemeinsamen Exportdialog. [Quellstand und Bildprüfsummen](../images/documentation-screenshots.json). Die Aufnahme zeigt das ausgewählte Ergebnis; der Operationsstatus steht weiter oben auf derselben Seite.*

## Grenzen der Architekturknoten

`TAXONOMY_AI_AUTOPILOT_MAX_ARCHITECTURE_NODES` behält aus Kompatibilitätsgründen seinen historischen Namen. Die zugehörige Spring-Property heißt `taxonomy.ai.max-architecture-nodes` und gilt **sowohl für den manuellen Copilot als auch für den Autopiloten**. Sie ist die Betreiberobergrenze der Architektursicht jedes AI-Automatisierungsdurchlaufs. Eine manuelle API-Anfrage darf einen kleineren Wert wählen, aber keinen größeren.

Zusätzlich ist `TAXONOMY_LIMITS_MAX_ARCHITECTURE_NODES` die allgemeine Portfolio-Analyseobergrenze. Wirksam ist daher der kleinere Wert. Sofern keine bewusst kleinere AI-Sicht gewünscht ist, sollten beide Werte übereinstimmen:

```text
TAXONOMY_AI_AUTOPILOT_MAX_ARCHITECTURE_NODES=50
TAXONOMY_LIMITS_MAX_ARCHITECTURE_NODES=50
```

Ein höherer Wert kann mehr relevante Knoten bewahren, vergrößert aber Pipeline-Arbeit, Snapshots, Relationserzeugung und Diagramme. Er verändert nicht die Anzahl der in einem projektweiten Autopilot-Batch verarbeiteten Anforderungen.

## Ausdrückliche Autopilot-Freigabe

Taxonomy nimmt niemals automatisch an, dass ein eigener OpenAI-kompatibler Endpunkt kostenlos oder ungemessen ist. Unbeaufsichtigte Ausführung benötigt alle drei bewussten Einstellungen:

```text
TAXONOMY_AI_COST_POLICY=UNMETERED
TAXONOMY_AI_AUTOPILOT_ENABLED=true
TAXONOMY_AI_AUTOPILOT_PROVIDER=CUSTOM_OPENAI
```

Der gewählte Anbieter muss vollständig konfiguriert sein. Für `CUSTOM_OPENAI` sind `CUSTOM_LLM_URL` und `CUSTOM_LLM_MODEL` erforderlich; der API-Schlüssel darf bei einem vertrauenswürdigen unauthentifizierten lokalen Server leer bleiben.

`TAXONOMY_AI_AUTOPILOT_ON_REQUIREMENT_SAVE=false` deaktiviert den automatischen Start nach dem Speichern, ohne ausdrücklich gestartete projektweite Läufe abzuschalten.

## Projektweite Ausführung

```text
GET  /api/projects/{projectId}/autopilot
POST /api/projects/{projectId}/autopilot/run
```

Der POST-Body kann `requirementIds` und `maxRequirements` enthalten. Der Server kürzt ein Projekt niemals still. Überschreitet die Auswahl die wirksame Anfrage-/Betreibergrenze, wird sie abgewiesen und verlangt eine kleinere explizite Auswahl oder eine bewusste Änderung des Betreiberlimits.

## Konfigurationstabelle

| Umgebungsvariable | Standard / Prüfung | Wirkung |
|---|---|---|
| `TAXONOMY_AI_COST_POLICY` | `METERED`; Enum | Kostenerklärung des Betreibers. Autopilot verlangt `UNMETERED`, manueller Copilot nicht. |
| `TAXONOMY_AI_COPILOT_PROFILE` | `FULL` | Standardprofil manuell gestarteter Operationen. |
| `TAXONOMY_AI_AUTOPILOT_PROFILE` | `EXHAUSTIVE` | Profil unbeaufsichtigter Operationen. |
| `TAXONOMY_AI_COPILOT_VERIFICATION_PASSES` | `1`; gültig 1–3 | Manueller Standard vor Anwendung des Profilminimums. |
| `TAXONOMY_AI_AUTOPILOT_VERIFICATION_PASSES` | `2`; gültig 1–3 | Unbeaufsichtigter Standard; `EXHAUSTIVE` verlangt weiterhin mindestens 2. |
| `TAXONOMY_AI_AUTOPILOT_MAX_ARCHITECTURE_NODES` | `50`; mindestens 1 | Knotengrenze der Architektursichten des manuellen Copiloten und Autopiloten; zusätzlich durch `TAXONOMY_LIMITS_MAX_ARCHITECTURE_NODES` begrenzt. |
| `TAXONOMY_AI_AUTOPILOT_ENABLED` | `false` | Erste ausdrückliche Freigabe unbeaufsichtigter Ausführung. |
| `TAXONOMY_AI_AUTOPILOT_PROVIDER` | leer | Expliziter, vollständig konfigurierter Autopilot-Anbieter passend zur `UNMETERED`-Erklärung. |
| `TAXONOMY_AI_AUTOPILOT_ON_REQUIREMENT_SAVE` | `true` | Startet bei vollständiger Bereitschaft eine unbeaufsichtigte Operation für eine neu gespeicherte unveränderliche Anforderungsversion. |
| `TAXONOMY_AI_AUTOPILOT_PROPOSE_SOLUTIONS` | `true` | Erzeugt bei Nicht-`STANDARD`-Autopilot-Läufen deterministische Lösungsverknüpfungen im Zustand `PROPOSED`. |
| `TAXONOMY_AI_AUTOPILOT_PROPOSE_PRODUCTS` | `true` | Erzeugt bei Nicht-`STANDARD`-Autopilot-Läufen deterministische Produktvorschläge im Zustand `CANDIDATE`. |
| `TAXONOMY_AI_AUTOPILOT_MAX_PROJECT_REQUIREMENTS` | `50`; gültig 1–500 | Maximale projektweite Auswahl; Überschreitungen werden abgewiesen und nie still gekürzt. |
| `TAXONOMY_AI_PRODUCT_PROPOSALS_MINIMUM_COVERAGE` | `25`; auf 0–100 begrenzt | Minimale überlappende bestätigte Taxonomieabdeckung eines deterministischen Produktvorschlags. |
| `TAXONOMY_AI_PRODUCT_PROPOSALS_MINIMUM_CONFIDENCE` | `0.25`; auf 0–1 begrenzt | Minimaler Anteil bestätigter Lösungsknoten, die das Produkt abdeckt. |
| `TAXONOMY_AI_MAXIMUM_RUNTIME_SECONDS` | `1800`; mindestens wirksam 60 | Maximale Koordinator-Wartezeit je Durchlauf. Der persistierte Job bleibt anschließend wiederaufnehmbar. |
| `TAXONOMY_AI_COORDINATOR_MAX_CONCURRENT_OPERATIONS` | `4`; gültig 1–64 | Zahl verschiedener parallel koordinierter Copilot-/Autopilot-Operationen. Parallelisiert keine Durchläufe derselben Operation. |
| `TAXONOMY_AI_COORDINATOR_QUEUE_CAPACITY` | `100`; gültig 1–10000 | In-Memory-Koordinatorwarteschlange. Nach Kapazitätsabweisung bleiben persistierte Operationen wiederaufnehmbar. |

Der Portfolio-Analyse-Worker ist ein getrennter Ausführungspool. Seine Einstellungen sind `TAXONOMY_PORTFOLIO_ANALYSIS_WORKER_CONCURRENCY`, `TAXONOMY_PORTFOLIO_ANALYSIS_WORKER_QUEUE_CAPACITY` und `TAXONOMY_PORTFOLIO_ANALYSIS_WORKER_SHUTDOWN_SECONDS`. Eine höhere Koordinatorgrenze beschleunigt keinen einzelnen Anbieteraufruf und kann den Rate-Limit-Druck erhöhen.

Wirksame Bereitschaft und Begründung sind hier sichtbar:

```text
GET /api/ai-automation
```

## Menschliche Freigabegrenze

Der Autopilot bereitet Nachweise und Vorschläge vor. Er darf nicht selbstständig:

- Taxonomie- oder Relationszuordnungen bestätigen;
- organisatorische Verantwortung verbindlich festlegen;
- ein Produkt auswählen oder eine Beschaffung autorisieren;
- eine freigegebene Architektur überschreiben;
- einen Entwurfszweig in einen freigegebenen Zweig mergen.

Erzeugte Lösungen bleiben `PROPOSED`, Produkte bleiben `CANDIDATE`. Jede verbindliche Entscheidung benötigt eine menschliche Freigabe.
