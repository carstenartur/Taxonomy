# Raumvergabe – Angebot nach Stornierung

Am 5. Dezember 2026 leitete die Anwendung für RAUM-002 einen bedingt durchgängigen Entwurf vom Storno einer verbindlichen Raumreservierung bis zum Empfang des Angebots durch die erste vorgemerkte Person ab. Im gespeicherten Stand nach 24 Modellaufrufen ist der Ausgangszustand des ersten Schritts wortgleich mit dem Eingangszustand des zweiten Schritts. Beide Entscheidungen beziehen sich auf dieselbe Person, dasselbe Angebot und die eingetretene Stornierung.

## Vergleich bei gleichem Suchbudget

| Nativer Stand | Modellaufrufe insgesamt | Geprüfte Quellkandidaten | Katalogelemente im Architekturmodell | Verschiedene gerichtete Katalogbeziehungen | Befund für das Angebot |
| --- | ---: | ---: | ---: | ---: | --- |
| Vergleichsstand | 24 | 24 von 48 | 2 | 1 | Nur Raumplanung und Ressourcenzusage sichtbar. Der Übergang zur wartenden Person blieb offen. |
| Geänderter Stand, erste Analyse | 12 | 12 von 48 | 4 | 3 | Vorbereitung und Empfang liegen als einzelne Entwurfsschritte vor. Ihre Zustandsbeschreibungen sind noch verschieden. |
| Geänderter Stand, erste Fortsetzung | 24 | 24 von 48 | 4 | 3 | Die ergebnisgerichtete Suche verbindet Vorbereitung und Empfang über genau denselben Zustand. Die Bedingungsprüfung ergibt `BRANCH_CONSISTENT`. |

Die Fortsetzung ergänzt den Nachweis innerhalb der bereits gefundenen Architektur. Die Anwendung prüft das Erstellen und Verwenden des Angebots über `UA-1505 PRODUCES IP-1384` und `UA-1505 CONSUMES IP-1384`. Die dritte Katalogbeziehung, `UA-1168 SUPPORTS BP-1160`, verbindet die Raumplanung mit der Ressourcenzusage.

## Gespeicherter Ablauf

| Schritt | Operative Übergabe | Nachgewiesener Zustand im Entwurf |
| --- | --- | --- |
| Voraussetzung | Originaltext | „Wird eine verbindliche Reservierung storniert, erhält die erste vorgemerkte Person ein Angebot.“ |
| 1 | UA-1505 → IP-1384 | Das Angebot für den frei gewordenen Raum liegt für die erste vorgemerkte Person zur Zustellung bereit. Es bewirkt keine verbindliche Reservierung. |
| 2 | IP-1384 → UA-1505 | Die erste vorgemerkte Person hat das Angebot für den frei gewordenen Raum erhalten. Das Angebot allein hat keine verbindliche Reservierung für sie erzeugt. |

Die Zielperson braucht keinen Katalogknoten. In diesem Lauf beschreibt der Endschritt der Verteilfunktion den Empfang. Der Zustellweg bleibt eine offene Entwurfsentscheidung. Die fachliche Abnahme der Raumvergabe und Tests einer tatsächlichen Auslieferung stehen aus. Der Snapshot trägt insgesamt den Status `PARTIAL`. Die Pflichtenübersicht führt vier aus dem Quelltext gewonnene Einträge weiterhin als offen.

[Geöffneter Endschritt in der mobilen Oberfläche bei 390 CSS-Pixeln](raum-002-angebot-mobil.png)

## Eingabe, Ausführung und Dokumente

- Der unveränderte [Originaltext](inputs/RAUM-002.txt) hat den SHA-256-Wert `7914ba8364babfd9312eb16ffc8908b1fecb9349d6d0b818192f014ac245dab7`. Der Antwortgeber erhielt ausschließlich die einzelnen Anwendungsanfragen. Die [Fachkriterien](oracle.json) dienten der anschließenden Auswertung.
- Beide Stände liefen mit Java 25, nativer Projekt- und Snapshot-API, dem eingefrorenen Katalog, den Wurzeln BP, IP und UA, zwölf Modellaufrufen je Abschnitt und einem Gesamtbudget von 48. Der Vergleichslauf nutzte aufgezeichnete Antworten für inhaltlich identische Anfragen. Im geänderten Lauf beantwortete ein unabhängiger Assistent jede über den OpenAI-kompatiblen HTTP-Endpunkt übermittelte Anfrage neu. Anbieter-Mock und Replay der Anwendung waren ausgeschaltet. Die Laufzeiten der beiden Varianten sind wegen der verschiedenen Antwortverfahren nicht vergleichbar.
- Das Ergebnis liegt im Snapshot `2bba2e74-0cc4-4e97-8887-e7e0fbb6e047` auf dem Analyse-Dateibaum `23ce3580df688653fed00164dfe646b9999515b8`. Das gespeicherte Antwortdokument des Snapshot-Endpunkts hat den SHA-256-Wert `0a94bb199c0bd9657a1766460856fedc2b615700132f9c35294f0c003fe234e6`. Die IDs beziehen sich auf die isolierte Testinstanz.
- Auf demselben Snapshot enthielten die ersten Exporte die Bedingung und die Belegnummern. Nach der Berichtskorrektur auf Dateibaum `99f62ca7592c61f927f912d368f931d81167004a` enthalten alle sechs geprüften Dateien den exakten Eingang, den exakten Ausgang und die operative Richtung. Geprüft wurden Entscheidungsbericht in HTML und Word sowie Architekturbericht in Word, jeweils auf Deutsch und Englisch. Die wörtlichen Belege behalten die Sprache der aufgezeichneten Analyse.
- Im Browser wurden Oberfläche und HTML-Bericht auf Deutsch und Englisch bei 1440, 390 und 320 CSS-Pixeln geprüft. Alle zwölf Textprüfungen bestanden. Der Endschritt ist in den vier gerenderten Word-Dokumenten auf Seite 2 und in beiden Druckfassungen des HTML-Berichts auf Seite 5 sichtbar. Bei 320 Pixeln sind die Beschriftungen im eingepassten Gesamtgraphen klein. Die Detailansicht zeigt den Zustandswechsel lesbar.
