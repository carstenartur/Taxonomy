# Verwaltungsarchitekturen und strikte ADMBw-Lieferung

Im Analysefenster sind **Verwaltungsquellen** und **C3-Teilarchitekturen** einzeln wählbar. Der Quellenbaum gliedert amtliche Einträge nach Ebene, Quellensystem und Art. Die Teilarchitekturen schlagen Prüfschritte und C3-Kandidaten mit ihren Originaltextstellen vor. Ein offener Zustellweg bleibt als offene Entscheidung sichtbar. [Verwaltungskatalog und FIM-Import](../../features/ADMINISTRATIVE_SOURCES.md)

Im **Architektureditor → Architekturauftrag → Quellen und Modellierungsvorgaben** die Option **Strikte ADMBw-Lieferung für C1–S1 und R7 vorbereiten** wählen und die Quellenzuordnung im Modell übernehmen. Mit dieser verbindlichen Zuordnung gelten die C1–S1-Richtungen und die Pflicht zur vollständigen Objektabdeckung für die QEA-Vorprüfung und den Download. Der Prüfer kann die Befunde eines unvollständigen Checkpoints lesen. Die bestehende Wahl der reinen Richtungsregel und gezielter Teilabgaben bleibt verfügbar. Das Profil deckt die angegebenen Strukturregeln des FFFmLV-Leitfadens 2.0 und der MDG 2026.05 ab. Für das Vorhaben geforderte weitere Sichten, fachliche Bewertungen und Abnahme im Zielsystem gehören zur konkreten Lieferung. [Bedienung und Profilumfang](../../features/admbw-conformance-de.md)

Die [native QEA-Beispieldatei Bibliotheksauskunft](bibliotheksauskunft.qea) wurde über die echten Vorprüfungs- und Download-Endpunkte aus einem gespeicherten strikten Architekturauftrag erzeugt. Sie enthält alle fünf Quellelemente, eine Quellbeziehung und eine Anforderung. Ein unabhängiger SQLite-Leser prüfte beide Sichten und die Richtung aller vier nativen Verbinder. [Prüfbericht, DSL und Wiederholung](bibliotheksauskunft-admbw.md)

## Zwei Anforderungen, zwei unterschiedliche Ergebnisse

Hannovers veröffentlichter Dienst 1283 behandelt zunächst eine Anfrage. Eine verbindliche Anmietung setzt sowohl die Prüfung als auch den Abschluss des Mietvertrags voraus. Der für die Abnahme verkürzte Originalausschnitt enthält keine Wartelistenpflicht. Der unabhängige fiktive Fall RAUM-002 verlangt bei einer Stornierung ein Angebot an die erste vorgemerkte Person. Eine Buchung durch das Angebot ist darin ausgeschlossen, der Zustellweg ist offen. Jeder Prüflauf verwendet denselben Anforderungstext in allen vier Einstellungen. [Stadt Hannover](https://hannover.gov.de/buergerservice/dienstleistungen/raumanfrage-in-einer-stadtteilkultureinrichtung-1283-0.html?myMedium=1) · [RAUM-002](../municipal-acceptance/inputs/RAUM-002.txt)

| Betriebsart | Hannover | RAUM-002 |
|---|---|---|
| Basis | 60 C3-Vorschaukandidaten | 88 C3-Vorschaukandidaten |
| Verwaltungskatalog | Zusätzlich genau ein amtlicher Quellentreffer | Kein amtlicher Quellentreffer |
| Teilarchitekturen | Antrag, Prüfung und Entscheidung. Drei C3-Teilnehmer in der fokussierten Sicht. | Ressourcenangebot. Zwei C3-Teilnehmer in der fokussierten Sicht. Die gesonderte Antragsprüfung ist unvollständig. |
| Beide Optionen | Gleiche vorgeschlagene Teilarchitektur und zusätzlich Hannover 1283 | Gleiche vorgeschlagene Teilarchitektur bei offener Wahl des Zustellwegs |

Die fokussierte Sicht zeigt nur belegte Kandidaten der vorgeschlagenen Teilarchitektur und bereits aufgezeichnete Katalogbeziehungen. Die vollständige Übersicht lässt sich im selben Auswahlfeld öffnen. [Vorschau RAUM-002](raum-002-vorschau.png)

## Antwortzeiten, Auswahl und Quellprüfung

Chromium 150 bediente die regulären Steuerelemente einer lokalen Taxonomy-Distribution. Die lexikalische Vorschau lief mit deaktivierten Vektoreinbettungen. Drei Wiederholungen pro Fall und Einstellung ergaben 24 Messungen. Gemessen wurde vom Eingabeereignis bis nach der bestätigten Antwort und zwei Animationsframes. Jeder Textwechsel löste genau einen Preview-Aufruf aus. Die Kandidatenreihenfolge und die Musterklassifikation waren bei Wiederholung stabil. [Einzelmessungen](preview-observations.json)

| Konfiguration | Median nach erster Aufwärmanfrage | Bereich |
|---|---:|---:|
| Basis | 125 ms | 102–139 ms |
| Verwaltungskatalog | 114 ms | 75–152 ms |
| Teilarchitekturen | 114,5 ms | 102–140 ms |
| Beide | 114 ms | 60–373 ms |

Die erste Anfrage im Basislauf dauerte 1.568 ms. Das ist eine lokale Laufzeitbeobachtung mit kleiner Stichprobe. Datenbank, Netz, Embedding-Modell und Browser beeinflussen die Laufzeit in einer Installation. Zur Wiederholung die Anwendung lokal starten, Anmeldedaten über `TAXONOMY_QA_USER` und `TAXONOMY_QA_PASSWORD` bereitstellen und `TAXONOMY_QA_ROUNDS=3 node .github/scripts/administrative-architecture-pilot.mjs` ausführen. Die Basis-URL lässt sich mit `TAXONOMY_QA_BASE_URL` setzen.

Die vertiefte Prüfung lief mit der mitgelieferten C3-Arbeitsmappe, ihren Katalogbeziehungen und dem echten Aufnahme- und Quellenprüfpfad. Ein deterministischer Testanbieter erhielt die jeweiligen Prüfprompts. Für Hannover änderten sich die vertieften Kandidaten von 72 auf 74 und die logischen Anbieteraufrufe von 19 auf 20. Für RAUM-002 blieben es 116 Kandidaten und 30 Aufrufe. In beiden Fällen erreichten die Fragmentrollen bei eingeschalteter Option zwei Prüfprompts. Pro Fall und Konfiguration wurde eine absichtlich erfundene Textstelle auch nach der Korrekturrunde verworfen. Dieser Versuch misst das Verhalten des Prüfprotokolls. Qualität und Laufzeit eines externen Sprachmodells erfordern eigene Läufe mit dem jeweiligen Anbieter. [Vertiefte Prüfläufe](fragments-qualification.json)

Unter dem verbindlichen Modus für die gesamte ADMBw-Lieferung blieben für Hannover alle 60 Vorschaukandidaten und 72 vertieften Kandidatencodes in allen vier Einstellungen identisch. Bei RAUM-002 waren es 88 und 116. In beiden Fällen kamen weder Fragmentrollen in den Prüfprompt noch zusätzliche Modellkanten in die Vorschau. Der amtliche Hannover-Beleg konnte bei gewähltem Katalog separat angezeigt werden. Die Fälle hatten jeweils null native Vorschaukanten. Positive gerichtete Modell- und Exportbeispiele werden separat in den ADMBw- und nativen QEA-Tests geprüft. [Strikte Prüfläufe](fragments-strict-qualification.json)

## Beispieldateien und unabhängige Leser

Bei gewähltem Verwaltungskatalog führen die Entscheidungsberichte in JSON, DOCX und HTML eine eigene Beilage für die Quellen der Anforderung. CSV und XLSX verwenden dafür eigene Zeilentypen. Kennung, Ausgabe und Original-URI stammen aus dem gespeicherten Snapshot, auch wenn später ein anderer Katalogstand ausgewählt wird. In einer Teilansicht ist der Bezug zur gesamten Anforderung ausdrücklich ausgewiesen.

Das [Formatbeispiel als ZIP](formatbeispiel.zip) enthält einen eigens konstruierten Verwaltungsvorgang mit negativ bedingter Benachrichtigung, zwei ausgewählten Schritten, einer zusätzlich belegten Übergabe und offener Zustellung. Die Quellrevisionen und Datumsangaben im Beispiel sind Testwerte. JSON, CSV und XLSX dienen der maschinellen Prüfung. Für Besprechung und Freigabe stehen HTML und DOCX bereit. PDF, SVG und PNG zeigen das Diagramm. VSDX, ArchiMate-XML und das Sparx-XMI-Paket erlauben die Weiterbearbeitung mit ihren jeweiligen Projektionsgrenzen. Die PDF im Beispiel ist die Diagrammansicht. Die [mobile Prüfansicht](mobile-pruefansicht.png) zeigt die Unterscheidung zwischen ausgewähltem Pfad und zusätzlichem Beleg. Eine vollständige native QEA-Abgabe benötigt die konkrete QEA-Basis und ihre Katalog-GUIDs.

| Unabhängiger Leser | Beobachtetes Ergebnis |
|---|---|
| LibreOffice Writer, Calc und Draw | Die erzeugten DOCX-, XLSX- und VSDX-Dateien des fiktiven Falls und des historischen Raum-Falls ließen sich öffnen und als PDF ausgeben. |
| Chromium 150 | Mobile Ansicht bei 390 CSS-Pixeln. Das Diagramm-PNG wurde im Browser erzeugt und dekodiert. |
| Archi 5.12.0, fiktiver Verwaltungsvorgang und RAUM-Archiv | Der fiktive Fall behielt 4 Elemente, 3 Beziehungen, 1 Sicht und alle 182 Eigenschaftswerte. Das Raumbeispiel behielt seine IDs und gerichteten Beziehungen. Bei 11 von 103 Eigenschaftswerten änderte sich der Leerraum. Die 9 bzw. 5 Namen behielten ihren Wortlaut und ihre Zuordnung, verloren aber die Sprachangabe `en`. Die Rückexporte enthielten keine der 4 bzw. 2 expliziten Knotenbeschriftungen. |
| Archi 5.12.0, Taxonomy-Referenz | Alle 8 Namen verloren die Sprachangabe `en`. Beim Modellnamen und einem Sichtnamen entfiel außerdem ein abschließendes Leerzeichen. Alle 5 expliziten Knotenbeschriftungen fehlten im XML-Rückexport. |
| Öffentliches FITKO-Modell als externe Kontrolle | Archi behielt 662 Elemente, 1.619 semantische Beziehungen und 273 Sichten. Bei der Rückgabe fehlten 33 von 1.636 grafischen Verbindungen und 1.606 leere Beziehungsnamen. Bei 34 weiteren Namen und 51 Eigenschaftswerten änderte sich der Leerraum. Die 949 ausgegebenen Namen und alle 5 Dokumentationstexte verloren die Sprachangabe `de`. Die 5 Dokumentationstexte behielten Wortlaut und Objektzuordnung. Auch bei ausgeblendeter Sprache fehlen 281 explizite Diagrammbeschriftungen und kommen 476 hinzu. |
| Native QEA | 39 Tests für Basiskatalog-Erkennung und native Ausgabe. Die öffentlich gelieferte ADMBw-MDG 2026.05 und die Projekt-Prüfreferenz stimmen nach Ausblenden der anonymisierten Supportadresse strukturell überein. Die Ausführung in Sparx Enterprise Architect, Require.7 und Microsoft Visio wurde in diesem Durchlauf nicht geprüft. |

Alle vier gespeicherten Archi-5.12.0-Rückexporte ergeben mit `--require-lossless` den Exitstatus 1. Der Vergleich zählt Namen, Dokumentation und explizite Beschriftungen an Modell, Elementen, Beziehungen, Sichten, Knoten und Verbindern. Jeder Eintrag ist durch Objekttyp, Objekt-ID, effektive XML-Sprache und exakten Text einschließlich Leerraum bestimmt. Mehrfache Einträge zählen einzeln. Die zusätzlichen Gruppen mit `IgnoringLanguage` zeigen, welcher Text am selben Objekt erhalten blieb. Die Eigenschaftsprüfung berücksichtigt Objekt-ID, Eigenschaftsnamen und Wert. Der JSON-Prüfbericht enthält die Zählungen und die SHA-256-Prüfsummen der Dateien. [Archi-Vergleich](archi-5.12.0.json) · [FITKO-Referenzarchitektur](https://docs.fitko.de/fit/fit-referenz/dokumentation_refarc/inanspruchnahme/archimate_inanspruchnahme/) · [MDG-Abgleich](mdg-comparison.json)

### Sichtprüfung in Archi 5.12.0

Archi importierte den fiktiven Verwaltungsvorgang und die Taxonomy-Referenz jeweils aus zwei Dateien: dem ursprünglichen Taxonomy-Export und dem XML-Rückexport aus Archi. Für jede Datei erzeugte Archi anschließend mit `--xmlexchange.import <datei> --html.createReport <ordner>` einen eigenen HTML-Bericht. Verglichen wurden Breite, Höhe und sämtliche dekodierten RGBA-Pixel der Diagramme aus beiden Berichten.

| Diagramm | Pixelmaße | Ergebnis |
|---|---|---|
| [Verwaltungsvorgang im Archi-Bericht](archi-5.12-verwaltung.png) | 604 × 272 | Alle vier Knotenbeschriftungen sichtbar, pixelgleich. |
| Taxonomy-Referenz, geschichtete Sicht | 968 × 72 | Alle drei Knotenbeschriftungen sichtbar, pixelgleich. |
| Taxonomy-Referenz, Auswirkungssicht | 604 × 72 | Beide Knotenbeschriftungen sichtbar, pixelgleich. |

In diesen drei Sichten entspricht jede explizite Knotenbeschriftung dem Namen ihres referenzierten Elements. Archi zeigt die Elementnamen weiterhin an. Im Rückexport fehlen die expliziten XML-Beschriftungen und die Sprachangaben. Eine Gegenprobe ersetzte in der geschichteten Referenzsicht ausschließlich die XML-Knotenbeschriftung `Other` durch `View-specific heading`. Der Name des referenzierten Elements blieb `Other`. Archi zeigte bereits nach dem ersten Import weiterhin `Other`. Die Diagramme blieben pixelgleich, und der XML-Rückexport hatte sogar dieselbe SHA-256-Prüfsumme wie ohne die geänderte Beschriftung. Wer eine sichtenspezifische Beschriftung aus einer solchen Rückgabe wiederherstellen möchte, benötigt die Originaldatei.

Die Taxonomy-Rückgabeprüfung kann die beiden im Referenzfall gekürzten Modell- und Sichtnamen jetzt mit der Originaldatei abgleichen. Der Prüfer erhält für jeden betroffenen Namen einen Eintrag `ARCHI_NAME_TRAILING_SPACES_OMITTED`. Das geprüfte Austauschmodell übernimmt die exakten Originalnamen. [Original und Archi-Rückexport](../../../taxonomy-export/src/test/resources/interoperability/archi-return/README.md)

Die Beispiele lassen sich mit Java 25 über `./mvnw -pl taxonomy-reporting -am -Dtest=RequirementOutcomeTraceTest -Dsurefire.failIfNoSpecifiedTests=false -Dtaxonomy.qa.outcome.directory=/tmp/taxonomy-outcome-example test` erzeugen. Die Bildschirmfotos und die PNG-Diagrammrasterung wurden separat in Chromium geprüft. Für die vertiefte Matrix `-pl taxonomy-analysis -am -Dtest=AdministrativeFragmentFactorialTest` verwenden. Für den MDG-Abgleich dient `bash .github/scripts/taxonomy-tooling.sh check-admbw-source <offizielle-MDG.zip>`, für einen eigenen Archi-Rundlauf `bash .github/scripts/taxonomy-tooling.sh compare-archimate-consumer <lieferung.xml> <rueckgabe.xml>`.


Der MDG-Strukturhash verwendet die W3C Exclusive XML Canonicalization 1.0 ohne Kommentare in Java 25. Der Vergleich entfernt ausschließlich das Attribut `MDG.Technology/Documentation/@supportURI` aus dem geparsten Dokument. XML-Zeichencodierung und Attributreihenfolge werden vereinheitlicht, Textinhalte erhalten. Der frühere Strukturhash `ee1d721be1dd92daed371388b11a8fa45d6503979fc9ab81600efa0a946ada38` entstand mit einer anderen Namespace-Präfixdarstellung. Die SHA-256-Werte beider XML-Originale stehen im Prüfprotokoll. Bei `compare-archimate-consumer` bewirkt `--require-lossless` einen Fehlerstatus, sobald eine Vergleichsgruppe Verluste oder Ergänzungen aufweist.
