# Echtzeitansicht beim Schreiben einer Anforderung

Die [Nachprüfung mit dem echten Verwaltungsvorgang](#nachprüfung-der-korrigierten-live-vorschau) zeigt den aktuellen Stand.

Am 7. Dezember 2026 wurde dieselbe Anforderung auf zwei lokal gestarteten Spring-Boot-Anwendungen geprüft. Auf dem Notebook lag das Architekturdiagramm vor der Änderung beim Schreiben ganz oder überwiegend unterhalb des sichtbaren Bereichs. Nach der Änderung bleiben das vollständige Eingabefeld und die vollständige Zeichenfläche auf allen vier geprüften Größen gleichzeitig sichtbar. Einzelne Ausschnitte großer Graphen lassen sich weiterhin verschieben.

| Browserfenster in CSS-Pixeln | Sichtbare Diagrammhöhe vorher | Sichtbare Eingabe nachher | Sichtbare Zeichenfläche nachher | Vollständig sichtbare Karten nachher | Bildschirmfotos |
|---|---:|---:|---:|---:|---|
| 1366 × 768 | 0 px | 404 × 200 | 840 × 407 | 15 | [Vorher](before-1366x768.png) · [Nachher](after-1366x768.png) |
| 1280 × 720 | 48 px | 376 × 187 | 783 × 382 | 15 | [Vorher](before-1280x720.png) · [Nachher](after-1280x720.png) |
| 390 × 844 | 0 px | 324 × 101 | 322 × 287 | 3 | [Vorher](before-390x844.png) · [Nachher](after-390x844.png) |
| 640 × 360 | 0 px | 218 × 96 | 336 × 158 | 1 | [Vorher](before-640x360.png) · [Nachher](after-640x360.png) |

Bei geringer Bildschirmhöhe beginnt die mobile Bearbeitung direkt am Textfeld. Im nativen Lauf blieben bei 320 × 568 das 270 × 72 px große Feld und das 268 × 193 px große SVG vollständig sichtbar. Bei einem auf 390 × 450 verkleinerten Fenster waren es 324 × 72 und 322 × 160 px. Beide Fälle verwenden dieselbe kommunale Anforderung. [320 × 568](after-320x568.png) · [390 × 450](after-390x450.png)

Auch beim nachträglichen Öffnen der Vorschau unter einer bereits ausgefüllten Anforderung blieben auf 390 × 844 das ganze Eingabefeld und das ganze SVG sichtbar. Dieser zweite Einstieg ist durch einen eigenen Browsertest abgesichert.

## Prüfung wiederholen

1. Die Anwendung mit gebündeltem Katalog und lokaler Vorschaufunktion starten, anmelden und die Analyse auf Deutsch öffnen. Den Willkommensdialog schließen.
2. Beim leeren Formular zum Seitenanfang wechseln. In einem Fenster von 1366 × 768, 1024 × 768 und 390 × 844 bleiben Eingabefeld und Copilot-Schaltfläche ohne Scrollen erreichbar. Die Unterkante der Schaltfläche lag bei 720, 734 und 749 px. Die Schrittanzeige belegte 116, 116 und 111 px.
3. Für den damaligen Vergleich den Schalter für die Live-Vorschau mit der Leertaste einschalten und [HANNOVER-1283](../../municipal-acceptance/inputs/HANNOVER-1283.txt) in das Feld eingeben. Beim Erscheinen der lokalen Vorschau im Feld bleiben. Das SVG, die tatsächlichen Karten und das fokussierte Textfeld müssen gleichzeitig sichtbar sein. Es ist keine horizontale Seitenbewegung erforderlich.
4. Im Textfeld die Tabulatortaste und dann die Eingabetaste drücken. Der Fokus springt auf das Diagramm. In der Fragenauswahl mit Ende die Beziehungen mit Bedingungen wählen. Mit Pos1 zur Übersicht und über den Rücksprung wieder ins Textfeld wechseln. Diese Schritte wurden auf allen vier Größen über die native Oberfläche geprüft.
5. Unter den Analyseoptionen den Verwaltungskatalog `bundled-2` ausdrücklich auswählen und dieselbe Anforderung erneut eingeben. Der Bereich „Fachliche Quellenhinweise“ zeigt „Raumanfrage in einer Stadtteilkultureinrichtung · 1283“ an. [Bild der Quelle](selected-administration.png)

Der unveränderte Vergleichsstand war `931852a6`. Beide Durchläufe nutzten dieselbe ausführbare Anwendung und dieselben Features. Für die zweite Fassung wurden die geprüften Frontendressourcen in das Anwendungspaket übernommen. Eingesetzt wurden Chromium, Playwright, HSQLDB, eine lokale Administratorsitzung, deaktivierte Einbettungen und die echte HTTP-Vorschau. Eine Modellanalyse wurde in diesem Ablauf nicht ausgelöst. Die Geometrie berücksichtigt Fenstergrenzen und abschneidende Container. 640 × 360 prüft die effektive Layoutfläche bei 200 % Zoom eines 1280 × 720 großen Inhaltsbereichs. Die Bildschirmtastatur eines physischen Mobilgeräts wurde in diesem Lauf nicht geöffnet. [Messwerte](measurements.json)

## Fachlicher Befund vor der Relevanzkorrektur

Für die Hannoveraner Raumanfrage enthält der HTTP-200-Datensatz im Standardkatalog 151 Treffer, neun Wortschatzassoziationen und keine erfasste Beziehung. Die Oberfläche begrenzt die Vorschau auf 60 Karten und meldet „Lokale Textsuche · Angezeigte Treffer: 60 · Erfasste Beziehungen: 0“. Unter den Treffertexten sind Anwendungen für maritime Einsatzregeln und Anfragen zu U-Boot-Meldungen. Diese Vorschläge erklären weder die fachliche Prüfung der Raumanfrage noch den erforderlichen Mietvertrag.

Bei ausdrücklich ausgewähltem Verwaltungskatalog erscheint die passende Quelle `HANNOVER-SERVICE/1283`. Die Architekturvorschau bleibt bei 60 angezeigten Treffern und null erfassten Beziehungen. Die fachliche Tragfähigkeit eines Prozess- oder Rollenmodells erfordert eine eigene Prüfung.

## Wiederkehrende Browsertests

Die registrierte [Analyse-Testsuite](../../../../.github/scripts/analysis-ux.browser.test.mjs) verwendet den Anwendungskopf, das reale Onboarding, die produktiven Controller, Styles und den Diagrammrenderer. Eine festgelegte Antwort mit zwei Knoten und einer Beziehung macht die Größenprüfung unabhängig vom Katalogbestand. Die Tests prüfen auch den leeren Zustand, das Löschen des Textes, die Tastaturbedienung sowie Fokus und Ansichtsmodus nach Wechseln zwischen Spalten und mobiler Einbettung.

Die [Diagrammtests](../../../../.github/scripts/architecture-diagram.browser.test.mjs) prüfen einen beschnittenen Kartenrand und beide Ecken nach dem Verschieben. Sie lesen den Namen aus Chromiums Accessibility Tree und prüfen unter anderem ein über zwei Zeilen umbrochenes deutsches Wort. Die sichtbare Beschriftung bleibt die Grundlage des Namens. Die ungekürzten Details stehen als Beschreibung und Maus-Tooltip zur Verfügung.

axe-core 4.14.1 meldete im befüllten Arbeitsbereich bei 1366 × 768 und 390 × 844 nach der Korrektur keine Regelverletzungen. Im mobilen Vergleichslauf vor der Namenskorrektur gab es vier Meldungen für angeschnittene Karten. Für einzelne Elemente stuft das Werkzeug Farbkontrast und die Zuordnung sichtbarer Texte weiterhin als manuell prüfbedürftig ein. Die Messwerte enthalten diese Einstufungen und den von Chromium ausgegebenen Namen der Karte UA-1307 für jede Fenstergröße.

## Nachprüfung der korrigierten Live-Vorschau

Fünf angemeldete POST-Anfragen an `/api/analysis/preview` haben auf der lokal gepackten Anwendung mit gebündeltem Katalog folgende Ergebnisse geliefert. Die Antwort enthält Katalogtreffer, ausgewählte Verwaltungsquellen und vorgeschlagene Architekturfragmente in eigenen Feldern. [Messwerte der HTTP-Antworten](catalogue-preview-after.json)

| Eingabe und ausdrückliche Auswahl | Direkte C3-Kandidaten | Weitere fachliche Information | Erfasste Beziehungen |
|---|---:|---|---:|
| Hannoveraner Raumanfrage, Standardauswahl | 0 | Vorher erschienen 60 Karten einschließlich U-Boot-Meldungen. Die Oberfläche bietet jetzt die Quellenauswahl und die vollständige Analyse an. | 0 |
| Dieselbe Anforderung, Verwaltungskatalog `bundled-2` | 0 | Genau eine Quelle, `HANNOVER-SERVICE/1283`, „Raumanfrage in einer Stadtteilkultureinrichtung“ | 0 |
| Zusätzlich Architekturfragmente eingeschaltet | 0 | `APPLICATION_DECISION` schlägt drei Katalogelemente zu Genehmigung und Ablaufsteuerung vor. | 0 |
| Stadtarchiv übernimmt Unterlagen zur Langzeitarchivierung | 1 | `CR-1004`, Archivierungsdienste | 0 |
| „Anfragen zu U-Boot-Meldungen“ | 18 | Der exakte Eintrag `IP-1415` steht mit 100 Punkten an erster Stelle. | 0 |

Für die aktuelle Wiederholung von Schritt 3 oben zuerst den Leerzustand prüfen. Über die Quellenauswahl den Verwaltungskatalog einschalten. Für die Geometrieprüfung anschließend Architekturfragmente aktivieren. Die bisherige Diagrammansicht bleibt aktiv, auch wenn die Vorschau beim Weiterschreiben automatisch die passenden Fragmente auswählt. Der Rücksprung vom Diagramm oder von einem Beleg markiert die Anforderung und bringt beide Arbeitsbereiche gemeinsam ins Sichtfeld.

Die Browserprüfung umfasst sechs Fenstergrößen. Ein zusätzlicher Test lässt die Layoutfläche bei 390 × 844 CSS-Pixeln und verkleinert nur die sichtbare Fläche auf 450 Pixel Höhe bei 18 Pixeln oberem Versatz. Beim Weiterschreiben müssen das ganze Textfeld, das ganze SVG und mindestens eine vollständig sichtbare beschriftete Karte in dieser Fläche liegen. Der Test bildet das Verhalten einer eingeblendeten Tastatur nach. Eine physische Bildschirmtastatur wurde dabei nicht bedient.

Im angemeldeten Chromium-Lauf zeigt der Status für den vorgeschlagenen Baustein „Direkte Treffer: 0 · Aus Bausteinen: 3 · Erfasste Beziehungen: 0“. Auf dem Notebook stehen Anforderung und Diagramm nebeneinander. Auf dem Handy folgen sie direkt aufeinander. Beide Bereiche liegen vollständig im sichtbaren Ausschnitt. Die Karten im Diagramm lassen sich verschieben. [Notebook, 1366 × 768](hannover-fragment-1366.png) · [Handy, 390 × 844](hannover-fragment-390.png) · [Geometrie und Fokus](native-browser-after.json)

| Fenster | Sichtbares Eingabefeld | Sichtbare Zeichenfläche |
|---|---:|---:|
| 1366 × 768 | 404 × 200 px | 840 × 407 px |
| 390 × 844 | 324 × 101 px | 322 × 287 px |
| 390 × 844 mit simuliertem sichtbarem Ausschnitt von 450 px Höhe | 72 px Höhe, y = 26–98 | 160 px Höhe, y = 251–411 |

Der Klick auf den Entscheidungsbeleg des Bausteins markierte im Originaltext den vollständigen Satz zur Prüfung und zum Abschluss des Mietvertrags. Der Fokus lag wieder im Textfeld. In allen sechs aufgezeichneten Ansichten verzeichnete Chromium keine unbehandelte JavaScript-Ausnahme.
