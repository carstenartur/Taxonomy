# MED-004 · Kameraverleih an Schulen

[Originalanforderung](MED-004.txt) und [unabhängiger Bewertungsbogen](MED-004-oracle.json) wurden am 6. Dezember 2026 um 10:54:12 UTC vor dem ersten Lauf festgeschrieben. Die Analyse erhielt ausschließlich das Original. Der Bewertungsbogen trennt sechs Fachpflichten, zwei durchgehende Pfade und fünf fachlich unzulässige Schlussfolgerungen. Die eingecheckten Dateien enthalten die ursprünglichen Bytes einschließlich abschließendem Zeilenumbruch.

| Datei | SHA-256 vor dem Lauf |
|---|---|
| MED-004.txt | `6b0b9d75dbcb1f43f7e4bc505263cf3f35c18e71382dd60f64f6ffd5b1e31a36` |
| MED-004-oracle.json | `be12bda564a2c7404dc4435c3efcfb8d873c2e54381316a4754ec43a8a0bb3a5` |

## Sichtprüfung an bestehenden Empfängerdateien

Beim Öffnen des archivierten [SEAL-003-Berichts](../../cross-sector-acceptance/source-process/SEAL-003.html) standen technische Versions- und Laufdaten vor der ersten fachlichen Übergabe. Die Word-Version enthielt im Anhang eine Rangliste mit bloßer Tabellenkopfzeile. Der überarbeitete Bericht zeigt die Originalanforderung, den Umfang der Auswahl und den gespeicherten Modellstand vor den fachlichen Belegen. Das HTML verlinkt die ausführlichen Quellnachweise am Berichtsende. In beiden Formaten erklärt ein Satz, wenn die Auswahl keinen bewerteten Blattkandidaten in der Rangliste enthält.

Für den Vorher-nachher-Vergleich wurde derselbe archivierte [Analysebericht als JSON](../../cross-sector-acceptance/source-process/SEAL-003-report.json.gz) jeweils mit `DecisionRationaleHtmlRenderer.render(report)` und `DecisionRationaleDocxRenderer.render(report)` exportiert. Die Word-Zeile vergleicht zwei identische Aufrufe ohne zusätzliche Dokumentvorlage. Die separat sichtgeprüfte historische [Word-Downloadversion](../../cross-sector-acceptance/source-process/SEAL-003.docx) verwendet eine Vorlage und umfasst acht Seiten.

| Empfängersicht | Vorher | Überarbeitet |
|---|---:|---:|
| Erstes „Fachablauf aus dem Originaltext“, Desktop mit 1440 CSS-Pixeln Breite | 2683 px | 936 px |
| Gleiche Überschrift, Mobil mit 320 CSS-Pixeln Breite | 4408 px | 1288 px |
| Defekte interne HTML-Ziele bei beiden Breiten | 0 | 0 |
| Zusätzliche horizontale Scrollbreite bei beiden Breiten | 0 px | 0 px |
| Erster Fachablauf im aus HTML gedruckten PDF (je 9 Seiten) | Seite 4 | Seite 2 |
| Erste Angabe zum fehlenden Architekturstand im Word-Dokument | Seite 4 | Seite 1 |
| Word-Seiten bei gleichem Renderer-Einstieg | 6 | 6 |

Die Bildschirmmessung verwendet Chromium 151.0.7922.34 mit 870 Pixel Fensterhöhe, Zoom 100 % und Bildpunktverhältnis 1. Die vertikale Position ist die auf ganze Pixel gerundete Oberkante von `.source-process h3` beim Öffnen der lokalen HTML-Datei. Für das Vergleichsbild wurden beide Dokumente bei 320 × 600 Pixeln an dieselbe Scrollposition von 1263 Pixeln gesetzt. Links stehen die technischen Daten, rechts ist die Übergabe mit Absender, Empfänger und Gegenstand lesbar.

![Mobile Ansicht derselben Scrollposition im bisherigen und überarbeiteten SEAL-003-Bericht](SEAL-003-vergleich.webp)

LibreOfficeDev 26.8.0.0.alpha0 öffnete beide Word-Dateien und exportierte sie zur Sichtprüfung als A4-PDF. Auf Seite 1 des neuen SEAL-003-Word-Berichts stehen der fehlende Architekturstand sowie die getrennten Weitergabe- und Rückgabezweige. Die Rückgabe ist im Original ein alternativer Schritt. Die Darstellung zählt sie nicht als bestätigte Modellbeziehung. Im archivierten [RET-001-Architektur-PDF](../../cross-sector-acceptance/beispiele/RET-001-architektur.pdf) zeigt Seite 1 einen einzelnen Knoten. Das Inventar auf Seite 2 nennt einen Knoten und null Beziehungen. Damit liefert diese Ergebnisdatei keinen durchgehenden Retourenprozess.

## Nachtest zur offenen Übermittlungsart

Die erste Auswertung von MED-004 fand den letzten Satz nur im Original. Das abgeleitete Verzeichnis der offenen Entscheidungen war leer. Die anschließende, getrennt entwickelte Fassung C führt „Wie der Abholschein übermittelt wird, bleibt offen.“ als Quellentscheidung mit dem UTF-16-Intervall `[478, 529)` auf. Sie erteilt weder eine Freigabe noch wählt sie einen Übermittlungsweg. Der Suchtext bleibt bytegleich. Der Test mit leerem Modell enthält weiterhin keinen Architekturpfad.

Für drei Gruppen hat ein zweiter Prüfer je eine offene und eine ausdrücklich entschiedene Aussage auf Deutsch und Englisch entworfen. Die erste Fassung erfasste die nachgestellte Wendung aus MED-004. Die unabhängig formulierten Aussagen mit vorangestellter Vertagung blieben zunächst unerkannt. Nach zwei getrennt protokollierten Entwicklungszyklen wurde die Erkennung für die Schlussprüfung eingefroren. [Wortlaut, Soll, Einzelresultate, Wortlaut- und Quellcodeprüfsummen](methoden-nachtest.json)

| Prüfsatzgruppe | Offene Aussagen im ersten Lauf dieser Gruppe | Offene Aussagen am Ende | Bereits entschiedene Aussagen fälschlich als offen am Ende |
|---|---:|---:|---:|
| 1 · Archiv und Gemälderestaurierung, anschließend zur Entwicklung verwendet | 0/2 | 2/2 | 0/2 |
| 2 · Sternwarte und Gartenbau, anschließend zur Entwicklung verwendet | 0/2 | 2/2 | 0/2 |
| 3 · Tonstudio und Imkerei, verdeckte Schlussprüfung | 0/2 | 0/2 | 0/2 |

Die abschließende Erkennung verfehlte zwei echte Vertagungen. Im Deutschen steht die Wie-Frage zwischen dem Subjekt „Die Entscheidung darüber“ und dem Verb „fällt erst nach der Hörprobe“. Im Englischen verschieben die Imker die Entscheidung mit „postponed deciding how … until …“. Beide Fälle bleiben im Prüfbestand. Die Quote der letzten Gruppe beträgt zwei richtige Klassifikationen von vier, darunter keine der beiden positiven Aussagen. Die ersten beiden Gruppen belegen Regressionen der konkret bearbeiteten Satzformen.

## Fachprüfung des gespeicherten Modells und der Empfängeransicht

Der native Snapshot A `ee61beab-22cc-42a7-815b-09c0844fec8c` enthält den vorgeschlagenen Quellbeitrag **IP-1896 · Training and Deployability Record** und keine Modellbeziehung. In `analysis.architectureView.includedElements` ist ein Element erfasst, in `elementMappings[0].presenceReason` ausdrücklich als `SOURCE_ONLY`. Der zitierte Satz schreibt der Ausleihe die Prüfung des Einweisungsnachweises zu. Das Katalogelement beschreibt das Nachweisdokument. Der Snapshot enthält keinen bestätigten Ausführungs- oder Freigabeschritt.

| Vorab formulierte Fachpflicht | Fundstelle im gespeicherten A-Snapshot und im Empfängerbericht | Architektururteil |
|---|---|---|
| Antrag der Lehrkraft mit Inventarnummer an die Ausleihe | Wortlaut in der Quellpassage. Kein eigener Eintrag in `sourceProcessReview.clauses`. | Übergabe fehlt. |
| Einweisungsnachweis vor Ausgabe prüfen | Beleg für IP-1896 mit Originalzitat und Eingaberolle. | Fachlich passender Teilbeleg für das Dokument. Eine durchgeführte Prüfung mit Ergebnis fehlt. |
| Gültiger Nachweis führt zum Abholschein ans Lager | Die Quellenübersicht nennt die Bedingung, die Ausleihe, das Lager und den Abholschein im selben Schritt. | Keine entsprechende Modellbeziehung. |
| Andernfalls Nachweis bei der Lehrkraft nachfordern | Der alternative Quellschritt verweist auf die Bedingung. Im Schritt steht der ursprüngliche Satz mit dem Auftrag zum Nachreichen. | Im Modell fehlen Rückfrage und Empfänger. |
| Nur dieselbe Kamera gegen passenden Abholschein ausgeben | `requirementEvidence.duties[0]` führt den Originalsatz als offene Nebenbedingung. Die Belegliste dieser Pflicht ist leer. | Keine modellierte Identitätsprüfung oder Ausgabesperre. |
| Übermittlungsart offenhalten | Originalpassage vorhanden. A führt keine offene Entscheidung. C führt sie explizit auf der ersten Seite des Word-Abschnitts. | Explizite Quellenentscheidung in C. Kein umgesetzter Transportmechanismus ableitbar. |

**Architektururteil zu A:** keine der sechs Pflichten ist als vollständige fachliche Umsetzung belegt. Für die zweite Pflicht gibt es einen konkreten Teilbeleg. Normalpfad und Ausnahme sind beide unvollständig (0/2). Keine der fünf vorab beschriebenen Fehlannahmen ist im Modell behauptet. Bei null Modellkanten ist das Ausbleiben falscher Kanten erwartbar.

**Empfängerdateien aus denselben Nutzdaten:** Die [SVG-Ansicht](A-modell.svg) entstand aus `analysis.architectureView`, den im Snapshot erhaltenen Katalogkennungen und der produktiven `DiagramProjectionService.projectRaw`-Projektion. Die sichtgeprüfte Grafik zeigt den einzigen rosa Informationsproduktknoten. Inventar und vergrößerbare Legende bestätigen einen Knoten und null Kanten. Die gewählte Darstellung lässt im schmalen Knoten einen Teil des sekundären Texts als Ellipse erscheinen; die ausführliche Zeile unter dem Diagramm enthält „Bewertung nicht aufgezeichnet“. Vor und nach der Quelltextkorrektur ist die SVG bytegleich (SHA-256 `f75d8594988cd42a48789bf49164cff8756ce377d24af1779a60706e09ed05f0`).

Für den getrennten C-Nachtest wurden die **vollständigen** [Word-](C-entscheidungsbericht.docx) und [HTML-Entscheidungsberichte](C-entscheidungsbericht.html) mit den produktiven Klassen `DecisionRationaleReportService`, `SnapshotWordReportService` und den HTML-/DOCX-Renderern aus dem gespeicherten A-Snapshot erzeugt. Ein lokaler Adapter las Analysebaum, Graph, Knotenbegründungen, Modellbindung und Originalmitschnitt aus der Archivdatei und übergab dieselben Projekt-, Versions-, Workspace-, Branch- und Commitkoordinaten an die Quelldatenprüfung. Er verwendete die in dieser Änderung reparierte Behandlung des abschließenden Zeilenumbruchs. Im Replay bleiben der Build-Commit und der nicht mitgespeicherte Snapshot-Ersteller unbekannt. Das Dokument nennt `system` als Exportnutzer. Die Prüfdateien entstanden ohne HTTP-Aufruf und ohne zusätzliche Kunden-Dokumentvorlage.

LibreOffice zeigt acht Seiten. Auf Seite 1 sind der Entwurfsstatus, die ungekürzte Anforderung, der gespeicherte Umfang mit einem Element und null Beziehungen, die gültige Bedingung und die Nachforderung lesbar. Unter „Offene Entscheidungen im Originaltext“ steht der Übermittlungsweg im Wortlaut. Der Beleganhang trennt den einen Quellbeitrag zur Einweisungsprüfung von den offenen Beziehungsprüfungen. Das produktive Berichts-JSON des Replays bestätigte eine Anforderung von 530 UTF-16-Einheiten einschließlich Zeilenumbruch, denselben Snapshot und die leere Liste der modellgestützten Pfade.


### Austauschdateien aus dem gespeicherten Entwurf

Die produktive Diagrammprojektion und die beiden Paketexporter verarbeiteten den gespeicherten HTTP-Snapshot über einen lokalen Leseadapter. Das [ArchiMate-Paket](A-austausch-archimate.zip) enthält ein DataObject für IP-1896 mit der ursprünglichen Katalog-UUID und null Beziehungen. Die Datei ist gegen das mitgelieferte ArchiMate-3.1-Schema geprüft. Das [Visio-Paket](A-austausch-visio.zip) enthält drei Zeichnungsseiten für Modell, Belege und Originalquelle. Die XML-Bestandteile enthalten keine Konnektoren. Die [Strukturprüfung](A-austausch-pruefung.json) nennt die Paket- und Inhaltsprüfsummen sowie den gemeinsamen Graphstand. Der Leseadapter ließ den unbekannten Autor und die nicht verfügbare Erstellzeit der Anforderungsversion offen.

Im Diagramm trägt IP-1896 die Katalogbezeichnung **Training and Deployability Record**. Im kommunalen Original geht es um den Einweisungsnachweis einer Lehrkraft. Für die fachliche Weitergabe wäre eine projektbezogene Beschriftung mit Originalbegriff und stabiler C3-Kennung hilfreich. Der einzelne Knoten zeigt weder die Prüfung durch die Ausleihe noch die Bindung des Abholscheins an dieselbe Kamera.

Auch die XML-Datei dieses konkreten Ein-Knoten-Entwurfs wurde in Archi 5.11.0 geöffnet und wieder ausgegeben. Fachkennung, Typ, Position und die leere Beziehungsmenge blieben erhalten. [Archi-Rückgabe](../archi/MED-004.archi-return.xml.gz) · [Vergleichsdaten](../archi/reference-views.json)

![Derselbe einzelne Nachweisknoten im von Archi generierten Bericht](../archi/MED-004-in-Archi.png)

## Standarddownloads aus dem Portfolio

Der Ausgangsstand mit der isolierten Reparatur für Text mit abschließendem Zeilenumbruch lieferte die gespeicherten Ergebnisse über die gewöhnlichen HTTP-Endpunkte aus. Alle Dateien wurden mit der Snapshotkennung `ee61beab-22cc-42a7-815b-09c0844fec8c` abgerufen. [Originaldownloads und HTTP-Belege](native-a-exports.tar.xz)

Das direkt ausgelieferte Architektur-PDF umfasst zwei Seiten. Seite 1 zeigt IP-1896, „Training and Deployability Record“ und „Bewertung nicht aufgezeichnet“. Auf der Fläche ist kein Pfeil zu sehen. Seite 2 nennt ein Element und null Beziehungen. Auch die ArchiMate-Datei enthält dieses eine benannte Element, keine Beziehung und eine Sicht. Die drei Seiten der ausgelieferten VSDX-Datei enthalten keine Verbinder. Die vorlagenbasierte Word-Datei umfasst elf A4-Seiten. Der Originaltext ist auf Seite 1 lesbar. Der erste Fachablauf folgt auf Seite 2. Das leere Verzeichnis offener Quellenentscheidungen entspricht dem archivierten Ausgangsstand.

**Verifizierter HTML-Vergleich über dieselbe Downloadroute.** Der finale HTTP-Bericht wurde mit derselben Sprache, denselben drei Taxonomiewurzeln und exakt demselben gespeicherten Modell abgerufen. JSON und HTML wurden mit HTTP 200 ausgeliefert. Die offene Übermittlungsart steht jetzt als ausdrücklich offene Quellenentscheidung im Bericht. Beide JSON-Exporte verweisen auf denselben Snapshot und liefern denselben Graph-Fingerabdruck `53482557cb05d96f65ede7407b1068452a68b97de34627f70433e7deb3bb98fe`. [Finale Standarddownloads und HTTP-Belege](native-final-exports.tar.xz)

| MED-004 im Chromium-Fenster | Ausgangsrenderer (HTTP) | Finaler Renderer (HTTP) |
|---|---:|---:|
| Erster Fachablauf bei 320 CSS-Pixeln Breite | 4761 px | 1513 px |
| Erster Fachablauf bei 1440 CSS-Pixeln Breite | 2785 px | 958 px |
| Überbreite bei beiden Fensterbreiten | 0 px | 0 px |
| Defekte interne Sprungziele bei beiden Fensterbreiten | 0 | 0 |

### Word mit identischer Standardvorlage

Für den [finalen vorlagenbasierten Word-Bericht](C-standardvorlage.docx) verarbeitete Taxonomys produktiver `DecisionRationaleTemplateRenderer` die finale, per HTTP ausgelieferte `report.json` mit dem unveränderten Vorlagenstand. Ausgangspunkt zum Vergleich war die direkt heruntergeladene `report.docx` im [HTTP-Archiv der Ausgangsfassung](native-a-exports.tar.xz). Beide Dateien wurden mit derselben LibreOffice-Version als A4-PDF geöffnet und kontrolliert. Die finale Word-Anfrage erreichte zunächst keine erfolgreiche HTTP-Antwort; dieser Gegenversuch verwendet das Vorlagenrepository aus den beiden Laufständen und denselben Renderer wie der Download.

| Merkmal in Word, jeweils Standardvorlage | Ursprünglicher Download | Finaler Vorlagen-Replay |
|---|---:|---:|
| Seiten | 11 | 11 |
| Erste Seite mit Anzahl der gespeicherten Elemente und Beziehungen | 5 | 1 |
| Erste Seite mit Fachablauf und Gegenfall | 2 | 2 |
| Kennzeichnung der Übermittlungsart unter „Offene Entscheidungen im Originaltext“ | fehlt | Seite 2 |

Der auf Seite 1 neu sichtbare Modellumfang beträgt ein Element und null Beziehungen. Die Vorlagenkennung `decision-rationale-report`, Commit `f38affa34f6504118de1698a509e4b6839fa4254` und Schemaserie 1 stimmen mit den Headern des erfolgreichen ursprünglichen Word-Downloads überein. Die Datenbankkopien beider Läufe enthielten denselben Vorlagen-Git-Pack. Die zehn aus diesem Commit geladenen OOXML-Teile wurden validiert und mit `OoxmlTemplatePackageCodec` gepackt und erneut geöffnet. Ihr kanonischer Paketfingerabdruck `e6cf1b4996b374d5e308460e6ff54136faed110f8d130336b7215f7a610849fc` stimmt mit dem Manifest und dem HTTP-Header überein. Die weiter oben verglichene Achtseitenfassung verwendet den separaten Renderer-Einstieg ohne diese Vorlage.
