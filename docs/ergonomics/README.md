# Architektur während der Analyse prüfen

## Arbeitsablauf

Live-Vorschau aktivieren, die Anforderung eingeben, im Diagramm die Detailprüfung starten und **Analyse im Fokus** wählen. Links steht der Wortlaut beim Öffnen, rechts das interaktive Diagramm. Auf schmalen Geräten steht der Text darüber. Unten stehen die zuletzt gemeldeten Arbeitszahlen. Escape oder Zurück führt zum Editor. Das Schließen beendet keinen Auftrag.

Ein gestrichelter Rahmen bezeichnet die aktuelle Quelle, sofern sie im Diagramm vorkommt. Die Zahl der Suchaufträge bezeichnet Arbeit, nicht die Anzahl der dargestellten Beziehungen. Eine lokale Vorschau ist vorläufig. Der Server kann Zähler liefern, bevor sich das Modell ändert. Eine noch unbekannte Gesamtzahl bleibt ohne Prozentwert.

## Aufgabenbezogene Prüfung

| Aufgabe | Befund aus Code und vorhandener Evidenz | Abnahme |
|---|---|---|
| Anforderung schreiben | Live-Vorschau wechselt abhängig von der Breite den Container. Die [bisherige Messung](../testing/evidence/live-requirement-workspace/measurements.json) erfasst eine lokale Suche. | Fokus, Cursor und manueller Zoom bleiben bei Aktualisierungen stabil. |
| Analyse beobachten | Statusbereich und Diagramm haben unterschiedliche Orte. | Text, Zähler und Diagramm gleichzeitig im sichtbaren Bereich halten. Zwei reale Modelländerungen und eine Wartephase dokumentieren. |
| Begründung prüfen | Baum, Diagramm und Belege verwenden unterschiedliche Darstellungen. | Von einer Textstelle zur gerichteten Beziehung und zurück gelangen. Fehlende Evidenz benennen. |
| Architektur übernehmen | Der [Editor](../en/ARCHITECTURE_EDITOR.md#architecture-change-set) trennt Vorschau und Bestätigung. | Vor der Übernahme Anforderung, Zielbranch und betroffene Bausteine prüfen. Bei veraltetem Stand erneut prüfen. |
| Migration planen | Der Variantenvergleich ist zustandslos. | Vorschläge und übernommene Änderungen unterscheiden. Kein implizites Speichern. |

Die letzten drei Zeilen sind Prüfkriterien für die weitere Überarbeitung. Die Tabelle ist eine Quellcodeprüfung, kein Nutzertest.

## Reproduzierbare Abnahme

1. Im Repository mit den Browser-Testabhängigkeiten und Bootstrap-WebJar den Test ausführen:
   `CHROMIUM_EXECUTABLE=/usr/bin/chromium node --test --test-name-pattern="live review keeps" .github/scripts/analysis-ux.browser.test.mjs`.
2. Im [Referenzdrehbuch](../testing/reference-architecture-playbook.md) Arbeitszeiterfassung und openDesk mit realem Anbieter wiederholen. Keine vertraulichen Texte in Screenshots erfassen. Bei 1366×768, 1024×768, 390×844 und 200 % Zoom Anfang, zwei Zwischenstände und Ende im tatsächlichen Viewport sichern. Lange deutsche und englische Texte, Tastatur und schmale Darstellung einbeziehen.
3. Je Zustand sichtbaren Text, ablesbare Knoten, gerichtete Kanten, zuletzt bearbeitete Quelle und Zähler festhalten. Prüfen, ob ein markierter Knoten unter dem Zeiger bleibt. Bei Überdeckung oder erzwungenem Wechsel den Test als fehlgeschlagen werten.
4. Eine verzögerte Meldung, Netzunterbrechung, Wechsel der Arbeitskopie und Rückkehr prüfen. Keine Vermischung von Aufträgen. Im Fokusmodus ist der Ausgangstext schreibgeschützt. Für Änderungen und Abbruch zum Editor zurückkehren.
5. Mit Fachanwendern ohne Anleitung messen, ob sie eine betroffene Fähigkeit, den aktuellen Prüfstand und eine offene Entscheidung finden. Dauer, Fehlversuche, Ansichtswechsel und subjektive Sicherheit getrennt erfassen.

## Review principles for contributors


1. Read the actual user scenario, project instructions, screen, data flow and existing acceptance evidence. State who decides what, what they must see together, and what must survive updates. Infer routine details from context. Avoid asking users to specify each control.
2. Walk the task from entry through review, correction, interruption and return. Inventory views and count forced switches, scrolls and facts held in memory. Rank blockers before cosmetics. Separate observations, code inferences and hypotheses.
3. Group information by decision. Keep source, changing result and process status in the same usable viewport. Use progressive disclosure for secondary settings and logs. Preserve keyboard order, visible focus, pointer targets, zoom, selection and spatial anchors. Give narrow screens an equivalent path. Avoid shrinking text to fit. Compare a compact layout with a persistent split view using representative data.
4. For asynchronous work, show the current operation, meaningful units, known totals, wait reason and next action. Use indeterminate status for unknown totals. Distinguish provisional, confirmed, stale and failed states in text. Bind updates to the current source, revision and operation. Exercise late responses and reconnect. Avoid focus theft, re-centering and repeated announcements.
5. Prototype a real interaction before broad changes. For an architecture analysis observe at least two incremental graph states while the original text and progress remain readable. A local search screenshot with no relations proves only search. For photo editing keep the same subject and magnification across comparisons. For a table preserve sort, selected record and filters on return.
6. Write a failing task test. Replace incidental tab or selector expectations while retaining domain, recovery, accessibility and permission checks. At the same instant test visible geometry inside clipping parents, overlap, hit testing, accessible names and meaningful content. Test long translated text, keyboard, reduced motion, narrow width, zoom, error and empty states. Use production code with controlled events, then a live integration when available.
7. Inspect native viewport screenshots at start, mid-task and completion. Compare baseline and result, report commands, viewports, residual defects and whether data were simulated. Measure actual user success, effort and satisfaction separately from automated checks. Never infer usability or standards compliance from passing tests alone.

Use [interaction heuristics](https://www.nngroup.com/articles/ten-usability-heuristics/), [status messages](https://www.w3.org/WAI/WCAG22/Understanding/status-messages.html), [reflow](https://www.w3.org/WAI/WCAG22/Understanding/reflow.html) and [focus visibility](https://www.w3.org/WAI/WCAG22/Understanding/focus-not-obscured-minimum.html) to explain concrete decisions. Consult ISO 9241 parts 11, 110, 112 and 210 for context of use, interaction, presentation and iteration when accessible. Record the project-specific task contract in its development guide and regression suite.

## Analyse im Fokus · Praxistest

1. Live-Vorschau aktivieren, Anforderung eingeben, Prüfung starten und in der Graphansicht **Analyse im Fokus** öffnen. Anforderung, Diagramm und Phasenfortschritt bleiben sichtbar. Ein neuer Prüfbericht kann über bestätigte Beziehungen erreichbare Knoten ergänzen. Entfällt der einzige bestätigte Pfad, verschwindet der zusätzliche Knoten wieder. Die gespeicherte Architektur bleibt unverändert.
2. Während der Prüfung nach **Notbetrieb** suchen. Die hybride Suche zeigt bis zu fünf direkte Treffer und deren unmittelbare Nachbarn mit Beziehungsrichtung. Treffer im Diagramm anklicken, um sie zu zentrieren. Weitere Treffer bleiben Vorschläge. Kontrollieren, dass die Anforderung unverändert bleibt und der nächste Prüfbericht angezeigt wird.
3. **Analyse folgen** einschalten. Die Ansicht zentriert die nächste sichtbare aktive Quelle. Manuelles Navigieren oder das Starten einer Suche beendet das Folgen. **Leeren** entfernt die Suchmarkierungen. Escape kehrt zur Vorschau zurück.

## Focus analysis · Walkthrough

1. Enable live preview, enter a requirement, start review and open **Focus analysis** in graph mode. Keep the requirement, diagram and phase progress in sight. A review snapshot can add nodes reachable through verified relations. A new node disappears when its last verified path is withdrawn. The saved architecture stays unchanged.
2. Search for **emergency operations** during review. Hybrid search lists up to five direct hits and their immediate neighbours with link direction. Click an in-diagram result to centre it. Other results remain suggestions. Check that the requirement stays intact and the next review update arrives.
3. Enable **Follow analysis** to centre the next visible active source. Manual navigation or starting a search stops following. **Clear** removes search markings. Escape returns to the preview.

Browser regression with simulated review and search responses (requires the project browser test dependencies):

```sh
CHROMIUM_EXECUTABLE=/usr/bin/chromium node --test --test-name-pattern='live review keeps' .github/scripts/analysis-ux.browser.test.mjs
```
