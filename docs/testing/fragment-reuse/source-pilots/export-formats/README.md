# Architektur und Originalquellen in den Exportformaten

Der [visuelle Vergleich](architekturvergleich.png), das [Architektur-PDF](architektur.pdf) und die [öffnbaren Originaldateien](exportbeispiele.zip) verwenden den gespeicherten Beschaffungsfall PROC-001 vom 6. Dezember 2026. Die Eingabe stammt aus dem [nativen Projektlauf](../README.md). Der Snapshot trägt die Kennung `afa1a0a3-a290-490c-97a4-f72901f70c88`. Er enthält vier Architekturelemente und zwei vorgeschlagene Beziehungen. Die Analyse ist als Teilergebnis gekennzeichnet.

![Sechs Ansichten der Beschaffungsarchitektur mit Geschäftsprozessen und Informationsprodukten](architekturvergleich.png)

## Das Architektur-PDF lesen und prüfen

Die erste Seite enthält den vollständigen Wortlaut der [Ausgangsanforderung](../PROC-001.txt), den vorgesehenen Verwendungszweck und die Architekturübersicht. Der Beschaffungsfall unterscheidet die Beurteilung der Angebote durch ein Gremium und die gesonderte, dokumentierte Entscheidung der Leitung. Eine Ablehnung führt zur Überarbeitung des Berichts. Die örtlichen Wertgrenzen sind offen. Die zwei Beziehungen im Diagramm sind Vorschläge für die fachliche Prüfung. Architekturelemente und Nachweise ordnen die Beiträge den Sätzen der Anforderung zu. Die englischen Publikationstitel und Fundstellen im Katalog stehen im Original.

[Alle unbeschnittenen Berichtsseiten als Übersicht](architektur-seiten.png) · [PDF zur Prüfung in Druckgröße](architektur.pdf)

Der native Referenzlauf verwendete Taxonomy 1.5.4-SNAPSHOT, die OpenAI-kompatible Testschnittstelle und die Modellkennung `assistant-source-fragments`. Über diese Schnittstelle wurden für das Testdrehbuch erstellte Antworten eingespeist. Das technische Konto `admin` speicherte die Analyse am 6. Dezember 2026 um 16:24:42 Uhr MEZ. Das Testprojekt und die Anforderung tragen beide den gespeicherten Titel `PROC-001`. Ein persönlicher fachlicher Verfasser oder eine Freigabe ist im vorliegenden Nachweis nicht dokumentiert.

Für den vorliegenden PDF-Neuexport wurde derselbe gespeicherte Datensatz im Download-Endpunkt wiedergegeben. Die MVC-Prüfung verwendete das technische Testkonto `qa-export`. In der Datei sind der Zeitpunkt dieses Exports, das Exportkonto, die Softwareversion sowie der getrennte Zeitpunkt und das Konto der Analyse angegeben. Die PDF-Zeiten sind als UTC bezeichnet. Die gespeicherte Modellrevision bezeichnet die Projektarchitektur. Für die Wiedergabe stammen die Projektkennung aus dem archivierten Download, der Titel aus dem Referenzszenario und der Anforderungstext sowie das damalige Analysekonto aus dem strukturierten Bericht desselben Snapshots. Der ursprüngliche Datensatz blieb erhalten.

Der ursprüngliche Formatvergleich prüfte die Diagrammausschnitte, die vier Kennungen und beide Fundstellen. Die damalige Datei enthielt fünf Seiten. Auf der ersten Seite brachen Überschrift und Anforderung mit Auslassungszeichen ab, auf vier weiteren Seiten wiederholten sich teils englisch beschriftete Begründungen und leere Felder. Die heutige PDF-Prüfung umfasst jede vollständige Seite, lesbare Hierarchien, Umbrüche, deutsche Oberflächentexte, Quellenzuordnung, Dokumentherkunft und die fachliche Kennzeichnung des Teilergebnisses. Die [Prüfergebnisse](pruefung.json) dokumentieren den Endstand. Das aktuelle Paket enthält 18 Dateien aus demselben gespeicherten Beschaffungsfall.

## Glossar und Navigation

Alle vier Elemente des ausgewählten Modells haben im aufgezeichneten Katalog eine deutsche und eine englische Beschreibung. Zwei haben zusätzlich bibliografische Angaben. Ein Eintrag übernimmt die Beschreibung in der Berichtssprache und kennzeichnet sie als Katalogtext. Bei IP-1158 („Evaluierungsberichte“) verweist das Glossar auf die belegte Textstelle der Anforderung sowie auf die Beziehungen der Prozesse BP-1101 und BP-1964. Vorschläge und offene Punkte behalten ihren fachlichen Status. Später erstellte Suchaliase werden einem historischen Datensatz nur entnommen, wenn sie darin gespeichert sind.

| Ausgabe | Im Beispieldokument geprüft |
| --- | --- |
| Architektur-PDF | Vier alphabetisch geordnete Begriffe auf den Seiten 7 und 8. 16 Links führen zum Glossar und 17 zurück zu ihrer Zielposition in Text, Diagramm oder Beziehungsabsatz. Die Druckfassung enthält Seitenzahlen. |
| Architektur- und Entscheidungsbericht in Word und HTML | Je Dokument vier Einträge, 13 Hin- und 13 Rückverweise. Beide Richtungen wurden in Chromium getestet. Beim Druck der Word-Dateien mit LibreOffice Writer bleiben die Rücksprünge erhalten. Die Glossare stehen auf Seite 11 beziehungsweise 14. |
| Architekturbericht in Markdown | Stabile Abschnittsanker und Links zu Elementen, Beziehungen und Textstellen. Alle 26 Verweise wurden auch nach dem Rendern mit Flexmark aufgelöst. |
| Excel und CSV | In jeder Arbeitsmappe hat das Blatt „Glossar“ interne Links zum Element, den Beziehungen und den belegten Textstellen. Beide Arbeitsmappen enthalten jeweils 30 interne Links. CSV hält die Begriffe direkt bei den Elementen und ordnet Verwendungen über Kennungen zu. |
| JSON | Unter `architecture.diagram.nodes[].catalogueTerm` stehen die Originalformulierungen, unter `architecture.catalogueGlossary` die zugehörigen Beziehungs- und Textstellenkennungen. |
| SVG, PNG und Mermaid | In der SVG sind Diagrammkarten, Einträge und Beziehungen verlinkt. Ein PNG enthält den mitgerenderten Wortlaut. Mermaid führt den Glossartext in der zugänglichen Diagrammbeschreibung und die zweisprachigen Daten in den Kommentaren der Elemente. |
| Visio | Verknüpfungen der Shapes führen aus der Übersicht und der Wirkungssicht zum Glossarblatt und von dort zurück zur Übersicht. Das Blatt ist mitdruckbar. Bei ausgeschaltetem Anhang bleiben die Daten in den Shape-Eigenschaften. |
| ArchiMate, Structurizr, Sparx, Taxonomy-DSL | Die Texte gehören zum jeweiligen Modellelement. Die ArchiMate-Datei wurde in Archi 5.12 importiert, gespeichert und erneut exportiert. Ein separater QEA-Test prüft die Tags an den neu angelegten Objekten. |

Die [Leistungsmessung](pruefung.json) enthält die Einzelzeiten des Vergleichslaufs auf Stand `50fcda7` vor der Überarbeitung des Word-Belegregisters. Im Beschaffungsfall dauerte die PDF-Erzeugung im Median 24,2 ms ohne und 30,9 ms mit Glossar. Beim Größenversuch mit 28 Elementen waren es 31,3 und 52,9 ms. Für Word lagen die Mediane beim kleinen Fall bei 109,0 und 110,3 ms. Im größeren Word-Versuch lag die mediane Differenz innerhalb eines Messpaars bei +1,27 ms. Die Läufe erfassen die Dokumenterstellung im aufgewärmten Prozess. Ein KI-Aufruf ist für die Glossarerzeugung nicht erforderlich.

Die deutschen Word-Berichte, Visio-Zeichnungen und Mermaid-Diagramme verwenden für Katalogelemente den gespeicherten deutschen Titel. Eigene Modellbezeichnungen bleiben sichtbar. Im Word-Belegregister des Beschaffungsfalls sind 162 offene Relationsprüfungen nach Element, Richtung und Beziehungstyp geordnet. Jede Belegnummer nennt ihre eigenen Gegenstellen. Für beide Word-Dateien wurden alle 162 Zuordnungen mit dem vorherigen Belegregister verglichen. Dessen längster Absatz hatte 8.014 Zeichen. Die längste neue Belegzeile hat 141 Zeichen.

Der historische Stand enthält bei BP-1101 noch die deutsche Formulierung „Der Preis ist die formale Entscheidung“. In der aktuellen Projektübersetzung beginnt dieser Absatz mit „Mit dem Zuschlag trifft die zuständige Stelle die förmliche Entscheidung“. Beim Lesetest muss für jede Datei die Fassung ihres gespeicherten Katalogs gelten.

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
| `modell.xlsx`, `modell.csv` | Vier Elementdatensätze und zwei Beziehungsdatensätze, einschließlich des unverbundenen Elements. Das Excel-Dokument hat die Arbeitsblätter „Elemente“, „Beziehungen“ und „Glossar“, Filter und fixierte Überschriften. CSV vereint beide Datensatzarten in einer UTF-8-Tabelle. Quelle, Referenz, Katalogstand und UUID stehen am Element, die Endpunkte und der fachliche Typ an der Beziehung. Beide enthalten die Snapshotkennung. |
| `entscheidung.xlsx`, `entscheidung.csv` | Die Architekturdaten stehen als eigene Datensatzarten im Belegregister der Entscheidung. Die Katalogreferenzen haben eigene Spalten. Die originalen Fundstellen einschließlich Kommas lassen sich in CSV und XLSX verlustfrei lesen. |
| `entscheidung.html`, `entscheidung.json` | Der HTML-Bericht enthält die Architekturansicht und eine elementbezogene Quellentabelle. Im strukturierten Bericht stehen die ursprünglichen Werte unter `architecture.diagram.nodes[].catalogueOrigin`. |
| `modell.sparx.zip`, `modell.dsl` | Das Sparx-Übergabepaket enthält XMI und ein Manifest. Sein typisiertes Inventar und die elementbezogenen Tags wurden auf die Originalwerte geprüft. Im Structurizr-DSL stehen die Katalogdaten je Element in den Properties. |

Die Vergleichsgrafik verwendet Ausschnitte der tatsächlich geöffneten Ergebnisse. Überschriften, Nachweisseiten und die Umgebung der Lesewerkzeuge wurden für den Vergleich zugeschnitten. Die Farben für Prozesse und Informationsprodukte sowie die grundsätzliche Leserichtung stimmen überein. Word stellt die vorgeschlagenen Kanten gestrichelt dar. Es beschriftet sie mit dem Beziehungstyp oder bei wenig Platz mit der Kennung aus dem Beziehungsregister. Im Beispiel ist e1 der konsumierende Zugriff. Mermaid ordnet Karten abhängig von ihrer Textlänge selbst an. Die ArchiMate-Symbole stellen die fachspezifische Zugriffsbedeutung dar. Für die Office-Sichtprüfung dienten die kompatiblen LibreOffice-Programme. Die Tabellenprüfung erfolgte durch Auslesen der CSV- und XLSX-Dateien. In der Word-Grafik hat auch der lange Titel „Berichte zur finanziellen Unterstützung“ einen freien unteren Rand. In der Archi-Sicht stehen die ursprünglichen englischen Modellnamen. Die deutschen Katalogtitel sind in den Elementeigenschaften verfügbar. Microsoft Visio, Word, Excel und Sparx Enterprise Architect waren an dieser Prüfung nicht beteiligt.

Der PNG-Download im Exportmenü der Analyse verwendet die vollständige Architektur-SVG. In Chromium wurde die gespeicherte SVG des Beschaffungsfalls als Antwort der Diagramm-API eingespielt und der reguläre Download ausgelöst. Die resultierende Datei hatte 5.760 × 4.228 Pixel. Die NFR/FRP-Fundstelle war im gerasterten Verzeichnis lesbar. Visio, ArchiMate, Excel und JSON bieten für die weitere Verarbeitung zusätzlich einzeln auslesbare Datenfelder.

## Synthetischer Größenversuch mit 28 Elementen

Ein eigener Prüffall verwendete 28 Katalogelemente, 28 gerichtete Beziehungen und je Element eine unterscheidbare synthetische Quelle und Fundstelle. Das Informationsprodukt `IP-1107` blieb unverbunden. Die vier Tabellenexporte (Architektur und Entscheidung, jeweils CSV und XLSX), beide Word-Dokumente, das direkte Architektur-PDF und die Visio-Datei enthielten jeweils alle 28 Elemente, alle 28 Beziehungen mit den erwarteten Endpunkten und alle 28 Quellenpaare. Umlaute, Paragraphenzeichen und Kommas blieben erhalten. Im Visio-Paket waren alle 56 Konnektorenden mit ihren Shapes verbunden.

Mit den vollständigen Katalogbeschreibungen umfasst das Architektur-PDF im Größenversuch 34 Seiten, darunter zwei A3-Querformatseiten für den Graphen und 16 Seiten Glossar. Der Vergleichsexport ohne Glossardaten hatte 18 Seiten. Der frühere Vergleich ohne Glossar ergab in LibreOffice Draw 15 Seiten für Visio und in LibreOffice Writer 20 Seiten für das Architektur-Word-Dokument. In allen drei PDF-Dateien waren die 28 vollständigen Quellenpaare und das unverbundene Element lesbar. Weitere automatisierte Fälle prüfen die [Aufteilung dichter und unverbundener Graphen in Word](../../../../../taxonomy-reporting/src/test/java/com/taxonomy/reporting/render/document/ArchitectureFigurePlannerTest.java), die [PDF-Paginierung](../../../../../taxonomy-export/src/test/java/com/taxonomy/export/PdfDiagramPaginationTest.java) und die [Kapazität der Visio-Nachweisseiten](../../../../../taxonomy-export/src/test/java/com/taxonomy/export/VisioEvidenceCapacityTest.java).

## Prüfung wiederholen

Die [Sollwerte](expected.json) stammen aus den vier Architekturzeilen und dem gespeicherten Katalogbaum des Originalsnapshots. Der Integritätstest vergleicht jede der 18 ausgelieferten Dateien mit ihrer veröffentlichten Prüfsumme, öffnet die Originalformate und prüft außerdem die semantischen Zuordnungen, Verweise, Druckseiten und die erneut von Archi gespeicherte Datei. Die [Prüfergebnisse](pruefung.json) dokumentieren diesen Vergleichsstand. Derselbe Maven-Test prüft zusätzlich am [neuen nativen Export](../PROC-001-neulauf.pdf), dass der Originaltext vollständig auf der ersten Seite liegt und die Glossarrücksprünge auf den zugehörigen Satz zeigen. Der [Kontrolllauf mit korrigiertem fachlichem Urteil](../PROC-001-fachpruefung.pdf) enthält drei Elemente. Der Vergleich prüft zusätzlich, dass Abschnittsüberschriften auf derselben Seite wie ihr erster Inhaltsblock erscheinen. Die Dokumente sind anhand ihrer aufgedruckten Snapshot-Kennung unterscheidbar. Vom Repository-Stamm aus lässt sich die Prüfung mit Java 25 und Maven wiederholen.

```sh
./mvnw -pl taxonomy-app -am test -Dtest=ScenarioProcurementQaTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

Für die Prüfung eines separat heruntergeladenen Pakets und der dazugehörigen direkten PDF können `-Dtaxonomy.procurement.archive=/pfad/exportbeispiele.zip` und `-Dtaxonomy.procurement.pdf=/pfad/architektur.pdf` ergänzt werden. `-Dtaxonomy.procurement.renderTo=/pfad/zu/den/prüfseiten` schreibt jede unbeschnittene PDF-Seite als PNG für die Sichtprüfung.

Bei einem neuen nativen Referenzlauf speichert das Testdrehbuch zusätzlich die ursprünglichen Projekt- und Anforderungsdatensätze. Mit diesen Daten, dem gespeicherten Analyseausschnitt und dem zugehörigen Entscheidungsbericht lässt sich die Ausgabe über den regulären MVC-Download reproduzieren. Der angegebene Ausgabepfad muss neu sein. Die Nummer bezeichnet den Analyseschritt, zu dem der aufgezeichnete Entscheidungsbericht gehört.

```sh
./mvnw -pl taxonomy-app -am test -Dtest=SavedArchitecturePdfReplayTest \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dtaxonomy.pdf.captureVersion=/pfad/zum/prueflauf/V1 \
  -Dtaxonomy.pdf.captureSlice=1 -Dtaxonomy.pdf.output=/pfad/zum/neuexport.pdf
```

Das Prüfprogramm liest die Elementeigenschaften und gliedert die Beziehungstypen, Endpunkte und Tabellenzeilen nach ihren stabilen Kennungen. Es öffnet auch die von Archi erneut geschriebene Austauschdatei. Für neue Projektläufe speichert der bestehende HTTP-Test [NativeReferencePortfolioSessionTest](../../../../../taxonomy-app/src/test/java/com/taxonomy/NativeReferencePortfolioSessionTest.java) die Entscheidungsberichte als JSON, HTML, Word, CSV und Excel. Mit `-Dtaxonomy.reference.exchangeBundles=true` erfasst er für eine vorhandene Architektur zusätzlich SVG, das CSV-/Excel-Inventar sowie die ArchiMate- und Visio-Übergaben.
