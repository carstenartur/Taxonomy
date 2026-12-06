# Architektur und Originalquellen in den Exportformaten

Der [visuelle Vergleich](architekturvergleich.png), das [Architektur-PDF](architektur.pdf) und die [öffnbaren Originaldateien](exportbeispiele.zip) verwenden den gespeicherten Beschaffungsfall PROC-001 vom 6. Dezember 2026. Die Eingabe stammt aus dem [nativen Projektlauf](../README.md). Der Snapshot trägt die Kennung `afa1a0a3-a290-490c-97a4-f72901f70c88`. Er enthält vier Architekturelemente und zwei vorgeschlagene Beziehungen. Die Analyse ist als Teilergebnis gekennzeichnet.

![Sechs Ansichten der Beschaffungsarchitektur mit Geschäftsprozessen und Informationsprodukten](architekturvergleich.png)

## Was sich am Original überprüfen lässt

| Element | Gespeicherter Titel | Originalquelle aus der Katalogzeile | Originalreferenz aus der Katalogzeile |
| --- | --- | --- | --- |
| BP-1101 | Award Contract | NFR, FRP XXXII, 2) | NATO International Staff Procurement Manual |
| BP-1964 | Select Supplier | NATO Financial Regulations (NFR) and Financial Rules and Procedures (FRP), 12.3(f) | NATO International Staff Procurement Manual |
| IP-1158 | Evaluation Reports | — | — |
| IP-2070 | Financial Support Reports | — | — |

Die beiden Prozesse beziehen sich auf dasselbe Handbuch und nennen unterschiedliche Fundstellen. Der Katalogstand ist für beide `revision:eaef3709-369e-41a4-b123-b56c4c7afc18`. Er kennzeichnet die im Snapshot verwendete Taxonomie. Die Tabelle gibt die Originaltexte einschließlich Satzzeichen wieder. Für die zwei Informationsprodukte hat die gespeicherte Katalogzeile keine Quellenangabe. Die Publikation des verwendeten Architekturbausteins kann zusätzlich im Bericht erscheinen und hat einen eigenen Nachweis.

Das Beziehungsinventar lautet `BP-1101 CONSUMES IP-1158` und `BP-1964 PRODUCES IP-1158`. Beide Vorschläge sind im primären Diagramm vorhanden. Auch das unverbundene Objekt IP-2070 bleibt sichtbar. In der ArchiMate-Sicht verwendet der erste Zugriff die Leserichtung vom Informationsobjekt zum Prozess, der zweite Zugriff die Schreibrichtung vom Prozess zum Informationsobjekt. Die semantischen Endpunkte und die Zugriffsarten blieben beim Import und erneuten Export in Archi erhalten.

## Wo Empfänger die Informationen finden

| Datei im Beispielarchiv | Geprüfter Inhalt und Darstellung |
| --- | --- |
| `modell.vsdx` | Vier bearbeitbare Shapes, zwei mit Start- und Ziel-Shape verbundene Konnektoren. Originalangaben in den Shape-Daten und auf der Nachweisseite. LibreOffice Draw öffnete die Datei. Die Übersicht enthält Prozesskarten links und Informationsprodukte rechts. |
| `modell.archimate.xml` | Archi 5.12 validierte die Austauschdatei, importierte das Modell und erzeugte beide Sichten. Die vollständige Hauptsicht enthält vier Figuren und zwei Verbindungen. Die fokussierte Auswirkungssicht enthält drei Figuren. Originalquelle, Referenz, Katalogstand und UUID stehen in den Elementeigenschaften. `archi/returned.xml` ist der unabhängige Rückexport. |
| `architektur.docx`, `entscheidung.docx` | Architekturübersicht als Abbildung, darunter Tabellen mit Elementkennungen, Titel, Beziehungsart, Quelle und Ziel. Eine separate Tabelle ordnet vollständige bibliografische Angaben den Elementkennungen zu. Beide Dokumente wurden in LibreOffice Writer geöffnet und als PDF gelesen. |
| `modell.pdf`, `modell.svg` | Beschriftete Übersicht und Inventar zum Nachschlagen. Im PDF beginnen die beiden elementbezogenen Quellen auf den Inventarseiten 2 und 3. Die SVG erlaubt eine Zuordnung der Nachweise über `data-evidence-id`; die Originaldatei enthält Diagramm und Nachweise. |
| `modell.mmd` | Die gerenderte Mermaid-Grafik zeigt alle vier Katalogkennungen, die beiden Beziehungen und eine kurze Quellen- oder Referenzangabe, soweit vorhanden. Die vollständigen Quellen, Originalreferenzen, der Katalogstand und der Beziehungstyp sind als JSON-Kommentare am jeweiligen Element bzw. der Beziehung in der MMD-Datei gespeichert. Geöffnet mit Mermaid 11.12.0 in Chromium. |
| `modell.xlsx`, `modell.csv` | Vier Elementdatensätze und zwei Beziehungsdatensätze, einschließlich des unverbundenen Elements. Das Excel-Dokument hat die Arbeitsblätter „Elemente“ und „Beziehungen“, Filter und fixierte Überschriften. CSV vereint beide Datensatzarten in einer UTF-8-Tabelle. Quelle, Referenz, Katalogstand und UUID stehen am Element, die Endpunkte und der fachliche Typ an der Beziehung. Beide enthalten die Snapshotkennung. |
| `entscheidung.xlsx`, `entscheidung.csv` | Die Architekturdaten stehen als eigene Datensatzarten im Belegregister der Entscheidung. Die Katalogreferenzen haben eigene Spalten. Die originalen Fundstellen einschließlich Kommas lassen sich in CSV und XLSX verlustfrei lesen. |
| `entscheidung.html`, `entscheidung.json` | Der HTML-Bericht enthält die Architekturansicht und eine elementbezogene Quellentabelle. Im strukturierten Bericht stehen die ursprünglichen Werte unter `architecture.diagram.nodes[].catalogueOrigin`. |
| `modell.sparx.zip`, `modell.dsl` | Das Sparx-Übergabepaket enthält XMI und ein Manifest. Sein typisiertes Inventar und die elementbezogenen Tags wurden auf die Originalwerte geprüft. Im Structurizr-DSL stehen die Katalogdaten je Element in den Properties. |

Die Vergleichsgrafik verwendet Ausschnitte der tatsächlich geöffneten Ergebnisse. Überschriften, Nachweisseiten und die Umgebung der Lesewerkzeuge wurden für den Vergleich zugeschnitten. Die Farben für Prozesse und Informationsprodukte sowie die grundsätzliche Leserichtung stimmen überein. Word stellt die vorgeschlagenen Kanten gestrichelt dar. Es beschriftet sie mit dem Beziehungstyp oder bei wenig Platz mit der Kennung aus dem Beziehungsregister. Im Beispiel ist e1 der konsumierende Zugriff. Mermaid ordnet Karten abhängig von ihrer Textlänge selbst an. Die ArchiMate-Symbole stellen die fachspezifische Zugriffsbedeutung dar. Für die Office-Sichtprüfung dienten die kompatiblen LibreOffice-Programme. Die Tabellenprüfung erfolgte durch Auslesen der CSV- und XLSX-Dateien. Microsoft Visio, Word, Excel und Sparx Enterprise Architect waren an dieser Prüfung nicht beteiligt.

Der PNG-Download im Exportmenü der Analyse verwendet die vollständige Architektur-SVG. In Chromium wurde die gespeicherte SVG des Beschaffungsfalls als Antwort der Diagramm-API eingespielt und der reguläre Download ausgelöst. Die resultierende Datei hatte 4.320 × 4.508 Pixel. Die NFR/FRP-Fundstelle war im gerasterten Verzeichnis lesbar. Visio, ArchiMate, Excel und JSON bieten für die weitere Verarbeitung zusätzlich einzeln auslesbare Datenfelder.

## Synthetischer Größenversuch mit 28 Elementen

Ein eigener Prüffall verwendete 28 Katalogelemente, 28 gerichtete Beziehungen und je Element eine unterscheidbare synthetische Quelle und Fundstelle. Das Informationsprodukt `IP-1107` blieb unverbunden. Die vier Tabellenexporte (Architektur und Entscheidung, jeweils CSV und XLSX), beide Word-Dokumente, das direkte Architektur-PDF und die Visio-Datei enthielten jeweils alle 28 Elemente, alle 28 Beziehungen mit den erwarteten Endpunkten und alle 28 Quellenpaare. Umlaute, Paragraphenzeichen und Kommas blieben erhalten. Im Visio-Paket waren alle 56 Konnektorenden mit ihren Shapes verbunden.

Das direkte Architektur-PDF umfasste 11 Seiten. Beim Öffnen und Drucken als PDF ergaben sich in LibreOffice Draw 15 Seiten für Visio und in LibreOffice Writer 20 Seiten für das Architektur-Word-Dokument. In allen drei PDF-Dateien waren die 28 vollständigen Quellenpaare und das unverbundene Element lesbar. Weitere automatisierte Fälle prüfen die [Aufteilung dichter und unverbundener Graphen in Word](../../../../../taxonomy-reporting/src/test/java/com/taxonomy/reporting/render/document/ArchitectureFigurePlannerTest.java), die [PDF-Paginierung](../../../../../taxonomy-export/src/test/java/com/taxonomy/export/PdfDiagramPaginationTest.java) und die [Kapazität der Visio-Nachweisseiten](../../../../../taxonomy-export/src/test/java/com/taxonomy/export/VisioEvidenceCapacityTest.java).

## Prüfung wiederholen

Die [Sollwerte](expected.json) stammen unmittelbar aus den vier Architekturzeilen und dem gespeicherten Katalogbaum des Originalsnapshots. Die Datei nennt auch die SHA-256-Prüfsumme der ursprünglichen Snapshotdatei. Die [Prüfergebnisse](pruefung.json) enthalten die Dateiprüfsummen, die verwendeten Leser und das Ergebnis der Sichtprüfung. Die Originaldateien lassen sich damit unabhängig von einem neuen Analyseaufruf vergleichen.

```sh
unzip exportbeispiele.zip -d beispiele
python -m pip install lxml openpyxl pymupdf
python check_examples.py beispiele
```

Das Prüfprogramm liest die Elementeigenschaften und gliedert die Beziehungstypen, Endpunkte und Tabellenzeilen nach ihren stabilen Kennungen. Es öffnet auch die von Archi erneut geschriebene Austauschdatei. Für neue Projektläufe speichert der bestehende HTTP-Test [NativeReferencePortfolioSessionTest](../../../../../taxonomy-app/src/test/java/com/taxonomy/NativeReferencePortfolioSessionTest.java) die Entscheidungsberichte als JSON, HTML, Word, CSV und Excel. Mit `-Dtaxonomy.reference.exchangeBundles=true` erfasst er für eine vorhandene Architektur zusätzlich SVG, das CSV-/Excel-Inventar sowie die ArchiMate- und Visio-Übergaben.
