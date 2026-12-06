# Hierarchischer Entscheidungs- und Begründungsbericht

Der **hierarchische Entscheidungs- und Begründungsbericht** dokumentiert, wie eine Anforderung durch die Taxonomiehierarchie geführt wurde und weshalb die Analyse bei einem oder mehreren konkreten Blattknoten endet. Er ist ein eigenständiger Nachweis neben dem Architekturbericht: Der Architekturbericht erläutert die resultierende Architekturansicht, der Entscheidungsbericht erläutert die Hierarchieentscheidungen, aus denen die klassifizierten Blattkandidaten hervorgegangen sind.

## Inhalt des Berichts

Der Bericht steht als DOCX, eigenständiges HTML und strukturiertes JSON zur Verfügung. Der gewählte Umfang bestimmt die enthaltenen Abschnitte. Ein vollständiger Bericht enthält:

- eine Titelseite mit Anforderung und Dokumentstatus sowie Herkunftsnachweise zu Taxonomy-Anwendungsversion, Build-Commit, Version des Taxonomiekatalogs, SHA-256 der Katalogdatei, SHA-256 des tatsächlich geladenen Datenbestands, SHA-256 des Analysesnapshots, Repository-/Workspace-/Branch-/Commit-Kontext, KI-Anbieter, Erzeugungszeitpunkt und erzeugendem Account;
- eine Kurzfassung mit dem am höchsten bewerteten tatsächlichen Blattknoten und dem vollständigen Entscheidungspfad von der Wurzel bis zum Blatt einschließlich einer kurzen Begründung für jeden Schritt;
- genau ein Kapitel für jeden tatsächlichen Vaterknoten, dessen direkte Kinder mindestens einen Wert größer 0% besitzen;
- in jedem Kapitel eine deterministisch erzeugte Grafik aus Vaterknoten und sämtlichen direkten Kindern mit absolutem Relevanzwert und Pfadstatus; im Word-Bericht veranschaulichen Balken auf einer gemeinsamen Skala die Relevanz;
- eine Vergleichstabelle mit lokalem Anteil am Vaterwert, Rang, Kennzeichnung des innerhalb der Geschwistergruppe führenden Knotens und ursprünglichen KI-Begründungen, soweit vorhanden, sowie eindeutig gekennzeichneten deterministischen Ersatztexten;
- eine Rangliste positiv bewerteter tatsächlicher Blattknoten, Hinweise, Vollständigkeitsangaben und technische Nachweise;
- auf jeder Seite eine Fußzeile mit Erzeugungszeitpunkt, Account, Taxonomy-Version, Taxonomiedaten-Version und den Feldern `Seite X von Y`.

### Word-Bericht lesen und navigieren

Der Exportdialog beginnt mit **Standard**, kurzem Inhaltsverzeichnis und **Automatisch (Querformat)**. Der Inhaltsumfang und das Baumlayout sind unabhängig: Auch **Vollständig** kann grafische Bäume enthalten. **Tabelle** bleibt ausdrücklich auswählbar.

Am Anfang steht eine kompakte Vergleichstabelle über jede ausgewählte Teiltaxonomie mit gespeicherter Bereichsrelevanz, Bewertungsstand, vollständigem repräsentativem Codepfad und kurzen Auszügen aus den gespeicherten Begründungen. Vollständige Bezeichnungen und Originaltexte stehen an den verlinkten Zielen. Bereiche mit 0%, noch unbewertete Bereiche und gleich bewertete führende Ergebnisse bleiben erkennbar. Eine Zusammenfassung von Unterknoten ersetzt keine fehlende Bereichsbewertung.

Die folgenden Baumgrafiken stellen die Hierarchie und die effektive Relevanz als Zahlen und Balken dar. Lange Bezeichnungen werden umgebrochen. Große Bäume erhalten vollständige Folgeseiten mit übergeordnetem Kontext. Der Knotenschlüssel bei der Grafik führt auch im kompakten Bericht zur jeweiligen vollständigen Originalbegründung. Dort führt ein Rückverweis zum Baum der Teiltaxonomie. Gleiche Texte mit gleicher Herkunft können einen gemeinsamen Begründungsblock verwenden; die zugehörigen Knotencodes bleiben einzeln verlinkt.

Einzelentscheidungen und Begründungen stehen vor den umfangreichen Architektur- und Herkunftsnachweisen. Eine kurze Quellenangabe und ein Hinweis auf unvollständige Ergebnisse bleiben am Anfang sichtbar. Der Export verwendet die gespeicherten Ergebnisse und ruft kein Modell für neue Begründungen auf. Hinweise zur Auswahl einzelner Abschnitte stehen im [Benutzerhandbuch](USER_GUIDE.md#configurable-decision-report).

**Kompakt** enthält standardmäßig Übersicht und Bäume sowie die zugehörigen vollständigen Originalbegründungen. Kurze Kartenauszüge verweisen auf diese Texte, auch wenn Entscheidungskapitel und ausführliche Evidenz nicht ausgewählt sind. Die kurzen Quellen- und Statusangaben bleiben vor den Bäumen sichtbar.

<a id="source-process-review"></a>
## Fachablauf im Originaltext und Realisierung im Modell prüfen

Enthält das gespeicherte Nachweisregister ab Version 7 passende Formulierungen, zeigt **Fachablauf aus dem Originaltext** im Word- oder HTML-Bericht, wer welchen Gegenstand mit welcher Handlung an wen übergibt. Die Fundstellen für Absender, Verb, Gegenstand und Empfänger beziehen sich auf genau die gespeicherte Textversion. Bei einem unmittelbar anschließenden „Andernfalls“ kann der Bericht auf die zugehörige Bedingung zurückverweisen. Im JSON stehen Originaltextbezüge und UTF-16-Positionen in `requirementEvidence.sourceProcessReview`. Ältere eingefrorene Register behalten ihren damaligen Inhalt.

Prüfen Sie zuerst Wortlaut, Bedingung und Empfänger. Prüfen Sie anschließend im Architekturergebnis, welche Modellobjekte und gerichteten Beziehungen diese Pflicht tatsächlich stützen. Bei der [versiegelten Probe](../testing/cross-sector-acceptance/source-process/README.md) ließen sich alle drei Übergaben im Text belegen. Der zugehörige Teilsnapshot enthielt dennoch kein C3-Element und keine bestätigte Modellbeziehung. Mehrdeutige Bedingungen und fehlende Realisierungsbelege bleiben fachlich zu klären.

## Dokumentsprache

**Dokumentsprache** bietet **Wie Analyse**, **Wie Oberfläche**, **Deutsch** und **Englisch**. Ohne explizite Angabe verwendet der Bericht die aufgezeichnete Analysesprache; bei älteren Ergebnissen ohne Sprachangabe gilt die Anfrage-/Oberflächensprache. Ein explizites `language=de` oder `language=en` hat Vorrang.

Die Auswahl lokalisiert generierte Überschriften und Beschriftungen. Gespeicherte KI-Begründungen behalten ihren Originaltext; der Export löst keine Übersetzung oder neue Bewertung aus. Die separate **KI-Antwortsprache** legt die Sprache neuer Analysen fest. `analysisLanguage` bezeichnet aufgezeichnete Herkunft und bleibt bei unbekannten historischen Ergebnissen leer.

## Bedeutung der Prozentwerte

Die Werte sind **Relevanz- und Zuordnungswerte**, keine statistischen Wahrscheinlichkeiten.

- Die Taxonomie-Wurzelbereiche werden unabhängig auf einer Skala von 0 bis 100 bewertet. Ihre Werte müssen zusammen nicht 100 ergeben.
- Unterhalb eines Vaterknotens ist der absolute Kinderwert der bis zu diesem Kind weitergetragene Relevanzwert.
- Der lokale Anteil wird als `Kinderwert / Vaterwert × 100` berechnet und erläutert die Entscheidung innerhalb der Geschwistergruppe.
- Ein vorhandener Wert `0` steht im bewerteten Ergebnis. Bei Produkttreffern kann die Eignung unter dem Schwellwert liegen. Prüfen Sie Bewertungsart, ursprüngliche Begründung und gegebenenfalls Warnungen zur Elternbewertung.
- Ein fehlender Wert bedeutet: Der Knoten wurde nicht bewertet. Fehlend wird niemals als 0% dargestellt.

## Vollständigkeit und Dokumentstatus

Ein Bericht ist erst dann abschließend, wenn alle Wurzelbereiche bewertet wurden und für jeden positiven inneren Knoten sämtliche direkten Kinder einen Wert besitzen. Fehlen bei einem positiven Vaterknoten Kinderbewertungen oder endet die Analyse vor einem tatsächlichen Blatt, wird der Bericht deutlich als Entwurf gekennzeichnet. Positive Vaterknoten, deren vollständig bewertete Kinder sämtlich 0% erhalten, bleiben nur dann ungelöst, wenn kein validierter strukturierter `productCoverageGap` vorliegt. Belegt dieser Nachweis die vollständige erfolglose Bewertung der konkreten Produkte, ist die Produktabdeckungslücke eine abgeschlossene Feststellung und der Bericht erhält `FINAL_WITH_WARNINGS` statt `DRAFT_INCOMPLETE`.

Mögliche Zustände:

- `FINAL`
- `FINAL_WITH_WARNINGS`
- `DRAFT_INCOMPLETE`
- `NO_RESULT`

## Nachvollziehbarkeit und Reproduzierbarkeit

Bei der Berichterzeugung wird die abgeschlossene Analyse nicht nachträglich durch eine KI uminterpretiert. Der Bericht übernimmt die ursprünglichen Begründungen aus dem Scoring, verändert keine Werte und keine Hierarchiebeziehungen und kennzeichnet deterministische Ersatzbeschreibungen ausdrücklich. Bei einem Bericht aus einem unveränderlichen Projekt-Analysesnapshot wird die darin
serialisierte vollständige Taxonomiehierarchie verwendet. Der aktuelle Katalog wird nicht
mit historischen Scores vermischt. Drei voneinander unabhängige SHA-256-Fingerabdrücke
werden dokumentiert:

1. die konfigurierte Katalogressource bei Ad-hoc-Berichten beziehungsweise der Hinweis,
   dass die historische Quelldatei im Snapshot nicht separat gespeichert wurde;
2. die tatsächlich verwendete aktuelle oder eingefrorene Taxonomiehierarchie;
3. der konkrete Analysesnapshot, aus dem der Bericht erzeugt wurde.

Zusätzlich werden der im Snapshot gespeicherte Taxonomie-Fingerabdruck und der
Prompt-Fingerabdruck ausgegeben. Weicht der Fingerabdruck der eingefrorenen Hierarchie
vom gespeicherten Wert ab, erhält der Bericht einen ausdrücklichen Prüfhinweis.

Der Analyse-Fingerabdruck umfasst Anforderung, Anbieter, Status, sortierte Bewertungen, sortierte Begründungen, dokumentierte Abweichungen und validierte Produktabdeckungslücken. Derselbe Taxonomie- und Analysestand führt damit zum selben fachlichen Entscheidungsinhalt; lediglich Erzeugungsmetadaten wie Zeitpunkt und Account ändern sich.

## Extension-Architektur

Die Funktion ist als Berichtsfamilie `decision-rationale` über die vorhandene
Spring-freie SPI `ReportRendererExtension` eingebaut. Die Renderer-Registry adressiert
Renderer nun über das Paar `(reportTypeId, formatId)`. Die bisherigen Architekturformate
bleiben damit `architecture/markdown`, `architecture/html`, `architecture/docx` und
`architecture/json`; die neue Berichtsfamilie registriert:

- `decision-rationale/docx`
- `decision-rationale/html`
- `decision-rationale/json`

Über `/api/extensions` werden die Extension-IDs `decision-rationale:docx`,
`decision-rationale:html` und `decision-rationale:json` sichtbar. Der Controller enthält
keine formatspezifische Renderlogik: Er erzeugt das vertrauenswürdige Berichtsmodell und
delegiert an die Registry. Ein weiteres Ausgabeformat kann deshalb durch genau einen
zusätzlichen Renderer ergänzt werden, ohne den Controller zu ändern.

Dies ist ein Classpath-Extension-Point entsprechend der bestehenden Taxonomy-Architektur.
Beliebige externe JARs werden derzeit nicht zur Laufzeit nachgeladen.

## REST-API

```http
GET  /api/decision-report/formats
POST /api/decision-report/docx
POST /api/decision-report/html
POST /api/decision-report/json
Content-Type: application/json
```

Beispiel:

```json
{
  "businessText": "Bereitstellung einer sicheren integrierten Kommunikationsfähigkeit für Einsatzteams.",
  "scores": {
    "CO": 90,
    "CO-1000": 70,
    "CO-1010": 55
  },
  "reasons": {
    "CO": "Die Anforderung betrifft unmittelbar Kommunikationsdienste.",
    "CO-1000": "Diese Kategorie bildet die benötigte Dienstfamilie am besten ab.",
    "CO-1010": "Dieser konkrete Dienst entspricht dem beschriebenen Bedarf am genauesten."
  },
  "provider": "GEMINI",
  "analysisStatus": "SUCCESS",
  "discrepancies": [],
  "productCoverageGaps": [],
  "language": "de"
}
```

Der Server ermittelt den erzeugenden Account sowie den maßgeblichen Repository-/Workspace-/Branch-/Commit-Kontext aus der authentifizierten Anfrage. Vom Client übermittelte Identitäts- oder Fußzeilenangaben werden nicht akzeptiert.

Die Antwort enthält zusätzlich folgende Prüfüberschriften:

- `X-Taxonomy-Data-SHA256`
- `X-Taxonomy-Analysis-SHA256`


### Bevorzugter Weg für vollständig verarbeitete Anforderungen

Für Anforderungen aus dem Projektportfolio wird der Bericht unmittelbar aus dem
unveränderlichen Analysesnapshot erzeugt:

```http
GET /api/projects/{projectId}/snapshots/{snapshotId}/decision-report/formats
GET /api/projects/{projectId}/snapshots/{snapshotId}/decision-report/docx?language=de
GET /api/projects/{projectId}/snapshots/{snapshotId}/decision-report/html?language=de
GET /api/projects/{projectId}/snapshots/{snapshotId}/decision-report/json?language=de
```

Dieser Weg ist gegenüber dem Ad-hoc-Endpunkt zu bevorzugen. Er verwendet serverseitig
und mandantensicher den gespeicherten Anforderungstext, die Anforderungsversion, den
ursprünglichen Provider und das Modell, Scores, Gründe, Taxonomie- und
Prompt-Fingerabdruck, Ersteller und Erstellungszeit, Repository-/Workspace-/Branch-/Commit-
Provenienz sowie die im Analyse-Payload eingefrorene vollständige Hierarchie. Ein Browser
kann diese Nachweisdaten nicht überschreiben. Snapshots ohne eingefrorene Hierarchie
werden nicht scheinbar reproduzierbar gerendert, sondern mit einem Konflikt abgelehnt.

Die Anforderungsdetailseite zeigt für den ausgewählten Snapshot direkte Download-Aktionen
für DOCX, HTML und JSON. Sie verwendet dafür den zentralen `TaxonomyPortfolioApi`-Client
und konstruiert keinen abweichenden Projekt-API-Pfad im Seitenmodul.

## Benutzeroberfläche

Nach einer Analyse bietet der Exportbereich folgende Aktionen:

- **Entscheidungsbericht (.docx)**
- **Entscheidungsbericht (.html)**
- **Entscheidungsbericht (.json)**

Beim Ad-hoc-Export übermittelt der Browser die im aktuellen Analysesitzungszustand gehaltenen Bewertungs- und Begründungskarten. Der Bericht kennzeichnet deshalb ausdrücklich, dass er nicht an einen unveränderlichen Projekt-Analysesnapshot gebunden ist. Auch importierte gespeicherte Analysen können exportiert werden; fehlende Anbieter- oder Statusangaben werden dabei ausdrücklich als unbekannt ausgewiesen und nicht erfunden.

## Betriebliche Konfiguration

```properties
taxonomy.catalogue.resource=classpath:data/C3_Taxonomy_Catalogue_25AUG2025.xlsx
taxonomy.report.time-zone=Europe/Berlin
git.commit.id=${GIT_COMMIT:${GITHUB_SHA:unknown}}
```

Bei Release-Builds liefert `BuildProperties` die Anwendungsversion; `GitProperties` beziehungsweise `git.commit.id` liefert den Build-Commit. Nicht verfügbare Metadaten werden als `unknown` dargestellt und niemals durch einen scheinbar plausiblen Wert ersetzt.

## Word-Berichte aus unveränderlichen Snapshots

Die Architekturansicht bietet **Architektur als Word** und **Entscheidungen als Word** für die ausgewählte gespeicherte Analyse:

- `GET /api/projects/{projectId}/snapshots/{snapshotId}/architecture-report/docx?language=de`
- `GET /api/projects/{projectId}/snapshots/{snapshotId}/decision-report/docx?language=de`

Beide verwenden dieselbe gespeicherte Anforderungsversion, Entscheidungsevidenz und den persistierten Architekturgraphen. Aktuelle Katalogauswahlen, Präferenzen und Vorschläge berechnen den Graphen nicht erneut. Beide enthalten Architekturübersicht, begrenzte Detailabbildungen, vollständige Element- und Beziehungsinventare, Empfehlung, dokumentierte Lücken und Herkunftsnachweise. Der Entscheidungsbericht enthält außerdem alle Vaterknoten und Alternativen im verlinkten Entscheidungsbaum sowie sämtliche Entscheidungskapitel. Offene Bewertungen und gespeicherte Nullwerte sind unterscheidbar.

`X-Taxonomy-Snapshot-Id` und `X-Taxonomy-Graph-SHA256` kennzeichnen die gemeinsame Quelle. Dieselben Werte stehen in den Dokumenteigenschaften `taxonomy.snapshot.id` und `taxonomy.graph.sha256`. Der Graphen-Fingerabdruck umfasst alle eingefrorenen Knoten- und Beziehungsdaten einschließlich Container-Metadaten, ohne veränderliche Anzeigetitel. Er unterscheidet sich vom rein semantischen Fingerabdruck der Austauschformate.

Überschriften, fertig befüllte Inhaltsübersichten mit internen Kapitelverknüpfungen, wiederholte Tabellenköpfe, nummerierte Beschriftungen und Bildbeschreibungen sind native OOXML-Strukturen. Der Export berücksichtigt die gewählte Verzeichnistiefe und funktioniert ohne leeres Inhaltsverzeichnisfeld oder automatische Feldaktualisierung beim Öffnen. Die Navigation verwendet Kapitelverknüpfungen; Seitenzahlen werden nicht geschätzt. Die Detailansichten umfassen alle Knoten und Beziehungen mit höchstens 12 Knoten und 18 Beziehungen je Abbildung sowie mindestens 8pt für Knotenbeschriftungen. Mehr als 500 Knoten, 1.000 Beziehungen oder 250 Detailansichten werden mit HTTP 409 abgewiesen; Graphen werden niemals still gekürzt. Fehlende oder widersprüchliche eingefrorene Evidenz führt ebenfalls zu 409.

`language=en` wählt englische generierte Beschriftungen. Gespeicherte Evidenz und administrativ gepflegte Vorlagentexte bleiben unverändert. Der Entscheidungsbericht verwendet weiterhin den versionierten DOTX-Body-Marker und Dekorator; eigene Formatvorlagen, Kopf- und Fußzeilen, Logos und Vorlagenidentität bleiben erhalten. `/api/report/docx` bleibt der strukturierte **Ad-hoc-/Live-Bericht** ohne behauptete Snapshot-Herkunft.

Die Akzeptanzprüfung prüft Quellenparität und semantische Vollständigkeit und rendert beide Word-Dateien mit LibreOffice/Poppler. Dies ist keine Produktzertifizierung für Microsoft Word.

Für die vollständige Prüffallausgabe gelten weiterhin Render-QA-Grenzen von 74 Entscheidungsseiten und 12 eigenständigen Architekturseiten. Die Prüfung kontrolliert zusätzlich Evidenzabdeckung, Lesbarkeit, leere Seiten und verwaiste Überschriften. Kompakte Beziehungskennungen entfallen dort, wo sie Knoten verdecken würden; native Beziehungsschlüssel und Inventare erhalten jede Kennung, Quelle, jedes Ziel und jeden Typ.

## Visio-Zeichnungen als PDF

Wählen Sie im Dialog für den Entscheidungsbericht **Visio PDF (.pdf)**, um die ausgewählten Entscheidungsbäume und eine vorhandene Snapshot-Architektur als feste Zeichnungsseiten auszugeben. **Visio (.vsdx)** liefert dieselben Zeichnungen mit bearbeitbaren Shapes und Verbindern. Beide Formate verwenden die gewählte Berichtssprache und die aufgezeichneten Daten.

Bei **Am Bildschirm erkunden** richtet sich die Seitengröße nach der jeweiligen Zeichnung. **Als Wandplan drucken** verwendet das gewählte Papierformat für alle Seiten, von A4 bis A0 im Querformat (Voreinstellung A1). Beide Varianten starten ohne Berichtsanhang. Aktivieren Sie **Berichtsanhang hinzufügen**, wenn Sie die ergänzenden Seiten benötigen. Der Bedienweg für Papierwahl und Druckvorschau steht im [Benutzerhandbuch](USER_GUIDE.md#configurable-decision-report).

Für den PDF-Export benötigt der Anwendungsserver LibreOffice Draw und die Poppler-Werkzeuge `pdfunite` und `pdfinfo`. Die Programme `soffice`, `pdfunite` und `pdfinfo` müssen im PATH des Dienstkontos liegen. Aktivieren Sie `taxonomy.reporting.visio-pdf.enabled=true` und starten Sie die Anwendung neu. Die Option ist standardmäßig ausgeschaltet. Jede Instanz verarbeitet jeweils einen Auftrag mit einem eigenen temporären LibreOffice-Profil. Bei belegtem Konverter antwortet der Server mit HTTP 503. Der Download kann erneut gestartet werden. Die externen Prozesse teilen sich ein Zeitlimit von 90 Sekunden. Der Konverter unterstützt den vollständigen nativen Export mit 32 Diagrammseiten und 128 Belegseiten sowie bis zu 32 MiB Quell-XML. Bei der Konvertierung gelten 32 MiB für die ZIP-Datei, 64 MiB für ihren entpackten Inhalt und insgesamt 512 MiB für die temporären Einzelseitenpakete. Die PDF-Ausgabe ist auf 64 MiB begrenzt.

Einen lokalen Taxonomy-VSDX-Export können Sie auf einem Arbeitsplatz mit Java-25-JDK, LibreOffice Draw und Poppler konvertieren. Rufen Sie im Hauptverzeichnis des Repositorys den folgenden Befehl mit einem neuen Zieldateinamen auf.

```sh
java taxonomy-reporting/src/main/java/com/taxonomy/reporting/render/decision/VisioDrawingPdf.java entscheidung.vsdx entscheidung.pdf
```

## Sichtbarer Kontext in Diagrammexporten

SVG- und PDF-Exporte eines Snapshots zeigen den gespeicherten Analysestatus, Hinweise zu offener Arbeit und die Quellenidentität neben dem Graphen. Exporte der kanonischen Architektur zeigen Repository, Arbeitsbereich und Branch sowie den Checkpoint oder eine ausdrücklich noch nicht eingecheckte Revision. Diesen Kontext bei der Weiterverwendung der Zeichnung sichtbar lassen. Ein Teilergebnis wird durch den Export nicht vollständig.

Erzeugte Beschriftungen und erkannte Systemdiagnosen verwenden die angeforderte Berichtssprache. Gespeicherter Anforderungstext, ursprüngliche Begründungen und unbekannte Diagnosetexte behalten ihren aufgezeichneten Wortlaut. Die Bereinigung der eingebauten Word-Vorlage gilt für die Bootstrap-Vorlage; selbst verfasste Vorlageninhalte bleiben an ihren eigenen versionierten Vertrag gebunden.


## Entwurfsnachweise als Tabelle

Im Exportdialog stehen CSV und Excel (XLSX) für den aktuellen Berichtsfilter zur Verfügung. Die Kopfzeilen sind stabile englische Feldnamen. `row_kind` unterscheidet die registrierte Pflicht, das Ziel, ausgewählte Schritte, weitere geprüfte Einzelübergaben, externe Übergaben sowie offene Entscheidungen und Rückfragen. `sequence` zählt die ausgewählten Schritte ab 1. `witness_indices_zero_based` und `passage_index_zero_based` verweisen auf die Felder des JSON-Berichts derselben Auswahl. Die UTF-16-Quellstellen verwenden ein exklusives Ende.

Die Quellrevision steht in `source_sha256`, die ausgewählten Wurzeln in `report_roots`. Ein ursprünglicher Snapshot ohne bestätigte Übergaben kann weiterhin offene Pflichten ausweisen. Bedingungen und gegensätzliche Entscheidungen bleiben separat vom Status der Pflicht erkennbar. Die Entwurfsprüfung gibt Auskunft über Modellbelege. Die fachliche Abnahme erfolgt im Vorhaben.

CSV verwendet UTF-8, Komma und gekapselte Textfelder. Zum Schutz beim Öffnen in Tabellenkalkulationen erhalten formelähnliche Feldwerte ein führendes Apostroph. `csv_escaped_columns` nennt die betroffenen Spalten, sodass der Originalwert vollständig wiederherstellbar ist. Excel speichert Texte als Zeichenketten. Sehr lange Inhalte stehen in aufeinanderfolgenden Teilen derselben `logical_row`.
