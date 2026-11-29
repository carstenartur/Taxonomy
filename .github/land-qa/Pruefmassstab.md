# Fachlicher Vergleichsmaßstab · Hochwasserportal für die sächsische Elbe

**Zweck.** Dieser Prüfauftrag vergleicht einen von Taxonomy erzeugten Entwurf mit öffentlich dokumentierten Abläufen des Freistaats Sachsen. Die Projektanforderung ist ein Testbeispiel. Die Referenz ist unabhängig von der Modellausgabe zusammengestellt und enthält keine Behauptung über die interne IT-Architektur des Freistaats.

## Ausgangspunkt

„Für das Landeshochwasserzentrum soll ein Portal Hochwasserwarnungen für die sächsische Elbe bereitstellen.“

## Vorschlag zur fachlichen Schärfung

Das Portal des Landeshochwasserzentrums soll Warninformationen für Behörden und Öffentlichkeit abschnittsbezogen bereitstellen. Jede Angabe soll mit Bezugspegel, Quelle, Zeitpunkt und Art der Aussage lesbar sein. Vorhersagen, beobachtete Wasserstände und förmliche Entscheidungen müssen unterscheidbar bleiben. Der Veröffentlichungsstand einer zurückliegenden Warnung soll anhand der damals verfügbaren Informationen nachvollziehbar sein.

Dieses Zielbild kann ein Nutzer auf Grundlage der folgenden Quellen bestätigen. Es ist kein automatisch erzieltes Ergebnis.

| Prüfpunkt | Erwartetes fachliches Verhalten | Beispiel für einen Fehlbefund |
|---|---|---|
| Zeit und Herkunft | Ausgabezeit einer Prognose, Gültigkeit und Zeitpunkt eines Messwertes lassen sich unterscheiden. | Die frühere Prognose wird ohne Kennzeichnung durch die spätere Beobachtung ersetzt. |
| Abschnittsbezug | Pegel und lokale Richtwerte bleiben gemeinsam mit der Angabe gespeichert. | Eine einheitliche Zentimeterschwelle wird auf alle Abschnitte angewendet. |
| Verantwortlichkeit | Das Landeshochwasserzentrum informiert. Eine förmliche Ausrufung ist der zuständigen unteren Wasserbehörde zugeordnet. | Eine automatische Schwellenüberschreitung gilt als amtliche Ausrufung. |
| Übergabe | Auch ohne Taxonomy-Zugang kann ein Leser Anforderung, freigegebene Entscheidungen, Hypothesen, Schnittstellen und ausstehende Arbeiten erkennen. | Ein Prozentwert oder das Wort „partiell“ ersetzt Herkunft und Arbeitsauftrag. |

## Historisches Abnahmebeispiel

Am 16.09.2024 prognostizierte das Landeshochwasserzentrum für Dresden einen Scheitel oberhalb des Richtwerts der Stufe 3 und für Riesa einen Anstieg bis in die Nähe des dortigen Richtwerts von 680 cm. Der nachträgliche Bericht führt für Dresden 610 cm im Bereich 3 und für Riesa 666 cm im Bereich 2 auf. Ein Modell, das den Pegelbezug entfernt oder die Riesa-Prognose als gemessenen Höchststand übernimmt, verfehlt den Vergleich. Eine Messung im jeweiligen Alarmstufenbereich belegt allein keine förmliche Ausrufung.

## Fachliche Architekturskizze als Vergleich

| Funktion | Eingang | Nachweisbares Ergebnis |
|---|---|---|
| Beobachtungen übernehmen | Pegelkennung, Zeit, Wasserstand mit Einheit, Herkunft | Messreihe mit eindeutigem Bezugspegel |
| Prognose veröffentlichen | Fachliche Vorhersage, Ausgabezeit, Gültigkeit, Abschnitt | Als Prognose gekennzeichneter Veröffentlichungsstand |
| Lage darstellen | Messwerte, Prognosen, Warnung und räumlicher Bezug | Verständliche öffentliche und behördliche Sicht |
| Behördliche Entscheidung nachweisen | Mitteilung der zuständigen unteren Wasserbehörde | Gesondert erkennbare Ausrufung mit Herkunft und Abschnitt |

Die Abnahme prüft diese Funktionen und Informationsflüsse. Für bestimmte C3-Knoten, Prozentwerte, Produkte oder Deployment-Topologien gibt es keine amtliche Musterlösung. Betreiberzusagen, Fristen, Quellenverträge, Freigabeverfahren und weitere Ausgabekanäle sind offene Projektentscheidungen.

## Amtliche Quellen

- [Lageinformation vom 16.09.2024](https://www.medienservice.sachsen.de/medien/news/1079735)
- [Wochenbericht vom September 2024, Tabelle 1 mit beobachteten Scheitelwasserständen](https://www.umwelt.sachsen.de/umwelt/infosysteme/lhwz/download/wobe0924_2024.pdf)
- [Alarmstufen und Hochwassermeldepegel einschließlich Zuständigkeit für die Ausrufung](https://www.hochwasserzentrum.sachsen.de/umwelt/infosysteme/lhwz/hochwassermeldepegel-und-alarmstufen.html)
- [Hochwassernachrichten- und Alarmdienst](https://www.hochwasserzentrum.sachsen.de/umwelt/infosysteme/lhwz/hochwassernachrichten-und-alarmdienst.html)
