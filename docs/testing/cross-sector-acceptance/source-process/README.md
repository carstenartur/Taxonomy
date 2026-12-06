# Fachabläufe mit zwei Empfängern prüfen

Die Abnahme vom 6. Dezember 2026 unterscheidet zwei Fragen. Der Fachbereich kann prüfen, ob der Entwurf denselben Gegenstand an dieselben Rollen übergibt wie die Originalanforderung. Für die Realisierung durch die verwendete Taxonomie braucht jede Modellbeziehung einen eigenen Nachweis.

## Versiegelte Probe

Vor dem Start des regulären Portfolio-Auftrags lagen die [englische Anforderung](../inputs/SEAL-003.txt) und die [unabhängigen Akzeptanzkriterien](SEAL-003-criteria.json) fest. Ein getrennter Antwortgeber sah die tatsächlichen OpenAI-kompatiblen Modellanfragen und hatte keinen Zugriff auf die Prüfkriterien. Der Lauf verwendete den Java-25-Anwendungsserver mit 780 MiB maximalem Heap, die Bereiche BP/IP/UA und denselben eingefrorenen C3-Katalog wie der Kalibrierungsfall. Die neue Fachprozessansicht wird direkt aus dem gebundenen Anforderungstext abgeleitet.

| Prüfpunkt | Ergebnis im gespeicherten Stand |
|---|---|
| Gemeinsame Übergabe | Der Lieferant sendet die Probe an das Labor. Quelle, Ziel, Verb und Gegenstand haben genaue UTF-16-Fundstellen. |
| Bedingter Weg | Bei intaktem Siegel leitet das Labor dieselbe als „the sample“ bezeichnete Probe an den Prüfer weiter. |
| Alternative | Andernfalls schickt das Labor die Probe an den Lieferanten zurück. Der Alternativschritt verweist auf genau die Siegelbedingung. |
| Eigenständige Bedingungen | Das Verbot einer Testfreigabe durch den Lieferanten bleibt als offene fachliche Pflicht erhalten. Die Wahl des Zustellwegs bleibt ausdrücklich offen. |
| Architekturergebnis | Nach einem Abschnitt mit sechs frischen Modellaufrufen ist der gespeicherte Stand `PARTIAL`. Er enthält keine C3-Elemente oder verifizierten Beziehungen. PDF/DOCX für ein Architekturdiagramm antworten deshalb mit `SNAPSHOT_ARCHITECTURE_EMPTY`. |
| Laufzeit | 52,886 Sekunden ab Zulassung bis zum beobachteten Snapshot. Die Dauer enthält die interaktive Antwortzeit des separaten Antwortgebers. |

Der [native Entscheidungsbericht als komprimiertes JSON](SEAL-003-report.json.gz) und die [aus dem regulären Endpunkt gelieferte Word-Datei](SEAL-003.docx) gehören zum Snapshot `f68a1c21-3ff6-4fe1-8426-a92ed8d28e60`. LibreOffice renderte die native Word-Datei auf acht A4-Seiten. Aus den gespeicherten Berichtsdaten wurde die [HTML-Empfängerfassung](SEAL-003.html) mit dem überarbeiteten Renderer erneut erzeugt. Chromium bestätigte bei 320 und 1.440 CSS-Pixeln die exakte Dokumentbreite und den funktionierenden Rückverweis von der Alternative zur Bedingung. [Mobile Ansicht](SEAL-003-mobil.png) · [Fundstellen und Prüfsummen](source-checks.json)

## Lieferschein

Die [deutsche Anforderung](../inputs/BELEG-002.txt) und die [Prüfkriterien](BELEG-002-criteria.json) wurden getrennt vom Parser festgelegt. Beim ersten Aufruf mit der echten Registererzeugung waren die Bedingung und ihr Gegenfall erkennbar, aber keine der drei Übergaben. Die Verarbeitung unterstützte „sendet dem Empfänger den Gegenstand“. Der Fall verwendet „sendet den Gegenstand an den Empfänger“, auch mit umgestelltem Verb nach der Bedingung. Nach der Korrektur waren alle drei Übergaben einschließlich Gegenstand und Sender/Empfänger aus dem Original prüfbar. Diese Prüfung lief direkt am Java-Register. Der Fall mit der versiegelten Probe durchlief anschließend den Anwendungseinstieg mit dem separaten Antwortgeber.

## Lokal wiederholen

Der Maven-Test für die versiegelte Probe liest denselben nativen JSON-Export und vergleicht ihn mit der aktuellen Ableitung und den zuvor festgelegten Kriterien.

```bash
./mvnw -pl taxonomy-app -am test \
  -Dtest=SourceProcessHandoffAcceptanceTest,SourceProcessReviewTest,DecisionRequirementEvidenceReportTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

Mehrdeutige oder verschachtelte Bedingungen bleiben für die Fachprüfung offen. Die allgemeine [Referenzabnahme](../../reference-architecture-playbook.md) beschreibt die unabhängige Prüfung eines Modellpfads. Der [Kalibrierungsfall](../kalibrierung.md) dokumentiert das Ergebnis bei vollständig geprüfter, fachlich unzureichender Katalogauswahl.
