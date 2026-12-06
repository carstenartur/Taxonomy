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
