# Vergleich der fachlichen Pflichtpfade

Der zurückgehaltene Referenzfall FIBF-001 beruht auf der Veröffentlichung *FFM Business Use Cases for Procure-to-Pay* des US-Finanzministeriums, Ausgabe FY 2024. Im Fall 040.FFM.L1.01 beschreiben die Ereignisse 4 bis 9 auf den gedruckten Seiten 6 und 7 den Abgleich der Rechnung mit Bestellung und Wareneingang, die Mittelprüfung und die Zahlungsanforderung. Für die fiktive Organisation wurde eine deutsche Anforderung formuliert. Die Sperre bei ausstehender Rückmeldung und die offene Wahl des Übermittlungswegs sind Vorgaben dieses Testfalls. [Veröffentlichung des US-Finanzministeriums](https://ussm.gsa.gov/assets/files/downloads/fm/Financial-Business-Use-Cases-2024/FMCF-2_FFM%20Business%20Use%20Cases%20040%20Procure-to-Pay_FY%202024%20Release.pdf)

## Sechs gespeicherte Analysen vom 6. Dezember 2026

**Bei acht Aufrufen deckte keiner der sechs Entwürfe einen vollständigen Pflichtpfad ab.** Bei der Vergabe und beim Webauftrag beschrieb der Kandidat jeweils einen bislang fehlenden Teilübergang. Im zuvor zurückgehaltenen Zahlungsfall änderte sich die fachliche Bewertung nicht. Die drei Datendateien enthalten die unabhängigen Einzelurteile, die zugehörigen Auszüge aus dem nativen Snapshot, die Aufrufbegrenzung sowie Prüfsummen der Exporte und Providerquittungen.

| Fall und Beleg | Hauptweg vorher → nachher | Ausnahme vorher → nachher | Vollständige Pfade vorher → nachher | Sekunden bis zum ausgewerteten Teilstand vorher → nachher | Frische Antworten von acht vorher → nachher |
|---|---|---|---|---:|---:|
| [FIBF-001 · Rechnung bis Zahlungsanforderung](FIBF-001.json) | fehlt → fehlt | teilweise → teilweise | 0/2 → 0/2 | 83,375 → 7,821 | 7 → 0 |
| [PROC-001 · Vergabeentscheidung](PROC-001.json) | teilweise → teilweise | fehlt → teilweise | 0/2 → 0/2 | 4,816 → 23,149 | 0 → 2 |
| [WQW-001 · Hintergrundverarbeitung](WQW-001.json) | fehlt → teilweise | fehlt → fehlt | 0/2 → 0/2 | 39,297 → 56,019 | 3 → 5 |

**FIBF-001.** Die Finanzierungsvoraussetzung und die Sperre bei fehlender Rückmeldung wurden in beiden Ständen als offene Schritte erkannt. Rechnungseingang, Abgleich mit Bestellung und Wareneingang, validierte Rechnung und die offene Wahl des Übermittlungswegs fehlen jeweils als eigenständige Nachweise. Der Wortlaut der Anforderung blieb erhalten. Keine der beiden Architekturen enthielt einen Modellknoten oder eine Beziehung.

**PROC-001.** Der Kandidat ordnet das Lesen des Bewertungsberichts der Vergabefunktion zu. Die Erteilung des Zuschlags bleibt ein offener Schritt. Die Rückgabe desselben Berichts an das Gremium ist erstmals als eigener bedingter Übergang beschrieben. Ihre Umsetzung bleibt unbestätigt. Der reguläre PDF-Export zeigt den fachlichen Teilstand mit drei Elementen und einer gerichteten Beziehung. [Architekturbericht zur Vergabe (PDF, sieben Seiten)](PROC-001-Architekturbericht.pdf)

**WQW-001.** Der Kandidat ordnet die Statusabfrage dem Datenzugriff und die asynchrone Übergabe dem Warteschlangendienst zu. Beide Schritte haben ein offenes Ziel. Die Auftragskennung wurde bis zum Abruf des eigenen Ergebnisses nicht durchgängig verfolgt. Die Quellenrollen für Neustarterhalt und die Vermeidung doppelter Ergebnisse wurden gefunden. Ein modellierter Wiederanlaufpfad fehlt.

In allen sechs Entwürfen fand der Prüfer **null unbelegte Zusatzpflichten**. Keiner erreichte die vorab definierte Brauchbarkeitsschwelle. Deshalb bleibt die Zeit bis zum fachlich brauchbaren Entwurf für alle sechs leer. Die gemessenen Zeiten beziehen sich auf den ersten gespeicherten Teilstand und enthalten gegebenenfalls Wartezeit auf den getrennten Antwortgeber. Jeweils acht Antworten wurden zugestellt. Bereits beantwortete identische Anfragen wurden nach struktureller Normalisierung erneut zugestellt. Alle acht Anfragen des zurückgehaltenen Falls waren im Kandidaten identisch wiederverwendbar. Ein Lauf je Arm mit unterschiedlichem Wiederverwendungsanteil erlaubt keine belastbare Aussage zur Laufzeit eines Inferenzdienstes.

### Bedingungen des Laufs

Der Ausgangsstand war `70b08573f90022b448b6350fad3793e706873b7f`. Der veränderte Programmstand entspricht dem Git-Baum `b7e1f104efd06e749237d1c70628613068f5b7d7` (veröffentlicht unter Commit `2f23cb243732`). Die Build-Metadaten der vor diesem Commit kompilierten Anwendung nennen noch den Ausgangs-Commit. Die neuen Rollen sind im gespeicherten Vergabe- und Webauftragsmodell sichtbar.

Jedes Paar verwendete dieselben Eingabebytes, dieselbe deutschsprachige Analyse, denselben Anbieter und dasselbe Modell (`CUSTOM_OPENAI`, `assistant-source-fragments`), dieselbe Auswahl an Katalogwurzeln, denselben C3-Fingerabdruck und dasselbe Aufrufbudget. Die Anfragen enthielten `candidateReview=true`, `architectureFragments=true`, den vollständigen Suchmodus und höchstens 48 Architekturknoten. PROC-001 beschränkte sich auf BP und IP. Die anderen beiden Fälle nutzten BP, BR, CP, CI, CO, CR, IP und UA. Pro Anforderung wurde eine Version in einem neuen Projekt angelegt und genau ein Abschnitt mit acht Beziehungsaufrufen ohne automatische Fortsetzung ausgeführt. Weitere Budgets wurden für diesen Vergleich nicht gemessen. Ein unterbrochener PROC-Versuch erzeugte keinen Snapshot. Der anschließend vollständig beobachtete Lauf ist ausgewiesen. Die Vergleiche beruhen auf den regulären Projekt-, Analyse-, Snapshot- und Entscheidungsbericht-APIs.

Die sechs Analyseanfragen aktivierten die Architekturfragmente und enthielten keine `publicAdministrationRevision`. Sie messen die Änderung der Workflow-Erkennung. Der separate Browserlauf prüft Abruf und Auswahl veröffentlichter Referenzausgaben. Der Einfluss einer ausgewählten Verwaltungsausgabe auf die fachliche Pfadabdeckung wurde in diesem Vergleich nicht gemessen.

Das JSON zu jedem Fall enthält unter `artifacts` die für die unabhängigen Urteile relevanten Snapshot-Felder mit identischen Feldnamen und Arraypositionen. Umfangreiche Katalog-, Scoring- und Laufzeitfelder wurden im veröffentlichten Auszug weggelassen. Die SHA-256-Werte für Snapshots beziehen sich auf die vollständigen vom Client gespeicherten JSON-Dateien. Die Export-Prüfsummen beziehen sich auf die ausgelieferten Dateibytes. Die synthetischen Originaltexte lassen sich aus `artifacts.baseline.snapshotExcerpt.analysis.architectureView.originalRequirementText` verlustfrei wiederherstellen.

## Durchführung und Bewertung

1. Der Analyseclient erhält den [Originaltext](../cross-sector-acceptance/inputs/FIBF-001.txt). Ein separater Antwortgeber beantwortet die tatsächlichen Modellanfragen der Anwendung. Das [Testdrehbuch](../reference-architecture-playbook.md) beschreibt die regulären Portfolio-APIs für Projekt, Anforderung, Analyse und Snapshot. Die Referenzveröffentlichung und die [acht Prüfkriterien](../reference-path-oracles/FIBF-001.json) verbleiben beim Prüfer. Vor dem ersten Lauf wurden die SHA-256-Prüfsummen des Originals (`a3914d7d6b699eb9dc08f59279c25cf589ead2080690f1954a8ea0669a2d0e56`) und der Prüfkriterien (`d48d3f4c2788dcf5c02aa0cc354f9f39bd6a9b08f977024e40355fb1d00355d3`) festgehalten.
2. Unveränderten Ausgangsstand und Kandidaten in separaten Projekten ausführen. Eingabebytes, Anbieter, Modell, Katalogwurzeln, Profil und Aufrufbudget müssen vergleichbar sein. Anbieterquittungen, frische und wiederverwendete Antworten, Softwarestand, Empfängerdokumente und die gespeicherten Snapshotdateien aufbewahren.
3. Der Prüfer bewertet die sechs Pflichten und beide Pfade anhand der tatsächlich modellierten Objekte und gerichteten Beziehungen. Für jedes Urteil werden die Begründung, die Fundstellen im Snapshot sowie die SHA-256-Werte von Snapshot und Prüfkriterien in `independent-review.json` gespeichert. Eine Quellenreferenz allein belegt keine modellierte Übergabe. Als unbelegter Zusatz zählt eine als erforderlich dargestellte Pflicht ohne Grundlage im Auftrag. Gekennzeichnete Lösungsoptionen separat ausweisen. Für diesen Vergleich gilt ein Entwurf als fachlich brauchbar, wenn beide Pflichtpfade nachvollziehbar sind und keine als verbindlich dargestellte Pflicht dem Auftrag widerspricht. Die Zeit reicht vom ursprünglichen Analyseauftrag bis zum ersten hierfür akzeptierten Snapshot. Wird das Ziel verfehlt, bleibt der Zeitwert leer.
4. Dasselbe Verfahren auf die bereits bekannten Fälle [Vergabeentscheidung](../reference-path-oracles/PROC-001.json) und [Hintergrundverarbeitung](../reference-path-oracles/WQW-001.json) anwenden. Sie prüfen die gezielt bearbeiteten Schwächen. Den neu hinzugenommenen Fall FIBF-001 gesondert ausweisen.

Für beide `V1`-Verzeichnisse mit jeweils unabhängig geprüftem Snapshot den Auswerter lokal starten. Die Ausgabedatei muss neu sein.

```sh
./mvnw -pl taxonomy-app -am test -Dtest=ReferenceBudgetCampaignTest \
  -Dsurefire.failIfNoSpecifiedTests=false \
  "-Dtaxonomy.reference.series=$CANDIDATE_CAPTURE/V1" \
  "-Dtaxonomy.reference.baselineSeries=$BASELINE_CAPTURE/V1" \
  "-Dtaxonomy.reference.oracle=$PWD/docs/testing/reference-path-oracles/FIBF-001.json" \
  "-Dtaxonomy.reference.output=$PWD/target/FIBF-001-comparison.json"
```

Beide Ergebnisse enthalten die Zahl belegter und erwarteter Pfade, deren Anteil, die getrennten Urteile über Haupt- und Ausnahmeweg, unbelegte Zusätze und den ersten fachlich akzeptierten Stand. Bei einem unbewerteten Pfad bleibt der Anteil leer. Für die Zuordnung der Providerquittungen zusätzlich `taxonomy.reference.source`, `taxonomy.reference.spool` und `taxonomy.reference.baselineSpool` setzen. Laufzeiten eines betreuten Endpunkts enthalten die Zeit zum Erstellen seiner Antworten.
