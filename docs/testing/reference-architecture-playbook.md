# Referenzarchitekturen: wiederverwendbares Testdrehbuch

Dieses Drehbuch verbindet den [Abnahmelauf für eine konkrete Organisation](#organisationsabnahme) mit den technischen Prüfschritten A–J. Ein Ergebnis gilt erst mit einem zugehörigen Laufprotokoll und gespeicherter Evidenz. Die drei technischen Referenzfälle stehen in [reference-architecture-cases.json](reference-architecture-cases.json). Die Quelle beschreibt ein Referenzmuster; zusätzliche Testannahmen sind gesondert gekennzeichnet.

Der [Prüflauf vom 6. Dezember 2026](../qa/2026-12-06-reference-and-export-rerun.md) dokumentiert die erneute fachliche Prüfung, die Übergaben an die Lesewerkzeuge und die nachgestellten Fehlerfälle.

Der [Fachablauf mit zwei Empfängern](cross-sector-acceptance/source-process/README.md) prüft getrennt, ob Haupt- und Ausnahmeweg aus dem Original nachvollziehbar sind und ob das Katalogmodell ihre Umsetzung belegt.

Nur `cases[i].requirement.text` wird als ursprüngliche Anforderung in die Anwendung eingegeben. `oracle`, Quellen, Erwartungsfunktionen und Prüfkriterien bleiben vom antwortenden Modell getrennt. Der Prüfer erhält sie erst zur Auswertung. Ein identischer Graph oder bestimmte Katalog-IDs sind nicht vorgeschrieben.

### Zusätzliche kommunale Abnahmefälle

Die [vier Originaltexte](municipal-acceptance/inputs/) werden einzeln als neue Anforderungen eingegeben. Vor der Ausführung den SHA-256 des UTF-8-Originals prüfen. Im ersten Modellaufruf erhält der Anbieter nur die von der Anwendung erzeugte Anfrage. [Fachkriterien für Auszahlung, Statistik und Raumvergabe](municipal-acceptance/oracle.json) und [Kriterien für die Buchausleihe](municipal-acceptance/leihe-oracle.json) sind ausschließlich zur anschließenden Auswertung bestimmt.

Die aufgezeichneten Läufe belegen einzelne fachliche Schritte. Bei der Raumvergabe verfolgt ein Teilstand das Angebot nach der Stornierung bis zur ersten vorgemerkten Person. Bei der Statistik verbindet ein Teilstand Freigabesteuerung und Veröffentlichung, fünf Pflichten bleiben offen. Bei der Ausleihe stehen drei aus dem Original gestützte Teilfunktionen und nach 48 Aufrufen weiterhin null geprüfte Beziehungen. Die Berichte benennen Snapshot, Budget und Vergleichsstand. [Raumvergabe](municipal-acceptance/raum-002-angebotsnachweis.md) · [Statistik und Ausleihe](municipal-acceptance/statistik-und-ausleihe.md)

| Fall | Entscheidend für die Abnahme | Gegenprobe |
| --- | --- | --- |
| Auszahlung | Die Grenze von 5.000 Euro bestimmt die Zuständigkeit. Eine Änderung entwertet sämtliche Freigaben. Die Kasse führt nur einen gültigen Auftrag aus. | Genau 5.000 und 5.000,01 Euro prüfen. Einen bereits freigegebenen Auftrag ändern und anschließend die Auszahlung versuchen. |
| Statistik | Die Prüfstelle sieht exakte Zahlen. Die öffentliche Darstellung unterscheidet vier und fünf Fälle. Eine Korrektur braucht eine neue Freigabe. | Intern und öffentlich dieselbe Zeile vergleichen und anschließend eine freigegebene Fallzahl ändern. |
| Raumvergabe | Vormerkung, verbindliche Bestätigung und Angebot sind unterschiedliche Zustände. Eine Stornierung berücksichtigt die Reihenfolge der Warteliste. | Zwei überlappende Buchungen für denselben Raum prüfen. Nach der Stornierung ein Angebot unbeantwortet lassen. |
| Buchausleihe | Eine fremde Vormerkung sperrt die Verlängerung. Ohne Vormerkung ist sie einmal möglich. Die Rückgabe ermöglicht die Abholung. | Erneut verlängern und eine Rückgabe ohne nachfolgende Ausleihe prüfen. |

Für jede Pflicht die genaue Quellstelle, ihren Zustand in der gespeicherten Ableitung und die tatsächlich belegten Architekturschritte erfassen. Eine passende Anwendung im Suchergebnis ist ein Kandidat. Für einen fachlichen Pfad die beteiligten Rollen, übergebenen Zustände, Bedingungen und einen Gegenfall einzeln prüfen. Offene Entscheidungen zum Kanal oder Dateiformat müssen offen bleiben. Pro Stand Eingabe, Ausführungsart, Suchumfang, Budget, Laufzeit, Modellaufrufe und Snapshot festhalten. Gleich budgetierte Erstläufe, Fortsetzungen und der reguläre Knotenbewertungspfad werden jeweils gesondert ausgewertet.

Bei der Sichtprüfung dieselbe gespeicherte Version im Anforderungseditor, in Ergebnis, Architektur, Klärung, Übernahme und Export öffnen. Die erreichbaren Ansichten und Dateien bei Desktop- und schmaler mobiler Breite prüfen. Für leere Architekturen die Meldung, den Zugriff auf den Analysebericht und die Antwort der Diagrammexporte erfassen. Für vorhandene Graphen zusätzlich Kantenbeschriftung, Richtung und Übereinstimmung mit dem exportierten Modell prüfen. Pro Fläche das konkrete Ergebnis, einen Bildnachweis und den Grund für jeden ausgelassenen Schritt erfassen.

### Wiederverwendbare Teilarchitekturen prüfen

Vor dem Lauf einen ungesehenen Fachtext und seine Sollkriterien getrennt ablegen. Für ein vorhandenes Muster zusätzlich ein Positivbeispiel, einen ausdrücklich zurückgenommenen Schritt und einen fachfremden Text prüfen. Erst nach der Ausführung den Fachprüfer mit den Sollkriterien vergleichen lassen. Für jede Variante Katalogedition, Textstellen, Kandidaten, verifizierte Kanten, fehlende Pflichtpfade und Modellaufrufe festhalten. Für die Zeitmessung gehören die warme lokale Vorschau, der erste gespeicherte Stand und der erste fachlich brauchbare Entwurf in getrennte Spalten. Falls ein Entwurf den Maßstab verfehlt, bleibt die letzte Zeitangabe offen.

Beim Empfänger dieselben Word-, HTML- und Diagrammdateien öffnen, die das Projekt ausgegeben hat. Die erste erkennbare fachliche Aussage, die Lesbarkeit auf schmalem Bildschirm und die Navigation zum Original prüfen. Für die Übergabe an ein Modellierungswerkzeug die importierte und erneut exportierte Datei mit dem Original vergleichen, einschließlich Objektkennungen, Richtung, Diagrammvorkommen und Verlusten. [Durchlauf mit Katalog, Gegenproben und Empfängerdateien](fragment-reuse/README.md)

### Bedienbarkeit im Zusammenspiel mit einem Modellierungswerkzeug

Zwei Bearbeitungswege erhalten gleich schwere, vorab bewertete Fälle. Der erste verwendet den üblichen Ablauf des Fachbereichs mit seinem Modellierungswerkzeug, der zweite ergänzt denselben Ablauf um Taxonomy. Installation, EA-Profil oder Archi-Version, Eingangsmodell, verfügbare Zeit und Ergebnisformat protokollieren. Fachprüfer und Modellierer führen beide Wege aus. Für die zweite Person die Reihenfolge und die Fälle tauschen. Die fachliche Bewertung der gespeicherten Ergebnisse erfolgt ohne Kenntnis des Bearbeitungswegs.

| Aufgabe | Erfolgsnachweis am gespeicherten Ergebnis |
|---|---|
| Eine Übergabe erklären | Richtigen Sender, Empfänger und Gegenstand mit wörtlicher Fundstelle zeigen. |
| Einen Ausnahmeweg verfolgen | Auslösende Bedingung, abweichenden Empfänger und daraus resultierende Aktion belegen. |
| Eine geänderte Anforderung übernehmen | Betroffenen Schritt finden, fachlich anpassen und seine stabile Kennung sowie die unveränderten Nachbarelemente in der Rückgabe nachweisen. |
| Eine Lieferung fachlich abnehmen | Eine vorab eingebaute falsche Richtung und eine unbegründete Kanalvorgabe erkennen und beide Entscheidungen begründen. |

Je Person und Aufgabe Erfolg, Bearbeitungszeit, benötigte Hilfe und Wiederholungen festhalten. Maschinenlaufzeit, aktive Bearbeitungszeit und Wartezeit auf eine Person getrennt erfassen. Fehlgeschlagene Aufgaben sowie nicht erreichte Pflichtpfade bleiben in der Auswertung sichtbar. Die Empfängerprüfung an einer einzelnen Beispieldatei belegt den geprüften Austauschweg. Für Aussagen zur Bedienbarkeit sind die abgeschlossenen Aufgaben der Teilnehmenden maßgeblich.

<a id="organisationsabnahme"></a>

## Abnahme für eine konkrete Organisation

Der Fachbereich legt zuerst fest, wofür er das Ergebnis verwenden will, wer es prüft und welche Fehler diesen Einsatz ausschließen. Dazu gehören der Hauptablauf, ein Ausnahmefall, offen zu haltende Entscheidungen, die erforderlichen Ausgaben und das empfangende System mit Version. Die Betriebsverantwortlichen ergänzen Einsatzumgebung, zugelassene Daten, Modellanbieter, Rollen, erwartete gleichzeitige Nutzung und die lokal akzeptablen Wartezeiten. Diese Angaben kommen in denselben Laufbericht wie die Prüfschritte A–J.

Für einen ersten Vergleich stehen zwei fiktive Fachanforderungen bereit. Im **Fachgroßhandel** darf bei einer teilweise angenommenen Retoure nur die angenommene Menge gutgeschrieben werden. Eine erneut zugestellte Meldung darf keine zweite Gutschrift auslösen. Im **Landesprüfungsamt** bleiben bei abweichenden Einzelbewertungen Endergebnis und Namenszuordnung bis zum Ausschussentscheid offen. Jeder Fall enthält sechs Pflichtkriterien sowie einen Haupt- und einen Ausnahmepfad mit Gegenbeispielen. [Retoure RET-001](cross-sector-acceptance/inputs/RET-001.txt) · [Prüfungsamt PRUEF-001](cross-sector-acceptance/inputs/PRUEF-001.txt) · [Prüfkriterien Retoure](reference-path-oracles/RET-001.json) · [Prüfkriterien Prüfungsamt](reference-path-oracles/PRUEF-001.json)

Der [Laufnachweis für beide Branchen](cross-sector-acceptance/pruefprotokoll.md) dokumentiert die fachlichen Befunde je geprüftem Stand. Die [Empfängerprüfung](cross-sector-acceptance/handoff-evidence.json) bindet die geöffneten Berichte an ihre gespeicherten Analysen.

Für die eigene Einführung zusätzlich einen repräsentativen, zur Verarbeitung freigegebenen Text des Fachbereichs prüfen. Der Fachprüfer legt seine Kriterien vor dem Lauf fest. Nur der Eingabetext geht in die Anwendung. Der Fachbereich prüft, welche seiner Rollen, Begriffe und Übergaben der gewählte Katalog abbildet. Bleibt etwa die Gutschrift einer einzelnen Retourenposition unbelegt, wird diese Lücke mit der konkreten Quellstelle dokumentiert. Zusätzliche Quellkataloge oder Lieferprofile wie FIM oder ADMBw werden für den vereinbarten Anwendungsfall ausgewählt. [Verwaltungsquellen und Profilumfang](administrative-architecture/README.md)

| Station | Was der Prüfer tut | Woran der Fachbereich das Ergebnis erkennt |
| --- | --- | --- |
| 1. Anforderung im Projekt erfassen (A) | Mit der vorgesehenen Rolle Projekt und Anforderung öffnen, Original eingeben und V1 erneut lesen. Bei einem Dokumentimport auch die tatsächlich übernommenen Passagen prüfen. | Quelltext, Eingabekanal, Text-Hash und V1 sind zuordenbar. Einschränkungen bei der Übernahme bleiben sichtbar. [Portfolio-Handbuch](../de/PROJECT_REQUIREMENT_PORTFOLIO.md) |
| 2. Optionalen E-Mail-Eingang prüfen | Falls die Organisation Mailaufträge einsetzen will, dieselbe Anforderung vom zugelassenen Testpostfach senden. Im Betreff Auftrag und Formate nennen. Bestätigung, persönliche Statusseite, Ergebnisnachricht und Anhänge im Empfängerpostfach prüfen. Eine Nachricht eines weiteren, nicht zugelassenen Testabsenders darf keinen Auftrag erzeugen. | Gewählter Umfang, Teilstatus, fehlende Zeichnungen und verfügbare Anhänge entsprechen dem tatsächlichen Mailauftrag. Nur die zugelassene Absenderadresse erhält Ergebnisse. Den Mailauftrag und den Portfolio-Lauf einzeln protokollieren. Für einen Vergleich sind die tatsächlich extrahierten Texte maßgeblich. Der Mailpfad verarbeitet einen privaten Auftrag ohne Veröffentlichung im Portfolio. Persönliche Statuslinks im teilbaren Bericht schwärzen. [Mailbetrieb und Formate](../de/MAIL_ANALYSIS.md) |
| 3. Analyse bedienen und Teilstand prüfen (B–C) | Mit dem vorgesehenen Modell starten. Mit einer Person aus der Zielrolle Fortschritt, Reload, gespeicherten Stand, offene Arbeit und die nächste verfügbare Aktion prüfen. Die Person benennt eine belegte Aussage und eine offene Frage oder Pflicht anhand der Oberfläche. | Job, Versuch, Snapshot und Teilstatus lassen sich wiederfinden. Für jeden Pflichtpfad sind Quelle, Akteur, Objekt, Richtung und Bedingung prüfbar oder als Lücke erfasst. Den Zeit- und Aufrufaufwand bis zum ersten brauchbaren Entwurf nach Abschnitt 4 messen. |
| 4. Fachliche Korrektur verfolgen (D–G) | Eine Rückfrage beantworten oder ausdrücklich offen lassen. Den überarbeiteten Vorschlag prüfen, die Übernahme bestätigen, V2 erneut analysieren und S1 wieder öffnen. | Textänderung und Entscheider sind belegt. S1 bleibt an V1 gebunden. S2 gehört zur akzeptierten V2. Zeit für menschliche Nacharbeit und unbelegte Ergänzungen getrennt festhalten. |
| 5. Ergebnis übergeben (H) | Den vereinbarten Bericht und gegebenenfalls das Modell aus dem gewählten Stand herunterladen. Der Empfänger öffnet die übergebenen Dateien in seinem Zielprodukt und verfolgt einen Pflichtpfad sowie eine offene Entscheidung. Bei vereinbarter Weiterbearbeitung ändern, speichern, erneut öffnen und den Rückexport mit dem Ausgangsstand vergleichen. | Für jede Datei stehen Snapshot, Umfang, SHA-256, Zielprodukt mit Version, tatsächlicher Prüfschritt, Befund und fachlich relevante Verluste im Protokoll. Bei einem leeren Graphen den Bericht und die konkret nicht lieferbaren Zeichnungen angeben. [Exportprofile](../de/FEATURE_MATRIX.md) · [Archi-Rundläufe und QEA](administrative-architecture/README.md) |
| 6. Ergebnis nachprüfen und entscheiden (I–J) | Ein vom Antwortgeber unabhängiger Prüfer vergleicht S1 und S2 jeweils mit den vorab festgelegten Kriterien. Einen korrigierten Befund erneut ausführen. Einen zweiten Prüfer die Quelle, Laufkonfiguration, entscheidende Quellstelle und Datei im archivierten Paket wiederfinden lassen. | Jede Pflicht hat ein Urteil mit Begründung und Fundstelle. Wiederholung und historische Ergebnisse behalten ihre eigenen Kennungen. Die fachliche Freigabe nennt Verwendungszweck, verbleibende Lücken und Verantwortliche. |

**Pilotentscheidung.** Ein begrenzter Pilot kann z. B. das Erstellen fachlich zu prüfender Entwürfe mit Testdaten erlauben. Der Fachbereich hält fest, welche Aufgaben die Teilnehmer damit erledigen dürfen, wer jeden Entwurf prüft und wann der Pilot ausgewertet wird. Fehlt eine verbindliche Freigaberegel im Entwurf, kann die Erkundung weitergehen. Für einen Auftrag, der genau diese Regel als vollständiges Ergebnis voraussetzt, bleibt die Fachabnahme offen.

**Produktiventscheidung.** Die zuständigen Fach- und Betriebsverantwortlichen prüfen denselben Anwendungsfall auf der vorgesehenen Installation. Sie dokumentieren Rollen- und Projekttrennung mit zwei Testkonten, Wiederherstellung in einer separaten Instanz, die tatsächlich benötigten Zielprogramme, zugelassene Datenflüsse und menschliche Prüfung. Bei den vereinbarten Fallgrößen und parallelen Nutzern messen sie Lauf- und Wartezeiten, Fehler, Modellaufwand und frische Aufrufe. Für jede betriebsrelevante Lücke werden Auswirkung, zuständige Person und Nachprüfung festgehalten. Der Entscheid mit Datum und Geltungsbereich steht in der [Deployment-Checkliste](../de/DEPLOYMENT_CHECKLIST.md) mit den [Verantwortlichkeiten für die Freigabe](../en/DEPLOYMENT_CHECKLIST.md#sign-off).

**Welche Ausführung welchen Nachweis liefert**

- Die [Szenarioabnahme](scenario-acceptance.md#ausführen) führt Browser, gespeicherte Ergebnisse und gerenderte Dateien mit fachlich verfassten Modellantworten zusammen. Die [Copilot-Sitzung](../qa/authoritative-copilot-session-e2e.md) deckt insbesondere Abbruch, erneuten Start und Wiederverbindung ab. Die CI archiviert den jeweiligen Szenariolauf 14 Tage. Für eine spätere Abnahme die zulässigen Artefakte mit Commit, Lauf-ID und Prüfsummen rechtzeitig sichern. [CI-Workflow](../../.github/workflows/scenario-acceptance.yml)
- Der native Portfolio-Aufruf und die unabhängige Auswertung weiter unten verwenden `NativeReferencePortfolioSessionTest` und `ReferenceBudgetCampaignTest`. Sie lassen sich mit einem eigenen Anbieter oder einem getrennten Antwortgeber wiederholen. Im [Referenzlauf vom 3. Dezember](../qa/2026-12-03-reference-performance.md) erreichten alle drei Fälle V1/S1 und V2/S2. Die unabhängige Prüfung bestätigte für keinen Fall einen vollständigen Pflichtpfad.
- Für den Mailkanal prüft der [Transporttest](../../taxonomy-app/src/test/java/com/taxonomy/mail/MailTransportRoundTripTest.java) Eingang und Rückzustellung über einen lokalen TLS-Mailserver mit ersetztem Analyseprozessor. Der [Anwendungstest](../../taxonomy-app/src/test/java/com/taxonomy/mail/MailAnalysisApplicationIT.java) prüft Analyse und Exporter mit simulierten Modellantworten. Der Lauf in Station 2 ergänzt beide Nachweise um das Postfach und den Anbieter der konkreten Installation.

## 1. Vorbereitung und Nachvollziehbarkeit

1. Git-Commit, Tree-ID und Änderungen des tatsächlich gestarteten Builds festhalten; Baseline und spätere Korrektur getrennt kennzeichnen. Dieses Drehbuch setzt keinen erfolgreichen Build voraus.
2. Anwendung, vollständigen produktiven Katalog und aktivierte Module/Plugins inventarisieren. Katalogfingerprint, Profilversionen, Sprache, Umfang, Budgets, Parallelität, Verifikationsläufe und Embedding-Konfiguration speichern.
3. Testkonto und isoliertes Projekt verwenden. Für jeden Fall eine neue Anforderung anlegen; keine Ergebnisse, Scores, Architekturbeziehungen oder Erfolgszustände in die laufende Anwendung injizieren.
4. Anbieter, Modellkennung, Sampling-Einstellungen, Transportmodus, Java-/Browserversion, Betriebssystem, CPU/RAM und Ressourcenlimits protokollieren. Geheimnisse aus Protokollen entfernen.
5. Anforderungsdatei und tatsächlich eingegebenen UTF-8-Text hashen. Quell-URLs, Abrufdatum, Dokumentversion und gegebenenfalls lokal gesicherte Quelldatei mit Hash festhalten; veränderliche Webseiten nicht als unveränderliche Fassung behandeln.
6. UTC-Zeit für Zuordnung und monotone Zeit für Dauern erfassen. Browser, Server und Relay über Operation-/Request-IDs korrelieren; Zeitachsen nur bei nachgewiesener Synchronisation zusammenführen.
7. Netzwerk-/Konsolenfehler, tatsächliche Requests und Antworten, Statuswechsel und Downloads sichern. Unbekannte oder nicht erreichte Schritte erhalten `NICHT_AUSGEFÜHRT`, nicht `BESTANDEN`.

Beim lokalen HSQLDB-Vergleich das dateibasierte Profil `hsqldb-file` samt wirksamem Schema-Modus
protokollieren. Ein Dateipfad allein legt die Start- und Wiederherstellungsregeln der Anwendung nicht fest.
Im Laufprotokoll Abbruch vor dem Snapshot, gespeicherten Teilerfolg und erfolgreichen Wiederanlauf anhand
von Jobkennung, Anforderungsversion und Snapshotkennung unterscheiden.

Vor einem langen Lauf die unterstützte Online-Sicherung nutzen oder alle schreibenden Dienste geordnet stoppen und den konsistenten Gesamtzustand sichern. In einer getrennten Instanz wiederherstellen, die Anwendung starten, mit dem Testkonto anmelden und einen bekannten Projektstand lesen. Einmalig erzeugte Testzugangsdaten privat und getrennt vom Evidenzpaket aufbewahren. Im Laufprotokoll dauerhaft gesicherte Prüfevidenz und tatsächlich wiederherstellbaren Laufzeitstand mit ihrem jeweiligen Umfang ausweisen.

Der [Assistant Completion Relay](../dev/assistant-completion-relay.md) darf echte Anwendungsprompts an einen isolierten Antwortgeber transportieren. Dieser erhält weder die unabhängige Referenz noch vorgefertigte Antworten. Ein solcher Lauf prüft Transport, Orchestrierung, Verarbeitung und das beobachtete Antwortverhalten. Er misst **keine vLLM-Geschwindigkeit und keine Inferenzleistung eines lokal angegebenen Modellnamens**. Fehlender Modellzugang bleibt eine dokumentierte Grenze.

Bei mehreren Antwortgebern werden Anfragen exklusiv beansprucht und Antworten atomar veröffentlicht. Ein Wechsel des antwortenden Modells oder der Worker-Zuordnung erhält einen Zeitstempel und eigene Herkunftskennungen. Ein gemischter Assistant-Lauf darf nicht als Benchmark eines einzelnen unveränderten Modells ausgewiesen werden. Eine korrigierte, noch nicht veröffentlichte Antwort ist von einer bereits ausgelieferten und anschließend durch die Anwendung abgelehnten Antwort zu unterscheiden.

## 2. Ablauf je Referenzfall

| Schritt | Aktion | Zu sichernder Nachweis / Erfolgskriterium |
| --- | --- | --- |
| A | `requirement.text` unverändert erfassen und speichern | Fall-ID, Projekt-/Anforderungs-ID, Version V1, Text-Hash; kein Oracle-Text in der Eingabe |
| B | Erste Analyse mit dokumentiertem Profil starten | Operation-ID, tatsächliche Prompts/Antworten, Fortschritt, Abbruchmöglichkeit und Rohzeiten |
| C | Ergebnis vollständig öffnen | Terminalstatus, Abdeckung und ausgelassene Arbeit unterscheiden; gespeicherten Snapshot S1 separat abrufen |
| D | Klärung/Präzisierung aus dem Ergebnis starten | Fragen, Änderungsvorschlag und Bezug auf V1 sichern; fachliche Lücken konkret benennen |
| E | Fragen anhand des vorhandenen Falltexts beantworten | Nicht festgelegte Last, Fristen oder Produkte ausdrücklich offen lassen; `unansweredQuestions` als offene Entscheidungen erhalten |
| F | Präzisierung prüfen und ausdrücklich übernehmen | Vergleich V1/V2; wer wann welchen Text akzeptiert hat; ein Vorschlag allein darf V1 nicht überschreiben |
| G | Neu analysieren | Request muss V2 referenzieren; eigenständige Operation und Snapshot S2; V1/S1 bleiben abrufbar |
| H | Quellen/Ansichten/Exporte prüfen | Abschnitt 4 und 5; keine Vermischung von S1, S2 und Arbeitsarchitektur |
| I | Unabhängig bewerten | Funktionen, fachliche Pfade und Qualitätskriterien gegen das Oracle; konkrete Evidenz je Kriterium |
| J | Befund korrigieren und betroffenes Verhalten wiederholen | Vorher-/Nachher-Evidenz getrennt; neue IDs und Buildbindung; keine rückwirkende Änderung des alten Ergebnisses |

Die Übernahme in F ist ein fachlicher UI-Schritt im autorisierten Testablauf, keine zusätzliche Erlaubnisanfrage an den Auftraggeber. Neue fachliche Festlegungen dürfen nur aus dokumentierten Antworten entstehen. Eine unbeantwortete Frage darf nicht als Zustimmung oder angenommener Zahlenwert erscheinen. Abgelehnte Vorschläge und Abbruch müssen den bisherigen Anforderungstext erhalten.

Für F eine Anforderung wählen, deren Versionsnummer von ihrer Datenbank-ID abweicht. Im Vorschaudialog die Nummern der Quellversion und der aktiven Version prüfen. Während der Aktualisierung nach der Übernahme eine neuere Version erzeugen. Bestätigung und Verlauf müssen weiter die Zielversion aus dem Übernahmebeleg nennen. Ist nur die ID bekannt, muss sie als ID beschriftet sein.

Mindestens einen Nachlade-/Wiederaufnahmefall während B oder G prüfen. Fortsetzungen gehören zur ursprünglichen Operation, werden aber mit eigenen Zeitgrenzen und Snapshots protokolliert. Budgetende, Teilanalyse, Fehler, Abbruch und fachlich vollständiges Ergebnis sind unterschiedliche Zustände.

### Teilanalyse, Zeitgrenze und nächste Aktion

Mindestens einen realen Stopp mit `TIME_LIMIT` prüfen. Status, Stoppgrund und gespeicherte Ergebnisse
beim ersten Öffnen, nach Reload und, soweit vorhanden, beim erneuten Öffnen desselben Snapshots vergleichen.

| Beobachteter Zustand | Sichtbare Erklärung und zulässige nächste Aktion |
| --- | --- |
| `PARTIAL` mit `TIME_LIMIT` und lesbarem Snapshot | Die Zeitgrenze hat die Analyse beendet; das gespeicherte Ergebnis ist unvollständig. Verfügbare Ergebnisse und offene oder unbekannte Abdeckung nennen. Keine Erfolgsaussage über eine vollständige Architektur. |
| Zeitgrenze ohne lesbaren Snapshot | Kein gespeichertes Ergebnis behaupten. Den vorhandenen Vorgang und seinen Wiederherstellungszustand prüfen; eine neue Vollanalyse als neue Arbeit kennzeichnen. |
| Noch laufender Vorgang | Erkennbar weiter warten können. Nur belegte Phasen oder Mengen anzeigen; unbekannte Restarbeit bleibt unbestimmt. Keine aus verstrichener Zeit erfundene Fertigstellung oder Restdauer. |
| Status wegen Verbindungsstörung unbekannt | Die unterbrochene Beobachtung erklären. Den bekannten Vorgang erneut lesen; weder einen Workerfehler behaupten noch automatisch eine zweite Analyse starten. |

Die Ergebnisansicht erklärt, ob die Verarbeitung automatisch weiterläuft, eine ausdrückliche Fortsetzung
benötigt oder nur eine neue Analyse angeboten werden kann. Die Freigabe folgt dem Serverzustand;
eine nicht verfügbare Fortsetzung erhält einen verständlichen Grund. Fachliche Autorenfragen und
noch offene Architekturarbeit bleiben gemäß `questionOwner` getrennt. Ohne Autorenfrage keine Pflicht zur Klärung suggerieren.

Ein Fortschrittswert beschreibt seinen tatsächlichen Nenner, nicht den Erfüllungsgrad der Architektur.
Terminalstatus, gemessene Dauer und Stoppgrund bleiben beim späteren Lesen konsistent; fehlende Messwerte bleiben unbekannt.

Die Regressionsprobe für gespeicherte Ergebnisse umfasst „Teilweise“ mit `TIME_LIMIT` nur in einer englischen Rohdiagnose.
Ein aufgezeichneter `TIME_LIMIT`-Grund in `relationSearchReport.stopReason` erhält eine lokalisierte Erklärung des beendeten Laufs,
des erhaltenen Teilstands und der noch zu prüfenden Arbeit, auch ohne Budgetzähler. Aus `PARTIAL` allein keine Zeitgrenze ableiten;
Rohdiagnosen bleiben unverändert zugänglich, und die Erklärung verspricht keine ungeprüfte Fortsetzung.

### Wiederaufnahme und lange Ausführungen

| Situation | Erwartetes Verhalten | Konkreter Nachweis |
| --- | --- | --- |
| Laufende Analyse, Reload | Derselbe Vorgang bleibt ausgewählt; konkurrierende Startaktionen bleiben gesperrt. | Operation-ID vor/nach Reload, zugehöriger Job/Item/Attempt, tatsächliche Bedienelemente |
| Unklare Start-/Fortsetzungsantwort | Zuerst den vorhandenen Vorgang lesen; keine automatische neue Analyse. | Ausgelöster Request, beobachtete Antwort oder Verbindungsstörung, anschließende reine Lesezugriffe |
| Unterbrechung nach Worker-Zulassung, vor dem ersten Journal | Die Wiederherstellungsabfrage meldet verständlich, dass noch kein lokales Journal vorliegt; kein HTTP 500 und keine automatische Wiederholung. | Echte Transaktionsgrenzen prüfen: ein erwartetes fehlendes Journal darf die umgebende Statusabfrage nicht nachträglich zurückrollen. Versuch, Version, fehlender Snapshot und null Modellaufrufe bleiben unverändert. |
| Fehlgeschlagen/abgebrochen ohne nutzbaren Snapshot | Eine ausdrücklich gewählte neue Vollanalyse erzeugt einen neuen Vorgang und erklärt zusätzliche Modellaufrufe. | Alte/neue Operation-ID; alter Vorgang bleibt bei null abgeschlossenen Ergebnisdurchläufen |
| Lange konfigurierte Laufzeit | Die Ausführungsberechtigung endet nicht vor dem konfigurierten Arbeitsbudget; abgelaufene oder ersetzte Berechtigungen bleiben ungültig. | Native Frist-/Fencing-Regression; bei einem tatsächlich langen Lauf fortgesetzte Arbeit über die frühere Fehlergrenze hinaus |
| Begrenzt gespeicherte Teilanalyse | Gespeicherte Ergebnisse, offene Arbeit und normale Fortsetzung bleiben unterscheidbar. | Tatsächlicher PARTIAL-Snapshot, Fortsetzungskennung und unveränderte Herkunft bereits bewerteter Arbeit |

Ein lediglich reservierter Snapshot-Bezeichner im laufenden Job ist noch kein gespeichertes Ergebnis. Erst ein erfolgreicher, passend autorisierter Snapshot-Lesezugriff belegt seine Verfügbarkeit. Ein überstandener früherer Fehlerzeitpunkt beweist wiederum noch keinen vollständigen Durchlauf.

### Fachliche Breite bei begrenztem Budget

Mindestens einen Fall mit zwei unabhängigen Quellen, mehreren Beiträgen und Beziehungstypen sowie einem langen ersten Teilbaum verwenden. Innerhalb eines kleinen dokumentierten Call-Budgets muss neben konkreter Arbeit am ersten Pfad auch die weitere Quelle erreicht werden. Die unabhängige Verifikation eines bereits vorgeschlagenen Matches behält Vorrang. Offene Beiträge und Suchrichtungen dürfen bei Budgetende oder Abbruch nicht verschwinden; eine breitere Suche ist noch kein Nachweis vollständiger Pfade.

Frische Läufe verwenden die versionierte Planung `FAIR_INTENTS_ORDERED_DESCENT_V1`. Historische Journale behalten ihren eingefrorenen Scheduler. Die eng begrenzte Kompatibilität des Relations-Fingerprints ersetzt keine Prüfung von Providerartefakt, Konfiguration, Katalog oder Anforderung. Insbesondere kann ein neu gebauter Provider-JAR trotz gleicher Modellkennung nicht stillschweigend einen alten Lauf übernehmen. Für einen Vergleich alter und neuer Planung jeweils Build, Planversion, echte Calls, bestätigte Beziehungen, offene Arbeit und unabhängige Fachkriterien erfassen; eine bestandene Scheduler-Regression allein belegt keine schnellere oder bessere fertige Architektur.

### Belegte Partner und gespeicherte Beziehungen getrennt prüfen

Zuerst eine leere private Arbeitskopie verwenden. Den Prüffall mit allen freigegebenen Teilbäumen starten. Vorher die erwarteten fachlichen Rollen und Datenflüsse unabhängig von der Analyse festlegen. Pro Budgetabschnitt getrennt erfassen, welche Endpunkte im Suchraum liegen, welche gerichteten Paare tatsächlich angeboten wurden und welche nach unabhängiger Bestätigung in der Architektur sichtbar sind. Mehrere Belege für dieselbe Kombination aus Quelle, Typ und Ziel zählen als eine Beziehung. Optionale Vorschläge, abgelehnte Beziehungen, ungeklärte Fragen und unversuchte Paare gesondert beurteilen.

Neue Standardläufe mit Kandidatenprüfung verwenden `complete-prepared-routes-coverage-v7`. Laufende Analysen behalten ihren gespeicherten Plan einschließlich v5 und v6. Für den Vergleich dieselbe Anforderung, dieselben Teilbäume und dieselben Aufrufgrenzen verwenden. Die ersten acht Suchaufträge behalten die Reihenfolge aus v5. Danach können bis zu 16 weitere Aufträge mit eigenständig belegten Beiträgen an beiden Enden vorrücken. Bei überlappenden eindeutigen Textbelegen kommen bisher seltener berücksichtigte Quellen zuerst zum Zug. Die Prüfung eines konkreten Vorschlags und explizite funktionale Übergaben behalten Vorrang.

Nach einem Budgetstopp die noch offenen Zielgruppen kontrollieren und die Analyse fortsetzen. Für die Gegenprobe mit ausreichendem Budget müssen alle zuvor angebotenen Gruppen erhalten bleiben. Die Zahl der erreichten Quellen, der einzeln geprüften Beziehungen und der fachlich passenden Vorschläge getrennt ausweisen. Ein Planungstest mit gespeicherten Quellbeiträgen belegt nur die Reihenfolge. Die fachliche Abnahme erfordert einen eigenen Lauf.

Pro Teilbaum zuerst die besten Treffer der Gesamtanforderung und die belegten Begriffe der einzelnen Textstellen prüfen. Das optionale Feld `reviewHints` im zweisprachigen Katalogkontext bietet pro Abruf höchstens ein Viertel der Plätze je Teilbaum für Alternativen an. Die Obergrenze des ausgewählten Teilbaums bleibt gleich. Eine Alternative kann die unabhängige Prüfung eines weiteren Architekturbausteins auslösen. Sie ergibt allein weder eine eigene Trefferbewertung noch eine Begründung.

Als Gegenprobe eine Ausleihe mit einem Online-Terminal beschreiben und anschließend den Zugang ausschließen oder als offene Frage formulieren. Der positive Text rechtfertigt die Prüfung eines Netzdienstes. Ein konkretes Netzprotokoll bleibt eine Entwurfsentscheidung. Auf die Bindung an die Katalogausgabe und freigegebene Teilbäume achten. Bereits direkt gefundene Elemente müssen ihre Wertung behalten. Die Rangfolge anderer Teilbäume darf sich durch diesen Hinweis nicht verschieben.

Die Suche prüft mögliche Partner mit belegten eigenen Beiträgen frühzeitig. Im Standardplan brauchen beide Partner einen eigenen Katalogbezug. Eine gemeinsame eindeutige Textstelle erhöht die Priorität. Im Vergleichslauf mit v6 verdrängten zusätzliche Alternativen bei unverändertem Budget die Prüfung des erzeugten Informationsprodukts. Deshalb bei gleichem Aufrufbudget getrennt zählen, für welche Paare beide Endpunkte verfügbar waren, welche Paare tatsächlich geprüft wurden und welche gerichteten Beziehungen der Entwurf enthält. Ein ausdrücklicher funktionaler Übergang und die Verifikation eines Treffers behalten Vorrang. Nach einem Budgetstopp den letzten Stand erneut öffnen, die Fortsetzung prüfen und kontrollieren, dass keine ungeklärte Frage verschwindet und keine abgeschlossene Modellanfrage erneut abgerechnet wird.

In einer zweiten Arbeitskopie ein Modell mit fachlich geprüften und abgelehnten Beziehungen einlesen. Nach Kennung und nach Fachbegriff suchen. Die Live-Vorschau darf bei freien Plätzen akzeptierte Nachbarn eines direkten Treffers um einen Schritt ergänzen. Herkunft, Richtung und verfügbare Begründung prüfen. Nachbarn ohne eigenen Suchtreffer bleiben ohne numerische Bewertung. Eine rein indirekte Verbindung ist im Graphen gesondert zu prüfen. Den Versuch mit beschränkten Teilbäumen, einem ausdrücklichen Ausschluss und einem anderen Modellstand wiederholen. Gespeicherte Beziehungen und vorbereitete Kataloghypothesen getrennt von neu ermittelten Vorschlägen zählen.

### Gemeinsame Navigation von Wurzel und Kataloggruppe

Eine virtuelle Wurzel mit genau einer strukturellen Kataloggruppe im selben Taxonomiebereich mit einer Wurzel mit mehreren direkten Kindern vergleichen. Erfasst das eingefrorene Suchprofil die gemeinsame Navigation, zählt der gemeinsame Provider-Request als **ein tatsächlicher Modellaufruf**. Das Protokoll hält die Entscheidung über die Wurzel und die gegebenenfalls freigegebene Entscheidung über die Kataloggruppe als eigene logische Besuche fest. Eine abgelehnte oder offene Wurzel beendet diesen Zweig entsprechend ihrem Befund. Nur eine akzeptierte Entscheidung zum Abstieg gibt die Gruppenentscheidung frei. Die Gruppe bleibt ein Navigationsknoten. Für einen späteren konkreten Beziehungsvorschlag gilt weiterhin die eigene Verifikation.

Die Werte für Aufrufbudget und Gesamtbudget bei beiden Profilen gleich halten. Tatsächliche Provider-Aufrufe, logische Besuche, Korrekturanfragen, Wiederverwendung und offene Arbeit einzeln zählen. Unterbrechung und Wiederaufnahme nach dem gemeinsamen Aufruf prüfen. Die übernommene Gruppenentscheidung muss aus derselben archivierten Antwort stammen, am regulären Besuchspunkt erscheinen und ohne zusätzlichen Provider-Aufruf oder Budgetverbrauch nutzbar sein. Eine fehlende oder ungültige Gruppenentscheidung erhält bei verfügbarer Kapazität eine eigene Korrekturanfrage, die als tatsächlicher Aufruf zählt. Bei ausgeschöpftem Budget bleibt die Arbeit sichtbar. `ConditionalRootNavigationTest`, `RelationCallLedgerTest` und `RecoveryCheckpointPersistenceTest` sind ausführbare Protokollprüfungen. Die fachliche Auswertung vergleicht anschließend getrennt, welche gerichteten Pflichtpfade tatsächlich erreicht und bestätigt wurden.

Für Messreihen mit Fortsetzungen stammt der kumulierte Relationsverbrauch aus `relationSearchReport.budget.spentCalls`. Der Wert `relationSearchReport.totalCalls` gibt zusammen mit `budget.newCalls` den Verbrauch der aktuellen Ausführung an. Der Prüflauf erfasst beide Größen pro Snapshot.

### Vom Live-Vorschlag zur geprüften Begründung

1. Im Live-Diagramm einen Vorschlag auswählen und seine Suchherkunft lesen. In der Baumansicht dieselbe Kennung öffnen. Nach der Detailprüfung die gespeicherte Begründung, das Originalzitat und eine vorhandene Bedingung am selben Knoten vergleichen.
2. In den geprüften Entscheidungsbaum wechseln. Live aus- und wieder einschalten, bei unverändertem Wortlaut die Begründung erneut aufsuchen und die Zahl der Prüfaufträge kontrollieren. Die Umschaltung allein benötigt keinen weiteren Modellaufruf.
3. Bei geöffneter Begründung die Anforderung inhaltlich ändern. Der vorherige zitierte Befund darf keine Aussage über die neue Fassung erhalten. Die neue Prüfung abschließen und prüfen, dass eine verspätete Antwort zur alten Fassung den neuen Befund nicht überschreibt.
4. Den archivierten Vergabefall für BP und IP öffnen. In der Kandidatenprüfung 12 geprüfte von 32 aufgenommenen Kandidaten, vier Knoten mit insgesamt neun Beiträgen und zwei gerichtete Beziehungen vergleichen. Für „Mit Beitrag“ die vier Quellknoten mit ihren Vorfahren verfolgen. In Bildschirm, Druck und Entscheidungsbericht Originalzitat und Richtung für `BP-1964 PRODUCES IP-1158` und `BP-1101 CONSUMES IP-1158` prüfen. Die Kohorte beschreibt die erfasste Auswahl. Der Status des gesamten Laufs bleibt partiell.
5. Für eine numerische Gegenprobe einen positiven Dezimalwert, eine ausdrückliche Null, fehlende Familienbewertung bei bekannter Produkteignung und einen positiv bewerteten Elternknoten mit ausschließlich geprüften Nullkindern vergleichen. Dabei jeweils Darstellungswert, Filter und fachlichen Status prüfen.

[Originalaufnahme des Vergabefalls](procurement-workflow-2026-12-07/operational-review/portfolio/native-capture.tar.xz)

### Anforderungsspezifische Übergaben prüfen

Für einen Paarvergleich dieselbe unveränderte Anforderung, denselben Katalog, dieselben Modell- und Budgeteinstellungen sowie getrennte frische Arbeitsbereiche verwenden. Der Antwortgeber erhält pro Aufruf ausschließlich den tatsächlich gesendeten Prompt einschließlich seines Antwortschemas. Ein über mehrere Anfragen behaltenes Gesprächsgedächtnis kann Übergaben scheinbar verbinden, die Taxonomy dem Modell nie mitgeteilt hat. Solche Versuche gesondert als Diagnose protokollieren.

1. Im Quellenaufruf den angebotenen Katalog und die tatsächlich übermittelten früheren Zustände festhalten. Bei kleinem Eingabebudget kann die Anwendung weniger Gegenstellen anbieten oder zur gewöhnlichen Quellenprüfung zurückkehren. Ein begrenztes Angebot bleibt als Suchvorschlag erkennbar.
2. Einen vorgeschlagenen Funktionsschritt von der Quellstelle über den Navigationsaufruf bis zur unabhängigen Verifikation verfolgen. Eine zulässige strukturelle Beziehung kann trotz positiver Relationsbewertung einen offenen Übergabeschritt hinterlassen.
3. Am gespeicherten Snapshot ausgehend vom Original prüfen, ob Rolle, konkretes Objekt, Zustandswechsel und gerichtete Übergabe zusammenpassen. Eine vollständige Kette im Entwurf verlangt dieselbe Gegenstelle und denselben Übergabezustand an jeder Verbindung. Bedingungen, Alternativen, Ausnahmen und Anforderungen außerhalb der Kette separat prüfen. Ein angezeigter Modellbefund ersetzt das unabhängige Fachurteil nicht.
4. Je Fall den Zeitpunkt der ersten fachlich belegten Kernkette oder »nicht erreicht«, Anzahl der abgeschlossenen Aufrufe und Größe der Eingaben ausweisen. Wenn der Provider keine Token meldet, die tatsächlichen HTTP-Bytes separat angeben. Queue, Modelltransport und gesamte Nutzerwartezeit getrennt erfassen. Beim erneuten Start gesicherte historische Ergebnisse und Budgets nachprüfen.

Als Gegenproben dienen verwechselte Objektidentitäten, eine Rechercheberechtigung ohne Paketabruf, ein unterbrochener Worker-Ergebnisweg und widersprechende oder noch offene Bedingungen. Einen zuvor zurückgehaltenen dritten Fall mit eigenem Prüfmaßstab einbeziehen.

### Pflichten, Fehlerpfade und Nutzen bei 16, 32 und 64 Relationsaufrufen

Ein weiterer unabhängiger Fall begleitet die Kalibrierung eines Messgeräts von der Geräteverwaltung über das Prüflabor bis zur Freigabe oder Reparatur. Für die Analyse nur den [Originaltext KAL-001](cross-sector-acceptance/inputs/KAL-001.txt) verwenden. Die [sechs Einzelkriterien und beiden Pflichtpfade](reference-path-oracles/KAL-001.json) dienen der separaten Ergebnisprüfung. Das [Prüfprotokoll zur Kalibrierung](cross-sector-acceptance/kalibrierung.md) verknüpft die nativen Ergebnisse und Einzelurteile.

Für zwei Modellstärken denselben gebauten Anwendungsstand, Ursprungswortlaut, Katalog und dieselben Budgets verwenden. Jeder Arm erhält eine eigene lokale Installation oder ein separates Projekt und eigene Ergebnisverzeichnisse. Beim Assistant Completion Relay die tatsächlich eingesetzten Antwortgeber und deren Modellkonfiguration protokollieren. Ein zweiter Anzeigename für denselben Antwortgeber genügt für einen Modellvergleich nicht.

Der Maven-Test durchläuft die normale Portfolio-API einer bereits gestarteten lokalen Testinstallation. Vor dem Start den Relay gemäß Abschnitt 1 anschließen und dessen einzelne Originalanfragen beantworten. Die Anwendung mit `taxonomy.analysis.relations.hierarchical.max-calls=16`, `taxonomy.analysis.relations.hierarchical.max-total-calls=64` und `taxonomy.analysis.relations.hierarchical.auto-continue=false` starten. Das Prüforacle bleibt beim separaten Prüfer. Die Eingabedatei enthält ausschließlich den ursprünglichen Anforderungstext. Das Ausgabeverzeichnis muss neu sein. Für jeden Fall und Antwortgeber separat ausführen. Beispiel ab Repositorywurzel:

```bash
./mvnw -pl taxonomy-app -am test -Pvllm-architecture \
  -Dtest=NativeReferencePortfolioSessionTest -Dtaxonomy.reference.capture=true \
  -Dmaven.build.cache.enabled=false \
  -Dtaxonomy.reference.port=18681 -Dtaxonomy.reference.model=assistant-duty-review \
  -Dtaxonomy.reference.case=RET-001 \
  "-Dtaxonomy.reference.source=$PWD/docs/testing/cross-sector-acceptance/inputs/RET-001.txt" \
  -Dtaxonomy.reference.output=/absolute/private/ret-run
```

Im Beispiel Port, Modellkennung und Ausgabepfad an die Testinstallation anpassen. Das Passwort des lokalen Testkontos wird aus `TAXONOMY_REFERENCE_PASSWORD` gelesen. Bei Bedarf mit `taxonomy.reference.user` einen anderen Benutzernamen wählen. Nach jedem begrenzten Durchlauf stehen der native Snapshot, der Auftragsstatus und die monotone Zeit seit Beginn der jeweiligen Anforderungsversion unter `V1/<Versuch>/` bzw. `V2/<Versuch>/`. Der Test setzt ausschließlich nativ fortsetzbare Ergebnisse mit geprüfter Versionsbindung fort. Bei 16 Aufrufen je Abschnitt entstehen bis zu vier Stände (16, 32, 48, 64). Ein früherer Abschluss oder eine gesperrte Fortsetzung bleibt im Protokoll. Die Entscheidungsberichte in HTML, JSON und Word sowie die Anfragen für Architektur-PDF und -DOCX beziehen sich auf den **zuletzt erreichten Snapshot je Version**. Die Dateien und etwaige Fehlerantworten liegen in `V1/exports/` bzw. `V2/exports/`. Darstellung, weitere Zielformate und die tatsächlichen Ansichten gemäß Abschnitt 5 zusätzlich prüfen.

Für die gezielte Kandidatenprüfung mit den Katalogbereichen BP, IP und UA und bis zu 48 Architekturkandidaten zusätzlich `-Dtaxonomy.reference.candidateReview=true` setzen. Das ist ein eigener Suchumfang. Für den Vergleich mit dem regulären Analysepfad Modell, Original und Budget beibehalten und beide Ergebnisse getrennt ausweisen. Mit `-Dtaxonomy.reference.maxSlices=N` die gewünschte Obergrenze je Version setzen. Ein Abschnitt kann schon vor dem Aufruflimit enden, wenn die für diesen Abschnitt zugelassenen Katalogquellen geprüft sind. Für die Auswertung eines längeren Laufs die tatsächlich verbrauchten Aufrufe und den letzten Fortsetzungsentscheid lesen. `-Dtaxonomy.reference.singleVersion=true` beschränkt den Lauf auf V1. Zusammen mit `-Dtaxonomy.reference.maxSlices=2` lassen sich somit die Erstanalyse und höchstens eine verfügbare Fortsetzung auf V1 prüfen. Ohne ausdrücklich gewählte Abschnittszahl erfasst der Einversionslauf einen Stand, der Zweiversionslauf bis zu vier je Version. Aus einem Einversionslauf ergibt sich keine Aussage zur Übernahme oder zu V2/S2.

Für einen Vergleich der vorbereiteten C3-Teilarchitekturen in beiden Läufen
Original, Katalogwurzeln, Anbieter, Abschnittszahl und übrige Einstellungen
gleich halten. `-Dtaxonomy.reference.architectureFragments=true` aktiviert
die Vorschläge im nativen Portfolioauftrag. Ohne diese Option bleiben sie aus.
Der Erfassungsordner enthält die genaue Auftragsanfrage. Mit
`-Dtaxonomy.reference.exchangeBundles=true` speichert der Test für eine
vorhandene Architektur zusätzlich die ArchiMate- und Visio-Workbench-ZIPs
und prüft Snapshot-ID sowie SHA-256 der empfangenen Bytes. Die Prüfung im
Empfängerwerkzeug wird für das konkrete Dateipaar getrennt protokolliert.

Für die [Quellenbausteine Archivübernahme und Vergabe](fragment-reuse/source-pilots/README.md) können die Katalogbereiche über `-Dtaxonomy.reference.roots=CR,BR` bzw. `-Dtaxonomy.reference.roots=BP,IP` gewählt werden. Für beide Vergleichsarme dieselben Bereiche angeben. Die gespeicherte Auftragsanfrage enthält die tatsächlich übergebene Auswahl.

Nach V1 startet die Synthese. Der Operator prüft `synthesis.json` und `proposal-to-review.json`, einschließlich etwaiger Fehler und offener Fragen. Er legt atomar eine `reviewed.json` ab, die `proposalId`, numerische `revision` und `rationale` enthält. Das optionale Feld `text` legt eine bewusst editierte Fassung fest. Nach Erzeugung der Vorschau `preview.json` prüfen. Zur ausdrücklichen Übernahme `confirmation.json` mit deren exaktem `hash`, `confirmed: true` und der bewussten Entscheidung `acknowledgeWarnings` schreiben. Die tatsächlichen Zeitaufwände der redaktionellen Bearbeitung separat stoppen. Der Test sichert die Übernahmequittung und wiederholt die Analyse auf der neuen Version. Für Varianten mit einzeln beantworteten Rückfragen die Schritte D–F des Drehbuchs ausführen.

Lehnt die Anwendung die reine Budgetfortsetzung wegen einer ungeklärten Bewertung ab, den Entscheid mit dem ursprünglichen Snapshot aufbewahren. Für einen zusätzlichen Vergleich dieselbe eingefrorene Distribution mit einer neuen Datenbank und `--taxonomy.analysis.relations.hierarchical.max-calls=32` beziehungsweise `64` starten. Gesamtlimit 64 und alle übrigen Suchparameter beibehalten. Mit `-Dtaxonomy.reference.singleVersion=true -Dtaxonomy.reference.maxSlices=1` genau den ersten gespeicherten Stand des feststehenden Wortlauts erfassen. Jede unabhängige, einzeln konfigurierte Analyse erhält einen eigenen Ordner. Ihr Zeitursprung ist die neue Zulassung. Tatsächlich erreichte Aufrufzahlen stammen aus dem gespeicherten Suchbericht. Bei Wiederverwendung früher erzeugter Antworten desselben Antwortgebers müssen sämtliche Bytes des HTTP-Request-Bodys identisch sein und Ursprung, Hash und Auslieferung nachgewiesen werden. Neue Requests gehen an den ursprünglichen Antwortgeber. Diese ergänzenden Messungen haben eine andere Wartezeit als frische interaktive oder fortgesetzte Sitzungen.

Auch ein gespeicherter Teilstand ohne Architekturelemente oder Beziehungen ist ein Messergebnis. Der Aufnahmetest sichert die drei Entscheidungsberichte und ruft beide Architekturexporte auf. Ist die gespeicherte Sicht leer, müssen der PDF- und der Word-Endpunkt jeweils HTTP 409 mit `SNAPSHOT_ARCHITECTURE_EMPTY` für dieselbe Projekt-, Anforderungs- und Snapshotkennung liefern. Die unveränderten Fehlerantworten stehen unter `exports/architecture-pdf-unavailable.json` und `exports/architecture-docx-unavailable.json`. Bei einer gefüllten Sicht müssen beide Dateien erfolgreich ausgeliefert werden.

Für die unabhängige Auswertung vor der Generierung eine Oracle-Datei mit `criteria` festlegen. Jedes Kriterium besitzt eine eindeutige `id`, den Typ `kind` (`DUTY` oder `PATH`) und eine fachliche Beschreibung. Für jeden gespeicherten Stand kann der separate Prüfer eine `independent-review.json` neben `snapshot.json` ablegen. Sie enthält `reviewer`, `snapshotId`, SHA-256 der tatsächlichen Dateien als `snapshotSha256` und `oracleSha256`, `usableDraft` und `usabilityRationale`. Unter `criteria` erhält jede vorab festgelegte ID einen Befund mit `verdict` (`SUPPORTED`, `PARTIAL`, `MISSING`, `CONTRADICTED` oder `UNASSESSED`), `rationale` und `pointers` als JSON-Pointer auf die inspizierten nativen Daten. Auch ein fehlender Übergang braucht Angaben zum tatsächlich geprüften Bereich. Die optionalen Felder `humanCorrectionSeconds`, `assistantCorrectionSeconds` und `unsupportedAdditions` erfassen nur tatsächlich erhobene Werte.

Bei RET-001, PRUEF-001 und KAL-001 bindet `sourceSha256` die Kriterien an den ursprünglichen Wortlaut. Für einen geänderten V2-Text vor dessen Analyse eine eigene Prüfreferenz auf dem neuen Wortlaut festlegen. `expectedSourceDecision` enthält das wörtliche Zitat und seine UTF-16-Positionen (Ende exklusiv). Das Feld `expectedSourceDecisionRecorded` zeigt je Snapshot, ob die Anwendung diese offene Entscheidung mit genau dieser Textspanne gespeichert hat. Die gerichteten Pflichtpfade beurteilt der Fachprüfer anhand ihrer tatsächlichen Übergaben.

```bash
./mvnw -pl taxonomy-app -am test -Dtest=ReferenceBudgetCampaignTest \
  -Dsurefire.failIfNoSpecifiedTests=false -Dmaven.build.cache.enabled=false \
  -Dtaxonomy.reference.series=/absolute/private/ret-run/V1 \
  "-Dtaxonomy.reference.oracle=$PWD/docs/testing/reference-path-oracles/RET-001.json" \
  -Dtaxonomy.reference.output=/absolute/private/ret-v1-review.json
```

Die Auswertung prüft Snapshot, Wortlaut, Version, Job, Modell, Prompt und Katalog innerhalb der Messreihe. Sie weist erreichte Budgets, offene Pflichtkriterien, den ersten beobachteten fachlich belegten Pflichtpfad und den ersten als brauchbar bewerteten Entwurf aus. Diese Zeitpunkte gelten für die Prüfstände. Für eine feinere Aussage zum ersten wirksamen Aufruf müssen zusätzlich die zugehörigen Übertragungsbelege und Zwischenstände vorliegen. Ein fehlendes Urteil bleibt `null`. Die Journalzähler stehen zusammen mit der tatsächlich verbrauchten Relationsquote im Ergebnis. Für den Abgleich mit den tatsächlichen HTTP-Anfragen optional `-Dtaxonomy.reference.spool=/absoluter/pfad/spool -Dtaxonomy.reference.source=/absoluter/pfad/anforderung.txt` setzen. SHA-256 der unveränderten Anfragen und ausgelieferten Antworten, Modell und exakte im Prompt enthaltene Quelle binden die Belege. Pro Messfenster werden abgeschlossene und ausgelieferte Anfragen sowie die Vereinigung der zeitlich beschnittenen Warteintervalle ausgewiesen. Andere überlappende Belege zählen getrennt. Gleichzeitig ausgeführte Aufträge mit identischem Wortlaut und Modell benötigen getrennte Relay-Verzeichnisse. Für einen noch laufenden Relay erst nach Abschluss aller offenen Anfragen auswerten.

#### Zeit und Modellaufwand bis zum fachlichen Hauptablauf

Die ausführbaren Pfad-Oracles für [Webauftrag](reference-path-oracles/WQW-001.json), [E-Akte](reference-path-oracles/EA-001.json) und [Wiederherstellung](reference-path-oracles/DR-001.json) können direkt als `taxonomy.reference.oracle` übergeben werden. Ihr enger Umfang erlaubt zusätzlich eine getrennte Bewertung des vollständigen fachlichen Kriterienblatts.

Der [unabhängige Vergleich für öffentliche Referenzmodelle](public-models/README.md) ergänzt den bislang unbenutzten Beschaffungsfolgefall FIBF-001. Er bewertet die Pflichtübergaben, den Ausnahmeweg und unbelegte zusätzliche Pflichten einer gespeicherten Architektur. Ein Vergleichslauf akzeptiert nur getrennte Snapshots zur selben Eingabe, Modellwahl, fachlichen Reichweite und Aufrufgrenze.

Vor der ersten Generierung einen Hauptablauf und einen Fehler- oder Wiederholungsablauf je Fall als eigenständige `PATH`-Kriterien im privaten Oracle beschreiben. Das optionale Feld `benchmarkPaths` verweist auf beide IDs, zum Beispiel `{"main":"WQW-RESULT","exception":"WQW-RESTART"}`. Für den Webauftrag verfolgt der Hauptablauf dieselbe Auftragskennung von der dauerhaften Annahme über den Worker bis zur autorisierten Ergebnisausgabe. Für die Gegenprobe wird der Worker nach der Annahme unterbrochen und die bereits angenommene Arbeit wieder zugestellt. Die Prüfung verfolgt Ergebniswirkung und Eigentümerzugriff. Für die E-Akte sind bestätigte Übernahme desselben Pakets und ausbleibende Quittung zwei getrennte Prüfpfade. Für einen Reparaturfall können Freigabe und sichtbarer Sperrstatus am selben Gerät die beiden Prüfpfade bilden. IDs und Belege gehören ausschließlich zum Prüfer.

Der Prüfer bewertet jeden vollständigen Ablauf am selben gespeicherten Stand einschließlich Objektidentität, Bedingungen und gerichteter Zwischenübergaben. Je Stand führt `functionalReview.benchmarkPathVerdicts` beide Urteile. `firstObservedBenchmarkPaths.main` und `.exception` enthalten beim ersten unabhängigen Urteil `SUPPORTED` die Snapshot-ID, die kumulierte Zeit seit Zulassung und den kumulierten Relationsverbrauch. Ein unerreichter Ablauf bleibt `null`. Bei einem alten Oracle ohne ausgewählte Pfade ist das Ergebnisobjekt leer. Urteile aus getrennten Snapshots dürfen keine einzelne Kette bilden. Die Zeit gilt bis zur Beobachtung des gespeicherten Stands.

Für den Vergleich frischer Modellaufrufe ein eigenes Relay-Verzeichnis je Fall, Modell und Lauf verwenden, alle Anfragen bis zum Abschluss beobachten und nach Möglichkeit ausschließlich frisch beantworten. Der Antwortgeber setzt `freshForRequestId` für die tatsächlich zu dieser Anfrage erzeugte Antwort. Bei `-Dtaxonomy.reference.spool` und `-Dtaxonomy.reference.source` prüft die Auswertung Antwortdatei, Quittung, Hash und Anfrage-ID. Sie weist die Zahl belegter frischer Lieferungen separat aus. `freshModelCalls` am fachlichen Meilenstein bleibt bei fehlender Herkunft, nicht zugestellter Antwort, uneindeutigen fremden oder über die Beobachtungsgrenze laufenden Anfragen sowie ohne verwertbare Quittungen unbekannt. Ältere Quittungen zählen weiterhin zum Transportaufwand. Ein schneller Lauf mit leerem Graphen hat keinen erreichten Hauptablauf.

Bei einer Variantenprüfung dieselben Originale und denselben Katalog, Antwortgeber, Suchrahmen und dieselbe Parallelität verwenden. Je Fall und Variante mehrere unabhängige Aufträge in wechselnder Reihenfolge starten. Auch Teil- und Leerstände mit ihrem Stoppgrund ausweisen. Die Entscheidung berücksichtigt Zeit, frische Aufrufe, belegte Haupt- und Fehlerpfade, unbelegte Ergänzungen und Korrekturaufwand je Fall. Wiederholte Messungen desselben gespeicherten Stands und Transportzeiten des interaktiven Relay gesondert kennzeichnen.

## 3. Fachliche Bewertung und Gleichwertigkeit

Für jedes `oracle`-Kriterium genau einen Status vergeben: `ERFÜLLT`, `TEILWEISE`, `NICHT_ERFÜLLT`, `NICHT_PRÜFBAR`. Modell- oder Exportvalidität ist eine separate Bewertung. Ein Katalogscore ist weder Erfüllungsgrad noch Wahrscheinlichkeit einer richtigen Architektur.

- Eine Funktion kann durch mehrere Elemente erfüllt werden; ein Element kann mehrere Funktionen tragen. Die Zuordnung muss mit Verhalten, Daten und Schnittstellen belegt sein.
- Ein fachlicher Pfad darf Zwischenstationen enthalten. Er muss die geforderte Richtung und Wirkung erhalten; bloße Erreichbarkeit über unbestimmte Assoziationen genügt nicht.
- Die Richtung eines fachlichen Nutzungsaufrufs ist nicht automatisch die Richtung einer ArchiMate-Beziehung: `Serving` verläuft vom Anbieter zum Nutzer.
- Alle obligatorischen Pfade einzeln bewerten. Viele passende Knoten dürfen einen fehlenden Restore-, Rückgriffs- oder Ergebnisweg nicht ausgleichen.
- Optionale Ergänzungen sind zulässig, wenn sie als solche erkennbar sind. Unbelegte Produktbindungen, rechtliche Garantien und erfundene Leistungswerte sind Befunde.
- Bedingungen und Alternativen wortgetreu erhalten. Fehlender Nachweis, ausdrücklich null bewerteter Beitrag und nicht bewerteter Beitrag bleiben unterscheidbar.
- Ein Architekturentwurf kann einen Wiederherstellungs- oder Skalierungsnachweis vorsehen; die tatsächlich erreichten Betriebswerte benötigen gesonderte Laufzeitprüfungen.

Eine Gleichwertigkeitsaussage benennt den Fall, die erfüllten Kriterien, offene Entscheidungen und Grenzen. Layout-, Namens- und Knotenzahlgleichheit werden nicht verlangt. Stichworttreffer dienen ausschließlich zum Auffinden möglicher Evidenz.

## 4. Zeitmessung und UI-Matrix

### Messgrenzen

| Messgröße | Start | Ende |
| --- | --- | --- |
| Anforderungserfassung | Beginn der Erfassung des ursprünglichen, unveränderten Falltexts | Bestätigte Speicherung der zugehörigen V1 mit Text-Hash |
| Erstanalyse / Neuanalyse | Benutzeraktion, die den Analyse-Request auslöst | Beobachteter Terminalzustand und zugehörige bedienbare Ergebnisanzeige |
| Wiederaufnahme / Wiederholung | Eigene ausdrücklich ausgelöste Aktion | Beobachteter Terminalzustand und zugehöriges Ergebnis oder letzte Beobachtung eines offenen Versuchs |
| Erste nutzbare Information | Dieselbe Startaktion | Erstes fachlich interpretierbares Ergebnis; Ladeindikator zählt nicht |
| Präzisierung | Absenden der Klärungsaktion | Nutzbarer Vorschlag mit Fragen, Bedingungen und Herkunft |
| Übernahme | Bestätigung des geprüften Vorschlags | Gespeicherte V2 und sichtbare Versionsbestätigung |
| Ansichtswechsel | Auslösender Klick/Tastendruck | Erwarteter DOM-/Layoutzustand und zwei Animationsframes |
| Exporterzeugung | Absenden des Exportauftrags | Bereitstehende vollständige Antwort/Datei |
| Download / Fremdrendering | Beginn der Übertragung / Rendererstart | Vollständige Bytes / fertig erzeugte Ansichten |

Serverabschluss und UI-Abschluss zusätzlich getrennt erfassen, soweit beobachtbar. Menschliche Lese-/Antwortzeit zwischen Stufen separat ausweisen; sie ist keine Analysezeit. Ein abgebrochener oder begrenzter Lauf ist eine zensierte Beobachtung, keine erfolgreiche Dauer. Für jeden Messwert Anzahl und Rohsamples ausweisen; aus einem Lauf keine p95 ableiten.

Die durchgehende Wandzeit mit dem ursprünglichen Erfassungsbeginn der tatsächlich ausgewerteten Anforderung beginnen. Den ersten Start, Unterbrechung, Zeit ohne Worker, Wartezeit auf eine explizite Entscheidung und jede Wiederaufnahme oder neue Vollanalyse mit eigenen Zeitpunkten und Versuchsdaten erfassen. Eine Wiederaufnahme behält die Verbindung zu V1 und dem ursprünglichen Vorgang. Beginnt eine Wiederholung mit einer neuen Identität, bleiben deren Messung und der bisherige Kampagnenverlauf getrennt nachvollziehbar. Bei drei geplanten und keinem vollständig durchlaufenen Fall stehen `0/3`, die letzte nachgewiesene Stufe und die offenen Prüfungen im Laufbericht.

Eine passive Statusaufzeichnung darf ausschließlich lesen. Pollintervall und Zeitpunkt der ersten Terminalbeobachtung gehören ins Protokoll; eine Beobachtung ist kein millisekundengenauer Serverabschluss. Die erste tatsächlich bedienbare Ergebnisansicht wird vor den nachfolgenden Filter-, Export- und Mobilprüfungen erfasst. Wiederholte Inspektionen überschreiben diesen ersten Zeitstempel nicht. Ist der Browser erst nach dem Serverabschluss geöffnet worden, bleibt diese Beobachtungsverzögerung sichtbar.

Für eine Stufe `[s,e]` gilt:

```text
wall = e - s
relayWait = Dauer(Vereinigung aller Relay-Warteintervalle geschnitten mit [s,e])
wallMinusRelay = wall - relayWait
```

Ein Relay-Intervall beginnt mit der registrierten Anfrage und endet mit angenommener Antwort, Fehler oder Abbruch. Offene Intervalle werden am Stufenende abgeschnitten und als unvollständig markiert. Überlappende Intervalle zuerst sortieren und zusammenführen; ihre Einzeldauern dürfen nicht zur Gesamtwartezeit addiert werden. Dieselbe Regel gilt für überlappende Stufen oder weitere Wartekategorien. `wallMinusRelay` enthält weiterhin Netzwerk-, Server-, Browser- und andere Wartezeit und ist weder CPU-Zeit noch Inferenzzeit. Einzelrequest-Latenzen dürfen daneben als eigene Verteilung berichtet werden.

### Quellenmodi der Architektur

Die drei Werte sind in `index.html` am Selektor `architectureSource` deklariert. Die Matrix behauptet keine Unterstützung jeder Darstellung für jede Quelle.

| Quelle | Erforderliche Prüfung | Schutz vor Verwechslung |
| --- | --- | --- |
| `analysis` – aktuelle Analyse | Ohne Lauf, laufend, teilweise, vollständig, fehlerhaft und nach Texteingabe prüfen | Änderung der Anforderung entzieht veralteten Ergebnissen ihre aktuelle Autorität |
| `snapshot` – gespeicherte Analyse | S1/S2 gezielt laden, Direktlink, Reload und Zurücknavigation prüfen | Ausgewählte unveränderliche Version, Herkunft und Berechtigungen stimmen überein |
| `working` – Arbeitsarchitektur | Arbeitsstand öffnen, Vorschlag prüfen/übernehmen, erneut laden | Entwurf/Revision/Checkpoint von Analyse-Snapshot und veröffentlichtem Stand unterscheiden |

In jedem Modus wechseln, zurückkehren und Auswahl/Fokus kontrollieren. Fehlender Snapshot, gelöschte Quelle und entzogenes Zugriffsrecht dürfen weder alte Daten noch alte Exportlinks als gültig anzeigen. Bei nicht angebotener Kombination Ursache und `NICHT_ANWENDBAR` dokumentieren.

### Acht Visualisierungsflächen

Die sechs Katalogdarstellungen und die zwei Architektur-/Graphflächen sind getrennte UI-Flächen. Katalogdarstellungen sind nicht automatisch Projektionen eines gespeicherten Architektur-Snapshots.

| Nr. | Darstellung / Einstieg | Konkrete Prüfung |
| --- | --- | --- |
| 1 | Liste (`viewList`) | Hierarchie, Expand/Collapse, Namen, Beschreibungen und unbekannte gegenüber null bewerteten Beiträgen |
| 2 | Tabs (`viewTabs`) | Taxonomiewechsel, Auswahl und Ergebnisbindung bleiben erhalten |
| 3 | Sunburst (`viewSunburst`) | Zoom, Relevanzfilter, Tooltip/Tastaturzugang, lesbare Detailalternative |
| 4 | Baum (`viewTree`) | Wurzelauswahl, Kontextvorfahren, lange Labels und Fokuserhalt |
| 5 | Entscheidung (`viewDecision`) | Erkennbare Bewertung/Entscheidungsgrundlage, Bedingungen und Begründung |
| 6 | Zusammenfassung (`viewSummary`) | Nur verfügbare Analyse darstellen; Vollständigkeit und offene Arbeit erklären |
| 7 | Architekturdiagramm / Impact Map | Quelle, gerichtete Beziehungen, Filter/Fokus/Schichten und Detailnachweise; aktuelle, gespeicherte und Arbeitsansicht getrennt prüfen |
| 8 | Graph Explorer | Ursprung, Suchrichtung/Hops, Graph-/Tabellenwechsel, Rücksprung und nachvollziehbarer leerer Befund |

Zusätzlich die im Build angebotenen Perspektiven (z. B. Übersicht, offene Bewertungen, bedingte Beziehungen, Versionsvergleich) inventarisieren. Ein Perspektivwechsel darf keine neue Modellbewertung auslösen, sofern die UI ihn als reine Darstellung anbietet. Modell, zugelassene Projektion und aktuell sichtbarer Ausschnitt getrennt zählen.

### Zustände, Fehler und Barrierefreiheit

- Für alle anwendbaren Flächen leer, dünn besetzt, dicht, lange deutsche Texte und fehlende Evidenz prüfen. Jede Leermeldung nennt einen passenden nächsten Schritt.
- Analyse, Präzisierung und Download abbrechen. Späte Antworten dürfen nach Abbruch oder Quellenwechsel keinen anderen Zustand überschreiben; Doppelklick darf keine unbemerkte Doppelaktion auslösen.
- HTTP 400/401/403/404/409/422/429/5xx und Verbindungsabbruch dort prüfen, wo der Endpunkt sie unterstützt. Reale Fehler und kontrollierte Transportfehler im Bericht unterscheiden. Keine Erfolgsmeldung bei fehlerhafter Antwort.
- Bei 390 × 844 sowie mindestens 1280 × 900 CSS-Pixeln prüfen; 200-/400-Prozent-Zoom gesondert erfassen. Inhalte und Aktionen bleiben erreichbar, Überlagerungen und horizontales Seitenoverflow sind Befunde.
- Kurze Statuswörter in der Projektübersicht bleiben als ganze Wörter lesbar. Auf schmalen Geräten darf die Tabelle innerhalb ihres eigenen Containers scrollen; die gesamte Seite darf dadurch nicht breiter werden.
- Tatsächliche Servermeldungen laufender Vorgänge in Deutsch und Englisch prüfen, einschließlich neuer Hinweise zur Wiederherstellung. Bekannte Routinehinweise werden verständlich übersetzt; unbekannte Diagnosen und Fehlercodes bleiben unverändert. Eine Übersetzung darf weder den Serverstatus noch die Freigabe einer Wiederaufnahme verändern.
- Eine automatische Aktualisierung nach Jobabschluss betrifft nur das im Dokument tatsächlich ausgewählte Projekt. Veraltete gespeicherte Projektpräferenzen sowie ein anderes geöffnetes Projekt dürfen keine Aktualisierung auslösen.
- Parallele Analysejobs müssen bereits in der Übersicht anhand von Anforderung, fachlicher Versionsnummer oder Batchgröße unterscheidbar sein. Der Projektbezug bleibt sichtbar. Laufende Jobs zeigen einen unbestimmten Fortschritt. Bei vollständiger Eintragsliste gibt die Übersicht an, für wie viele Anforderungen ein Analyseergebnis vorliegt. Für beendete Jobs setzt eine Prozentangabe eine bekannte, positive Gesamtzahl von Anforderungen und eine vollständige Eintragsliste voraus. Technische Kennungen und das KI-Ziel bleiben in den Details verfügbar.
- Tastaturreihenfolge, sichtbaren Fokus, zugängliche Namen, Auswahlzustände, Statusansagen, Dialogfokus/Rückgabe und Touchbedienung prüfen. Farbe allein darf Zustand oder Richtung nicht erklären.
- Screenshot, tatsächlichen Viewport, Quelle, Filter, Selektionszustand und Zeitstempel zusammen sichern. Ein Screenshot ersetzt keine Funktions- oder vollständige WCAG-Prüfung.

### Messbare Ergonomie der tatsächlichen Bedienfolge

Die folgenden Proben ergänzen die Matrix; sie gelten für die tatsächlich angebotenen Bedienelemente
und die gespeicherten Ergebnisse der Referenzfälle. Die Normbezüge und Aussagegrenzen stehen in Abschnitt 6.

| Probe | Beobachtbares Bestehenskriterium |
| --- | --- |
| Tastatur vom Erfassen bis zum Export | Die Schritte A bis H einschließlich Klärung und Übernahme ohne Zeigegerät bedienen. Keine Tastaturfalle; sinnvolle Reihenfolge und zugängliche Namen. Diagrammaktionen besitzen bedienbare gleichwertige Alternativen (WCAG 2.1.1, 2.1.2, 4.1.2). |
| Fokus und Dialoge | Fokus bleibt sichtbar und wird durch eigene überlagernde Inhalte nicht vollständig verdeckt. Nach Dialogschluss zum auslösenden Element oder einem nachvollziehbaren Folgeelement zurückkehren; Statusaktualisierungen stehlen keinen Fokus (2.4.3, 2.4.7, 2.4.11). |
| Status mit Assistenztechnik | Mit benanntem Browser und Screenreader Start, Teilstopp, Wiederaufnahme und Abschluss prüfen. Wesentliche Statuswechsel werden ohne Fokuswechsel mitgeteilt; unveränderte Pollantworten erzeugen keine wiederholten Ansagen (4.1.3). Unbestimmter ARIA-Fortschritt besitzt kein `aria-valuenow`. |
| Kontrast | Normalen Text mit mindestens 4,5:1, großen Text mit mindestens 3:1 prüfen. Für erforderliche grafische Informationen und erkennbare Bedienelemente mindestens 3:1 zu angrenzenden Farben; einschlägige Ausnahmen dokumentieren (1.4.3, 1.4.11). |
| Reflow und Textgröße | Zusätzlich 320 CSS-Pixel Breite sowie 200 Prozent Textvergrößerung prüfen; bei 400 Prozent Browserzoom den tatsächlichen CSS-Viewport erfassen. Kein Inhalts- oder Funktionsverlust. Erforderlich zweidimensionale Diagramme/Tabellen dürfen lokal scrollen; erläuternder Text und Seitenbedienung fließen um (1.4.4, 1.4.10). |
| Ziele für Zeigerbedienung | Bedienelemente mit mindestens 24 × 24 CSS-Pixeln prüfen oder eine zutreffende Ausnahme dokumentieren. Bei der Abstandsausnahme dürfen die mittig angesetzten Kreise mit 24 CSS-Pixeln Durchmesser weder andere Ziele noch entsprechende Kreise anderer zu kleiner Ziele schneiden. Hineinzoomen ersetzt diese Prüfung nicht (2.5.8). |
| Beziehungsbedeutung | Zu einer sichtbaren Beziehung Quelle, Typ, Ziel, verständliche Richtung, Bedingungen und Evidenz erreichen. Legende und Detailansicht erklären die Bedeutung ohne alleinige Farbcodierung; eine Exportumkehr oder Approximation bleibt nachvollziehbar. |
| Dichte Diagramme | Zum echten dichten Snapshot eine per Tastatur erreichbare Text-/Tabellenalternative prüfen. Sie enthält dieselben Endpunkte, Typen und Bedingungen wie der erklärte Ausschnitt. Bei lesbarer Vergrößerung oder im Detail bleiben lange Beschriftungen vollständig zugänglich. |

Für große Texte gilt die WCAG-Definition, insbesondere mindestens 18 pt oder 14 pt fett bei vergleichbarer Schrift.
Die Fokusanforderung 2.4.11 auf Stufe AA verbietet vollständiges Verdecken; vollständige Sichtbarkeit gehört zur stärkeren Stufe AAA.
Die im Drehbuch verwendeten Kollisionsabstände sind produktbezogene Kriterien, keine universellen DIN-Vorgaben.

Live-Evidenz zu jeder Probe wird im fallbezogenen Laufbericht nach Abschnitt 7 unter `UI` und `Ergonomie` abgelegt:
Bedienfolge, Quelle/Version, Browser/Assistenztechnik, Messwerte, tatsächliche Beobachtung und verknüpfter Screenshot oder Mitschnitt.
Eine Rollenprüfung im DOM oder eine automatisierte Prüfung ersetzt den benannten Screenreader-Lauf nicht.

### Wiederaufnahme vor dem ersten Snapshot

Ein unterbrochener Portfolio-Worker kann bereits gültige Modellantworten gespeichert haben, obwohl noch kein Architektur-Snapshot existiert. Dieser Fall erhält eine eigene Probe; eine neue Vollanalyse oder `retry-failed` belegt keine Wiederverwendung.

1. Den gewöhnlichen Worker nach mindestens zwei akzeptierten Antworten und während einer weiteren Modellanfrage unterbrechen. Job, Eintrag, Versuch, Workspace, Anforderungsversion und Text-Hash sichern. Dazu Journal-ID, Revision, akzeptierte Prompt-Hashes, Katalogfingerprint, Anbieter, konkretes Providerartefakt und Modellkonfiguration aufzeichnen. Gespeicherte Antworten und Fristen als unveränderte Prüfbasis verwenden.
2. Die serverseitige Ausführungsberechtigung prüfen. Eine neue lokale Ausführung erhält ihre verlängerbare Berechtigung nach dem Commit der Zulassung. Sie gilt auch während der Wartezeit auf den Worker und bei einem langsamen Provider. Ein Herzschlag verlängert nur das kurze lokale Gültigkeitsfenster innerhalb der festen Obergrenze. Er erhöht die fachliche Journalrevision nicht. Zwei parallele lokale Versuche prüfen, während die Verlängerung eines Versuchs auf eine Sperre wartet. Der andere Versuch muss seine Berechtigung weiter verlängern können. Ein bestehender Datensatz ohne lokales Gültigkeitsfenster folgt seiner historischen festen Frist. Verteilter Betrieb folgt der eigenen Bindung an Vorgang und Zustellung. Solange die einschlägige Berechtigung gültig ist, verweigert `GET .../analysis-jobs/{job}/items/{item}/recovery` die Übernahme.
3. Nach dem Ausfall eines lokalen Workers die reguläre kurze Frist ohne weiteren Herzschlag abwarten. Danach den Wiederherstellungsbereich ausdrücklich öffnen und den gespeicherten Stand prüfen. Der reine Statusabruf bleibt ohne Modellanfrage und ohne neuen Portfolio-Versuch. Eine verspätete Antwort des früheren Workers darf weder einen Checkpoint schreiben noch den Portfolio-Eintrag abschließen oder als fehlgeschlagen markieren. `AnalysisContinuationClaimLifetimeTest` und `ProjectAnalysisJournalRecoveryTest` prüfen diese Übergänge und Berechtigungsgrenzen mit ausführbaren Fällen.
4. Für Modellfragen mit unbekanntem Ausgang getrennt `RETRY` und `SKIP` durchspielen. Ohne explizite Auswahl bleibt die Mutation gesperrt. Eine Wiederholung darf zusätzliche Kosten verursachen; Überspringen muss die Lücke im Ergebnis erhalten.
5. `POST .../recover` bindet die ausdrückliche Entscheidung an denselben gespeicherten Auftrag, die inspizierte Journalrevision und die ursprüngliche Anforderungsversion. Die Wiederaufnahme benutzt das gebundene Providerartefakt mit der gespeicherten Modellkonfiguration und Katalogbasis. Geänderte Version, abweichendes Artefakt oder fehlende Quellautorität getrennt auf Ablehnung prüfen. Bei erfolgreicher Zulassung verwendet der Worker die akzeptierten Antworten, führt nur genehmigte offene Arbeit aus und speichert den Snapshot zum ursprünglichen Portfolio-Auftrag. Eine gegebenenfalls gewählte neue Vollanalyse erhält ihren eigenen Vorgang.
6. Die Antwort auf einen angenommenen POST im Testtransport verlieren lassen. Danach ausschließlich den bekannten Vorgang lesen. Keine automatische Wiederholung des Befehls; Fortschritt und gegebenenfalls erforderlicher expliziter Abschluss des Copilot-Vorgangs müssen sichtbar werden.
7. Erneuten Absturz nach angenommener Übergabe, fremde Anforderung/Version/Workspace, überholte Journalversion, Modell-/Providerwechsel, parallelen Abbruch und entzogene Berechtigungen prüfen. Veraltete Browserantworten dürfen keinen anderen Vorgang umschreiben oder dessen Aktionen freigeben.
8. Die ursprüngliche Wandzeit einschließlich Unterbrechung weiterführen. Aktive Bearbeitungszeit, Ausfall-/Wartezeit und Modell-Relay-Zeit zusätzlich getrennt ausweisen. Ein portables Backup darf keine automatische kostenpflichtige Wiederaufnahme auslösen; nach einer Wiederherstellung ist eine neue explizite Entscheidung erforderlich.

### Berichte mit tatsächlichen dichten Ergebnissen

Mindestens einen echten gespeicherten Entwurf als Regression verwenden. Beziehungen über ihre vollständigen Schlüssel nachzählen; übereinander liegende oder weggelassene Etiketten sind auch dann Fehler, wenn die XML-Struktur alle Beziehungen enthält. Zweck, Quelle, Vollständigkeit, wichtigste Ergebnisse und offene Arbeit müssen vor umfangreichen Verzeichnissen auffindbar sein. Unbekannte Relevanz ist als nicht bewertet darzustellen; ein gespeicherter Wert von null Prozent bleibt davon unterscheidbar. Ein Layoutproblem eines benannten Importprogramms darf nicht ohne Prüfung des ursprünglichen Artefakts dem Exporter zugerechnet werden.

Kollisionen je Ausgabeformat prüfen: Eine erfolgreiche native Archi-Ansicht belegt nicht die SVG-, PNG- oder Visio-Darstellung. Beschriftungen dürfen auch von später gezeichneten fremden Kanten nicht durchkreuzt werden. Bei Verbindungen innerhalb derselben Spalte zusätzlich eine unbeteiligte Karte zwischen Quelle und Ziel platzieren und den tatsächlichen Weg im Export und im Verbraucher nachverfolgen. Bei vertikal überlappenden SVG-Beschriftungen den seitlichen Abstand der Textbegrenzungen messen (mindestens vier SVG-Einheiten). Auf jeder Visio-Beziehungsdetailseite alle Paare von Verbinder-Textfeldern auf Überdeckung prüfen, einschließlich der an Umleitungen und am Seitenrand platzierten Beschriftungen. Dunkle Zusammenfassungskarten brauchen lesbare Links und sichtbaren Tastaturfokus; lange deutsche Überschriften müssen bei 390 Pixeln vollständig umbrechen, ohne die Seite zu verbreitern.

### Große Anforderungsüberarbeitungen und Statuswechsel

Eine Überarbeitung mit großem eingefrorenem Katalog und mehreren unabhängig gescopten Fragen ergänzen. Ein kleiner Ausgangstext allein ist kein kleiner Verarbeitungskontext: Snapshot, Beziehungsbelege, Frageherkunft und frühere Ergebnisse gehören zur tatsächlich zu prüfenden Eingabe.

| Probe | Erwartetes Verhalten / Nachweis |
| --- | --- |
| Die Quelle überträgt der Architektur die Wahl von Funktion, Abhängigkeiten, Mechanismus oder Nachweis | Den Auftrag erhalten. Eine ausstehende Entwurfsentscheidung bleibt Architekturarbeit. Fragen nach fachlichen Berechtigungen, erwarteter Last oder verbindlichen externen Schnittstellen bleiben offen, soweit die Quelle sie nicht klärt. |
| Ein Snapshot enthält offene Fragen zur Architektur und an den Anforderungsautor | `questionOwner` in Wurzelbewertung, Passage, Beitrags- und Beziehungsprüfung prüfen. `ARCHITECTURE` bleibt mit Beleg und Wortlaut in der Evidenz. `REQUIREMENT_AUTHOR` erscheint bei fachlich offener Entscheidung in der Klärung und der dafür vorgesehenen Mail-Ausgabe. `ENDPOINT_REFINEMENT` bleibt in der Katalogdiagnose. Bei älteren offenen Fragen ohne Eigentümer bleiben unbekannte Zuständigkeit und bisherige Eignung für den Fragebogen erhalten. Für einen reinen Architekturbefund bleibt die Aktion zum Öffnen des Autorenfragebogens ausgeblendet. Im gemischten Fall müssen echte Autorenfragen erreichbar bleiben. `SnapshotClarificationsTest` und `MailAnalysisProcessorTest` prüfen diese Auswahl. |
| Zwei Fragen zur selben Quellaussage erhalten denselben Prüfhinweis | Beide Befunde anhand der jeweiligen Frage- oder Datensatz-ID getrennt im gespeicherten Ergebnis wiederfinden. |
| Einzel- und Mehrfachauswahl mit `OTHER`, anschließend Wechsel der Auswahl | Explizite Optionsbedeutungen haben Vorrang vor der Beschriftung. Nur bei ausgewählter `OTHER`-Option das Erläuterungsfeld anzeigen und verlangen. Abwählen, die Vorschlagsansicht aktualisieren und erneut auswählen. Der Entwurfstext bleibt erhalten. Solange die Option inaktiv ist, fehlt `otherText` im gesendeten Request. Bei Text-, Zahlen- und Ja/Nein-Fragen erscheint kein Zusatzfeld. |
| Alle Abschnitte referenzieren dieselbe vollständige Originalaussage | Der Originaltext bleibt erhalten. Seine gemeinsame ID macht fachfremde Fragen nicht automatisch zu lokalen Fragen jedes Abschnitts. Explizite Section-Zuordnung, exakter lokaler Scope, Aliase, Statement-Abhängigkeiten, globale Fragen, Voraussetzungen und Anwendbarkeitsbedingungen bleiben erhalten. |
| Ein einzelner Abschnitt muss nach dem Gesamtvergleich überarbeitet werden | Tatsächliche Promptzeichen, UTF-8-Bytes und Tokenbudget einschließlich Schema/Reserve prüfen. Aus dem lokalen Prompt ausgelassene Fragen und Belege bleiben unverändert im Gesamtdokument. Relevante unteilbare Evidenz darf nicht still gekürzt werden. |
| Fehler erst nach mehreren gespeicherten Teilantworten | Der Run steht auf `FAILED`; Partials bleiben als Partials lesbar. Keine erfolgreiche Proposalrevision oder Anforderungsübernahme vortäuschen. Einen neuen Lauf erst nach Lesen der vorhandenen Runliste auslösen und seine Build-/Providerbindung gesondert aufzeichnen. |
| Unveränderter laufender Vorschlag | Statusabfrage und vollständiges Detail getrennt messen. Wiederholtes Polling überträgt nur Metadaten und Runzustände; unveränderte Archive werden nicht alle 1,5 Sekunden erneut geladen. Entwurf und ungespeicherte Eingaben bleiben erhalten. |
| Vollständigen großen Vorschlag einmal öffnen | Dieselbe Baseline innerhalb eines GET nur einmal vollständig decodieren. Die Antwort behält alle Belege; Autorisierung, Quellversion, Hash und Modellwertprüfung gegen den historischen Originaltext bleiben wirksam. Weniger Decodes bedeuten nicht automatisch weniger Antwortbytes. |
| Großen Vorschlag speichern und eine historische Revision lesen | Pro Aufruf dieselbe bereits autorisierte Baseline einmal decodieren und für Inhaltsprüfung, Änderungsfolgen und vollständige Antwort wiederverwenden. Zeilensperre, If-Match, unveränderte frühere Revisionen, Fragen/Antworten, Validierung und Variantenherkunft nachweisen. Bei verlorener Speicherantwort zuerst die aktuelle Revision und ihren exakten Text lesen; keine blinde Wiederholung. |
| Text-/Versionsansicht öffnen, Überarbeitung liegt unterhalb des sichtbaren Bereichs | Den vollständigen Überarbeitungsvorschlag erst beim Erreichen des Bereichs oder bei einer ausdrücklichen Ladeaktion abrufen. Ein Proposal-Direktlink und „Snapshot klären“ müssen weiterhin unmittelbar zum richtigen gespeicherten Vorschlag führen. Gleichzeitige Auslöser dürfen keine doppelte Initialisierung erzeugen; Ladefehler bleiben sichtbar. |
| Abschluss zwischen zwei Datenbank-Leseoperationen | Auch bei alter Summary-Revision und bereits neuer `resultRevision` muss die Oberfläche die abgeschlossene Revision laden, bevor sie das Polling beendet. |
| Runzustand ändert sich ohne neue Proposalrevision | Ein HTTP-Validator, der nur die Proposalrevision abbildet, darf die neue Statusantwort nicht fälschlich als unverändert behandeln. |
| Herzschlag, Providerfreigabe und Checkpoint | Große Archive nicht unnötig als vollständige Entities/Objektgraphen laden. Scope-, Quell-, Hash-, Revisions-, Dispatch-, Owner-/Epoch- und echte Zeilensperrprüfungen müssen dieselben unzulässigen Zugriffe zurückweisen. Beschädigte übersprungene JSON-Strings ebenfalls zurückweisen. |

Bei regulären Budgetzyklen Callbudget, Gesamtbudget und automatische Fortsetzung getrennt festhalten. Ein Stop mit `CALL_BUDGET`, `TOTAL_CALL_BUDGET`, `SOURCE_LIMIT` oder `WORK_LIMIT` kann einen lesbaren, ausdrücklich unvollständigen Zwischenentwurf mit regulärem Fortsetzungsweg liefern. Die tatsächliche kooperative Analysis-Zeitgrenze ist `taxonomy.analysis.runtime.maximum-duration-seconds`; die ähnlich benannte Copilot-Wartefrist beendet den Analyseworker nicht. Bestehende Claims behalten ihre eingefrorenen Grenzen.

Bei Browserstillstand zunächst den ursprünglichen Fehler und den letzten erreichten Prüfschritt sichern. Eine nachfolgende optionale Telemetrieabfrage darf diesen Befund nicht durch ihren eigenen Timeout ersetzen. Java-Heap, Browserprozessspeicher, Major Page Faults, Kernel-/Benutzer-CPU und tatsächliche Speicher-I/O getrennt erfassen. Ein `SIGKILL` allein belegt weder Java-Heapmangel noch einen bestimmten externen Grenzwert. Änderungen der Testumgebung mit eigenen Zeitpunkten und identischen Programmdateien dokumentieren; sie sind keine Produktkorrektur und kein bestandener Oberflächentest.

## 5. Unveränderlicher Stand und Exportprüfung

Die Prüfeinheit umfasst Projekt, Anforderung, Anforderungsversion, Analyse/Operation, Snapshot, Repository, Workspace, Branch/Commit, Katalogfingerprint und Exportprofil, soweit das erklärte Produktprofil diese Felder liefert. Fehlende historische Felder ausdrücklich als fehlend erfassen; keine aktuellen Werte nachtragen.

1. S1 und S2 einschließlich semantischem Graph-Hash festhalten. Änderungen an Arbeitsarchitektur, Bezeichnungen, Filtern oder aktueller Anforderung dürfen S1 nicht nachträglich verändern.
2. Vor jedem Export Quelle und Umfang notieren: vollständiger Snapshot, Auswahl oder sichtbare Ansicht. Teilmengen brauchen eine erkennbare Auswahlregel; unterschiedliche Umfänge sind keine identischen Graphen.
3. Download wirklich ausführen; URL, Status, MIME-Typ, Größe, Dateiname, SHA-256, Manifest, Profil und Source-ID prüfen. HTML-Fehlerseite mit erfolgreichem Dateinamen ist kein Export.
4. Unterstützte Formate inventarisieren: SVG/PNG/PDF, Visio, ArchiMate, Mermaid/Structurizr, DOT/Mermaid-Baum, CSV/JSON, Berichte MD/HTML/DOCX sowie angebotene Snapshot-/Sparx-Pakete. Fehlende Plugins als Einschränkung erfassen.
5. Datenformate parsen; IDs, Endpunkte, Richtung, Bedingungen, Evidenz und ausdrücklich erklärte Verluste mit genau demselben gespeicherten Stand vergleichen. Layout-Hash und semantischen Hash nicht gleichsetzen.
6. ArchiMate-Manifest gegen XML und das tatsächlich deklarierte Mappingprofil prüfen. `USES`/`DEPENDS_ON` zu Serving sowie `PART_OF` zu Composition benötigen die erklärte Richtungsumkehr; Access behält aktive Struktur/Verhalten als Quelle und passives Objekt als Ziel, Lesen/Schreiben als Qualifikation. Ab Profil v4 wird ein intern passiv formuliertes `Capability REALIZES TechnologyService` als native `TechnologyService → Capability`-Realization exportiert. Die ursprünglichen kanonischen Endpunkte bleiben in der Herkunft erhalten. Ungültige native Typkombinationen werden weiterhin ausdrücklich als gerichtete Association approximiert. Historische v2/v3-Dateien anhand ihrer eigenen Profilregeln prüfen, nicht umdeuten.
7. DOCX/PDF/Visio/SVG in einem benannten verfügbaren Verbraucher rendern und visuell prüfen: lesbare Texte, Seitenumbrüche, Legende, Pfeile, abgeschnittene Inhalte und leere Seiten. Nicht gestartete Zielprogramme bleiben ungeprüft.
8. Rundlauf nur in getrennten Teststand importieren und Profilverluste bewerten. Eigener Parserfolg beweist keine unabhängige Toolkompatibilität; Teilprofile sind kein verlustfreies Backup.

Einen realen `PARTIAL`-/`TIME_LIMIT`-Stand zusätzlich exportieren. Die Auswahl vor dem Download nennt Quelle,
Version/Snapshot und Umfang. Im lesbaren Exportüberblick bleiben Teilstatus, Stoppgrund und vorhandene offene Arbeit sichtbar;
eine erfolgreich erzeugte Datei darf keine fachliche Vollständigkeit suggerieren.
Bei Datenformaten diese Angaben im erklärten Metadaten- oder Manifestprofil prüfen; nicht unterstützte Angaben als Verlust benennen.
Die Kennzeichnung am gerenderten Artefakt prüfen, nicht nur am Downloadbutton. Quelle, Hash, Verbraucher und Befund
werden im selben fallbezogenen Laufbericht unter `Export` festgehalten. Dadurch wird kein historischer Export nachträglich geändert.

### Katalogbeschreibungen und Tabellenköpfe

Für eine wiederholbare Satzprüfung die unveränderten Beschreibungen von `CR-1000`, `IP-1000` und `UA-1000`
aus dem jeweils angegebenen Katalogstand verwenden. Diese Texte enthalten Absätze, einfache und verschachtelte
Aufzählungen sowie Auszeichnungen. Den Bericht mit führendem Entscheidungspfad, Einzelentscheidungen,
direkten Kindknoten und Rangliste in Deutsch und Englisch erzeugen; identische Eingabedaten vor und nach
einer Exportkorrektur verwenden. Alle drei Tabellentypen müssen tatsächliche Einträge enthalten.

1. HTML und DOCX tatsächlich erzeugen. Das DOCX in einem benannten verfügbaren Verbraucher als PDF rendern;
   Quellstand, Eingabeprüfsummen, Verbraucher, Dateiprüfsummen und Seitenzahl protokollieren.
2. Absatzgrenzen, Listenebenen und Hervorhebungen an den ausgegebenen Katalogbeschreibungen visuell prüfen.
   Wiki-Steuerzeichen dürfen nicht als rohe Aufzählungs- oder Auszeichnungsreste erscheinen. Wörtliche
   Apostrophe, Rechenausdrücke und sonstige fachliche Zeichen bleiben erhalten.
3. Die Tabellenüberschriften für lokalen Anteil beziehungsweise Produkteignung und Kurzbegründung im
   führenden Pfad, in den Kapiteltabellen und in der Rangliste auf lesbare Wortumbrüche prüfen. Einzelne
   abgetrennte Endbuchstaben, Überdeckung und abgeschnittene Wörter gelten auch dann als Mangel, wenn
   alle Textfelder innerhalb der Seitengrenzen liegen. Dieselben Kriterien zusätzlich am vollständigen
   CI-Bericht prüfen. Knotenname und Relevanzwert des Zusammenfassungsbanners müssen gemeinsam auf
   derselben Seite stehen; die zugehörige Überschrift bleibt beim Banner.
   Gleichzeitig die langen Namen in den Tabellenzellen prüfen, insbesondere `CR-1023` mit
   „Dienste zur Unternehmensressourcenplanung“ im deutschen Bericht. Eine breitere Überschrift darf
   keinen vorher vollständig lesbaren Knotennamen in einzelne Endbuchstaben zerlegen. Die dafür
   verwendeten echten Katalogeinträge vor und nach der Änderung beibehalten.
4. Die gespeicherte Anforderung, Originalbegründungen und Quellenzitate vor und nach der Korrektur vergleichen.
   Eine Änderung der Katalogdarstellung darf deren Wortlaut und Bindung nicht verändern. Auch einen Text mit
   wörtlichen Apostrophen und Sternchen als Gegenprobe verwenden.
5. Ein- bis zweizeilige Metadatenzeilen einschließlich vollständiger SHA-256-Werte am Seitenende prüfen.
   Feldname und ganzer Wert müssen auf derselben Seite stehen; ein alleinstehender Hashrest ohne
   Bezeichnung auf der Folgeseite gilt als Satzmangel. Für die Umbruch-Gegenprobe denselben vollständigen
   Datenwert vor und nach der Korrektur verwenden.

Ein vorgegebener Mock-Bericht eignet sich für diese Satzprüfung. Seine Anbieterkennung bleibt sichtbar;
er belegt keine fachliche Qualität einer neu erzeugten Architektur und ersetzt keinen Modell-Referenzlauf.

### Gespeicherte Kandidaten ohne numerische Bewertung

Den Export auch von einem tatsächlich abgeschlossenen Kandidatenlauf ohne Knotenscores anfordern.
Den eingefrorenen Graphen, die unveränderte Anforderung, ihre SHA-256-Prüfsumme und die Quellenbindung am
Bericht prüfen. Jede angebotene Downloadaktion einzeln ausführen und ihren HTTP-Status festhalten.
Die Eingabedaten einer aktuellen Analyse und eines historischen Snapshots ohne gespeichertes Passagenregister
getrennt prüfen. Bei fehlender Bindung muss eine verständliche Fehlermeldung die fachliche Lücke benennen.
Bei fehlenden Messwerten bleiben die konkreten Elemente und Beziehungen unbewertet.
Eine prozentuale Abdeckungskennzahl nennt ausdrücklich, welche und wie viele Knoten tatsächlich bewertet wurden.

Den Detailbereich einer gespeicherten vorgeschlagenen Beziehung auch mobil bis zum Beleg scrollen.
Für eingehende und ausgehende Bewertungen die gezeigten Endpunkte, beide Beiträge und die Bedingungen vergleichen.
Ein identisches Originalzitat für beide Endpunkte kann einmal mit gemeinsamer Zuordnung erscheinen.
Getrennte Zitate, Alternativen, Katalogbedingungen und die gespeicherte Originalbegründung bleiben auffindbar.
Einen Altbestand ohne strukturierten Beleg als Gegenprobe öffnen.

### Prüfnachweis je Ansicht und Ausgabedatei

Eine Zeile im Laufprotokoll benennt Build/Tree, Quelle und Zustand, Dateipfad oder Aktion, SHA-256 der gesicherten Datei,
Verbraucher und Version, tatsächlichen Viewport oder Seitenzahl, inspizierte Ausschnitte und den konkreten fachlichen
und visuellen Befund. Für eine Behauptung über „alle“ die angebotenen Komponenten und Dateiformate zu Beginn
inventarisieren und mit diesen Zeilen abgleichen. Automatischer Strukturtest, Aufruf im Zielprogramm und
menschliche Sichtprüfung erhalten getrennte Angaben. Bei einer Stichprobe die gesehenen Seiten nennen.

**Abnahme des Architektur-PDF als eigenständiger Bericht**

1. Das PDF über den regulären Download für den gewählten Modellstand erzeugen. Den vollständigen Wortlaut der Ausgangsanforderung mit der gespeicherten Version vergleichen. Auf Seite 1 müssen Leser den Zweck, den Analysezustand und die Quelle erkennen können.
2. Analysezeitpunkt, Exportzeitpunkt einschließlich Zeitzone, ausführendes Konto, Softwareversion und gegebenenfalls Modellkennung mit dem Laufprotokoll vergleichen. Bei historischen Daten beobachtete technische Konten und belegte fachliche Urheberschaft unterscheiden. Die ausgegebene PDF-Datei zusätzlich auf ihre Dokumenteigenschaften prüfen.
3. Jede Seite vollständig rendern. Seitenübersicht und Einzelseiten lesen, einschließlich Nachweisen, Fortsetzungen und letzter Seite. Auf Schriftgröße im vorgesehenen Papierformat, Zeilenlänge, Zwischenüberschriften, Abstände, Seitenwechsel, überdeckte Pfeile und verwaiste Einzelzeilen achten. Die Sichtprüfung gilt für die protokollierte Datei mit ihrer SHA-256-Prüfsumme.
4. Die gewählte Berichtssprache an Überschriften, Ebenen, Beziehungstypen, Status und Feldbezeichnungen prüfen. Originalquellen, wörtliche Zitate und benutzerverfasste Namen müssen erkennbar sein. Eine Begründung mit identischem Wortlaut unter mehreren Feldnamen, leere Datenfelder und abgeschnittene Pflichtangaben als Mangel protokollieren.
5. Eine fachlich entscheidende Pflicht aus der Anforderung bis zum gespeicherten Nachweis verfolgen. Festhalten, ob sie im Architekturentwurf belegt, nur vorgeschlagen oder offen ist. Der [Beschaffungsfall mit Beispiel-PDF und Prüfskript](fragment-reuse/source-pilots/export-formats/README.md) verwendet die dokumentierte Zuschlagsentscheidung als solche Pflicht.

- Beim gespeicherten FLOOD-Snapshot gehören Word-Architekturbericht und Entscheidungsberichte zum gespeicherten Graphen.
  Die aus Scores erzeugten Berichte in HTML, Markdown und JSON stammen im Szenario aus `POST /api/report/{format}`
  mit `minScore=50`. Für beide Quellen die tatsächlichen Element- und Beziehungszahlen festhalten. Im Szenariopaket
  enthält `quality.json` hierfür `reportSources`. Einen Seitentitel oder gleichen Anforderungstext allein nicht als
  Nachweis für gleiche Quellen werten.
- In der mobilen Architekturansicht zuerst den Titel und die Druckaktion bei 320 und 390 CSS-Pixeln prüfen. Nach
  „Einpassen“ einen dargestellten Knoten und eine Beziehung öffnen. Den lesbaren Detailausschnitt mitsamt Endpunkten,
  Richtung und verfügbarer Evidenz sichern. „Einpassen“ als eigenen Zustand protokollieren.
- Vor einem Hilfe-Screenshot den tatsächlichen geladenen Dokumenttitel und einen Inhaltsabsatz abwarten.
  Je Zustand eine Bildschirmansicht in der aufgezeichneten Viewportgröße sichern. Eine lange Gesamtseite kann
  zusätzlich abgelegt werden.
- In einem überprüften Textvorschlag zwei wortgleiche Modellergänzungen mit derselben Bedingung und derselben
  kanonischen Rückfrage einschließlich Alias durchspielen. Der Text nennt bei gemeinsamer Darstellung beide
  Architekturbezüge. Die Evidenz enthält weiterhin beide Aussagen. Als Gegenprobe zwei gleich formulierte Rückfragen
  mit verschiedenen fachlichen Identitäten verwenden.
- Bei einer Überschreitung der Word-Seitenobergrenze die eingebettete Vorlage, Schriften und denselben gespeicherten
  Ausgangsdatensatz für Vorher/Nachher verwenden. Inhaltsverzeichnis, Übergang in den Beleganhang, vollständige
  Zitate, Fundstellen und letzte Seite in beiden Dokumenten prüfen und Seitenzahlen für beide Renderings erfassen.

Details zum vorhandenen Austauschvertrag: [ArchiMate Exchange profile](../dev/ARCHIMATE_EXCHANGE_PROFILE.md) und [kontextbezogene Exporte](contextual-exports.md).

## 6. Standardprofile und Grenzen

[NAF 4.1 und weitere Architekturvorgaben prüfen](../../tools/architecture-guidance/README.md) · [SAR-Drehbuch für L4](search-and-rescue/README.md)

| Bezug | Gepinnte Prüfbasis | Grenze der Aussage |
| --- | --- | --- |
| ArchiMate | Sprachsemantik 3.2 / C226 (2022); Exportprofil v2/v3/v4 anhand des Manifests gesondert erfassen | Zulässige gerichtete Typkombinationen zusätzlich zum XML-Schema; keine Behauptung, 3.2 sei die neueste Ausgabe |
| Austausch | ArchiMate Model Exchange File Format C19C (2019), XML 3.1 | Namespace `.../3.0/` bedeutet nicht Sprachversion 3.0; Mapping-/Verlustbericht gehört zur Prüfung |
| Architekturbeschreibung | ISO/IEC/IEEE 42010:2022 | Stakeholder, Perspektiven, Concerns, Aspekte, Views/Viewpoints, Korrespondenzen und Entscheidungsbegründungen prüfen; kein technischer Eignungsnachweis |
| NATO | NAFv4.1, Dokumentversion 2026.03; eingesetztes NISP-Profil gesondert benennen | NAFv4-Anleitung von 2025 und aktuelle Frameworkfassung nicht stillschweigend gleichsetzen |
| Bundeswehr | ADMBw 2026.05, soweit genau dieses Profil geprüft wird | Stereotypen, Beziehungen, Tagged Values und Sichten prüfen; generisches XMI ist kein ADMBw-Nachweis |
| Aktenaufbewahrung | Bundesarchiv-Leitfaden Januar 2026; TR-ESOR-Hauptdokument laut Deckblatt 1.3 vom 21.10.2024 | Fachlicher Benchmark, keine Rechts- oder TR-ESOR-Zertifizierung; xdomea-Version projektspezifisch abstimmen |
| Interaktion | DIN EN ISO 9241-110:2020-10 / ISO 9241-110:2020, bestätigt 2025 | Allgemeine Interaktionsprinzipien; kein Nachweis fachlicher Richtigkeit einer KI-Analyse |
| Informationsdarstellung | DIN EN ISO 9241-112:2025-12 / ISO 9241-112:2025 | Erfasst auch gedruckte Dokumente und Exporte; ersetzt die Ausgabe 2017 |
| Visuelle Darstellung | ISO 9241-125:2017, bestätigt 2022 | Kontextbezogene Gestaltungshinweise; behandelt ausdrücklich keine spezifischen Details von Diagrammen, Graphen oder Informationsvisualisierung |
| Gebrauchstauglichkeit und Gestaltung | ISO 9241-11:2018 / ISO 9241-210:2019 | Nutzungsergebnis und menschzentrierte Gestaltung; automatischer Durchlauf allein belegt keine Zufriedenheit tatsächlicher Nutzer |
| Web-Barrierefreiheit | WCAG 2.2, W3C Recommendation 12.12.2024; WAI-ARIA 1.2, Recommendation 06.06.2023 | Benannte Kriterien der Stufen A/AA und Zustandssemantik prüfen; diese Stichproben sind keine vollständige Konformitätsbewertung |

Offizielle Grundlagen: [ISO 42010](https://www.iso.org/standard/74393.html), [öffentliche Normvorschau](https://webstore.ansi.org/preview-pages/iso/preview_iso%2Biec%2Bieee%2B42010-2022.pdf), [NAFv4.1](https://www.nato.int/content/dam/nato/webready/documents/publications-and-reports/NATO-Architecture-Framework-v4-1-en.pdf), [NAFv4-ArchiMate-Anleitung](https://www.nato.int/content/dam/nato/webready/documents/publications-and-reports/2504-NAFv4-ArchiMate.pdf), [NISP Baseline 16 vom 05.09.2024](https://nhqc3s.hq.nato.int/apps/nisp/NISP_Baseline_16_Catalogue_5SEP2024_enclosure_only.pdf), [Bundeswehr Methode Architektur](https://www.bundeswehr.de/de/organisation/ausruestung-baainbw/vergabe/methode-architektur).

Die Normvorschau ist keine vollständige Klauselprüfung. NISP Baseline 16 belegt eine konkrete Version, nicht automatisch die neueste. Die ADMBw-PDF-URL enthält `2024-06`, obwohl das gelesene Deckblatt `2026.05` nennt; bei TR-ESOR unterscheiden sich ebenfalls URL-Name und Deckblatt. Inhalt und Hash sind maßgeblich. Fallbezogene Quellen stehen vollständig in der JSON-Datei.

Offizielle Ergonomiequellen, geprüft am 02.12.2026:

- [DIN EN ISO 9241-110:2020-10](https://www.dinmedia.de/de/norm/din-en-iso-9241-110/320862700) und [ISO 9241-110:2020](https://www.iso.org/standard/75258.html).
- [DIN EN ISO 9241-112:2025-12](https://www.dinmedia.de/de/norm/din-en-iso-9241-112/393234553) und [ISO 9241-112:2025](https://www.iso.org/standard/87518.html).
- [ISO 9241-125:2017](https://www.iso.org/standard/64839.html), [ISO 9241-11:2018](https://www.iso.org/standard/63500.html) und [ISO 9241-210:2019](https://www.iso.org/standard/77520.html).
- [WCAG 2.2, gepinnte Empfehlung](https://www.w3.org/TR/2024/REC-WCAG22-20241212/) und [WAI-ARIA 1.2: progressbar](https://www.w3.org/TR/wai-aria-1.2/#progressbar).

Die öffentlichen ISO-/DIN-Kataloginformationen belegen Ausgabe und Anwendungsbereich, keine vollständige Klauselprüfung.
Die daraus abgeleiteten Produktproben sind keine DIN-/ISO-Zertifizierung. Eine Rechenzeitgrenze des Workers ist nicht
automatisch eine WCAG-Zeitbegrenzung für Nutzereingaben; weder eine allgemeine zulässige Wartezeit noch eine feste Pollrate wird hier aus einer Norm abgeleitet.

## 7. Vorlage für Laufbericht und Befunde

```text
Lauf-ID / Fall-ID / Datum / Prüfer:
Organisation / Prozess / beabsichtigter Einsatz / Zielrolle / zugelassene Daten:
Vorab vereinbarte Pflicht- und Fehlerpfade / Abbruchkriterien / Zielwerte / Zielprodukte:
Build-Commit / Tree / Änderungen / Katalogfingerprint:
Umgebung / Provider / echtes Modell oder Relay / Konfiguration:
V1-ID + Text-Hash / V2-ID + Text-Hash / Übernahmebeleg:
Operationen / S1 / S2 / Workspace / Branch / Commit:
Stufe: Start, Ende, wall_ms, relay_wait_union_ms, wall_minus_relay_ms
Ursprünglicher Erfassungsbeginn / Wartephasen / lückenlose Wandzeit:
Wiederaufnahme oder Wiederholung: Vorgang, Versuch, Zeitgrenzen, autorisierte Entscheidung:
Relationen: echte Aufrufe, logische Besuche, Korrekturen, Wiederverwendung, offenes Budget:
Rohintervalle / Clock-Basis / zensierte oder fehlende Messungen:
Oracle: Kriterium, Status, Element-/Pfad-Evidenz, Begründung:
UI: Quelle, Darstellung, Zustand, Viewport, Interaktion, Befund:
Ergonomie: Zustand/Stoppgrund/nächste Aktion, Tastaturfolge, Fokus, Screenreader/Browser:
Ergonomie-Messwerte: Kontraste, CSS-Viewport, Textgröße/Zoom, Zielgrößen/Ausnahmen, Evidenzlinks:
Export: Format, Quelle/Umfang, Hash, Manifest, Parser/Renderer, Verluste:
Mailauftrag, sofern eingesetzt: extrahierter Text-Hash, Umfang, Status, Empfängerprüfung, Anhang-Hashes:
Übergabe: Empfängerrolle, Programm/Version, Öffnen bzw. Bearbeiten/Rückexport, Befund:
Entscheidung: Pilotumfang oder Produktivverwendung, zuständige Personen, Datum, Evidenz, offene Punkte und Wiedervorlage:
Offene Fragen / nicht ausgeführte Prüfungen / Zugriffsgrenzen:

Befund-ID / Priorität / betroffene Fall- und Kriteriums-IDs:
Vorbedingung und minimale Reproduktionsschritte:
Erwartetes Verhalten / tatsächlich beobachtetes Verhalten:
Operation, Request, Screenshot oder Artefakt mit Zeit und Hash:
Ursache / Korrektur-Commit / betroffene Regression:
Wiederholung: Build, neue Operation, Ergebnis, verbleibende Grenze:
```

Abschluss erst nach expliziter Abdeckung aller ausgeführten Schritte. Nicht gestartete Fälle, Quellenmodi, Ansichten, Zielprogramme und Standardprüfungen einzeln benennen. Ergebnisse automatisierter Protokollprüfungen und tatsächlich abgeschlossene Referenzfälle mit eigenen Zählern ausweisen. Für Aussagen zur Architekturqualität ist die unabhängige Bewertung der gespeicherten Funktion, der gerichteten Pfade und der Bedingungen erforderlich. Leistungs- und Zertifizierungsaussagen brauchen ihre jeweils eigene Prüfbasis.


### Verlinkte Glossare fachlich und visuell prüfen

Beim kleinen Beschaffungsfall und einem größeren Modell dieselbe gespeicherte Architektur mit und ohne Katalogtexte exportieren. Anforderung, Umfang, Sprache und Modellrevision dokumentieren. Nur zum ausgewählten Katalogstand gehörende Beschreibungen, Aliasse und Quellen am Element erwarten. Eine mehrdeutige Abkürzung, zwei gleichlautende Textstellen, ein unverbundenes Element und eine fehlende Beschreibung in der Berichtssprache als Gegenproben verwenden.

Word, PDF und HTML vollständig öffnen. Jeweils von einer Textstelle zur Begriffserläuterung und von dort genau zum zugehörigen Absatz zurückspringen. Auch eine Diagrammkarte und zwei Beziehungen mit gemeinsamem Element kontrollieren. In einer langen Datei die Navigation nach einem Seitenumbruch wiederholen. Bei Word den gedruckten PDF-Export gesondert öffnen. In CSV und JSON die dokumentierten Kennungen auflösen. In Excel auch nach überlangen mehrzeiligen Einträgen das tatsächliche Ziel der Zellverknüpfung prüfen. In Visio, ArchiMate und den Modellübergaben die Originaltexte beim Lesen und erneuten Speichern vergleichen. Ein PNG in Druckgröße auf Lesbarkeit prüfen.

Für die Zeitmessung die reine Dokumenterzeugung einschließlich Satz, Verweisen und Schreiben der Dateien messen. Beide Varianten im selben Prozess vorwärmen, die Reihenfolge abwechseln und Messwerte einschließlich der paarweisen Unterschiede dokumentieren. Die Zahl der Elemente, Beziehungen, Glossareinträge und zusätzlichen Seiten festhalten. [Referenzpaket und Prüfprogramme](fragment-reuse/source-pilots/export-formats/README.md)
