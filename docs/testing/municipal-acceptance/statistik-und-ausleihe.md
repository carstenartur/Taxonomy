# Freigabe einer Quartalstabelle und Verlängerung einer Ausleihe

Am 5. Dezember 2026 wurden zwei unveränderte kommunale Anforderungen über die Projekt-API analysiert. Der Statistikfall liefert durch das geänderte Suchverfahren eine unabhängig geprüfte Beziehung zwischen Freigabesteuerung und Veröffentlichung. Der Ausleihfall zeigt, welche Teilfunktionen sich aus einer Katalogbeschreibung herleiten lassen und an welcher Stelle noch eine fachliche Verbindung fehlt.

## Statistik

| Stand | Modellaufrufe kumuliert | Geprüfte Quellkandidaten | Elemente | Beziehungen |
|---|---:|---:|---:|---:|
| Ausgangsstand aus PR #1655 | 48 | 46/48 | 0 | 0 |
| Nach Quellpassage geordnete Zielsuche, erster Abschnitt (Profile v5 und v6 unabhängig ausgeführt) | 12 | 9/48 | 2 | 1 |
| Nach Quellpassage geordnete Zielsuche, Gesamtbudget ausgeschöpft | 48 | 35/48 | 2 | 1 |

Die Beziehung lautet `UA-1584 Workflow Applications → SUPPORTS → BP-1535 Information Retrieval and Dissemination`. Die gesonderte Prüfung ordnet die Freigabe der konkreten Tabellenfassung ihrer Veröffentlichung zu. Der gespeicherte Beleg umfasst die beiden aufeinanderfolgenden Sätze „Ab fünf Fällen wird in der öffentlichen Tabelle die exakte Zahl ausgewiesen. Erst nach der Freigabe durch die Prüfstelle darf die Quartalstabelle veröffentlicht werden.“ Die Anwendung speichert die Beziehung als modellgestützten Entwurf. Die fünf einzeln abgeleiteten Pflichten stehen weiterhin auf `OPEN`. Ein zusammenhängender End-to-End-Prozess ist in diesen Snapshots fachlich offen.

Die offene Entscheidung „Das Dateiformat der Veröffentlichung wird später gewählt.“ steht im HTML- und Word-Entscheidungsbericht unter *Offene Entscheidungen im Originaltext*. Der Snapshot bewahrt die Quellposition 594 bis 651 (Ende exklusiv). Das Suchverfahren nimmt diese eigenständige Entscheidung aus der Komponentensuche heraus. Der Originaltext und die offenen Pflichten stehen den Prüfern vollständig zur Verfügung.

## Bibliothek

Im Ausgangslauf wurden bei zwölf Aufrufen 19 von 46 Quellen geprüft. Bei insgesamt 31 Aufrufen waren alle 46 bearbeitet. In beiden Ständen enthielt der Architekturentwurf null Elemente und null Beziehungen. Durch den ergänzten Katalogwortschatz rückt `UA-1505` für Ressourcenanforderung und -zuweisung in die fachliche Auswahl. Im neuen ersten Abschnitt werden zehn von 44 Quellen geprüft. Der Antwortgeber beschreibt drei durch den Originaltext gestützte Teilfunktionen.

- Eine Vormerkung für eine andere Person führt zur Ablehnung der Verlängerung.
- Ohne Vormerkung ist genau eine Verlängerung zulässig.
- Nach der Rückgabe darf die erste vorgemerkte Person das Exemplar abholen. Die Rückgabe allein erzeugt keine neue Ausleihe.

Der Hintergrund dieser Aussagen bleibt im gespeicherten Suchbericht nachlesbar. Eine Zuordnung zu einem Bestandsverzeichnis würde die Vormerkreihenfolge oder den Zähler für die einmalige Verlängerung noch nicht belegen. Der Satz „Der Benachrichtigungsweg ist noch offen.“ erscheint als eigene offene Entscheidung im deutschen HTML- und Word-Bericht.

Im Zwischentest überschritt eine einzelne Zielprüfung für `UA-1505 → SUPPORTS → BP-1212` das Eingabelimit von 16.000 Bytes. Sie beanspruchte 16.421 Bytes und erzeugte eine offene technische Frage. Mit verkürzten allgemeinen Anweisungen benötigte genau diese Prüfung im Anwendungslauf 15.859 Bytes. Die abschließend geprüfte Fassung setzt den Maßstab der unbedingten Notwendigkeit ausdrücklich voraus und benötigt 15.873 Bytes. Anforderung, Katalogtexte einschließlich Hierarchie, Prüfkriterien und Antwortschema sind identisch. Die Anwendung konnte die Prüfung im neuen Lauf senden und anschließend den nächsten Budgetabschnitt zulassen. Bei 48 Aufrufen waren 36 von 44 Quellen geprüft. Es gab null technische Rückfragen und weiterhin keine geprüfte Kante. Der Projektstatus blieb `PARTIAL`. Der automatisierte Gegenversuch mit 19.873 Bytes bleibt vor dem Modellaufruf gesperrt.

## Ausführung und Kontrollversuche

Die Eingaben sind [STAT-002](inputs/STAT-002.txt) und [LEIHE-003](inputs/LEIHE-003.txt). Jeder Hauptlauf verwendete eine eigene dateibasierte HSQL-Datenbank, Java 25, denselben eingefrorenen Katalog, die Bereiche BP, IP und UA, bis zu 48 Kandidaten, höchstens zwölf Modellaufrufe pro Abschnitt und 48 insgesamt. Es wurden Projekt, versionierte Anforderung, Analyseauftrag, Snapshot und Entscheidungsbericht über die regulären HTTP-Endpunkte erzeugt. Ein separater Assistent erhielt nur die tatsächlichen OpenAI-kompatiblen Einzelanfragen. Er beantwortete jede neu. Die Laufzeiten und einzelne freie Formulierungen sind daher keine kontrollierten Modellvergleiche.

Bei 320, 390 und 1.440 CSS-Pixeln zeigte Chromium in beiden deutschen HTML-Berichten den exakten Text der offenen Entscheidung. Bei jeder Breite entsprach die Dokumentbreite der Fensterbreite. Der Word-Test las die beiden Aussagen direkt unter der entsprechenden Überschrift aus der DOCX-Datei.

In einer separaten Stichprobe erhielt Qwen2.5-1.5B-Instruct Q4_K_M über llama.cpp b13019 sechs gespeicherte native Anfragen und vier isolierte Promptvarianten (Temperatur 0, Kontext 8.192, Ausgabelimit 4.096 Tokens). Im ursprünglichen Quellenprompt kopierte das Modell die Beispielzeichenfolge `original substring` als Beleg. Der produktive Java-Prüfer verwarf diesen Text. Zwei vereinfachte Varianten lieferten formal gültige Antworten, dabei lehnte das Modell auch Veröffentlichungsprozess und Freigabesteuerung ab. In der eigenen Zielsuche entdeckte es keine Kante. Einen bereits vorgelegten Vorschlag zur Freigabesteuerung bestätigte es in der separaten Verifikation. Diese Stichprobe belegt keine selbständige Ableitung der Beziehung durch das kleine Modell.

Die gespeicherten Referenz-Snapshots für den Vergleich bei 48 Aufrufen sind `9ea3679e-919b-4c39-bddd-9f44472e265a` (Ausgangsstand) und `95677f54-1f2a-470f-a770-92238aa5dbe0` (geänderte Zielsuche). Der Wiederholungslauf mit der finalen Einzelzielprüfung erreichte nach zwölf Aufrufen für STAT dieselbe gerichtete Beziehung (Snapshot `f44296b3-f26c-4528-a18b-87dd356feddc`). Der LEIHE-Snapshot nach 48 Aufrufen trägt die ID `476bcf5b-c5d1-44b5-9e2c-121fc904281d`. Die isolierten IDs dienen der Zuordnung der Versuchsläufe. Die automatisierten Gegenproben stehen in `AdministrativeFragmentFactorialTest`, `CandidateRelationReviewTest` und `RelationSourceContextBudgetTest`.
