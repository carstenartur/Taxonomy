# Such- und Rettungseinsatz als unabhängige Prüfung

Fachlicher Bezug ist [NAF 4.1, Kapitel 3, §26.2, Seite 135](https://www.nato.int/content/dam/nato/webready/documents/publications-and-reports/NATO-Architecture-Framework-v4-1-en.pdf#page=135).
Das Projekt prüft einen Ausschnitt der logischen Aktivitäten (L4). Die deutsche Eingabe und Gegenproben
sind eigene Testdaten. Die Illustration schreibt keine vollständige Zielarchitektur vor.

## Zwei getrennte Untersuchungen

1. **Komponentenprüfung** mit Node 24 im Projektstamm über `node tools/architecture-guidance/test.mjs`.
   [Gespeicherte Prüfergebnisse](component-results.json) betreffen ausschließlich den kontrollierten
   Wortlaut. Die Eingabe benennt Akteure, Rolle und Reihenfolge ausdrücklich. Der Parser verwendet keine
   SAR-Begriffe oder Soll-IDs. Ein Treffer bei dieser Formulierung belegt keine Übertragung auf freien Text.
   Gegenproben drehen einen Kontrollfluss um, entfernen den Rolleninhaber, verdoppeln eine Kante und verneinen
   einen Schritt. Im letzten Fall dürfen die Schritte vor und nach der Lücke nicht direkt verbunden werden.
2. **Produktvergleich** mit identischen Eingaben und getrennten Messläufen. Der Generator bekommt nur
   [requirement.txt](requirement.txt) und die Versuchsbedingungen. Die [Bewertungskriterien](oracle.json)
   sind für die anschließende Auswertung bestimmt. Keine Musterlösung als Suchkontext oder Modellbeispiel
   verwenden. Den Vergleich auf weitere, vorher unbekannte Texte ausdehnen und ihre Kriterien separat fixieren.

| Lauf | Bestand | Modell |
| --- | --- | --- |
| A | Bisherige Installation | aus |
| B | Erweiterter Referenzbestand | aus |
| C | Bisherige Installation | festgelegtes vLLM |
| D | Erweiterter Referenzbestand | dasselbe vLLM |

Vor der Ausführung beide Installationen mit gleicher Katalogausgabe und Konfiguration bereitstellen.
Die erweiterte Prüfung verändert den gespeicherten Graphen nicht. Den separaten Textentwurf
weder stillschweigend mit dem Analysegraphen vereinigen noch ausschließlich im verbesserten Arm
als gespeichertes Produkt werten. Gleiche Modellparameter und Vorwärmung dokumentieren.
Nicht unterstützte Fälle als fehlend ausweisen. Keine Anfragen aus einem Messlauf wiederverwenden.

## CPU-Vergleich auf GitHub Actions

Der Workflow [SAR functional design comparison](../../../.github/workflows/sar-reference.yml) vergleicht
die Basisrevision mit dem Test-Merge des PR auf demselben Linux-Rechner. Für beide verwendet er
dieselbe Maven-Konfiguration, denselben Test und eine bytegleiche Katalogdatei. Vor der Messung
kompiliert er beide Arbeitsbäume. Jeder Lauf startet eine neue JVM. C und D starten zusätzlich
jeweils einen lokalen vLLM-Dienst mit Qwen2.5-0.5B-Instruct. Der Kaltstart zählt zum Budget.
Die Revisionen von Modell und Image stehen in `settings.json`.

Jeder Lauf hat höchstens 600 Sekunden, vier CPU-Kerne, 12 GiB RAM und keine GPU. Eine gemeinsame
cgroup erfasst Maven, JVM und gegebenenfalls den Modellprozess. In C und D ist je eine Anfrage
mit höchstens 8192 Tokens einschließlich Antwort zulässig. Die Laufzeit umfasst auch den Start
des Adapters. Downloads, Kompilierung zur Vorbereitung und Auswertung liegen außerhalb der Messung.

Der Test ruft die lexikalische Vorschau über HTTP auf, verarbeitet den Fachentwurf und liest
die exportierte XLSX-Datei unabhängig wieder ein. Die Projektion übernimmt nur ausdrücklich
belegte Tätigkeiten und Akteure. Ein Datentransfer belegt keine Ablaufreihenfolge.
Vor der Erweiterung um explizite Schrittfolgen konnte diese Projektion nur vier der zehn
erwarteten Kanten ausdrücken. Beide Revisionen verwenden denselben Leser. Nur wenn der
Fachentwurf die Herkunft `EXPLICIT` ausgibt, darf der Leser eine wörtliche Rollenzuordnung
verwenden. Eine gerichtete Reihenfolge erfordert zusätzlich den gespeicherten Vorgänger
`follows` bzw. `from_step` in der exportierten Schrittzeile. Der Leser wertet keine Zeitangaben
im Anforderungstext aus. Die identischen Sollkriterien gelten für beide Revisionen.
Die SAR-Eingabe ist ein öffentlich bekannter Entwicklungsfall. Das Ergebnis erlaubt keine
Aussage über beliebige Texte. Eine Übereinstimmung zweier leerer Graphen belegt lediglich,
dass beim Export keine weiteren Elemente hinzukamen.
Die Diagnose erfasst die Validierung, die Anzahl der Schritte vor und nach der Übernahme und
bei Live-Aufrufen den Abbruchgrund des Modells. Die Rohantwort verbleibt im temporären Verzeichnis
und wird nach dem Durchgang gelöscht.
Die Messung erfasst weder eine gespeicherte Gesamtarchitektur noch die Bedienung im Browser.
Ein Einzellauf je Variante dient als Funktionsprüfung. Für belastbare Laufzeitaussagen
sind mehrere Durchgänge mit wechselnder Reihenfolge erforderlich.

### Beobachtung vom 28. Dezember 2026

[GitHub-Lauf 52246797032](https://github.com/carstenartur/Taxonomy/actions/runs/52246797032/job/161568619558)
vergleicht die Basis `3dea2a9` und den Test-Merge zu `463be87` mit der obigen Konfiguration.

| Lauf | Dauer in s | CPU-Zeit in s | Spitze in MiB | Modellaufrufe | Tokens | Knoten | Kanten |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| A | 68,35 | 172,58 | 3161 | 0 | 0 | 0/9 | 0/10 |
| B | 61,99 | 173,34 | 3112 | 0 | 0 | 0/9 | 0/10 |
| C | 123,14 | 269,23 | 6634 | 1 | 1767 | 0/9 | 0/10 |
| D | 135,41 | 297,49 | 6702 | 1 | 1767 | 0/9 | 0/10 |

Die Vorschau fand in allen vier Läufen keinen Ausgangsschritt. In C und D endete die
Modellantwort regulär. Bei allen fünf vorgeschlagenen Schritten fehlte die wörtliche
Verankerung von Akteur und Objekt im jeweils angegebenen Textabschnitt. Bei zwei Schritten
betraf das auch die Bedingung. Die Validierung übernahm keinen Schritt. Die fünf Textstellen
blieben offen. Die erneut gelesenen XLSX-Dateien enthielten dieselbe leere Projektion.
Dieser Fall zeigt weder einen Qualitätsgewinn noch einen belegten Geschwindigkeitsvorteil.
Die synthetische Komponentenprüfung und die Ergebnisse dieser Produktmessung sind getrennt zu lesen.

## Messschnittstelle

```bash
node tools/architecture-guidance/measure.mjs "$adapter" "$settings" "$new_run_directory"
node tools/architecture-guidance/evaluate.mjs "$new_run_directory"
```

Der Messbefehl startet ein lokal bereitgestelltes ausführbares Testprogramm je Arm in einem leeren
Arbeitsverzeichnis. Die Eingabe auf stdin ist JSON. `businessText` enthält den unveränderten Text.
`enhanced` wählt die Installation. Weitere Felder stehen in der folgenden Tabelle.
Das Programm muss im Testsystem die CPU- und Speichergrenzen durchsetzen und die tatsächlichen
Werte einschließlich gegebenenfalls separater Dienste ermitteln. Die Auswertung prüft gemeldete
Werte und beendet überlange Aufrufe. Das Arbeitsverzeichnis isoliert keine Berechtigungen.
Ein vertrauenswürdiges Programm ohne Zugriff auf die Bewertungsdaten verwenden.

| Konfiguration | Inhalt |
| --- | --- |
| baseRevision | Gemeinsamer Ausgangscommit als 40-stellige Git-Kennung |
| catalogueSha256 | Hash der gemeinsamen Katalogausgabe |
| cpuLimitMs, memoryLimitMiB, timeoutMs | Positive Ganzzahlen je Lauf |
| hardware | Gleiche Hardwarekennung für A bis D, einschließlich Prozessortyp, Kernzahl, Beschleuniger und Aufteilung |
| acceleratorLimitMs | Gemeinsames Zeitbudget für alle Beschleuniger. Für reine CPU-Messungen 0 |
| model | Explizite Modellversion oder null für ausschließlich A und B |
| callLimit, tokenLimit | Positive Budgets für C und D. Bei A und B setzt der Treiber beide auf null Anfragen bzw. null Tokens. |

Die Antwort auf stdout ist ein einzelnes JSON-Objekt. Es bestätigt `enhanced` sowie alle
Konfigurationsfelder einschließlich `timeoutMs` mit den effektiv verwendeten Werten. Zusätzlich liefert es
`calls`, `tokens`, `cpuMs`, `peakMiB`, `acceleratorMs` und `graph`, möglichst auch `exportGraph` aus der wieder
eingelesenen Lieferung. Modellfreie Arme melden null Anfragen und Tokens als Zahl 0.
Die CPU-Zeit umfasst alle beteiligten Prozesse einschließlich Inferenzserver. Die aktive
Beschleunigerzeit über alle Geräte in Millisekunden summieren, auch bei paralleler Arbeit.
Fehlende Telemetrie darf nicht als 0 gelten. Bei reinen CPU-Läufen ist die gemessene Gerätezeit 0.
Die Auswertung vergleicht identische Obergrenzen je Ressource, ohne CPU- und GPU-Zeit
gleichzusetzen. Sie belegt keine identische Zahl ausgeführter Rechenoperationen.
Die Wandzeit misst der Treiber einschließlich Prozessstart. Der Treiber gibt keine Zugangsdaten vor.
Für manuelle Messungen können stattdessen `A.json` bis `D.json` mit demselben Inhalt sowie
`elapsedMs`, `requirementSha256` und `settingsSha256` im Auswertungsverzeichnis liegen.

Beide Graphen verwenden `nodes` mit `id,type,label,line` und `edges` mit `source,type,target,line`.
Die Zeilen sind einsbasiert. Die Texte der Rollen und Tätigkeiten sind Belegstellen im Original.
Die Auswertung ordnet nach Typ und normalisiertem Wortlaut zu. Abweichende Formulierungen fachlich
nachprüfen, keine Ergebnis-IDs vorschreiben. Fehlende, mehrdeutige, doppelte, zusätzliche und
umgedrehte Verbindungen bleiben getrennt sichtbar. Eine gültige Struktur kann fachlich falsch sein.

Mit einem unvollständigen Vergleich oder fehlender Rückgabe aus dem Export endet die Auswertung mit Code 2.
Ohne Messdaten gibt es keine Aussage über Laufzeit, Exportqualität oder Verbesserung der Anwendung.
Für die visuelle Abnahme denselben gespeicherten Stand in der Architekturansicht und den Exporten prüfen.
Insbesondere auf schmalen und breiten Bildschirmen die Auswahl, die Lesbarkeit der Fundstellen,
das Öffnen bei laufender Aktualisierung, Tastaturfokus und die Rückkehr zum Diagramm überprüfen.
