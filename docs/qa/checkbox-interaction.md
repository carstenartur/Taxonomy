# QA der Checkbox-Bedienung in Taxonomy

Am 9. Dezember 2026 wurde geprüft, ob ein zweiter Klick an derselben Stelle eine Option wieder ausschaltet, ob die Leertaste am fokussierten Steuerelement wirkt und ob Filter und Leseposition nach einer Aktualisierung erhalten bleiben. Ausgangspunkt war `main` bei `e8f1167`. Die Einheiten der Positionsmessungen sind CSS-Pixel.

| Arbeitsablauf | Reproduzierter Fehler | Abnahmekriterium |
|---|---|---|
| Live-Vorschau beim Schreiben | Auf dem Desktop bei 1366 × 768 sprang der Schalter von (821, 376) auf (33, 59). Bei 320 × 568 wanderte er bei Aktivierung über den oberen Bildschirmrand. | Derselbe Punkt schaltet ein und wieder aus. Fokus und geöffnete Analyseoptionen bleiben erhalten. Auf dem Desktop behalten auch Ansichtswahl und Beschreibungsfilter ihren Platz. |
| Asynchrone Vorschau und Taxonomieauswahl | Auf dem Smartphone versetzte eine ausstehende Antwort die Option „Architekturansicht“ um rund 50 Pixel. Beim Abwählen der letzten Taxonomie verschob der Validierungshinweis „Alle Taxonomien“ um 46 Pixel. | Während des Ladens, bei Erfolg, leerem Ergebnis und Fehler bleibt die aktive Option bedienbar. Die Meldung zur leeren Auswahl folgt den Bedienelementen. |
| Entscheidungskarte | Der Wechsel von 19 Treffern zu einem verschob die Checkbox „Nur Blätter“ im gescrollten Panel um bis zu 458 Pixel. Eine Aktualisierung derselben Analyse verwarf Blattfilter, Mindestwert und Fokus. | Beide Filterwerte und der Fokus überstehen eine Aktualisierung derselben Analyse. Eine neue Analyse beginnt mit den Standardwerten. |
| Beziehungsprüfung | Elf von zwölf ausgewählten Zeilen konnten als vollständige Auswahl erscheinen. Die Anzahl verschob die Sammelaktionen um 7,5 Pixel. In der Architekturlupe verschob die erste Auswahl die nachfolgenden Einstellungen um 48 Pixel. | Einzel-, Teil- und Gesamtauswahl werden korrekt angezeigt. Die Sammelaktionen behalten ihren Platz. Die native Checkbox in der Lupe bleibt beim Markieren im DOM. |
| Anzeige der Zuständigkeiten | Die Rückmeldung zum Architekturstand verlängerte den zugänglichen Checkboxnamen und versetzte die benachbarte Druckaktion im 640-Pixel-Test um rund 340 Pixel. | Die Rückmeldung hat eine eigene Statuszeile. Checkboxname, Fokus und Position der benachbarten Aktion bleiben stabil. |
| Datenbankassistent | Nach einem Verbindungstest sprang die TLS-Checkbox auf dem Desktop um 180 Pixel. Auf dem Smartphone versetzte das Umschalten „Verbindung testen“ um 198 Pixel. | Beide Richtungen mit und ohne vorheriges Testergebnis sind stabil. Zertifikatsfelder, TLS-Hinweis und Gültigkeit des Testergebnisses entsprechen dem neuen Zustand. |
| Dokumentimport | Absätze ließen sich nicht über ihren Text auswählen. Beim Methodenwechsel konnten alte Kandidaten bedienbar bleiben. Die Übergabe konnte die vorherige Datei als Quelle nennen. | Der Absatz ist das anklickbare Label. Nur die aktuelle Kandidatenliste ist aktiv. Text, Quelldatei und Seitenzahl werden gemeinsam übernommen. Der Fokus geht bei der ausdrücklichen Übernahme ins Textfeld. |
| Aufgabenanzeige beim Einstieg | Eine gesperrte Aktion konnte als laufende Analyse erscheinen. Ein Fehler zum Arbeitsbereich konnte zum Wiederholen eines noch nie gestarteten Copilot-Laufs auffordern. | Die Anzeige unterscheidet Startbereitschaft, Sperre, laufende Analyse und tatsächlich fehlgeschlagene Analyse anhand des Anwendungszustands. |

## Prüfung in der laufenden Anwendung

Ein lokal paketiertes Taxonomy 1.5.4-SNAPSHOT mit Java 25, den zum JAR gehörenden Fachmodulen, HSQLDB und lokalem Administratorkonto lieferte die Seiten, Katalogdaten und Vorschauantworten. Beim Referenztext [PROC-001](../testing/fragment-reuse/source-pilots/PROC-001.txt) zeigte die lokale Textsuche den Treffer IP-1747 „Bewertungsberichte“. Für diese Bedienprüfung war kein externer Modellaufruf erforderlich.

Die Chromium-Prüfung verwendete 1366 × 768, 1024 × 768, 768 × 1024, 640 × 360, 390 × 844 und 320 × 568. Sie maß Schalter und Scrollposition vor dem Klick, nach der Antwort und nach dem zweiten Klick und prüfte anschließend die Tastaturbedienung. Die zusätzliche WebKit-Prüfung verwendete Touch-Eingabe bei 390 × 844 und 768 × 1024 sowie Maus bei 1366 × 768. Die Mobilgrößen sind emuliert. Die Abbildungen zeigen den Desktop vor und nach dem Einschalten.

[Live-Vorschau ausgeschaltet](images/checkbox-interaction/aus.webp) · [Live-Vorschau eingeschaltet](images/checkbox-interaction/ein.webp)

## Regressionsprüfungen lokal ausführen

Nach dem Paketbau, `npm ci` und der Einrichtung des Projektbrowsers lassen sich die Prüfungen im Repository-Stamm über Maven ausführen. Für einen bereits installierten Chromium kann `CHROMIUM_EXECUTABLE` auf die ausführbare Datei zeigen.

```bash
./mvnw -B -pl taxonomy-tooling -am test -Dtest=JavascriptContractTest \
  -Dsurefire.failIfNoSpecifiedTests=false

./mvnw -B -pl taxonomy-tooling -am test -Dtest=JavascriptContractTest \
  -Dsurefire.failIfNoSpecifiedTests=false -Dtaxonomy.javascript.mode=browser \
  -Dtaxonomy.javascript.sources=.github/scripts/analysis-ux.browser.test.mjs,.github/scripts/architecture-source-lens.browser.test.mjs,.github/scripts/database-setup.browser.test.mjs
```

Die Browser-Regressionsfälle verwenden die produktiven Templates, Styles und Controller mit gezielt gesteuerten Antworten. Damit sind verzögerte Antworten, Fehler, eine teilweise ausgewählte Liste und ein vorhandenes Verbindungstestergebnis reproduzierbar. Die Ergebnisse gelten für die aufgeführten Arbeitsabläufe und Browserkonfigurationen.
