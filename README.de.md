# Taxonomy Architecture Analyzer

Taxonomy unterstützt Fachbereiche und Architekten dabei, aus Anforderungen einen prüfbaren Architekturentwurf zu erarbeiten. Ein Projekt hält den Wortlaut, die verwendeten Quellen, vorgeschlagene Elemente und Beziehungen sowie offene Entscheidungen zusammen. Einen gespeicherten Entwurf kann ein berechtigter Bearbeiter in eine Arbeitskopie übernehmen, ändern und als Git-Checkpoint festhalten.

Diese Übersicht beschreibt den Entwicklungsstand auf `main`. Für eine installierte Version gilt die Dokumentation am zugehörigen Release-Tag. [Englisches README und Schnellstart](README.md#quick-start) · [Veröffentlichte Versionen](https://github.com/carstenartur/Taxonomy/releases)

## Was möchten Sie tun?

| Aufgabe | Einstieg |
|---|---|
| Eine erste Analyse ausprobieren | Im Bereich **Anforderung** einen Text eingeben, analysieren und die vorgeschlagenen Elemente im Architekturkontext prüfen. Das Arbeitszeitbeispiel lässt sich mit vorbereiteten Modellantworten nachvollziehen. [Benutzerhandbuch](docs/de/USER_GUIDE.md) · [Fallbeispiele](docs/de/EXAMPLES.md) |
| Anforderungen für ein Vorhaben klären | Im Projekt Anforderungen erfassen oder aus PDF/DOCX auswählen. Versionen vergleichen, Vorschläge zur Neuformulierung prüfen und die gewählte Fassung als Entwurf übernehmen. Die Matrizen zeigen auch Anforderungen ohne Zuordnung zu Taxonomie oder Lösung. [Projektportfolio](docs/de/PROJECT_REQUIREMENT_PORTFOLIO.md) |
| Einen Fachablauf nachvollziehen | Der Entscheidungsbericht zeigt bei unterstützten Formulierungen Sender, Tätigkeit, Gegenstand, Empfänger und Bedingung mit Fundstellen im Original. Die versiegelte Probe zeigt drei textlich belegte Übergaben. Für diesen Stand blieben alle C3-Elemente und Modellbeziehungen offen. [Fachbeispiel mit Word-Bericht](docs/testing/cross-sector-acceptance/source-process/README.md) |
| Mit einem kleinen Sprachmodell arbeiten | Am Beispiel eines Notbetriebs vorhandene Lösungen suchen, Abhängigkeiten durch Gegenproben prüfen und eine Änderung bis zum Zielbranch verfolgen. [Architektur in Schritten](docs/de/ARCHITEKTUR_IN_SCHRITTEN.md) |
| Vorbereitete Katalogbeziehungen nutzen | Der Standardkatalog liefert 535 gerichtete Beziehungsvorschläge für die Live-Vorschau, auch ohne Modellzugang. Unter den Katalogbelegen stehen Herkunft, Begründung und Anwendungsbedingung. [Katalogbeziehungen und Quellen](docs/de/KATALOGVORBEREITUNG.md) |
| Eine Standard-Teilarchitektur wiederverwenden | In der Vorschau lassen sich zwölf versionierte C3-Muster hinzuschalten. Ein Klick auf eine erkannte Rolle markiert die genaue Textstelle. Zu jedem vorgeschlagenen Muster gibt es eine editierbare ArchiMate-Sicht zum Download. Die Katalogelemente bleiben Vorschläge, bis ihre Verwendung im Entwurf fachlich geprüft ist. [Muster und Prüfergebnisse](docs/testing/fragment-reuse/README.md) |
| Verwaltungsquellen einbeziehen | Eine Quellenausgabe für Vorschau und Analyse auswählen oder eine unterstützte FIM-Portaldatei in den eigenen Arbeitsbereich importieren. Im Bericht lassen sich die verwendeten Kennungen, Versionen und Quellen wiederfinden. [Verwaltungsintegration](docs/de/VERWALTUNGSINTEGRATION.md) |
| Ein Modell gemeinsam weiterbearbeiten | Eine gespeicherte Analyse übernehmen, die Arbeitskopie für berechtigte Mitwirkende freigeben und Änderungen mit Begründung als Version sichern. [Architektureditor](docs/de/ARCHITECTURE_EDITOR.md) |
| Mit Sparx Enterprise Architect zusammenarbeiten | Für eine Ansicht gibt es einen experimentellen XMI-Export. Das optionale Plugin liest QEA-Dateien und schreibt nach Prüfung eine Kopie auf Basis einer bereitgestellten Vorlage oder eines importierten Projekts. Für eine ADMBw-Lieferung lassen sich ausgewählte C1–S1- und R7-Regeln am Checkpoint prüfen. Das Öffnen und Prüfen mit der vereinbarten EA-Version und MDG gehört zur Abnahme beim Empfänger. [Sparx-Austausch](docs/features/sparx-integration-de.md) · [ADMBw-Lieferung](docs/features/admbw-conformance-de.md) |

## Wie belastbar ist das Ergebnis?

Ein Analyseauftrag kann technisch vollständig sein, obwohl fachliche Pflichten offenbleiben. Im Kalibrierungsfall waren alle 96 Suchaufgaben erledigt. Der Entwurf enthielt null Elemente und null Beziehungen. Die unabhängige Prüfung bestätigte eine von sechs Einzelpflichten. Der Übertragungsweg sollte ausdrücklich offenbleiben. Prüfen Sie daher Haupt- und Ausnahmeweg an den gespeicherten Beziehungen und Quellstellen. [Kalibrierungsfall](docs/testing/cross-sector-acceptance/kalibrierung.md) · [Funktionsmatrix](docs/de/FEATURE_MATRIX.md)

Für generative Analysen kann Taxonomy einen konfigurierten Anbieter oder einen eigenen OpenAI-kompatiblen Modellserver nutzen. Lokale ONNX-Embeddings unterstützen die semantische Suche und Ähnlichkeitsbewertung. Katalog, Editor und Versionsverwaltung sind auch ohne generativen Anbieter nutzbar. [KI-Anbieter](docs/de/AI_PROVIDERS.md) · [Installation und Betrieb](docs/de/DEPLOYMENT_GUIDE.md)
